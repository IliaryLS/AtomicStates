import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.MapObjectives.ShapeMarker;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.MapObjectives.TextureMarker;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.MapIO;
import mindustry.logic.LVar;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.power.LightBlock.LightBuild;
import mindustry.world.blocks.storage.CoreBlock;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static mindustry.Vars.*;

/** JDK 17, one map per JVM. Tests a temporary copy with embedded assets and processors only. */
public final class HarborCheck implements ApplicationListener {
    private static Path scratch;
    private static int errors;
    private static String mode;
    private static final int VIEW_BASE = 14000, KEYPAD_BASE = 16000;
    private static final String GUARD_URL = "https://github.com/IliaryLS/AtomicStates/releases/tag/dpsg-v1.3.0";
    private static final float MAX_HEALTH = 1_000_000_000f;
    private static final int[] PVP_TEAMS = {2, 3, 5, 6};

    public static void main(String[] args) throws Exception {
        check(args.length == 1 || args.length == 2, "HarborCheck MAP [direct|wp]");
        mode = args.length == 2 ? args[1] : "";
        scratch = Files.createTempDirectory("harbor-check-");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try (var paths = Files.walk(scratch)) {
                for (var f : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(f);
            } catch (java.io.IOException e) {
                System.err.println("Unable to clean temporary test directory " + scratch + ": " + e);
            }
        }));
        Files.copy(Path.of(args[0]), scratch.resolve("test.msav"));
        headless = true;
        loadLocales = false;
        platform = new Platform() {};
        net = new Net(null);
        new SteppedApp();
    }

    // Process posted explosion damage between frames, just as the server main loop does.
    private static final class SteppedApp extends HeadlessApplication {
        SteppedApp() {
            super(new HarborCheck(), err -> {
                err.printStackTrace();
                System.exit(1);
            });
        }

        void posted() { runnables.run(); }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalStateException(message);
    }

    @Override public void init() {
        try {
            run();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    private static void run() throws Exception {
        var logger = Log.logger;
        Log.logger = (level, text) -> {
            if (level == Log.LogLevel.err) errors++;
            logger.log(level, text);
        };
        Core.settings.setDataDirectory(new Fi(scratch.resolve("data").toFile()));
        loadSettings();
        mods = new Mods() { @Override public void load() {} };
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        logic = new Logic();
        netServer = new NetServer();
        var map = MapIO.createMap(new Fi(scratch.resolve("test.msav").toFile()), true);
        world.loadMap(map, map.rules());
        state.rules = map.rules();
        check(!world.isInvalidMap() && state.map == map && world.width() == 448 && world.height() == 448, "Invalid Harbor map");
        check(map.description().contains(GUARD_URL), "Missing DP SchematicGuard download in map description");
        check(state.data.getMissingAssets().isEmpty(), "Missing DP assets");
        for (var patch : state.data.getPatches()) check(!patch.error, "Invalid patch " + patch.path);
        for (var asset : state.data.getContent()) {
            check(!asset.errored && asset.content != null && !asset.content.hasErrored(), "Invalid content " + asset.path);
        }
        int processors = 0;
        var token = Pattern.compile("@(?:status-)?dp-[a-zA-Z0-9-]+");
        for (var b : Groups.build) {
            if (!(b instanceof LogicBuild l) || b.block != Blocks.worldProcessor) continue;
            processors++;
            check(!l.code.contains("@ping"), "Unsupported input at " + b.tileX() + "," + b.tileY());
            check(l.executor.instructions.length > 0, "Empty world processor at " + b.tileX() + "," + b.tileY());
            long expected = l.code.lines().map(String::strip)
                .filter(v -> !v.isEmpty() && !v.startsWith("#") && !v.endsWith(":")).count();
            check(l.executor.instructions.length == expected, "Instruction count at " + b.tileX() + "," + b.tileY()
                + " expected=" + expected + " got=" + l.executor.instructions.length);
            var tokens = token.matcher(l.code.replaceAll("\"[^\"]*\"", ""));
            while (tokens.find()) {
                var value = logicVars.get(tokens.group(), true);
                check(value != null && value.obj() != null, "Unresolved token " + tokens.group());
            }
        }
        check(processors == 92, "World processor count " + processors);
        check(world.build(4, 12) instanceof LogicBuild hud && hud.enabled && hud.links.isEmpty()
            && hud.code.contains("set base 2470000") && hud.code.contains("set max.team 13")
            && hud.code.contains("set gap.from 7") && hud.code.contains("set gap.to 9"), "MCV display teams");
        if (mode.isEmpty()) mode = map.plainName().contains("世处版") ? "wp" : "direct";
        health("saved rules");
        int before = dpTiles();
        check(mode.equals("wp") && before == 0 || mode.equals("direct") && before > 0, "Unexpected static DP tile count " + before);
        checkHubCore();
        if (mode.equals("direct")) exhibits();
        logic.play();
        Core.graphics = new arc.mock.MockGraphics() { public float getDeltaTime() { return 1f / 60f; } };
        String probe = System.getProperty("harbor.probe");
        if (probe != null) {
            if (probe.equals("join")) joinSnapshot();
            else measure(probe);
            return;
        }
        tick(240);
        health("startup");
        checkMinimap();
        System.out.println("PASS minimap mirrors " + state.markers.mapMarkers.size + " live UI markers");
        pvpCores(Blocks.coreFoundation);
        checkHubCore();
        System.out.printf("Harbor %s %s processors=%d DP tiles=%d -> %d%n", Version.buildString(), mode, processors, before, dpTiles());
        scenery();
        Player pilot = pilot("A");
        tick(30);
        checkLamps();
        localRangeRecovery(pilot);
        gallery(pilot);
        checkHubCore();
        var second = pilot("B");
        feedback(pilot, second);
        checkHub(pilot, second);
        for (int i = 0; i < 4; i++) stock(pilot, second, i);
        concurrentKilns(pilot, second);
        checkIsolation(pilot, second);
        attribution(pilot, second);
        pvp(pilot, second);
        checkSe(pilot, second);
        targetRange(pilot, second);
        workshop(pilot);
        pvpExplosion(pilot);
        yellowSpawn(pilot);
        checkMinimap();
        check(!state.gameOver && errors == 0, "Game over or errors logged: " + errors);
        System.out.printf("PASS %s ticks=%d markers=%d%n", mode, (long) state.tick, state.markers.size());
    }

    // Use the real Call -> Net.send path, without a socket or client snapshot stream.
    // The engine throttles sync by wall time, so pace comparisons at 60 Hz.
    private static final class PacketProbe extends Net {
        private long next;
        private String phase;
        private int tick, count, bytes, peak, peakBytes, frame, size;
        private final java.io.ByteArrayOutputStream payload = new java.io.ByteArrayOutputStream();
        private final arc.util.io.Writes output = new arc.util.io.Writes(new java.io.DataOutputStream(payload));

        PacketProbe() { super(null); }
        @Override public boolean active() { return true; }
        @Override public boolean server() { return true; }
        @Override public boolean client() { return false; }

        @Override public void send(Object message, boolean reliable) {
            payload.reset();
            ((mindustry.net.Packet)message).write(output);
            count++;
            bytes += payload.size();
            peak = Math.max(peak, ++frame);
            size += payload.size();
            peakBytes = Math.max(peakBytes, size);
        }

        void start(String name) {
            if (phase != null) {
                System.out.printf("%-12s ticks=%d calls=%d bytes=%d peak=%d peakBytes=%d%n",
                    phase, tick, count, bytes, peak, peakBytes);
            }
            phase = name;
            count = bytes = peak = peakBytes = tick = 0;
        }

        void beforeTick() {
            long now = System.nanoTime();
            if (next == 0 || now - next > 34_000_000L) next = now;
            if (now < next) java.util.concurrent.locks.LockSupport.parkNanos(next - now);
            next += 16_666_667L;
            tick++;
            size = frame = 0;
        }
    }

    private static void measure(String scenario) {
        var meter = new PacketProbe();
        net = meter;
        var a = pilot("A");
        var b = pilot("B");
        meter.start("boot");
        if (scenario.equals("sync")) {
            tick(mode.equals("wp") ? 300 : 60);
            meter.start("idle");
            tick(460);
            meter.start("hub");
            var hub = new Panel(227, 258, 1);
            hub.press(a, -6.25f, 9);
            hub.field(a, 0);
            hub.keys(a, "7.5=");
            rates(Team.sharded, 7.5f, 1, 5, 1, 1, 1, 1, 1);
            meter.start("bay");
            move(b, 295, 387);
            var bay = new Panel(311.5f, 409, 6);
            bay.press(b, 23.5f, 20.5f);
            bay.page(1);
            meter.start("keypads");
            together(a, 211, 263, b, 295.5f, 414);
            tick(50);
            meter.start("leave");
            move(b, 224, 213);
            tick(170);
        } else if (scenario.equals("bulk")) {
            tick(210);
            meter.start("kilns");
            concurrentKilns(a, b);
            meter.start("gallery");
            gallery(a);
            meter.start("setup");
            tick(30);
            var ore = (Floor)content.block("dp-ore-doralia-normal");
            for (int y0 : new int[]{16, 120, 224, 328}) {
                for (int y = y0; y < y0 + 2; y++) {
                    for (int x = 16; x < 432; x++) world.tile(x, y).setOverlay(ore);
                }
            }
            meter.start("purge");
            click(a, 217.5f, 249);
            tick(540);
            check(cell(1, 11, 23) == 0, "Purge incomplete");
            meter.start("setup");
            tick(30);
            for (int i = 0; i < 8; i++) {
                int x0 = 182 + i / 4 * 46, y0 = 24 + i % 4 * 38;
                for (int x = 0; x < 38; x++) for (int y = 0; y < 32; y++) {
                    if (x == 0 || x == 37 || y == 0 || y == 31) world.tile(x0 + x, y0 + y).setFloor(Blocks.sand.asFloor());
                }
            }
            meter.start("paving");
            click(a, 236, 249);
            tick(290);
            meter.start("setup");
            move(a, 295, 387);
            move(b, 375, 387);
            for (int x0 : new int[]{276, 356}) {
                for (int x = x0; x < x0 + 72; x++) for (int y = 356; y < 365; y++) {
                    var t = world.tile(x, y);
                    t.setFloor(Blocks.basalt.asFloor());
                    t.setOverlay(Blocks.oreCopper);
                    t.setBlock(Blocks.copperWall, Team.get(x0 == 276 ? 10 : 11), 0);
                }
            }
            meter.start("two-bays");
            together(a, 284.5f, 354f, b, 364.5f, 354f);
            tick(260);
            for (int x0 : new int[]{276, 356}) {
                for (int x = x0; x < x0 + 72; x++) for (int y = 356; y < 365; y++) {
                    var t = world.tile(x, y);
                    var floor = (x | y) % 8 == 0 ? Blocks.darkPanel2 : Blocks.darkPanel3;
                    check(t.block() == Blocks.air && t.overlay() == Blocks.air && t.floor() == floor, "Bay restore " + t);
                }
            }
        } else if (scenario.equals("erase")) {
            tick(260);
            meter.start("local-ui");
            localRangeRecovery(a);
            check(meter.count == 0, "Client painting caused traffic");
            meter.start("64x64");
            checkSweep(a, b);
        } else {
            throw new IllegalArgumentException("Choose -Dharbor.probe=sync, bulk, erase or join");
        }
        meter.start(null);
        check(errors == 0 && !state.gameOver, "Packet check reported errors or game over");
    }

    // Recreate the late-join world stream. No socket or desktop profile is used.
    private static void joinSnapshot() throws Exception {
        net = new PacketProbe();
        var p = pilot("A");
        var other = pilot("B");
        tick(267);
        click(p, 312, 114.6f);
        click(p, 289, 111.4f);
        click(p, 245, 249);
        var light = (LightBuild)world.build(198, 258);
        light.color = 0x2488ea98;
        tick(21);
        int rgba = state.rules.ambientLight.rgba();
        int unitId = p.unit().id;
        int markerCount = state.markers.size();
        check(pulse(5) == 1 && other.unit() != p.unit(), "Snapshot setup failed");
        var snapshot = new java.io.ByteArrayOutputStream();
        mindustry.net.NetworkIO.writeWorld(p, snapshot);
        net = new Net(null) {
            @Override public boolean active() { return true; }
            @Override public boolean server() { return false; }
            @Override public boolean client() { return true; }
            @Override public void send(Object message, boolean reliable) {
                throw new IllegalStateException("Unexpected client send " + message);
            }
        };
        netClient = new NetClient();
        player = Player.create();
        logic.reset();
        mindustry.net.NetworkIO.loadWorld(new java.io.ByteArrayInputStream(snapshot.toByteArray()));
        check(state.data.getMissingAssets().isEmpty() && state.markers.size() == markerCount, "Snapshot import");
        state.set(GameState.State.playing);
        ((SteppedApp)Core.app).posted();
        var owned = Groups.unit.getByID(unitId);
        check(owned != null, "Lost local unit");
        player.unit(owned);
        var client = logicVars.get("@client", true);
        client.isobj = false;
        client.numval = 1;
        // GlobalVars owns this read-only value. Set the constant as the render thread would.
        logicVars.get("@clientUnit", true).setconst(owned);
        check(logicAt(10, 2).executor.optionalVar("eu0").obj() == owned, "Lost armed unit in transit");
        var boards = List.of(logicAt(5, 2), logicAt(7, 2), logicAt(12, 3), logicAt(10, 2), logicAt(4, 2));
        for (int i = 0; i < 40; i++) for (var board : boards) board.updateTile();
        seText(5106, "2/4");
        seText(5108, ">crawler<");
        point(player, 325, 123, true);
        for (int i = 0; i < 6; i++) for (var board : boards) board.updateTile();
        seText(7006, "1×1");
        for (int i = 5000; i <= 5147; i++) state.markers.remove(i);
        for (int i = 7001; i <= 7006; i++) state.markers.remove(i);
        var lamp = world.tile(198, 258);
        lamp.setBlock(Blocks.air);
        lamp.setBlock(Blocks.illuminator, Team.sharded, 0);
        point(player, 408, 208, true);
        for (int i = 0; i < 120; i++) for (var board : boards) board.updateTile();
        seText(7006, "64×64");
        seText(5108, ">crawler<");
        seText(5106, "2/4");
        checkMinimap();
        check(state.rules.ambientLight.rgba() == rgba && ((LightBuild)lamp.build).color == 0x2488ea98,
            "Remote lamp copy changed the tint");
        check(errors == 0, "Snapshot test errors " + errors);
        System.out.println("PASS network world reload, armed eraser, range page and remote lamp rebuild");
    }

    private static Player pilot(String name) {
        Player pilot = Player.create();
        pilot.team(Team.sharded);
        pilot.name = name;
        pilot.unit(UnitTypes.alpha.spawn(Team.sharded, 224 * 8, 218 * 8));
        pilot.set(pilot.unit());
        pilot.add();
        return pilot;
    }

    private static int dpTiles() {
        int n = 0;
        for (var t : world.tiles) {
            if (t.floor().name.startsWith("dp-") || t.overlay().name.startsWith("dp-") || t.block().name.startsWith("dp-")) n++;
        }
        return n;
    }

    private static void tick(int count) {
        for (int i = 0; i < count; i++) {
            if (net instanceof PacketProbe probe) probe.beforeTick();
            ((SteppedApp)Core.app).posted();
            Time.delta = 1;
            logic.update();
        }
    }

    // Drive only the player and the controlled unit. Let the game execute all UI logic.
    private static void point(Player p, float x, float y, boolean held) {
        p.unit().aimX = p.mouseX = x * 8;
        p.unit().aimY = p.mouseY = y * 8;
        p.unit().isShooting = p.shooting = held;
    }

    private static void aim(Player p, float x, float y, boolean held, int frames) {
        for (int i = 0; i < frames; i++) {
            point(p, x, y, held);
            tick(1);
        }
    }

    private static void click(Player p, float x, float y) {
        aim(p, x, y, false, 3);
        aim(p, x, y, true, 4);
        aim(p, x, y, false, 18);
    }

    private static void together(Player a, float ax, float ay, Player b, float bx, float by) {
        for (int frame = 0; frame < 25; frame++) {
            boolean down = frame >= 3 && frame < 7;
            point(a, ax, ay, down);
            point(b, bx, by, down);
            tick(1);
        }
    }

    // Top to bottom: backspace <, clear C, default D, maximum M, accept =, cancel X.
    private record Panel(float x, float y, int station) {
        private static final String KEYS = "789<456C123D0.M=";

        void press(Player p, float dx, float dy) { click(p, x + dx, y + dy); }
        void page(int expected) {
            checkMinimap();
            int actual = cell(station, 11, 30);
            check(actual == expected, "Station " + station + " page " + actual + " expected " + expected);
            int base = VIEW_BASE + 150 * station;
            check(state.markers.has(base) == (station == 1 || expected != 0), "Missing or stale station " + station);
            if (expected == 0 && station == 1) {
                check(state.markers.get(base + 10) instanceof TextureMarker logo && logo.texture.value != null,
                    "Public welcome logo missing");
            }
            int guardCodes = 0;
            var about = new StringBuilder();
            for (int i = 10; i < 64; i++) {
                var marker = state.markers.get(base + i);
                if (marker instanceof TextMarker text) about.append(text.text);
                if (marker instanceof TextureMarker tex && "dp-harbor-dpsg-130".equals(tex.texture.value)) guardCodes++;
            }
            if (expected == 3) {
                check(station == 1 && !state.markers.has(base + 64), "About page leaked into team UI or retained stock values");
                check(guardCodes == 1, "Expected a single plugin download QR on About");
                for (var line : List.of("多人沙盒", "天地不测，经纬为序。时日无度，晓暮为界。",
                    "DP 蓝图保护", GUARD_URL,
                    "主要作者", "贴图绘制", "地图制作", "Iliary艾铭   gpt6.3Astra",
                    "sage   Gemini4-Neon   芥子喵   秋叶星河", "Iliary艾铭   sage   gpt6.3Astra", "1103525264")) {
                    check(about.indexOf(line) >= 0, "Missing from About: " + line);
                }
            } else {
                check(guardCodes == 0 && about.indexOf(GUARD_URL) < 0 && about.indexOf("1103525264") < 0,
                    "About download or contact visible on station " + station + " page " + expected);
            }
            int slots = expected == 2 ? 25 : expected == 1 ? (station == 1 ? 12 : 8) : 0;
            for (int i = 0; i < slots; i++) {
                check(state.markers.get(base + 64 + i) instanceof TextMarker v && !v.text.isBlank(),
                    "Station " + station + " missing value " + i);
                if (expected == 2) check(state.markers.get(base + 11 + 2 * i) instanceof TextureMarker icon && icon.texture.value != null,
                    "Station " + station + " missing item " + i);
            }
        }
        void keyboard(boolean open) {
            checkMinimap();
            check((cell(station, 11, 0) > 0) == open, "Station " + station + " keyboard state expected open=" + open);
            for (int i = 0; i < 16; i++) {
                int id = KEYPAD_BASE + station * 50 + 17 + i;
                var marker = state.markers.get(id);
                if (!open) check(marker == null, "Stale key " + id);
                else check(marker instanceof TextMarker m && !m.text.isBlank()
                    && m.pos.x == (x + 8 * (i % 4) - 12) * 8 && m.pos.y == (y + 3.5f * (1 - i / 4)) * 8, "Invalid key " + id);
            }
        }
        void field(Player p, int i) {
            press(p, (i / 4 - 1) * 16, 5 - (i % 4) * 3);
            keyboard(true);
        }
        void item(Player p, int i) {
            press(p, (i % 5 - 2) * 10, 6 - (i / 5) * 2.75f);
            keyboard(true);
        }
        void keys(Player p, String keys) {
            for (char c : keys.toCharArray()) {
                if (c == 'X') {
                    press(p, 12, 7);
                    continue;
                }
                int k = KEYS.indexOf(c);
                check(k >= 0, "Unknown key " + c);
                press(p, -12 + 8 * (k % 4), 3.5f * (1 - k / 4));
            }
        }
        void set(Player p, int field, String value) {
            field(p, field);
            keys(p, value.equals("D") || value.equals("M") ? value : value + "=");
            keyboard(false);
        }
    }

    private static void move(Player p, int x, int y) {
        p.unit().set(x * 8, y * 8);
        p.unit().snapInterpolation();
        p.set(p.unit());
        p.snapInterpolation();
        tick(36);
    }

    private static int pulse(int index) {
        return cell(9, 2, index);
    }

    private static int cell(int x, int y, int index) {
        var cell = (MemoryBuild)world.build(x, y);
        var key = new LVar("key");
        var value = new LVar("value");
        key.setnum(index);
        cell.read(key, value);
        return value.numi();
    }

    private static List<String> exhibits() {
        var names = new ArrayList<String>();
        for (int y : new int[]{181, 196}) for (int center : new int[]{190, 210, 238, 258}) {
            for (int x = center - 6; x <= center + 6; x += 6) {
                var t = world.tile(x, y);
                check(t.isCenter() && t.block().name.startsWith("dp-") && t.team() == Team.sharded, "Missing exhibit " + x + "," + y);
                names.add(t.block().name);
            }
        }
        check(new HashSet<>(names).size() == 24, "Exhibit roster has duplicates");
        return names;
    }

    private static void scenery() {
        for (int side : new int[]{-1, 1}) for (int end : new int[]{-1, 1}) {
            int x = 224 + side * 16, y = 224 + end * 16;
            check(world.tile(x, y).block() == Blocks.illuminator &&
                world.tile(224 + side * 32, 224 + end * 4).block() == Blocks.illuminator,
                "Missing original quayside lights near " + x + "," + y);
            for (int i = 0; i < 4; i++) {
                var tile = world.tile(x + side * (i + 1), y - end * i);
                check(tile.block().name.equals("dp-ruined-parapet"), "Moved parapet at " + tile);
            }
        }
        for (int cross = -2; cross <= 2; cross++) {
            for (int along = -45; along <= 45; along++) {
                if (Math.abs(along) < 12) continue;
                dryLane(224 + along, 224 + cross);
                if (along >= -20 && along <= 20) dryLane(224 + cross, 224 + along);
            }
            for (int y = 171; y <= 203; y++) dryLane(224 + cross, y);
        }
        for (int left : new int[]{182, 228}) for (int bottom = 24; bottom <= 138; bottom += 38) {
            for (int y = bottom + 1; y < bottom + 31; y++) for (int x = left + 1; x < left + 37; x++) {
                var t = world.tile(x, y);
                check(t.block() == Blocks.air && t.floor().name.equals("dark-panel-3"), "Archive plot intruded at " + t);
            }
        }
        System.out.println("PASS five-tile entrances and eight unobstructed blueprint lots");
    }

    private static void dryLane(int x, int y) {
        var t = world.tile(x, y);
        check(t.block() == Blocks.air && !t.floor().isLiquid, "Blocked road at " + x + "," + y);
    }

    private static void gallery(Player p) {
        var before = exhibits();
        for (int id = 7201; id <= 7246; id++) {
            check(state.markers.get(id) instanceof TextMarker m && m.text != null && !m.text.isBlank(), "Missing label " + id);
        }
        // Simulate the local unit in the headless game. Marker text only, no rendering.
        var local = logicVars.get("@clientUnit", true);
        Object saved = local.objval;
        local.objval = p.unit();
        for (int id = 7208; id <= 7243; id += 5) {
            var summary = (TextMarker)state.markers.get(id);
            var original = summary.text;
            var details = new HashSet<String>();
            for (int j = 1; j <= 3; j++) {
                var name = (TextMarker)state.markers.get(id + j);
                aim(p, name.pos.x / 8f, summary.pos.y / 8f + 4.84f, false, 15);
                check(!summary.text.equals(original), "Missing hover text " + (id + j));
                details.add(summary.text);
            }
            aim(p, 224, 224, false, 15);
            check(details.size() == 3 && summary.text.equals(original), "Hover reset failed " + id);
        }
        local.objval = saved;
        click(p, 245, 249);
        check(pulse(5) > 0 && cell(1, 11, 25) > 0, "Eraser not armed");
        click(p, 190, 181);
        click(p, 258, 181);
        check(exhibits().equals(before), "Exhibit erased");
        var strip = world.tile(224, 190);
        check(strip.block() == Blocks.air, "Walkway obstructed");
        strip.setBlock(Blocks.copperWall, Team.sharded, 0);
        click(p, 224, 190);
        check(strip.block() == Blocks.air, "Eraser failed in public aisle");
        click(p, 245, 249);
        check(pulse(5) == 0, "Eraser still armed");

        // Exercise the public restore button with broken floors, one missing and one occupied exhibit.
        var floors = new ArrayList<Floor>();
        for (int y = 174; y <= 270; y++) for (int x = 179; x <= 269; x++) {
            var t = world.tile(x, y);
            floors.add(t.floor());
            if ((x * 23 + y * 7) % 21 == 0 && t.block() == Blocks.air) t.setFloor(Blocks.sand.asFloor());
        }
        // Verify the newly encoded char, hotrock and magmarock kinds in both restore paths.
        var hearth = List.of(world.tile(211, 434), world.tile(241, 434), world.tile(241, 435));
        var lining = List.of(Blocks.charr, Blocks.hotrock, Blocks.magmarock);
        for (int i = 0; i < hearth.size(); i++) {
            check(hearth.get(i).floor() == lining.get(i), "Incorrect initial furnace lining " + i);
            hearth.get(i).setFloor(Blocks.sand.asFloor());
        }
        var outsideQuay = world.tile(232, 421);
        var outsideFloor = outsideQuay.floor();
        outsideQuay.setFloor(Blocks.salt.asFloor());
        var flowers = world.tile(185, 268);
        var tree = world.tile(183, 237);
        check(flowers.block().name.equals("dp-ruin-flowers") && tree.block().name.equals("dp-coastal-tree"), "Scenery missing");
        flowers.setBlock(Blocks.air);
        tree.setBlock(Blocks.copperWall, Team.sharded, 0);
        var missing = world.tile(264, 181);
        var blocked = world.tile(258, 181);
        var expected = missing.block();
        int offset = blocked.block().size / 2;
        missing.setBlock(Blocks.air);
        blocked.setBlock(Blocks.air);
        var corner = world.tile(258 + offset, 181 + offset);
        corner.setBlock(Blocks.copperWall, Team.sharded, 0);
        int serial = pulse(6);
        click(p, 236, 249);
        tick(280);
        check(pulse(6) == serial + 1 && missing.block() == expected, "Restore failed");
        check(blocked.block() == Blocks.air && corner.block() == Blocks.copperWall, "Overwrote occupied exhibit");
        int k = 0;
        for (int y = 174; y <= 270; y++) for (int x = 179; x <= 269; x++) {
            check(world.tile(x, y).floor() == floors.get(k++), "Floor mismatch at " + x + "," + y);
        }
        for (int i = 0; i < hearth.size(); i++)
            check(hearth.get(i).floor() == lining.get(i), "Furnace floor not restored " + i);
        check(outsideQuay.floor() == Blocks.salt, "Harbor restore crossed the kiln perimeter");
        outsideQuay.setFloor(outsideFloor);
        check(flowers.block().name.equals("dp-ruin-flowers") && tree.block() == Blocks.copperWall, "Garden repair overwrote a player");
        tree.setBlock(Blocks.air);
        corner.setBlock(Blocks.air);
        click(p, 236, 249);
        tick(200);
        check(pulse(6) == serial + 2 && exhibits().equals(before), "Second restore failed");
        check(tree.block().name.equals("dp-coastal-tree"), "Tree not restored");
        System.out.println("PASS 24 exhibits, 46 signs, protected wings, gardens, aisle and 8827 floor cells");
    }

    private static void health(String stage) {
        for (int id : new int[]{1, 2, 3, 5, 6, 10, 11, 12, 13}) {
            float expected = id >= 10 || id == 1 ? MAX_HEALTH : 1;
            float actual = state.rules.blockHealth(Team.get(id));
            check(actual == expected, stage + " team " + id + " block health " + actual + " instead of " + expected);
        }
    }

    // The control panels display team multipliers. Effective construction speed also includes the global 5x.
    private static void rates(Team team, float... expected) {
        var r = team.rules();
        var actual = new float[]{r.blockHealthMultiplier, r.blockDamageMultiplier, r.buildSpeedMultiplier,
            r.unitHealthMultiplier, r.unitDamageMultiplier, r.unitBuildSpeedMultiplier, r.unitCostMultiplier, r.unitMineSpeedMultiplier};
        check(Arrays.equals(actual, expected), "Team " + team.id + " rates " + Arrays.toString(actual) + " expected " + Arrays.toString(expected));
        check(state.rules.buildSpeed(team) == 5 * expected[2] && state.rules.unitBuildSpeed(team) == expected[5],
            "Effective speed mismatch on team " + team.id);
    }

    private static void defaults() {
        for (int id : new int[]{1, 2, 3, 5, 6, 10, 11, 12, 13}) {
            rates(Team.get(id), id == 1 || id >= 10 ? MAX_HEALTH : 1, 1, 5, 1, 1, 1, 1, 1);
        }
    }

    private static LogicBuild logicAt(int x, int y) {
        return (LogicBuild)world.build(x, y);
    }

    private static void focus(Player p, float x, float y, boolean expected) {
        var local = logicVars.get("@clientUnit", true);
        Object saved = local.objval;
        local.objval = p.unit();
        try {
            aim(p, x, y, false, 5);
            checkMinimap();
            check(state.markers.has(17000) == expected && state.markers.has(17001) == expected,
                "Unexpected hover at " + x + "," + y + " for " + p.team());
            if (expected) {
                var e = logicAt(14, 3).executor;
                float dx = x - e.optionalVar("cx").numf(), dy = y - e.optionalVar("cy").numf();
                check(Math.abs(dx) <= e.optionalVar("w").numf() + 0.5f && Math.abs(dy) <= e.optionalVar("h").numf() + 0.5f,
                    "Misplaced hover at " + x + "," + y);
            }
        } finally {
            local.objval = saved;
        }
    }

    private static void feedback(Player p, Player other) {
        // Count requests instead of playing a sound on a headless server.
        var wp = logicAt(14, 3);
        var e = wp.executor;
        int[] sounds = {0};
        int index = -1;
        for (int i = 0; i < e.instructions.length; i++) {
            if (e.instructions[i] instanceof mindustry.logic.LExecutor.PlaySoundI s) {
                check(index < 0 && !s.positional, "Expected a single local UI sound");
                index = i;
            }
        }
        check(index >= 0 && wp.code.contains("@sfx-uiButton") && !wp.code.contains("sync "), "Local feedback source");
        var sound = e.instructions[index];
        var local = logicVars.get("@clientUnit", true);
        Object saved = local.objval;
        e.instructions[index] = ignored -> sounds[0]++;
        var hub = new Panel(227, 258, 1);
        try {
            local.objval = p.unit();
            focus(p, 227, 258, false);
            focus(p, 245.75f, 267, true);
            click(other, 208.25f, 267);
            check(sounds[0] == 0, "Heard another pilot's click");
            aim(p, 245.75f, 267, true, 3);
            check(sounds[0] == 1 && e.optionalVar("bright").bool(), "No click flash");
            aim(p, 245.75f, 267, true, 25);
            check(sounds[0] == 1 && !e.optionalVar("bright").bool(), "Held sound repeated or gold flash stuck");
            hub.page(3);
            focus(p, 215, 260, false);
            hub.press(p, -6.25f, 9);
            hub.page(1);
            for (int x : new int[]{205, 211, 217}) focus(p, x, 263, true);
            hub.field(p, 0);
            focus(p, 215, 261.5f, true);
            focus(other, 215, 261.5f, false);
            focus(p, 239, 265, true);
            hub.keys(p, "X");
            hub.press(p, 6.25f, 9);
            focus(p, 204, 264, true);
            focus(p, 208, 264, true);
            hub.press(p, -18.75f, 9);
            focus(p, 96, 272, true);
            focus(p, 88, 272, false);
            focus(p, 290, 167, true);
            focus(p, 295, 143, true);
            focus(p, 291, 149, false);
            focus(p, 351.5f, 86, true);
            focus(p, 379, 37, true);
        } finally {
            local.objval = saved;
            e.instructions[index] = sound;
        }
        tick(4);
        check(!state.markers.has(17000) && !state.markers.has(17001), "Cursor left a stale highlight");
        System.out.println("PASS local hover, click edge, keyboard owner, read-only areas, range and toolbar focus");
    }

    // UI markers share their world instance with the minimap. The furnace rings
    // and sparks are plain shapes and belong to the world view only.
    private static void checkMinimap() {
        var shown = state.markers.mapMarkers;
        int count = 0;
        for (var marker : state.markers) {
            if (marker.getClass() == ShapeMarker.class) {
                check(marker.minimap < 0, "Furnace FX leaked onto minimap");
                continue;
            }
            check(marker.world >= 0 && marker.minimap >= 0 && marker.minimap < shown.size
                && shown.get(marker.minimap) == marker, "Missing minimap marker " + marker);
            count++;
        }
        check(count > 0 && count == shown.size, "Stale or duplicate minimap markers");
    }

    private static void checkHubCore() {
        var core = world.build(224, 224);
        check(core != null && core.block == Blocks.coreCitadel && core.team == Team.sharded
            && core.x == 224 * 8 && core.y == 224 * 8, "Expected a centered yellow Citadel");
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++) {
            boolean inside = Math.abs(dx) <= 2 && Math.abs(dy) <= 2;
            check((world.build(224 + dx, 224 + dy) == core) == inside, "Citadel footprint at " + dx + "," + dy);
        }
        for (int x = 224; x <= 225; x++) for (int y = 232; y <= 233; y++) {
            check(world.tile(x, y).block() == Blocks.air, "Blocked north approach at " + x + "," + y);
        }
    }

    private static void yellowSpawn(Player pilot) {
        move(pilot, 224, 218);
        check(pilot.team() == Team.sharded, "Yellow respawn test setup");
        var old = Team.sharded.core();
        checkHubCore();
        check(old == world.build(224, 224), "Wrong yellow core");
        old.tile.setBlock(Blocks.air);
        tick(8);
        var core = Team.sharded.core();
        checkHubCore();
        check(core != old && core == world.build(224, 224) && Team.sharded.cores().size == 1,
            "Failed to rebuild a single yellow Citadel");
        pilot.unit().kill();
        tick(120);
        check(!pilot.dead() && pilot.team() == Team.sharded && pilot.unit().type == UnitTypes.incite
            && pilot.unit().spawnedByCore && pilot.unit().within(core, 5 * 8), "Wrong yellow respawn");
        System.out.println("PASS centered 5x5 Citadel, clear north approach, rebuild and Incite respawn");
    }

    private static void checkLampRebuild(boolean light, int expected) {
        var tile = world.tile(198, 258);
        int ambient = state.rules.ambientLight.rgba();
        tile.setBlock(Blocks.air);
        for (int i = 0; i < 20; i++) {
            tick(1);
            check(state.rules.lighting == light && state.rules.ambientLight.rgba() == ambient,
                "Ambient light changed after lamp removal, frame " + i + ": " + state.rules.ambientLight);
        }
        check(tile.build instanceof LightBuild lamp && lamp.color == expected, "Wrong replacement lamp color");
    }

    private static void checkLamps() {
        checkLampRebuild(false, 0xffffffff);
        var tile = world.tile(198, 258);
        ((LightBuild)tile.build).color = 0x2488ea98;
        tick(4);
        check(state.rules.lighting, "Custom ambient did not apply");
        checkLampRebuild(true, 0x2488ea98);
        int tint = state.rules.ambientLight.rgba();
        tile.setBlock(Blocks.air);
        tile.setBlock(Blocks.illuminator, Team.sharded, 0);
        tick(2);
        check(((LightBuild)tile.build).color == 0x2488ea98 && state.rules.ambientLight.rgba() == tint,
            "Same-tick lamp replacement took the default color");
        ((LightBuild)tile.build).color = 0xffffffff;
        tick(4);
        check(!state.rules.lighting, "No daylight after rebuilding the ambient lamp");
        var scene = world.tile(198, 266);
        ((LightBuild)scene.build).color = 0x64aeee80;
        tick(12);
        scene.setBlock(Blocks.air);
        tick(16);
        check(scene.build instanceof LightBuild lamp
            && lamp.color == 0x64aeee80 && !state.rules.lighting, "Scene lamp bled into global lighting");
        ((LightBuild)scene.build).color = 0xffe0b280;
        tick(12);
        System.out.println("PASS daylight, custom ambient tint and independent scene lamp after removal");
    }

    private static void checkHub(Player p, Player other) {
        var hub = new Panel(227, 258, 1);
        var core = Team.sharded.core();
        defaults();
        hub.page(0);
        hub.press(p, 18.75f, 9);
        hub.page(3);
        hub.press(p, -23, 6);
        hub.keyboard(false);
        hub.press(p, -18.75f, 9);
        hub.page(0);
        click(p, 208, 249);
        check(cell(3, 2, 0) == 1 && cell(1, 11, 22) == 1, "Ecology toggle did not reach gate");
        click(p, 208, 249);
        check(cell(3, 2, 0) == 0, "Ecology toggle did not reset");
        click(p, 208, 249);
        tick(25);
        check(cell(3, 2, 0) == 1 && cell(3, 2, 6) == 1, "Ecology did not start");
        var ore = (Floor)content.block("dp-ore-doralia-normal");
        for (int y : new int[]{50, 145, 300, 390}) world.tile(50, y).setOverlay(ore);
        world.tile(48, 51).setBlock(content.block("dp-activated-doralia"), Team.green, 0);
        int serial = cell(3, 2, 1);
        click(p, 217.5f, 249);
        check(cell(3, 2, 1) == serial + 1 && cell(1, 11, 23) == 1 && cell(3, 2, 0) == 0
            && cell(1, 11, 22) == 0, "Purge did not first close ecology");
        for (int band = 2; band <= 5; band++) check(cell(3, 2, band) == 1, "Unarmed band " + band);
        focus(p, 208, 249, false);
        world.build(198, 254).enabled = true;
        tick(5);
        check(!world.build(198, 254).enabled && cell(3, 2, 0) == 0, "Backup switch bypassed the purge lock");
        click(p, 208, 249);
        check(cell(3, 2, 0) == 0, "Hub reopened ecology mid-purge");
        click(p, 217.5f, 249);
        check(cell(3, 2, 1) == serial + 1, "Repeated purge restarted the sweep");
        hub.press(p, -6.25f, 9);
        hub.page(1);
        hub.field(p, 0);
        hub.keys(other, "8="); // Another pilot cannot type or submit the current entry.
        hub.keyboard(true);
        defaults();
        aim(p, 215, 261.5f, true, 46); // A held 7 must contribute just one digit.
        aim(p, 215, 261.5f, false, 18);
        hub.keys(p, "1<.5=");
        rates(Team.sharded, 7.5f, 1, 5, 1, 1, 1, 1, 1);
        hub.field(p, 0);
        hub.keys(p, "9X");
        rates(Team.sharded, 7.5f, 1, 5, 1, 1, 1, 1, 1);
        hub.set(p, 0, "M");
        hub.set(p, 5, "8C3");
        rates(Team.sharded, MAX_HEALTH, 1, 5, 1, 1, 3, 1, 1);
        for (int id : new int[]{2, 3, 5, 6, 10, 11, 12, 13}) {
            rates(Team.get(id), id >= 10 ? MAX_HEALTH : 1, 1, 5, 1, 1, 1, 1, 1);
        }
        hub.set(p, 8, "2");
        hub.set(p, 9, "1.5");
        hub.set(p, 10, "135");
        hub.set(p, 11, "60");
        check(state.rules.solarMultiplier == 2 && state.rules.dragMultiplier == 1.5f && state.rules.unitCap == 135
            && state.rules.lighting && Math.abs(state.rules.ambientLight.a - 0.6f) < 0.01f, "Global controls failed");
        checkLampRebuild(true, 0xffffffff);
        click(p, 227, 249);
        defaults();
        check(state.rules.solarMultiplier == 1 && state.rules.dragMultiplier == 1 && state.rules.unitCap == 64
            && !state.rules.lighting, "Global reset failed");
        hub.press(p, 6.25f, 9);
        hub.page(2);
        hub.item(p, 0);
        hub.keys(p, "123=");
        check(core.items.get(Items.copper) == 123, "Public stock edit failed");
        hub.press(p, -23, 6);
        check(core.items.get(Items.copper) == 0, "Public stock quick clear failed");
        hub.press(p, -23, 6);
        check(core.items.get(Items.copper) == core.storageCapacity, "Public stock quick fill failed");
        hub.press(p, 18.75f, 9);
        hub.page(3);
        aim(other, 225, 219, false, 1);
        aim(p, 224, 224, false, 860);
        hub.page(3);
        aim(p, 224, 224, false, 100);
        hub.page(0);
        hub.press(other, 6.25f, 9);
        hub.page(2);
        aim(other, 224, 224, false, 960);
        hub.page(0);
        hub.press(p, -23, 6);
        check(core.items.get(Items.copper) == core.storageCapacity, "Public panel did not time out");
        check(cell(1, 11, 23) == 0 && cell(3, 2, 0) == 0 && cell(3, 2, 6) == 0, "Purge left ecology running");
        for (int y : new int[]{50, 145, 300, 390}) check(world.tile(50, y).overlay() == Blocks.air, "Ore at " + y);
        check(world.tile(48, 51).block() == Blocks.air, "Activated Doralia survived");
        click(p, 208, 249);
        check(cell(3, 2, 0) == 1, "Ecology switch stuck after cleanup");
        click(p, 208, 249);
        System.out.println("PASS ecology shutdown before four-band purge, switch lockout and explicit restart");
        System.out.println("PASS four hub tabs, credits, public keypad, entry lock, global controls, inventory and timeout");
        System.out.println("PASS SchematicGuard URL in description and About, QR cleared on tab change and timeout");
    }

    private static void debug(Player p, Team team, Panel panel) {
        panel.page(0);
        panel.press(p, 23.5f, 20.5f);
        panel.page(1);
        float[] expected = {MAX_HEALTH, 1, 5, 1, 1, 1, 1, 1};
        for (int i = 0; i < 8; i++) {
            float value = i + 2.5f;
            panel.set(p, i, Float.toString(value));
            expected[i] = value;
            rates(team, expected);
        }
        panel.set(p, 5, "D");
        expected[5] = 1;
        rates(team, expected);
        panel.set(p, 0, "M");
        expected[0] = MAX_HEALTH;
        rates(team, expected);
        panel.press(p, -22, 5);
        expected[0] = 50;
        rates(team, expected);
        panel.press(p, -10, 5);
        expected[0] = MAX_HEALTH;
        rates(team, expected);
        panel.set(p, 2, "100");
        panel.set(p, 5, "100");
        expected[2] = expected[5] = 50;
        rates(team, expected);
        for (int i : new int[]{2, 5}) {
            int id = VIEW_BASE + 150 * panel.station + 64 + i;
            check(state.markers.get(id) instanceof TextMarker m && m.text.equals("50"), "Unclamped speed label");
        }
        panel.press(p, 6, -9);
        defaults();
        panel.set(p, 0, "6");
        panel.set(p, 5, "3.5");
        rates(team, 6, 1, 5, 1, 1, 3.5f, 1, 1);
        panel.press(p, 18, -9);
    }

    private static Unit cleanupTarget(Team team, int x, int y) {
        Unit target = UnitTypes.dagger.spawn(team, x * 8, y * 8);
        target.shield = 500;
        target.apply(StatusEffects.invincible, 3000);
        target.apply(StatusEffects.unmoving, 3000);
        return target;
    }

    private static boolean atHub(Player p) {
        return !p.dead() && p.team() == Team.sharded && p.unit().team == Team.sharded
            && p.unit().within(Team.sharded.core(), 2);
    }

    private static void attribution(Player a, Player b) {
        move(a, 300, 380);
        tick(35);
        var wall = world.tile(48, 42);
        a.selectedBlock = null;
        a.unit().addBuild(new mindustry.entities.units.BuildPlan(48, 42, 0, Blocks.copperWall));
        tick(2);
        check(atHub(a) && wall.block() == Blocks.air, "Instant wall without a selection did not return its sole pilot");
        tick(45);
        move(a, 36, 391);
        move(b, 44, 392);
        a.selectedBlock = b.selectedBlock = Blocks.copperWall;
        point(a, 48, 42, false);
        point(b, 48, 42, false);
        wall.setBlock(Blocks.copperWall, Team.crux, 0);
        tick(4);
        check(a.team() == Team.crux && b.team() == Team.crux && wall.block() == Blocks.air,
            "Ambiguous placement affected a pilot or left a wall");
        point(b, 49, 42, false);
        wall.setBlock(Blocks.copperWall, Team.crux, 0);
        tick(4);
        check(atHub(a) && b.team() == Team.crux && wall.block() == Blocks.air,
            "Unique matching PvP pilot did not return alone");
        a.selectedBlock = b.selectedBlock = null;
        move(b, 228, 218);
        tick(20);
        System.out.println("PASS instant wall, shared aim, unique aim, immediate yellow return");
    }

    private static boolean inKiln(Unit u) {
        return u.within(211 * 8, 434 * 8, 2 * 8) || u.within(237 * 8, 434 * 8, 2 * 8);
    }

    // Exercise real queue producers, relocation before death, and the consumer's safety checks.
    private static void kilns(Player p, int x, int y) {
        var side = p.team();
        var left = world.tile(211, 434);
        var right = world.tile(237, 434);
        for (var t : List.of(left, right)) {
            check(t.floor() == Blocks.charr && t.block() == Blocks.air, "Kiln mouth obstructed " + t);
            check(world.tile(t.x + 4, 435).floor() == Blocks.magmarock, "Missing refractory ring " + t);
            check(world.tile(t.x, 419).floor() == Blocks.deepwater, "Damaged containment moat " + t);
        }
        var wp = logicAt(13, 12).executor;
        var bystander = cleanupTarget(Team.sharded, 211, 438);
        var all = new ArrayList<Unit>();
        for (int i = 0; i < 4; i++) all.add(cleanupTarget(side, x + 12 + i * 10, y + 25));
        aim(p, x + 55, y - 2, true, 8);
        var held = all.stream().filter(u -> !u.dead()).toList();
        check(held.size() == 2 && all.stream().allMatch(HarborCheck::inKiln)
            && held.stream().filter(u -> u.within(left, 16)).count() == 1, "Expected one animation per kiln");
        var rescued = held.get(0);
        var moved = held.get(1);
        check(state.markers.has(17108) && wp.optionalVar("hotMask").numi() == 1
            && wp.optionalVar("leftDue").num() > state.tick && wp.optionalVar("rightDue").num() > state.tick,
            "Ignition did not match intake");
        var rescue = Player.create();
        rescue.team(side);
        rescue.unit(rescued);
        rescue.set(rescued);
        rescue.add();
        moved.set(230 * 8, 427 * 8);
        moved.snapInterpolation();
        aim(p, x + 55, y - 2, false, 32);
        check(rescued.isPlayer() && !rescued.dead() && !moved.dead()
            && !bystander.dead() && !p.dead(), "Kiln harmed an unrelated, relocated or player-controlled unit");
        tick(40);
        check(wp.optionalVar("hotMask").numi() == 0, "Kiln did not cool");
        rescue.clearUnit();
        rescue.remove();
        rescued.remove();
        moved.remove();
        bystander.remove();
        for (int i : new int[]{0, 2}) check(cell(13, 11, i) == 0, "Kiln slot not released " + i);
        System.out.println("PASS twin kilns, two animated units, immediate overflow, player takeover, bystander, relocation and cooldown");
    }

    private static void concurrentKilns(Player a, Player b) {
        var owners = new Player[]{a, b, pilot("C"), pilot("D")};
        int[] xs = {276, 356, 276, 356}, ys = {356, 356, 276, 276};
        for (int i = 0; i < 4; i++) {
            move(owners[i], xs[i] + 19, ys[i] + 31);
            check(owners[i].team() == Team.get(10 + i), "Concurrent cleanup missing owner " + i);
        }
        var targets = new ArrayList<Unit>();
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 48; j++) {
                targets.add(cleanupTarget(owners[i].team(), xs[i] + 10 + 6 * (j % 8), ys[i] + 7 + 4 * (j / 8)));
            }
        }
        var observer = cleanupTarget(Team.sharded, 237, 438);
        int clearedAt = 0;
        for (int frame = 1; frame <= 18; frame++) {
            for (int i = 0; i < 4; i++) point(owners[i], xs[i] + 55, ys[i] - 2, frame < 14);
            tick(1);
            check(targets.stream().filter(u -> u.dead() && !inKiln(u)).findAny().isEmpty(), "Death outside the kilns");
            check(targets.stream().filter(u -> !u.dead() && inKiln(u)).count() <= 2, "More than two animations");
            if (clearedAt == 0 && targets.stream().allMatch(HarborCheck::inKiln)) clearedAt = frame;
        }
        long dead = targets.stream().filter(Unit::dead).count();
        check(clearedAt > 0 && dead == 190 && cell(13, 11, 0) > 0 && cell(13, 11, 2) > 0,
            "Concurrent cleanup dead=" + dead + ", cleared=" + clearedAt);
        tick(46);
        check(targets.stream().allMatch(Unit::dead) && !observer.dead(), "Missed unit or harmed a bystander");
        observer.remove();
        for (Player owner : owners) {
            check(!owner.dead(), "Pilot killed by concurrent cleanup");
            move(owner, 224, 218);
            check(owner.team() == Team.sharded, "Failed to release player after cleanup");
        }
        for (int i = 2; i < 4; i++) {
            var u = owners[i].unit();
            owners[i].clearUnit();
            owners[i].remove();
            u.remove();
        }
        System.out.println("PASS four simultaneous clears, 192 moved in " + clearedAt + " ticks, 190 immediate + 2 animated");
    }

    private static void buildings(Player p, int slot, int xmin, int ymin, int xmax, int ymax) {
        var side = p.team();
        var e = logicAt(slot, 1).executor;
        check(e.optionalVar("side").numi() == side.id, "Wrong team on building patrol " + slot);
        var illegal = world.tile(54, 52);
        var slow = world.tile(58, 52);
        var publicWall = world.tile(62, 52);
        var aligned = world.tile(xmax - 1, ymin + 8);
        var straddle = world.tile(xmax, ymin + 12);
        var over = world.tile(xmin + 9, ymax);
        var corner = world.tile(xmin, ymin);
        int homeX = (int)(p.unit().x / 8), homeY = (int)(p.unit().y / 8);
        p.selectedBlock = Blocks.copperWallLarge;
        publicWall.setBlock(Blocks.copperWall, Team.sharded, 0);
        aligned.setBlock(Blocks.copperWallLarge, side, 0);
        corner.setBlock(Blocks.copperWall, side, 0);
        tick(4);
        check(p.team() == side && e.optionalVar("choice").obj() == Blocks.copperWallLarge,
            "Selection or safe edge failed " + slot);
        illegal.setBlock(Blocks.copperWallLarge, side, 0);
        straddle.setBlock(Blocks.copperWallLarge, side, 0);
        over.setBlock(Blocks.copperWallLarge, side, 0);
        tick(3);
        check(illegal.block() == Blocks.air && straddle.block() == Blocks.air && over.block() == Blocks.air,
            "Selected type or full footprint missed " + slot);
        check(atHub(p), "No immediate return to yellow " + slot);
        p.selectedBlock = null;
        tick(8);
        slow.setBlock(Blocks.graphitePress, side, 0);
        illegal.setBlock(Blocks.illuminator, side, 0);
        tick(50);
        check(slow.block() == Blocks.graphitePress && illegal.block() == Blocks.illuminator,
            "Patrol active on an empty team " + slot);
        move(p, homeX, homeY);
        tick(75);
        check(p.team() == side, "New pilot was blamed for an old building " + slot);
        check(slow.block() == Blocks.air && illegal.block() == Blocks.air, "Lost unselected mixed plan " + slot);
        check(publicWall.team() == Team.sharded && corner.team() == side && aligned.team() == side
            && aligned.block() == Blocks.copperWallLarge && side.core() != null, "Valid or foreign building removed " + slot);
        if (slot >= 6 && slot < 10) {
            check(world.tile(xmin + 35, ymax + 2).block() == Blocks.illuminator
                && world.tile(xmin + 4, ymin - 2).block() == Blocks.worldProcessor, "Private infrastructure swept " + slot);
        }
        check(side.data().buildings.contains(b -> b.block == Blocks.worldProcessor) || slot == 10,
            "Lost team logic " + slot);
        for (var t : List.of(publicWall, corner, aligned)) t.setBlock(Blocks.air);
    }

    private static void privateClear(Player p, Player other, int idx, Panel panel, int x, int y) {
        var team = p.team();
        var core = team.core();
        int bar = y - 2;
        int id = 3009 + 100 * idx;
        check(world.build(x + 6, bar) == null && state.markers.get(id) instanceof TextMarker button
            && button.text.contains("清舱") && button.pos.x == (x + 8.5f) * 8 && button.pos.y == bar * 8,
            "Stale physical clear switch or missing marker " + idx);
        var tile = world.tile(x + 22, y + 25);
        tile.setFloor(Blocks.basalt.asFloor());
        tile.setOverlay(Blocks.oreCopper);
        tile.setBlock(Blocks.copperWall, team, 0);
        var spare = world.tile(x + 30, y - 4);
        spare.setBlock(Blocks.copperWall, Team.sharded, 0);
        focus(other, x + 8.5f, bar, false);
        click(other, x + 8.5f, bar);
        focus(p, x + 8.5f, bar, true);
        aim(p, x + 1, bar, true, 4);
        aim(p, x + 8.5f, bar, true, 5);
        aim(p, x + 8.5f, bar, false, 25);
        click(p, x + 66, bar);
        panel.page(2);
        panel.item(p, 0);
        focus(p, x + 8.5f, bar, false);
        click(p, x + 8.5f, bar);
        panel.keyboard(true);
        panel.keys(p, "X");
        check(tile.block() == Blocks.copperWall && tile.overlay() == Blocks.oreCopper, "Non-owner, drag or modal cleared C" + (idx + 1));
        int inventory = core.items.total();
        var bot = cleanupTarget(team, x + 40, y + 22);
        aim(p, x + 8.5f, bar, true, 155);
        check(tile.block() == Blocks.air && tile.overlay() == Blocks.air && tile.floor() == Blocks.darkPanel3
            && bot.dead() && !p.dead() && p.team() == team && team.core() == core
            && spare.block() == Blocks.copperWall && core.items.total() == inventory, "Owner clear leaked or missed C" + (idx + 1));
        tile.setBlock(Blocks.copperWall, team, 0);
        aim(p, x + 8.5f, bar, true, 135);
        check(tile.block() == Blocks.copperWall, "Repeated clear while held " + idx);
        aim(p, x + 8.5f, bar, false, 10);
        tile.setBlock(Blocks.air);
        spare.setBlock(Blocks.air);
        panel.page(0);
    }

    private static void stock(Player p, Player other, int idx) {
        int x = 276 + 80 * (idx % 2), y = 356 - 80 * (idx / 2);
        int bar = y - 2;
        var team = Team.get(10 + idx);
        var panel = new Panel(x + 35.5f, y + 53, 6 + idx);
        move(p, x + 19, y + 31);
        check(p.team() == team, "Private bay not claimed");
        buildings(p, 6 + idx, x, y, x + 71, y + 71);
        defaults();
        var core = team.core();
        int cap = core.storageCapacity;
        var operator = content.item("dp-entangle-operator");
        if (core.items.total() > 0) click(p, x + 31, bar);
        check(core.items.total() == 0, "Failed to clear starting items");
        click(p, x + 31, bar);
        check(core.items.total() == 25 * cap && core.items.get(operator) == cap, "Fill missed DP items");
        click(p, x + 31, bar);
        check(core.items.total() == 0, "Clear failed");
        click(p, x + 66, bar);
        panel.page(2);
        for (int i = 0; i < 25; i++) {
            panel.press(p, (i % 5 - 2) * 10 - 3, 6 - (i / 5) * 2.75f);
            check(core.items.total() == (i + 1) * cap, "Wrong item slot " + i);
        }
        aim(p, panel.x + 17, panel.y - 5, true, 36);
        aim(p, panel.x + 17, panel.y - 5, false, 18);
        check(core.items.get(operator) == 0 && core.items.total() == 24 * cap, "Held click toggled repeatedly");
        panel.item(p, 24);
        panel.keys(p, "1200=");
        check(core.items.get(operator) == Math.min(1200, cap) && core.items.get(Items.copper) == cap, "Wrong item amount");
        panel.press(p, -6, -9);
        core.items.set(operator, 0);
        tick(70);
        check(core.items.get(operator) == cap, "Continuous fill missed DP");
        panel.item(p, 24);
        panel.keys(p, "6=");
        tick(80);
        check(core.items.get(operator) == 6 && core.items.get(Items.copper) == cap, "Automatic fill still active");
        panel.press(p, 18, -9);
        debug(p, team, panel);
        var target = cleanupTarget(team, x + 35, y + 19);
        aim(p, x + 55, bar, true, 5);
        check(inKiln(target) && !target.dead(), "Unit not moved before cleanup");
        aim(p, x + 55, bar, false, 60);
        check(target.dead() && !p.dead(), "Private cleanup missed unit or killed pilot");
        if (idx == 0) {
            kilns(p, x, y);
            var batch = new ArrayList<Unit>();
            for (int i = 0; i < 35; i++) batch.add(cleanupTarget(team, x + 14 + i % 7 * 5, y + 9 + i / 7 * 4));
            aim(p, x + 55, bar, true, 6);
            // Unanimated cleanup spans several ticks, even if the player releases the button.
            check(batch.stream().anyMatch(Unit::dead) && batch.stream().noneMatch(u -> u.dead() && !inKiln(u)),
                "Batch did not start inside the kilns");
            aim(p, x + 55, bar, false, 5);
            check(batch.stream().filter(Unit::dead).count() == 33 && batch.stream().allMatch(HarborCheck::inKiln),
                "Batch must move before killing all but two, dead=" + batch.stream().filter(Unit::dead).count());
            aim(p, x + 55, bar, false, 70);
            check(batch.stream().allMatch(Unit::dead) && !p.dead(), "Animated units survived cleanup");
            System.out.println("PASS 35 units, 33 immediate kills and 2 delayed");
        }
        privateClear(p, other, idx, panel, x, y);
        click(p, x + 43, bar);
        move(p, 235, 220);
        check(p.team() == Team.sharded, "Private bay did not release");
        core.items.set(operator, 0);
        tick(60);
        check(core.items.get(operator) == 0, "Auto-refill still active after exit");
        defaults();
        panel.page(0);
        System.out.println("PASS C" + (1 + idx) + " cap=" + cap + " stock, rates, owner-only clear, mixed plans and release");
    }

    // Execute C1 alone with client globals. Running a full tick here would also move the pilot on the server.
    private static void clientEdges(Unit unit, boolean blocked) {
        var guard = (LogicBuild)world.build(280, 354);
        var client = logicVars.get("@client", true);
        var local = logicVars.get("@clientUnit", true);
        boolean object = client.isobj;
        double flag = client.numval;
        Object original = local.objval;
        float x = unit.x, y = unit.y, vx = unit.vel.x, vy = unit.vel.y;
        try {
            client.isobj = false;
            client.numval = 1;
            local.objval = unit;
            for (int side = 0; side < 4; side++) {
                boolean horizontal = side < 2;
                int normal = side % 2 == 0 ? 1 : -1;
                float edge = (horizontal ? 276 : 356) + (normal > 0 ? 0 : 71);
                float inside = edge + normal * 2;
                float clamp = blocked ? edge - normal * 0.25f : inside;
                for (int direction : new int[]{1, -1}) {
                    float speed = direction * normal;
                    unit.set((horizontal ? inside : 312) * 8, (horizontal ? 392 : inside) * 8);
                    unit.vel.set(horizontal ? speed : 0.5f, horizontal ? 0.5f : speed);
                    guard.updateTile();
                    float expected = blocked && direction == 1 ? 0 : speed;
                    check(unit.x == (horizontal ? clamp : 312) * 8 && unit.y == (horizontal ? 392 : clamp) * 8
                        && unit.vel.x == (horizontal ? expected : 0.5f) && unit.vel.y == (horizontal ? 0.5f : expected),
                        "C1 client edge " + side + " blocked=" + blocked + " direction=" + direction
                        + " got " + unit.x / 8 + "," + unit.y / 8 + " velocity " + unit.vel);
                }
            }
        } finally {
            client.isobj = object;
            client.numval = flag;
            local.objval = original;
            unit.set(x, y);
            unit.vel.set(vx, vy);
        }
    }

    private static void checkIsolation(Player a, Player b) {
        Team first = Team.get(10), second = Team.get(11);
        clientEdges(b.unit(), false); // vacant
        move(a, 295, 384);
        clientEdges(a.unit(), false); // owner
        clientEdges(b.unit(), true);  // intruder
        System.out.println("PASS C1 client guard on four edges, normal and tangent velocities");
        move(b, 375, 384);
        check(a.team() == first && b.team() == second, "Two pilots cannot claim adjacent bays");
        together(a, 335, 429.5f, b, 415, 429.5f);
        var left = new Panel(311.5f, 409, 6);
        var right = new Panel(391.5f, 409, 7);
        together(a, left.x, 411, b, right.x, 411);
        left.keyboard(true);
        right.keyboard(true);
        together(a, left.x - 4, 405.5f, b, right.x - 4, 412.5f); // 2 and 8
        together(a, left.x + 12, 402, b, right.x + 12, 402);
        right.press(a, 6, 2); // No access to another bay.
        rates(first, MAX_HEALTH, 1, 5, 1, 1, 2, 1, 1);
        rates(second, MAX_HEALTH, 1, 5, 1, 1, 8, 1, 1);
        together(a, left.x + 16, 418, b, right.x + 16, 418);
        together(a, left.x + 20, 404, b, right.x - 20, 415);
        together(a, left.x - 4, 409, b, right.x - 12, 412.5f); // 5 and 7
        together(a, left.x + 12, 402, b, right.x + 12, 402);
        var operator = content.item("dp-entangle-operator");
        check(first.core().items.get(operator) == 5 && second.core().items.get(operator) == 0, "DP item interference");
        check(second.core().items.get(Items.copper) == 7 && first.core().items.get(Items.copper) == first.core().storageCapacity,
            "Copper interference");
        right.item(b, 0);
        right.keys(b, "9"); // Depart before confirming. The next visitor must not inherit this entry.
        move(b, 230, 218);
        right.keyboard(false);
        right.page(0);
        check(second.core().items.get(Items.copper) == 7, "Leaving confirmed an unfinished entry");
        rates(first, MAX_HEALTH, 1, 5, 1, 1, 2, 1, 1);
        rates(second, MAX_HEALTH, 1, 5, 1, 1, 1, 1, 1);
        move(a, 211, 218);
        defaults();
        System.out.println("PASS simultaneous C1/C2 rate and inventory entries, cross-bay ownership and release");
    }

    // Drain the same 25 item slots as the stock panel, then observe the next refill.
    private static void pvpCores(Block expected) {
        var slots = new ArrayList<Item>();
        for (int i = 0; i < 20; i++) slots.add(content.item(i));
        for (var id : List.of("crystal-thorium", "doralia", "einsteinium", "myriad-alloy", "entangle-operator")) {
            slots.add(Objects.requireNonNull(content.item("dp-" + id)));
        }
        for (int i = 0; i < PVP_TEAMS.length; i++) {
            var team = Team.get(PVP_TEAMS[i]);
            var core = team.core();
            check(core != null && team.cores().size == 1 && core.block == expected
                && core == world.build(55 + 80 * (i % 2), 391 - 80 * (i / 2)), "Missing " + expected + " for " + team);
            core.items.clear();
        }
        tick(40);
        for (int id : PVP_TEAMS) {
            var core = Team.get(id).core();
            for (var item : slots) {
                // Erekir and detector cores dispose of non-building materials during update.
                if (((CoreBlock)expected).incinerateNonBuildable && !item.buildable) continue;
                check(core.items.get(item) == core.storageCapacity, "PvP refill missed " + item + " on " + expected + " team " + id);
            }
        }
    }

    private static void fenceStep() {
        for (int x = 12; x <= 15; x++) logicAt(x, 1).updateTile();
    }

    private static void fence(Player p) {
        var bot = UnitTypes.flare.spawn(p.team(), 95 * 8, 352 * 8);
        tick(12);
        var pilot = p.unit();
        float x = pilot.x, y = pilot.y;
        // Isolate the four real processors from drag, AI and team switching.
        for (int edge = 0; edge < 4; edge++) {
            boolean horizontal = edge < 2;
            float sign = edge % 2 == 0 ? 1 : -1;
            float boundary = (horizontal ? 95.5f : 351.5f) - 77f * sign;
            float px = horizontal ? boundary + sign : 95;
            float py = horizontal ? 352 : boundary + sign;
            float vx = horizontal ? -sign * 0.8f : 0.45f, vy = horizontal ? 0.45f : -sign * 0.8f;
            pilot.set(px * 8, py * 8);
            pilot.vel.set(vx, vy);
            bot.set(px * 8, py * 8);
            bot.vel.set(vx, vy);
            fenceStep();
            float normal = horizontal ? bot.vel.x : bot.vel.y;
            float tangent = horizontal ? bot.vel.y : bot.vel.x;
            check(normal * sign > 0 && tangent == 0.45f && bot.x == px * 8 && bot.y == py * 8,
                "Fence missed a normal, changed the tangent or teleported team " + p.team() + " edge " + edge);
            check(pilot.vel.x == vx && pilot.vel.y == vy && pilot.x == px * 8 && pilot.y == py * 8,
                "Fence pushed player " + p.team());
        }
        float radius = bot.hitSize / 2f;
        for (int sx : new int[]{-1, 1}) for (int sy : new int[]{-1, 1}) {
            bot.set((95.5f + sx * 80) * 8, (351.5f + sy * 80) * 8);
            bot.vel.set(sx, sy);
            fenceStep();
            check(bot.vel.x * sx < 0 && bot.vel.y * sy < 0
                && bot.x == 95.5f * 8 + sx * (77 * 8 - radius) && bot.y == 351.5f * 8 + sy * (77 * 8 - radius),
                "Corner correction missed the hit radius: " + sx + ", " + sy);
        }
        bot.set(55 * 8, 271 * 8);
        bot.vel.set(0.5f, 6f);
        fenceStep();
        check(bot.x == 55 * 8 && bot.y == 274.5f * 8 + radius && bot.vel.x == 0.5f && bot.vel.y == 6f,
            "South correction changed speed along the fence or slowed an inbound unit");
        for (var pos : new float[][]{{92, 352}, {96, 346}, {95, 267.5f}, {95, 260}, {368, 132}, {211, 434}, {237, 434}}) {
            bot.set(pos[0] * 8, pos[1] * 8);
            bot.vel.set(0.5f, -0.5f);
            fenceStep();
            check(bot.vel.x == 0.5f && bot.vel.y == -0.5f && bot.x == pos[0] * 8 && bot.y == pos[1] * 8,
                "Fence reached an internal seam or another area");
        }
        // Index the real cargo unit before its AI looks for a tether.
        var carrier = content.unit("dp-matter-flow-carrier").spawn(p.team(), 65 * 8, 273 * 8);
        state.teams.updateTeamStats();
        carrier.vel.set(0, -2f);
        fenceStep();
        check(carrier.y == 273 * 8 && carrier.vel.y == -2f, "Fence pulled a logistics carrier");
        carrier.remove();
        pilot.set(x, y);
        pilot.vel.setZero();
        bot.remove();
    }

    private static void fenceMovement() {
        int oldCap = state.rules.unitCap;
        state.rules.unitCap = 512;
        var attackers = new ArrayList<Unit>();
        try {
            // Keep issuing southbound motion, including on the frames between roster passes.
            var walker = UnitTypes.dagger.spawn(Team.get(5), 70 * 8, 286 * 8);
            walker.controller(new mindustry.entities.units.AIController() {
                final arc.math.geom.Vec2 velocity = new arc.math.geom.Vec2();
                @Override public void updateUnit() { unit.moveAt(velocity.set(0, -unit.speed())); }
            });
            // Start the slower heavy airframe closer, so it also reaches the frame.
            attackers.add(UnitTypes.eclipse.spawn(Team.crux, 80 * 8, 290 * 8));
            var glint = content.unit("dp-glint");
            for (int i = 0; i < 512; i++) {
                var team = Team.get(PVP_TEAMS[i % PVP_TEAMS.length]);
                attackers.add(glint.spawn(team, (27 + i % 56 * 2.35f) * 8, (300 + i / 56 * 2) * 8));
            }
            for (var u : attackers) {
                var ai = new mindustry.ai.types.CommandAI();
                u.controller(ai);
                // The two outer columns approach the southern corners diagonally.
                float aimX = u.x < 28 * 8 ? 2 * 8 : u.x > 155 * 8 ? 189 * 8 : u.x;
                ai.commandPosition(new arc.math.geom.Vec2(aimX, 220 * 8));
            }
            attackers.add(walker);
            for (var u : attackers) {
                u.apply(StatusEffects.invincible, 600);
                u.apply(StatusEffects.disarmed, 600);
            }
            float[] low = new float[attackers.size()];
            Arrays.fill(low, Float.POSITIVE_INFINITY);
            boolean southwest = false, southeast = false;
            for (int frame = 0; frame < 270; frame++) {
                tick(1);
                for (int i = 0; i < attackers.size(); i++) {
                    var u = attackers.get(i);
                    float left = (u.x - u.hitSize / 2f) / 8, right = (u.x + u.hitSize / 2f) / 8;
                    float bottom = (u.y - u.hitSize / 2f) / 8;
                    low[i] = Math.min(low[i], bottom);
                    check(left >= 18.5f && right <= 172.5f, "Unit escaped across a side of the arena");
                    southwest |= bottom < 284 && left < 28;
                    southeast |= bottom < 284 && right > 163;
                }
            }
            check(southwest && southeast, "Flights missed one of the two southern corners");
            float lowest = Float.POSITIVE_INFINITY;
            for (int i = 0; i < attackers.size(); i++) {
                var u = attackers.get(i);
                check(u.isAdded() && low[i] < 284, "Unit did not reach the fence: " + u + " y=" + low[i]);
                check(low[i] >= 274.5f, "Unit crossed the south frame: " + u + " y=" + low[i]);
                lowest = Math.min(lowest, low[i]);
            }
            System.out.printf("PASS south fence: 512 glints, eclipse, dagger, 270 ticks, lowest hit edge=%.3f%n", lowest);
        } finally {
            for (var u : attackers) u.remove();
            state.rules.unitCap = oldCap;
            tick(12);
        }
    }

    private static void pvp(Player a, Player b) {
        int[] ids = PVP_TEAMS;
        var original = Team.crux.core();
        int last = -1, refills = 0;
        for (int frame = 0; frame < 72; frame++) {
            original.items.set(Items.copper, 0);
            tick(1);
            check(original == Team.crux.core(), "PvP core continuously replaced");
            if (original.items.get(Items.copper) == 0) continue;
            refills++;
            if (last >= 0) check(frame - last >= 29 && frame - last <= 32, "PvP refill interval " + (frame - last));
            last = frame;
        }
        check(refills >= 2, "Missing periodic PvP refill");
        for (int i = 0; i < ids.length; i++) {
            int x = 20 + 80 * (i % 2), y = 356 - 80 * (i / 2);
            var team = Team.get(ids[i]);
            var panel = new Panel(x + 35.5f, y + 53, 2 + i);
            move(a, x + 26, y + 33);
            check(a.team() == team && a.bestCore() == world.build(x + 35, y + 35), "PvP quadrant " + i);
            buildings(a, 2 + i, 14, 270, 177, 433);
            fence(a);
            focus(a, x + 59, y + 73.5f, true);
            click(a, x + 59, y + 73.5f);
            panel.page(1);
            panel.set(a, 0, "3.5");
            panel.set(a, 5, "2");
            for (int id : ids) {
                rates(Team.get(id), id == team.id ? 3.5f : 1, 1, 5, 1, 1, id == team.id ? 2 : 1, 1, 1);
            }
            panel.press(a, 6, -9);
            defaults();
            panel.press(a, 16, 9);
            panel.page(2);
            panel.item(a, 24);
            panel.keys(a, "16=");
            tick(70);
            check(team.core().items.get(content.item("dp-entangle-operator")) == 16, "PvP stock " + i);
            panel.press(a, -6, -9);
            tick(40);
            check(team.core().items.get(content.item("dp-entangle-operator")) == team.core().storageCapacity, "PvP resume " + i);
            panel.press(a, -6, -9);
            team.core().items.clear();
            tick(70);
            check(team.core().items.total() == 0, "PvP stop " + i);
            panel.press(a, 18, -9);
            var destroyed = team.core();
            destroyed.kill();
            tick(145);
            check(team.core() != destroyed && team.core() == a.bestCore(), "PvP core destruction " + i);
            pvpCores(Blocks.coreFoundation);
            if (i == 2) move(a, 55, 269);
            else move(a, 192, 320);
            check(a.team() == Team.sharded, "Pilot stuck in PvP quadrant " + i);
        }
        move(a, 55, 316);
        move(b, 135, 395);
        fenceMovement();
        aim(a, 112, 272, true, 45);
        aim(a, 112, 272, false, 36);
        pvpCores(Blocks.coreNucleus);
        var damaged = Team.crux.core();
        damaged.health /= 2;
        tick(4);
        check(damaged.health < damaged.maxHealth, "PvP damage should persist during combat");
        click(b, 80, 272);
        check(Team.crux.core() == damaged && damaged.health == damaged.maxHealth, "Manual core repair failed");
        var shore = world.tile(54, 390);
        shore.setFloor(Blocks.basalt.asFloor());
        shore.setOverlay(Blocks.oreCopper);
        var originalFloor = shore.floor();
        for (var type : new Block[]{Blocks.coreBastion, Blocks.coreCitadel, Blocks.coreAcropolis,
                content.block("dp-core-detector"), content.block("dp-core-marine"), Blocks.coreShard, Blocks.coreFoundation}) {
            click(b, 112, 272);
            tick(40);
            pvpCores(type);
            check(type.requiresWater ? shore.floor().isLiquid : shore.floor() == originalFloor, "PvP floor under " + type);
            if (type == Blocks.coreShard) {
                check(shore.overlay() == Blocks.oreCopper, "Water berth erased a mineral deposit");
                check(!a.dead() && a.unit().type == UnitTypes.alpha && a.team() == Team.get(5), "Failed to respawn after leaving water");
            }
            if (!type.name.startsWith("dp-")) continue;
            a.unit().kill();
            tick(120);
            var unit = a.unit();
            check(unit != null && unit.spawnedByCore && unit.type == ((CoreBlock)type).unitType
                && unit.within(Team.get(5).core(), 8), "Spawn failed on " + type);
            if (type.requiresWater) {
                for (int x = 54; x <= 57; x++) for (int y = 310; y <= 313; y++) {
                    check(world.tile(x, y).floor().isLiquid, "Incomplete water berth");
                }
                for (int frame = 0; frame < 45; frame++) {
                    unit.move(1, 0);
                    unit.snapInterpolation();
                    a.set(unit);
                    a.snapInterpolation();
                    tick(1);
                }
                check(a.unit() == unit && !a.dead() && unit.tileOn().floor().isLiquid && unit.tileOn().build == null,
                    "Water unit could not leave its core");
            }
        }
        var wall = world.tile(132, 310);
        wall.setBlock(Blocks.copperWall, Team.get(6), 0);
        var survivor = UnitTypes.dagger.spawn(Team.crux, 363 * 8, 125 * 8);
        survivor.apply(StatusEffects.unmoving, 600);
        var target = cleanupTarget(Team.crux, 46, 403);
        click(a, 96, 272);
        tick(350);
        check(wall.block() == Blocks.air && target.dead() && !a.dead() && !b.dead() && !survivor.dead(), "PvP reset overflow or missed wall");
        pvpCores(Blocks.coreFoundation);
        survivor.remove();
        System.out.println("PASS four arena patrols, outer normals, corners, tangents, pilots, seams and SE exclusion");
        idleArena(a, b);
        move(a, 224, 218);
        move(b, 230, 220);
        defaults();
        System.out.println("PASS four PvP slots, team rules, supply, eight core tiers, rebuild, manual and idle cleanup");
    }

    private static void idleArena(Player a, Player b) {
        move(a, 224, 218);
        move(b, 230, 220);
        move(a, 295, 387);
        move(b, 386, 52);
        var c = pilot("C");
        move(c, 51, 382);
        var walls = new ArrayList<>(List.of(world.tile(14, 270), world.tile(177, 270), world.tile(14, 433), world.tile(177, 433)));
        for (int i = 0; i < PVP_TEAMS.length; i++) {
            var team = Team.get(PVP_TEAMS[i]);
            walls.get(i).setBlock(Blocks.copperWall, team, 0);
            for (int dx = 0; dx < 12; dx++) for (int dy = 0; dy < 10; dy++) {
                var tile = world.tile(20 + 80 * (i % 2) + dx, 356 - 80 * (i / 2) + dy);
                tile.setBlock(Blocks.copperWall, team, 0);
                walls.add(tile);
            }
        }
        var seam = world.tile(95, 385);
        seam.setBlock(Blocks.copperWall, Team.sharded, 0);
        var outer = world.tile(178, 339);
        var ore = world.tile(72, 384);
        ore.setFloor(Blocks.basalt.asFloor());
        ore.setOverlay(Blocks.oreCopper);
        ore.setBlock(Blocks.copperWallLarge, Team.get(6), 0);
        var target = cleanupTarget(Team.crux, 46, 403);
        target.apply(StatusEffects.disarmed, 6000);
        target.apply(StatusEffects.unmoving, 6000);

        // NW occupancy follows pilots, including respawn and remote control across quadrants.
        c.unit().kill();
        tick(110);
        check(c.team() == Team.crux && !c.dead() && c.unit().spawnedByCore && c.unit().within(Team.crux.core(), 40),
            "PvP pilot did not respawn");
        var remote = UnitTypes.flare.spawn(Team.crux, 135 * 8, 385 * 8);
        mindustry.input.InputHandler.unitControl(c, remote);
        tick(950);
        check(c.unit() == remote && c.team() == Team.crux && walls.stream().allMatch(t -> t.block() == Blocks.copperWall),
            "Other quadrants cleared while a pilot was still in PvP");
        move(c, 224, 218);
        tick(830);
        check(state.markers.get(4004) instanceof TextMarker timer && !timer.text.isBlank(), "Missing idle countdown");
        check(walls.stream().allMatch(t -> t.block() == Blocks.copperWall), "Early idle reset");
        move(c, 95, 388);
        check(!state.markers.has(4004), "Stale countdown after re-entry");
        tick(950);
        check(c.team() == Team.sharded && walls.stream().allMatch(t -> t.block() == Blocks.copperWall),
            "Returning yellow pilot between quadrants did not cancel idle reset");
        move(c, 41, 380);
        click(c, 79, 429.5f);
        new Panel(55.5f, 409, 2).press(c, -6, -9);
        Team.crux.core().items.clear();
        NetServer.onDisconnect(c, "test");
        tick(10);
        // No active roster: building patrol must sleep. The separate idle sweep remains NW-only.
        outer.setBlock(Blocks.copperWall, Team.crux, 0);
        tick(880);
        check(Team.crux.core().items.total() == 0 && walls.stream().allMatch(t -> t.block() == Blocks.copperWall),
            "Supply override lost or cleanup started before 900 idle ticks");
        // Interrupt a sweep in progress. A new vacancy must grant another full grace period.
        var visitor = pilot("D");
        for (int i = 0; i < 90 && walls.stream().allMatch(t -> t.block() == Blocks.copperWall); i++) tick(1);
        move(visitor, 95, 388);
        long remaining = walls.stream().filter(t -> t.block() == Blocks.copperWall).count();
        check(remaining > 0 && remaining < walls.size(), "Expected a partially cleared arena");
        tick(920);
        check(walls.stream().filter(t -> t.block() == Blocks.copperWall).count() == remaining, "Cleanup continued after re-entry");
        move(visitor, 224, 218);
        tick(850);
        check(walls.stream().filter(t -> t.block() == Blocks.copperWall).count() == remaining, "Old deadline reused after re-entry");
        tick(400);
        NetServer.onDisconnect(visitor, "test");
        check(!state.markers.has(4004), "Stale countdown after cleanup");
        check(walls.stream().allMatch(t -> t.block() == Blocks.air) && ore.block() == Blocks.air, "Idle reset missed PvP walls");
        check(seam.block() == Blocks.copperWall && outer.block() == Blocks.copperWall && target.isAdded() && !target.dead()
            && ore.floor() == Blocks.basalt && ore.overlay() == Blocks.oreCopper, "Idle reset damaged protected objects or terrain");
        check(a.team() == Team.get(10) && b.team() == Team.get(14) && !a.dead() && !b.dead(), "Idle PvP reset escaped NW");
        pvpCores(Blocks.coreFoundation);
        seam.setBlock(Blocks.air);
        outer.setBlock(Blocks.air);
        remote.remove();
        target.remove();
    }

    /** Inventory explosions must actually run, including posted tile damage. */
    private static void pvpExplosion(Player pilot) {
        move(pilot, 224, 218);
        pvpCores(Blocks.coreFoundation);
        var first = Team.crux.core();
        var third = Team.get(5).core();
        var neighbour = Team.get(3).core();
        check(state.rules.damageExplosions && first.items.total() == 225000, "Full-stock test setup");
        first.kill();
        tick(8);
        third.kill();
        // The shared rebuild button is pressed during the first core's blast.
        click(pilot, 80, 272);
        tick(23);
        check(Team.crux.core() == null && Team.get(5).core() == null, "Respawned into a blast");
        neighbour.items.clear();
        tick(9);
        var replacement = Team.crux.core();
        check(replacement != null && replacement != first && replacement.items.total() == 0
            && Team.get(5).core() == null, "Independent rebuild timers failed");
        tick(32);
        var later = Team.get(5).core();
        check(later != null && later != third && later.items.total() == 0
            && replacement.items.total() == 0, "Supply returned during recovery");
        check(neighbour == Team.get(3).core() && neighbour.items.get(Items.copper) == neighbour.storageCapacity,
            "A blast in another quadrant suspended supply");
        tick(28);
        check(replacement.items.total() == 225000 && later.items.total() == 0, "Independent supply timers failed");
        tick(210);
        check(Team.crux.core() == replacement && Team.get(5).core() == later
            && later.items.total() == 225000, "Chain of inventory explosions");
        // A premature bulk-load request must not cancel the queued automatic fill.
        move(pilot, 26, 363);
        var panel = new Panel(55.5f, 409, 2);
        click(pilot, 79, 429.5f);
        panel.page(1);
        replacement.kill();
        tick(68);
        var retry = Team.crux.core();
        check(retry != null && retry.items.total() == 0 && !pilot.dead(), "Bulk retry setup");
        panel.press(pilot, -18, -9);
        check(retry.items.total() == 0, "Manual fill bypassed the safety window");
        tick(55);
        check(retry == Team.crux.core() && retry.items.total() == 225000, "Early manual click cancelled automatic fill");
        System.out.println("PASS simultaneous full-stock PvP explosions, staggered respawns and premature manual fill");
    }

    private static void workshop(Player p) {
        move(p, 61, 151);
        var target = cleanupTarget(Team.sharded, 46, 132);
        var wall = world.tile(52, 145);
        wall.setBlock(Blocks.copperWall, Team.sharded, 0);
        var button = world.build(93, 135);
        button.configTapped();
        tick(50);
        click(p, 55, 141); // Cancel the countdown.
        tick(950);
        check(wall.block() == Blocks.copperWall && !target.dead(), "Workshop cancellation failed");
        button.configTapped();
        tick(1100);
        check(wall.block() == Blocks.air && target.dead() && !p.dead(), "Workshop cleanup failed");
        System.out.println("PASS B1 cleanup countdown, cancel and pilot protection");
    }

    private static void seText(int id, String text) {
        var m = (TextMarker)state.markers.get(id);
        check(m != null && m.text.contains(text), "SE " + id + " expected " + text + " found " + (m == null ? "-" : m.text));
    }

    private static void drag(Player p, int ax, int ay, int bx, int by) {
        aim(p, ax, ay, false, 3);
        aim(p, ax, ay, true, 4);
        aim(p, bx, by, true, 5);
        aim(p, bx, by, false, 4);
    }

    private static void drainEraser() {
        var wp = logicAt(10, 2).executor;
        for (int i = 0; i < 1600; i++) {
            tick(1);
            if (wp.optionalVar("pending").numi() == 0 && wp.optionalVar("resume").numi() == 0) {
                for (int j = 8; j < 14; j++) check(pulse(j) == pulse(0), "Outstanding terrain band " + j);
                return;
            }
        }
        throw new IllegalStateException("Eraser stuck " + wp.optionalVar("pending").numi() + "/"
            + wp.optionalVar("resume").numi() + " seq=" + pulse(0) + " acks="
            + java.util.stream.IntStream.range(8, 14).mapToObj(j -> Integer.toString(pulse(j))).toList());
    }

    private static void checkSweep(Player a, Player b) {
        click(a, 245, 249);
        click(b, 245, 249);
        check(pulse(5) == 2, "Eraser not armed for both pilots");
        var keep = world.tile(23, 23);
        var floors = new ArrayList<Floor>();
        keep.setBlock(Blocks.copperWall, Team.sharded, 0);
        for (int y = 24; y <= 87; y++) for (int x = 24; x <= 87; x++) {
            var tile = world.tile(x, y);
            floors.add(tile.floor());
            check(tile.block() == Blocks.air, "Fixture needs empty workshop " + x + "," + y + " " + tile.block());
            tile.setBlock(Blocks.copperWall, Team.sharded, 0);
            tile.setFloor(Blocks.basalt.asFloor());
            tile.setOverlay(Blocks.oreCopper);
        }
        var unit = cleanupTarget(Team.sharded, 41, 41);
        int before = pulse(0);
        drag(a, 87, 87, 4, 4);
        check(world.tile(87, 87).block() == Blocks.air && world.tile(24, 24).block() == Blocks.copperWall
            && world.tile(72, 72).block() == Blocks.copperWall, "Reverse sweep did not start at press corner");
        var parallel = world.tile(113, 137);
        var otherFloor = parallel.floor();
        parallel.setBlock(Blocks.copperWall, Team.sharded, 0);
        parallel.setFloor(Blocks.sand.asFloor());
        drag(b, 113, 137, 116, 140);
        drainEraser();
        check(pulse(0) > before && parallel.block() == Blocks.air && parallel.floor() == otherFloor,
            "Dropped second pilot or its floor restoration");
        check(keep.block() == Blocks.copperWall, "64-tile clamp overflow");
        keep.setBlock(Blocks.air);
        int i = 0;
        for (int y = 24; y <= 87; y++) for (int x = 24; x <= 87; x++) {
            var tile = world.tile(x, y);
            check(tile.block() == Blocks.air && tile.overlay() == Blocks.air && tile.floor() == floors.get(i++),
                "Failed 64x64 restore at " + x + "," + y + " got " + tile.block() + "/" + tile.overlay() + "/" + tile.floor());
        }
        tick(30);
        check(unit.dead() && !a.dead() && !b.dead(), "Wrong unit removal during erasure");
        for (int[] xy : new int[][]{{24,30,87,32},{87,34,24,32},{36,87,32,24},{34,24,39,87}}) {
            var start = world.tile(xy[0], xy[1]);
            var end = world.tile(xy[2], xy[3]);
            for (int y = Math.min(xy[1], xy[3]); y <= Math.max(xy[1], xy[3]); y++) {
                for (int x = Math.min(xy[0], xy[2]); x <= Math.max(xy[0], xy[2]); x++) {
                    world.tile(x,y).setBlock(Blocks.copperWall, Team.sharded, 0);
                }
            }
            drag(a, xy[0], xy[1], xy[2], xy[3]);
            check(start.block() == Blocks.air && end.block() == Blocks.copperWall, "Wrong sweep " + Arrays.toString(xy));
            drainEraser();
            check(end.block() == Blocks.air, "Missed last tile " + Arrays.toString(xy));
        }
        // A matching floor still needs an overlay clear. A protected core stays.
        var bare = world.tile(30, 33);
        bare.setBlock(Blocks.copperWall, Team.sharded, 0);
        bare.setOverlay(Blocks.oreCopper);
        drag(a, 30, 33, 30, 33);
        drainEraser();
        check(bare.block() == Blocks.air && bare.overlay() == Blocks.air, "Ore under a wall survived");
        var core = Team.sharded.core();
        drag(a, 218, 222, 235, 240);
        drainEraser();
        check(Team.sharded.core() == core, "Core erased");
        for (Block type : new Block[]{ Blocks.coreBastion, content.block("dp-core-detector") }) {
            var testCore = world.tile(35, 40);
            testCore.setBlock(type, Team.sharded, 0);
            var held = testCore.build;
            drag(a, 39, 44, 31, 36);
            drainEraser();
            check(held != null && testCore.build == held, "Erased " + type.name);
            testCore.remove();
        }
        var edge = world.tile(0, 120);
        var edgeFloor = edge.floor();
        edge.setBlock(Blocks.copperWall, Team.sharded, 0);
        edge.setFloor(Blocks.sand.asFloor());
        drag(a, 3, 119, -20, 121);
        drainEraser();
        check(edge.block() == Blocks.air && edge.floor() == edgeFloor, "Map edge clamp");
        int seq = pulse(0);
        drag(a, 237, 236, 281, 293);
        drag(a, 155, 251, 111, 289);
        drag(a, 209, 159, 218, 217);
        tick(20);
        check(pulse(0) == seq, "Partial erase across a protected area");
        click(a, 245, 249);
        click(b, 245, 249);
        check(pulse(5) == 0, "Eraser not released");
        System.out.println("PASS 4096 restored cells, 64x64 reverse drag, both axes, cross-band FIFO and exclusions");
    }

    // Join an already running lobby. A late client can lose any subset of its local UI
    // after the server has finished the initial marker passes. No input should be needed.
    private static void localRangeRecovery(Player p) {
        var frames = logicAt(5, 2);
        var range = logicAt(7, 2);
        var status = logicAt(12, 3);
        var erase = logicAt(10, 2);
        var client = logicVars.get("@client", true);
        var local = logicVars.get("@clientUnit", true);
        boolean obj = client.isobj;
        double flag = client.numval;
        Object original = local.objval;
        var slot = erase.executor.optionalVar("eu0");
        Object priorSlot = slot.obj();
        var screens = List.of(frames, range, status, erase);
        try {
            client.isobj = false;
            client.numval = 1;
            local.objval = p.unit();
            slot.setobj(p.unit());
            point(p, 326, 142, true);
            for (int i = 0; i < 4; i++) for (var screen : screens) screen.updateTile();
            seText(7006, "1×1");
            var labels = new HashMap<Integer, String>();
            int count = state.markers.size();
            for (int i = 5000; i <= 5147; i++) {
                if (state.markers.get(i) instanceof TextMarker t) labels.put(i, t.text);
                if (i != 5002) state.markers.remove(i);
            }
            check(labels.size() >= 30, "Incomplete SE panel before test");
            var kept = state.markers.get(5002);
            for (int i = 7001; i <= 7006; i++) state.markers.remove(i);
            point(p, 335, 149, true);
            for (int i = 1; i <= 94; i++) {
                for (var screen : screens) screen.updateTile();
                if (i == 13) seText(7006, "10×8");
            }
            for (int id : new int[]{5000, 5050, 5100, 5120, 5055, 5056, 5057, 5147, 7001, 7002, 7003, 7004, 7005}) {
                var marker = state.markers.get(id);
                check(marker != null && marker.world >= 0 && state.markers.worldMarkers.get(marker.world) == marker,
                    "Missing world layer " + id);
            }
            check(kept == state.markers.get(5002), "Replaced a healthy label");
            for (var label : labels.entrySet()) {
                var m = (TextMarker)state.markers.get(label.getKey());
                check(m != null && label.getValue().equals(m.text), "Stale SE label " + label.getKey()
                    + ": " + (m == null ? "-" : m.text) + " vs " + label.getValue());
            }
            check(state.markers.size() == count, "Marker count changed after repair");
            check(((TextureMarker)state.markers.get(5028)).texture.value == range.executor.optionalVar("selUnit").obj(),
                "Selection icon after repair");
            checkMinimap();
            seText(7006, "10×8");
            point(p, 410, 220, true);
            erase.updateTile();
            seText(7006, "64×64");
            point(p, 290, 305, false);
            erase.updateTile();
            seText(7006, "禁止擦除");
            slot.setobj(null);
            erase.updateTile();
            check(erase.executor.optionalVar("lDrag").numi() == 0, "Drag latch after disarm");
            System.out.println("PASS local range redraw, exact labels, minimap, in-flight eraser drag and forbidden preview");
        } finally {
            client.isobj = obj;
            client.numval = flag;
            local.objval = original;
            slot.setobj(priorSlot);
            point(p, 224, 218, false);
        }
    }

    private static void checkUnitPicker(Player p) {
        String[] units = ("dagger mace fortress scepter reign flare zenith eclipse "
            + "crawler atrax spiroct arkyid toxopid poly oct omura "
            + "dp-aleph dp-bet dp-gimel dp-glint dp-skim dp-wake dp-prelude dp-equinox "
            + "dp-therap dp-plantago dp-frontier dp-lilium dp-lycoris dp-nelumbo dp-centaurea dp-mygalix").split(" ");
        var range = logicAt(7, 2).executor;
        for (int page = 0; page < 4; page++) {
            seText(5106, (page + 1) + "/4");
            for (int slot = 0; slot < 8; slot++) {
                var unit = content.unit(units[page * 8 + slot]);
                check(unit != null && state.markers.get(5140 + slot) instanceof TextureMarker icon
                    && icon.texture.value == unit, "Wrong picker icon for " + units[page * 8 + slot]);
                click(p, 289 + 16 * (slot % 2), 111.4f - 3.2f * (slot / 2));
                check(range.optionalVar("selUnit").obj() == unit, "Wrong picker selection for " + unit.name);
                seText(5108 + slot, ">" + unit.name + "<");
            }
            click(p, 312, 114.6f);
        }
        click(p, 289, 108.2f);
        check(range.optionalVar("selUnit").obj() == UnitTypes.fortress, "Picker did not wrap back to Fortress");
        System.out.println("PASS 32 target icons, labels and selections across four pages");
    }

    private static void checkSe(Player p, Player other) {
        checkUnitPicker(p);
        var pad = new Panel(334, 140, 10);
        float[][] controls = {{295.5f,143.1f},{295.5f,140.3f},{290,135},{301,135},{298.5f,114.6f},{298.5f,164.4f}};
        String[] keys = {"17=", "2.37=", "2.75=", "12500=", "3=", "4="};
        int[] labels = {5016,5025,5020,5021,5106,5128};
        String[] values = {"17","2.4","2.75s","12.5k","3/4","4/6"};
        for (int i = 0; i < controls.length; i++) {
            click(p, controls[i][0], controls[i][1]);
            pad.keyboard(true);
            check(cell(10, 11, 0) == i + 1, "SE pad type " + i);
            if (i == 0) {
                pad.keys(other, "9=");
                pad.keyboard(true);
                seText(5016, "8");
            }
            pad.keys(p, keys[i]);
            pad.keyboard(false);
            seText(labels[i], values[i]);
        }
        click(p, 291, 143.1f);
        seText(5016, "16");
        click(p, 300, 143.1f);
        seText(5016, "17");
        click(p, 295.5f, 143.1f);
        pad.keys(p, "9X");
        seText(5016, "17");
        click(p, 285, 135);
        seText(5020, "2s");
        click(p, 296, 135);
        seText(5021, "20k");
        click(p, 301, 135);
        pad.keys(p, "10000000=");
        seText(5021, "10M");
        String[] names = "凋零 退火 同化 潜伏 回响 果因 芙蓉超速 共振 离弦 悬停解离 投弹减速 无敌 定身 电击 爆破".split(" ");
        int count = 0;
        for (int page = 4; page <= 6; page++) {
            seText(5128, page + "/6");
            for (int k = 0; k < 10 - page; k++) {
                seText(5130 + k, names[count++]);
                click(p, 287.5f + 11 * (k % 3), 161.4f - 3 * (k / 3));
                seText(5130 + k, "●");
            }
            click(p, 312, 164.4f);
        }
        seText(5125, "(15)");
        seText(5128, "1/6");
        click(p, 307.5f, 166.9f);
        seText(5125, "(0)");
        click(p, 287.5f, 161.4f);
        click(p, 307.5f, 166.9f);
        aim(p, 298.5f, 161.4f, true, 45);
        aim(p, 298.5f, 161.4f, false, 18);
        seText(5125, "(2)");
        click(p, 291, 153);
        click(p, 309, 141.7f);
        tick(30);
        var target = Groups.unit.find(u -> u.team == Team.crux && u.within(368 * 8,132 * 8,24 * 8));
        check(target != null && target.hasEffect(StatusEffects.overclock)
            && target.hasEffect(content.statusEffect("dp-annealed")), "SE status stack failed");
        var outside = UnitTypes.fortress.spawn(Team.crux, 375*8, 50*8);
        var custom = UnitTypes.fortress.spawn(Team.get(14), 392*8, 46*8);
        click(p, 306.5f, 153);
        tick(140);
        check(!outside.dead() && (custom.dead() || !custom.isAdded()) && (target.dead() || !target.isAdded()), "SE sweep bounds");
        check(inKiln(custom) && inKiln(target), "SE killed a unit in place");
        outside.remove();
        seText(5125, "(0)");
        System.out.println("PASS SE numeric keypad, presets, lock, 15 extra statuses, stack and safe removal");
    }

    private static void targetRange(Player a, Player b) {
        Team team = Team.get(14);
        var core = team.core();
        check(core != null && core == world.build(423, 24) && core.block == Blocks.coreNucleus && team.cores().size == 1,
            "Missing dedicated target core");
        move(a, 386, 52);
        buildings(a, 10, 353, 20, 427, 93);
        move(b, 407, 45);
        check(a.team() == team && b.team() == team && a.bestCore() == core && b.bestCore() == core, "Wrong target team");
        core.items.clear();
        core.health = 1;
        tick(45);
        check(core.health == core.maxHealth && core.items.total() == 25 * core.storageCapacity
            && core.items.get(content.item("dp-entangle-operator")) == core.storageCapacity, "Target refill or core protection failed");
        int emptyFrames = 0;
        for (int i = 0; i < 45; i++) {
            core.items.set(Items.copper, 0);
            tick(1);
            check(core == team.core(), "Core replaced while active");
            if (core.items.get(Items.copper) == 0) emptyFrames++;
        }
        check(emptyFrames > 35 && emptyFrames < 45, "Target refill interval " + emptyFrames);
        tick(45);
        check(core.items.get(Items.copper) == core.storageCapacity, "Copper refill failed");
        var old = a.unit();
        old.kill();
        tick(120);
        check(a.team() == team && !a.dead() && a.unit() != old && a.unit().spawnedByCore && a.unit().within(core, 5 * 8),
            "Pilot failed to respawn at target core");
        var pilot = a.unit();
        var other = b.unit();
        var wall = world.tile(396, 58);
        wall.setBlock(Blocks.copperWall, Team.sharded, 0);
        tick(90);
        check(wall.team() == team, "Target building did not convert");
        for (int i = 0; i < 3; i++) {
            var target = cleanupTarget(team, 403, 60);
            var reactor = world.tile(388, 69);
            if (i == 2) reactor.setBlock(Blocks.air);
            if (i == 0) click(b, 351.5f, 80.5f);
            if (i == 1) click(a, 351.5f, 86);
            if (i == 2) click(b, 306.5f, 153);
            tick(120);
            check(team.core() == core && team.cores().size == 1 && a.unit() == pilot && b.unit() == other
                && a.team() == team && b.team() == team && !a.dead() && !b.dead(), "Range reset lost core or pilots " + i);
            check(wall.block() == Blocks.air && target.dead(), "Range clear missed test wall or unit");
            if (i == 0) check(reactor.block() == Blocks.air && world.tile(368, 58).block() == Blocks.air, "Target clear failed");
            else check(reactor.block() == Blocks.thoriumReactor && reactor.team() == team && world.tile(368, 58).team() == team
                && world.tile(384, 58).team() == team, "Target layout failed to reset " + i);
        }
        move(a, 352, 64);
        check(a.team() == team, "Target boundary hysteresis failed");
        move(a, 339, 64);
        check(a.team() == Team.sharded && b.team() == team, "Pilot exit changed other team");
        move(b, 230, 220);
        check(b.team() == Team.sharded, "Second pilot did not leave target team");
        defaults();
        System.out.println("PASS team 14 respawn, stock, two pilots, target ownership, clear, target reset and full reset");
    }
}

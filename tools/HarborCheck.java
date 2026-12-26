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
            var tokens = token.matcher(l.code.replaceAll("\"[^\"]*\"", ""));
            while (tokens.find()) {
                var value = logicVars.get(tokens.group(), true);
                check(value != null && value.obj() != null, "Unresolved token " + tokens.group());
            }
        }
        check(processors == 77, "World processor count " + processors);
        if (mode.isEmpty()) mode = map.plainName().contains("世处版") ? "wp" : "direct";
        health("saved rules");
        int before = dpTiles();
        check(mode.equals("wp") && before == 0 || mode.equals("direct") && before > 0, "Unexpected static DP tile count " + before);
        if (mode.equals("direct")) exhibits();
        logic.play();
        Core.graphics = new arc.mock.MockGraphics() { public float getDeltaTime() { return 1f / 60f; } };
        tick(240);
        health("startup");
        pvpCores(Blocks.coreFoundation);
        check(world.tile(224,224).block() == Blocks.coreNucleus && world.tile(224,224).team() == Team.sharded, "Missing hub core");
        System.out.printf("Harbor %s %s processors=%d DP tiles=%d -> %d%n", Version.buildString(), mode, processors, before, dpTiles());
        scenery();
        Player pilot = pilot("A");
        tick(30);
        gallery(pilot);
        var second = pilot("B");
        checkHub(pilot, second);
        for (int i = 0; i < 4; i++) stock(pilot, i);
        checkIsolation(pilot, second);
        pvp(pilot, second);
        checkSe(pilot, second);
        targetRange(pilot, second);
        workshop(pilot);
        pvpExplosion(pilot);
        check(!state.gameOver && errors == 0, "Game over or errors logged: " + errors);
        System.out.printf("PASS %s ticks=%d markers=%d%n", mode, (long) state.tick, state.markers.size());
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
            int actual = cell(station, 11, 30);
            check(actual == expected, "Station " + station + " page " + actual + " expected " + expected);
            int base = VIEW_BASE + 150 * station;
            check(state.markers.has(base) == (station == 1 || expected != 0), "Missing or stale station " + station);
            if (expected == 0 && station == 1) {
                check(state.markers.get(base + 10) instanceof TextureMarker logo && logo.texture.value != null,
                    "Public welcome logo missing");
            }
            if (expected == 3) {
                check(station == 1 && !state.markers.has(base + 64), "About page leaked into team UI or retained stock values");
                var about = new StringBuilder();
                for (int i = 10; i < 64; i++) {
                    if (state.markers.get(base + i) instanceof TextMarker text) about.append(text.text);
                }
                for (var line : List.of("多人沙盒", "天地不测，经纬为序。时日无度，晓暮为界。",
                    "主要作者", "贴图绘制", "地图制作", "Iliary艾铭   gpt6.3Astra",
                    "sage   Gemini4-Neon   芥子喵   秋叶星河", "Iliary艾铭   sage   gpt6.3Astra", "1103525264")) {
                    check(about.indexOf(line) >= 0, "Missing from About: " + line);
                }
            } else if (station == 1) {
                check(!(state.markers.get(base + 22) instanceof TextMarker text && text.text.contains("1103525264")),
                    "About contact visible on a different page");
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
        int serial = cell(3, 2, 1);
        click(p, 217.5f, 249);
        check(cell(3, 2, 1) == serial + 1 && cell(1, 11, 23) == 1, "Ore purge did not start");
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
        check(cell(1, 11, 23) == 0, "Ore purge did not finish");
        System.out.println("PASS four hub tabs, credits, public keypad, entry lock, global controls, inventory and timeout");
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

    private static void stock(Player p, int idx) {
        int x = 276 + 80 * (idx % 2), y = 356 - 80 * (idx / 2);
        int bar = y - 2;
        var team = Team.get(10 + idx);
        var panel = new Panel(x + 35.5f, y + 53, 6 + idx);
        move(p, x + 19, y + 31);
        check(p.team() == team, "Private bay not claimed");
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
        check(target.within(446 * 8, 446 * 8, 2 * 8) && !target.dead(), "Unit not moved before cleanup");
        aim(p, x + 55, bar, false, 60);
        check(target.dead() && !p.dead(), "Private cleanup missed unit or killed pilot");
        if (idx == 0) {
            var batch = new ArrayList<Unit>();
            for (int i = 0; i < 35; i++) batch.add(cleanupTarget(team, x + 14 + i % 7 * 5, y + 9 + i / 7 * 4));
            aim(p, x + 55, bar, true, 6);
            check(batch.stream().filter(Unit::dead).count() == 3, "Full removal queue did not handle overflow");
            aim(p, x + 55, bar, false, 70);
            check(batch.stream().allMatch(Unit::dead) && !p.dead(), "Queued units survived cleanup");
        }
        click(p, x + 43, bar);
        move(p, 235, 220);
        check(p.team() == Team.sharded, "Private bay did not release");
        core.items.set(operator, 0);
        tick(60);
        check(core.items.get(operator) == 0, "Auto-refill still active after exit");
        defaults();
        panel.page(0);
        System.out.println("PASS C" + (1 + idx) + " cap=" + cap + " stock, refill, eight team rates, reset and release");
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
            move(a, 192, 320);
            check(a.team() == Team.sharded, "Pilot stuck in PvP quadrant " + i);
        }
        move(a, 55, 316);
        move(b, 135, 395);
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
        outer.setBlock(Blocks.copperWall, Team.crux, 0);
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
        tick(890);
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

    private static void checkSe(Player p, Player other) {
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
        check(custom.within(446*8,446*8,16) && target.within(446*8,446*8,16), "SE killed a unit in place");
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

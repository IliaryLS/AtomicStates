import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import mindustry.core.*;
import mindustry.game.MapMarkers;
import mindustry.game.MapObjectives.*;
import mindustry.game.Team;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.io.MapIO;
import mindustry.net.Net;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/**
 * Run WpMcvDisplayCheck P.msav [scripts/mcv-display-wp.mlog] with the v160.8 client and Arc headless.
 * Native logic, units, tiles and markers. Only the pilot sensors and peer role are simulated.
 * Loads in memory. Saves no map, connects to no server and does not test GPU rendering.
 */
public class WpMcvDisplayCheck implements ApplicationListener {
    static final int X = 80, Y = 120, BASE = 2_470_000;
    static final Team enemy = Team.get(14);
    Team owner = Team.get(6);
    static final String[] vehicles = {"dp-aleph", "dp-bet", "dp-gimel"};
    static final Set<String> displayOps = Set.of("set", "setrate", "op", "jump", "wait", "end", "stop",
        "sensor", "getblock", "query", "fetch", "read", "select", "lookup", "print", "printchar", "format",
        "localeprint", "packcolor", "unpackcolor", "makemarker", "setmarker", "effect");
    static final class Capture extends Net {
        boolean running, joining;
        Capture() { super(null); }
        @Override public boolean active() { return running; }
        @Override public boolean client() { return running && joining; }
        @Override public boolean server() { return running && !joining; }
        @Override public void send(Object packet, boolean reliable) {
            if (running) throw new AssertionError("display broadcast " + packet);
        }
    }
    static final Capture capture = new Capture();
    static String map, source;
    LogicBuild wp;
    Player pilot;
    Unit local;
    final ShapeMarker sentinel = new ShapeMarker();
    int tick;

    public static void main(String[] args) throws IOException {
        map = args[0];
        source = Files.readString(Path.of(args.length > 1 ? args[1] : "scripts/mcv-display-wp.mlog"));
        platform = new Platform(){};
        net = capture;
        new HeadlessApplication(new WpMcvDisplayCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message + " at tick " + tick + (wp == null ? "" :
            " pc=" + wp.executor.counter.numi() + " visible=" + state.markers.worldMarkers.size));
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/mcv-ui-" + System.nanoTime()));
            headless = true;
            loadLocales = false;
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic();
            netServer = new NetServer();
            netClient = new NetClient();
            var level = MapIO.createMap(new Fi(Path.of(map).toAbsolutePath().toFile()), true);
            world.loadMap(level, level.rules());
            state.rules = level.rules();
            check(!world.isInvalidMap() && !state.rules.disableWorldProcessors && owner.cores().isEmpty(), "need P fixture");
            Time.delta = 1;
            logicVars.update();
            state.markers = new MapMarkers();
            state.markers.add(BASE - 1, sentinel);
            pilot = Player.create();
            pilot.team(owner);
            pilot.add();
            clear();
            Tile tile = world.tile(X - 10, Y);
            tile.setBlock(worldProcessor, Team.sharded);
            wp = (LogicBuild) tile.build;
            install(source);
            run();
            System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }

    void install(String code) {
        wp.updateCode(code, false, null);
        wp.efficiency = 1;
        wp.accumulator = 0;
        var lines = code.lines().map(String::strip)
            .filter(line -> !line.isEmpty() && !line.startsWith("#") && !line.endsWith(":")).toList();
        check(wp.executor.initialized() && wp.executor.links.length == 0 && lines.size() <= 1000 &&
            lines.size() == wp.executor.instructions.length, "assembly or instruction limit");
        for (int i = 0; i < lines.size(); i++) {
            check(displayOps.contains(lines.get(i).split("\\s+", 2)[0]) &&
                !(wp.executor.instructions[i] instanceof mindustry.logic.LExecutor.NoopI), "unexpected opcode " + lines.get(i));
        }
    }

    void clear() {
        for (int x = X - 6; x <= X + 6; x++) for (int y = Y - 6; y <= Y + 6; y++) {
            Tile t = world.tile(x, y);
            t.setAir();
            t.setFloor(stone.asFloor());
        }
    }

    void drive(int size) {
        local = content.unit(vehicles[size - 3]).spawn(owner, X * tilesize, Y * tilesize);
        pilot.unit(local);
        pilot.set(local);
        aim(X, Y, false);
    }

    void aim(float x, float y, boolean hold) {
        local.aimX = x * tilesize;
        local.aimY = y * tilesize;
        local.isShooting = hold;
    }

    void advance(int frames) { advance(frames, 1); }

    void advance(int frames, int delta) {
        Time.delta = delta;
        capture.running = true;
        for (int n = 0; n < frames; n++) {
            tick += delta;
            state.tick = tick;
            logicVars.update();
            logicVars.get("@clientUnit", true).setconst(local);
            logicVars.set("@clientTeam", owner.id);
            logicVars.set("@time", tick * 1000.0 / 60);
            logicVars.set("@tick", tick);
            check(logicVars.get("@client", true).numi() == (capture.joining ? 1 : 0), "wrong simulation role");
            wp.updateTile();
        }
        capture.running = false;
        check(state.markers.get(BASE - 1) == sentinel, "foreign marker changed");
    }

    double number(String key) {
        var v = wp.executor.optionalVar(key);
        check(v != null, "missing display variable " + key);
        return v.num();
    }

    boolean visible(int offset) {
        var m = state.markers.get(BASE + offset);
        if (m == null) return false;
        check(m.minimap < 0, "marker appears on minimap " + offset);
        if (m.world < 0) return false;
        check(state.markers.worldMarkers.get(m.world) == m, "wrong marker index " + offset);
        return true;
    }

    void checkLayers() {
        try {
            var z = ObjectiveMarker.class.getDeclaredField("drawLayer");
            z.setAccessible(true);
            for (int id = 0; id <= 46; id++) {
                var marker = state.markers.get(BASE + id);
                if (marker == null) continue;
                float layer = z.getFloat(marker);
                check(layer > Layer.turretHeat && layer < Layer.groundUnit && layer < 58f,
                    "marker " + id + " outside turret-to-track gap at " + layer);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    void teamFrame(boolean fading) {
        checkLayers();
        int rgb = owner.color.rgba() >>> 8;
        var color = ((ShapeMarker)state.markers.get(BASE)).color;
        check((color.rgba() >>> 8) == rgb && color.a > 0 && (fading ? color.a < 1 : color.a == 1),
            "outline " + color + " for team " + owner.id + " expected " + owner.color);
        for (int id = 5; id <= 12; id++) {
            check(visible(id), "missing shoe " + id);
            var shoe = (LineMarker)state.markers.get(BASE + id);
            check(color.rgba() == shoe.color1.rgba() && color.rgba() == shoe.color2.rgba(), "shoe color " + id);
        }
    }

    void hidden() {
        for (int i = 0; i <= 46; i++) check(!visible(i), "stale local marker " + i);
        check(state.markers.worldMarkers.size == 1 && state.markers.size() == 1, "leaked IDs");
    }

    void border(int size, float x, float y) {
        check(visible(0), "no outline");
        var outline = (ShapeMarker)state.markers.get(BASE);
        float half = size == 4 ? 0.5f : 0;
        check(outline.pos.epsilonEquals((x + half) * tilesize, (y + half) * tilesize, .01f) &&
            outline.sides == 4 && outline.stroke == .84f && Math.abs(outline.radius - size * tilesize / Math.sqrt(2)) < .05,
            "bad " + size + "-tile outline " + outline.pos + " radius " + outline.radius);
    }

    void expect(int level, boolean allow, String condition) {
        advance(12);
        check(number("level") == level && number("canHold") == (allow ? 1 : 0),
            condition + " got level=" + number("level") + " canHold=" + number("canHold"));
        check(visible(0), "lost outline " + condition);
        int rgb = switch (level) { case 0 -> 0x80f2e1; case 1 -> 0xffc16b; default -> 0xff7771; };
        teamFrame(false);
        if (level > 0) {
            var label = (TextMarker)state.markers.get(BASE + 4);
            check(visible(4) && label.text.startsWith(level == 1 ? "[#ffc16b]" : "[#ff7771]"), "hint " + label.text);
        }
        int paints = 0;
        for (int i = 13; i <= 37; i++) if (visible(i)) {
            var mark = (ShapeMarker)state.markers.get(BASE + i);
            check((mark.color.rgba() >>> 8) == rgb && mark.color.a > 0 && mark.color.a < 1, "tile color " + condition);
            paints++;
        }
        check(level == 0 ? paints == 0 : paints > 0, "tile highlights " + condition);
    }

    void footprint(int size) {
        clear();
        drive(size);
        aim(X + 2, Y - 1, false);
        expect(0, true, "clear");
        border(size, X + 2, Y - 1);
        aim(X + 4, Y, false);
        advance(10);
        border(size, X, Y);
        aim(X, Y, true);
        var tile = world.tile(X, Y);
        tile.setBlock(conveyor, owner);
        expect(1, true, "friendly conveyor");
        check(tile.block() == conveyor && number("progress") > 0, "friendly belt should allow holding");
        for (var block : new Block[]{conveyor, payloadConveyor}) {
            check(!block.solid, "unexpected solid fixture " + block);
            tile.setAir();
            tile.setBlock(block, enemy);
            var building = tile.build;
            expect(block.size <= size - 2 ? 1 : 2, false, "enemy " + block + " for size " + size);
            advance(70);
            check(tile.build == building && number("progress") == 0 && !visible(1),
                "premature progress on enemy " + block);
        }
        tile.setAir();
        tile.setBlock(copperWall, owner);
        expect(2, false, "friendly wall");
        var blocks = new Block[]{copperWall, copperWallLarge, vault, foreshadow};
        for (int i = 1; i <= size - 1; i++) {
            var block = blocks[i - 1];
            check(block.size == i && block.solid, "unexpected fixture " + block);
            tile.setAir();
            tile.setBlock(block, enemy);
            float health = tile.build.health;
            aim(X, Y, true);
            expect(i <= size - 2 ? 1 : 2, false, "enemy size " + i);
            check(tile.build != null && tile.build.health == health && number("progress") == 0,
                "visual damage or premature deployment");
        }
        clear();
        tile.setFloor(deepwater.asFloor());
        expect(2, false, "deep water");
        aim(X, Y, false);
        local.set(0f, Y * tilesize);
        aim(0, Y, false);
        advance(10);
        check(number("level") == 2 && number("canHold") == 0, "map edge");
        local = null;
        advance(20);
        hidden();
        System.out.println("PASS size " + size + " near, remote, half-tile alignment, cover and crush limits");
    }

    void dense() {
        clear();
        drive(5);
        aim(X, Y, true);
        for (int i = -2; i <= 2; ++i) for (int j = -2; j <= 2; ++j) {
            world.tile(X + i, Y + j).setBlock(copperWall, i == j ? owner : enemy);
        }
        advance(20);
        int counted = 0;
        for (int id = 13; id <= 37; id++) {
            check(visible(id), "lost tile " + id);
            var paint = (ShapeMarker)state.markers.get(BASE + id);
            int dx = Math.round(paint.pos.x / tilesize) - X;
            int dy = Math.round(paint.pos.y / tilesize) - Y;
            check(Math.abs(dx) <= 2 && Math.abs(dy) <= 2, "tile outside footprint");
            check((paint.color.rgba() >>> 8) == (dx == dy ? 0xff7771 : 0xffc16b), "mixed tile color");
            counted |= 1 << (dx + 2 + (dy + 2) * 5);
        }
        check(counted == (1 << 25) - 1 && number("level") == 2 && !visible(1), "incomplete mixed footprint");
        clear();
        world.tile(X, Y).setBlock(copperWall, enemy);
        expect(1, false, "enemy wall after clearing");
        check(!visible(14) && number("progress") == 0, "stale warning or premature hold");
        world.tile(X, Y).setBlock(conveyor, owner);
        expect(1, true, "belt after wall");
        check(number("progress") > 0 && number("progress") < .25, "did not start new hold after clearing");
        world.tile(X, Y).setFloor(deepwater.asFloor());
        expect(2, false, "water overrides replaceable belt");
        check(number("progress") == 0 && !visible(1), "illegal hold retained");
        local.dead = true;
        advance(16);
        hidden();
        System.out.println("PASS 25 mixed tile colors, obstruction changes and death");
    }

    float wave() {
        check(visible(2) && visible(38), "missing scan or fill");
        var outline = (ShapeMarker)state.markers.get(BASE);
        var edge = (ShapeMarker)state.markers.get(BASE + 2);
        var fill = (ShapeMarker)state.markers.get(BASE + 38);
        check(edge.stroke == .76f && !edge.fill && fill.fill && fill.color.a > 0 && fill.color.a < 1, "scan fill");
        for (var m : new ShapeMarker[]{edge, fill}) {
            check(m.sides == 4 && m.rotation == 45 && m.pos.epsilonEquals(outline.pos, .01f) &&
                m.radius > 0 && m.radius <= outline.radius + .01f, "off-center or oversized scan");
        }
        check(Math.abs(edge.radius - fill.radius) < .01f, "scan and fill separated");
        return edge.radius;
    }

    void noBeams() {
        for (int id = 39; id <= 46; id++) check(!visible(id), "stale beam " + id);
    }

    void beams() {
        var center = ((ShapeMarker)state.markers.get(BASE)).pos;
        int mask = 0;
        for (int i = 0; i < 4; ++i) {
            check(visible(39 + i) && visible(43 + i), "missing projector " + i);
            var ray = (LineMarker)state.markers.get(BASE + 39 + i);
            var arm = (LineMarker)state.markers.get(BASE + 5 + 2 * i);
            var other = (LineMarker)state.markers.get(BASE + 6 + 2 * i);
            check(arm.stroke == 1.55f && other.stroke == 1.55f && ray.pos.epsilonEquals(local.x, local.y, .01f) &&
                ray.endPos.epsilonEquals(arm.pos, .01f) && arm.pos.epsilonEquals(other.pos, .01f), "detached ray " + i);
            check(ray.color1.a > ray.color2.a && ray.color2.a > 0, "missing line gradient");
            float dx = arm.pos.x - center.x, dy = arm.pos.y - center.y;
            check(Math.abs(Math.abs(dx) - Math.abs(dy)) < .01f, "non-square corner");
            mask |= 1 << ((dx > 0 ? 1 : 0) + (dy > 0 ? 2 : 0));
            // Quad vertices are x, y, packed ABGR, u, v, mix. Both ends meet at the carrier.
            var v = ((QuadMarker)state.markers.get(BASE + 43 + i)).vertices;
            check(ray.pos.epsilonEquals(v[0], v[1], .01f) && ray.pos.epsilonEquals(v[18], v[19], .01f) &&
                arm.pos.epsilonEquals(v[6], v[7], .01f) && center.epsilonEquals(v[12] + dy, v[13] - dx, .01f),
                "detached facet " + i);
            int from = Float.floatToRawIntBits(v[2]) >>> 24, to = Float.floatToRawIntBits(v[8]) >>> 24;
            check(from > to && to > 0 && v[2] == v[20] && v[8] == v[14], "missing facet gradient");
        }
        check(mask == 15, "beam endpoints must span all four corners");
    }

    void movingLight(int size) {
        clear();
        drive(size);
        aim(X + 2, Y - 1, true);
        advance(20);
        border(size, X + 2, Y - 1);
        beams();
        double before = number("progress");
        local.set((X + .625f) * tilesize, (Y - .375f) * tilesize);
        advance(18);
        border(size, X + 2, Y - 1);
        beams();
        check(number("progress") > before, "vehicle movement broke fixed-target projection");
        local.dead = true;
        advance(14);
        hidden();
        System.out.println("PASS size " + size + " moving source, four rays and four gradient facets");
    }

    void animation(int size) {
        clear();
        drive(size);
        Block expected = new Block[]{coreShard, coreFoundation, coreNucleus}[size - 3];
        advance(10);
        aim(X, Y, true);
        advance(18);
        check(visible(1) && visible(2) && visible(3), "projection, sweep and progress");
        teamFrame(false);
        var ghost = (TextureMarker)state.markers.get(BASE + 1);
        check(ghost.texture.value == expected && ghost.width == size * tilesize && ghost.height == size * tilesize,
            "wrong projection texture or size");
        var from = ((LineMarker)state.markers.get(BASE + 5)).pos.cpy();
        float scan = wave();
        double p = number("progress");
        check(p > 0 && p < .4, "initial hold");
        advance(22);
        for (int i = 5; i <= 12; i++) check(visible(i), "corner missing " + i);
        check(!from.epsilonEquals(((LineMarker)state.markers.get(BASE + 5)).pos, .01f) &&
            wave() > scan &&
            number("progress") > p + .2, "no movement during hold");
        aim(X + 1, Y, true);
        advance(8);
        check(number("progress") < .2, "moved aim retained progress");
        aim(X + 1, Y, false);
        advance(14);
        noBeams();
        check(!visible(1) && !visible(2) && !visible(3) && !visible(38) && number("progress") == 0, "release");
        aim(X, Y, true);
        advance(70);
        check(number("stateKind") == 1 && world.tile(X, Y).block() == air && !local.dead, "false confirmation");
        world.tile(X, Y).setBlock(expected, owner);
        local = null;
        advance(5);
        check(number("stateKind") == 3, "did not confirm actual placement");
        teamFrame(true);
        noBeams();
        advance(30);
        hidden();
        System.out.println("PASS size " + size + " ghost, moving corners, radial scan, retarget, release, landing");
    }

    void slowerFrames() {
        clear();
        drive(4);
        logicVars.get("@clientLocale", true).setconst("en_US");
        aim(X + 4, Y, false);
        advance(5, 3);
        check(visible(4) && ((TextMarker)state.markers.get(BASE + 4)).text.contains("vehicle"), "remote hint");
        aim(X, Y, true);
        advance(9, 3);
        double p = number("progress");
        check(p > .3 && p < .5, "low frame hold start");
        float r = wave();
        aim(X + .2f, Y + .1f, true);
        advance(8, 3);
        check(number("progress") > p + .3 && wave() > r, "aim inside tile restarted hold");
        advance(6, 3);
        check(number("progress") == 1 && visible(4) && number("stateKind") == 1, "must wait for placement");
        world.tile(X, Y).setBlock(coreFoundation, enemy);
        local = null;
        advance(3, 3);
        check(number("stateKind") != 3, "enemy core falsely confirmed");
        hidden();
        logicVars.get("@clientLocale", true).setconst("zh_CN");
        System.out.println("PASS low frame timing, English hint, stable aim and enemy rejection");
    }

    void rejoin() throws IOException {
        clear();
        drive(5);
        aim(X, Y, true);
        advance(35);
        check(visible(1), "missing pre-join projection");
        beams();
        var encoded = new ByteArrayOutputStream();
        var output = new DataOutputStream(encoded);
        wp.write(new Writes(output));
        state.markers.write(output);
        local = null;
        capture.joining = true;
        var input = new DataInputStream(new ByteArrayInputStream(encoded.toByteArray()));
        wp.read(new Reads(input), wp.version());
        wp.enabled = false;
        wp.updateTile();
        wp.enabled = true;
        wp.efficiency = 1;
        state.markers = new MapMarkers();
        state.markers.read(input);
        check(state.markers.has(BASE - 1), "missing foreign marker on import");
        state.markers.add(BASE - 1, sentinel);
        advance(32);
        hidden();
        drive(4);
        aim(X, Y, true);
        advance(26);
        check(visible(1), "late control");
        drive(3);
        advance(15);
        border(3, X, Y);
        check(number("progress") == 0 && !visible(1), "switched vehicle inherited hold");
        noBeams();
        local = null;
        advance(20);
        hidden();
        System.out.println("PASS marker and processor snapshot, late control and vehicle switch");
    }

    void variants() {
        capture.joining = false;
        clear();
        install(source.replace("set near.only 0", "set near.only 1").replace("set max.team 6", "set max.team 1"));
        drive(3);
        advance(15);
        hidden();
        owner = Team.sharded;
        pilot.team(owner);
        drive(3);
        aim(X + 4, Y, true);
        advance(30);
        check(number("progress") == 0 && !visible(1), "tutorial allowed remote press");
        aim(X + 2, Y, true);
        advance(25);
        check(number("progress") > .1 && visible(1), "tutorial ignored near press");
        world.tile(238, 94).setBlock(coreShard, owner);
        check(owner.cores().size >= 2, "need multiple tutorial cores");
        aim(238, 94, true);
        advance(16);
        check(number("stateKind") == 2 && number("level") == 2 && number("progress") == 0, "tutorial west core");
        local = null;
        advance(20);
        hidden();

        owner = Team.get(6);
        pilot.team(owner);
        install(source);
        world.tile(X, Y).setBlock(coreShard, owner);
        local = mindustry.content.UnitTypes.alpha.spawn(owner, X * tilesize, (Y - 4) * tilesize);
        pilot.unit(local);
        aim(X, Y, true);
        advance(15);
        check(number("stateKind") == 2 && number("level") == 2 && number("progress") == 0, "last core lock");
        aim(X, Y, false);
        advance(20);
        hidden();
        install(source.replace("set keep.last 1", "set keep.last 0"));
        aim(X, Y, true);
        advance(15);
        check(number("stateKind") == 2 && number("progress") > .15 && number("progress") < .7, "mechanical map packing");
        noBeams();
        float earlier = wave();
        advance(8);
        check(wave() < earlier, "packing wave must contract");
        advance(22);
        check(world.tile(X, Y).block() == coreShard && owner.cores().size == 1, "display removed core");
        local = null;
        advance(30);
        hidden();
        System.out.println("PASS near-only tutorial and mechanical last-core settings");
    }

    void occupied() {
        clear();
        // Previous synthetic drivers remain parked at the fixture. Isolate this query.
        owner = Team.get(12);
        pilot.team(owner);
        install(source.replace("set max.team 6", "set max.team 13"));
        drive(4);
        aim(X, Y, true);
        var friend = mindustry.content.UnitTypes.dagger.spawn(owner, (X + 1) * tilesize, Y * tilesize);
        state.teams.updateTeamStats();
        advance(72);
        var hint = (TextMarker)state.markers.get(BASE + 4);
        check(number("reason") == 7 && number("progress") == 1 && visible(4) &&
            hint.text.contains("等待友军让位") && friend.vel.isZero(), "friendly hold hint " + hint.text);
        teamFrame(false);
        friend.remove();
        var flying = mindustry.content.UnitTypes.flare.spawn(owner, X * tilesize, Y * tilesize);
        var hostile = mindustry.content.UnitTypes.dagger.spawn(enemy, X * tilesize, Y * tilesize);
        state.teams.updateTeamStats();
        advance(8);
        check(number("reason") == 0 && number("progress") == 1, "false occupancy");
        flying.remove();
        hostile.remove();
        local = null;
        advance(20);
        hidden();
        System.out.println("PASS local clearance hint, no movement or invalid blockers");
    }

    void palettes() {
        clear();
        for (int id : new int[]{0, 1, 2, 3, 4, 5, 6, 10, 11, 12, 13}) {
            if (id == 0) install(source.replace("set min.team 1", "set min.team 0").replace("set gap.to 0", "set gap.to -1"));
            if (id == 1) install(source.replace("set max.team 6", "set max.team 13")
                .replace("set gap.from 0", "set gap.from 7").replace("set gap.to 0", "set gap.to 9"));
            owner = Team.get(id);
            pilot.team(owner);
            drive(3);
            aim(X, Y, true);
            advance(18);
            check(visible(0) && visible(1), "no preview for team " + id);
            teamFrame(false);
        }
        local = null;
        advance(20);
        hidden();
        System.out.println("PASS team colors 0..6 and 10..13, above turrets and below units");
    }

    void run() throws IOException {
        System.out.println("Display instructions " + wp.executor.instructions.length);
        advance(15);
        hidden();
        for (int size = 3; size <= 5; size++) {
            footprint(size);
            animation(size);
            movingLight(size);
        }
        dense();
        slowerFrames();
        rejoin();
        variants();
        occupied();
        palettes();
        System.out.println("PASS read-only MCV display, no sends");
    }
}

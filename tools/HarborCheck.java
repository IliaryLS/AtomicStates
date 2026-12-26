import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Log;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.io.MapIO;
import mindustry.logic.LVar;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;

import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import static mindustry.Vars.*;

/** JDK 17, one map per JVM. Tests a temporary copy with embedded assets and processors only. */
public final class HarborCheck implements ApplicationListener {
    private static Path scratch;
    private static int errors;
    private static String mode;
    private static final float MAX_HEALTH = 1_000_000_000f;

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
        new HeadlessApplication(new HarborCheck(), err -> {
            err.printStackTrace();
            System.exit(1);
        });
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
            check(l.executor.instructions.length > 0, "Empty world processor at " + b.tileX() + "," + b.tileY());
            var tokens = token.matcher(l.code.replaceAll("\"[^\"]*\"", ""));
            while (tokens.find()) {
                var value = logicVars.get(tokens.group(), true);
                check(value != null && value.obj() != null, "Unresolved token " + tokens.group());
            }
        }
        check(processors == 48, "World processor count " + processors);
        if (mode.isEmpty()) mode = map.plainName().contains("世处版") ? "wp" : "direct";
        health("saved rules", MAX_HEALTH);
        int before = dpTiles();
        check(mode.equals("wp") && before == 0 || mode.equals("direct") && before > 0, "Unexpected static DP tile count " + before);
        if (mode.equals("direct")) exhibits();
        logic.play();
        Core.graphics = new arc.mock.MockGraphics() { public float getDeltaTime() { return 1f / 60f; } };
        tick(240);
        health("startup", MAX_HEALTH);
        check(world.tile(224,224).block() == Blocks.coreNucleus && world.tile(224,224).team() == Team.sharded, "Missing hub core");
        System.out.printf("Harbor %s %s processors=%d DP tiles=%d -> %d%n", Version.buildString(), mode, processors, before, dpTiles());
        Player pilot = pilot("A");
        tick(30);
        gallery(pilot);
        checkHub(pilot);
        for (int i = 0; i < 4; i++) stock(pilot, i);
        var second = pilot("B");
        checkIsolation(pilot, second);
        targetRange(pilot, second);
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
            Time.delta = 1;
            logic.update();
        }
    }

    private static void aim(Player p, float x, float y, boolean held, int frames) {
        for (int i = 0; i < frames; i++) {
            p.unit().aimX = p.mouseX = x * 8;
            p.unit().aimY = p.mouseY = y * 8;
            p.unit().isShooting = p.shooting = held;
            tick(1);
        }
    }

    private static void click(Player p, float x, float y) {
        aim(p, x, y, false, 3);
        aim(p, x, y, true, 3);
        aim(p, x, y, false, 18);
    }

    private static void ping(Player p, float x, float y, String text) {
        signal(p, x, y, text);
        tick(20);
        p.pingTime = 0;
        p.pingText = null;
        tick(16);
    }

    private static void signal(Player p, float x, float y, String text) {
        p.pingText = text;
        p.pingTime = 100;
        p.pingX = x * 8;
        p.pingY = y * 8;
    }

    private static void move(Player p, int x, int y) {
        p.unit().set(x * 8, y * 8);
        p.unit().snapInterpolation();
        p.set(p.unit());
        p.snapInterpolation();
        tick(36);
    }

    private static int pulse(int index) {
        var cell = (MemoryBuild)world.build(9, 2);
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
        check(pulse(5) > 0, "Eraser not armed");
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
        for (int y = 174; y <= 244; y++) for (int x = 179; x <= 269; x++) {
            var t = world.tile(x, y);
            floors.add(t.floor());
            if ((x * 23 + y * 7) % 21 == 0 && t.block() == Blocks.air) t.setFloor(Blocks.sand.asFloor());
        }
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
        for (int y = 174; y <= 244; y++) for (int x = 179; x <= 269; x++) {
            check(world.tile(x, y).floor() == floors.get(k++), "Floor mismatch at " + x + "," + y);
        }
        corner.setBlock(Blocks.air);
        click(p, 236, 249);
        tick(200);
        check(pulse(6) == serial + 2 && exhibits().equals(before), "Second restore failed");
        System.out.println("PASS 24 exhibits, 46 signs, protected wings, aisle and 6461 floor cells");
    }

    private static void health(String stage, float isolated) {
        for (int id : new int[]{1, 2, 3, 5, 6, 10, 11, 12, 13}) {
            float expected = id >= 10 ? isolated : id == 1 ? MAX_HEALTH : 1;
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

    private static void checkHub(Player p) {
        check(state.markers.get(2086) == null, "Old private-team selector still present");
        defaults();
        click(p, 223, 265); // Red only
        ping(p, 215, 262.6f, "7.5");
        for (int id : new int[]{1, 2, 3, 5, 6, 10, 11, 12, 13}) {
            float expected = id == 2 ? 7.5f : id == 1 || id >= 10 ? MAX_HEALTH : 1;
            rates(Team.get(id), expected, 1, 5, 1, 1, 1, 1, 1);
        }
        click(p, 207, 265); // Public group
        ping(p, 215, 262.6f, "3");
        ping(p, 215, 251.6f, "4");
        rates(Team.sharded, MAX_HEALTH, 1, 5, 1, 1, 4, 1, 1);
        for (int id : new int[]{2, 3, 5, 6}) rates(Team.get(id), 3, 1, 5, 1, 1, 4, 1, 1);
        for (int id = 10; id <= 13; id++) rates(Team.get(id), MAX_HEALTH, 1, 5, 1, 1, 1, 1, 1);
        click(p, 227, 249);
        defaults();
        System.out.println("PASS public and red controls, hub reset and private team isolation");
    }

    private static void debug(Player p, Team team, int x, int y) {
        click(p, x + 59, y + 73.5f);
        int mid = 3000 + 100 * (team.id - 10);
        check(state.markers.get(mid + 62) != null, "Debug panel not open");
        float[] expected = {MAX_HEALTH, 1, 5, 1, 1, 1, 1, 1};
        for (int i = 0; i < 8; i++) {
            float value = i + 2.5f;
            ping(p, x + (i < 4 ? 25 : 53), y + 64 - i % 4 * 4, Float.toString(value));
            check(state.markers.get(mid + 68 + i * 4) instanceof TextMarker m && m.text.contains(Float.toString(value)),
                "Missing or stale debug value " + i);
            expected[i] = value;
            rates(team, expected);
        }
        click(p, x + 53, y + 60);
        expected[5] = 1;
        rates(team, expected);
        ping(p, x + 25, y + 64, "MAX");
        expected[0] = MAX_HEALTH;
        rates(team, expected);
        click(p, x + 20, y + 64);
        expected[0] = 50;
        rates(team, expected);
        click(p, x + 30, y + 64);
        expected[0] = MAX_HEALTH;
        rates(team, expected);
        ping(p, x + 25, y + 56, "100");
        ping(p, x + 53, y + 60, "100");
        expected[2] = expected[5] = 50;
        rates(team, expected);
        for (int i : new int[]{2, 5}) {
            check(state.markers.get(mid + 68 + i * 4) instanceof TextMarker m && m.text.equals("50"), "Unclamped speed label");
        }
        click(p, x + 57, y + 68);
        defaults();
        ping(p, x + 25, y + 64, "6");
        ping(p, x + 53, y + 60, "3.5");
        rates(team, 6, 1, 5, 1, 1, 3.5f, 1, 1);
    }

    private static void stock(Player p, int idx) {
        int x = 276 + 80 * (idx % 2), y = 356 - 80 * (idx / 2);
        int bar = y - 2, mid = 3000 + idx * 100;
        var team = Team.get(10 + idx);
        move(p, x + 19, y + 31);
        check(p.team() == team, "Private bay not claimed");
        defaults();
        var core = team.core();
        int cap = core.storageCapacity;
        var operator = content.item("dp-entangle-operator");
        ping(p, x + 31, bar, "0");
        check(core.items.total() == 0, "Failed to clear starting items");
        click(p, x + 31, bar);
        check(core.items.total() == 25 * cap && core.items.get(operator) == cap, "Fill missed DP items");
        click(p, x + 31, bar);
        check(core.items.total() == 0, "Clear failed");
        click(p, x + 66, bar);
        check(state.markers.get(mid + 9) != null, "Stock drawer not open");
        for (int i = 0; i < 25; i++) {
            check(state.markers.get(mid + 11 + i) != null && state.markers.get(mid + 36 + i) != null, "Missing stock cell " + i);
            click(p, x + 13.5f + (i % 5) * 11, y + 19 - (i / 5) * 4);
            check(core.items.total() == (i + 1) * cap, "Wrong item slot " + i);
        }
        float itemX = x + 57.5f, itemY = y + 3;
        aim(p, itemX, itemY, true, 36);
        aim(p, itemX, itemY, false, 18);
        check(core.items.get(operator) == 0 && core.items.total() == 24 * cap, "Held click toggled repeatedly");
        ping(p, itemX, itemY, "1.2k");
        check(core.items.get(operator) == Math.min(1200, cap) && core.items.get(Items.copper) == cap, "Wrong item amount");
        click(p, x + 43, bar);
        core.items.set(operator, 0);
        tick(70);
        check(core.items.get(operator) == cap, "Continuous fill missed DP");
        ping(p, itemX, itemY, "6");
        tick(80);
        check(core.items.get(operator) == 6 && core.items.get(Items.copper) == cap, "Automatic fill still active");
        click(p, x + 66, bar);
        debug(p, team, x, y);
        click(p, x + 43, bar);
        move(p, 235, 220);
        check(p.team() == Team.sharded && state.markers.get(mid + 9) == null, "Private bay did not release");
        core.items.set(operator, 0);
        tick(60);
        check(core.items.get(operator) == 0, "Auto-refill still active after exit");
        defaults();
        check(state.markers.get(mid + 62) == null && state.markers.get(mid + 96) == null, "Debug panel did not close");
        System.out.println("PASS C" + (1 + idx) + " cap=" + cap + " stock, refill, eight team rates, reset and release");
    }

    private static void pair(Player a, Player b, float x, float y, String left, String right) {
        signal(a, x, y, left);
        signal(b, x + 80, y, right);
        tick(20);
        a.pingTime = b.pingTime = 0;
        a.pingText = b.pingText = null;
        tick(16);
    }

    private static void checkIsolation(Player a, Player b) {
        Team first = Team.get(10), second = Team.get(11);
        move(a, 295, 384);
        move(b, 375, 384);
        check(a.team() == first && b.team() == second, "Two pilots cannot claim adjacent bays");
        click(a, 335, 429.5f);
        click(b, 415, 429.5f);
        pair(a, b, 301, 420, "4", "12");
        pair(a, b, 329, 416, "2", "8");
        ping(a, 381, 420, "44"); // Cannot change a neighbor's panel
        rates(first, 4, 1, 5, 1, 1, 2, 1, 1);
        rates(second, 12, 1, 5, 1, 1, 8, 1, 1);
        click(a, 207, 265);
        ping(a, 215, 251.6f, "3");
        check(state.rules.unitBuildSpeed(Team.sharded) == 3, "Public speed did not change");
        rates(first, 4, 1, 5, 1, 1, 2, 1, 1);
        rates(second, 12, 1, 5, 1, 1, 8, 1, 1);
        click(a, 227, 249);
        click(a, 342, 354);
        click(b, 422, 354);
        signal(a, 333.5f, 359, "53");
        signal(b, 369.5f, 375, "77");
        tick(36);
        var operator = content.item("dp-entangle-operator");
        check(first.core().items.get(operator) == 53 && second.core().items.get(operator) == 0, "DP item interference");
        check(second.core().items.get(Items.copper) == 77 && first.core().items.get(Items.copper) == first.core().storageCapacity,
            "Copper interference");
        move(b, 230, 218);
        rates(first, 4, 1, 5, 1, 1, 2, 1, 1);
        rates(second, MAX_HEALTH, 1, 5, 1, 1, 1, 1, 1);
        move(a, 211, 218);
        defaults();
        System.out.println("PASS simultaneous C1/C2 rates and inventory, closed and occupied panel isolation");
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
            var reactor = world.tile(388, 69);
            if (i == 2) reactor.setBlock(Blocks.air);
            if (i == 0) click(b, 351.5f, 80.5f);
            if (i == 1) click(a, 351.5f, 86);
            if (i == 2) click(b, 306.5f, 153);
            tick(120);
            check(team.core() == core && team.cores().size == 1 && a.unit() == pilot && b.unit() == other
                && a.team() == team && b.team() == team && !a.dead() && !b.dead(), "Range reset lost core or pilots " + i);
            check(wall.block() == Blocks.air, "Range clear missed test wall");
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

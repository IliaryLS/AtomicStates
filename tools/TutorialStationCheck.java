import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import static mindustry.Vars.*;

/** Load the shipping map with a clean cache. All repairs are made in memory. */
public class TutorialStationCheck implements ApplicationListener {
    static Fi file, home;

    public static void main(String[] args) {
        check(args.length == 2, "Expected map.msav and new test directory");
        file = new Fi(args[0]);
        home = new Fi(args[1]);
        check(!home.exists(), "Use a new test directory");
        System.setProperty("mindustry.data.dir", home.absolutePath());
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new TutorialStationCheck(), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void ticks(int count) {
        for (int i = 0; i < count; i++) {
            // Logic.update derives @tick from graphics time even with a fixed Time.delta.
            // Direct headless updates have no render loop to advance that clock.
            double next = state.tick + 1;
            logic.update();
            state.tick = next;
        }
    }

    static void supply(int x, int y, String item) {
        var source = (ItemSourceBuild)world.build(x, y);
        check(source.outputItem == null, "source already running");
        source.outputItem = content.item(item);
        check(source.outputItem != null, item);
    }

    static float steam(int x) {
        return world.build(x, 177).liquids.get(content.liquid("dp-steam-water"));
    }

    static void repair(int x, int y, String block, int direction) {
        var b = content.block(block);
        check(mindustry.world.Build.validPlace(b, Team.sharded, x, y, direction), "placement " + block);
        world.tile(x, y).setBlock(b, Team.sharded, direction);
    }

    static void checkTerrain() {
        check(world.width() == 512 && world.height() == 384, "dimensions");
        check(world.build(253, 95).block == content.block("dp-AtomicStates"), "emblem");
        check(world.build(248, 92) == Team.sharded.core(), "landing");
        for (int x = 109; x <= 132; x++) {
            for (int y = 0; y < 115; y++) {
                var t = world.tile(x, y);
                check(t.floor() == Blocks.deepwater && t.block() == Blocks.air, "ship lane " + t);
            }
        }
        int[][] areas = {
            {102, 239, 72, 48}, {116, 115, 10, 10}, {323, 112, 12, 12},
            {366, 96, 24, 24}, {402, 96, 24, 24}, {245, 173, 2, 2}, {248, 176, 1, 1}
        };
        for (var r : areas) {
            for (int x = r[0]; x < r[0] + r[2]; x++) {
                for (int y = r[1]; y < r[1] + r[3]; y++) {
                    var t = world.tile(x, y);
                    check(t.block() == Blocks.air && t.floor().placeableOn && !t.floor().isLiquid && t.overlay() == Blocks.air, "occupied " + t);
                }
            }
        }
    }

    static void test() {
        var processor = (LogicBuild)world.build(263, 89);
        check(processor.links.size == 1 && processor.validLink(world.build(253, 95)), "logo link");
        var panel = (LogicBuild)world.build(254, 160);
        var labs = (LogicBuild)world.build(205, 194);
        for (var block : new LogicBuild[]{processor, panel, labs}) {
            String id = block == processor ? "title" : block == panel ? "station" : "labs";
            String source = new Fi("scripts/tutorial-" + id + "-wp.mlog").readString("UTF-8");
            check(source.replace("\r", "").strip().equals(block.code.replace("\r", "").strip()), "source mismatch " + id);
            check(block.executor.initialized(), "processor not initialized");
            for (var instruction : block.executor.instructions) {
                check(!(instruction instanceof mindustry.logic.LExecutor.NoopI), "invalid instruction");
            }
        }
        var c = (HeatProducerBuild)world.build(248, 174);
        var e = (HeatCrafterBuild)world.build(250, 173);
        var n = (HeatCrafterBuild)world.build(248, 177);
        check(world.tile(248, 176).block() == Blocks.air, "north gap");
        ticks(600);
        System.out.printf("cold heat %.2f water %.2f power %.2f markers %d%n", c.heat, c.liquids.get(Liquids.water), c.power.status, state.markers.size());
        check(c.heat == 0 && n.heat == 0 && e.heat == 0 && state.markers.size() == 0, "cold");
        supply(248, 170, "thorium");
        ticks(1350);
        System.out.printf("heat %.2f east %.2f thorium %d water %.2f power %.2f%n", c.heat, e.heat, c.items.get(Items.thorium), c.liquids.get(Liquids.water), c.power.status);
        check(c.heat > 14.9f, "start");
        repair(245, 173, "dp-heat-exchanger", 0);
        var w = (HeatCrafterBuild)world.build(245, 173);
        supply(250, 171, "dp-doralia");
        supply(251, 171, "dp-einsteinium");
        ticks(900);
        float melt = world.build(254, 173).liquids.get(content.liquid("dp-liquid-doralian"));
        System.out.printf("open west %.2f east %.2f north %.2f steam %.2f/%.2f melt %.2f%n", w.heat, e.heat, n.heat, steam(243), steam(251), melt);
        check(Math.abs(w.heat - 10) < 0.01f && Math.abs(e.heat - 10) < 0.01f, "contact");
        check(steam(243) > 0 && melt > 0 && steam(251) == 0 && n.heat == 0, "two branches");
        repair(248, 176, "dp-phonon-transmitter", 1);
        ticks(900);
        System.out.printf("north %.2f steam %.2f%n", n.heat, steam(251));
        check(Math.abs(n.heat - 5) < 0.01f && steam(251) > 0, "north");
        world.build(248, 176).rotation = 3;
        ticks(400);
        float stopped = steam(251);
        ticks(200);
        System.out.printf("reversed %.2f steam %.2f/%.2f%n", n.heat, stopped, steam(251));
        check(n.heat == 0 && Math.abs(steam(251) - stopped) < 0.01f, "reverse");
        world.build(248, 176).rotation = 1;
        ticks(2100);
        var output = world.build(249, 168).items;
        int recovered = output.get(content.item("dp-crystal-thorium"));
        System.out.printf("restored %.2f steam %.2f product %d total %d%n", n.heat, steam(251), recovered, output.total());
        check(n.heat > 4.9f && steam(251) > stopped && recovered == 8 && output.total() == recovered, "recovery");
    }

    static void testLabs() {
        var crystals = content.item("dp-doralia");
        var es = content.item("dp-einsteinium");
        var steam = content.liquid("dp-steam-water");
        var beam = world.build(191, 201);
        var target = world.tile(195, 201);
        var box = world.build(191, 204).items;
        var north = world.build(306, 204).items;
        var south = world.build(306, 196).items;
        check(beam.rotation == 0 && beam.liquids.get(steam) > 0, "steam supply");
        for (int x = 192; x <= 195; x++) check(world.tile(x, 201).block() == Blocks.air, "beam path");
        check(box.total() == 0 && north.total() == 0 && south.total() == 0, "inactive labs");
        check(world.build(188, 197).config() == null, "optional booster");
        repair(195, 201, "surge-wall", 0);
        supply(293, 196, "dp-crystal-thorium");
        supply(295, 196, "lead");
        int firstCrystal = 0, firstBatch = 0;
        for (int tick = 1; tick <= 1700; tick++) {
            ticks(1);
            if (firstCrystal == 0 && box.get(crystals) > 0) firstCrystal = tick;
            if (firstBatch == 0 && north.get(es) == 1 && south.get(Items.titanium) == 3) firstBatch = tick;
        }
        System.out.printf("labs first batch=%d first crystal=%d, inventory %d/%d/%d%n",
            firstBatch, firstCrystal, box.get(crystals), north.get(es), south.get(Items.titanium));
        check(firstBatch > 300 && firstBatch < 600 && firstCrystal > 1300 && firstCrystal < 1450, "first deliveries");
        check(target.block() == Blocks.surgeWall && target.build.health == target.build.maxHealth, "target integrity");
        check(world.build(293, 205).liquids.get(steam) > 0, "steam recovery");
        target.remove();
        ticks(1500);
        check(box.get(crystals) == 1, "beam stops after removing target");
        repair(195, 201, "surge-wall", 0);
        ((mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)world.build(188, 197)).source =
            content.liquid("dp-liquid-doralian");
        ticks(670);
        check(box.get(crystals) > 2, "booster");
        check(north.get(es) >= 10 && north.get(es) == north.total(), "north output");
        check(south.get(Items.titanium) >= 30 && south.get(Items.titanium) == south.total(), "south output");
        check(south.total() == 3 * north.total(), "batch ratio at conveyor idle");
        System.out.printf("boosted crystals=%d separated outputs=%d/%d%n", box.total(), north.total(), south.total());
    }

    static mindustry.gen.Player pilot(float x, float y) {
        var p = mindustry.gen.Player.create();
        p.team(Team.sharded);
        p.unit(UnitTypes.alpha.spawn(Team.sharded, x * 8, y * 8));
        p.set(p.unit());
        p.add();
        return p;
    }

    static void testBridge() {
        var first = pilot(248, 108);
        var second = pilot(249, 131);
        var returning = pilot(248, 125);
        var outside = pilot(256, 110);
        var ai = UnitTypes.alpha.spawn(Team.sharded, 246 * 8, 134 * 8);
        var previous = second.unit();
        for (int i = 0; i < 24; i++) {
            first.unit().vel.set(0, 0.75f);
            second.unit().vel.set(0, 0.75f);
            returning.unit().vel.set(0, -0.75f);
            outside.unit().vel.set(0, 0.75f);
            ai.vel.set(0, 0.75f);
            ticks(1);
        }
        check(first.unit().speedMultiplier == 0.4f && previous.speedMultiplier == 0.4f, "two northbound pilots");
        check(returning.unit().speedMultiplier == 1f && outside.unit().speedMultiplier == 1f, "return and outside");
        check(ai.speedMultiplier == 1f && state.markers.size() == 0, "no AI slowdown or host markers");
        first.unit().set(248 * 8, 158 * 8);
        first.set(first.unit());
        first.unit().snapInterpolation();
        second.unit(UnitTypes.alpha.spawn(Team.sharded, 255 * 8, 131 * 8));
        ticks(14);
        check(first.unit().speedMultiplier == 1f && previous.speedMultiplier == 1f, "restore after exit or handover");
        check(second.unit().speedMultiplier == 1f, "replacement outside");
        first.unit().set(248 * 8, 114 * 8);
        first.set(first.unit());
        first.unit().snapInterpolation();
        for (int i = 0; i < 12; i++) {
            first.unit().vel.set(0, 0.75f);
            ticks(1);
        }
        check(first.unit().speedMultiplier == 0.4f, "northbound again");
        for (int i = 0; i < 14; i++) {
            first.unit().vel.set(0, -0.75f);
            ticks(1);
        }
        check(first.unit().speedMultiplier == 1f, "restore on reversal");
        first.unit().apply(StatusEffects.fast, 60f);
        for (int i = 0; i < 16; i++) {
            first.unit().vel.set(0, 0.75f);
            ticks(1);
        }
        check(first.unit().hasEffect(StatusEffects.fast) && !first.unit().hasEffect(StatusEffects.slow), "preserve speed boost");
        System.out.println("Bridge PASS: 4 simulated players and 1 AI, exit, reversal, control transfer");
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(home);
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
            logic.reset();
            var map = MapIO.createMap(file, true);
            world.loadMap(map, map.rules());
            state.rules = map.rules();
            check(!world.isInvalidMap() && Team.sharded.cores().size == 1, "invalid world");
            check(state.data.getMissingAssets().isEmpty(), "missing assets");
            System.out.println(map.name() + " " + world.width() + "x" + world.height() + " assets=" + state.data.getAllAssets().size + " sandbox=" + state.rules.infiniteResources);
            state.set(GameState.State.playing);
            Time.setDeltaProvider(() -> 1f);
            Time.delta = 1;
            check(state.rules.infiniteResources && !state.rules.waves && !state.rules.canGameOver, "sandbox rules");
            checkTerrain();
            test();
            testLabs();
            testBridge();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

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
            logic.update();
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
        for (var block : new LogicBuild[]{processor, panel}) {
            String id = block == processor ? "title" : "station";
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
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

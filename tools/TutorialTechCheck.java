import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.Planets;
import mindustry.core.Logic;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.game.Team;
import mindustry.type.Category;
import mindustry.type.Item;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatConductor.HeatConductorBuild;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.production.Separator;

import java.util.Arrays;
import java.util.Locale;
import java.util.TreeSet;

import static mindustry.Vars.*;

/** Checks the tutorial's starting assumptions in an in-memory v160.8 world. See docs/issue-57. */
public class TutorialTechCheck implements ApplicationListener {
    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        headless = true;
        loadLocales = false;
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new TutorialTechCheck(), failure -> {
            failure.printStackTrace();
            System.exit(1);
        });
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/tutorial-check/run-" + System.nanoTime()));
        loadSettings();
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        logic = new Logic();
        HeatFlowCheck.loadDefinitions();
        world.beginMapLoad();
        world.resize(64, 64).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        Time.delta = 1;
        state.rules.planet = Planets.serpulo;
        world.tile(6, 6).setBlock(Blocks.coreShard, Team.sharded);
        try {
            checkMenu();
        } catch (ReflectiveOperationException ex) {
            throw new RuntimeException(ex);
        }
        checkFirstBatch();
        System.exit(0);
    }

    private static Block dp(String name) {
        return content.block("dp-" + name);
    }

    private static int cost(Block block, Item item) {
        return Arrays.stream(block.requirements).filter(s -> s.item == item).mapToInt(s -> s.amount).sum();
    }

    private static void checkMenu() throws ReflectiveOperationException {
        HeatFlowCheck.check(!state.rules.infiniteResources && !Team.sharded.rules().infiniteResources
            && state.rules.buildCostMultiplier == 1, "expected finite standard rules");
        var menu = new PlacementFragment();
        var lookup = PlacementFragment.class.getDeclaredMethod("getUnlockedByCategory", Category.class);
        lookup.setAccessible(true);
        var shown = new TreeSet<String>();
        var hidden = new TreeSet<String>();
        for (var block : content.blocks()) {
            if (!block.name.startsWith("dp-")) continue;
            var entries = (Seq<?>)lookup.invoke(menu, block.category);
            (entries.contains(entry -> entry == block) ? shown : hidden).add(block.name);
        }
        System.out.println("Menu (" + shown.size() + ") " + shown);
        System.out.println("Excluded (" + hidden.size() + ") " + hidden);
        for (String name : new String[]{"emagnetic-concentrator", "heat-exchanger", "atomic-transmutator",
                "radioactive-bore", "doralian-melter", "mantle-drill", "phase-quench-smelter", "phonon-transmitter"}) {
            HeatFlowCheck.check(shown.contains("dp-" + name), "missing " + name);
        }
        var ore = content.item("dp-doralia");
        var smelter = (Separator)dp("phase-quench-smelter");
        int total = Arrays.stream(smelter.results).mapToInt(s -> s.amount).sum();
        var alloy = content.item("dp-myriad-alloy");
        int weight = Arrays.stream(smelter.results).filter(s -> s.item == alloy).mapToInt(s -> s.amount).sum();
        System.out.printf("Myriad weight %d/%d, entries %d; ore hardness %d, laser tier %d, blast tier %d%n",
            weight, total, smelter.results.length, ore.hardness, ((Drill)Blocks.laserDrill).tier, ((Drill)Blocks.blastDrill).tier);
        HeatFlowCheck.check(dp("ore-doralia").itemDrop == ore && Blocks.surgeWall.itemDrop == ore, "ore or CP missing");
        var vein = world.tile(50, 50);
        vein.setOverlay(dp("ore-doralia"));
        HeatFlowCheck.check(!((Drill)Blocks.laserDrill).canMine(vein) && ((Drill)Blocks.blastDrill).canMine(vein),
            "ore tier mismatch");
        HeatFlowCheck.check(weight == 10 && total == 100 && cost(dp("phonon-transmitter"), alloy) == 4, "revise alloy exercise");
    }

    // Supply power and water directly. Move actual outputs by hand, vent surplus, and debit
    // the DP part of the bore's cost. Construction time and pipes are outside this test.
    private static void checkFirstBatch() {
        var crystal = content.item("dp-crystal-thorium");
        var metal = content.item("dp-einsteinium");
        var ore = content.item("dp-doralia");
        var steam = content.liquid("dp-steam-water");
        var product = content.liquid("dp-liquid-doralian");
        var c = (HeatProducerBuild)HeatFlowCheck.place(dp("emagnetic-concentrator"), 20, 20, 0);
        var west = (HeatCrafterBuild)HeatFlowCheck.place(dp("heat-exchanger"), 17, 19, 0);
        var east = (HeatCrafterBuild)HeatFlowCheck.place(dp("doralian-melter"), 22, 19, 0);
        var tap = (HeatConductorBuild)HeatFlowCheck.place(dp("phonon-transmitter"), 20, 22, 1);
        var transmuter = HeatFlowCheck.place(dp("atomic-transmutator"), 30, 30, 0);
        c.items.add(Items.thorium, 48);
        int batch = 0;
        for (int t = 1; t <= 4900; t++) {
            c.power.status = 1;
            c.liquids.set(Liquids.water, 9);
            west.liquids.set(Liquids.water, 9);
            west.liquids.set(steam, 0);
            HeatFlowCheck.tick(c, west, east, tap);
            if (c.items.get(crystal) == 0) continue;
            batch = t;
            break;
        }
        System.out.printf("First batch t=%d, crystals=%d, source %.2f, west %.2f (steam %.3f/t), east %.2f, tap %.2f%n",
            batch, c.items.get(crystal), c.heat, west.heat, west.liquids.get(steam), east.heat, tap.heat);
        HeatFlowCheck.check(batch > 0 && c.items.get(crystal) == 8, "first batch");
        HeatFlowCheck.near(c.heat, 15, "source");
        HeatFlowCheck.near(west.heat, 10, "two tiles west");
        HeatFlowCheck.near(east.heat, 10, "two tiles east");
        HeatFlowCheck.near(tap.heat, 5, "one tile north");
        HeatFlowCheck.near(west.liquids.get(steam), .5, "steam");

        var bore = HeatFlowCheck.place(dp("radioactive-bore"), 35, 15, 0);
        HeatFlowCheck.place(Blocks.surgeWall, 37, 15, 0);
        c.items.remove(crystal, cost(bore.block, crystal) + 2);
        HeatFlowCheck.check(c.items.get(crystal) == 1, "reserve");
        transmuter.items.add(crystal, 2);
        transmuter.items.add(Items.lead, 1);
        int first = 0, third = 0, es = 0;
        float output = 0;
        for (int t = 1; t <= 4700; t++) {
            c.power.status = transmuter.power.status = 1;
            c.liquids.set(Liquids.water, 9);
            west.liquids.set(Liquids.water, 9);
            west.liquids.set(steam, 0);
            east.liquids.set(product, 0);
            HeatFlowCheck.tick(c, west, tap, transmuter);
            float feed = Math.min(west.liquids.get(steam), bore.block.liquidCapacity - bore.liquids.get(steam));
            west.liquids.remove(steam, feed);
            bore.liquids.add(steam, feed);
            bore.update();
            if (transmuter.items.get(metal) > 0) {
                es = t;
                transmuter.items.remove(metal, 1);
                east.items.add(metal, 1);
            }
            if (bore.items.get(ore) > 0) {
                if (first == 0) first = t;
                bore.items.remove(ore, 1);
                east.items.add(ore, 1);
                if (east.items.get(ore) == 3) third = t;
            }
            east.update();
            output += east.liquids.get(product);
            if (third > 0 && east.items.get(metal) == 0 && output > 0) break;
        }
        System.out.printf("Ticks after split: Es=%d, ore #1=%d, ore #3=%d. Liquid output %.3f%n", es, first, third, output);
        HeatFlowCheck.check(es > 0 && transmuter.items.get(Items.titanium) == 3, "metal branch");
        HeatFlowCheck.check(first > 0 && third > first && output >= 47.9f && output < 48.5f, "melter cycle");
        // One tile between the 3x3 source and a second 2x2 exchanger. Reverse, fix, cut, restore.
        var remote = (HeatCrafterBuild)HeatFlowCheck.place(dp("heat-exchanger"), 20, 23, 0);
        for (int rotation : new int[]{3, 1, 3, 1}) {
            tap.rotation = rotation;
            for (int i = 0; i < 8; i++) {
                c.power.status = 1;
                c.liquids.set(Liquids.water, 9);
                remote.liquids.set(Liquids.water, 9);
                remote.liquids.set(steam, 0);
                HeatFlowCheck.tick(c, tap, remote);
            }
            HeatFlowCheck.near(remote.heat, rotation == 1 ? 5 : 0, "remote heat");
            HeatFlowCheck.near(remote.liquids.get(steam), rotation == 1 ? .25 : 0, "remote output");
            System.out.printf("Rotation %d: remote heat %.1f, steam %.2f/t%n", rotation, remote.heat, remote.liquids.get(steam));
        }
        System.out.println("PASS tutorial starter loop");
    }
}

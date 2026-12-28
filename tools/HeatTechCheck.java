import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Locale;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.Planets;
import mindustry.content.UnitTypes;
import mindustry.core.Logic;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.core.Version;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.io.MapIO;
import mindustry.type.Category;
import mindustry.type.Item;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.blocks.production.Separator.SeparatorBuild;
import mindustry.world.meta.BuildVisibility;
import static mindustry.Vars.*;

/** v160.8 headless. No args = finite Serpulo production. P|A|C MAP = embedded content and rules. */
public class HeatTechCheck implements ApplicationListener {
    private static final Team team = Team.sharded;
    private static String[] args;
    private Block transmitter, router, exchanger, releaser, smelter;
    private Item myriad;
    private PlacementFragment menu;
    private Unit builder;

    public static void main(String[] argv) {
        args = argv;
        Locale.setDefault(Locale.ROOT);
        headless = true;
        loadLocales = false;
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new HeatTechCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/tech/run-" + System.nanoTime()));
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            logic = new Logic();
            System.out.println("Mindustry " + Version.buildString());
            if (args.length == 0) {
                HeatFlowCheck.loadDefinitions();
                world.beginMapLoad();
                world.resize(72, 72).fill();
                for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
                world.endMapLoad();
            } else {
                check(args.length == 2, "usage: HeatTechCheck [P|A|C MAP]");
                var map = MapIO.createMap(new Fi(args[1]), true);
                world.loadMap(map, map.rules());
                state.rules = map.rules();
                check(!world.isInvalidMap() && state.map == map, "map load");
                for (var a : state.data.getContent()) check(!a.errored, a.name);
                for (var p : state.data.getPatches()) check(!p.error, p.name);
            }
            transmitter = content.block("dp-phonon-transmitter");
            router = content.block("dp-phonon-router");
            exchanger = content.block("dp-infinite-heat-exchanger");
            releaser = content.block("dp-infinite-heat-releaser");
            check(releaser instanceof HeatProducer producer && releaser.size == 1 && releaser.rotate
                && producer.ignoreLiquidFullness, "single-tile releaser must tolerate backed-up condensate");
            check(exchanger instanceof HeatCrafter crafter && !crafter.ignoreLiquidFullness, "full steam tank");
            smelter = content.block("dp-phase-quench-smelter");
            myriad = content.item("dp-myriad-alloy");
            builder = UnitTypes.alpha.create(team);
            check(transmitter != null && transmitter.size == 1 && transmitter.requirements.length == 2, "transmitter");
            check(transmitter.buildVisibility == BuildVisibility.shown && transmitter.shownPlanets.size == 1
                && transmitter.shownPlanets.contains(Planets.serpulo), "standard Serpulo visibility");
            int surge = 0, alloy = 0;
            for (var cost : transmitter.requirements) {
                if (cost.item == Items.surgeAlloy) surge += cost.amount;
                if (cost.item == myriad) alloy += cost.amount;
            }
            check(surge == 8 && alloy == 4, "8 surge alloy + 4 myriad alloy");
            menu = new PlacementFragment();
            if (args.length == 0) testSerpulo();
            else checkMap(args[0]);
            System.out.println("PASS Serpulo transmitter");
            System.exit(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private boolean listed(Block block) throws Exception {
        var method = PlacementFragment.class.getDeclaredMethod("getUnlockedByCategory", Category.class);
        method.setAccessible(true);
        var list = (Seq<?>)method.invoke(menu, block.category);
        return list.contains(entry -> entry == block);
    }

    private void availability(Tile tile, boolean expected) throws Exception {
        boolean shown = listed(transmitter);
        boolean valid = Build.validPlace(transmitter, team, tile.x, tile.y, 0);
        System.out.printf("planet=%s infinite=%s tx menu=%s validPlace=%s at %d,%d%n",
            state.getPlanet(), state.rules.infiniteResources, shown, valid, tile.x, tile.y);
        check(shown == expected && valid == expected, "transmitter gate");
        if (!expected) {
            Build.beginPlace(builder, transmitter, team, tile.x, tile.y, 0, null);
            check(tile.block() == Blocks.air, "site created despite restriction");
        }
    }

    private void checkMap(String kind) throws Exception {
        var planet = state.getPlanet();
        switch (kind) {
            case "P" -> check(planet == Planets.serpulo && !state.rules.infiniteResources, "P");
            case "A" -> check(planet == Planets.sun && !state.rules.infiniteResources, "A");
            case "C" -> check(planet == Planets.sun && state.rules.infiniteResources, "C");
            default -> throw new IllegalArgumentException("expected P, A or C");
        }
        Tile space = null;
        for (var t : world.tiles) {
            if (t.block() == Blocks.air && Build.validPlace(router, team, t.x, t.y, 0)) {
                space = t;
                break;
            }
        }
        check(space != null && listed(router) && listed(exchanger) && listed(releaser)
            && listed(smelter) && listed(Blocks.surgeSmelter), "S chain");
        availability(space, true);
        // Isolate the planet filter on this same valid tile before construction. No map is saved.
        state.rules.planet = Planets.erekir;
        availability(space, false);
        state.rules.planet = planet;
        var items = team.core().items;
        if (!state.rules.infiniteResources) {
            check(!team.rules().infiniteResources, "team resources");
            items.set(Items.surgeAlloy, Math.round(8 * state.rules.buildCostMultiplier));
            items.set(myriad, Math.round(4 * state.rules.buildCostMultiplier));
        }
        tryConstruct(transmitter, space);
        check(space.block() == transmitter, kind + " transmitter construction");
        check(state.rules.infiniteResources || (items.get(Items.surgeAlloy) == 0 && items.get(myriad) == 0),
            kind + " transmitter cost");
        System.out.printf("%s built at %d,%d multiplier=%.2f%n", kind, space.x, space.y, state.rules.buildCostMultiplier);
    }

    private void testSerpulo() throws Exception {
        Time.delta = 1;
        world.tile(10, 10).setBlock(Blocks.coreShard, team);
        var core = team.core();
        check(!state.rules.infiniteResources && !team.rules().infiniteResources
            && state.rules.buildCostMultiplier == 1, "finite standard costs");
        var space = world.tile(14, 10);
        for (var planet : new mindustry.type.Planet[]{Planets.sun, Planets.erekir, Planets.serpulo}) {
            state.rules.planet = planet;
            boolean hasS = planet != Planets.erekir;
            check(listed(router) == hasS && listed(exchanger) == hasS
                && listed(releaser) == hasS && listed(smelter) == hasS, "S menu");
            availability(space, hasS);
        }
        check(state.getPlanet() == Planets.serpulo && listed(Blocks.surgeSmelter), "Serpulo production");
        core.items.clear();
        alloyLine();
        check(core.items.get(Items.surgeAlloy) == 8 && core.items.get(myriad) == 4, "production totals");
        var stock = core.items.copy();
        for (var item : new Item[]{Items.surgeAlloy, myriad}) {
            core.items.remove(item, 1);
            check(!core.items.has(transmitter.requirements), "missing " + item);
            tryConstruct(transmitter, space);
            check(space.build instanceof ConstructBuild, "completed without " + item);
            space.setAir();
            core.items.set(stock);
        }
        check(core.items.has(transmitter.requirements), "both materials");
        tryConstruct(transmitter, space);
        check(space.block() == transmitter, "incomplete transmitter");
        check(core.items.empty(), "cost not fully deducted");
        System.out.println("7+4 and 8+3 unaffordable, 8+4 built and deducted");
        var site = world.tile(19, 10);
        core.items.clear();
        core.items.add(Items.metaglass, 75);
        core.items.add(Items.titanium, 60);
        core.items.add(Items.phaseFabric, 35);
        core.items.add(myriad, 12);
        check(!core.items.has(releaser.requirements), "one alloy short");
        core.items.add(myriad, 1);
        check(core.items.has(releaser.requirements), "new releaser budget");
        check(!core.items.has(exchanger.requirements), "exchanger is still more expensive");
        tryConstruct(releaser, site);
        check(site.block() == releaser && core.items.empty(), "releaser cost");
        System.out.println("Infinite Heat Releaser built with 75 glass, 60 titanium, 35 phase fabric and 13 alloy");
    }

    private void tryConstruct(Block block, Tile tile) {
        Build.beginPlace(builder, block, team, tile.x, tile.y, 0, null);
        check(tile.build instanceof ConstructBuild || tile.block() == block, "site: " + block);
        for (int i = 0; i < 120 && tile.build instanceof ConstructBuild site; i++) {
            site.construct(builder, team.core(), 1f / 64, null);
        }
    }

    private static void step(Building b) {
        b.power.status = 1;
        b.updateConsumption();
        b.updateTile();
    }

    private void alloyLine() {
        var core = team.core();
        var liquid = content.liquid("dp-liquid-doralian");
        world.tile(32, 32).setBlock(Blocks.surgeSmelter, team);
        var surge = world.build(32, 32);
        world.tile(50, 50).setBlock(smelter, team);
        var furnace = (SeparatorBuild)world.build(50, 50);
        furnace.seed = 15;
        int ticks = 0, produced = 0;
        // Supply only upstream inputs. Reserve eight actual products for construction.
        var inputs = new Item[]{Items.copper, Items.lead, Items.titanium, Items.silicon};
        while (core.items.get(myriad) < 4 && ticks < 60000) {
            ticks++;
            Time.time++;
            for (var item : inputs) surge.items.set(item, surge.block.itemCapacity);
            step(surge);
            if (surge.items.has(Items.surgeAlloy)) {
                surge.items.remove(Items.surgeAlloy, 1);
                produced++;
                if (core.items.get(Items.surgeAlloy) < 8) core.items.add(Items.surgeAlloy, 1);
                else furnace.items.add(Items.surgeAlloy, 1);
            }
            furnace.liquids.set(Liquids.slag, 2);
            furnace.liquids.set(liquid, 2);
            step(furnace);
            if (furnace.items.has(myriad)) {
                furnace.items.remove(myriad, 1);
                core.items.add(myriad, 1);
            }
            for (var item : content.items()) if (item != Items.surgeAlloy) furnace.items.set(item, 0);
        }
        int draws = furnace.seed - 15;
        check(produced == 8 + draws && furnace.items.empty(), "surge alloy balance");
        System.out.printf("Serpulo: %d surge in %d ticks, %d consumed for 4 myriad (seed 15)%n",
            produced, ticks, draws);
    }
}

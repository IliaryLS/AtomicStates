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
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.production.Separator.SeparatorBuild;
import mindustry.world.meta.BuildVisibility;
import static mindustry.Vars.*;

/** v160.8 headless. No args = finite mixed-tech test. P|A|C MAP = embedded content and rules. */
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
            smelter = content.block("dp-phase-quench-smelter");
            myriad = content.item("dp-myriad-alloy");
            builder = UnitTypes.alpha.create(team);
            check(transmitter != null && transmitter.size == 1 && transmitter.requirements.length == 2, "transmitter");
            int carbide = 0, alloy = 0;
            for (var cost : transmitter.requirements) {
                if (cost.item == Items.carbide) carbide += cost.amount;
                if (cost.item == myriad) alloy += cost.amount;
            }
            check(carbide == 4 && alloy == 2, "4 carbide + 2 myriad alloy");
            menu = new PlacementFragment();
            if (args.length == 0) testMixed();
            else checkMap(args[0]);
            System.out.println("PASS dual production");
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
        int tungsten = 0, beryllium = 0, walls = 0, recyclable = 0;
        Tile space = null;
        for (var t : world.tiles) {
            if (t.drop() == Items.tungsten || t.wallDrop() == Items.tungsten) tungsten++;
            if (t.drop() == Items.beryllium || t.wallDrop() == Items.beryllium) beryllium++;
            if (t.block() == Blocks.carbideWall) {
                walls++;
                if (Build.validBreak(team, t.x, t.y)) recyclable++;
            }
            if (space == null && t.block() == Blocks.air && Build.validPlace(router, team, t.x, t.y, 0)) space = t;
        }
        boolean crucible = listed(Blocks.carbideCrucible) && Blocks.carbideCrucible.isPlaceable();
        System.out.printf("%s W=%d Be=%d recyclable carbide walls=%d/%d E crucible=%s%n",
            kind, tungsten, beryllium, recyclable, walls, crucible);
        check(space != null && listed(router) && listed(exchanger) && listed(releaser) && listed(smelter), "S chain");
        switch (kind) {
            case "P" -> check(state.getPlanet() == Planets.serpulo && !crucible && tungsten == 0 && beryllium == 0, "P");
            case "A" -> check(Blocks.carbideCrucible.isBanned() && !crucible && tungsten == 0
                && beryllium == 0 && recyclable == 0 && transmitter.buildVisibility == BuildVisibility.editorOnly, "A");
            case "C" -> check(crucible && tungsten > 0 && beryllium > 0 && state.rules.infiniteResources, "C");
            default -> throw new IllegalArgumentException("expected P, A or C");
        }
        availability(space, "C".equals(kind));
        if ("C".equals(kind)) {
            tryConstruct(transmitter, space);
            check(space.block() == transmitter, "C unlimited construction");
        }
    }

    private void testMixed() throws Exception {
        Time.delta = 1;
        world.tile(10, 10).setBlock(Blocks.coreShard, team);
        var core = team.core();
        check(!state.rules.infiniteResources && !team.rules().infiniteResources
            && state.rules.buildCostMultiplier == 1, "finite standard costs");
        var space = world.tile(14, 10);
        for (var planet : new mindustry.type.Planet[]{Planets.serpulo, Planets.erekir, Planets.sun}) {
            state.rules.planet = planet;
            boolean hasS = planet != Planets.erekir;
            check(listed(router) == hasS && listed(exchanger) == hasS
                && listed(releaser) == hasS && listed(smelter) == hasS, "S menu");
            check(listed(Blocks.carbideCrucible) == (planet != Planets.serpulo), "E menu");
            availability(space, planet == Planets.sun);
        }
        // A mixed ruleset can ban the crucible independently of the planet filter.
        transmitter.buildVisibility = BuildVisibility.editorOnly;
        availability(space, false);
        transmitter.buildVisibility = BuildVisibility.shown;
        core.items.clear();
        carbideLine();
        alloyLine();
        check(core.items.get(Items.carbide) == 4 && core.items.get(myriad) == 2, "production totals");
        var stock = core.items.copy();
        for (var item : new Item[]{Items.carbide, myriad}) {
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
        check(core.items.get(Items.carbide) == 0 && core.items.get(myriad) == 0, "cost not fully deducted");
        System.out.println("3+2 and 4+1 unaffordable, 4+2 built and deducted");
        var site = world.tile(19, 10);
        core.items.clear();
        core.items.add(Items.metaglass, 85);
        core.items.add(Items.titanium, 65);
        core.items.add(Items.phaseFabric, 40);
        core.items.add(myriad, 15);
        tryConstruct(releaser, site);
        check(site.block() == releaser && core.items.empty(), "releaser cost");
        System.out.println("Infinite Heat Releaser built with 85 glass, 65 titanium, 40 phase fabric and 15 alloy");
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

    private static void runChamber(Building heater) {
        heater.items.set(Items.beryllium, 2);
        heater.liquids.set(Liquids.ozone, 2);
        step(heater);
        team.core().items.add(Items.oxide, heater.items.get(Items.oxide));
        heater.items.remove(Items.oxide, heater.items.get(Items.oxide));
    }

    private void carbideLine() {
        var core = team.core();
        var chambers = new Building[4];
        for (int i = 0; i < 4; i++) {
            var dir = arc.math.geom.Geometry.d4[i];
            var tile = world.tile(32 - 3 * dir.x, 32 - 3 * dir.y);
            tile.setBlock(Blocks.oxidationChamber, team, i);
            chambers[i] = tile.build;
        }
        for (int i = 0; i < 2000 && core.items.get(Items.oxide) < 60; i++) {
            Time.time++;
            for (var chamber : chambers) runChamber(chamber);
        }
        check(core.items.get(Items.oxide) == 60, "oxide");
        core.items.add(Items.thorium, 150);
        core.items.add(Items.tungsten, 110);
        tryConstruct(Blocks.carbideCrucible, world.tile(32, 32));
        check(world.tile(32, 32).block() == Blocks.carbideCrucible &&
            core.items.get(Items.oxide) == 0, "crucible construction");
        var crucible = (HeatCrafterBuild)world.build(32, 32);
        crucible.items.add(Items.tungsten, 8);
        crucible.items.add(Items.graphite, 12);
        int ticks = 0;
        while (crucible.items.get(Items.carbide) < 4 && ticks < 600) {
            Time.time++;
            ticks++;
            for (var chamber : chambers) runChamber(chamber);
            step(crucible);
        }
        check(crucible.items.get(Items.carbide) == 4 && crucible.items.get(Items.tungsten) == 0
            && crucible.items.get(Items.graphite) == 0, "carbide production");
        core.items.add(Items.carbide, 4);
        crucible.items.remove(Items.carbide, 4);
        System.out.printf("60 oxide -> crucible, heat=%.2f, 8 W + 12 graphite -> 4 carbide in %d ticks%n",
            crucible.heat, ticks);
    }

    private void alloyLine() {
        var liquid = content.liquid("dp-liquid-doralian");
        world.tile(50, 50).setBlock(smelter, team);
        var furnace = (SeparatorBuild)world.build(50, 50);
        furnace.seed = 15;
        int ticks = 0;
        while (furnace.items.get(myriad) < 2 && ticks < 12000) {
            ticks++;
            Time.time++;
            furnace.items.set(Items.surgeAlloy, 2);
            furnace.liquids.set(Liquids.slag, 2);
            furnace.liquids.set(liquid, 2);
            step(furnace);
            for (var item : content.items()) if (item != myriad && item != Items.surgeAlloy) furnace.items.set(item, 0);
        }
        check(furnace.items.get(myriad) == 2, "myriad production");
        team.core().items.add(myriad, 2);
        furnace.items.remove(myriad, 2);
        System.out.printf("phase quench: 2 alloy in %d ticks, %d draws (seed 15)%n", ticks, furnace.seed - 15);
    }
}

import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import java.nio.file.Path;
import java.util.*;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.core.Platform;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.MapIO;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.blocks.storage.Unloader;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;

/** Compile alongside RuinCheck.java. All cuts and ammo consumption happen in memory. */
public final class RuinClusterCheck extends RuinCheck {
    record Transfer(Building from, Building to, Item item) {}
    private final Map<Transfer, Integer> delivered = new LinkedHashMap<>();
    private final Map<Building, Integer> crafts = new LinkedHashMap<>();
    private float water;

    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("RuinClusterCheck map.msav");
        input = args[0];
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new RuinClusterCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    private static String pos(Building b) {
        return b.block.name + "(" + b.tile.x + "," + b.tile.y + ")";
    }

    private void record(Building from, Building to, Item item) {
        if (to.team != Team.crux || from == to) return;
        check(from != null && from.team == to.team && to.proximity.contains(from),
            "Non-neighbor delivery to " + pos(to));
        delivered.merge(new Transfer(from, to, item), 1, Integer::sum);
    }

    // Observe the native receiving method after it has updated inventory. No
    // test power, item grants, substitute recipes or synthetic sources.
    private void observe() {
        for (var b : List.of(Blocks.ripple, Blocks.foreshadow)) {
            var turret = (ItemTurret)b;
            turret.buildType = () -> turret.new ItemTurretBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
        }
        for (var b : List.of(Blocks.multiPress, Blocks.surgeSmelter)) {
            var factory = (GenericCrafter)b;
            factory.buildType = () -> factory.new GenericCrafterBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }

                @Override public void craft() {
                    super.craft();
                    crafts.merge(this, 1, Integer::sum);
                }

                @Override public void handleLiquid(Building source, Liquid liquid, float amount) {
                    super.handleLiquid(source, liquid, amount);
                    if (liquid == Liquids.water && block == Blocks.multiPress) water += amount;
                }
            };
        }
    }

    private static boolean transport(Building b) {
        return b.block instanceof Conveyor || b.block instanceof Router || b.block instanceof Junction
            || b.block instanceof ItemBridge;
    }

    private final class Cluster {
        final ItemTurretBuild gun;
        final Item ammo, raw;
        final List<GenericCrafterBuild> factories = new ArrayList<>();
        final double demand;
        int first, last, uses;
        final Map<Transfer, Integer> baseline = new HashMap<>();
        final Map<Building, Integer> made = new HashMap<>();
        float waterAtStart;

        Cluster(Block turret, Block factory, int count, Item ammo, Item raw, int hub, Item... ingredients) {
            this.ammo = ammo;
            this.raw = raw;
            var guns = new ArrayList<ItemTurretBuild>();
            for (var b : Groups.build) if (b.team == Team.crux) {
                if (b.block == turret) guns.add((ItemTurretBuild)b);
                if (b.block == factory) {
                    check(b.items.total() == 0 && (!b.block.hasLiquids || b.liquids.get(Liquids.water) == 0),
                        "Preloaded " + pos(b));
                    factories.add((GenericCrafterBuild)b);
                }
            }
            check(guns.size() == 1 && factories.size() == count, "Unexpected number of " + turret + " or " + factory);
            gun = guns.get(0);
            check(gun.ammo.isEmpty(), "Preloaded " + pos(gun));
            check(factories.stream().filter(b -> gun.proximity.contains(b)).count() == 1,
                "Expected one direct " + factory + " at " + pos(gun));
            var core = world.build(hubs[hub][0], hubs[hub][1]);
            for (var item : ingredients) check(core.proximity.contains(
                b -> b instanceof UnloaderBuild u && u.sortItem == item && u.team == core.team),
                "Missing " + item + " unloader at " + pos(core));
            check(!core.proximity.contains(b -> b instanceof UnloaderBuild u && u.sortItem == ammo),
                "Finished ammo at core " + pos(core));
            var t = (ItemTurret)turret;
            var round = t.ammoTypes.get(ammo);
            demand = 60d * t.ammoPerShot * (t.consumeAmmoOnce ? 1 : t.shoot.shots)
                * round.reloadMultiplier / (t.reload * round.ammoMultiplier);
        }

        int received() {
            int count = 0;
            for (var entry : delivered.entrySet()) {
                var edge = entry.getKey();
                if (edge.to != gun) continue;
                check(edge.item == ammo && (factories.contains(edge.from) ||
                    (factories.size() > 1 && transport(edge.from))),
                    "Unexpected feed to " + pos(gun) + " from " + pos(edge.from));
                count += entry.getValue();
            }
            return count;
        }

        void power() {
            for (var b : factories) check(b.power.status > .98f, "Power deficit " + pos(b) + " " + b.power.status);
            if (gun.block.hasPower && gun.block.consumesPower) check(gun.power != null && gun.power.status > .98f, "Unpowered " + pos(gun));
        }

        void drain() {
            for (int i = 0; i < 100 && gun.hasAmmo(); i++) {
                gun.useAmmo();
                uses++;
            }
            check(!gun.hasAmmo(), "Could not empty " + pos(gun));
        }

        void warm() {
            power();
            check(first > 0 && gun.hasAmmo() && received() > 0, "No usable ammo at " + pos(gun));
            System.out.printf("START %s first=%d ammo=%d received=%d%n", pos(gun), first, gun.totalAmmo, received());
            drain();
        }

        void begin() {
            baseline.putAll(delivered);
            made.putAll(crafts);
            waterAtStart = water;
            uses = 0;
        }

        void measure(int ticks) {
            int direct = 0, belt = 0;
            for (var edge : delivered.keySet()) {
                int n = delivered.get(edge) - baseline.getOrDefault(edge, 0);
                if (edge.to == gun) {
                    if (factories.contains(edge.from)) direct += n;
                    else belt += n;
                } else if (!factories.contains(edge.to)) continue;
                System.out.printf("TRANSFER %s -> %s %s count=%d%n", pos(edge.from), pos(edge.to), edge.item.name, n);
            }
            for (var b : factories) {
                int n = crafts.getOrDefault(b, 0) - made.getOrDefault(b, 0);
                System.out.printf(Locale.ROOT, "FACTORY %s crafts=%d power=%.3f%n", pos(b), n, b.power.status);
                check(n > 0, "Idle " + pos(b));
            }
            if (raw == Items.coal) {
                System.out.printf(Locale.ROOT, "WATER %.3f/s%n", (water - waterAtStart) * 60d / ticks);
                check(water > waterAtStart, "No water delivery");
            }
            System.out.printf(Locale.ROOT,
                "FLOW %s %s direct=%d belt=%d rate=%.3f/s nominalDemand=%.3f/s useAmmo=%d ticks=%d%n",
                pos(gun), ammo.name, direct, belt, (direct + belt) * 60d / ticks, demand, uses, ticks);
            check(direct > 0 && (factories.size() == 1 || belt > 0) && uses > 0, "No replenishment at " + pos(gun));
            // The window can cut through one delivery at the boundary.
            check(direct + belt + 1 >= demand * ticks / 60d, "Underfeeding " + pos(gun));
        }

        void cut() {
            var cuts = new LinkedHashSet<Building>();
            for (var b : factories) {
                var feeders = new LinkedHashSet<Building>();
                for (var t : delivered.keySet()) if (t.to == b && t.item == raw) feeders.add(t.from);
                check(!feeders.isEmpty(), "No " + raw + " feeder to " + pos(b));
                cuts.addAll(feeders);
            }
            for (var b : cuts) {
                check(transport(b) || b.block instanceof Unloader, "Unexpected feeder " + pos(b));
                System.out.printf("CUT %s at %s%n", raw.name, pos(b));
                b.tile.setAir();
            }
        }

        void stopped() {
            power();
            check(Team.crux.core().items.get(raw) > 0, "Empty stock invalidates cut for " + raw);
            check(received() == last && !gun.hasAmmo() && gun.totalAmmo < ((ItemTurret)gun.block).ammoPerShot,
                "Bypass at " + pos(gun));
            for (var b : factories) check(b.efficiency == 0 && b.items.get(ammo) == 0, "Still producing " + pos(b));
            System.out.printf("STOP %s rawReserve=%d residualAmmo=%d%n",
                pos(gun), Team.crux.core().items.get(raw), gun.totalAmmo);
        }
    }

    void victory() {
        for (int i = 0; i < hubs.length; i++) {
            check(!state.gameOver && state.rules.mission.contains(i + "/8"), "Stage " + i);
            if (i == 2 || i == 4 || i == 5) {
                int[] xy = runways[i == 2 ? 0 : i - 3];
                var factory = world.build(xy[0], xy[1]);
                check(factory.enabled && factory.power.status > .98f && factory.items.has(Items.silicon),
                    "Airport disabled or starved " + pos(factory));
            }
            int[] p = hubs[i];
            if (i != 1) {
                int[] key = relays[i == 0 ? 0 : i - 1];
                world.tile(key[0], key[1]).setAir();
                run(90);
                int x = new int[]{135,263,383,518,649,783,926,926}[i];
                check(world.build(x, p[1]).power.graph.getLastPowerProduced() == 0, "Power bypass at " + x);
            }
            world.tile(p[0], p[1]).setAir();
            run(60);
            if (i < 6) {
                check(mindustry.world.Build.validPlace(Blocks.coreShard, Team.sharded, p[0], p[1], 0),
                    "Cannot rebuild at " + p[0]);
                world.tile(p[0],p[1]).setBlock(Blocks.coreShard, Team.sharded);
                run(30);
            }
        }
        check(state.gameOver && winner == Team.sharded, "No victory event");
        System.out.println("PASS relay isolation, airport activation, rebuilds and victory");
    }

    @Override void exercise() throws Exception {
        observe();
        var map = MapIO.createMap(new Fi(Path.of(input).toAbsolutePath().toFile()), true);
        var rules = map.applyRules(Gamemode.attack);
        world.loadMap(map, rules);
        state.rules = rules;
        check(map.width == 1008 && map.height == 96 && rules.attackMode && !rules.waves && !rules.pvp
            && !rules.coreCapture && rules.canGameOver && rules.allowCoreUnloaders &&
            !rules.teams.get(Team.crux).cheat && !rules.teams.get(Team.crux).fillItems, "Attack rules");
        check(state.data.getMissingAssets().isEmpty() && content.block("dp-starweave") != null, "Missing DP");
        check(Team.crux.cores().size == 8 && Team.sharded.cores().size == 1, "Core count");
        routes(List.of());
        var lines = List.of(new Cluster(Blocks.ripple, Blocks.multiPress, 1, Items.graphite, Items.coal, 2, Items.coal),
            new Cluster(Blocks.foreshadow, Blocks.surgeSmelter, 2, Items.surgeAlloy, Items.lead, 5,
                Items.copper, Items.lead, Items.titanium, Items.silicon));
        Events.on(GameOverEvent.class, e -> winner = e.winner);
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){public float getDeltaTime(){return 1f/60f;}};
        for (int tick = 1; tick <= 1800; tick++) {
            run(1);
            for (var c : lines) if (c.first == 0 && c.gun.hasAmmo()) c.first = tick;
        }
        for (var b : Groups.build) if (b.team == Team.crux) {
            if (b instanceof TurretBuild t) check(t.hasAmmo(), "Unloaded gun " + b);
            if (b.block.consumesPower && b.power != null) check(b.power.status > .98f, "Unpowered " + b);
        }
        System.out.println("PASS all turrets loaded and buildings powered");
        for (var c : lines) c.warm();
        // Empty the guns continuously to measure delivery independent of finite magazines.
        for (int tick = 1; tick <= 2400; tick++) {
            run(1);
            for (var c : lines) {
                c.drain();
                c.power();
                if (tick == 600) c.begin();
            }
        }
        for (var c : lines) c.measure(1800);
        for (var c : lines) c.cut();
        for (int tick = 1; tick <= 1080; tick++) {
            run(1);
            for (var c : lines) {
                c.drain();
                if (tick == 660) c.last = c.received();
            }
        }
        for (var c : lines) c.stopped();
        victory();
    }
}

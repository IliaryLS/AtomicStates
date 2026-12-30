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
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.distribution.OverflowGate;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.distribution.Sorter;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.Unloader;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;

/**
 * Compile alongside RuinCheck.java. Pass a trial map, optionally followed by
 * the expected count of distinct active rear core outlets (8 on the old map).
 * If both smelters share one unfiltered unloader, test its removal and
 * restoration before severing core supplies. All tests happen in memory.
 */
public final class RuinClusterCheck extends RuinCheck {
    record Transfer(Building from, Building to, Item item) {}
    private final Map<Transfer, Integer> delivered = new LinkedHashMap<>();
    private final Map<Building, Integer> crafts = new LinkedHashMap<>();
    private float water;
    private UnloaderBuild activeUnloader;
    private static int expectedRearOutlets;

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2)
            throw new IllegalArgumentException("RuinClusterCheck map.msav [expectedRearOutlets]");
        if (args.length == 2) expectedRearOutlets = Integer.parseInt(args[1]);
        input = args[0];
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new RuinClusterCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    private static String pos(Building b) {
        String label = b.block.name + "(" + b.tile.x + "," + b.tile.y + ")";
        if (b instanceof UnloaderBuild u) label += "[" + (u.sortItem == null ? "any" : u.sortItem.name) + "]";
        return label;
    }

    private void record(Building from, Building to, Item item) {
        if (to.team != Team.crux || from == to) return;
        if (from == null || from.team != to.team) throw new AssertionError("Unexpected sender to " + pos(to));
        if (!to.proximity.contains(from)) {
            check(from instanceof ItemBridgeBuild bridge && bridge.link == to.pos()
                && (from.tile.x == to.tile.x || from.tile.y == to.tile.y)
                && Math.abs(from.tile.x - to.tile.x) + Math.abs(from.tile.y - to.tile.y) <= 4,
                "Non-neighbor delivery " + pos(from) + " to " + pos(to));
        }
        delivered.merge(new Transfer(from, to, item), 1, Integer::sum);
    }

    // Observe the native receiving method after it has updated inventory. No
    // test power, item grants, substitute recipes or synthetic sources.
    private void observe() {
        // Native unloaders invoke handleItem on the receiver and removeStack on
        // the donor. Observe both ends to distinguish core supplies from exchanges.
        var unloader = (Unloader)Blocks.unloader;
        unloader.buildType = () -> unloader.new UnloaderBuild() {
            @Override public void updateTile() {
                activeUnloader = this;
                try { super.updateTile(); } finally { activeUnloader = null; }
            }
        };
        for (var b : List.of(Blocks.coreFoundation, Blocks.coreNucleus)) {
            var core = (CoreBlock)b;
            core.buildType = () -> core.new CoreBuild() {
                @Override public int removeStack(Item item, int amount) {
                    int n = super.removeStack(item, amount);
                    if (activeUnloader != null && n == 1) record(this, activeUnloader, item);
                    return n;
                }
            };
        }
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

                @Override public int removeStack(Item item, int amount) {
                    int n = super.removeStack(item, amount);
                    if (activeUnloader != null && n == 1) record(this, activeUnloader, item);
                    return n;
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
        for (var block : List.of(Blocks.conveyor, Blocks.titaniumConveyor, Blocks.router, Blocks.junction,
                Blocks.itemBridge, Blocks.sorter, Blocks.invertedSorter, Blocks.overflowGate, Blocks.underflowGate)) {
            if (block instanceof Conveyor b) b.buildType = () -> b.new ConveyorBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
            if (block instanceof Router b) b.buildType = () -> b.new RouterBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
            if (block instanceof Junction b) b.buildType = () -> b.new JunctionBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
            if (block instanceof BufferedItemBridge b) b.buildType = () -> b.new BufferedItemBridgeBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
            if (block instanceof Sorter b) b.buildType = () -> b.new SorterBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
            if (block instanceof OverflowGate b) b.buildType = () -> b.new OverflowGateBuild() {
                @Override public void handleItem(Building source, Item item) {
                    super.handleItem(source, item);
                    record(source, this, item);
                }
            };
        }
    }

    private static boolean transport(Building b) {
        return b.block instanceof Conveyor || b.block instanceof Router || b.block instanceof Junction
            || b.block instanceof ItemBridge || b.block instanceof Sorter || b.block instanceof OverflowGate
            || b.block instanceof Unloader;
    }

    private final class Cluster {
        final ItemTurretBuild gun;
        final Item ammo;
        final Building core;
        final Item[] ingredients;
        final Map<Item, Set<Building>> outlets = new LinkedHashMap<>();
        Item raw;
        final List<GenericCrafterBuild> factories = new ArrayList<>();
        final double demand;
        int first, uses;
        int drawn, cost, yieldPerCraft, reserve;
        int last, lastCrafts, lastCraftTick, lastDeliveryTick;
        final Map<Transfer, Integer> baseline = new HashMap<>();
        final Map<Building, Integer> made = new HashMap<>();
        float waterAtStart;

        Cluster(Block turret, Block factory, int count, Item ammo, Item raw, int hub, Item... ingredients) {
            this.ammo = ammo;
            this.raw = raw;
            this.ingredients = ingredients;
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
            if (count == 1) check(gun.proximity.contains(factories.get(0)), "Expected direct " + factory);
            core = world.build(hubs[hub][0], hubs[hub][1]);
            for (var item : ingredients) check(core.proximity.contains(
                b -> b instanceof UnloaderBuild u && (u.sortItem == null || u.sortItem == item) && u.team == core.team),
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

        int volume(Transfer edge) {
            return delivered.getOrDefault(edge, 0) - baseline.getOrDefault(edge, 0);
        }

        // Use only handoffs actually observed during the measurement window.
        void trace(Building start, Building end, Item item) {
            var queue = new ArrayDeque<Building>();
            var parent = new HashMap<Building, Building>();
            queue.add(start);
            parent.put(start, null);
            while (!queue.isEmpty() && !parent.containsKey(end)) {
                var b = queue.remove();
                for (var edge : delivered.keySet()) {
                    if (edge.from != b || edge.item != item || parent.containsKey(edge.to) || volume(edge) <= 0) continue;
                    parent.put(edge.to, b);
                    queue.add(edge.to);
                }
            }
            check(parent.containsKey(end), "No active " + item + " path from " + pos(start) + " to " + pos(end));
            var path = new LinkedList<Building>();
            for (var b = end; b != null; b = parent.get(b)) path.addFirst(b);
            var via = new StringJoiner(" -> ");
            for (var b : path) if (!(b.block instanceof Conveyor)) via.add(pos(b));
            System.out.printf("PATH %s links=%d %s%n", item.name, path.size() - 1, via);
        }

        // A shortest path alone may omit a second active outlet feeding the
        // same network. Walk backwards from every factory, ignoring cycles
        // caused by bidirectional exchanges between the smelters.
        Set<Building> sources(Item item) {
            var result = new LinkedHashSet<Building>();
            var queue = new ArrayDeque<Building>(factories);
            var visited = new HashSet<Building>(factories);
            while (!queue.isEmpty()) {
                var b = queue.remove();
                for (var edge : delivered.keySet()) {
                    if (edge.to != b || edge.item != item || volume(edge) <= 0) continue;
                    if (edge.from == core) {
                        check(b instanceof UnloaderBuild u && (u.sortItem == null || u.sortItem == item),
                            "Unexpected " + item + " outlet " + pos(b));
                        result.add(b);
                    } else if (visited.add(edge.from)) {
                        queue.add(edge.from);
                    }
                }
            }
            return result;
        }

        void network() {
            var ports = new HashSet<Building>();
            int shared = 0;
            for (var item : ingredients) {
                for (var b : factories) trace(core, b, item);
                var starts = sources(item);
                outlets.put(item, starts);
                if (starts.size() == 1 && factories.size() > 1) shared++;
                ports.addAll(starts);
            }
            for (var b : factories) trace(b, gun, ammo);
            for (var edge : delivered.keySet()) if (factories.contains(edge.from)
                && edge.to instanceof UnloaderBuild && volume(edge) > 0) {
                System.out.printf("EXCHANGE %s -> %s %s count=%d%n", pos(edge.from), pos(edge.to),
                    edge.item.name, volume(edge));
            }
            System.out.printf("NETWORK %s activeOutlets=%d sharedItems=%d%n", pos(core), ports.size(), shared);
            if (ammo == Items.surgeAlloy && expectedRearOutlets > 0)
                check(ports.size() == expectedRearOutlets, "Unexpected rear outlet count " + ports.size());
        }

        void measure(int ticks) {
            int direct = 0, belt = 0, viaUnloader = 0;
            for (var edge : delivered.keySet()) {
                int n = volume(edge);
                if (n == 0) continue;
                if (edge.to == gun) {
                    if (factories.contains(edge.from)) direct += n;
                    else if (edge.from instanceof UnloaderBuild) viaUnloader += n;
                    else belt += n;
                } else if (!factories.contains(edge.to)) continue;
                System.out.printf("TRANSFER %s -> %s %s count=%d%n", pos(edge.from), pos(edge.to), edge.item.name, n);
            }
            for (var b : factories) {
                int n = produced(b);
                System.out.printf(Locale.ROOT, "FACTORY %s crafts=%d power=%.3f%n", pos(b), n, b.power.status);
                check(n > 0, "Idle " + pos(b));
            }
            if (raw == Items.coal) {
                System.out.printf(Locale.ROOT, "WATER %.3f/s%n", (water - waterAtStart) * 60d / ticks);
                check(water > waterAtStart, "No water delivery");
            }
            System.out.printf(Locale.ROOT,
                "FLOW %s %s direct=%d belt=%d unloader=%d rate=%.3f/s nominalDemand=%.3f/s useAmmo=%d ticks=%d%n",
                pos(gun), ammo.name, direct, belt, viaUnloader,
                (direct + belt + viaUnloader) * 60d / ticks, demand, uses, ticks);
            network();
            check(uses > 0 && direct + belt + viaUnloader + 1e-5 >= demand * ticks / 60d, "Shortfall at " + pos(gun));
        }

        void sample(int settle, int ticks) {
            for (int tick = 1; tick <= settle + ticks; tick++) {
                run(1);
                drain();
                power();
                if (tick == settle) begin();
            }
        }

        int produced(Building b) {
            return crafts.getOrDefault(b, 0) - made.getOrDefault(b, 0);
        }

        void exchangeTest(int ticks) {
            if (factories.size() != 2) return;
            var a = factories.get(0);
            var b = factories.get(1);
            UnloaderBuild exchange = null;
            for (var other : a.proximity) if (other instanceof UnloaderBuild u && u.sortItem == null
                && b.proximity.contains(u) && !core.proximity.contains(u)) {
                check(exchange == null, "Expected a single exchange link");
                exchange = u;
            }
            if (exchange == null) return;

            // Item transfers can reverse as buffers fill. Determine the donor
            // by the net flow over the baseline, independent of placement order.
            int netFromA = 0;
            for (var item : ingredients) {
                netFromA += volume(new Transfer(a, exchange, item)) - volume(new Transfer(exchange, a, item));
            }
            check(netFromA != 0, "Idle exchange " + pos(exchange));
            var donor = netFromA > 0 ? a : b;
            var recipient = netFromA > 0 ? b : a;
            int normal = produced(donor);
            var site = exchange.tile;
            System.out.printf("SINGLE CUT %s donor=%s recipient=%s netItems=%d%n",
                pos(exchange), pos(donor), pos(recipient), Math.abs(netFromA));
            site.setAir();
            sample(600, ticks);
            int incoming = 0;
            for (var edge : delivered.keySet()) if (edge.to == gun) incoming += volume(edge);
            System.out.printf(Locale.ROOT,
                "ISOLATION ticks=%d donorCrafts=%d recipientCrafts=%d delivered=%d rate=%.3f/s demand=%.3f/s%n",
                ticks, produced(donor), produced(recipient), incoming, incoming * 60d / ticks, demand);
            check(normal > 0 && produced(donor) == normal && produced(recipient) == 0
                && incoming == normal && incoming * 60d / ticks < demand, "Unexpected exchange cut behavior");
            for (var item : ingredients) check(core.items.has(item), "Out of " + item + " after exchange cut");

            site.setBlock(Blocks.unloader, core.team);
            check(site.build instanceof UnloaderBuild restored && restored.sortItem == null, "Failed to restore exchange");
            System.out.println("RESTORE " + pos(site.build));
            sample(900, ticks);
            measure(ticks);
            check(produced(donor) == normal && produced(recipient) == normal, "Incomplete recovery");
            System.out.println("PASS exchange removal, isolation and restoration");
        }

        void cut() {
            // Prefer the single shared lead outlet. If only another ingredient
            // is shared, cut that one. Legacy layouts require both outlets.
            if (outlets.get(raw).size() > 1) {
                for (var item : ingredients) if (outlets.get(item).size() == 1) {
                    raw = item;
                    break;
                }
            }
            var recipe = (GenericCrafter)factories.get(0).block;
            for (var c : recipe.consumers) if (c instanceof ConsumeItems inputs)
                for (var stack : inputs.items) if (stack.item == raw) cost += stack.amount;
            for (var stack : recipe.outputItems) if (stack.item == ammo) yieldPerCraft += stack.amount;
            check(cost > 0 && yieldPerCraft > 0, "Unknown recipe " + recipe);
            for (var b : outlets.get(raw)) drawn += delivered.getOrDefault(new Transfer(core, b, raw), 0);
            reserve = core.items.get(raw);
            last = received();
            lastCrafts = batches();
            int buffered = drawn - lastCrafts * cost;
            System.out.printf("BUFFER %s drawn=%d used=%d stored=%d inTransit=%d reserve=%d%n",
                raw.name, drawn, lastCrafts * cost, stored(), buffered - stored(), reserve);
            check(buffered >= stored() && reserve > 0, "Invalid pre-cut inventory for " + raw);
            for (var b : outlets.get(raw)) {
                System.out.printf("CUT %s at %s%n", raw.name, pos(b));
                b.tile.setAir();
            }
        }

        int batches() {
            return factories.stream().mapToInt(b -> crafts.getOrDefault(b, 0)).sum();
        }

        int stored() {
            return factories.stream().mapToInt(b -> b.items.get(raw)).sum();
        }

        // Buffered bridges retain items outside the visible item modules. Count
        // withdrawals minus recipe costs rather than guessing the line delay.
        boolean settled(int tick) {
            power();
            check(core.items.get(raw) == reserve, "Reserve changed after cut for " + raw);
            int done = batches(), incoming = received();
            if (done != lastCrafts) {
                lastCraftTick = tick;
                lastCrafts = done;
            }
            if (incoming != last) {
                lastDeliveryTick = tick;
                last = incoming;
            }
            return tick - Math.max(lastCraftTick, lastDeliveryTick) >= 720
                && drawn == done * cost + stored() && incoming == done * yieldPerCraft;
        }

        void stopped(int tick) {
            System.out.printf("STOP %s rawReserve=%d residualAmmo=%d stored=%d lastCraft=%d lastDelivery=%d checked=%d%n",
                pos(gun), core.items.get(raw), gun.totalAmmo, stored(), lastCraftTick, lastDeliveryTick, tick);
            check(settled(tick), "Unsettled production or undisclosed feed at " + pos(gun));
            check(!gun.hasAmmo() && gun.totalAmmo < ((ItemTurret)gun.block).ammoPerShot, "Bypass at " + pos(gun));
            for (var b : factories) check(b.efficiency == 0 && b.items.get(ammo) == 0 && b.items.get(raw) < cost,
                "Still able to produce " + pos(b));
        }
    }

    void victory(List<Cluster> lines) {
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
                for (var c : lines) if (c.core == world.build(p[0], p[1])) {
                    for (var b : c.factories) check(b.power.graph.getLastPowerProduced() == 0,
                        "Factory bypasses relay " + pos(b));
                    System.out.printf("ISOLATED %s factories=%d%n", pos(c.core), c.factories.size());
                }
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
        for (var c : lines) c.exchangeTest(1800);
        for (var c : lines) c.cut();
        int tick = 0;
        while (tick < 5400) {
            run(1);
            tick++;
            boolean done = true;
            for (var c : lines) {
                c.drain();
                done &= c.settled(tick);
            }
            if (tick >= 2460 && done) break;
        }
        for (var c : lines) c.stopped(tick);
        victory(lines);
    }
}

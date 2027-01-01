import mindustry.content.Blocks;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.distribution.Conveyor;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.defense.Wall;
import mindustry.world.blocks.distribution.Router;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import mindustry.world.blocks.storage.Unloader;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;

import java.util.*;
import static mindustry.Vars.world;

/**
 * Build-time routing for a loaded Mindustry world. One filtered unloader per
 * core or warehouse and item group, one path to each turret or factory. No ticks,
 * world processors, floor replacement or artificial item generation.
 */
public final class AmmoRouter {
    public record Span(Tile sender, Tile receiver) {}
    public record Line(Tile outlet, List<Tile> belts, List<Tile> splits, List<Span> bridges) {}

    public static Line route(Building store, Item ammo, List<Building> guns) {
        return route(store, ammo, guns, null);
    }

    /** Optionally pin the unloader to one empty tile on the source perimeter. */
    public static Line route(Building store, Item ammo, List<Building> guns, Tile outlet) {
        return route(store, ammo, guns, outlet, new Tile[0]);
    }

    /** Ordered checkpoints lie between the source and the first possible split. */
    public static Line route(Building store, Item ammo, List<Building> guns, Tile outlet, Tile... checkpoints) {
        if (!(store instanceof CoreBuild || store instanceof StorageBuild) || store.tile.build != store
                || !store.canUnload() || ammo == null || guns.isEmpty())
            throw new IllegalArgumentException("Expected an unloadable core or warehouse, item and at least one target");
        var order = new ArrayList<>(guns);
        var seen = new HashSet<Building>();
        for (var gun : order) {
            if (gun == null || gun.tile.build != gun || gun.team != store.team || !seen.add(gun)
                    || !accepts(gun, ammo))
                throw new IllegalArgumentException("Invalid, duplicate or incompatible target " + gun + " for " + ammo);
        }
        // Grow a trunk to the far end first. Subsequent searches stop at the
        // closest safe tap on any branch. Ties preserve the caller's order.
        order.sort(Comparator.comparingDouble((Building g) -> g.dst2(store)).reversed());
        var plan = new AmmoRouter();
        for (var via : checkpoints) {
            if (via == null || plan.next.containsKey(via))
                throw new IllegalArgumentException("Invalid or already traversed checkpoint " + via);
            plan.connect(store, null, outlet, via);
        }
        for (var gun : order) plan.connect(store, gun, outlet, null);
        return plan.install(store, ammo);
    }

    private final Map<Tile, Tile> next = new LinkedHashMap<>();
    private final Set<Tile> splits = new LinkedHashSet<>();
    private final Set<Tile> trunk = new HashSet<>();
    private final List<Span> bridges = new ArrayList<>();
    private final Set<Tile> ends = new HashSet<>();
    private Tile root;

    private static boolean accepts(Building gun, Item ammo) {
        if (gun.block instanceof ItemTurret turret) return turret.ammoTypes.containsKey(ammo);
        if (gun instanceof UnitFactoryBuild factory) {
            var plans = ((UnitFactory)factory.block).plans;
            if (factory.currentPlan >= 0 && factory.currentPlan < plans.size)
                for (var stack : plans.get(factory.currentPlan).requirements) if (stack.item == ammo) return true;
        }
        return false;
    }

    private AmmoRouter() {}

    private static boolean free(Tile t) {
        return t != null && t.block() == Blocks.air && t.overlay() == Blocks.air
            && t.floor().placeableOn && !t.floor().isLiquid && !t.floor().solid;
    }

    // Unloaders and routers can send sideways. Keep them away from any
    // unintended receivers. A conveyor pointing at a new segment can inject items too.
    private boolean usable(Tile t) {
        if (!free(t)) return false;
        for (int i = 0; i < 4; i++) {
            Tile n = t.nearby(i);
            if (n == null) continue;
            if (splits.contains(n) || ends.contains(n) || n == root || n.block() instanceof Router
                    || n.block() instanceof Unloader || n.block() instanceof ItemBridge
                    || (n.block() instanceof Conveyor && n.nearby(n.build.rotation) == t)) return false;
        }
        return true;
    }

    private boolean canUnload(Tile t, Tile out, Building store) {
        boolean touches = false;
        for (int i = 0; i < 4; i++) {
            var n = t.nearby(i);
            if (n == null) continue;
            if (n.build == store) touches = true;
            else if (n != out && n.block().hasItems) return false;
        }
        return touches;
    }

    private boolean canSplit(Tile t, Tile branch) {
        if (t == root || splits.contains(t) || ends.contains(t)) return false;
        for (int i = 0; i < 4; i++) {
            Tile n = t.nearby(i);
            if (n == null) continue;
            if (splits.contains(n)) return false;
            if (n == branch || next.get(t) == n || next.get(n) == t) continue;
            if (next.containsKey(n) || n.block().hasItems) return false;
        }
        return true;
    }

    // Each exposed edge is a possible source port or delivery point, including
    // the offset anchors of even-sized buildings.
    private static void perimeter(Building b, java.util.function.BiConsumer<Tile, Tile> visit) {
        int low = -(b.block.size - 1) / 2, high = b.block.size / 2;
        for (int a = low; a <= high; a++) for (int c = low; c <= high; c++) {
            var edge = world.tile(b.tile.x + a, b.tile.y + c);
            for (int d = 0; d < 4; d++) {
                var t = edge.nearby(d);
                if (t != null && t.build != b) visit.accept(t, edge);
            }
        }
    }

    // Backward A*: the path points in the direction items will travel. Keep
    // arrival headings separate so an equal-length, straighter route can win.
    private record Heading(Tile tile, int dir, boolean sender) {}
    private record Step(Heading at, Tile out, Step parent, int length, int spans, int bends, int h, int serial) {
        int score() { return length + h; }
    }

    private static final class Search {
        final List<Tile> goals = new ArrayList<>();
        final Map<Heading, Step> best = new HashMap<>();
        final PriorityQueue<Step> open = new PriorityQueue<>(Comparator.comparingInt(Step::score)
            .thenComparingInt(Step::spans).thenComparingInt(Step::bends).thenComparingInt(Step::h).thenComparingInt(Step::serial));
        int serial;

        void offer(Tile t, Tile out, Step parent) {
            if (t == null) return;
            int dir = out == null ? -1 : t.absoluteRelativeTo(out.x, out.y);
            int distance = parent == null ? 0 : Math.abs(t.x - out.x) + Math.abs(t.y - out.y);
            var at = new Heading(t, dir, distance > 1);
            int length = parent == null ? 0 : parent.length + distance;
            int spans = parent == null ? 0 : parent.spans + (at.sender ? 1 : 0);
            int bends = parent == null ? 0 : parent.bends + (parent.at.dir >= 0 && parent.at.dir != dir ? 1 : 0);
            var old = best.get(at);
            if (old != null && (old.length < length || old.length == length &&
                (old.spans < spans || old.spans == spans && old.bends <= bends))) return;
            // Nearest possible terminal ignoring obstacles is a lower bound on a four-way grid.
            int h = Integer.MAX_VALUE;
            for (var g : goals) h = Math.min(h, Math.abs(t.x - g.x) + Math.abs(t.y - g.y));
            var step = new Step(at, out, parent, length, spans, bends, h, serial++);
            best.put(at, step);
            open.add(step);
        }
    }

    // Consider one native unpowered item bridge across a continuous obstacle.
    // Its range counts the distance between pads, not just the skipped cells.
    private void offerBridge(Search search, Step step) {
        if (step.at.dir < 0 || step.at.sender) return;
        int back = (step.at.dir + 2) % 4;
        Tile receiver = step.at.tile, p = receiver.nearby(back);
        int range = Math.min(4, ((ItemBridge)Blocks.itemBridge).range);
        for (int gap = 1; gap < range; gap++) {
            if (p == null || free(p) || p.floor() == Blocks.coreZone
                    || p.build != null && !(p.block() instanceof Wall || p.block() instanceof Conveyor)) return;
            p = p.nearby(back);
            if (!free(p)) continue;
            if (next.containsKey(p)) return;
            // An unlinked receiver can dump sideways. Reserve both flanks.
            for (var pad : new Tile[]{receiver, p}) for (int side : new int[]{1, 3}) {
                var n = pad.nearby((back + side) % 4);
                if (n != null && (n.block().hasItems || next.containsKey(n))) return;
            }
            search.offer(p, receiver, step);
            return;
        }
    }

    private void connect(Building store, Building gun, Tile outlet, Tile via) {
        var search = new Search();
        if (root == null) {
            if (outlet != null) search.goals.add(outlet);
            else perimeter(store, (t, edge) -> search.goals.add(t));
        } else {
            for (var t : next.keySet()) {
                if (next.get(t) == null || !trunk.contains(t) && t != root && !splits.contains(t) && !ends.contains(t))
                    search.goals.add(t);
            }
        }
        if (search.goals.isEmpty()) throw new IllegalStateException("No available tap on line from " + store);
        if (gun == null) search.offer(via, null, null);
        else perimeter(gun, (t, edge) -> search.offer(t, edge, null));

        while (!search.open.isEmpty()) {
            Step step = search.open.remove();
            if (search.best.get(step.at) != step) continue;
            Tile t = step.at.tile;
            if (next.containsKey(t)) {
                if (next.get(t) != null) {
                    if (trunk.contains(t) || !canSplit(t, step.out)) continue;
                    splits.add(t);
                    step = step.parent;
                }
            } else {
                if (!usable(t)) continue;
                boolean port = root == null && !step.at.sender && t != via
                    && (outlet == null || t == outlet) && canUnload(t, step.out, store);
                if (t.floor() == Blocks.coreZone && !(port && store instanceof CoreBuild)) continue;
                if (!port) {
                    if (step.at.sender) {
                        // The incoming tile must line up with this bridge.
                        search.offer(t.nearby((step.at.dir + 2) % 4), t, step);
                    } else {
                        for (int d = 0; d < 4; d++)
                            if (d != step.at.dir) search.offer(t.nearby(d), t, step);
                        offerBridge(search, step);
                    }
                    continue;
                }
                root = t;
            }
            for (; step != null; step = step.parent) {
                next.put(step.at.tile, step.out);
                if (step.at.sender) {
                    bridges.add(new Span(step.at.tile, step.out));
                    ends.add(step.at.tile);
                    ends.add(step.out);
                }
            }
            // A checkpoint has no successor until the next leg is connected.
            // The entire feeder up to and including it must remain untappable.
            if (gun == null) trunk.addAll(next.keySet());
            return;
        }
        throw new IllegalStateException("No safe ammo route from " + store + " to " + (gun == null ? via : gun)
            + (outlet == null ? "" : " via " + outlet.x + "," + outlet.y));
    }

    // Only commit after every gun has a path. A blocked line leaves no partial belts.
    private Line install(Building store, Item ammo) {
        List<Tile> belts = new ArrayList<>();
        for (var e : next.entrySet()) {
            Tile t = e.getKey();
            Block block = t == root ? Blocks.unloader : splits.contains(t) ? Blocks.router
                : ends.contains(t) ? Blocks.itemBridge : Blocks.titaniumConveyor;
            if (block == Blocks.titaniumConveyor) belts.add(t);
            t.setBlock(block, store.team, block == Blocks.itemBridge ? 0 : t.relativeTo(e.getValue()));
        }
        for (var bridge : bridges) ((ItemBridgeBuild)bridge.sender.build).link = bridge.receiver.pos();
        ((UnloaderBuild)root.build).sortItem = ammo;
        return new Line(root, List.copyOf(belts), List.copyOf(splits), List.copyOf(bridges));
    }
}

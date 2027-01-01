import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.nio.file.Files;
import java.util.List;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemEntry;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import static mindustry.Vars.*;

/** Synthetic v160.8 checks with vanilla content, real belts and no map-specific coordinates. */
public final class AmmoRouterCheck implements ApplicationListener {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static Building place(int x, int y, Block block) {
        world.tile(x, y).setBlock(block, Team.sharded, 0);
        return world.build(x, y);
    }

    static int count(Block block) {
        int n = 0;
        for (var tile : world.tiles) if (tile.block() == block && tile.isCenter()) n++;
        return n;
    }

    static String snapshot() {
        var text = new StringBuilder();
        for (var t : world.tiles) {
            text.append(t.floorID()).append('/').append(t.overlayID()).append('/').append(t.blockID());
            if (t.build != null) text.append('/').append(t.build.id).append('/').append(t.build.rotation);
            text.append(';');
        }
        return text.toString();
    }

    static void reject(Building store, Item ammo, List<Building> guns) {
        String before = snapshot();
        try {
            AmmoRouter.route(store, ammo, guns);
            throw new AssertionError("Accepted invalid route to " + guns);
        } catch (IllegalArgumentException | IllegalStateException expected) {
            check(before.equals(snapshot()), "Rejected route left a partial build");
        }
    }

    static void tick(int ticks) {
        for (int i = 0; i < ticks; i++) {
            Time.delta = 1;
            logic.update();
        }
    }

    static void loaded(Building b, Item ammo) {
        var t = (ItemTurretBuild)b;
        check(t.hasAmmo(), "No ammunition at " + b);
        for (var entry : t.ammo) check(((ItemEntry)entry).item == ammo, "Cross-feed at " + b);
    }

    static void exercise() {
        state.rules.canGameOver = false;
        state.rules.loadout.clear();
        world.loadGenerator(110, 62, tiles -> {
            tiles.fill();
            for (var t : tiles) t.setFloor(Blocks.stone.asFloor());
        });

        // The unloader itself spans the one-cell gap between a 2x2 container and a 2x2 gun.
        var near = place(55, 12, Blocks.container);
        var direct = place(58, 12, Blocks.salvo);
        near.items.add(Items.thorium, 150);
        AmmoRouter.route(near, Items.thorium, List.of(direct));
        check(count(Blocks.unloader) == 1 && count(Blocks.titaniumConveyor) == 0 &&
            count(Blocks.router) == 0, "Direct delivery took a detour");

        var stock = place(7, 22, Blocks.vault);
        stock.items.add(Items.graphite, 700);
        stock.items.add(Items.copper, 100);
        var guns = List.of(place(30, 11, Blocks.salvo), place(39, 22, Blocks.ripple),
            place(32, 34, Blocks.spectre));
        for (int y = 8; y <= 35; y++) place(18, y, Blocks.copperWall);
        AmmoRouter.route(stock, Items.graphite, guns);
        check(count(Blocks.unloader) == 2 && count(Blocks.router) > 0, "Expected one shared branch line");
        for (int y = 8; y <= 35; y++)
            check(world.tile(18, y).block() == Blocks.copperWall, "Wall overwritten at y=" + y);

        // Both salvos accept both items. Compare the entire ammo stack after each refill.
        var lower = place(7, 48, Blocks.vault);
        var upper = place(7, 51, Blocks.vault);
        var a = place(35, 48, Blocks.salvo);
        var b = place(35, 50, Blocks.salvo);
        lower.items.add(Items.copper, 500);
        upper.items.add(Items.graphite, 500);
        AmmoRouter.route(lower, Items.copper, List.of(a));
        AmmoRouter.route(upper, Items.graphite, List.of(b));
        for (var t : world.tiles)
            if (t.build instanceof UnloaderBuild u) check(u.sortItem != null, "Unfiltered " + u);

        var spare = place(52, 41, Blocks.vault);
        // Farthest-first search must discard the successful first path if the next gun is sealed.
        var open = place(64, 24, Blocks.salvo);
        var sealed = place(63, 43, Blocks.salvo);
        for (int i = -1; i <= 2; i++) for (int j = -1; j <= 2; j++) {
            if (i == -1 || i == 2 || j == -1 || j == 2) place(63 + i, 43 + j, Blocks.copperWall);
        }
        spare.items.add(Items.graphite, 200);
        spare.items.add(Items.coal, 200);
        reject(spare, Items.graphite, List.of(open, sealed));
        reject(spare, Items.coal, List.of(open));

        // A three-wide core on a 5x5 pad must use its own outer ring for the port.
        for (int x = 49; x <= 53; x++) for (int y = 51; y <= 55; y++)
            world.tile(x, y).setFloor(Blocks.coreZone.asFloor());
        var core = place(51, 53, Blocks.coreShard);
        var pair = List.of(place(59, 50, Blocks.salvo), place(66, 53, Blocks.salvo));
        state.rules.allowCoreUnloaders = false;
        reject(core, Items.graphite, pair);
        state.rules.allowCoreUnloaders = true;
        var port = world.tile(53, 53);
        var via = world.tile(61, 58);
        world.tile(58, 55).setOverlay(Blocks.oreLead);
        world.tile(59, 55).setFloor(Blocks.deepwater.asFloor());
        var line = AmmoRouter.route(core, Items.graphite, pair, port, via);
        check(line.outlet() == port && line.belts().contains(via) && line.splits().size() == 1,
            "Lost pinned port or required checkpoint");
        check(world.tile(58, 55).block() == Blocks.air && world.tile(59, 55).block() == Blocks.air,
            "Built over ore or water");

        // Gaps of 1..3 need a single linked pair. A four-cell channel with
        // no path around it must fail without creating a partial feeder.
        var crossed = new java.util.ArrayList<Building>();
        var spans = new java.util.ArrayList<AmmoRouter.Span>();
        for (int gap = 1; gap <= 3; gap++) {
            int y = gap * 14;
            for (int x = 84; x < 84 + gap; x++) for (int v = y-5; v <= y+5; v++)
                world.tile(x, v).setFloor(Blocks.deepwater.asFloor());
            var source = place(76, y, Blocks.vault);
            source.items.add(Items.copper, 300);
            var target = place(95, y, Blocks.salvo);
            var route = AmmoRouter.route(source, Items.copper, List.of(target));
            check(route.bridges().size() == 1, "Wrong bridge count for " + gap);
            var span = route.bridges().get(0);
            check(span.receiver().x - span.sender().x == gap + 1 && span.receiver().y == span.sender().y
                && ((ItemBridgeBuild)span.sender().build).link == span.receiver().pos(), "Bad bridge link");
            for (int x = 84; x < 84 + gap; x++)
                check(world.tile(x, span.receiver().y).block() == Blocks.air, "Paved over canal");
            crossed.add(target);
            spans.add(span);
        }
        for (int x = 100; x < 104; x++) for (int y = 0; y < world.height(); y++)
            world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        reject(stock, Items.graphite, List.of(place(106, 20, Blocks.salvo)));

        logic.play();
        core.items.add(Items.graphite, 500);
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){return 1f / 60f;} };
        tick(1600);
        for (int round = 0; ; round++) {
            loaded(direct, Items.thorium);
            loaded(a, Items.copper);
            loaded(b, Items.graphite);
            for (var gun : guns) loaded(gun, Items.graphite);
            if (round == 3) break;
            for (var gun : List.of(direct, a, b, guns.get(0), guns.get(1), guns.get(2))) {
                var turret = (ItemTurretBuild)gun;
                for (int i = 0; i < 128 && turret.hasAmmo(); i++) turret.useAmmo();
                check(!turret.hasAmmo(), "Failed to drain " + gun);
            }
            tick(480);
        }
        check(stock.items.get(Items.graphite) < 700 && stock.items.get(Items.copper) == 100,
            "Incorrect filtered withdrawal");
        for (var gun : pair) loaded(gun, Items.graphite);
        for (var gun : crossed) loaded(gun, Items.copper);
        spans.get(2).sender().setAir();
        via.setAir();
        var disconnected = new java.util.ArrayList<>(pair);
        disconnected.add(crossed.get(2));
        for (int i = 0; i < 100; i++) {
            for (var gun : disconnected) {
                var t = (ItemTurretBuild)gun;
                for (int k = 0; k < 128 && t.hasAmmo(); k++) t.useAmmo();
            }
            tick(5);
        }
        tick(240);
        for (var gun : disconnected) check(!((ItemTurretBuild)gun).hasAmmo(), "Checkpoint bypass at " + gun);
        for (int i = 0; i < 2; i++) loaded(crossed.get(i), Items.copper);
        check(core.items.get(Items.graphite) > 0, "Empty source invalidated cut test");
        System.out.println("PASS core, checkpoint, direct, bridges across 1..3, blocked 4, cut, wall, three sizes, adjacent ammo, refill, rollback");
    }

    public static void main(String[] args) {
        headless = true;
        loadLocales = false;
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new AmmoRouterCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(new Fi(Files.createTempDirectory("ammo-router-").toFile()));
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            logic = new Logic();
            netServer = new NetServer();
            exercise();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.EventType.ServerLoadEvent;
import mindustry.game.Team;
import mindustry.gen.Player;
import mindustry.io.MapIO;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.net.Administration.ActionType;
import mindustry.net.Administration.PlayerAction;
import mindustry.world.Block;
import java.nio.file.*;
import static mindustry.Vars.*;
import static mindustry.net.Administration.ActionType.*;

/** Run the actual hidden mod and Mindustry action pipeline in a fresh headless directory. */
public class GuardCheck implements ApplicationListener {
    final Fi level;
    final Path home;
    final String fixture;
    Player visitor;

    GuardCheck(String[] args) throws Exception {
        level = new Fi(Path.of(args[0]).toAbsolutePath().toFile());
        fixture = args.length > 1 ? Files.readString(Path.of(args[1])) : null;
        home = Files.createTempDirectory(Path.of("dist"), "as-guard-").toAbsolutePath();
        Path root = Path.of("tools/tutorial/server/as-tutorial-guard");
        Path dest = home.resolve("mods/as-tutorial-guard");
        Files.createDirectories(dest.resolve("scripts"));
        for (var name : new String[]{"mod.json", "scripts/main.js"}) {
            Files.copy(root.resolve(name), dest.resolve(name));
        }
    }

    public static void main(String[] args) throws Exception {
        var test = new GuardCheck(args);
        System.setProperty("mindustry.data.dir", test.home.toString());
        headless = true;
        loadLocales = false;
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(test, error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    String js(String code) {
        return mods.getScripts().runConsole(code);
    }

    void load(boolean tagged) throws Exception {
        logic.reset();
        var map = MapIO.createMap(level, true);
        world.loadMap(map, map.rules());
        state.rules = map.rules();
        state.set(GameState.State.playing);
        check(!world.isInvalidMap(), "wrong test map");
        if (!tagged) {
            state.rules.tags.remove("asMaintenance");
            state.map.tags.remove("asMaintenance");
        } else if (fixture != null) {
            state.rules.tags.put("asMaintenance", "1");
            state.rules.tags.put("asProtected", fixture);
            // For pre-export tests only, populate new maintenance pads in memory.
            for (var line : fixture.strip().lines().toList()) {
                String[] fields = line.split(",");
                var tile = world.tile(Integer.parseInt(fields[0]), Integer.parseInt(fields[1]));
                if (tile.block() == Blocks.air) tile.setBlock(content.block(fields[2]), Team.sharded);
            }
        }
    }

    boolean allowed(ActionType type, int x, int y, Block target) {
        return netServer.admins.allowAction(visitor, type, world.tile(x, y), action -> action.block = target);
    }

    void verifySharedActions() {
        for (var type : new ActionType[]{configure, rotate, withdrawItem, depositItem, buildSelect,
                                        commandUnits, commandBuilding, ActionType.control, dropPayload}) {
            check(allowed(type, 350, 276, null), "unrelated action " + type);
        }
    }

    void testUnrelated() throws Exception {
        logic.reset();
        var other = MapIO.createMap(new Fi("maps/辐射病-原子物态4队PvP.msav"), true);
        world.loadMap(other, other.rules());
        state.rules = other.rules();
        state.set(GameState.State.playing);
        check(!world.isInvalidMap() && "standby".equals(js("asTutorialGuard.status()")), "PvP map");
        var core = Team.sharded.core();
        check(core != null, "expected a PvP core");
        var guard = netServer.admins.actionFilters.peek();
        // The guard never changes vanilla permissions for any action on a PvP map.
        for (var type : ActionType.values()) {
            var action = new PlayerAction().set(visitor, type, core.tile);
            if (type == placeBlock) action.block = Blocks.vault;
            check(guard.allow(action), "PvP interference " + type);
        }
        System.out.println("PASS PvP standby, " + ActionType.values().length + " action types unchanged");
    }

    void checkManifest(String status) {
        String manifest = state.rules.tags.get("asProtected", state.map.tags.get("asProtected"));
        var rows = manifest.strip().lines().toList();
        check(status.equals("active " + rows.size()), "protected count");
        for (var site : new String[]{
            "243,162,vault", "253,162,vault", "245,168,container", "247,168,unloader",
            "245,161,unloader", "245,162,unloader", "245,163,unloader",
            "251,161,unloader", "251,162,unloader", "251,163,unloader",
            "127,187,container", "135,237,container", "315,137,container", "335,275,container",
            "139,120,container", "144,129,vault", "129,188,unloader", "315,136,unloader",
            "337,276,unloader", "140,122,unloader", "143,127,unloader", "144,127,unloader", "145,127,unloader"
        }) check(rows.contains(site), "missing fixed feed " + site);
        // Stress only our filter; the real pipeline rate-limits large bursts.
        // Individual actions below also go through the complete default chain.
        var guard = netServer.admins.actionFilters.peek();
        for (var line : rows) {
            String[] fields = line.split(",");
            int x = Integer.parseInt(fields[0]), y = Integer.parseInt(fields[1]);
            var building = world.build(x, y);
            check(building != null && building.tileX() == x && building.tileY() == y &&
                 building.block.name.equals(fields[2]), "wrong site " + line);
            check(!guard.allow(new PlayerAction().set(visitor, breakBlock, building.tile)) &&
                !guard.allow(new PlayerAction().set(visitor, pickupBlock, building.tile)), "unprotected " + line);
        }
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(new Fi(home.toFile()));
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            mods.loadScripts();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic();
            netServer = new NetServer();
            int base = netServer.admins.actionFilters.size;
            Events.fire(new ServerLoadEvent());
            check(netServer.admins.actionFilters.size == base + 1, "cold install");
            check(mods.getModStrings().isEmpty(), "server guard leaked into client requirements");
            visitor = Player.create();
            visitor.team(Team.sharded);
            load(true);
            var status = js("asTutorialGuard.status()");
            check(status.startsWith("active "), "map signature " + status);
            checkManifest(status);
            verifySharedActions();
            check(!allowed(breakBlock, 350, 276, null), "turret centre");
            check(!allowed(breakBlock, 352, 278, null), "turret corner");
            check(!allowed(pickupBlock, 246, 169, null), "thorium box corner pickup");
            check(!allowed(breakBlock, 247, 168, null), "thorium unloader");
            check(allowed(withdrawItem, 245, 168, null) && allowed(depositItem, 248, 174, null), "manual first batch");
            check(world.tile(248, 170).block() == Blocks.titaniumConveyor
                && allowed(breakBlock, 248, 170, null), "replaceable thorium belt");
            check(!allowed(placeBlock, 347, 276, Blocks.titaniumWallLarge), "overlapping placement");
            check(!allowed(placeBlock, 353, 276, Blocks.vault), "odd overlapping placement");
            check(allowed(configure, 293, 196, null), "feed selection");
            check(allowed(configure, 344, 273, null), "range switch");
            check(allowed(rotate, 248, 171, null), "rotation");
            world.tile(195, 201).setBlock(Blocks.surgeWall, Team.sharded);
            check(allowed(breakBlock, 195, 201, null), "repair lesson wall");
            world.tile(132, 262).setBlock(Blocks.itemSource, Team.sharded);
            check(allowed(breakBlock, 132, 262, null), "same block elsewhere");
            check(allowed(placeBlock, 144, 259, Blocks.titaniumWallLarge), "free yard");
            world.tile(247, 168).setBlock(Blocks.copperWall, Team.sharded);
            check(allowed(breakBlock, 247, 168, null), "foreign obstruction");
            world.tile(247, 168).setBlock(Blocks.unloader, Team.sharded);
            check(!allowed(breakBlock, 247, 168, null), "restored supply");
            check("true".equals(js("asTutorialGuard.uninstall()")), "uninstall");
            check(netServer.admins.actionFilters.size == base && allowed(breakBlock,350,276,null), "filter removal");
            for (int i = 0; i < 2; i++) {
                String hot = js("Vars.mods.getScripts().runConsole(Vars.modDirectory.child('as-tutorial-guard/scripts/main.js').readString('UTF-8')); asTutorialGuard.status()");
                check(hot.equals(status), "hot activation " + hot);
                check(netServer.admins.actionFilters.size == base + 1, "duplicate installation");
            }
            check(!allowed(breakBlock, 350, 276, null), "hot guard");
            var save = new Fi(home.resolve("roundtrip.msav").toFile());
            SaveOptions options = new SaveOptions();
            options.embedAssets = true;
            SaveIO.save(save, options);
            logic.reset();
            SaveIO.load(save);
            check(!allowed(breakBlock, 350, 276, null), "save/reload lost protection");
            checkManifest(js("asTutorialGuard.status()"));
            load(false);
            check(allowed(breakBlock, 350, 276, null) && "standby".equals(js("asTutorialGuard.status()")), "legacy map");
            check(allowed(pickupBlock, 246, 169, null) && allowed(placeBlock, 350, 276, Blocks.vault), "unguarded map");
            verifySharedActions();
            testUnrelated();
            System.out.println("PASS " + status + " / cold and hot install, overlap, pickup, configure, lesson, free area, recovery, uninstall, save/reload, map change");
            System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}

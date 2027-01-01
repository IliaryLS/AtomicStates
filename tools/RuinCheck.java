import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import arc.util.serialization.JsonReader;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemEntry;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.MapIO;
import mindustry.io.SaveIO;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import static mindustry.Vars.*;

/** Destructive tests in memory only. No editor or local saves are touched. */
public class RuinCheck implements ApplicationListener {
    static final int[][] hubs = {{163,44},{287,53},{414,41},{544,48},{677,51},{813,45},{954,65},{954,31}};
    static final int[][] runways = {{426,54},{690,38},{826,58}};
    static final int[][] relays = {{135,80},{383,80},{518,80},{649,15},{783,80},{903,80},{903,15}};
    static String input;
    static Path batteries;
    Team winner;

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("RuinCheck map.msav [batteries.json]");
        input = args[0];
        batteries = Path.of(args.length > 1 ? args[1] : "tools/lost-ring-batteries.json");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new RuinCheck(), e -> {e.printStackTrace(); System.exit(1);});
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    static void run(int ticks) {
        for (int i = 0; i < ticks; i++) {
            Time.delta = 1;
            logic.update();
        }
    }

    // Keep a one-tile safety margin around natural obstacles. A defeated garrison
    // can be dismantled, so only permanent terrain and the player core block this search.
    static boolean clear(int x, int y) {
        for (int a = x-1; a <= x+1; a++) for (int b = y-1; b <= y+1; b++) {
            var t = world.tile(a, b);
            if (t == null || t.floor().isDeep() || t.floor().solid ||
                (t.block().solid && t.team() != Team.crux)) return false;
        }
        return true;
    }

    static void routes(List<Supply> lines) {
        boolean[][] visited = new boolean[world.width()][world.height()];
        var queue = new ArrayDeque<int[]>();
        queue.add(new int[]{54, 46});
        while (!queue.isEmpty()) {
            var p = queue.removeFirst();
            int x = p[0], y = p[1];
            if (!clear(x,y) || visited[x][y]) continue;
            visited[x][y] = true;
            queue.add(new int[]{x-1,y});
            queue.add(new int[]{x+1,y});
            queue.add(new int[]{x,y-1});
            queue.add(new int[]{x,y+1});
        }
        for (var group : new int[][][]{hubs, relays}) for (var p : group)
            check(visited[p[0]][p[1]], "No 3-wide route to " + p[0] + "," + p[1]);
        for (var line : lines) if (line.via != null)
            check(visited[line.via.x][line.via.y], "No 3-wide route to " + line.core);
        System.out.println("PASS terrain routes to cores and supplies");
    }

    static TurretBuild gun(int x, int y) {
        return (TurretBuild)world.build(x,y);
    }

    record Supply(Building core, Item item, Tile outlet, Tile via, List<ItemTurretBuild> guns) {
        void loaded() {
            for (var t : guns) {
                check(t.hasAmmo(), "Empty gun " + t);
                for (var entry : t.ammo) check(((ItemEntry)entry).item == item, "Wrong item in " + t);
            }
        }

        void spend() {
            for (var t : guns) {
                for (int k = 0; k < 100 && t.hasAmmo(); k++) t.useAmmo();
                check(!t.hasAmmo(), "Cannot expend ammunition at " + t);
            }
        }

        void cut() {
            (via == null ? outlet : via).setAir();
        }
    }

    static Tile outlet(Building core, Item item) {
        check(core instanceof CoreBuild && core.team == Team.crux && core.canUnload()
            && core.items == Team.crux.core().items, "Expected shared, unloadable enemy core " + core);
        Tile result = null;
        for (var b : core.proximity) if (b instanceof UnloaderBuild u && u.sortItem == item) {
            check(result == null && u.team == core.team, "Duplicate or foreign feed " + u);
            result = u.tile;
        }
        check(result != null, "Missing " + item + " feed at " + core);
        return result;
    }

    static List<Supply> supplies(boolean fresh) throws Exception {
        var lines = new ArrayList<Supply>();
        var covered = new HashSet<Building>();
        var feeds = new HashSet<Tile>();
        var config = new JsonReader().parse(Files.readString(batteries));
        for (var entry : config) {
            var pos = entry.require("core");
            var core = world.build(pos.getInt(0), pos.getInt(1));
            var item = content.item(entry.getString("ammo"));
            Tile outlet = outlet(core, item);
            check(feeds.add(outlet), "Shared unloader " + outlet);
            Tile via = null;
            if (entry.has("via")) for (var pin : entry.require("via")) {
                via = world.tile(pin.getInt(0), pin.getInt(1));
                check(via != null && via.team() == Team.crux && via.block() == Blocks.titaniumConveyor,
                    "Missing exposed belt at " + pin);
            }
            var guns = new ArrayList<ItemTurretBuild>();
            for (var g : entry.require("guns")) {
                var t = (ItemTurretBuild)world.build(g.getInt(1), g.getInt(2));
                check(t != null && covered.add(t) && t.team == core.team && t.block.name.equals(g.getString(0))
                    && (!fresh || t.ammo.isEmpty()), "Wrong or preloaded gun " + t);
                guns.add(t);
            }
            lines.add(new Supply(core, item, outlet, via, guns));
        }
        int[] runwaySites = {2, 4, 5};
        for (int i = 0; i < runways.length; i++) {
            var h = hubs[runwaySites[i]];
            check(feeds.add(outlet(world.build(h[0],h[1]), Items.silicon)), "Shared airport feed");
        }
        int bridges = 0, crossings = 0, belts = 0;
        for (var b : Groups.build) if (b.team == Team.crux) {
            if (b instanceof ItemTurretBuild) check(covered.contains(b), "Unconfigured item turret " + b);
            if (b instanceof UnloaderBuild) check(feeds.contains(b.tile), "Unconfigured unloader " + b);
            if (b.block == Blocks.titaniumConveyor) belts++;
            if (b instanceof ItemBridgeBuild sender && sender.link != -1) {
                var end = world.tile(sender.link);
                check(end != null && end.block() == Blocks.itemBridge && end.team() == b.team
                    && (end.x == b.tile.x || end.y == b.tile.y), "Bad bridge at " + b);
                int d = Math.abs(end.x - b.tile.x) + Math.abs(end.y - b.tile.y);
                check(d >= 2 && d <= 4, "Invalid bridge length at " + b);
                var span = b.tile;
                boolean deep = true;
                for (int i = 1; i < d; i++) {
                    span = span.nearby(b.tile.absoluteRelativeTo(end.x, end.y));
                    deep &= span.floor().isDeep() && span.block() == Blocks.air;
                }
                if (deep && d == 4) crossings++;
                bridges++;
            }
        }
        check(crossings == 4, "Expected four canal crossings, found " + crossings);
        System.out.printf("PASS %d titanium belts, %d bridge pairs, %d deep canals%n", belts, bridges, crossings);
        System.out.printf("PASS %d core ammo lines, %d item turrets, %d airport feeds%n",
            lines.size(), covered.size(), runways.length);
        return lines;
    }

    // Save a deliberately reduced stock. Destruction must leave the other terminal
    // connected. Loading the saved game must not replay the opening stock grant.
    static List<Supply> reload(List<Supply> lines) throws Exception {
        check(state.rules.objectiveFlags.contains("lr-stock"), "Missing stock flag");
        var items = Team.crux.core().items;
        var before = new java.util.HashMap<String, Integer>();
        for (var line : lines) {
            line.loaded();
            if (before.containsKey(line.item.name)) continue;
            check(items.get(line.item) > 1, "No reserve for " + line.item);
            items.remove(line.item, 1);
            before.put(line.item.name, items.get(line.item));
        }
        var copy = Core.settings.getDataDirectory().child("supply.msav");
        SaveIO.write(copy);
        var south = lines.stream().filter(l -> l.core == world.build(954,31)).findFirst().orElseThrow();
        world.build(954,65).kill();
        int stock = south.core.items.get(south.item);
        south.spend();
        run(720);
        check(south.core.items.get(south.item) < stock, "No core withdrawal after north fell");
        check(Team.crux.cores().size == 7 && world.build(954,31) == south.core, "Unexpected core loss");
        south.loaded();
        SaveIO.load(copy);
        state.set(GameState.State.playing);
        check(state.rules.objectiveFlags.contains("lr-stock") && Team.crux.cores().size == 8, "Bad save restore");
        run(120);
        for (var entry : before.entrySet()) {
            int left = Team.crux.core().items.get(content.item(entry.getKey()));
            check(left > 0 && left <= entry.getValue(), "Stock reset after load: " + entry);
        }
        System.out.println("PASS north core destruction, south feed, persistent limited stock");
        return supplies(false);
    }

    // Simulate simultaneous sustained demand with the loaded content's reload
    // and burst costs. This consumes actual ammunition but never spawns bullets.
    static void sustained(List<Supply> lines) {
        var clocks = new java.util.HashMap<ItemTurretBuild, Double>();
        for (int tick = 0; tick < 2400; tick++) {
            for (var line : lines) for (var t : line.guns) {
                var block = (ItemTurret)t.block;
                double reload = clocks.getOrDefault(t, 0d) + block.ammoTypes.get(line.item).reloadMultiplier;
                if (reload >= block.reload) {
                    reload -= block.reload;
                    int shots = block.consumeAmmoOnce ? 1 : block.shoot.shots;
                    for (int k = 0; k < shots; k++) {
                        check(t.hasAmmo(), "Starvation at " + t + " after " + tick + " ticks");
                        t.useAmmo();
                    }
                }
                clocks.put(t, reload);
            }
            run(1);
        }
        run(360);
        System.out.println("PASS 2400 ticks simultaneous base-rate ammo demand");
    }

    static void drain(List<Supply> lines) {
        sustained(lines);
        for (var line : lines) {
            line.loaded();
            line.spend();
        }
        run(720);
        for (var line : lines) line.loaded();
        // Sever alternate supply lines first. The uncut group must continue to refill.
        for (int batch = 0; batch < 2; batch++) {
            for (int i = batch; i < lines.size(); i += 2) lines.get(i).cut();
            for (int tick = 0; tick < 320; tick++) {
                for (int i = batch; i < lines.size(); i += 2) lines.get(i).spend();
                run(6);
            }
            if (batch == 0) for (int i = 1; i < lines.size(); i += 2) lines.get(i).spend();
            run(720);
            for (int i = 0; i < lines.size(); i++) {
                var line = lines.get(i);
                check(line.core.items.get(line.item) > 0, "Exhausted stock " + line.core);
                if (i % 2 > batch) line.loaded();
                else for (var t : line.guns) check(!t.hasAmmo(), "Bypass to " + t);
            }
        }
        System.out.println("PASS correct ammunition, refill, isolated cuts and exhaustion");
    }

    void exercise() throws Exception {
        var map = MapIO.createMap(new Fi(Path.of(input).toAbsolutePath().toFile()), true);
        var rules = map.applyRules(Gamemode.attack);
        world.loadMap(map, rules);
        state.rules = rules;
        check(state.data.getMissingAssets().isEmpty(), "Missing embedded DP files");
        check(map.width == 1008 && map.height == 96 && rules.attackMode && !rules.waves && !rules.pvp &&
            rules.canGameOver && !rules.coreCapture && rules.allowCoreUnloaders &&
            !rules.teams.get(Team.crux).fillItems && !rules.teams.get(Team.crux).cheat, "Attack rules");
        check(Team.sharded.cores().size == 1 && Team.crux.cores().size == 8, "Core count");
        var wp = (LogicBuild)world.build(6,1);
        check(wp.code.equals(Files.readString(Path.of("scripts/lost-ring-wp.mlog")).replace("\r","")), "Mission source");
        for (var ins : wp.executor.instructions) check(!(ins instanceof LExecutor.NoopI), "No-op in mission");
        var lines = supplies(true);
        routes(lines);
        Events.on(GameOverEvent.class, e -> winner = e.winner);
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){public float getDeltaTime(){return 1f/60f;}};
        run(2000);
        lines = reload(lines);
        check(Team.sharded.core().items.get(Items.silicon) == 160 && !state.gameOver, "Start");
        for (var p : runways) check(!world.build(p[0],p[1]).enabled && world.build(p[0],p[1]).items.get(Items.silicon) > 0, "Premature launch or starved runway");
        int turrets = 0;
        for (var b : Groups.build) if (b.team == Team.crux) {
            if (b instanceof TurretBuild t) {
                check(t.hasAmmo(), "Turret without ammo " + b);
                turrets++;
            }
            if (b.block.consumesPower && b.power != null)
                check(b.power.status > .98f, "Unpowered " + b + " " + b.power.status);
        }
        System.out.println("PASS stocked " + turrets + " turrets, grids powered");
        var target = world.tile(113,44);
        target.setBlock(Blocks.surgeWallLarge, Team.sharded);
        run(220);
        check(gun(127,46).totalShots > 0, "No live fire on bridge");
        target.setAir();

        var arsenal = lines.stream().filter(l -> l.core == world.build(287,53)).findFirst().orElseThrow();
        var dummy = world.tile(243, 53);
        dummy.setBlock(Blocks.surgeWallLarge, Team.sharded);
        run(300);
        check(arsenal.guns.stream().anyMatch(t -> t.totalShots > 0), "No live fire at arsenal");
        dummy.setAir();
        run(600);
        drain(lines);
        int shots = arsenal.guns.stream().mapToInt(t -> t.totalShots).sum();
        dummy.setBlock(Blocks.surgeWallLarge, Team.sharded);
        run(300);
        check(arsenal.guns.stream().mapToInt(t -> t.totalShots).sum() == shots, "Fire after ammo cut");
        dummy.setAir();
        for (int i = 0; i < hubs.length; i++) {
            int[] p = hubs[i];
            check(!state.gameOver && state.rules.mission.contains(i + "/8"), "Stage " + i + " " + state.rules.mission);
            if (i == 2 || i == 4 || i == 5) {
                int[] xy = runways[i == 2 ? 0 : i - 3];
                var plant = (UnitFactoryBuild)world.build(xy[0],xy[1]);
                check(plant.enabled && plant.progress > 0 && plant.unit() == UnitTypes.flare, "Factory " + plant);
                if (i == 2) {
                    run(2200);
                    check(Groups.unit.contains(u -> u.team == Team.crux && u.type == UnitTypes.flare), "No flare launched");
                }
            }
            if (i != 1) {
                int[] key = relays[i == 0 ? 0 : i-1];
                world.tile(key[0], key[1]).setAir();
                run(100);
                int x = new int[]{135,263,383,518,649,783,926,926}[i];
                check(world.build(x, p[1]).power.graph.getLastPowerProduced() == 0, "Power bypass at " + x);
                if (i == 0) {
                    var t = gun(127,46);
                    int before = t.totalShots;
                    target.setBlock(Blocks.surgeWallLarge, Team.sharded);
                    run(240);
                    // A Lancer that was already loaded and aligned can discharge once without reloading.
                    check(t.totalShots <= before + 1 && t.power.status == 0, "Lancer reloaded without power");
                    float health = target.build.health;
                    run(320);
                    check(target.build.health == health && t.totalShots <= before + 1, "Sustained fire after cut");
                    target.setAir();
                }
            }
            world.tile(p[0],p[1]).setAir();
            run(60);
            if (i < 6) {
                check(mindustry.world.Build.validPlace(Blocks.coreShard, Team.sharded, p[0], p[1], 0),
                    "Cannot build new core in captured territory " + p[0]);
                world.tile(p[0],p[1]).setBlock(Blocks.coreShard, Team.sharded);
                run(30);
            }
        }
        check(state.gameOver && winner == Team.sharded, "Victory");
        System.out.println("PASS live fire, relay isolation, three factories, mission stages, rebuild sites and victory");
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(new Fi(Files.createTempDirectory("ruin-check-").toFile()));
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
            exercise();
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

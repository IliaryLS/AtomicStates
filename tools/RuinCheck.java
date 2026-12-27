import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import static mindustry.Vars.*;

/** Destructive tests in memory only. No editor or local saves are touched. */
public class RuinCheck implements ApplicationListener {
    static final int[][] hubs = {{163,44},{287,53},{414,41},{544,48},{677,51},{813,45},{954,65},{954,31}};
    static final int[][] runways = {{426,54},{690,38},{826,58}};
    static final int[][] belts = {{259,15},{514,15},{645,80},{779,15}};
    static final int[][] relays = {{135,80},{383,80},{518,80},{649,15},{783,80},{903,80},{903,15}};
    static String input;
    Team winner;

    public static void main(String[] args) {
        input = args[0];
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

    static void routes() {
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
        for (var group : new int[][][]{hubs, belts, relays}) for (var p : group)
            check(visited[p[0]][p[1]], "No 3-wide route to " + p[0] + "," + p[1]);
        System.out.println("PASS terrain routes to cores and supplies");
    }

    static TurretBuild gun(int x, int y) {
        return (TurretBuild)world.build(x,y);
    }

    static void drain() {
        for (var p : belts) {
            var store = world.build(p[0], p[1] == 80 ? 82 : 13);
            check(store.items.total() > 0, "Empty vault " + store);
            world.tile(p[0],p[1]).setAir();
        }
        // Spend both the magazine and the backlog on the belt.
        for (int i = 0; i < 160; i++) {
            for (var p : new int[][]{{255,53},{510,48},{641,51},{775,45}})
                for (int dy : new int[]{-5,5}) {
                    var t = gun(p[0], p[1]+dy);
                    for (int k = 0; k < 100 && t.hasAmmo(); k++) t.useAmmo();
                }
            run(6);
        }
        run(180);
        for (var p : new int[][]{{255,53},{510,48},{641,51},{775,45}})
            for (int dy : new int[]{-5,5}) check(!gun(p[0], p[1]+dy).hasAmmo(), "Broken belt still feeds " + p[0]);
        System.out.println("PASS four physical ammo lines run dry");
    }

    void exercise() throws Exception {
        var map = MapIO.createMap(new Fi(Path.of(input).toAbsolutePath().toFile()), true);
        var rules = map.applyRules(Gamemode.attack);
        world.loadMap(map, rules);
        state.rules = rules;
        check(state.data.getMissingAssets().isEmpty(), "Missing embedded DP files");
        check(map.width == 1008 && map.height == 96 && rules.attackMode && !rules.waves && !rules.pvp &&
            rules.canGameOver && !rules.coreCapture && !rules.teams.get(Team.crux).cheat, "Attack rules");
        check(Team.sharded.cores().size == 1 && Team.crux.cores().size == 8, "Core count");
        var wp = (LogicBuild)world.build(6,1);
        check(wp.code.equals(Files.readString(Path.of("scripts/lost-ring-wp.mlog")).replace("\r","")), "Mission source");
        for (var ins : wp.executor.instructions) check(!(ins instanceof LExecutor.NoopI), "No-op in mission");
        routes();
        Events.on(GameOverEvent.class, e -> winner = e.winner);
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){public float getDeltaTime(){return 1f/60f;}};
        run(720);
        check(Team.sharded.core().items.get(Items.silicon) == 160 && !state.gameOver, "Start");
        for (var p : runways) check(!world.build(p[0],p[1]).enabled, "Premature launch");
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
        drain();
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
            Core.settings.setDataDirectory(Core.files.local("dist/ruin-check-" + System.nanoTime()));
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

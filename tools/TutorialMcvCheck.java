import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.input.InputHandler;
import mindustry.io.MapIO;
import mindustry.world.Build;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import static mindustry.Vars.*;

/** Run the tutorial's embedded logic on v160.8 with two simulated players.
 *  Arguments: shipping map, fresh data directory. No map or script is written. */
public class TutorialMcvCheck implements ApplicationListener {
    static final Team team = Team.sharded;
    static Fi file, home;

    public static void main(String[] args) {
        check(args.length == 2, "Expected map.msav and new test directory");
        file = new Fi(args[0]);
        home = new Fi(args[1]);
        check(!home.exists(), "Use a new test directory");
        System.setProperty("mindustry.data.dir", home.absolutePath());
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new TutorialMcvCheck(), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void tick() {
        double next = state.tick + 1;
        logic.update();
        state.tick = next;
        check(!state.gameOver && !state.rules.canGameOver, "victory rule changed at " + next);
        check(!state.rules.isInfiniteResources(team), "free build enabled at " + next);
        check(world.tile(238, 94).block() == Blocks.coreShard && world.tile(238, 94).team() == team
            && team.core() != null, "lost respawn at " + next);
    }

    static Player pilot(int x, int y) {
        var p = Player.create();
        p.team(team);
        p.unit(UnitTypes.alpha.spawn(team, x * tilesize, y * tilesize));
        p.set(p.unit());
        p.add();
        return p;
    }

    static void aim(Player p, int x, int y, boolean pressed) {
        p.mouseX = x * tilesize;
        p.mouseY = y * tilesize;
        p.shooting = pressed;
        p.unit().aim(p.mouseX, p.mouseY);
        p.unit().controlWeapons(pressed);
    }

    static int vehicles() {
        return Groups.unit.count(u -> u.team == team && !u.dead && u.type == content.unit("dp-aleph"));
    }

    static void run() {
        check(team.cores().size == 2 && world.tile(248, 92).block() == Blocks.coreShard, "south cores");
        check(world.tile(248, 162).block() == Blocks.air, "occupied landing pad");
        check(!state.rules.waves && state.rules.possessionAllowed && !state.rules.instantBuild
            && state.rules.buildCostMultiplier == 1f, "expected standard finite construction and unit control");
        var driver = pilot(248, 95);
        var partner = pilot(247, 95);
        for (int i = 0; i < 120; i++) tick();
        var initial = team.core().items.copy();
        var exchanger = content.block("dp-heat-exchanger");
        check(!initial.has(Items.metaglass) && !initial.has(exchanger.requirements), "free metaglass before docking");
        check(vehicles() == 0, "unexpected starting vehicle");
        // The western spawn is pinned even when there are two deployed cores.
        for (int i = 0; i < 120; i++) {
            aim(partner, 238, 94, true);
            tick();
        }
        aim(partner, 238, 94, false);
        check(team.cores().size == 2 && vehicles() == 0, "western spawn packed with two cores");
        // The ordinary input handler opens inventory on a direct tap. Begin on
        // nearby empty ground, then move the aim onto the core without releasing.
        check(world.tile(248, 95).block() == Blocks.air, "no clear starting point");
        for (int i = 0; i < 45; i++) {
            aim(driver, 248, 95, true);
            tick();
        }
        for (int i = 0; i < 12; i++) {
            aim(driver, 248, 92, true);
            tick();
        }
        aim(driver, 248, 92, false);
        for (int i = 0; i < 60; i++) tick();
        check(team.cores().size == 2 && vehicles() == 0, "short press packed core");
        for (int i = 0; i < 45; i++) {
            aim(driver, 248, 95, true);
            aim(partner, 248, 95, true);
            tick();
        }
        int packed = 0;
        while (packed < 240 && team.cores().size == 2) {
            aim(driver, 248, 92, true);
            aim(partner, 248, 92, true);
            tick();
            packed++;
        }
        aim(driver, 248, 92, false);
        check(packed >= 30 && team.cores().size == 1 && world.tile(248, 92).block() == Blocks.air,
            "failed to pack south core in " + packed + " ticks");
        // The other player keeps firing at the spare while a vehicle exists.
        for (int i = 0; i < 150; i++) {
            aim(partner, 238, 94, true);
            tick();
        }
        aim(partner, 238, 94, false);
        check(vehicles() == 1 && team.cores().size == 1, "duplicate vehicle or last core packed");
        for (var item : content.items()) check(initial.get(item) == team.core().items.get(item), "stock changed: " + item);
        Unit car = Groups.unit.find(u -> u.team == team && !u.dead && u.type == content.unit("dp-aleph"));
        check(car.isAI() && car.playerControllable(), "vehicle not available to players");
        InputHandler.unitControl(driver, car);
        check(driver.unit() == car, "takeover failed");
        // Mirror incoming player positions in a headless simulation with no network
        // snapshots. Unit.move still resolves collisions against the actual bridge.
        car.rotation = 90;
        int travel = 0;
        boolean capped = false;
        while (car.y < 161.65f * tilesize && travel < 1800) {
            car.vel.set(0, car.speed());
            car.move(0, car.vel.y);
            driver.set(car);
            car.snapInterpolation();
            tick();
            if (car.y > 110 * tilesize && car.y < 145 * tilesize && Math.abs(car.speed() * 60 / tilesize - 4) < 0.01f)
                capped = true;
            travel++;
        }
        check(car.within(248 * tilesize, 162 * tilesize, tilesize),
            "route blocked near " + car.x / tilesize + "," + car.y / tilesize);
        car.vel.setZero();
        for (int i = 0; i < 120; i++) tick();
        check(capped && !car.hasEffect(mindustry.content.StatusEffects.dynamic), "bridge pace not applied or not restored");
        check(world.tile(248, 162).block() == Blocks.air && !team.core().items.has(Items.metaglass),
            "waiting at dock deployed or fed the core");
        System.out.printf("Packed in %d ticks, bridge crossed in %d, reserve core intact%n", packed, travel);

        // Run the real construction path before and after the delivery, without
        // injecting stock. Keep any partially built site and account for its debit.
        var site = world.tile(245, 173);
        var builder = partner.unit();
        builder.set(243 * tilesize, 173 * tilesize);
        partner.set(builder);
        check(Build.validPlace(exchanger, team, site.x, site.y, 0), "exchanger unavailable in finite mode");
        Build.beginPlace(builder, exchanger, team, site.x, site.y, 0, null);
        check(site.build instanceof ConstructBuild, "expected construction site");
        for (int i = 0; i < 128 && site.build instanceof ConstructBuild b; i++) b.construct(builder, team.core(), 1f/64, null);
        check(site.build instanceof ConstructBuild, "completed exchanger without metaglass");
        var waiting = team.core().items.copy();
        // The old test wrote aimX/Y directly and missed the minimum aim radius.
        // Test a real shot only a fraction of a tile away from the carrier.
        check(car.type.aimDst == 0, "MCV still has a minimum aim distance");
        float parkedX = car.x, parkedY = car.y;
        var obstruction = world.tile(247, 163);
        obstruction.setBlock(Blocks.copperWall, team);
        for (int i = 0; i < 120; i++) {
            aim(driver, 248, 162, true);
            tick();
        }
        check(vehicles() == 1 && team.cores().size == 1 && obstruction.block() == Blocks.copperWall,
            "solid obstruction did not prevent docking");
        obstruction.remove();
        int deployed = 0;
        while (deployed < 300 && team.cores().size == 1) {
            aim(driver, 248, 162, true);
            check(car.aimX == driver.mouseX && car.aimY == driver.mouseY, "aim moved off dock");
            tick();
            if (team.cores().size == 1) check(car.within(parkedX, parkedY, 0.001f), "vehicle moved during hold");
            deployed++;
        }
        driver.shooting = false;
        var dock = world.build(248, 162);
        check(deployed >= 60 && dock != null && dock.tileX() == 248 && dock.tileY() == 162
            && dock.block == Blocks.coreShard && dock.team == team, "failed to deploy at dock");
        for (int i = 0; i < 60; i++) tick();
        check(vehicles() == 0 && team.cores().size == 2 && dock.items == world.build(238, 94).items, "shared pool");
        int delivery = 60;
        while (delivery < 3600 && !dock.items.has(exchanger.requirements)) {
            tick();
            delivery++;
        }
        var stock = dock.items.copy();
        System.out.printf("Deployed in %d ticks, waited %d ticks, received stock copper=%d glass=%d graphite=%d%n",
            deployed, delivery, stock.get(Items.copper), stock.get(Items.metaglass), stock.get(Items.graphite));
        check(stock.has(Items.copper, 75) && stock.has(Items.metaglass, 50) && stock.has(Items.graphite, 25),
            "insufficient dock delivery");
        for (var item : new mindustry.type.Item[]{Items.copper, Items.metaglass, Items.graphite, Items.titanium, Items.surgeAlloy, Items.lead}) {
            check(stock.get(item) > waiting.get(item), "no delivery of " + item);
        }
        // Freeze conveyor updates between snapshots so resupply cannot mask a debit.
        for (int i = 0; i < 128 && site.build instanceof ConstructBuild b; i++) b.construct(builder, dock, 1f/64, null);
        check(site.block() == exchanger, "construction did not finish");
        for (var req : exchanger.requirements) {
            int paid = initial.get(req.item) - waiting.get(req.item) + stock.get(req.item) - dock.items.get(req.item);
            check(paid == req.amount, "expected " + req + ", paid " + paid);
        }
        for (int i = 0; i < 90; i++) tick();
        check(dock.items.get(Items.metaglass) > stock.get(Items.metaglass) - 50, "no refill after construction");
        System.out.println("PASS dual-player packing, fixed spawn, bridge, solid obstruction, stationary deployment, six lanes, exchanger cost and refill");

        // Lose the vehicle without leaving a live player at the controls.
        // A player build on any of the nine recovery tiles must block the spare.
        for (int i = 0; i < 40; i++) {
            aim(partner, 248, 159, true);
            tick();
        }
        for (int i = 0; i < 150 && team.cores().size == 2; i++) {
            aim(partner, 248, 162, true);
            tick();
        }
        aim(partner, 248, 162, false);
        for (int i = 0; i < 30; i++) tick();
        check(vehicles() == 1 && team.cores().size == 1, "repack dock");
        var retained = team.core().items.copy();
        var obstacle = world.tile(247, 91);
        obstacle.setBlock(Blocks.copperWall, team);
        Groups.unit.find(u -> u.type == content.unit("dp-aleph") && !u.dead).kill();
        for (int i = 0; i < 480; i++) tick();
        check(obstacle.block() == Blocks.copperWall && team.cores().size == 1, "recovery erased a building");
        obstacle.remove();
        for (int i = 0; i < 850; i++) tick();
        check(world.tile(248, 92).block() == Blocks.coreShard && team.cores().size == 2 && vehicles() == 0,
            "did not recover exactly one core");
        for (var item : content.items()) check(retained.get(item) == team.core().items.get(item), "stock after rescue " + item);
        System.out.println("PASS loss, occupied recovery pad, one replacement, no cargo duplication");
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(home);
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
            logic.reset();
            var map = MapIO.createMap(file, true);
            check(!map.rules().isInfiniteResources(team), "map allows free construction");
            var rules = map.applyRules(Gamemode.sandbox);
            check(!rules.isInfiniteResources(team), "sandbox preset bypasses finite stock");
            world.loadMap(map, rules);
            state.rules = rules;
            check(!world.isInvalidMap() && state.data.getMissingAssets().isEmpty(), "map or assets invalid");
            Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
            Time.setDeltaProvider(() -> 1f);
            Time.delta = 1;
            logic.play();
            run();
            System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}

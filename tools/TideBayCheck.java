import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.geom.Vec2;
import arc.util.Time;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.Gamemode;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.input.InputHandler;
import mindustry.io.MapIO;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.SwitchBlock;
import mindustry.world.blocks.storage.CoreBlock;

import static mindustry.Vars.*;

/** JDK 17, v160.8. Run TideBayCheck MAP.msav from the repository root. No source assets needed. */
public class TideBayCheck implements ApplicationListener {
    static final Team blue = Team.sharded, red = Team.crux;
    static final String[] fleet = {"wake", "flux", "momentum", "apex", "frontier"};
    static final int fire = 141, cycle = 136, reset = 131, move = 126, guard = 121;
    static Fi source;
    static Player pilot;
    static boolean duel;

    public static void main(String[] args) {
        check(args.length == 1, "TideBayCheck MAP.msav");
        source = new Fi(args[0]);
        check(source.exists() && source.extension().equals("msav"), "missing map " + source);
        headless = true;
        loadLocales = false;
        platform = new Platform(){};
        net = new Net(null);
        new SteppedApp();
    }

    static class SteppedApp extends HeadlessApplication {
        SteppedApp() { super(new TideBayCheck(), e -> { e.printStackTrace(); System.exit(1); }); }
        void posted() { runnables.run(); }
    }

    @Override public void init() {
        try {
            var dir = Core.files.local("dist/tide-bay-check/" + System.nanoTime());
            Core.settings.setDataDirectory(dir);
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic() {
                @Override protected void updateEntities() {
                    // Treat the pilot as local for movement, without enabling the client-only audio/UI globals.
                    player = pilot;
                    try { super.updateEntities(); }
                    finally { player = null; }
                }
            };
            netServer = new NetServer();
            var input = dir.child("input.msav");
            source.copyTo(input);
            var map = MapIO.createMap(input, true);
            var rules = map.applyRules(Gamemode.sandbox);
            world.loadMap(map, rules);
            check(state.map == map && !world.isInvalidMap() && world.width() == 384 && world.height() == 272,
                "invalid map " + map.name());
            rules.retainContentFields(state.rules);
            state.rules = rules;
            System.out.printf("rules sandbox=%s possession=%s waves=%s timer=%s end=%s%n",
                rules.mode() == Gamemode.sandbox, rules.possessionAllowed, rules.waves, rules.waveTimer, rules.canGameOver);
            check(rules.mode() == Gamemode.sandbox && rules.possessionAllowed && !rules.waveTimer
                && !rules.waveSending && !rules.canGameOver, "sandbox rules");
            check(world.tile(52, 136).block() instanceof CoreBlock && world.tile(52, 136).team() == blue, "missing core");
            duel = map.plainName().endsWith("远海对决");
            check(duel || map.plainName().endsWith("原版平衡"), "unlabelled map");
            embedded();
            checkFleet();
            logic.play();
            Core.graphics = new arc.mock.MockGraphics() { public float getDeltaTime() { return 1f / 60f; } };
            await(() -> Groups.unit.count(u -> u.team == red) >= targets(), 500, "no target fleet");
            tick(15);
            checkTargets("apex");
            check(!toggle(fire).enabled && !toggle(move).enabled, "unexpected initial switches");
            tick(180);
            checkTargets("apex");
            checkFleet();
            System.out.println("PASS " + map.plainName() + " sandbox with five ships and " + targets() + " stationary targets");
            roundTrip(dir.child("roundtrip.msav"));
            switches();
            sunkSave(dir.child("no-target.msav"));
            screen(dir.child("escort.msav"));
            if (duel) longRange();
            engagement();
            check(!state.gameOver, "unexpected game over");
            System.out.println("PASS " + Version.buildString() + " ticks=" + (int)state.tick);
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static void tick(int n) {
        for (int i = 0; i < n; i++) {
            ((SteppedApp)Core.app).posted();
            Time.delta = 1;
            logic.update();
        }
    }

    static void await(BooleanSupplier ready, int timeout, String message) {
        for (int t = 0; t < timeout && !ready.getAsBoolean(); t++) tick(1);
        check(ready.getAsBoolean(), message + " at tick " + (int)state.tick);
    }

    static void embedded() {
        check(state.data.getMissingAssets().isEmpty() && state.data.getAllAssets().size > 700, "missing DP pack");
        for (var a : state.data.getContent()) check(!a.errored && a.content != null && !a.content.hasErrored(), a.path);
        for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.path);
        check(friendly("flux").type.parts.size == 8 && friendly("apex").type.parts.size == 12,
            "missing reload lights");
        for (int i = 0; i < 2; i++) {
            var torpedo = (mindustry.entities.bullet.BasicBulletType)friendly("flux").mounts[i].weapon.bullet;
            check(torpedo.sprite.equals("missile") && torpedo.width == 5 && torpedo.height == 18 &&
                torpedo.underwater && torpedo.hitSize == 4 && torpedo.damage == (duel ? 3050 : 280) && torpedo.speed == 2
                && torpedo.trailLength == 0 && torpedo.trailInterval == (duel ? 48 : 8)
                && torpedo.trailEffect instanceof mindustry.entities.effect.ParticleEffect bubble
                && bubble.region.equals("circle") && bubble.colorFrom.a < .4f,
                "unexpected torpedo " + i);
        }
        var diving = content.statusEffect("dp-diving");
        var fire = content.statusEffect("dp-naval-fire");
        var flood = content.statusEffect("dp-flooding");
        check(diving != null && diving.healthMultiplier == (duel ? 1000000f : 5f), "unexpected diving multiplier");
        check(fire != null && Math.abs(fire.damage * 60f - (duel ? 60f : 21f)) < .01f, "unexpected naval fire DPS");
        check(flood != null && Math.abs(flood.damage * 60f - (duel ? 96f : 33f)) < .01f
            && Math.abs(flood.speedMultiplier - (duel ? .75f : .78f)) < .001f, "unexpected flooding status");
        check(content.unit("dp-cyanonorm").health == (duel ? 650 : 180)
            && content.unit("dp-frontier").health == (duel ? 16000 : 20000), "unexpected sub/carrier HP");
        check(friendly("apex").type.range == (duel ? 256 : 44)*tilesize, "wrong battleship range");
        for (String name : new String[]{"wake", "flux", "momentum", "apex"}) {
            int guns = 0;
            var angles = new java.util.HashSet<Float>();
            var turrets = new java.util.HashMap<String, Float>();
            var damages = new java.util.HashSet<Float>();
            for (var mount : friendly(name).mounts) {
                var w = mount.weapon;
                var b = w.bullet;
                if (!w.controllable || !(b instanceof mindustry.entities.bullet.ArtilleryBulletType)) continue;
                double width = Math.tan(Math.toRadians(w.inaccuracy));
                double depth = duel ? 1.6 * width : 0;
                float lifeMin = duel ? .9925f : 1f;
                float lifeMax = duel ? 1.0075f : 1f;
                check(b.scaleLife && (!duel || width > 0)
                    && b.lifeScaleRandMin == lifeMin && b.lifeScaleRandMax == lifeMax && w.lifeRnd == 0
                    && Math.abs(b.velocityScaleRandMin - (1 - depth)) < .00001
                    && Math.abs(b.velocityScaleRandMax - (1 + depth)) < .00001
                    && (!duel || (w.shoot.firstShotDelay == 0 && w.shoot.shotDelay == 0)),
                    "wrong range dispersion on " + name);
                if (duel) {
                    check(w.shoot.shots == 1 && angles.add(w.inaccuracy) && damages.add(b.damage),
                        "expected independent spread and HP per barrel on " + name);
                    var previous = turrets.putIfAbsent(w.x + ":" + w.y, w.reload);
                    check(previous == null || previous == w.reload, "mixed reload times on one turret of " + name);
                }
                guns++;
            }
            int expected = switch (name) {
                case "wake" -> 1;
                case "flux" -> 2;
                case "momentum" -> duel ? 8 : 4;
                case "apex" -> duel ? 9 : 3;
                default -> throw new AssertionError(name);
            };
            check(guns == expected, "wrong artillery mount count on " + name);
            if (duel) check(turrets.size() == (name.equals("apex") ? 3 : name.equals("momentum") ? 4 : guns)
                && new java.util.HashSet<>(turrets.values()).size() == turrets.size(),
                "expected distinct reload times between turrets on " + name);
        }
        var plane = content.unit("dp-frontier-saiun");
        check(plane != null && !plane.targetGround && plane.weapons.contains(w -> w.shootOnDeath && !w.controllable
            && w.bullet instanceof mindustry.entities.bullet.ExplosionBulletType), "outdated Saiun");
        int processors = 0;
        for (var b : Groups.build) {
            if (b.block != Blocks.worldProcessor) continue;
            var wp = (LogicBuild)b;
            check(wp.enabled && wp.executor.instructions.length > 0, "empty or disabled " + wp.tile);
            processors++;
        }
        check(processors == 2 && world.tile(33, 102).block() == Blocks.worldCell, "logic or memory missing");
        for (int x : new int[]{318, 330, 342}) {
            for (int y = 128; y <= 144; y += 4) {
                var wall = world.tile(x, y);
                check(wall.block() == Blocks.surgeWallLarge && wall.team() == red, "missing bombing target " + wall);
            }
        }
        System.out.println("PASS " + state.data.getAllAssets().size + " DP assets and " + processors + " processors");
    }

    static Unit friendly(String name) {
        return Groups.unit.find(u -> u.team == blue && u.type.name.equals("dp-" + name));
    }

    static Unit target(int y) {
        int flag = switch (y) { case 136 -> 431; case 227 -> 432; case 45 -> 433; case 100 -> 435;
            default -> throw new AssertionError("unknown range"); };
        return Groups.unit.find(u -> u.team == red && u.flag == flag);
    }

    static int targets() {
        return duel ? 4 : 3;
    }

    static Unit escort() {
        return Groups.unit.find(u -> u.team == red && u.flag == 434);
    }

    static void checkFleet() {
        for (int i = 0; i < fleet.length; i++) {
            String name = fleet[i];
            var ship = friendly(name);
            check(ship != null && ship.playerControllable() && ship.floorOn().isLiquid && !ship.spawnedByCore
                && ship.within(76 * tilesize, (164 - 14 * i) * tilesize, 1f), "berth or control " + name + " " + ship);
            check(Groups.unit.count(u -> u.team == blue && u.type == ship.type) == 1, "duplicate " + name);
        }
    }

    static void checkTarget(String name, int x, int y) {
        var ship = target(y);
        check(ship != null && ship.type.name.equals("dp-" + name) && ship.floorOn().isLiquid
            && ship.within(x * tilesize, y * tilesize, 1f), "target " + name + " at " + x + "," + y + " got " + ship);
    }

    static boolean activeRed(Unit u) {
        return u.team == red && !u.type.name.endsWith("-sinking");
    }

    static void checkTargets(String center) {
        check(Groups.unit.count(TideBayCheck::activeRed) == targets(), "red count " + Groups.unit.count(TideBayCheck::activeRed));
        checkTarget(center, 236, 136);
        checkTarget("cyanonorm", 230, 227);
        checkTarget("momentum", 230, 45);
        if (duel) checkTarget("apex",340,100);
        for (int i = 0; i < 3; i++) {
            check(state.markers.get(430 + i) instanceof TextMarker label && label.text != null && !label.text.isBlank(),
                "missing target readout " + i);
        }
    }

    static void roundTrip(Fi save) {
        var ids = Groups.unit.copy().select(u -> u.team == red || u.team == blue && u.type.naval).map(u -> u.id);
        SaveIO.write(save);
        SaveIO.load(save);
        state.set(GameState.State.playing);
        tick(540);
        checkFleet();
        checkTargets("apex");
        for (int id : ids) check(Groups.unit.getByID(id) != null, "lost initial ship " + id);
        System.out.println("PASS saved hulls kept their identities without duplication");
    }

    static Building toggle(int y) {
        var b = world.build(43, y);
        check(b != null && b.block instanceof SwitchBlock, "missing switch at 43," + y);
        return b;
    }

    static void click(int y) {
        var b = toggle(y);
        InputHandler.tileConfig(null, b, !b.enabled);
        tick(10);
    }

    static void switches() {
        for (var name : new String[]{"flux", "momentum", "apex"}) {
            click(cycle);
            await(() -> !toggle(cycle).enabled && target(136) != null && target(136).type.name.equals("dp-" + name),
                500, "switch to " + name);
            checkTargets(name);
        }
        var ship = target(136);
        float x = ship.x, y = ship.y;
        click(move);
        await(() -> !ship.within(x, y, 2 * tilesize), 300, "stationary moving target");
        click(move);
        world.tile(318, 128).setAir();
        world.build(330, 136).health = 1;
        world.tile(342, 144).setAir();
        world.tile(343, 145).setBlock(Blocks.copperWall, blue);
        check(world.build(318, 128) == null, "wall removal failed");
        click(reset);
        tick(500);
        var wall = world.build(318, 128);
        check(wall != null && wall.team == red && wall.block == Blocks.surgeWallLarge && !wall.damaged()
            && !world.build(330, 136).damaged(), "bombing range not restored");
        check(world.tile(343, 145).block() == Blocks.copperWall && world.tile(343, 145).team() == blue,
            "player building replaced");
        checkFleet();
        checkTargets("apex");
        System.out.println("PASS target cycle, moving target, reset and bombing range repairs");
    }

    static void sunkSave(Fi save) {
        click(cycle);
        tick(60);
        checkTargets("flux");
        target(136).kill();
        tick(45);
        check(target(136) == null, "not in respawn window");
        SaveIO.write(save);
        SaveIO.load(save);
        state.set(GameState.State.playing);
        tick(400);
        checkTargets("flux");
        click(reset);
        tick(60);
        checkTargets("apex");
        System.out.println("PASS selected target persisted when saved during respawn");
    }

    static void rangeClick() {
        var key = world.build(216,115);
        InputHandler.tileConfig(null, key, !key.enabled);
        tick(15);
        check(key.enabled == toggle(guard).enabled, "escort switch state differs");
    }

    static void salvo(Unit dd, Unit bb) {
        int before = shots(dd);
        dd.aim(bb);
        dd.controlWeapons(true);
        tick(5);
        dd.controlWeapons(false);
        tick(95);
        check(shots(dd) == before + 8, "expected two guns and six torpedoes");
    }

    static void screen(Fi save) {
        check(!toggle(guard).enabled && escort() == null, "unexpected escort");
        pilot = Player.create();
        pilot.team(blue);
        pilot.add();
        var dd = friendly("flux");
        InputHandler.unitControl(pilot, dd);
        dd.set(222 * tilesize, 136 * tilesize);
        tick(30);
        var bb = target(136);
        salvo(dd, bb);
        check(duel ? bb.dead : !bb.dead && bb.damaged(), "unexpected unescorted salvo result");
        float unescorted = Math.max(0, bb.health);
        System.out.println("Unescorted 14 tiles: HP " + unescorted);
        float reload = dd.mounts[0].reload;
        rangeClick();
        var screen = escort();
        bb = target(136);
        check(screen != null && screen.type == friendly("momentum").type && bb != null && !bb.damaged()
            && dd.mounts[0].reload == reload - 15 && dd.within(222*tilesize,136*tilesize,1f),
            "escort toggle failed to preserve firing position, reload or restore target");
        for (int i = 8; i < 10; i++) {
            var w = screen.mounts[i].weapon;
            check(w.reload == 24 && w.shoot.shots == 3 && w.bullet.damage == (duel ? 250 : 50), "mirrored CIWS cycle");
        }
        tick(1150);
        salvo(dd, bb);
        int interceptions = screen.mounts[8].totalShots + screen.mounts[9].totalShots;
        System.out.printf("Screened 14 tiles: HP %.0f, CIWS fired %d, main battery %d%n",bb.health,interceptions,
            shots(screen) - interceptions);
        check(interceptions > 0 && interceptions == shots(screen) && !dd.damaged() && !screen.damaged()
            && bb.damaged() && !bb.dead && bb.health > unescorted, "expected only point defense and a surviving battleship");
        pilot.remove();
        pilot = null;
        tick(20);
        SaveIO.write(save);
        SaveIO.load(save);
        state.set(GameState.State.playing);
        tick(300);
        check(escort() != null && Groups.unit.count(TideBayCheck::activeRed) == targets()+1 && toggle(guard).enabled
            && world.build(216,115).enabled, "saved escort missing or duplicated");
        click(move);
        tick(160);
        check(Math.abs(escort().y - target(136).y - 9*tilesize) < tilesize, "escort lost moving target");
        click(move);
        click(guard);
        tick(30);
        check(escort() == null && !world.build(216,115).enabled && !target(136).damaged(), "port toggle");
        click(guard);
        check(escort() != null && world.build(216,115).enabled, "port escort missing");
        escort().kill();
        tick(40);
        check(escort() == null, "instant escort replacement");
        tick(280);
        check(escort() != null, "no escort replacement");
        click(reset);
        tick(120);
        check(!toggle(guard).enabled && !world.build(216,115).enabled && escort() == null, "escort reset");
        checkTargets("apex");
        System.out.println("PASS full salvo comparison, pilot state, escort save, movement, respawn and reset");
    }

    static void longRange() {
        pilot = Player.create();
        pilot.team(blue);
        pilot.add();
        var ship = friendly("apex");
        InputHandler.unitControl(pilot, ship);
        ship.set(84*tilesize,100*tilesize);
        // Take over the idle command AI's aim just as the desktop input handler does.
        ship.controlWeapons(false);
        ship.aim(target(100));
        tick(30);
        var distant = target(100);
        check(ship.dst(distant) == 256*tilesize, "bad calibration distance");
        ship.aim(distant);
        ship.controlWeapons(true);
        tick(32);
        ship.controlWeapons(false);
        tick(335);
        var shells = Groups.bullet.copy().select(b -> b.owner == ship &&
            b.type instanceof mindustry.entities.bullet.ArtilleryBulletType && b.x > 310*tilesize);
        check(shells.size > 0 && shots(distant) == 0,"no main battery shells in long range lane");
        tick(120);
        System.out.println("PASS 256 tile shot, main battery projectiles past 226 tiles=" + shells.size);
        pilot.remove();
        pilot = null;
        tick(560);
        click(reset);
        tick(60);
    }

    static void engagement() {
        pilot = Player.create();
        pilot.name = "Tide";
        pilot.team(blue);
        pilot.add();
        for (var name : fleet) {
            var ship = friendly(name);
            InputHandler.unitControl(pilot, ship);
            check(pilot.unit() == ship && ship.isPlayer(), "cannot board " + name);
            tick(3);
        }
        var hull = friendly("apex");
        InputHandler.unitControl(pilot, hull);
        hull.controlWeapons(false);
        var enemy = target(136);
        var heading = new Vec2();
        boolean jumped = false;
        for (int i = 0; i < 1500 && hull.x < 208 * tilesize; i++) {
            float previous = hull.x / tilesize;
            heading.set((previous < 100 ? 103 : 212) * tilesize - hull.x, 136 * tilesize - hull.y).setLength(hull.speed());
            hull.rotateMove(heading);
            tick(1);
            jumped |= previous >= 102 && previous < 107 && hull.x / tilesize >= 173;
        }
        check(jumped && hull.x >= 208 * tilesize && pilot.unit() == hull,
            "fairway transit failed at " + hull.x / tilesize + "," + hull.y / tilesize);
        tick(100);
        check(hull.health == hull.maxHealth && shots(enemy) == 0, "target fired while disabled");
        click(fire);
        await(() -> hull.damaged() && shots(enemy) > 0, 360, "no return fire");
        click(fire);
        hull.aim(enemy);
        hull.controlWeapons(true);
        tick(100);
        hull.controlWeapons(false);
        check(shots(hull) > 0 && enemy.damaged(), "no player damage");
        pilot.remove();
        pilot = null;
        tick(20);
        checkFleet();
        check(!hull.damaged() && !hull.isPlayer(), "abandoned ship did not return and repair");
        System.out.println("PASS possession, fast lane, live exchange, automatic return and repair");

        var lost = Groups.unit.copy().select(u -> activeRed(u) || u.team == blue && u.type.naval);
        check(lost.size == 5+targets(), "unexpected hull count " + lost.size);
        double start = state.tick;
        for (var ship : lost) ship.kill();
        tick(90);
        check(Arrays.stream(fleet).noneMatch(name -> friendly(name) != null) && target(136) == null,
            "premature ship replacement");
        await(() -> Arrays.stream(fleet).allMatch(name -> friendly(name) != null)
            && Groups.unit.count(TideBayCheck::activeRed) == targets(), 410, "ship replacement");
        int elapsed = (int)(state.tick - start);
        tick(420); // also let the old carrier wreck detonate
        checkFleet();
        checkTargets("apex");
        check(!Groups.unit.contains(u -> u.type.name.equals("dp-frontier-wreck")), "lingering wreck");
        System.out.println("PASS all " + lost.size + " ships replaced after " + elapsed + " ticks and wreck cleared");
    }

    static int shots(Unit u) {
        return Arrays.stream(u.mounts).mapToInt(m -> m.totalShots).sum();
    }
}

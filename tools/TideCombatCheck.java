import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.math.Interp;
import arc.util.Time;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.InterceptorBulletType;
import mindustry.entities.units.WeaponMount;
import mindustry.game.EventType.UnitDamageEvent;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.type.weapons.PointDefenseBulletWeapon;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java, then run in the directory containing the desired assets/ tree. */
public class TideCombatCheck extends GlintGameplay {
    // Building splash damage is queued with Core.app.post rather than applied inside the bullet update.
    static class SteppedApp extends HeadlessApplication {
        SteppedApp(ApplicationListener listener) {
            super(listener, e -> { e.printStackTrace(); System.exit(1); });
        }
        void posted() { runnables.run(); }
    }

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new SteppedApp(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/tide-test/" + System.nanoTime()));
                loadLocales = false;
                headless = true;
                loadSettings();
                mindustry.Vars.init();
                UI.loadColors();
                mindustry.ui.Fonts.loadContentIconsHeadless();
                content.createBaseContent();
                content.createModContent();
                content.init();
                mods.loadModPatches();
                var test = new TideCombatCheck();
                logic = test;
                netServer = new NetServer();
                loadDefinitions();
                test.runChecks();
                System.exit(0);
            }
        });
    }

    static void sea() {
        arena();
        for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
        state.tick = 0;
    }

    @Override void tick() {
        state.tick += Time.delta;
        super.tick();
        if (Core.app instanceof SteppedApp app) app.posted();
    }

    void ticks(int frames) {
        for (int i = 0; i < frames; i++) tick();
    }

    static Unit vessel(String name, Team team, int x) {
        var u = type(name).spawn(team, x * tilesize, 80 * tilesize);
        u.controller(new NoAI());
        u.rotation = team == blue ? 0 : 180;
        return u;
    }

    // Some duel barrels fire independently from mounts appended after the secondary weapons.
    static boolean mainGun(WeaponMount m) {
        return m.weapon.controllable && m.weapon.bullet instanceof ArtilleryBulletType;
    }

    static int mainShots(Unit ship) {
        int n = 0;
        for (var m : ship.mounts) if (mainGun(m)) n += m.totalShots;
        return n;
    }

    static void holdSecondaries(Unit apex) {
        for (var m : apex.mounts) if (!mainGun(m)) m.reload = 1300;
    }

    int torpedoHits;
    boolean duel;

    static void profile(String hull, int mount, float speed, int gunRange) {
        var u = type(hull);
        float reach = u.weapons.get(mount).bullet.range / tilesize;
        check(Math.abs(u.speed - speed) < .001f && Math.abs(reach - gunRange) < .01f,
            hull + " speed=" + u.speed + " range=" + reach);
    }

    void profile() {
        var tube = type("flux").weapons.first().bullet;
        duel = tube.damage == 2800;
        check((duel || tube.damage == 400) && tube.underwater && tube.hittable
            && tube.range == (duel ? 136 : 28) * tilesize, "unexpected torpedo profile");
        System.out.println("PROFILE " + (duel ? "fleet duel" : "standard"));
        profile("wake", 4, duel ? .84f : 1.1f, duel ? 112 : 20);
        profile("flux", 2, duel ? 1.03f : 1.18f, duel ? 144 : 24);
        profile("momentum", 0, duel ? .66f : .86f, duel ? 192 : 34);
        profile("apex", 0, duel ? .43f : .7f, duel ? 256 : 44);
        profile("frontier", 0, duel ? .35f : .54f, duel ? 256 : 64);
        var cruiser = type("momentum");
        check(cruiser.weapons.count(w -> w instanceof PointDefenseBulletWeapon) == 2, "expected two cruiser interceptors");
        for (int i = 8; i < 10; i++) {
            var w = cruiser.weapons.get(i);
            check(w instanceof PointDefenseBulletWeapon && w.autoTarget && !w.controllable
                && w.bullet instanceof InterceptorBulletType && !w.bullet.collides && !w.bullet.hittable
                && w.bullet.damage == (duel ? 200 : 50), "invalid interceptor " + i);
        }
    }

    void runChecks() {
        profile();
        if (duel) {
            dispersion("wake", 1, 2.5);
            dispersion("flux", 2, 3);
            dispersion("momentum", 8, 3.3);
            dispersion("apex", 9, 4.1);
        }
        overWall("wake", 14, 1);
        overWall("flux", 17, 2);
        overWall("momentum", 30, 8);
        overWall("apex", 35, 6);
        wake();
        Events.on(UnitDamageEvent.class, e -> {
            if (e.bullet.team == blue && e.bullet.type.underwater) torpedoHits++;
        });
        // Isolate torpedo damage, then include the deck guns in actual salvos.
        flux(14, true, false, 6);
        flux(17, true, false, 5);
        flux(14, false, false, 6);
        flux(17, false, false, 5);
        flux(20, false, false, 4);
        // Keep the guns silent here so shells clearing the island cannot mask torpedo behavior.
        flux(24, true, false, 4);
        dodge(24, torpedoHits);
        flux(24, true, true, 0);
        flux(35, true, false, duel ? 2 : 0);
        escort();
        momentum();
        apex(0, 6);
        apex(90, 9);
        apex(180, 3);
        // Repeat the triangle with the standard player command AI, no direct weapon input.
        commanded("flux", "apex", 14);
        commanded("momentum", "flux", 30);
        commanded("apex", "momentum", 35);
    }

    static int shots(Unit u, int from, int to) {
        int result = 0;
        for (int i = from; i < to; i++) result += u.mounts[i].totalShots;
        return result;
    }

    // A diagonal shot prevents the two axes of the map from standing in for the axes of fire.
    // All mounts finish one real salvo before any shell can reach 75% of its nominal range.
    void dispersion(String hull, int salvo, double originalAngle) {
        arena();
        world.beginMapLoad();
        world.resize(340, 260).fill();
        for (var t : world.tiles) t.setFloor(Blocks.deepwater.asFloor());
        world.endMapLoad();
        state.tick = 0;
        float distance = type(hull).range * .75f;
        // Use the same central rectangle for the original and per-barrel dispersion profiles.
        double centerWidth = distance / tilesize * Math.tan(Math.toRadians(originalAngle)) * .25;
        int centerHits = 0;
        int ships = (180 + salvo - 1) / salvo;
        for (int i = 0; i < ships; i++) {
            var u = vessel(hull, blue, 20 + (i % 16) * 7);
            u.y = (20 + (i / 16) * 7) * tilesize;
            // Give all barrels a broadside target and allow all turrets to train before opening fire.
            u.rotation = arc.math.Angles.angle(4, 3) + 90;
            for (var m : u.mounts) {
                if (mainGun(m)) {
                    var b = m.weapon.bullet;
                    check(m.weapon.lifeRnd == 0 && b.lifeScaleRandMin == 1 && b.lifeScaleRandMax == 1,
                        hull + " randomized shell lifetime");
                } else m.reload = 1000;
            }
            u.aim(u.x + .8f * distance, u.y + .6f * distance);
            u.controlWeapons(true, false);
        }
        ticks(110);
        for (var u : Groups.unit) u.controlWeapons(true);
        ticks(45);
        for (var u : Groups.unit) u.controlWeapons(false);
        var shells = Groups.bullet.copy();
        int count = shells.size;
        check(count == ships * salvo, hull + " incomplete salvo, expected " + ships * salvo + ", got " + count);
        var impacts = new java.util.IdentityHashMap<Unit, java.util.IntSummaryStatistics>();
        double along = 0, across = 0, along2 = 0, across2 = 0;
        for (int frame = 0; frame < 500 && !shells.isEmpty(); frame++) {
            tick();
            for (int i = shells.size - 1; i >= 0; i--) {
                var b = shells.get(i);
                if (b.isAdded()) continue;
                // Read the actual despawn position once, before the entity is recycled on the next tick.
                shells.remove(i);
                check(b.type instanceof ArtilleryBulletType && b.time >= b.lifetime, hull + " premature despawn");
                impacts.computeIfAbsent((Unit)b.owner, u -> new java.util.IntSummaryStatistics()).accept(frame);
                double dx = b.aimX - b.originX, dy = b.aimY - b.originY;
                double length = Math.hypot(dx, dy);
                double ex = (b.x - b.aimX) / tilesize, ey = (b.y - b.aimY) / tilesize;
                double x = (ex * dx + ey * dy) / length, y = (ey * dx - ex * dy) / length;
                if (Math.abs(x) <= 1.6 * centerWidth && Math.abs(y) <= centerWidth) centerHits++;
                along += x;
                across += y;
                along2 += x * x;
                across2 += y * y;
            }
        }
        check(shells.isEmpty(), hull + " unresolved shells");
        check(impacts.size() == ships, hull + " missing firing ship");
        int maxGap = 0;
        for (var times : impacts.values()) {
            check(times.getCount() == salvo, hull + " missing impacts from one ship");
            maxGap = Math.max(maxGap, times.getMax() - times.getMin());
        }
        double longitudinal = Math.sqrt((along2 - along * along / count) / (count - 1));
        double lateral = Math.sqrt((across2 - across * across / count) / (count - 1));
        System.out.printf("%s at %.0f tiles, n=%d, SD along/across %.2f/%.2f tiles, mean along %+.2f tiles, "
            + "%d salvos, max impact gap %d ticks, center %d/%d (%.1f%%)%n",
            hull, distance / tilesize, count, longitudinal, lateral, along / count, ships, maxGap,
            centerHits, count, 100.0 * centerHits / count);
        check(maxGap <= 1, hull + " staggered broadside impacts");
        check(longitudinal > lateral && lateral > 0, hull + " expected greater longitudinal spread");
        check(Math.abs(along / count) < .35 * longitudinal, hull + " systematic range bias");
    }

    // Aim at an enemy building behind a continuous wall. Only the main guns may fire.
    void overWall(String hull, int distance, int expected) {
        sea();
        var ship = vessel(hull, blue, 50);
        for (int i = 0; i < ship.mounts.length; i++) {
            var mount = ship.mounts[i];
            if (!mainGun(mount)) {
                mount.reload = 300;
                continue;
            }
            check(mount.weapon.bullet instanceof ArtilleryBulletType b && b.scaleLife && !b.collides
                && !b.collidesTiles && !b.collidesAir && b.collidesGround && b.despawnHit && b.scaledSplashDamage
                && b.hittable && b.damage > 0 && b.splashDamage > 0 && b.splashDamageRadius > 0
                && b.trailInterp == Interp.slope && b.shrinkInterp == Interp.slope,
                hull + " invalid artillery shell on mount " + i);
        }
        int screen = 50 + distance / 2;
        for (int y = 74; y <= 86; y += 2) world.tile(screen, y).setBlock(Blocks.surgeWallLarge, red);
        world.tile(50 + distance, 80).setBlock(Blocks.surgeWallLarge, red);
        var rear = world.build(50 + distance, 80);
        ship.aim(rear);
        ship.controlWeapons(true);
        ticks(60);
        ship.controlWeapons(false);
        ticks(110);
        check(mainShots(ship) == expected && shots(ship, 0, ship.mounts.length) == expected,
            hull + " unexpected wall test salvo");
        for (int y = 74; y <= 86; y += 2) {
            var wall = world.build(screen, y);
            check(wall != null && !wall.damaged(), hull + " hit the front wall at " + y);
        }
        check(rear.damaged(), hull + " failed to hit the rear building");
        System.out.printf("PASS %s cleared the front wall, shots=%d, rear building %.1f damage at %d tiles%n",
            hull, expected, rear.maxHealth - rear.health, distance);
    }

    void wake() {
        sea();
        var wake = vessel("wake", blue, 50);
        var sub = vessel("cyanonorm", red, 64);
        var surface = vessel("cyanonorm", red, 36);
        check(wake.type.fogRadius > type("apex").fogRadius &&
            type("flux").fogRadius >= wake.type.fogRadius, "scouting ranges");
        var echo = content.statusEffect("dp-echoing");
        var diving = content.statusEffect("dp-diving");
        sub.aim(wake);
        sub.controlWeapons(true);
        ticks(35);
        sub.controlWeapons(false);
        check(shots(sub, 0, 2) == 1 && sub.getDuration(diving) > 0 &&
            sub.healthMultiplier == 5 && sub.speedMultiplier == .5f, "Cyanonorm did not dive after firing");
        wake.aim(sub);
        if (duel) wake.mounts[2].reload = wake.mounts[3].reload = 120;
        wake.controlWeapons(true);
        ticks(4);
        wake.controlWeapons(false);
        check(shots(wake, 0, 2) == 1 && !sub.damaged(), "sonar should precede the cannon hit");
        check(sub.getDuration(diving) == 0 && sub.getDuration(echo) > 0 &&
            sub.healthMultiplier == 1 && sub.speedMultiplier == .5f, "sonar did not replace Diving with Echoing");
        check(surface.getDuration(echo) == 0 && surface.speedMultiplier == 1, "sonar slowed surfaced sub");
        ticks(45);
        check(shots(wake, 2, 4) == 0, "depth charge wasted on distant target");
        float damage = sub.maxHealth - sub.health;
        check(shots(wake, 4, 5) == 1 && (duel ? damage > 0 && damage <= 80 : damage == 60),
            "unexpected cannon damage " + damage);
        System.out.printf("PASS Wake 14 tiles, sonar removed Diving and retained half speed, cannon HP %.0f%n", sub.health);
        ticks(480);
        check(sub.getDuration(echo) == 0 && sub.speedMultiplier == 1, "Echoing did not expire");

        // No manual firing. Only the independent depth charges may engage at this distance.
        sea();
        wake = vessel("wake", blue, 50);
        sub = vessel("cyanonorm", red, 55);
        sub.apply(diving, 80);
        ticks(65);
        check(shots(wake, 0, 2) == 0 && shots(wake, 4, 5) == 0 && shots(wake, 2, 4) > 0,
            "automatic depth charge attack failed");
        check(sub.damaged() && sub.getDuration(diving) == 0 && sub.getDuration(echo) > 0 &&
            sub.healthMultiplier == 1 && sub.speedMultiplier == .5f, "depth charges failed to break Diving");
        System.out.printf("PASS Wake 5 tiles, depth charges fired %d, alone triggered Echoing, HP %.2f%n",
            shots(wake, 2, 4), sub.health);
    }

    // Two real triple launchers, no edits to bullet trajectories, target health or armor.
    void flux(int distance, boolean tubesOnly, boolean island, int expected) {
        sea();
        torpedoHits = 0;
        if (island) {
            for (int y = 70; y <= 90; y++) world.tile(64, y).setFloor(Blocks.stone.asFloor());
        }
        var flux = vessel("flux", blue, 50);
        var apex = vessel("apex", red, 50 + distance);
        holdSecondaries(apex);
        check(apex.health == (duel ? 15000 : 11000) && apex.armor == (duel ? 18 : 12), "Apex HP/armor");
        if (tubesOnly) flux.mounts[2].reload = flux.mounts[3].reload = 60;
        flux.aim(apex);
        flux.controlWeapons(true);
        ticks(5);
        flux.controlWeapons(false);
        ticks(162);
        check(shots(flux, 0, 1) == 3 && shots(flux, 1, 2) == 3, "expected two triple torpedo salvos");
        check(shots(flux, 2, 4) == (tubesOnly ? 0 : 2), "unexpected deck gun count");
        check(torpedoHits == expected, "torpedo hits at " + distance + " tiles: " + torpedoHits);
        check(apex.dead == (duel && expected == 6), "unexpected sinking at " + expected + " hits");
        if (tubesOnly && !apex.dead) {
            float direct = flux.mounts[0].weapon.bullet.damage - apex.armor;
            check(apex.health == apex.maxHealth - expected * direct, "incorrect torpedo damage at " + distance);
        }
        if (island) check(!apex.damaged(), "torpedoes crossed dry land");
        System.out.printf("PASS Flux %d tiles (%s), %d/6 torpedoes hit, Apex %s%n", distance,
            tubesOnly ? "tubes only" : island ? "island" : "all guns", torpedoHits, apex.dead ? "sunk" : apex.health + " HP");
    }

    // Keep the salvo aimed at the original position, move the ship under its own propulsion.
    void dodge(int distance, int stationaryHits) {
        sea();
        torpedoHits = 0;
        var flux = vessel("flux", blue, 50);
        var apex = vessel("apex", red, 50 + distance);
        holdSecondaries(apex);
        apex.rotation = 90;
        float y = apex.y;
        flux.mounts[2].reload = flux.mounts[3].reload = 1300;
        flux.aim(apex);
        flux.controlWeapons(true);
        var course = new arc.math.geom.Vec2(0, apex.speed());
        for (int t = 0; t < 165; t++) {
            if (t >= 5) apex.moveAt(course);
            tick();
        }
        check(apex.y > y && shots(flux, 0, 2) == 6 && torpedoHits < stationaryHits,
            "moving Apex took " + torpedoHits + " hits vs stationary " + stationaryHits);
        System.out.printf("PASS Apex moved %.1f tiles across a %d-tile salvo, hits=%d instead of %d%n",
            (apex.y - y) / tilesize, distance, torpedoHits, stationaryHits);
        ticks(1035);
        check(shots(flux, 0, 2) == 6, "tubes reloaded before 1200 ticks");
        tick();
        check(shots(flux, 0, 2) == 12, "second salvo delayed after 1200 ticks");
        System.out.println("PASS Flux fired its second six-torpedo salvo after 1200 ticks");
    }

    // Use Tide Bay's screening position off the torpedo track, with all deck guns held.
    void escort() {
        sea();
        torpedoHits = 0;
        var flux = vessel("flux", blue, 50);
        var apex = vessel("apex", red, 64);
        holdSecondaries(apex);
        var escort = vessel("momentum", red, 61);
        escort.y += 9 * tilesize;
        for (var m : escort.mounts) if (!(m.weapon instanceof PointDefenseBulletWeapon)) m.reload = 300;
        flux.mounts[2].reload = flux.mounts[3].reload = 300;
        flux.aim(apex);
        flux.controlWeapons(true);
        ticks(5);
        flux.controlWeapons(false);
        ticks(162);
        int fired = shots(escort, 8, 10);
        check(shots(flux, 0, 2) == 6 && fired > 0 && !escort.damaged() && !apex.dead && apex.damaged()
            && apex.maxHealth - apex.health < 6 * (flux.mounts[0].weapon.bullet.damage - apex.armor),
            "escort failed to reduce torpedo damage, shots=" + fired + " HP=" + apex.health);
        System.out.printf("PASS escort fired %d interceptors, %d torpedoes hit, Apex %.0f HP%n",
            fired, torpedoHits, apex.health);
    }

    void commanded(String hull, String target, int distance) {
        sea();
        var ship = type(hull).spawn(blue, 50 * tilesize, 80 * tilesize);
        ship.rotation = 90;
        var enemy = vessel(target, red, 50 + distance);
        ship.command().commandTarget(enemy);
        ticks(230);
        if (target.equals("momentum")) {
            check(shots(enemy, 8, 10) > 0, "cruiser did not try to intercept the incoming shells");
        }
        check(enemy.dead || enemy.damaged(), hull + " did not engage " + target + " under CommandAI");
        if (hull.equals("flux")) check(enemy.dead == duel, "unexpected automatic torpedo result");
        else if (!duel) check(enemy.dead, hull + " failed to sink " + target);
        System.out.printf("PASS CommandAI %s hit stationary %s at %d tiles, %s%n", hull, target, distance,
            enemy.dead ? "sunk" : enemy.health + " HP");
    }

    void momentum() {
        sea();
        var cruiser = vessel("momentum", blue, 50);
        var flux = vessel("flux", red, 80);
        var air = UnitTypes.zenith.spawn(red, cruiser.x, cruiser.y + 16 * tilesize);
        air.controller(new NoAI());
        cruiser.aim(flux);
        cruiser.controlWeapons(true);
        ticks(85);
        check(mainShots(cruiser) == 8 && flux.damaged(), "cruiser failed to engage with eight shells");
        if (!duel) check(flux.health == 352, "expected eight standard shell hits, HP " + flux.health);
        check(shots(cruiser, 4, 8) > 0 && air.damaged(), "AA did not engage aircraft");
        System.out.printf("PASS Momentum 30 tiles, 8 shells, Flux HP %.0f, simultaneous AA at 16 tiles dealt %.2f%n",
            flux.health, air.maxHealth - air.health);
    }

    void apex(int angle, int expected) {
        sea();
        var apex = vessel("apex", blue, 50);
        apex.rotation = angle;
        var cruiser = vessel("momentum", red, 85);
        // Isolate firing arcs. The subsequent CommandAI scenario leaves both interceptors active.
        cruiser.mounts[8].reload = cruiser.mounts[9].reload = 300;
        holdSecondaries(apex);
        apex.aim(cruiser);
        apex.controlWeapons(true);
        ticks(200);
        check(shots(cruiser, 8, 10) == 0, "interceptor fired in arc test");
        check(mainShots(apex) == expected && shots(apex, 0, apex.mounts.length) == expected, "firing arcs at " + angle);
        check(cruiser.damaged(), "main guns missed at " + angle);
        if (!duel) check(cruiser.dead == (angle != 180), "unexpected cruiser outcome at " + angle);
        System.out.printf("PASS Apex 35 tiles at %d degrees, %d shells, Momentum %s%n", angle, expected,
            cruiser.dead ? "sunk" : cruiser.health + " HP");
    }
}

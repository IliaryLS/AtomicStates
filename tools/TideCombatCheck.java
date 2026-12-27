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
import java.util.*;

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
        duel = tube.damage == 3050;
        check((duel || tube.damage == 280) && tube.underwater && tube.hittable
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
                && w.bullet.damage == (duel ? 250 : 50), "invalid interceptor " + i);
        }
    }

    void runChecks() {
        profile();
        navalFire();
        interceptedShell();
        torpedoFlooding();
        carrierAndFlak();
        sinking();
        if (duel) {
            dispersion("wake", 1, 2.5);
            dispersion("flux", 2, 3);
            dispersion("momentum", 8, 3.3);
            dispersion("apex", 9, 4.1);
            barrels("wake", 1, 80, Set.of(1));
            barrels("flux", 2, 75, Set.of(1));
            barrels("momentum", 8, 135, Set.of(1, 2));
            barrels("apex", 9, 760, Set.of(7, 8, 9, 10));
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
                    check(m.weapon.lifeRnd == 0 && b.lifeScaleRandMin == .9925f && b.lifeScaleRandMax == 1.0075f,
                        hull + " invalid shell lifetime variation");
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
        var impacts = new IdentityHashMap<Unit, IntSummaryStatistics>();
        var lifeScale = new DoubleSummaryStatistics();
        var nominal = new DoubleSummaryStatistics();
        double along = 0, across = 0, along2 = 0, across2 = 0;
        for (int frame = 0; frame < 500 && !shells.isEmpty(); frame++) {
            tick();
            for (int i = shells.size - 1; i >= 0; i--) {
                var b = shells.get(i);
                if (b.isAdded()) continue;
                // Read the actual despawn position once, before the entity is recycled on the next tick.
                shells.remove(i);
                check(b.type instanceof ArtilleryBulletType && b.time >= b.lifetime, hull + " premature despawn");
                impacts.computeIfAbsent((Unit)b.owner, u -> new IntSummaryStatistics()).accept(frame);
                double dx = b.aimX - b.originX, dy = b.aimY - b.originY;
                double length = Math.hypot(dx, dy);
                double flight = b.type.lifetime * length / b.type.range;
                nominal.accept(flight);
                lifeScale.accept(b.lifetime / flight);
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
        var gaps = new IntSummaryStatistics();
        for (var times : impacts.values()) {
            check(times.getCount() == salvo, hull + " missing impacts from one ship");
            gaps.accept(times.getMax() - times.getMin());
        }
        double longitudinal = Math.sqrt((along2 - along * along / count) / (count - 1));
        double lateral = Math.sqrt((across2 - across * across / count) / (count - 1));
        System.out.printf("%s at %.0f tiles, n=%d, SD along/across %.2f/%.2f tiles, mean along %+.2f tiles, "
            + "%d salvos, mean/max impact gap %.2f/%d ticks, center %d/%d (%.1f%%), lifetime %.5f..%.5f%n",
            hull, distance / tilesize, count, longitudinal, lateral, along / count, ships, gaps.getAverage(), gaps.getMax(),
            centerHits, count, 100.0 * centerHits / count, lifeScale.getMin(), lifeScale.getMax());
        check(lifeScale.getMin() >= .99249 && lifeScale.getMax() <= 1.00751
            && lifeScale.getMin() < .995 && lifeScale.getMax() > 1.005, hull + " observed lifetime spread");
        double maxGap = Math.ceil(nominal.getMax() * 1.0075) - Math.ceil(nominal.getMin() * .9925);
        check(gaps.getMax() <= maxGap && (salvo == 1 || gaps.getMax() > 0), hull + " broadside timing");
        check(longitudinal > lateral && lateral > 0, hull + " expected greater longitudinal spread");
        check(Math.abs(along / count) < .35 * longitudinal, hull + " systematic range bias");
    }

    // Force one interception without altering the shell's HP or despawn behavior.
    static void cross(Bullet shell, mindustry.entities.bullet.BulletType ciws) {
        float before = shell.damage;
        var shot = ciws.create(null, red, shell.x + 6, shell.y + 6, 225);
        shot.data = shell;
        shot.deltaX = shot.vel.x;
        shot.deltaY = shot.vel.y;
        ciws.update(shot);
        check(!shot.isAdded() && (before > ciws.damage ? shell.isAdded() && shell.damage == before - ciws.damage : !shell.isAdded()),
            "CIWS damage at " + before);
    }

    // InterceptorBulletType removes the shell at the crossing. The blast and any
    // incendiary fragment originate there, never at the original aim point.
    void interceptedShell() {
        sea();
        var target = vessel("apex", red, 80);
        holdSecondaries(target);
        ticks(2);
        var shellType = type("momentum").weapons.first().bullet;
        var ciws = type("momentum").weapons.get(8).bullet;
        var fire = content.statusEffect("dp-naval-fire");
        float chance = shellType.fragBullet.createChance;
        try {
            // Exercise the worst case deterministically, including a positive control.
            shellType.fragBullet.createChance = 1;
            for (int distance : new int[]{64, 4}) {
                var shell = shellType.create(null, blue, target.x - distance, target.y, 0);
                for (int i = 0; shell.isAdded() && i < 12; i++) cross(shell, ciws);
                check(!shell.isAdded(), "CIWS failed to detonate artillery");
                ticks(3);
                boolean near = distance == 4;
                check(target.damaged() == near && target.hasEffect(fire) == near,
                    "unexpected intercepted blast or fire at distance " + distance);
            }
        } finally {
            shellType.fragBullet.createChance = chance;
        }
        System.out.println("PASS CIWS distant airburst harmless, close airburst can ignite");
    }

    // Observe real shells and the second discharge of each mount. Arrange direct CIWS crossings
    // to isolate hit durability from target selection and misses, tested separately in escort().
    void barrels(String hull, int count, int splash, Set<Integer> required) {
        sea();
        var ship = vessel(hull, blue, 35);
        ship.rotation = 90;
        holdSecondaries(ship);
        ship.aim(115 * tilesize, 80 * tilesize);
        ship.controlWeapons(true, false);
        ticks(110);
        ship.controlWeapons(true);
        tick();
        var shells = Groups.bullet.copy();
        check(shells.size == count, hull + " first volley has " + shells.size + " shells");
        var hp = new TreeSet<Float>();
        var hits = new TreeSet<Integer>();
        var ciws = type("momentum").weapons.get(8).bullet;
        for (var shell : shells) {
            check(shell.owner == ship && shell.type.splashDamage == splash && shell.damage == shell.type.damage,
                hull + " unexpected live shell power");
            hp.add(shell.damage);
            int n = 0;
            while (shell.isAdded() && n < 12) {
                cross(shell, ciws);
                n++;
            }
            check(!shell.isAdded(), hull + " CIWS did not remove shell");
            hits.add(n);
        }
        check(hp.size() == count && hits.equals(required), hull + " durability=" + hp + " CIWS hits=" + hits);
        var reloaded = new HashSet<WeaponMount>();
        var reloads = new TreeSet<Integer>();
        for (int elapsed = 1; elapsed <= 620 && reloaded.size() < count; elapsed++) {
            tick();
            for (var m : ship.mounts) {
                if (!mainGun(m) || m.totalShots != 2 || !reloaded.add(m)) continue;
                check(m.weapon.reload == elapsed, hull + " second shot at " + elapsed + ", expected " + m.weapon.reload);
                reloads.add(elapsed);
            }
        }
        var expected = switch (hull) {
            case "wake" -> Set.of(80);
            case "flux" -> Set.of(119, 121);
            case "momentum" -> Set.of(226, 228, 232, 234);
            case "apex" -> Set.of(596, 600, 604);
            default -> throw new AssertionError(hull);
        };
        check(reloaded.size() == count && reloads.equals(expected), hull + " missing turret reloads " + reloads);
        System.out.printf("PASS %s reload ticks %s, shell HP %s, splash %d, CIWS hits %s%n",
            hull, reloads, hp, splash, hits);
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

    void navalFire() {
        var fire = content.statusEffect("dp-naval-fire");
        float expectedDps = duel ? 60f : 21f;
        float expectedDur = duel ? 1200f : 600f;
        check(fire != null && Math.abs(fire.damage * 60f - expectedDps) < .01f,
            "unexpected dp-naval-fire DPS: " + (fire == null ? "null" : fire.damage * 60f));
        String[] hulls = {"wake", "flux", "momentum", "apex"};
        float[] chances = {.05f, .06f, .10f, .07f};
        for (int i = 0; i < hulls.length; i++) {
            var u = type(hulls[i]);
            int checked = 0;
            for (var w : u.weapons) {
                if (!w.controllable || !(w.bullet instanceof ArtilleryBulletType b)) continue;
                check(b.fragBullets == 1 && !b.fragOnAbsorb && b.fragBullet != null
                    && b.fragBullet.status == fire && b.fragBullet.statusDuration == expectedDur
                    && Math.abs(b.fragBullet.createChance - chances[i]) < .0001f,
                    hulls[i] + " invalid incendiary frag");
                checked++;
            }
            check(checked > 0, hulls[i] + " missing main gun fire frag");
        }
        // Verify live ignition on water and armor-piercing fire DOT against heavy battleship armor.
        sea();
        var target = vessel("apex", red, 80);
        holdSecondaries(target);
        var cruiser = vessel("momentum", blue, 55);
        for (var m : cruiser.mounts) if (!mainGun(m)) m.reload = 2000;
        cruiser.aim(target);
        boolean ignited = false;
        for (int t = 0; t < 500 && !ignited; t++) {
            cruiser.controlWeapons(true);
            for (var m : cruiser.mounts) if (mainGun(m) && m.reload > 15) m.reload = 15;
            tick();
            ignited = target.hasEffect(fire);
        }
        check(ignited, "sustained cruiser fire failed to ignite battleship");
        cruiser.remove();
        Groups.bullet.clear();
        float before = target.health;
        ticks(60);
        float burned = before - target.health;
        check(Math.abs(burned - expectedDps) < 1.5f, "unexpected armor-piercing fire burn " + burned);
        System.out.printf("PASS dp-naval-fire %.0f DPS (%.0fs), burned %.1f HP in 60 ticks through %.0f armor%n",
            expectedDps, expectedDur / 60f, burned, target.armor);
    }

    void torpedoFlooding() {
        var flood = content.statusEffect("dp-flooding");
        float expectedDps = duel ? 96f : 33f;
        float expectedDur = duel ? 900f : 480f;
        float expectedSpd = duel ? .75f : .78f;
        check(flood != null && Math.abs(flood.damage * 60f - expectedDps) < .01f
            && Math.abs(flood.speedMultiplier - expectedSpd) < .001f,
            "unexpected dp-flooding stats");
        for (int i = 0; i < 2; i++) {
            var b = type("flux").weapons.get(i).bullet;
            check(b.status == flood && b.statusDuration == expectedDur
                && Math.abs(b.statusChance - .45f) < .0001f,
                "flux torpedo missing flooding status " + i);
        }
        var subB = type("cyanonorm").weapons.first().bullet;
        check(subB.status == flood && subB.statusDuration == expectedDur
            && Math.abs(subB.statusChance - .35f) < .0001f,
            "cyanonorm torpedo missing flooding status");
        // Verify live torpedo flooding proc, armor-piercing DOT and speed reduction on a battleship.
        sea();
        var target = vessel("apex", red, 64);
        holdSecondaries(target);
        var dd = vessel("flux", blue, 50);
        dd.mounts[2].reload = dd.mounts[3].reload = 2000;
        dd.aim(target);
        boolean flooded = false;
        for (int t = 0; t < 400 && !flooded; t++) {
            if (target.health < target.maxHealth * .6f) target.health = target.maxHealth;
            dd.controlWeapons(true);
            for (int i = 0; i < 2; i++) if (dd.mounts[i].reload > 20) dd.mounts[i].reload = 20;
            tick();
            flooded = target.hasEffect(flood);
        }
        check(flooded, "torpedo hits failed to trigger dp-flooding");
        dd.remove();
        Groups.bullet.clear();
        float before = target.health;
        ticks(60);
        check(Math.abs(target.speedMultiplier - expectedSpd) < .001f,
            "flooding did not slow hull: " + target.speedMultiplier);
        float drained = before - target.health;
        check(Math.abs(drained - expectedDps) < 1.5f, "unexpected flooding DOT " + drained);
        System.out.printf("PASS dp-flooding %.0f DPS (%.0fs, speed x%.2f), drained %.1f HP in 60 ticks through %.0f armor%n",
            expectedDps, expectedDur / 60f, expectedSpd, drained, target.armor);
    }

    void carrierAndFlak() {
        var fire = content.statusEffect("dp-naval-fire");
        var flood = content.statusEffect("dp-flooding");
        var assim = content.statusEffect("dp-assimtherizing");
        var annealed = content.statusEffect("dp-annealed");
        var wither = content.statusEffect("dp-wither");
        var cv = type("frontier");
        var saiun = type("frontier-saiun");
        var eq = type("frontier-equinox");
        check(cv.health == (duel ? 16000 : 20000) && saiun.health == (duel ? 320 : 260)
            && eq.health == (duel ? 220 : 180), "unexpected carrier/aircraft HP");
        for (var u : new mindustry.type.UnitType[]{cv, saiun, eq}) {
            for (var w : u.weapons) {
                var st = w.bullet.status;
                check(st != assim && st != annealed && st != wither, "legacy status on " + u.name + "/" + w.name);
            }
        }
        check(cv.weapons.find(w -> w.name.equals("dp-frontier-annealing")).bullet.status == fire,
            "carrier laser should apply dp-naval-fire");
        var bomb = saiun.weapons.get(3);
        check(saiun.weapons.get(0).bullet.status == fire && !bomb.shootOnDeath && bomb.bullet.status != flood
            && bomb.bullet.fragBullet != null && bomb.bullet.fragBullet.status == flood,
            "saiun ordnance should apply fire (rockets) and flooding (bomb)");
        for (String hull : new String[]{"wake", "flux", "momentum", "apex"}) {
            for (var w : type(hull).weapons) {
                if (w.controllable && w.bullet instanceof ArtilleryBulletType b) {
                    check(b.keepVelocity, hull + " main gun missing keepVelocity");
                }
            }
        }
        for (String hull : new String[]{"flux", "momentum", "apex", "frontier"}) {
            var u = type(hull);
            int flak = 0;
            for (var w : u.weapons) {
                if (!(w.bullet instanceof mindustry.entities.bullet.FlakBulletType f)) continue;
                check(f.splashDamageRadius >= (duel ? 56 : 36) && f.splashDamage >= (duel ? 90 : 48),
                    "weak AOE flak on " + hull);
                flak++;
            }
            int minFlak = switch (hull) {
                case "flux" -> 1;
                case "momentum", "frontier" -> 4;
                case "apex" -> 6;
                default -> 0;
            };
            check(flak >= minFlak, hull + " missing AOE flak mounts: " + flak);
        }
        System.out.println("PASS carrier balance, fire/flooding ordnance (no assim/radiation) and fleet AOE flak");
    }

    void sinking() {
        String[] hulls = {"wake", "flux", "momentum", "apex"};
        int[] lifetimes = {450, 575, 725, 950};
        float[] headings = {0, 90, 185, 305};
        for (int i = 0; i < hulls.length; i++) {
            sea();
            var ship = vessel(hulls[i], blue, 50);
            ship.rotation = headings[i];
            ship.apply(StatusEffects.disarmed, 120);
            tick();
            float sx = ship.x, sy = ship.y;
            ship.kill();
            var expectedType = type(hulls[i] + "-sinking");
            check(expectedType != null && expectedType.hidden && !expectedType.useUnitCap
                && !expectedType.physics && !expectedType.hittable && !expectedType.targetable,
                hulls[i] + " invalid sinking wreck type");
            var wreck = Groups.unit.find(u -> u.type == expectedType);
            check(wreck != null && wreck instanceof TimedKillc && wreck.within(sx, sy, 1f)
                && arc.math.Angles.within(wreck.rotation, headings[i], 6f),
                hulls[i] + " missing or misaligned sinking wreck");
            ticks(lifetimes[i] - 2);
            check(wreck.isAdded(), hulls[i] + " sinking wreck vanished early");
            ticks(5);
            check(!wreck.isAdded(), hulls[i] + " sinking wreck lingered past lifetime " + lifetimes[i]);
        }
        System.out.println("PASS sinking wrecks for wake(450), flux(575), momentum(725), apex(950)");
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
        var fire = content.statusEffect("dp-naval-fire");
        sub.aim(wake);
        sub.controlWeapons(true);
        ticks(35);
        sub.controlWeapons(false);
        float expectedMult = duel ? 1000000f : 5f;
        check(shots(sub, 0, 2) == 1 && sub.getDuration(diving) > 0 &&
            sub.healthMultiplier == expectedMult && sub.speedMultiplier == .5f, "Cyanonorm did not dive after firing");
        if (duel) {
            float hpBefore = sub.health;
            sub.damage(760);
            check(hpBefore - sub.health < .01f, "WOWS diving failed to negate direct damage: " + (hpBefore - sub.health));
            sub.health = hpBefore;
        }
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
        check(shots(wake, 4, 5) == 1 && (sub.hasEffect(fire) ? damage >= 60 : (duel ? damage > 0 && damage <= 80 : damage == 60)),
            "unexpected cannon damage " + damage);
        System.out.printf("PASS Wake 14 tiles, sonar removed Diving (mult=%.0f) and retained half speed, cannon HP %.0f%n",
            expectedMult, sub.health);
        ticks(480);
        check(sub.getDuration(echo) == 0 && sub.speedMultiplier == 1, "Echoing did not expire");

        // No manual firing. Only the independent depth charges may engage at this distance.
        // Splashdown spawns an invisible 30-tick fuse; damage and Echoing must wait for detonation.
        // In WOWS mode the fuse strips Diving 1 tick before the blast so ASW still deals full damage.
        sea();
        wake = vessel("wake", blue, 50);
        sub = vessel("cyanonorm", red, 55);
        sub.apply(diving, 120);
        ticks(52);
        check(shots(wake, 0, 2) == 0 && shots(wake, 4, 5) == 0 && shots(wake, 2, 4) > 0,
            "automatic depth charge attack failed");
        check(!sub.damaged() && sub.getDuration(diving) > 0 && sub.getDuration(echo) == 0,
            "depth charge dealt damage before underwater detonation");
        ticks(45);
        check(sub.damaged() && sub.getDuration(diving) == 0 && sub.getDuration(echo) > 0 &&
            sub.healthMultiplier == 1 && sub.speedMultiplier == .5f, "depth charges failed to break Diving");
        if (duel) check(sub.maxHealth - sub.health >= 100, "WOWS depth charge blocked by Diving immunity: " + (sub.maxHealth - sub.health));
        System.out.printf("PASS Wake 5 tiles, depth charges fired %d, detonated after sink fuse, HP %.2f%n",
            shots(wake, 2, 4), sub.health);

        // Moving submarine: outer MultiBulletType speed includes the 30-tick sink fuse so Predict.intercept leads ahead.
        sea();
        sub = vessel("cyanonorm", red, 55);
        sub.y -= 18;
        sub.rotation = 90;
        sub.apply(diving, 150);
        var swim = new arc.math.geom.Vec2(0, .45f);
        for (int t = 0; t < 4; t++) {
            sub.moveAt(swim);
            tick();
        }
        wake = vessel("wake", blue, 50);
        for (int t = 0; t < 85; t++) {
            sub.moveAt(swim);
            tick();
        }
        check(shots(wake, 2, 4) > 0 && sub.damaged() && sub.getDuration(echo) > 0,
            "depth charge lead prediction missed moving sub, shots=" + shots(wake, 2, 4) + " HP=" + sub.health);
        System.out.printf("PASS Wake led moving sub, depth charges fired %d, HP %.2f%n",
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
        check(apex.health == (duel ? 18000 : 11000) && apex.armor == (duel ? 24 : 12), "Apex HP/armor");
        if (tubesOnly) flux.mounts[2].reload = flux.mounts[3].reload = 60;
        flux.aim(apex);
        flux.controlWeapons(true);
        ticks(5);
        flux.controlWeapons(false);
        ticks(162);
        check(shots(flux, 0, 1) == 3 && shots(flux, 1, 2) == 3, "expected two triple torpedo salvos");
        check(shots(flux, 2, 4) == (tubesOnly ? 0 : 2), "unexpected deck gun count");
        check(torpedoHits == expected, "torpedo hits at " + distance + " tiles: " + torpedoHits);
        check(apex.dead == (duel && expected == 6), "unexpected salvo outcome at " + expected + " hits");
        if (duel && tubesOnly && expected >= 5) {
            var torpedo = flux.mounts[0].weapon.bullet;
            float direct = torpedo.damage - apex.armor;
            check(6 * direct >= apex.maxHealth && 5 * direct + torpedo.status.damage * torpedo.statusDuration < apex.maxHealth,
                "six hits must sink without flooding, five must survive even a full flood");
        }
        if (tubesOnly && !apex.dead) {
            float direct = flux.mounts[0].weapon.bullet.damage - apex.armor;
            float base = apex.maxHealth - expected * direct;
            var flood = content.statusEffect("dp-flooding");
            check(apex.hasEffect(flood) ? apex.health < base && apex.health > base - (duel ? 400 : 150) : apex.health == base,
                "incorrect torpedo damage at " + distance + ": " + apex.health + " vs " + base);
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
        var fire = content.statusEffect("dp-naval-fire");
        check(mainShots(cruiser) == 8 && flux.damaged(), "cruiser failed to engage with eight shells");
        if (!duel) check(flux.hasEffect(fire) ? flux.health < 352 : flux.health == 352,
            "expected eight standard shell hits, HP " + flux.health);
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

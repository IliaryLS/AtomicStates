import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.graphics.Color;
import arc.math.Mathf;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.core.*;
import mindustry.entities.Effect;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.logic.LAccess;
import mindustry.type.Item;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import static mindustry.Vars.*;

/** JDK 17 / v160.8. Compile alongside GlintGameplay.java. Run from the project root. */
public class PeregrineBalanceCheck extends GlintGameplay {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/peregrine-balance/" + System.nanoTime()));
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
                var test = new PeregrineBalanceCheck();
                logic = test;
                netServer = new NetServer();
                test.run();
                System.exit(0);
            }
        }, err -> { err.printStackTrace(); System.exit(1); });
    }

    void run() {
        loadDefinitions();
        logicVars.update();
        var stock = (ItemTurret)Blocks.scathe;
        check(stock.reload == 600 && stock.ammoTypes.size == 3 &&
            stock.ammoTypes.get(Items.carbide).spawnUnit == content.unit("scathe-missile") &&
            !stock.ammoTypes.containsKey(Items.titanium), "stock Scathe changed");
        var gun = (ItemTurret)content.block("dp-peregrine");
        check(gun != stock && gun.ammoTypes.size == 4 && gun.ammoPerShot == 13 && gun.maxAmmo == 25, "independent launcher");
        var laser = type("peregrine-missile-photolysis").weapons.find(w -> w.bullet.status == content.statusEffect("dp-wither"));
        check(laser != null && laser.bullet.statusDuration == 600, "photolysis laser");
        for (var ammo : gun.ammoTypes) {
            int seconds = switch (ammo.key.name) {
                case "titanium" -> 20;
                case "dp-crystal-thorium" -> 400;
                case "dp-einsteinium" -> 250;
                case "dp-doralia" -> 320;
                default -> throw new AssertionError(ammo.key);
            };
            check(gun.reload / ammo.value.reloadMultiplier == seconds * 60 && ammo.value.ammoMultiplier == 1,
                ammo.key + " reload or cost");
        }
        mixedLoad(gun);
        for (var from : gun.ammoTypes.keys().toSeq()) {
            for (var to : gun.ammoTypes.keys().toSeq()) {
                singleRound(gun, from, to, false);
                singleRound(gun, from, to, true);
            }
        }
        String script = new Fi("scripts/scathe-antimissile-wp.mlog").readString("UTF-8");
        for (int distance : new int[]{80, 120, 180, 220, 225}) {
            trial(distance, 0, script, Control.processor);
            trial(distance, 13, script, Control.processor);
            trial(distance, 25, script, Control.processor);
            trial(distance, 25, script, Control.belt);
            if (distance > 180) trial(distance, 13, script, Control.replenish);
        }
        for (int distance : new int[]{80, 120, 180, 220, 225}) {
            trial(distance, 25, null, Control.idle);
            trial(distance, 25, null, Control.player);
        }
        for (int distance : new int[]{5, 45, 80, 120, 180, 220, 250}) {
            photolysis(distance, false, false);
        }
        photolysis(180, false, true);
        photolysis(180, true, false);
        photolysis(180, true, true);
        for (boolean player : new boolean[]{true, false}) counterpoint(player);
        saveAmmo();
        coldLaunch("requiem", "dp-crystal-thorium", 42, 42);
        coldLaunch("photolysis", "dp-einsteinium", 45, 48);
        coldLaunch("fractal", "dp-doralia", 45, 48);
        reloadFade(gun);
        requiemPinpoint();
        fractal(script);
    }

    // Verify all four Peregrine ammoParts fade in across reload progress like vanilla Scathe.
    void reloadFade(ItemTurret gun) {
        var drawer = (mindustry.world.draw.DrawTurret)gun.drawer;
        var params = new mindustry.entities.part.DrawPart.PartParams();
        for (var entry : drawer.ammoParts) {
            var part = (mindustry.entities.part.RegionPart)entry.value[0];
            check(part.color != null && part.colorTo != null && part.mixColor != null && part.mixColorTo != null,
                "missing fade colors on " + entry.key);
            params.set(0f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f);
            float empty = part.progress.getClamp(params);
            params.set(0f, 0.5f, 0.5f, 0f, 0f, 0f, 0f, 0f, 0f);
            float half = part.progress.getClamp(params);
            params.set(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
            float ready = part.progress.getClamp(params);
            check(Math.abs(empty - 1f) < 1e-4f && Math.abs(half - 0.25f) < 1e-4f && Math.abs(ready) < 1e-4f,
                "reload fade mismatch on " + entry.key + ": " + empty + "/" + half + "/" + ready);
            if (entry.key == content.item("dp-einsteinium")) {
                var hex = (mindustry.entities.part.ShapePart)part.children.first();
                params.set(0f, 1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f);
                float hexEmpty = hex.progress.getClamp(params);
                params.set(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f);
                float hexReady = hex.progress.getClamp(params);
                check(Math.abs(hexEmpty) < 1e-4f && hexReady > 0.65f,
                    "photolysis hex fade mismatch: " + hexEmpty + "/" + hexReady);
            }
        }
        System.out.println("PASS Peregrine Scathe-style reload fade verified for all 4 ammo types");
    }

    // Verify Requiem crosses front walls and pinpoint-detonates at the cursor instead of wandering.
    void requiemPinpoint() {
        var missile = type("peregrine-missile-requiem");
        for (int distance : new int[]{15, 45, 80, 120, 180, 225}) {
            emptyRange();
            var gun = launcher(24, 40, red, content.item("dp-crystal-thorium"), 13);
            var player = pilot(gun);
            float tx = gun.x + distance * tilesize, ty = gun.y;
            if (distance >= 45) world.tile(24 + distance / 2, 40).setBlock(Blocks.thoriumWallLarge, blue);
            world.tile(24 + distance, 40).setBlock(Blocks.thoriumWallLarge, blue);
            var front = distance >= 45 ? world.build(24 + distance / 2, 40) : null;
            var target = world.build(24 + distance, 40);
            int launch = 0, end = 0;
            float dx = 0, dy = 0;
            Unit unit = null;
            for (int t = 1; t <= 620; t++) {
                player.aimX = tx;
                player.aimY = ty;
                player.isShooting = launch == 0;
                step(gun);
                if (launch == 0 && gun.totalShots > 0) launch = t;
                if (unit == null) unit = Groups.unit.find(u -> u.type == missile);
                if (unit != null && end == 0 && !unit.isAdded()) {
                    end = t; dx = unit.x; dy = unit.y;
                }
            }
            float error = Mathf.dst(tx, ty, dx, dy) / tilesize;
            int flight = end - launch;
            check(launch > 0 && end > launch && flight < missile.lifetime && error < 3.2f && !target.isValid(),
                "Requiem pinpoint d=" + distance + " flight=" + flight + " err=" + error);
            if (front != null) check(front.isValid() && front.health == front.maxHealth,
                "Requiem hit front wall d=" + distance);
            System.out.println("PASS Requiem pinpoint d=" + distance + " flight=" + flight + " error=" + error);
        }
    }

    void emptyRange() {
        Time.clear();
        Groups.clear();
        Mathf.rand.setSeed(42L);
        state.tick = 0;
        state.teams = new Teams();
        world.beginMapLoad();
        world.resize(310, 100).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        state.rules.unitCap = 300;
        state.rules.canGameOver = false;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1;
    }

    void step(ItemTurretBuild gun) {
        gun.liquids.set(Liquids.oil, 100);
        logicVars.update();
        state.tick += Time.delta;
        tick();
    }

    // The velocity and weapon warmup are simulated even with graphics and audio disabled.
    void coldLaunch(String id, String item, int minimumAt, int flameAt) {
        emptyRange();
        var gun = launcher(24, 40, red, content.item(item), 13);
        var missile = type("peregrine-missile-" + id);
        var flame = (mindustry.entities.part.ShapePart)missile.parts.peek();
        var params = new mindustry.entities.part.DrawPart.PartParams();
        for (int t = 0; t < 150 && gun.totalShots == 0; t++) {
            gun.control(LAccess.shoot, gun.x / tilesize + 180, gun.y / tilesize, 1, 0);
            step(gun);
        }
        var unit = Groups.unit.find(u -> u.type == missile);
        check(unit != null && gun.totalShots == 1 && gun.totalAmmo == 0, id + " launch");
        var eject = unit.mounts[unit.mounts.length - 2];
        var engine = unit.mounts[unit.mounts.length - 1];
        check(eject.weapon.noAttack && eject.weapon.bullet.createChance == 0 && engine.weapon.noAttack &&
            engine.weapon.shoot.shots == 0, id + " extra shot");
        float last = 0, initial = 0, slow = 0;
        for (int t = 1; t <= 80; t++) {
            step(gun);
            String label = id + " at " + t;
            float speed = unit.vel.len();
            check(unit.isAdded() && eject.totalShots == (t == 1 ? 0 : 1), label + " ejection count");
            if (t == 2) {
                initial = speed;
                check(unit.vel.x > 1.4f && speed < 1.6f, label + " forward impulse");
            }
            if (t > 2 && t <= minimumAt) check(speed < last, label + " coast");
            if (t == minimumAt) {
                slow = speed;
                check(speed > 0 && speed < initial / 4, label + " minimum");
            }
            if (t > minimumAt && t <= flameAt + 5) check(speed > last, label + " acceleration");
            last = speed;
            params.life = ((mindustry.gen.TimedKillc)unit).fin();
            check((flame.progress.getClamp(params) > 0) == (t >= flameAt), label + " exhaust");
            boolean active = engine.shoot && unit.canShoot() && engine.warmup >= engine.weapon.minWarmup;
            check(active == (t > flameAt), label + " engine gate");
        }

        // SaveIO clears weapon reload counters. A moving missile must not receive a second impulse.
        var file = Core.settings.getDataDirectory().child("flight-" + id + ".msav");
        SaveIO.write(file);
        SaveIO.load(file);
        var resumed = Groups.unit.find(u -> u.type.name.equals(missile.name));
        check(resumed != null, id + " missing on load");
        gun = (ItemTurretBuild)world.build(24, 40);
        for (int i = 0; i < 5; i++) step(gun);
        check(resumed.isAdded() && resumed.mounts[resumed.mounts.length - 2].totalShots == 0, id + " double ejection");
        System.out.println("PASS " + id + " ejection=" + initial + " minimum=" + slow + " flame=" + flameAt +
            " engineGate=" + (flameAt + 1) + " no repeat on load");
    }

    // Observe the actual delayed warhead. Missile removal and the laser hits are different events.
    static class Impact extends Effect {
        int now, tick, hits;
        float x, y;
        final Effect original;

        Impact(Effect original) {
            this.original = original;
        }

        @Override public void at(float x, float y, float rotation, Color color) {
            original.at(x, y, rotation, color);
            hits++;
            tick = now;
            this.x = x;
            this.y = y;
        }
    }

    void photolysis(int distance, boolean obstacle, boolean rear) {
        emptyRange();
        var gun = launcher(24, 40, red, content.item("dp-einsteinium"), 13);
        var player = pilot(gun);
        float tx = gun.x + distance * tilesize, ty = gun.y;
        if (obstacle) world.tile(24 + distance / 2, 40).setBlock(Blocks.thoriumWallLarge, blue);
        if (rear) world.tile(24 + distance, 40).setBlock(Blocks.thoriumWallLarge, blue);
        var front = world.build(24 + distance / 2, 40);
        var target = world.build(24 + distance, 40);
        float expected = obstacle ? front.x : tx;
        var missile = type("peregrine-missile-photolysis");
        var warhead = missile.weapons.find(w -> w.shootOnDeath).bullet;
        var hit = new Impact(warhead.hitEffect);
        warhead.hitEffect = hit;
        int launch = 0, end = 0, approach = 0;
        Unit unit = null;
        try {
            for (int t = 1; t <= 1250; t++) {
                player.aimX = tx;
                player.aimY = ty;
                player.isShooting = launch == 0;
                hit.now = t;
                step(gun);
                if (launch == 0 && gun.totalShots > 0) launch = t;
                if (unit == null) unit = Groups.unit.find(u -> u.type == missile);
                if (unit != null && end == 0) {
                    if (approach == 0 && unit.within(tx, ty, tilesize)) approach = t;
                    if (!unit.isAdded()) end = t;
                }
            }
        } finally {
            warhead.hitEffect = hit.original;
        }
        float error = Mathf.dst(expected, ty, hit.x, hit.y) / tilesize;
        String label = "Photolysis d=" + distance + " front=" + obstacle + " rear=" + rear +
            " flight=" + (end - launch) + " delay=" + (hit.tick - end) + " error=" + error;
        check(launch > 0 && gun.totalShots == 1 && end > launch && hit.hits == 1, label + " shot count");
        check(hit.tick - end == 119 && error < 1, label + " burst");
        if (!obstacle && !rear) {
            check(approach > launch && end >= approach && end - approach <= 15, label + " first pass");
        }
        if (obstacle) check(!front.isValid(), label + " missed front");
        if (rear) check(obstacle ? target.isValid() && target.health == target.maxHealth : !target.isValid(),
            label + " rear");
        System.out.println("PASS " + label);
    }

    // Verify Fractal wall-crossing deployment, 1->3->9->27 pruning without false detonation,
    // multiplayer-safe server-only spawnUnit relay, stutter resistance, and Counterpoint interception.
    void fractal(String script) {
        var missile = type("peregrine-missile-fractal");
        var core = type("peregrine-missile-fractal-core");
        var fuse = missile.weapons.first();
        check(fuse.bullet.spawnUnit == core && fuse.bullet.killShooter && !fuse.shootOnDeath &&
            fuse.shootSound == mindustry.gen.Sounds.none && fuse.bullet.shootEffect == mindustry.content.Fx.none &&
            fuse.bullet.smokeEffect == mindustry.content.Fx.none && fuse.bullet.hitEffect == mindustry.content.Fx.none &&
            fuse.bullet.despawnEffect == mindustry.content.Fx.none,
            "Fractal fuse must use silent server-only spawnUnit relay");
        var mother = core.weapons.first().bullet;
        var relay = mother.intervalBullet;
        var gen1 = relay.fragBullet;
        var gen2 = gen1.intervalBullet;
        var gen3 = gen2.intervalBullet;
        var osc = gen3.intervalBullet;
        var burst = osc.intervalBullet;

        // 1) Over-wall deployment at short, medium and max range.
        for (int distance : new int[]{15, 80, 180, 225}) {
            emptyRange();
            var gun = launcher(24, 40, red, content.item("dp-doralia"), 13);
            var player = pilot(gun);
            float tx = gun.x + distance * tilesize, ty = gun.y;
            if (distance >= 45) world.tile(24 + distance / 2, 40).setBlock(Blocks.thoriumWallLarge, blue);
            var front = distance >= 45 ? world.build(24 + distance / 2, 40) : null;
            var hit = new Impact(burst.hitEffect);
            burst.hitEffect = hit;
            int launch = 0, deployed = 0;
            float mx = 0, my = 0;
            try {
                for (int t = 1; t <= 820; t++) {
                    player.aimX = tx;
                    player.aimY = ty;
                    player.isShooting = launch == 0;
                    hit.now = t;
                    step(gun);
                    if (launch == 0 && gun.totalShots > 0) launch = t;
                    if (deployed == 0) {
                        var m = Groups.bullet.find(b -> b.type == mother);
                        if (m != null) { deployed = t; mx = m.x; my = m.y; }
                    }
                }
            } finally {
                burst.hitEffect = hit.original;
            }
            float error = Mathf.dst(tx, ty, mx, my) / tilesize;
            check(launch > 0 && deployed > launch && error < 1.2f && hit.hits == 27,
                "Fractal d=" + distance + " err=" + error + " bursts=" + hit.hits);
            if (front != null) check(front.isValid() && front.health == front.maxHealth, "Fractal hit front wall");
            System.out.println("PASS Fractal d=" + distance + " flight=" + (deployed - launch) +
                " error=" + error + " bursts=" + hit.hits);
        }

        // 2) Early pruning must reduce resonance bursts without false detonation.
        int[] cutTick = {3, 19, 38, 65};
        var cutType = new mindustry.entities.bullet.BulletType[]{mother, gen1, gen2, osc};
        int[] expectedBursts = {0, 18, 24, 26};
        for (int i = 0; i < cutTick.length; i++) {
            final var targetType = cutType[i];
            emptyRange();
            var hit = new Impact(burst.hitEffect);
            burst.hitEffect = hit;
            mother.create((mindustry.gen.Entityc)null, red, 120 * tilesize, 50 * tilesize, 0f);
            boolean removed = false;
            try {
                for (int t = 1; t <= 110; t++) {
                    hit.now = t;
                    state.tick += Time.delta;
                    tick();
                    if (!removed && t == cutTick[i]) {
                        var victim = Groups.bullet.find(b -> b.type == targetType);
                        check(victim != null, "Fractal missing prune target stage=" + i);
                        victim.remove();
                        removed = true;
                    }
                }
            } finally {
                burst.hitEffect = hit.original;
            }
            check(removed && hit.hits == expectedBursts[i] && Groups.bullet.isEmpty(),
                "Fractal prune stage=" + i + " bursts=" + hit.hits + " expected=" + expectedBursts[i]);
            System.out.println("PASS Fractal prune stage=" + i + " tick=" + cutTick[i] + " bursts=" + hit.hits);
        }

        // 3) Auto anti-missile WP intercepts Fractal mid-flight with zero Mother Crystal deployment.
        emptyRange();
        var attack = launcher(24, 40, red, content.item("dp-doralia"), 13);
        var guard = launcher(144, 49, blue, Items.titanium, 25);
        for (int i = 3; i <= 10; i++) world.tile(144 + i, 49).setBlock(Blocks.titaniumConveyor, blue, 2);
        world.tile(155, 49).setBlock(Blocks.itemSource, blue);
        ((mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild)world.build(155, 49)).outputItem = Items.titanium;
        world.tile(3, 3).setBlock(Blocks.worldProcessor, Team.derelict);
        var wp = (LogicBuild)world.build(3, 3);
        wp.updateCode(script, false, null);
        wp.enabled = true;
        var hit = new Impact(burst.hitEffect);
        burst.hitEffect = hit;
        boolean launched = false, intercepted = false, absorbed = false;
        int motherCount = 0;
        Unit interceptor = null;
        try {
            for (int t = 1; t <= 500; t++) {
                if (attack.totalShots == 0) attack.control(LAccess.shoot, 144, 40, 1, 0);
                guard.liquids.set(Liquids.oil, 100);
                step(attack);
                if (interceptor == null && guard.totalShots > 0)
                    interceptor = Groups.unit.find(u -> u.type == type("peregrine-missile-counterpoint"));
                var f = Groups.unit.find(u -> u.type == missile);
                if (f != null) launched = true;
                else if (launched && !intercepted) {
                    intercepted = true;
                    if (interceptor != null && interceptor.isAdded()) {
                        for (var ab : interceptor.abilities) {
                            if (ab instanceof ShieldArcAbility arc && arc.data < arc.max) absorbed = true;
                        }
                    }
                }
                if (Groups.bullet.contains(b -> b.type == mother)) motherCount++;
            }
        } finally {
            burst.hitEffect = hit.original;
        }
        check(launched && intercepted && absorbed && guard.totalShots == 1 && motherCount == 0 && hit.hits == 0,
            "Fractal intercept failed: launched=" + launched + " intercepted=" + intercepted +
            " absorbed=" + absorbed + " guardShots=" + guard.totalShots + " mother=" + motherCount + " bursts=" + hit.hits);
        System.out.println("PASS Fractal intercepted by WP Counterpoint (shield=true), mother=0 bursts=0");

        // 4) Server-side frame-time stutter must not false-trigger Fractal during secondary boost.
        for (float[] pat : new float[][]{{0.5f, 2.5f}, {0.5f, 3f}, {0.4f, 3f}, {0.25f, 3f}, {1f, 3f}}) {
            emptyRange();
            final int[] idx = {0};
            Time.setDeltaProvider(() -> pat[idx[0] % pat.length]);
            var gun = launcher(24, 40, red, content.item("dp-doralia"), 13);
            Unit f = null;
            float age = 0f;
            for (int s = 1; s <= 500; s++) {
                idx[0] = s;
                Time.delta = pat[s % pat.length];
                if (gun.totalShots == 0) gun.control(LAccess.shoot, 224, 40, 1, 0);
                step(gun);
                if (f == null) f = Groups.unit.find(u -> u.type == missile);
                else {
                    age += Time.delta;
                    check(f.isAdded() || Mathf.dst(gun.x, gun.y, f.x, f.y) / tilesize > 100f,
                        "Fractal stutter false-trigger pat=" + java.util.Arrays.toString(pat) + " age=" + age);
                    if (age > 140f) break;
                }
            }
            check(f != null && f.isAdded() && !Groups.unit.contains(u -> u.type == core) &&
                !Groups.bullet.contains(b -> b.type == mother),
                "Fractal stutter spawned core/mother early");
        }
        System.out.println("PASS Fractal secondary-boost stutter resistance (5 extreme dt patterns)");
    }

    // One round only, no processor. Separate physical flight from control of the launcher's aim.
    void counterpoint(boolean playerControl) {
        emptyRange();
        var gun = launcher(24, 40, red, Items.titanium, 13);
        var player = playerControl ? pilot(gun) : null;
        for (int x = 42; x <= 46; x += 2) world.tile(x, 40).setBlock(Blocks.thoriumWallLarge, blue);
        var missile = type("peregrine-missile-counterpoint");
        boolean entered = false, crossed = false, turned = false, reached = false;
        float tx = gun.x + 155 * tilesize;
        for (int t = 1; t <= 300; t++) {
            float ty = gun.y + (crossed ? 45 * tilesize : 0);
            if (playerControl) {
                player.aimX = tx;
                player.aimY = ty;
                player.isShooting = gun.totalShots == 0;
            } else {
                gun.control(LAccess.shoot, tx / tilesize, ty / tilesize, gun.totalShots == 0 ? 1 : 0, 0);
            }
            step(gun);
            for (Unit u : Groups.unit) if (u.type == missile) {
                entered |= u.buildOn() != null && u.buildOn().team == blue;
                crossed |= u.x > 50 * tilesize;
                // Ignore the loop after the missile passes its original destination.
                reached |= u.x >= tx - 10 * tilesize;
                turned |= !reached && u.y > gun.y + 10 * tilesize;
            }
        }
        boolean refreshed = gun.unit().aimY() > gun.y + 20 * tilesize;
        String label = "Counterpoint player=" + playerControl + " crossed=" + crossed +
            " aimChanged=" + refreshed + " turned=" + turned;
        check(entered && crossed && gun.totalShots == 1 && gun.totalAmmo == 0, label + " last shot");
        if (playerControl) check(refreshed && turned, label + " manual tracking");
        System.out.println((playerControl ? "PASS " : "OBSERVE ") + label);
    }

    static void feed(ItemTurretBuild gun, Item item, int count) {
        check(gun.acceptStack(item, count, null) == count, "stack rejected " + item + " x" + count);
        gun.handleStack(item, count, null);
    }

    void fireRaw(ItemTurretBuild gun, Unit player, Item item, boolean water, int ticks) {
        int before = gun.totalShots, initial = gun.totalAmmo, elapsed = 0;
        player.isShooting = true;
        while (gun.totalShots == before && elapsed < ticks + 120) {
            if (water) gun.liquids.set(Liquids.water, 100);
            step(gun);
            elapsed++;
            if (elapsed == 1) check(gun.getAmmoContent() == item, "wrong selection " + item);
        }
        player.isShooting = false;
        var bullet = ((ItemTurret)gun.block).ammoTypes.get(item);
        var missile = bullet.spawnUnit != null ? bullet.spawnUnit : bullet.spawnBullets.first().spawnUnit;
        check(gun.totalShots == before + 1 && gun.totalAmmo == initial - 13 &&
            Groups.unit.contains(u -> u.team == gun.team && u.type == missile && u.within(gun, 32)),
            "wrong launch " + item);
        check(elapsed == ticks && gun.reloadCounter == 0, item + " elapsed " + elapsed + " expected " + ticks);
    }

    void singleRound(ItemTurret block, Item from, Item to, boolean water) {
        emptyRange();
        var gun = launcher(24, 40, red, from, 0);
        gun.reloadCounter = 0;
        var player = pilot(gun);
        player.aimX = gun.x + 100 * tilesize;
        player.aimY = gun.y;
        var label = from + " -> " + to + " water=" + water;
        int first = (int)(block.reload / block.ammoTypes.get(from).reloadMultiplier);
        int second = (int)(block.reload / block.ammoTypes.get(to).reloadMultiplier);
        if (water) {
            first = first * 2 / 5;
            second = second * 2 / 5;
        }
        check(gun.acceptStack(from, 100, null) == 25, "raw capacity");
        if (from == to) {
            feed(gun, from, 25);
            fireRaw(gun, player, from, water, first);
        } else {
            // Precharge a complete round, then try to switch before the first launch.
            feed(gun, from, 13);
            for (int t = 0; t < first; t++) {
                if (water) gun.liquids.set(Liquids.water, 100);
                step(gun);
            }
            check(gun.reloadCounter == block.reload && gun.acceptStack(to, 13, null) == 12, label);
            feed(gun, to, 12);
            check(gun.totalAmmo == 25 && !gun.acceptItem(gun, to) && !gun.acceptItem(gun, from),
                "overfill " + label);
            fireRaw(gun, player, from, water, 94);
        }
        check(gun.totalAmmo == 12 && gun.getAmmoContent() == to && !gun.hasAmmo(), "second round " + label);
        for (int t = 0; t < 180; t++) step(gun);
        check(gun.reloadCounter == 0, "partial charge " + label);
        gun.handleItem(gun, to);
        fireRaw(gun, player, to, water, second);
        check(gun.totalAmmo == 0 && gun.ammo.isEmpty(), "remaining ammo " + label);
        System.out.println("PASS " + label + " reload=" + first + "/" + second + " no carry");
    }

    void mixedLoad(ItemTurret block) {
        var ti = Items.titanium;
        var ct = content.item("dp-crystal-thorium");
        var es = content.item("dp-einsteinium");
        for (Item last : new Item[]{ti, ct, es}) {
            emptyRange();
            var gun = launcher(24, 40, red, ti, 12);
            gun.reloadCounter = 0;
            feed(gun, ct, 12);
            check(gun.acceptStack(last, 50, null) == 1 && gun.acceptItem(gun, last), "last slot");
            gun.handleItem(gun, last);
            step(gun);
            step(gun);
            if (last == es) {
                System.out.println("OBSERVE 12+12+1 mixed ammo ready=" + gun.hasAmmo() +
                    " free=" + (block.maxAmmo - gun.totalAmmo));
            } else {
                check(gun.hasAmmo() && gun.getAmmoContent() == last && gun.reloadCounter > 0, "two-way mix " + last);
                System.out.println("PASS 12+12 and one extra " + last);
            }
        }
    }

    void saveAmmo() {
        emptyRange();
        world.tile(10, 10).setBlock(Blocks.coreShard, blue);
        var gun = launcher(24, 40, red, Items.titanium, 12);
        feed(gun, content.item("dp-crystal-thorium"), 13);
        var file = Core.settings.getDataDirectory().child("peregrine-raw.msav");
        SaveIO.write(file);
        SaveIO.load(file);
        gun = (ItemTurretBuild)world.build(24, 40);
        check(gun.totalAmmo == 25 && gun.ammo.size == 2 && gun.ammo.first().amount == 12 &&
            gun.ammo.peek().amount == 13 && gun.getAmmoContent() == content.item("dp-crystal-thorium"),
            "lost mixed stock");
        System.out.println("PASS SaveIO preserved 12 + 13 mixed ammo points");
    }

    ItemTurretBuild launcher(int x, int y, Team team, Item ammo, int items) {
        world.tile(x, y).setBlock(content.block("dp-peregrine"), team);
        var gun = (ItemTurretBuild)world.build(x, y);
        gun.rotation = team == red ? 0 : 180;
        gun.reloadCounter = ((ItemTurret)gun.block).reload;
        for (int n = 0; n < items; n++) {
            check(gun.acceptItem(gun, ammo), "rejected " + ammo);
            gun.handleItem(gun, ammo);
        }
        return gun;
    }

    enum Control { processor, replenish, belt, idle, player }

    Unit pilot(ItemTurretBuild gun) {
        var p = Player.create();
        p.team(gun.team);
        var unit = (Unit)gun.unit();
        p.unit(unit);
        check(gun.isControlled(), "player control");
        return unit;
    }

    // Test two walls with the live WP and again without any processors.
    void trial(int distance, int titanium, String script, Control control) {
        Time.clear();
        Groups.clear();
        Mathf.rand.setSeed(42L);
        state.tick = 0;
        state.teams = new Teams();
        world.beginMapLoad();
        world.resize(300, 120).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        state.rules.unitCap = 300;
        state.rules.canGameOver = false;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1;

        var attack = launcher(26, 60, red, content.item("dp-crystal-thorium"), 13);
        var guard = launcher(26 + distance, 69, blue, Items.titanium, titanium);
        world.tile(26 + distance / 2, 60).setBlock(Blocks.thoriumWallLarge, blue);
        world.tile(26 + distance, 60).setBlock(Blocks.thoriumWallLarge, blue);
        var front = world.build(26 + distance / 2, 60);
        var target = world.build(26 + distance, 60);
        Unit attacker = null, defender = null;
        boolean refill = control == Control.replenish;
        boolean belted = control == Control.belt;
        if (belted) {
            int x = guard.tileX(), y = guard.tileY();
            for (int i = 3; i <= 10; i++) world.tile(x + i, y).setBlock(Blocks.titaniumConveyor, blue, 2);
            world.tile(x + 11, y).setBlock(Blocks.itemSource, blue);
            ((mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild)world.build(x + 11, y)).outputItem = Items.titanium;
        }
        if (control == Control.processor || refill || belted) {
            world.tile(3, 3).setBlock(Blocks.worldProcessor, Team.derelict);
            var wp = (LogicBuild)world.build(3, 3);
            wp.updateCode(script, false, null);
            wp.enabled = true;
        } else {
            attacker = pilot(attack);
            if (control == Control.player) defender = pilot(guard);
            check(!Groups.build.contains(b -> b instanceof LogicBuild), "unexpected processor");
        }

        Unit missile = null, interceptor = null;
        int shot = 0, counterShot = 0, end = 0;
        boolean absorbed = false;
        for (int t = 1; t <= 1000; t++) {
            if (attacker != null) {
                attacker.aimX = target.x;
                attacker.aimY = target.y;
                attacker.isShooting = shot == 0;
            } else if (shot == 0) {
                attack.control(LAccess.shoot, target.x / tilesize, target.y / tilesize, 1, 0);
            }
            if (defender != null && missile != null && missile.isAdded() && guard.within(missile, guard.range())) {
                defender.aimX = missile.x;
                defender.aimY = missile.y;
                defender.isShooting = guard.totalShots == 0;
            }
            attack.liquids.set(Liquids.oil, 100);
            guard.liquids.set(Liquids.oil, 100);
            logicVars.update();
            state.tick += Time.delta;
            tick();
            if (shot == 0 && attack.totalShots == 1) shot = t;
            if (missile == null) missile = Groups.unit.find(u -> u.type == type("peregrine-missile-requiem"));
            if (interceptor == null && guard.totalShots > 0) {
                interceptor = Groups.unit.find(u -> u.type == type("peregrine-missile-counterpoint"));
                if (interceptor != null) counterShot = t;
            }
            // One second after firing from minimum stock, restore a complete interceptor.
            if (refill && counterShot > 0 && t == counterShot + 60) feed(guard, Items.titanium, 13);
            if (end == 0 && missile != null && !missile.isAdded()) {
                end = t;
                // The two missiles can move several tiles between samples. Check the arc itself.
                if (interceptor != null && interceptor.isAdded()) {
                    for (var ability : interceptor.abilities) {
                        if (ability instanceof ShieldArcAbility arc && arc.data < arc.max) absorbed = true;
                    }
                }
            }
        }
        int flight = end - shot;
        String label = control + " " + distance + " tiles, titanium=" + titanium + ", launch=" + shot +
            ", response=" + counterShot + ", flight=" + flight + ", shield=" + absorbed +
            ", targetHP=" + Math.max(0, target.health);
        check(shot > 0 && attack.totalShots == 1 && attack.totalAmmo == 0 && end > shot, label + " launch");
        check(front.isValid() && front.health == front.maxHealth, label + " front wall");
        boolean expectShot = titanium > 0 && control != Control.idle;
        if (expectShot) {
            check(guard.totalShots == 1 && guard.totalAmmo == (belted ? 25 : titanium - 13 + (refill ? 13 : 0)) &&
                counterShot > shot && counterShot < end, label + " interceptor launch");
        } else {
            check(guard.totalShots == 0, label + " unexpected interceptor");
        }
        // With less than a full round left, v160.8 stops updating the launcher's unit aim.
        // At long range the last interceptor can miss. Observe both outcomes explicitly.
        boolean lastShotAtRange = control == Control.processor && titanium >= 13 && distance > 180;
        if (expectShot && (!lastShotAtRange || absorbed)) {
            check(absorbed && flight < 470, label + " intercept");
            check(target.isValid() && target.health == target.maxHealth, label + " protected target");
        } else {
            check(!absorbed && !target.isValid() && flight > 150 && flight <= 472, label + " airburst");
        }
        System.out.println((lastShotAtRange ? "OBSERVE " : "PASS ") + label +
            (absorbed ? " intercepted" : expectShot ? " last shot missed" : " airburst"));
    }
}

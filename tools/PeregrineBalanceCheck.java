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
        check(gun != stock && gun.ammoTypes.size == 3 && gun.ammoPerShot == 25, "independent launcher");
        var laser = type("peregrine-missile-photolysis").weapons.find(w -> w.bullet.status == content.statusEffect("dp-wither"));
        check(laser != null && laser.bullet.statusDuration == 600, "photolysis laser");
        for (var ammo : gun.ammoTypes) {
            int seconds = switch (ammo.key.name) {
                case "titanium" -> 20;
                case "dp-crystal-thorium" -> 400;
                case "dp-einsteinium" -> 250;
                default -> throw new AssertionError(ammo.key);
            };
            check(gun.reload / ammo.value.reloadMultiplier == seconds * 60 && ammo.value.ammoMultiplier == 2,
                ammo.key + " reload or cost");
        }
        String script = new Fi("scripts/scathe-antimissile-wp.mlog").readString("UTF-8");
        for (int distance : new int[]{80, 120, 180, 220, 225}) {
            trial(distance, 0, script, Control.processor);
            trial(distance, 13, script, Control.processor);
            trial(distance, 25, script, Control.processor);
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
        observeReload();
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
        check(entered && crossed && gun.totalShots == 1 && gun.totalAmmo == 1, label + " last shot");
        if (playerControl) check(refreshed && turned, label + " manual tracking");
        System.out.println((playerControl ? "PASS " : "OBSERVE ") + label);
    }

    // Diagnostic only. An engine that isolates reload by ammo type should not fail this check.
    void observeReload() {
        emptyRange();
        var gun = launcher(24, 40, red, Items.titanium, 13);
        gun.reloadCounter = 0;
        for (int i = 0; i < 1200; i++) step(gun);
        float before = gun.reloadCounter;
        var item = content.item("dp-crystal-thorium");
        for (int i = 0; i < 13 && gun.acceptItem(gun, item); i++) gun.handleItem(gun, item);
        System.out.println("OBSERVE titanium to crystal-thorium reload=" + before + " -> " + gun.reloadCounter +
            " ammo=" + gun.totalAmmo);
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

    enum Control { processor, idle, player }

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
        if (control == Control.processor) {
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
        check(shot > 0 && attack.totalShots == 1 && attack.totalAmmo == 1 && end > shot, label + " launch");
        check(front.isValid() && front.health == front.maxHealth, label + " front wall");
        boolean expectShot = titanium > 0 && control != Control.idle;
        if (expectShot) {
            check(guard.totalShots == 1 && guard.totalAmmo == titanium * 2 - 25 &&
                counterShot > shot && counterShot < end, label + " interceptor launch");
        } else {
            check(guard.totalShots == 0, label + " unexpected interceptor");
        }
        // With only one point left, v160.8 stops updating the launcher's unit aim.
        // At long range the last interceptor can miss. Observe both outcomes explicitly.
        boolean lastShotAtRange = titanium == 13 && distance > 180;
        if (expectShot && (!lastShotAtRange || absorbed)) {
            check(absorbed && flight < 470, label + " intercept");
            check(target.isValid() && target.health == target.maxHealth, label + " protected target");
        } else {
            check(!absorbed && !target.isValid() && flight >= 470 && flight <= 472, label + " airburst");
        }
        System.out.println((lastShotAtRange ? "OBSERVE " : "PASS ") + label +
            (absorbed ? " intercepted" : expectShot ? " last shot missed" : " airburst"));
    }
}

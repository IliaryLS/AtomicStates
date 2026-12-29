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
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.logic.LAccess;
import mindustry.type.Item;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.production.GenericCrafter;

import static mindustry.Vars.*;

/** JDK 17 / v160.8. Compile alongside GlintGameplay.java. Run from the project root. */
public class PeregrineBalanceCheck extends GlintGameplay {
    record Magazine(String name, String raw, int drySeconds, int wetSeconds) {
        Item rawItem() { return content.item(raw); }
        Item item() { return content.item("dp-" + name + "-magazine"); }
        int ticks(boolean water) { return (water ? wetSeconds : drySeconds) * 60; }
    }

    static final Magazine counterpoint = new Magazine("counterpoint", "titanium", 20, 8);
    static final Magazine requiem = new Magazine("requiem", "dp-crystal-thorium", 400, 160);
    static final Magazine photolysis = new Magazine("photolysis", "dp-einsteinium", 250, 100);
    static final Magazine[] magazines = {counterpoint, requiem, photolysis};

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
        check(gun != stock && gun.ammoTypes.size == magazines.length &&
            gun.ammoPerShot == 25 && gun.maxAmmo == 50, "independent launcher");
        var laser = type("peregrine-missile-photolysis").weapons.find(w -> w.bullet.status == content.statusEffect("dp-wither"));
        check(laser != null && laser.bullet.statusDuration == 600, "photolysis laser");
        for (var mag : magazines) {
            var ammo = gun.ammoTypes.get(mag.item());
            check(ammo != null && gun.reload / ammo.reloadMultiplier == mag.ticks(false) &&
                ammo.ammoMultiplier == 50, mag.name + " reload or cost");
            for (var next : magazines) if (next != mag) {
                magazineCycle(mag, next, false);
                magazineCycle(mag, next, true);
            }
        }
        String script = new Fi("scripts/scathe-antimissile-wp.mlog").readString("UTF-8");
        for (int distance : new int[]{80, 120, 180, 220, 225}) {
            trial(distance, 0, script, Control.processor);
            trial(distance, 1, script, Control.processor);
            trial(distance, 2, script, Control.processor);
            trial(distance, 1, script, Control.processorLine);
            if (distance > 180) trial(distance, 1, script, Control.processorResupply);
        }
        for (int distance : new int[]{80, 120, 180, 220, 225}) {
            trial(distance, 2, null, Control.idle);
            trial(distance, 2, null, Control.player);
        }
        for (int distance : new int[]{5, 45, 80, 120, 180, 220, 250}) {
            photolysis(distance, false, false);
        }
        photolysis(180, false, true);
        photolysis(180, true, false);
        photolysis(180, true, true);
        for (boolean player : new boolean[]{true, false}) counterpoint(player);
        supplyCheck();
    }

    // Exercise GenericCrafter output through a real conveyor. Only the power supply is simulated.
    static void runPacker(Building packer, Building belt, int ticks, float power) {
        for (int i = 0; i < ticks; i++) {
            Time.time++;
            state.updateId++;
            packer.power.status = power;
            packer.update();
            belt.update();
        }
    }

    static void supplyCheck() {
        arena();
        world.tile(10, 10).setBlock(Blocks.coreShard, blue);
        for (int i = 0; i < magazines.length; i++) {
            int y = 20 + i * 10;
            var raw = magazines[i].rawItem();
            var mag = magazines[i].item();
            var press = (GenericCrafter)content.block("dp-" + magazines[i].name + "-packer");
            check(press.size == 2 && press.craftTime == 240 && press.consPower.usage == 1, "packer stats " + press);
            world.tile(20, y).setBlock(press, blue);
            world.tile(22, y).setBlock(Blocks.titaniumConveyor, blue, 0);
            world.tile(24, y).setBlock(content.block("dp-peregrine"), blue);
            var maker = world.build(20, y);
            var belt = world.build(22, y);
            var gun = (ItemTurretBuild)world.build(24, y);
            for (var input : magazines) {
                var item = input.rawItem();
                check(maker.acceptItem(maker, item) == (item == raw), "wrong recipe " + press + " " + item);
            }
            check(maker.acceptStack(raw, 100, null) == 25, "input capacity " + press);
            maker.handleStack(raw, 24, null);
            runPacker(maker, belt, 300, 1);
            maker.handleItem(maker, raw);
            runPacker(maker, belt, 300, 0);
            check(maker.items.get(raw) == 25 && maker.progress() == 0 && gun.totalAmmo == 0, "free ammo " + press);
            runPacker(maker, belt, 239, 1);
            check(maker.items.get(raw) == 25, "early craft " + press);
            runPacker(maker, belt, 2, 1);  // 1/240 accumulates with float rounding.
            check(maker.items.get(raw) == 0, "no craft " + press);
            runPacker(maker, belt, 30, 1);
            check(maker.items.total() == 0 && gun.totalAmmo == 50 && gun.getAmmoContent() == mag,
                "delivery " + press + " stock " + gun.totalAmmo);
            gun.useAmmo();
            maker.handleStack(raw, 25, null);
            runPacker(maker, belt, 300, 1);
            check(gun.totalAmmo == 25 && belt.items.get(mag) == 1, "magazine not held " + press);
            gun.useAmmo();
            runPacker(maker, belt, 30, 1);
            check(gun.totalAmmo == 50 && belt.items.empty(), "refill after last shot " + press);
            if (i == 1) gun.useAmmo();
            maker.handleStack(raw, 25, null);
            runPacker(maker, belt, 120, 1);
            System.out.println("PASS " + press + " ingredients, power, delivery, retention and refill");
        }
        var save = Core.settings.getDataDirectory().child("magazines.msav");
        SaveIO.write(save);
        SaveIO.load(save);
        for (int i = 0; i < magazines.length; i++) {
            int y = 20 + i * 10;
            var gun = (ItemTurretBuild)world.build(24, y);
            var mag = magazines[i].item();
            var maker = world.build(20, y);
            check(gun.totalAmmo == (i == 1 ? 25 : 50) && gun.getAmmoContent() == mag,
                "lost ammo " + magazines[i].name);
            check(maker.items.get(magazines[i].rawItem()) == 25 && Math.abs(maker.progress() - 0.5f) < 0.01f,
                "lost packer state " + magazines[i].name);
        }
        System.out.println("PASS SaveIO retained all magazines, raw stock and assembly progress");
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
        step(gun, false);
    }

    void step(ItemTurretBuild gun, boolean water) {
        gun.liquids.set(Liquids.oil, 100);
        if (water) gun.liquids.set(Liquids.water, 100);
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
        var gun = launcher(24, 40, red, photolysis.item(), 1);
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
        var gun = launcher(24, 40, red, counterpoint.item(), 1);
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

    void reject(ItemTurretBuild gun, Item item) {
        check(item != null && !gun.acceptItem(gun, item) && gun.acceptStack(item, 100, null) == 0,
            "accepted " + item + " with " + gun.totalAmmo + " ammo points");
    }

    void loadMagazine(ItemTurretBuild gun, Item item) {
        check(gun.totalAmmo == 0 && gun.acceptItem(gun, item) && gun.acceptStack(item, 100, null) == 1,
            "must accept exactly one magazine " + item);
        gun.handleItem(gun, item);
        check(gun.totalAmmo == 50 && gun.getAmmoContent() == item, "wrong load " + item);
    }

    int fire(ItemTurretBuild gun, Unit player, Magazine mag, boolean water) {
        int before = gun.totalAmmo, time = 0;
        player.isShooting = true;
        while (gun.totalAmmo == before && time < mag.ticks(water) + 120) {
            step(gun, water);
            time++;
        }
        var missile = type("peregrine-missile-" + mag.name);
        check(gun.totalAmmo == before - 25 &&
            Groups.unit.contains(u -> u.type == missile && u.team == gun.team && u.within(gun, 32)),
            "missed launch or wrong missile " + mag.name);
        return time;
    }

    // Unlike the preloaded combat fixtures, this starts with a fresh, empty launcher.
    void magazineCycle(Magazine mag, Magazine next, boolean water) {
        emptyRange();
        var gun = placeLauncher(24, 40, red);
        var player = pilot(gun);
        player.aimX = gun.x + 100 * tilesize;
        player.aimY = gun.y;
        String label = mag.name + " -> " + next.name + " water=" + water;
        check(gun.reloadCounter == 0, label + " precharged at placement");
        for (var other : magazines) reject(gun, other.rawItem());
        loadMagazine(gun, mag.item());
        for (var other : magazines) reject(gun, other.item());
        int ready = 0;
        while (gun.reloadCounter < ((ItemTurret)gun.block).reload && ready <= mag.ticks(water)) {
            step(gun, water);
            ready++;
        }
        check(ready == mag.ticks(water), label + " preloading " + ready);
        for (var other : magazines) reject(gun, other.item());
        int warmup = fire(gun, player, mag, water);
        for (var other : magazines) reject(gun, other.item());
        int second = fire(gun, player, mag, water);
        check(gun.totalAmmo == 0 && gun.getAmmoContent() == null && gun.reloadCounter == 0 &&
            second == mag.ticks(water), label + " second shot " + second);
        player.isShooting = false;
        for (int i = 0; i < 1200; i++) step(gun, water);
        check(gun.reloadCounter == 0, label + " empty precharge " + gun.reloadCounter);
        loadMagazine(gun, next.item());
        int swapped = fire(gun, player, next, water);
        check(gun.totalAmmo == 25 && gun.totalShots == 3 && swapped == next.ticks(water),
            label + " swapped shot " + swapped);
        System.out.println("PASS " + label + " ready=" + ready + " warmup=" + warmup +
            " second=" + second + " swapped=" + swapped);
    }

    ItemTurretBuild placeLauncher(int x, int y, Team team) {
        world.tile(x, y).setBlock(content.block("dp-peregrine"), team);
        var gun = (ItemTurretBuild)world.build(x, y);
        gun.rotation = team == red ? 0 : 180;
        return gun;
    }

    ItemTurretBuild launcher(int x, int y, Team team, Item ammo, int rounds) {
        var gun = placeLauncher(x, y, team);
        gun.reloadCounter = ((ItemTurret)gun.block).reload;
        if (rounds > 0) loadMagazine(gun, ammo);
        if (rounds == 1) gun.useAmmo(); // Simulate the last round without putting a missile on the field.
        check(gun.totalAmmo == rounds * 25, "fixture ammo " + rounds);
        return gun;
    }

    enum Control { processor, processorResupply, processorLine, idle, player }

    Unit pilot(ItemTurretBuild gun) {
        var p = Player.create();
        p.team(gun.team);
        var unit = (Unit)gun.unit();
        p.unit(unit);
        check(gun.isControlled(), "player control");
        return unit;
    }

    // Test two walls with the live WP and again without any processors.
    void trial(int distance, int rounds, String script, Control control) {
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

        var attack = launcher(26, 60, red, requiem.item(), 1);
        var guard = launcher(26 + distance, 69, blue, counterpoint.item(), rounds);
        world.tile(26 + distance / 2, 60).setBlock(Blocks.thoriumWallLarge, blue);
        world.tile(26 + distance, 60).setBlock(Blocks.thoriumWallLarge, blue);
        var front = world.build(26 + distance / 2, 60);
        var target = world.build(26 + distance, 60);
        Unit attacker = null, defender = null;
        boolean resupply = control == Control.processorResupply || control == Control.processorLine;
        if (control == Control.processorLine) {
            // Leave just one round in the launcher and start the next magazine at tick zero.
            int x = guard.tileX(), y = guard.tileY();
            world.tile(x + 3, y).setBlock(Blocks.titaniumConveyor, blue, 2);
            world.tile(x + 4, y).setBlock(content.block("dp-counterpoint-packer"), blue);
            world.tile(x + 6, y).setBlock(Blocks.powerSource, blue);
            world.build(x + 4, y).handleStack(Items.titanium, 25, null);
        }
        if (control == Control.processor || resupply) {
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
        int shot = 0, counterShot = 0, end = 0, refilled = 0;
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
            // Restore the same ammo one second after launch, before the incoming missile reaches the wall.
            if (control == Control.processorResupply && counterShot > 0 && t == counterShot + 60) {
                loadMagazine(guard, counterpoint.item());
            }
            if (resupply && refilled == 0 && counterShot > 0 && guard.totalAmmo == 50) refilled = t;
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
        String label = control + " " + distance + " tiles, counterpoint=" + rounds + ", launch=" + shot +
            ", response=" + counterShot + ", flight=" + flight + ", shield=" + absorbed +
            ", targetHP=" + Math.max(0, target.health);
        if (resupply) {
            check(refilled >= counterShot, label + " missing resupply");
            label += ", refillDelay=" + (refilled - counterShot);
        }
        check(shot > 0 && attack.totalShots == 1 && attack.totalAmmo == 0 && end > shot, label + " launch");
        check(front.isValid() && front.health == front.maxHealth, label + " front wall");
        boolean expectShot = rounds > 0 && control != Control.idle;
        if (expectShot) {
            check(guard.totalShots == 1 && guard.totalAmmo == (rounds - 1) * 25 + (resupply ? 50 : 0) &&
                counterShot > shot && counterShot < end, label + " interceptor launch");
        } else {
            check(guard.totalShots == 0, label + " unexpected interceptor");
        }
        // With an empty magazine, v160.8 stops updating the launcher's logic aim.
        // At long range the last interceptor can miss. Observe both outcomes explicitly.
        boolean lastShotAtRange = rounds == 1 && !resupply && distance > 180;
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

import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.math.Angles;
import arc.util.Time;
import java.util.HashMap;
import java.util.HashSet;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.MinerAI;
import mindustry.ai.types.NoAI;
import mindustry.ai.types.RepairAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.entities.effect.MultiEffect;
import mindustry.entities.effect.ParticleEffect;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.mod.data.PatchAsset;
import mindustry.type.weapons.RepairBeamWeapon;
import mindustry.world.Block;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against Mindustry v160.8 server, run at repository root. */
public class PlantagoDroneCheck extends GlintGameplay {
    static final int life = 3595, fastLife = 1795;
    final HashMap<Integer, Integer> births = new HashMap<>(), owner = new HashMap<>();
    int peak;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-drones/" + System.nanoTime()));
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
                var test = new PlantagoDroneCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override void tick() {
        state.tick += Time.delta;
        super.tick();
    }

    void ticks(int count) {
        for (int i = 0; i < count; i++) tick();
    }

    // No world processor, core stock or external commands in any scenario.
    void fresh() {
        arena();
        state.tick = 0;
        state.rules.unitCapVariable = false;
        state.rules.unitBuildSpeedMultiplier = 1;
        world.tile(12, 12).setBlock(Blocks.coreShard, blue);
        check(!Groups.build.contains(b -> b.block == Blocks.worldProcessor), "unexpected world processor");
        births.clear();
        owner.clear();
        peak = 0;
    }

    void runChecks() {
        loadDefinitions();
        Events.on(UnitCreateEvent.class, e -> {
            if (!e.unit.type.name.equals("dp-bulbil")) return;
            check(e.spawner == null && e.spawnerUnit != null && e.spawnerUnit.type == type("lycoris") &&
                e.unit.team == e.spawnerUnit.team, "wrong spawn source or team");
            var parent = e.spawnerUnit;
            check(e.unit.within(parent.x + Angles.trnsx(parent.rotation, -27),
                parent.y + Angles.trnsy(parent.rotation, -27), 0.01f), "wrong launch point");
            check(e.unit instanceof TimedKillc timer && timer.time() == 0 && timer.lifetime() == e.unit.type.lifetime,
                "newborn lifetime");
            // The event precedes Unit.add(). Count the arriving child now to catch
            // overlap even if an older drone expires later in this same update.
            peak = Math.max(peak, 1 + live(parent.id));
            owner.put(e.unit.id, parent.id);
            births.merge(parent.id, 1, Integer::sum);
        });
        check(type("bulbil").lifetime == life, "standard lifetime");
        support("nelumbo");
        support("lycoris");
        selfRepair();
        repairPriority();
        repair();
        repairQueue();
        companions();
        unitLimit();
        harmlessExpiry();
        saveAndReload();
        boundary(1, 2);
        boundary(2, 4);
        doubleSpeedPatch();
    }

    void support(String name) {
        fresh();
        var emitter = type(name).spawn(blue, 72 * tilesize, 72 * tilesize);
        boolean t5 = name.equals("lycoris");
        int spawners = 0;
        for (var ability : emitter.abilities) {
            if (ability instanceof UnitSpawnAbility a) {
                check(a.unit == type("bulbil") && a.spawnTime == 1800, name + " spawn settings");
                spawners++;
            }
        }
        check(spawners == (t5 ? 1 : 0), name + " spawn ability count");
        check(!emitter.canMine() && !emitter.type.mineFloor && !emitter.type.mineWalls &&
            !emitter.type.commands.contains(UnitCommand.mineCommand) &&
            !(emitter.type.aiController.get() instanceof MinerAI), name + " still has mining controls");
        check(emitter.isImmune(content.statusEffect("dp-assimtherizing")) && emitter.isImmune(StatusEffects.corroded),
            name + " lost immunity");
        int x = 73;
        for (var ore : new Block[]{Blocks.oreCopper, Blocks.oreTitanium, Blocks.oreThorium,
                content.block("dp-ore-doralia")}) {
            var tile = world.tile(x++, 72);
            tile.setOverlay(ore);
            check(tile.drop() != null && !emitter.canMine(tile.drop()) && !emitter.validMine(tile, false),
                name + " can mine " + ore);
        }
        var air = UnitTypes.zenith.spawn(blue, 72 * tilesize, 81 * tilesize);
        var ground = UnitTypes.fortress.spawn(blue, 72 * tilesize, 63 * tilesize);
        for (var patient : new Unit[]{air, ground}) {
            patient.controller(new NoAI());
            patient.health = 100;
        }
        ticks(120);
        check(air.isFlying() && ground.isGrounded() && !emitter.mining() && !emitter.hasItem(),
            name + " idle support fixture");
        for (var patient : new Unit[]{air, ground}) {
            if (t5) {
                check(patient.health == 100 && patient.shield == 0, "unexpected direct repair/shield " + patient.type);
            } else {
                check(patient.health > 100 && patient.hasEffect(content.statusEffect("dp-nelumbo-overdrive")),
                    "lost overdrive/healing " + patient.type);
            }
        }
        int capacity = t5 ? 140 : 100;
        emitter.addItem(Items.titanium, capacity);
        ticks(30);
        check(emitter.itemCapacity() == capacity && emitter.stack.amount == capacity && emitter.item() == Items.titanium,
            name + " cannot carry manual cargo");
        System.out.println("PASS " + name + (t5 ? " no direct unit repair or shield recharge" : " air and ground support")
            + ", no mining, manual cargo " + capacity);
    }

    int buds() {
        return Groups.unit.count(u -> u.team == blue && !u.dead && u.type == type("bulbil"));
    }

    int live(int parentId) {
        return Groups.unit.count(u -> !u.dead && u.type == type("bulbil") &&
            owner.getOrDefault(u.id, -1) == parentId);
    }

    Unit firstBud() {
        var bud = Groups.unit.find(u -> u.type == type("bulbil") && u.team == blue && !u.dead);
        check(bud != null && bud.type.useUnitCap && bud.type.defaultCommand == UnitCommand.repairCommand &&
            bud.type.commands.contains(UnitCommand.repairCommand) && bud.type.canHeal && !bud.type.canAttack &&
            !bud.canMine() && bud.mounts.length == 1, "repair drone configuration");
        check(bud.controller() instanceof RepairAI && !bud.type.playerControllable &&
            !bud.type.logicControllable, "automatic repair AI " + bud.controller());
        check(bud.mounts[0].weapon instanceof RepairBeamWeapon beam && beam.targetUnits && beam.targetBuildings
            && beam.repairSpeed == 3.85f, "automatic repair beam");
        check(bud instanceof TimedKillc && !bud.type.createWreck && !bud.type.createScorch &&
            bud.type.crashDamageMultiplier == 0 && bud.type.deathShake == 0 && bud.type.deathSoundVolume == 0 &&
            !bud.mounts[0].weapon.shootOnDeath, "destructive expiry");
        check(bud.type.deathExplosionEffect instanceof MultiEffect burst && burst.effects.length == 2 &&
            burst.effects[0] instanceof ParticleEffect petals && burst.effects[1] instanceof ParticleEffect curls &&
            petals.region.equals("dp-plantago-petal") && curls.region.equals("dp-plantago-petal-curled") &&
            petals.particles == 4 && curls.particles == 2 && petals.spin * curls.spin < 0 &&
            !petals.randLength && !curls.randLength && petals.lifetime <= 45 && curls.lifetime <= 45,
            "unexpected drone retirement effect");
        return bud;
    }

    void selfRepair() {
        fresh();
        // No carrier or allied units in this fixture, so only the drone's own regeneration can heal it.
        var bud = type("bulbil").spawn(blue, 80 * tilesize, 80 * tilesize);
        check(bud.maxHealth == 150 && bud.armor == 0, "Bulbil durability");
        bud.damage(12);
        float before = bud.health;
        for (int i = 1; i <= 60; i++) {
            tick();
            check(Math.abs(bud.health - before - 0.08f * i) < 0.001f, "Bulbil regen at tick " + i);
        }
        float rate = bud.health - before;
        ticks(100);
        check(bud.health == bud.maxHealth && bud.shield == 0 && Groups.unit.size() == 1,
            "Bulbil isolated recovery");
        System.out.printf("PASS isolated Bulbil recovers %.2f HP/s to full%n", rate);
    }

    void repairPriority() {
        fresh();
        var bud = type("bulbil").spawn(blue, 80 * tilesize, 80 * tilesize);
        var ally = UnitTypes.zenith.spawn(blue, 87 * tilesize, 80 * tilesize);
        ally.controller(new NoAI());
        ally.health -= 300;
        world.tile(80, 83).setBlock(Blocks.titaniumWallLarge, blue);
        var wall = world.build(80, 83);
        wall.damage(200);
        float initial = wall.health;
        ticks(60);
        check(bud.mounts[0].target == ally && ally.health > ally.maxHealth - 300 && wall.health == initial,
            "expected unit before nearer building " + ally.health + "/" + wall.health);
        ticks(240);
        check(!ally.damaged() && !wall.damaged(), "repair beam did not switch back to building");
        var ground = UnitTypes.fortress.spawn(blue, bud.x + 5 * tilesize, bud.y);
        ground.controller(new NoAI());
        ground.health -= 200;
        ticks(120);
        check(!ground.damaged(), "did not heal ground unit without a damaged building");
        System.out.println("PASS repair beam prioritizes air unit over closer wall and repairs ground unit alone");
    }

    void repair() {
        fresh();
        type("lycoris").spawn(blue, 30 * tilesize, 80 * tilesize);
        world.tile(118, 80).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(114, 83).setBlock(Blocks.titaniumWallLarge, red);
        var ally = world.build(118, 80);
        var enemy = world.build(114, 83);
        // Leave enough missing health for beam warmup and a full second at 231 HP/s.
        ally.damage(600);
        enemy.damage(180);
        var hostile = UnitTypes.mono.spawn(red, 114 * tilesize, 78 * tilesize);
        hostile.controller(new NoAI());
        hostile.health -= 20;
        float initial = ally.health, enemyHealth = enemy.health, unitHealth = hostile.health;
        ticks(1799);
        check(buds() == 0, "premature spawn");
        tick();
        var bud = firstBud();
        check(buds() == 1, "first repair drone");
        check(ally.health == initial && bud.dst(ally) > 60 * tilesize, "fixture already healed or in range");
        // The mother is far outside repair range. Do not replace the child's
        // controller, aim it, set a target, or issue a command after birth.
        float start = 0;
        int measuring = -1, finished = -1;
        boolean approached = false;
        for (int i = 0; i < 1400; i++) {
            tick();
            check(enemy.health == enemyHealth && hostile.health == unitHealth && Groups.bullet.size() == 0,
                "enemy healed, damaged, or bullet fired");
            check(bud.mounts[0].target == null || bud.mounts[0].target == ally, "wrong repair target");
            if (ally.health > initial && !approached) {
                check(bud.within(ally, 14 * tilesize), "remote repair without approaching");
                approached = true;
                measuring = i + 60;
            }
            if (approached && i == measuring) {
                ally.damage(10);
                start = ally.health;
            }
            if (approached && i == measuring + 60) {
                float rate = ally.health - start;
                check(Math.abs(rate - 231) < 0.05f, "single-beam repair " + rate);
                System.out.printf("PASS automatic allied building repair %.2f HP/s%n", rate);
            }
            if (!ally.damaged() && finished < 0) finished = i;
            if (finished >= 0 && i >= finished + 180) break;
        }
        check(approached && start > 0 && finished >= measuring + 60 && finished + 180 < 1400 &&
            buds() == 1, "incomplete repair or unexpected companion");
        System.out.println("PASS single spawned drone crossed map, fully repaired ally, left enemies intact");
    }

    void repairQueue() {
        fresh();
        var parent = type("lycoris").spawn(blue, 78 * tilesize, 78 * tilesize);
        var drone = type("bulbil");
        // Both allies are inside the mother's field but too far apart for one
        // stationary beam. The enemy mender witnesses actual suppression pulses.
        world.tile(69, 78).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(93, 78).setBlock(Blocks.titaniumWallLarge, blue);
        // Place it 20 tiles away, beyond the old 18-tile field.
        world.tile(78, 98).setBlock(Blocks.mender, red);
        var first = world.build(69, 78);
        var second = world.build(93, 78);
        var witness = world.build(78, 98);
        first.damage(155);
        second.damage(155);
        float startA = first.health, startB = second.health;
        // Keep the queue nonempty even at the higher repair rate.
        var queue = new Building[24];
        for (int i = 0; i < queue.length; i++) {
            var tile = world.tile(112 + i % 6 * 5, 66 + i / 6 * 8);
            tile.setBlock(Blocks.thoriumWallLarge, blue);
            queue[i] = tile.build;
            queue[i].damage(2400);
        }

        // Observe every spawned ID across four release intervals, without
        // issuing orders or assigning repair targets.
        var seen = new HashSet<Integer>();
        Unit lead = null;
        int doneA = -1, doneB = -1;
        for (int t = 1; t <= 7500; t++) {
            tick();
            int alive = 0;
            for (var u : Groups.unit) {
                if (u.type != drone) continue;
                seen.add(u.id);
                check(u.team == blue && u.flag == 0 && !u.dead, "unexpected team, flag or drone death");
                if (lead == null) lead = u;
                alive++;
            }
            // The birth update counts as the first tick of the drone's life.
            int expired = Math.max(0, (t - life + 1) / 1800);
            check(alive == t / 1800 - expired && seen.size() == t / 1800 && peak <= 2,
                "spawn cadence or replacement at " + t);
            if (doneB >= 0) continue;
            check(parent.within(first, 20.5f * tilesize) && parent.within(second, 20.5f * tilesize) &&
                !first.isHealSuppressed() && !second.isHealSuppressed(), "ally outside field or suppressed");
            if (first.health == startA && second.health == startB) continue;
            check(alive == 1 && lead != null && lead.isAdded() && witness.isHealSuppressed(),
                "expected one drone repairing during active suppression at " + t + " drones=" +
                    alive + " suppressed=" + witness.isHealSuppressed());
            if (first.damaged()) {
                check(second.health == startB && lead.mounts[0].target == first, "did not finish nearest wall first");
            } else {
                if (doneA < 0) doneA = t;
                if (second.health > startB && second.damaged()) {
                    check(lead.mounts[0].target == second, "no automatic retarget");
                }
                if (!second.damaged()) doneB = t;
            }
        }
        int pending = 0;
        for (var b : queue) if (b.damaged()) pending++;
        check(doneA > 0 && doneB > doneA && doneB < 3600 && pending > 0 && pending < queue.length,
            "repair queue stalled or exhausted " + doneA + "/" + doneB + " pending=" + pending);
        System.out.printf("PASS one drone repaired allies under suppression at ticks %d/%d, " +
            "%d drones in 7500 ticks, %d walls pending%n", doneA, doneB, seen.size(), pending);
    }

    void companions() {
        fresh();
        var a = type("lycoris").spawn(blue, 50 * tilesize, 55 * tilesize);
        a.flag = 123;
        ticks(450);
        var b = type("lycoris").spawn(blue, 110 * tilesize, 65 * tilesize);
        b.flag = -4_100_000_001_500d; // Legacy saves may still have a processor-assigned flag.
        ticks(1349);
        check(buds() == 0, "premature spawn");
        tick();
        check(buds() == 1 && births.getOrDefault(a.id, 0) == 1, "first mother");
        ticks(449);
        check(buds() == 1, "shared timer");
        tick();
        check(buds() == 2 && births.getOrDefault(b.id, 0) == 1, "second mother");
        ticks(3600);
        int aId = a.id;
        check(buds() == 4 && births.get(aId) == 3 && births.get(b.id) == 3 &&
            live(aId) == 2 && live(b.id) == 2 && peak == 2, "per-mother limit");
        check(a.flag == 123 && b.flag == -4_100_000_001_500d &&
            !Groups.unit.contains(u -> u.type == type("bulbil") && u.flag != 0), "changed or inherited flag");
        a.kill();
        ticks(1800);
        check(live(aId) == 1 && live(b.id) == 2 && births.get(b.id) == 4, "mother death affected other drones");
        ticks(1350);
        check(live(aId) == 0 && live(b.id) == 2 && peak == 2, "orphan lifetime");
        System.out.println("PASS two independent mothers, peak two each, flags preserved, orphans age out");
    }

    void unitLimit() {
        fresh();
        state.rules.unitCap = 2;
        state.rules.unitBuildSpeedMultiplier = 2;
        type("lycoris").spawn(blue, 50 * tilesize, 55 * tilesize);
        type("lycoris").spawn(blue, 110 * tilesize, 65 * tilesize);
        ticks(899);
        check(buds() == 0, "early spawn at double build speed");
        tick();
        check(buds() == 2, "double build speed");
        ticks(2100);
        check(buds() == 2 && blue.data().countType(type("bulbil")) == 2, "shared unit cap bypass");
        state.rules.unitCap = 3;
        tick();
        check(buds() == 3, "two ready mothers competed for a single free slot");
        firstBud().kill();
        ticks(120);
        check(buds() == 3 && blue.data().countType(type("bulbil")) == 3, "replacement of lost drone");
        state.rules.unitCap = 10;
        ticks(60);
        check(buds() == 3, "accumulated a backlog while capped");
        System.out.println("PASS 2x build speed, shared team cap, last slot, losses and no spawn backlog");
    }

    void saveAndReload() {
        fresh();
        type("lycoris").spawn(blue, 80 * tilesize, 80 * tilesize);
        ticks(2700);
        check(buds() == 1, "missing pre-save drone");
        float age = ((TimedKillc)firstBud()).time();
        check(age == 901, "pre-save age " + age);
        var copy = Core.settings.getDataDirectory().child("drones.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        var restored = Groups.unit.find(u -> u.type == type("lycoris"));
        check(restored != null && buds() == 1, "units lost on reload");
        var drone = firstBud();
        var timer = (TimedKillc)drone;
        check(timer.time() == age && timer.lifetime() == life, "lost age or lifetime on load");
        world.tile(105, 80).setBlock(Blocks.titaniumWallLarge, blue);
        var damaged = world.build(105, 80);
        damaged.damage(250);
        // UnitSpawnAbility.timer is separate from Ability.data in v160.8.
        // Saving midway through a cycle preserves the drone but resets that timer.
        ticks(1799);
        check(buds() == 1 && drone.isAdded(), "premature post-load spawn");
        check(!damaged.damaged(), "saved drone did not resume autonomous repairs");
        tick();
        check(buds() == 2, "missing post-load spawn");
        restored.kill();
        damaged.damage(250);
        ticks(life - (int)age - 1800 - 1);
        check(buds() == 2 && drone.isAdded() && timer.time() == life - 1 && !damaged.damaged(),
            "lost repairs or aged incorrectly after mother death");
        tick();
        check(!drone.isAdded() && buds() == 1, "saved drone missed expiry");
        var last = (TimedKillc)firstBud();
        ticks(life - (int)last.time() - 1);
        check(buds() == 1 && last.time() == life - 1, "younger orphan expired early");
        tick();
        check(buds() == 0, "orphan did not expire");
        System.out.println("PASS SaveIO preserved 901 ticks of life, restarted production, orphans repaired then expired");
    }

    void harmlessExpiry() {
        fresh();
        check(state.rules.damageExplosions && state.rules.unitCrashDamage(blue) > 0, "disabled crash damage");
        type("lycoris").spawn(blue, 80 * tilesize, 80 * tilesize);
        ticks(1800);
        var drone = firstBud();
        ticks(life - 2);
        check(((TimedKillc)drone).time() == life - 1 && buds() == 2, "early expiry");
        var tile = world.tileWorld(drone.x, drone.y);
        tile.setBlock(Blocks.copperWall, red);
        var wall = tile.build;
        var air = UnitTypes.mono.spawn(red, drone.x, drone.y);
        // Keep the ground witness on an adjacent open tile, out of the wall.
        float dx = drone.x >= wall.x ? tilesize : -tilesize;
        var ground = UnitTypes.dagger.spawn(red, wall.x + dx, drone.y);
        air.controller(new NoAI());
        ground.controller(new NoAI());
        tick();
        check(!drone.isAdded() && buds() == 1 && blue.data().countType(type("bulbil")) == 1,
            "wreck or delayed unit cap release");
        for (int i = 0; i < 60; i++) {
            check(air.isAdded() && ground.isAdded() && wall.isValid() &&
                !air.damaged() && !ground.damaged() && !wall.damaged() && Groups.bullet.size() == 0,
                "expiry tick " + i + " air=" + air.health + " ground=" + ground.health +
                    " wall=" + wall.health + " bullets=" + Groups.bullet.size());
            tick();
        }
        check(buds() == 2 && peak == 2, "replacement overlap");
        System.out.println("PASS expiry with crash damage enabled, no damage to nearby air, ground or building");
    }

    void boundary(int speed, int limit) {
        int period = 1800 / speed;
        for (boolean reorder : new boolean[]{false, true}) {
            fresh();
            state.rules.unitBuildSpeedMultiplier = speed;
            var earlier = UnitTypes.mono.spawn(blue, 24 * tilesize, 24 * tilesize);
            earlier.controller(new NoAI());
            var parent = type("lycoris").spawn(blue, 80 * tilesize, 80 * tilesize);
            ticks(period - 1);
            // A short frame on birth and a 4-tick frame exactly at replacement
            // reveal overlaps hidden by a fixed 1-tick simulation.
            Time.delta = 0.5f;
            tick();
            check(buds() == 0, "early birth");
            tick();
            Time.delta = 1;
            var first = firstBud();
            check(((TimedKillc)first).time() == 0.5f, "fractional birth age");
            if (reorder) {
                // Removing the first unit swaps the newest child ahead of its parent.
                earlier.remove();
                check(Groups.unit.first() == first, "unit order did not change");
            }
            ticks(period * limit - 4);
            check(!first.isAdded() && buds() == limit - 1, "no margin before replacement");
            Time.delta = 4;
            tick();
            Time.delta = 1;
            check(peak == limit && live(parent.id) == limit && births.get(parent.id) == limit + 1,
                "replacement overlap or wrong rate " + speed + "x peak=" + peak);
        }
        System.out.printf("PASS %dx lifetime %.0f peak %d, variable delta and both entity orders%n",
            speed, type("bulbil").lifetime, limit);
    }

    void doubleSpeedPatch() {
        // Apply a real content patch in memory, without replacing the unit JSON.
        fresh();
        var patch = new PatchAsset("""
            {"name":"Bulbil 2x test","unit":{"dp-bulbil":{"lifetime":%d}}}
            """.formatted(fastLife));
        state.data.reloadPatches(state.data.getPatches().copy().add(patch));
        check(!patch.error && patch.warnings.isEmpty() && type("bulbil").lifetime == fastLife,
            "failed 2x map patch " + patch.warnings);
        boundary(2, 2);

        fresh();
        state.rules.unitCap = 1;
        state.rules.unitBuildSpeedMultiplier = 2;
        var parent = type("lycoris").spawn(blue, 80 * tilesize, 80 * tilesize);
        ticks(900 + fastLife - 2);
        check(buds() == 1 && births.get(parent.id) == 1, "2x map ignored cap");
        tick();
        check(buds() == 0, "2x map missed expiry");
        tick();
        check(buds() == 1 && births.get(parent.id) == 2 && peak == 1, "2x map missed free slot");
        System.out.println("PASS 2x cap one, replacement on the first update after expiry");
    }
}

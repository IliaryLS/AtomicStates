import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.math.Angles;
import java.util.HashMap;
import java.util.HashSet;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.MinerAI;
import mindustry.ai.types.NoAI;
import mindustry.ai.types.RepairAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.world.Block;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against Mindustry v160.8 server, run at repository root. */
public class PlantagoDroneCheck extends GlintGameplay {
    final HashMap<Integer, Integer> births = new HashMap<>();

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
        state.tick++;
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
            births.merge(parent.id, 1, Integer::sum);
        });
        support("nelumbo");
        support("lycoris");
        repair();
        repairQueue();
        companions();
        unitLimit();
        saveAndReload();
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
                check(patient.health == 235 && patient.shield == 60, "lost repair/shield " + patient.type);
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
        System.out.println("PASS " + name + " air and ground support, no mining, manual cargo " + capacity);
    }

    int buds() {
        return Groups.unit.count(u -> u.team == blue && !u.dead && u.type == type("bulbil"));
    }

    Unit firstBud() {
        var bud = Groups.unit.find(u -> u.type == type("bulbil") && u.team == blue && !u.dead);
        check(bud != null && bud.type.useUnitCap && bud.type.defaultCommand == UnitCommand.repairCommand &&
            bud.type.commands.contains(UnitCommand.repairCommand) && bud.type.canHeal && !bud.type.canAttack &&
            !bud.canMine() && bud.mounts.length == 1, "repair drone configuration");
        check(bud.controller() instanceof RepairAI && !bud.type.playerControllable &&
            !bud.type.logicControllable, "automatic repair AI " + bud.controller());
        return bud;
    }

    void repair() {
        fresh();
        type("lycoris").spawn(blue, 30 * tilesize, 80 * tilesize);
        world.tile(118, 80).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(114, 83).setBlock(Blocks.titaniumWallLarge, red);
        var ally = world.build(118, 80);
        var enemy = world.build(114, 83);
        ally.damage(180);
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
                check(Math.abs(rate - 27) < 0.05f, "single-beam repair " + rate);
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
        world.tile(78, 88).setBlock(Blocks.mender, red);
        var first = world.build(69, 78);
        var second = world.build(93, 78);
        var witness = world.build(78, 88);
        first.damage(155);
        second.damage(155);
        float startA = first.health, startB = second.health;
        var queue = new Building[24];
        for (int i = 0; i < queue.length; i++) {
            var tile = world.tile(112 + i % 6 * 5, 66 + i / 6 * 8);
            tile.setBlock(Blocks.titaniumWallLarge, blue);
            queue[i] = tile.build;
            queue[i].damage(650);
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
            check(alive == t / 1800 && seen.size() == alive, "spawn cadence or replacement at " + t);
            if (doneB >= 0) continue;
            check(parent.within(first, 18 * tilesize) && parent.within(second, 18 * tilesize) &&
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
        check(buds() == 6 && births.get(a.id) == 3 && births.get(b.id) == 3, "per-mother limit");
        check(a.flag == 123 && b.flag == -4_100_000_001_500d &&
            !Groups.unit.contains(u -> u.type == type("bulbil") && u.flag != 0), "changed or inherited flag");
        a.kill();
        ticks(1800);
        check(buds() == 7 && births.get(b.id) == 4, "orphan cleanup or surviving mother stalled");
        System.out.println("PASS two independent mothers, flags preserved, no orphan cleanup or two-drone limit");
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
        var copy = Core.settings.getDataDirectory().child("drones.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        var restored = Groups.unit.find(u -> u.type == type("lycoris"));
        check(restored != null && buds() == 1, "units lost on reload");
        var drone = firstBud();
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
        ticks(1900);
        check(buds() == 2 && drone.isAdded() && !damaged.damaged(), "repair after mother death");
        System.out.println("PASS SaveIO preserved drones, restarted 1800-tick timer, repairs after mother death");
    }
}

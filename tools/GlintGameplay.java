import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.ai.UnitStance;
import mindustry.ai.types.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.Units;
import mindustry.entities.abilities.MoveEffectAbility;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.entities.bullet.*;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.RegionPart;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.input.InputHandler;
import mindustry.mod.data.*;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;

import static mindustry.Vars.*;

/** Compile with the v160 server JAR and run from the repository root. No map or live server required. */
public class GlintGameplay extends Logic {
    static final Team blue = Team.sharded, red = Team.crux;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/glint-test/" + System.nanoTime()));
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
                var test = new GlintGameplay();
                logic = test;
                netServer = new NetServer();
                if (args.length == 1 && args[0].equals("--compare-patrol")) test.comparePatrol();
                else test.checkLine();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void loadDefinitions() {
        var assets = new Seq<DataAsset>();
        for (var type : ContentAsset.loadableContent) {
            String folder = switch (type) {
                case status -> "statuses";
                case weather -> "weather";
                default -> type.name() + "s";
            };
            for (var f : new Fi("assets/content/" + folder).list(".json")) {
                assets.add(new ContentAsset(f.name(), type, f.readString("UTF-8")));
            }
        }
        for (var f : new Fi("assets/patches").list(".json")) {
            var patch = new PatchAsset(f.readString("UTF-8"));
            patch.setPath(f.name());
            assets.add(patch);
        }
        state.data.load(assets);
        for (var a : state.data.getContent()) {
            check(!a.errored && a.warnings.isEmpty(), a.name + " " + a.warnings);
        }
        for (var p : state.data.getPatches()) {
            check(!p.error && p.warnings.isEmpty(), p.name + " " + p.warnings);
        }
    }

    static void arena() {
        Time.clear();
        Groups.clear();
        arc.math.Mathf.rand.setSeed(42L);
        state.teams = new Teams();
        world.beginMapLoad();
        world.resize(160, 160).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        state.rules.unitCap = 300;
        state.rules.canGameOver = false;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1f;
    }

    void tick() {
        Time.update();
        state.teams.updateTeamStats();
        updateEntities();
        state.teams.updateTeamStats();
    }

    static UnitType type(String name) {
        var unit = content.unit("dp-" + name);
        check(unit != null, name);
        return unit;
    }

    static void reconstruct(int x, Block block, UnitType from, UnitType to) {
        world.tile(x, 12).setBlock(block, blue, 0);
        var b = (ReconstructorBuild)world.build(x, 12);
        var payload = new UnitPayload(from.create(blue));
        check(b.acceptPayload(b, payload), block + " rejected " + from);
        b.handlePayload(b, payload);
        b.payVector.setZero();
        b.efficiency = 1;
        for (int i = 0; i <= ((Reconstructor)block).constructTime && payload.unit.type == from; i++) {
            b.updateTile();
        }
        check(payload.unit.type == to, "wrong output for " + from);
        System.out.println(block + " " + from + " -> " + to);
    }

    static void carrier() {
        world.tile(50, 50).setBlock(content.block("dp-unlimited-assembler"), blue, 0);
        var assembler = (UnitAssemblerBuild)world.build(50, 50);
        var plan = assembler.plan();
        var jet = type("equinox");
        var onboard = type("frontier-equinox");
        check(jet.health == 750 && jet.fogRadius == 21, "ordinary Equinox");
        check(onboard.health == 800 && onboard.fogRadius == 22, "carrier Equinox");
        check(plan.unit == type("frontier") && plan.requirements.size == 2, "Frontier plan");
        check(plan.requirements.contains(r -> r.item == jet && r.amount == 24), "Equinox count");
        check(plan.requirements.contains(r -> r.item == UnitTypes.omura && r.amount == 1), "Omura");
        check(!assembler.acceptPayload(assembler, new UnitPayload(onboard.create(blue))), "accepted carrier variant");
        for (var r : plan.requirements) {
            for (int i = 0; i < r.amount; i++) {
                var payload = new UnitPayload(((UnitType)r.item).create(blue));
                check(assembler.acceptPayload(assembler, payload), "assembly input " + r.item);
                assembler.yeetPayload(payload);
            }
        }
        check(assembler.getPayloads().contains(plan.requirements), "payload inventory");
        assembler.spawned();
        check(assembler.getPayloads().get(jet) == 0, "did not consume all ordinary Equinox payloads");
        var ship = Groups.unit.find(u -> u.type == plan.unit);
        check(ship != null, "missing carrier");
        for (var a : ship.abilities) {
            if (a instanceof UnitSpawnAbility spawn && spawn.unit == onboard) {
                for (int i = 0; i < spawn.spawnTime; i++) spawn.update(ship);
            }
        }
        check(Groups.unit.contains(u -> u.type == onboard), "no carrier-borne Equinox");
        System.out.println("Frontier consumed ordinary Equinox payloads and launched its own variant");
    }

    void interceptor(UnitType plane) {
        arena();
        var jet = plane.spawn(blue, 320, 320);
        jet.rotation = 0;
        var ground = UnitTypes.dagger.spawn(red, 360, 320);
        ground.controller(new NoAI());
        world.tile(47, 40).setBlock(Blocks.copperWall, red);
        for (int i = 0; i < 110; i++) tick();
        for (var m : jet.mounts) check(m.totalShots == 0, plane + " fired at ground");
        var enemy = UnitTypes.zenith.spawn(red, jet.x + 88, jet.y);
        enemy.controller(new NoAI());
        jet.command().commandTarget(enemy);
        for (int i = 0; i < 185; i++) {
            enemy.vel.set(0, 1.6f);
            tick();
        }
        check(enemy.health < enemy.maxHealth, plane + " did not hit air");
        check(ground.health == ground.maxHealth, plane + " hit ground");
        System.out.println(plane + " damage to air " + (enemy.maxHealth - enemy.health));
    }

    void holdFire() {
        arena();
        var bomber = type("skim").spawn(blue, 295, 640);
        bomber.rotation = 0;
        var pilot = Player.create();
        pilot.team(blue);
        int[] ids = {bomber.id};
        var menu = new Seq<UnitStance>();
        bomber.type.getUnitStances(bomber, menu);
        check(menu.contains(UnitStance.stop) && menu.contains(UnitStance.holdFire), "missing Skim stance");
        world.tile(80, 80).setBlock(Blocks.combustionGenerator, red);
        var target = world.build(80, 80);
        target.items.add(Items.coal, 5);
        target.health = target.maxHealth = 2000;
        var patrol = type("glint").spawn(red, 520, 680);
        patrol.controller(new NoAI());
        var echo = type("skim-echo");
        state.teams.updateTeamStats();

        InputHandler.setUnitStance(pilot, ids, UnitStance.holdFire, true);
        check(!bomber.command().shouldFire(), "hold fire ignored");
        bomber.command().commandPosition(new arc.math.geom.Vec2(1000, 640));
        boolean detected = false;
        for (int i = 0; i < 230; i++) {
            tick();
            check(!bomber.mounts[0].charging && bomber.mounts[0].totalShots == 0, "bomb during hold fire");
            check(bomber.mounts[1].totalShots == 0 && shadowOpacity(bomber) == 0 && bomber.speedMultiplier == 1,
                "attack telegraph during hold fire");
            detected |= Groups.unit.contains(u -> u.type == echo);
        }
        check(bomber.x > target.x && target.health == target.maxHealth, "failed to fly past without attacking");
        check(detected, "hold fire disabled patrol detection");

        InputHandler.setUnitStance(pilot, ids, UnitStance.holdFire, false);
        check(bomber.command().shouldFire(), "could not resume fire");
        bomber.command().commandTarget(target);
        for (int i = 0; i < 400 && !bomber.mounts[0].charging; i++) tick();
        check(bomber.mounts[0].charging, "no attack after resuming fire");
        // Native hold fire prevents new runs. A delayed shot is already queued by this point.
        InputHandler.setUnitStance(pilot, ids, UnitStance.holdFire, true);
        for (int i = 1; i <= 500; i++) {
            tick();
            if (i == 90) check(Groups.bullet.contains(b -> b.type instanceof BombBulletType), "missing queued bomb");
            if (i > 90) check(!bomber.mounts[0].charging, "started another run during hold fire");
        }
        check(bomber.mounts[0].totalShots == 1 && !bomber.mounts[0].charging, "unexpected queued bomb count");
        System.out.println("Skim held fire, passed the target, remained detectable and released one queued bomb");
    }

    void bombing(boolean commanded) {
        arena();
        var bomber = type("skim").spawn(blue, 295, 640);
        bomber.rotation = 0;
        if (!commanded) bomber.controller(new FlyingAI());
        var aircraft = UnitTypes.zenith.spawn(red, 640, 640);
        aircraft.controller(new NoAI());
        var nearby = UnitTypes.dagger.spawn(red, 400, 570);
        nearby.controller(new NoAI());
        world.tile(80, 80).setBlock(Blocks.combustionGenerator, red);
        var target = world.build(80, 80);
        target.items.add(Items.coal, 5);
        // Survive the hits so exploding coal cannot damage the air witness.
        target.health = target.maxHealth = 2000;
        state.teams.updateTeamStats();
        if (commanded) {
            bomber.command().commandTarget(target);
        } else {
            var ai = (FlyingAI)bomber.controller();
            check(ai.findMainTarget(bomber.x, bomber.y, bomber.range(), false, true) == target, "building priority");
        }
        int start = -1, drops = 0, lastId = -1;
        boolean charging = false;
        float worstMiss = 0;
        for (int i = 0; i < 500; i++) {
            tick();
            var mount = bomber.mounts[0];
            if (!charging && mount.charging) {
                start = i;
                check(bomber.dst(target) >= 198 && bomber.dst(target) < 216, "approach distance");
            }
            charging = mount.charging;
            if (charging) check(bomber.vel.len() > 1.6f, "stalled on approach");
            if (start >= 0 && i == start + 55) {
                check(charging && Math.abs(bomber.speedMultiplier - 0.9f) < 0.001f, "approach brake");
                check(Math.abs(bomber.vel.len() - 0.9f * bomber.type.speed) < 0.1f, "approach speed");
            }
            if (start >= 0 && i == start + 100) check(bomber.speedMultiplier == 1, "brake persisted");
            var bomb = Groups.bullet.find(b -> b.type instanceof BombBulletType);
            if (bomb != null && bomb.id != lastId) {
                check(i - start == 90 && bomber.within(target, 22), "release timing or position");
                // The bomb has no drag and does not inherit the bomber's velocity.
                float miss = target.dst(bomb.x + bomb.vel.x * (bomb.lifetime - bomb.time),
                    bomb.y + bomb.vel.y * (bomb.lifetime - bomb.time));
                worstMiss = Math.max(worstMiss, miss);
                check(miss < 12, "missed stationary building by " + miss);
                lastId = bomb.id;
                drops++;
            }
        }
        check(drops == 2 && target.maxHealth - target.health > 300, "failed second pass");
        check(aircraft.health == aircraft.maxHealth, "splash hit air");
        System.out.println("Skim passed twice, commanded=" + commanded + ", damage=" + (2000 - target.health)
            + ", max impact offset=" + worstMiss / tilesize + " tiles");
    }

    static float shadowOpacity(Unit bomber) {
        var shadow = (RegionPart)bomber.type.parts.find(p -> p instanceof RegionPart r && r.layer == 80);
        check(shadow != null && shadow.weaponIndex == 1 && shadow.name.equals("dp-skim")
            && shadow.color.a == 0 && shadow.colorTo.a > 0, "missing Skim shadow");
        var params = new DrawPart.PartParams();
        params.heat = bomber.mounts[shadow.weaponIndex].heat;
        return shadow.progress.getClamp(params) * shadow.colorTo.a;
    }

    void exposure(Block turret, boolean intercept) {
        arena();
        world.tile(66, 40).setBlock(turret, red);
        var gun = (TurretBuild)world.build(66, 40);
        gun.rotation = 180;
        gun.handleStack(intercept ? Items.thorium : turret == Blocks.scatter ? Items.lead : Items.copper, 20, gun);
        gun.reloadCounter = 100;
        var bomber = type("skim").spawn(blue, 320, 320);
        bomber.controller(new NoAI());
        bomber.rotation = 0;
        var echo = type("skim-echo");
        check(!echo.useUnitCap && !echo.hittable && echo.targetable, "echo can absorb fire or costs cap");
        for (int i = 0; i < 45; i++) tick();
        check(Units.closestEnemy(red, gun.x, gun.y, 300, u -> true) == null && bomber.hittable(), "cruise");
        check(shadowOpacity(bomber) == 0, "shadow during cruise");
        bomber.aim(528, 320);
        bomber.controlWeapons(true, true);
        int start = -1, lock = -1, drop = -1, dead = -1;
        boolean hit = false;
        for (int i = 0; i < 165; i++) {
            if (i == 3) bomber.controlWeapons(false, false);
            bomber.vel.set(bomber.speed(), 0);
            tick();
            if (start < 0 && bomber.mounts[0].charging) start = i;
            if (start >= 0 && !bomber.dead) {
                int age = i - start;
                if (age <= 115) check(shadowOpacity(bomber) > 0.2f, "shadow flickered on attack");
                if (age == 128) check(shadowOpacity(bomber) > 0 && shadowOpacity(bomber) < 0.2f, "shadow fade");
                if (age >= 138) check(shadowOpacity(bomber) == 0, "shadow after recovery");
            }
            if (gun.target instanceof Unit u && lock < 0) {
                check(u.type == echo, "lock on actual bomber");
                lock = i;
            }
            if (bomber.dead && dead < 0) dead = i;
            if (i < 90 && bomber.health < bomber.maxHealth) hit = true;
            if (drop < 0 && Groups.bullet.contains(b -> b.type instanceof BombBulletType)) drop = i;
            if (i > 138 || (dead >= 0 && i > dead + echo.lifetime + 1)) {
                check(!Groups.unit.contains(u -> u.type == echo), "leftover echo");
            }
        }
        System.out.println(turret + " start=" + start + " lock=" + lock + " death=" + dead + " drop=" + drop);
        check(start >= 0 && lock >= start && lock < start + 90 && gun.totalShots > 0 && hit, turret + " failed to hit during approach");
        // Scatter can score a lethal burst even with lead. Assert the resulting behavior
        // separately from the two control cases (survives Duo, dies to thorium Salvo).
        boolean shotDown = dead >= 0 && dead < start + 90;
        if (intercept) check(shotDown, "thorium Salvo failed to intercept");
        if (turret == Blocks.duo) check(dead < 0, "no surviving bomber to test return to stealth");
        check(shotDown ? drop < 0 : drop == start + 90, "bomb after interception or wrong delay");
        check(gun.target == null, "permanent exposure");
    }

    void sight() {
        arena();
        state.rules.fog = state.rules.staticFog = true;
        fogControl.resetFog();
        var bomber = type("skim").spawn(blue, 280, 320);
        bomber.controller(new NoAI());
        bomber.rotation = 0;
        var runner = UnitTypes.dagger.spawn(red, 549, 320);
        runner.controller(new NoAI());
        boolean released = false;
        for (int i = 0; i < 190; i++) {
            bomber.vel.set(bomber.speed(), 0);
            if (i == 25) {
                bomber.aim(549, 320);
                bomber.controlWeapons(true, true);
            }
            if (i == 29) bomber.controlWeapons(false, false);
            if (i >= 107) runner.vel.set(0, 2.5f);
            tick();
            fogControl.update();
            if (Groups.bullet.contains(b -> b.type instanceof BombBulletType)) released = true;
            check(!fogControl.isVisible(blue, bomber.x, bomber.y), "dynamic vision");
            check(fogControl.getDiscovered(blue).isEmpty(), "exploration");
        }
        check(released && runner.health == runner.maxHealth, "evasive target");
        UnitTypes.flare.spawn(blue, bomber.x, bomber.y);
        for (int i = 0; i < 40 && !fogControl.isVisible(blue, bomber.x, bomber.y); i++) {
            state.teams.updateTeamStats();
            fogControl.update();
            arc.util.Threads.sleep(15);
        }
        check(fogControl.isVisible(blue, bomber.x, bomber.y), "fog positive control");
        System.out.println("Skim and echoes revealed no tiles, Flare restored vision");
    }

    void patrol(boolean fog, boolean flyingAI) {
        arena();
        state.rules.fog = state.rules.staticFog = fog;
        fogControl.resetFog();
        world.tile(40, 40).setBlock(Blocks.copperWall, red);
        var echo = type("skim-echo");
        var bomber = type("skim").spawn(blue, 320, 320);
        bomber.controller(new NoAI());
        bomber.rotation = 0;
        var friend = UnitTypes.flare.spawn(blue, 322, 320);
        friend.controller(new NoAI());
        var ground = UnitTypes.dagger.spawn(red, 336, 320);
        ground.controller(new NoAI());
        var patrol = type("glint").spawn(red, 480, 320);
        patrol.controller(new NoAI());
        int idle = fog ? 150 : 11200;
        for (int i = 0; i < idle; i++) {
            tick();
            check(!Groups.unit.contains(u -> u.type == echo), "friendly, distant or ground contact");
        }
        check(bomber.isAdded() && bomber.health == bomber.maxHealth, "idle attrition");
        friend.remove();
        patrol.set(400, 320);
        patrol.rotation = 180;
        // An idle aircraft behind us must expose us even if we have no vision of it.
        bomber.rotation = 180;
        int first = -1;
        for (int i = 0; i < 70; i++) {
            tick();
            if (fog) fogControl.update();
            var contact = Groups.unit.find(u -> u.type == echo);
            check(first < 0 || contact != null, "gap in stationary patrol at " + i);
            if (contact != null) {
                check(contact.within(bomber, 1f) && contact.vel.isZero(), "drifting idle echo");
                if (first == -1) first = i;
            }
        }
        check(first >= 0 && first < 17, "no automatic contact");
        check(shadowOpacity(bomber) == 0, "patrol alone triggered attack shadow");
        check(bomber.health == bomber.maxHealth && patrol.health == patrol.maxHealth, "contact damage");
        if (fog) check(patrol.inFogTo(blue), "bomber gained vision of patrol");
        // No attack order. Let the enemy fighter acquire a contact and fire on its own.
        patrol.controller(flyingAI ? new FlyingAI() : patrol.type.createController(patrol));
        boolean acquired = false;
        for (int i = 0; i < 500 && bomber.isAdded(); i++) {
            tick();
            if (fog) {
                fogControl.update();
                if (i % 30 == 0) arc.util.Threads.sleep(15);
                check(fogControl.getDiscovered(blue).isEmpty(), "contact revealed terrain");
            }
            if (Units.closestEnemy(red, patrol.x, patrol.y, 104, u -> u.type == echo) != null) acquired = true;
            if (bomber.maxHealth - bomber.health >= 72) break;
        }
        check(acquired && bomber.maxHealth - bomber.health >= 72, "patrol failed to land four hits");
        check(patrol.health == patrol.maxHealth && ground.health == ground.maxHealth, "patrol took damage");
        check(bomber.mounts[0].totalShots == 0 && bomber.mounts[1].totalShots == 0, "contact fired bomb");
        patrol.remove();
        for (int i = 0; i < 90; i++) {
            tick();
            if (i > echo.lifetime + 5) check(!Groups.unit.contains(u -> u.type == echo), "contact persisted after departure");
        }
        check(Units.closestEnemy(red, 320, 320, 104, u -> true) == null, "failed to return to stealth");
        System.out.println("Patrol fog=" + fog + " flyingAI=" + flyingAI + " first=" + first
            + " Skim health=" + bomber.health + " stealth restored");
        state.rules.fog = state.rules.staticFog = false;
    }

    void movingContact(boolean intercept) {
        arena();
        var echo = type("skim-echo");
        var bomber = type("skim").spawn(blue, 300, 640);
        bomber.controller(new NoAI());
        bomber.rotation = 0;
        var jet = type("glint").spawn(red, 390, 688);
        jet.rotation = 320;
        if (!intercept) jet.controller(new NoAI());
        int first = -1;
        for (int i = 0; i < 180; i++) {
            bomber.vel.set(bomber.speed(), 0);
            // First test the detector at a constant separation. Then let the fighter fly freely.
            if (!intercept) jet.vel.set(bomber.speed(), 0);
            tick();
            check(bomber.speedMultiplier == 1 && !bomber.mounts[0].charging, "patrol braked bomber");
            if (!intercept) {
                boolean tracking = Groups.unit.contains(u -> u.type == echo && u.within(bomber, 4f)
                    && u.vel.x > 2 && Math.abs(u.vel.y) < 0.1f);
                if (first == -1 && tracking) first = i;
                check(first == -1 || tracking, "gap in moving contacts at " + i);
            }
        }
        if (intercept) {
            check(bomber.health < bomber.maxHealth, "moving interception");
        } else {
            check(first >= 0 && first < 17, "late moving contact");
            check(bomber.health == bomber.maxHealth, "contact damage in flight");
        }
        jet.remove();
        for (int i = 0; i < 65; i++) {
            bomber.vel.set(bomber.speed(), 0);
            tick();
        }
        check(!Groups.unit.contains(u -> u.type == echo), "visual trail exposed cruising bomber");
        System.out.println("Moving contact intercept=" + intercept + " damage=" + (bomber.maxHealth - bomber.health));
    }

    // Run the same fixture in a checkout of either revision, independently of its balance assertions.
    void comparePatrol() {
        loadDefinitions();
        var glint = type("glint");
        var skim = type("skim");
        float hit = mindustry.entities.Damage.applyArmor(glint.weapons.first().bullet.damage, skim.armor);
        record Encounter(String name, int x, int y, int angle, int ticks, int escortTicks) {}
        var cases = new Encounter[]{
            new Encounter("hover", 380, 640, 180, 600, 0),
            new Encounter("crossing", 373, 661, 190, 300, 0),
            new Encounter("flank", 390, 688, 320, 300, 0),
            new Encounter("pursuit", 268, 680, 0, 300, 45)
        };
        for (boolean flyingAI : new boolean[]{false, true}) {
            for (var scenario : cases) {
                int shots = 0, hits = 0;
                for (int phase = 0; phase < 24; phase += 3) {
                    arena();
                    Time.time = 1020;
                    var bomber = skim.spawn(blue, 300, 640);
                    bomber.controller(new NoAI());
                    bomber.rotation = 0;
                    bomber.health = bomber.maxHealth = 5000; // Measure every shot, even past lethal damage.
                    for (int i = 2; i < bomber.mounts.length; i++) bomber.mounts[i].reload = phase;
                    var jet = glint.spawn(red, scenario.x(), scenario.y());
                    jet.rotation = scenario.angle();
                    if (flyingAI) jet.controller(new FlyingAI());
                    for (int i = 0; i < scenario.ticks(); i++) {
                        if (!scenario.name().equals("hover")) bomber.vel.set(skim.speed, 0);
                        if (i < scenario.escortTicks()) jet.vel.set(skim.speed, 0);
                        tick();
                    }
                    for (var mount : jet.mounts) shots += mount.totalShots;
                    hits += Math.round((bomber.maxHealth - bomber.health) / hit);
                }
                System.out.printf("flyingAI=%s case=%s runs=8 shots=%d hits=%d%n",
                    flyingAI, scenario.name(), shots, hits);
            }
        }
    }

    void checkLine() {
        var add = (Reconstructor)Blocks.additiveReconstructor;
        var mult = (Reconstructor)Blocks.multiplicativeReconstructor;
        var first = add.upgrades.copy();
        var second = mult.upgrades.copy();
        loadDefinitions();
        check(add.upgrades.size == first.size + 1 && mult.upgrades.size == second.size + 1, "upgrade counts");
        for (var r : first) check(add.upgrades.contains(r, true), "lost additive upgrade");
        for (var r : second) check(mult.upgrades.contains(r, true), "lost multiplicative upgrade");
        arena();
        reconstruct(12, content.block("dp-spcific-reconstructor"), UnitTypes.flare, type("glint"));
        reconstruct(24, add, type("glint"), type("skim"));
        reconstruct(36, mult, type("skim"), type("equinox"));
        carrier();
        var missile = type("glint").weapons.first().bullet;
        check(missile instanceof MissileBulletType && missile.homingPower > 0 && missile.range <= 104
            && !missile.collidesGround && !missile.collidesTiles, "Glint missiles");
        var skim = type("skim");
        check(!skim.targetAir && skim.targetGround && !skim.weapons.first().bullet.collidesAir, "Skim target mask");
        check(skim.fogRadius == 0 && type("skim-echo").fogRadius == 0, "Skim vision");
        check(skim.abilities.contains(a -> a instanceof MoveEffectAbility trail && trail.teamColor
            && trail.minVelocity > 0 && trail.minVelocity < skim.speed && !trail.parentizeEffects
            && trail.effect == Fx.overdriveBlockFull), "team-colored flight trail");
        check(skim.weapons.first().bullet.range == 208 && skim.weapons.get(1).bullet.range == 208,
            "bomb and attack echoes must start together");
        interceptor(type("glint"));
        interceptor(type("equinox"));
        bombing(false);
        bombing(true);
        holdFire();
        exposure(Blocks.duo, false);
        exposure(Blocks.scatter, false);
        exposure(Blocks.salvo, false);
        exposure(Blocks.salvo, true);
        patrol(false, false);
        patrol(true, true);
        patrol(true, false);
        movingContact(false);
        movingContact(true);
        sight();
        System.out.println("PASS");
    }
}

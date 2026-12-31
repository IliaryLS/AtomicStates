import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.math.Angles;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.entities.bullet.*;
import mindustry.entities.effect.MultiEffect;
import mindustry.entities.effect.ParticleEffect;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.EffectSpawnerPart;
import mindustry.entities.part.ShapePart;
import mindustry.game.*;
import mindustry.gen.*;
import mindustry.net.Net;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.ItemTurret;

import java.io.*;
import java.util.Arrays;

import static mindustry.Vars.*;

/** Run from the repository root with GlintGameplay.java and a v160 server JAR. */
public class OblivionCheck extends GlintGameplay {
    static final int tile = 80, center = tile * 8;
    static final float hp = 5000000f;
    UnitType missile, flash;
    BulletType fuse, shock, clock, ray, pulse;
    int frame, coreHit, shockHit, pulses, first, last;
    Unit witness;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/oblivion-check/" + System.nanoTime()));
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
                var test = new OblivionCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    void runChecks() {
        loadDefinitions();
        var launcher = (ItemTurret)content.block("dp-meridian");
        missile = launcher.ammoTypes.get(content.item("dp-crystal-thorium")).spawnUnit;
        check(missile == type("meridian-missile-oblivion"), "Meridian ammo");
        fuse = missile.weapons.first().bullet;
        shock = fuse.fragBullet;
        flash = type("meridian-oblivion-flash");
        check(shock.spawnBullets.size == 1 && shock.spawnBullets.first().spawnUnit == flash, "impact signal");
        check(!flash.useUnitCap && !flash.targetable && !flash.hittable && !flash.isEnemy &&
            !flash.allowedInPayloads && flash.fogRadius == 0, "visible or interactive signal");
        check(fuse.hitEffect == Fx.none && shock.despawnEffect == Fx.none, "duplicate local blast");
        clock = shock.fragBullet;
        ray = clock.spawnBullets.first().fragBullet;
        pulse = clock.fragBullet.intervalBullet;
        check(pulse instanceof EmpBulletType emp && emp.chainEffect == Fx.none && emp.radius == 595f, "radiation");
        var blast = flash.weapons.first();
        check(blast.shootSoundVolume == 3f && blast.soundPitchMin == 1f && blast.soundPitchMax == 1f,
            "Oblivion blast volume or pitch");
        var visual = blast.bullet;
        var timer = visual.fragBullet;
        check(visual.lifetime == clock.lifetime && timer.lifetime == clock.fragBullet.lifetime,
            "radiation display must follow the damage window");
        float radius = ((EmpBulletType)pulse).radius;
        check(timer.parts.contains(p -> p instanceof ShapePart s && s.circle && s.hollow &&
            s.radius == radius && s.radiusTo < 0), "fixed radiation boundary");
        check(timer.parts.contains(p -> p instanceof ShapePart s && s.circle &&
            s.radius == radius && s.radiusTo == 0), "shrinking radiation timer");
        checkSmoke(visual, timer);
        Events.on(EventType.UnitDamageEvent.class, e -> {
            if (e.unit != witness) return;
            if (e.bullet.type == fuse) coreHit++;
            if (e.bullet.type == shock) shockHit++;
            if (e.bullet.type == pulse) {
                if (pulses++ == 0) first = frame;
                else check(frame == last + 10, "pulse interval");
                last = frame;
            }
        });
        fromLauncher(launcher);
        checkShield();
        checkCounterpoint(0, 3);
        checkCounterpoint(45, 2);
        for (float delta : new float[]{0.25f, 0.5f, 1f, 1.5f, 2f, 3f, 3.5f}) {
            for (Block block : new Block[]{Blocks.titaniumWall, Blocks.vault, Blocks.conveyor, Blocks.powerNode, Blocks.conduit}) {
                collision(block, delta, block == Blocks.titaniumWall && delta == 1f);
            }
            for (String mode : new String[]{"damage", "projectile", "flyby"}) airborne(mode, delta);
            expiry(delta, false);
        }
        expiry(4f, false);
        expiry(1f, true);
        checkRemoteImpact(false);
        checkRemoteImpact(true);
        System.out.println("PASS Oblivion contact, airburst, interception, expiry, shields, wave, radiation and remote impact");
    }

    void checkSmoke(BulletType visual, BulletType timer) {
        check(visual.shootEffect instanceof MultiEffect fire && Arrays.stream(fire.effects).anyMatch(e ->
            e instanceof ParticleEffect p && "circle-shadow".equals(p.region) && p.layer > 50 &&
            p.startDelay < visual.lifetime && p.startDelay + p.lifetime >= 600 && p.colorTo.a == 0),
            "blast smoke must overlap the start of fallout and fade");
        check(visual.despawnEffect instanceof MultiEffect cloud && Arrays.stream(cloud.effects).anyMatch(e ->
            e instanceof ParticleEffect p && p.startDelay == 0 && p.lifetime == timer.lifetime &&
            p.sizeFrom == 0 && p.colorTo.a == 0), "cloud must span the radiation window");
        var mist = (EffectSpawnerPart)timer.parts.find(p -> p instanceof EffectSpawnerPart);
        check(mist != null && mist.useProgress && mist.effectChance > 0 && mist.effectInterval <= 0 &&
            mist.effect instanceof MultiEffect, "missing drifting mist");
        // BulletType.drawParts passes Bullet.fin() as both warmup and life.
        var params = new DrawPart.PartParams();
        params.warmup = params.life = 0.5f;
        check(mist.progress.getClamp(params) > 0, "no mid-window mist");
        for (var e : ((MultiEffect)mist.effect).effects) {
            params.warmup = params.life = 1f - (e.startDelay + e.lifetime) / timer.lifetime;
            check(mist.progress.getClamp(params) == 0, "mist may outlive radiation");
        }
    }

    @Override void tick() {
        frame++;
        state.tick += Time.delta;
        super.tick();
    }

    Unit launch(float delta) {
        arena();
        frame = coreHit = shockHit = pulses = first = last = 0;
        Time.setDeltaProvider(() -> delta);
        Time.delta = delta;
        var u = missile.spawn(blue, center - 24, center);
        u.rotation = 0;
        u.vel.set(missile.speed, 0);
        ((TimedKillc)u).time(missile.missileAccelTime + 1);
        witness = UnitTypes.dagger.spawn(red, center + 80, center + 16);
        witness.controller(new NoAI());
        witness.health = witness.maxHealth = hp;
        return u;
    }

    Building marker(int offset) {
        var pos = world.tile(tile, tile + offset);
        pos.setBlock(Blocks.titaniumWall, red, 0);
        pos.build.health = pos.build.maxHealth = hp;
        return pos.build;
    }

    void collision(Block block, float delta, boolean full) {
        var u = launch(delta);
        world.tile(tile, tile).setBlock(block, red, 0);
        var inner = marker(10);
        var outer = marker(25);
        var far = marker(60);
        if (block == Blocks.powerNode) u.apply(StatusEffects.disarmed, 120f);
        String label = block.name + " delta=" + delta;
        while (!u.dead && frame * delta < 32) tick();
        checkBlast(u, inner, outer, far, label, full);
    }

    void checkBlast(Unit u, Building inner, Building outer, Building far, String label, boolean full) {
        check(u.dead && inner.health == hp - 1961000 - 1961 && outer.health == hp - 1961, "blast radii " + label);
        check(coreHit == 1 && shockHit == 1 && Groups.bullet.count(b -> b.type == ray) == 480, "one wave " + label);
        check(Groups.unit.count(v -> v.type == flash) == 1 &&
            Groups.unit.find(v -> v.type == flash).within(u, 0.01f), "blast signal count or position " + label);
        if (!full) return;
        int impact = frame;
        int nearHit = 0, farHit = 0;
        while (frame - impact < 5600) {
            tick();
            if (nearHit == 0 && outer.health < hp - 1961) nearHit = frame - impact;
            if (farHit == 0 && far.health < hp) farHit = frame - impact;
        }
        check(nearHit >= 20 && nearHit <= 30 && farHit >= 168 && farHit <= 179,
            "wave timing at r=200 and r=480: " + nearHit + "/" + farHit);
        check(coreHit == 1 && shockHit == 1, "delayed second blast");
        check(first == impact + 238 && last == first + 5070 && pulses == 508, "pulse timing " + first + "/" + last + "/" + pulses);
        check(Groups.bullet.isEmpty(), "remaining bullets");
        System.out.printf("PASS %s t%d, wave +%d/+%d, 508 pulses t%d..%d%n", label, impact, nearHit, farHit, first, last);
    }

    void airborne(String mode, float delta) {
        var u = launch(delta);
        var inner = marker(10);
        var outer = marker(25);
        var far = marker(60);
        world.tile(tile, tile).setBlock(Blocks.titaniumWall, blue, 0);
        world.tile(tile, tile - 1).setBlock(Blocks.titaniumWall, red, 0);
        for (var enemy : new UnitType[]{UnitTypes.flare, UnitTypes.dagger}) {
            enemy.spawn(red, center, center).controller(new NoAI());
        }
        tick();
        if (mode.equals("damage")) u.damage(hp);
        if (mode.equals("projectile")) {
            // A shield-piercing AA shot kills the missile without touching a building.
            var aa = new BasicBulletType(8, 50000);
            aa.absorbable = aa.collidesGround = false;
            aa.create(witness, red, u.x, u.y + 24, 270);
        }
        String label = mode + " delta=" + delta;
        if (mode.equals("flyby")) {
            while (frame * delta < 35) tick();
            check(!u.dead && coreHit == 0 && shockHit == 0 && inner.health == hp &&
                !Groups.unit.contains(v -> v.type == flash), label);
        } else {
            // Projectile collisions can happen after this frame's bullet update.
            while (coreHit == 0 && frame * delta < 35) tick();
            checkBlast(u, inner, outer, far, label, delta == 1f);
        }
    }

    // Expiry uses the same kill() as lethal damage. The empty mount switches off mount 0
    // after 7838 ticks of linear warmup (7838 / 8192), leaving three max-delta updates.
    // The game does not persist mount warmup across saves. Test uninterrupted flight here.
    void expiry(float delta, boolean lateDamage) {
        var u = launch(delta);
        u.controller(new NoAI());
        u.vel.setZero();
        ((TimedKillc)u).time(0);
        var marker = marker(10);
        while (u.isAdded() && frame * delta < missile.lifetime + 10) {
            if (lateDamage && frame * delta >= 7800) u.damage(hp);
            tick();
        }
        check(!u.isAdded() && frame * delta >= (lateDamage ? 7800 : missile.lifetime), "lifetime");
        if (lateDamage) {
            check(coreHit == 1 && shockHit == 1 && marker.health < hp, "premature disarm");
        } else {
            check(coreHit == 0 && shockHit == 0 && marker.health == hp &&
                !Groups.unit.contains(v -> v.type == flash), "expiry blast delta=" + delta);
        }
    }

    // A remote viewer can receive both destruction packets before its missile reaches the wall.
    // Replay the server's spawn packet in an empty arena, with no local collision to trigger FX.
    void checkRemoteImpact(boolean airborne) {
        var previous = net;
        var previousClient = netClient;
        var bytes = new ByteArrayOutputStream();
        try {
            var u = launch(1);
            if (!airborne) world.tile(tile, tile).setBlock(Blocks.titaniumWall, red, 0);
            net = new Net(null) {
                @Override public boolean active() { return true; }
                @Override public boolean server() { return true; }
                @Override public void send(Object obj, boolean reliable) {
                    if (obj instanceof UnitSpawnCallPacket p && p.container.unit.type == flash) {
                        check(bytes.size() == 0, "duplicate impact notification");
                        p.write(new Writes(new DataOutputStream(bytes)));
                    }
                }
            };
            if (airborne) u.damage(hp);
            while (bytes.size() == 0 && frame < 32) tick();
            check(bytes.size() > 0, "no network impact notification");
            net = previous;
            arena();
            net = new Net(null) {
                @Override public boolean active() { return true; }
                @Override public boolean client() { return true; }
            };
            netClient = new NetClient();
            net.setClientLoaded(true);
            var visual = flash.weapons.first().bullet;
            check(visual.shootEffect != Fx.none && visual.damage == 0 && !visual.collides, "visual payload");
            for (int i = 0; i < 2; i++) {
                var p = new UnitSpawnCallPacket();
                p.read(new Reads(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()))), bytes.size());
                net.handleClientReceived(p);
                tick();
            }
            check(Groups.bullet.count(b -> b.type == visual) == 1, "remote blast must play once");
            check(!Groups.bullet.contains(b -> b.type == clock || b.type == ray || b.type == pulse),
                "remote signal replayed damage");
        } finally {
            net = previous;
            netClient = previousClient;
        }
    }

    void fromLauncher(ItemTurret launcher) {
        arena();
        frame = coreHit = shockHit = pulses = first = last = 0;
        world.tile(10, tile).setBlock(launcher, blue, 0);
        var gun = (ItemTurret.ItemTurretBuild)world.build(10, tile);
        var owner = gun.unit();
        owner.aimX = owner.aimY = center;
        gun.targetPos.set(center, center);
        var target = marker(0);
        var ammo = launcher.ammoTypes.get(content.item("dp-crystal-thorium"));
        ammo.create(gun, owner, blue, gun.x + launcher.shootY, center, 0, -1, 1, 1, null, null, center, center);
        var u = Groups.unit.find(m -> m.type == missile);
        check(u != null && u.controller() instanceof mindustry.ai.types.MissileAI, "missile launch");
        while (!u.dead && frame < 1000) {
            owner.aimX = owner.aimY = center;
            tick();
            check(!Groups.bullet.contains(b -> b.type == fuse), "fuse stayed in flight");
        }
        check(u.dead && target.health < hp && Groups.bullet.count(b -> b.type == ray) == 480, "guided hit");
        System.out.printf("PASS launcher flight %d ticks%n", frame);
    }

    // Fix the heading so successive shots hit the same sector, or the same outer gap.
    void checkCounterpoint(int angle, int absorbed) {
        var target = launch(1f);
        target.controller(new NoAI());
        target.vel.setZero();
        var interceptor = type("peregrine-missile-counterpoint");
        check(!interceptor.targetGround && interceptor.homingDelay == 0, "Counterpoint guidance");
        for (int shot = 1; shot <= absorbed + 1; shot++) {
            var incoming = interceptor.spawn(red, target.x + Angles.trnsx(angle, 330), target.y + Angles.trnsy(angle, 330));
            incoming.rotation = angle + 180;
            check(incoming.isMissile(), "Counterpoint must be absorbable");
            for (int i = 0; i < 60; i++) tick();
            String label = "Counterpoint angle=" + angle + " shot=" + shot;
            if (shot <= absorbed) {
                check(!incoming.isAdded() && target.isAdded() && target.health == missile.health, label + " shield");
            } else {
                check(!target.isAdded(), label + " interception");
            }
            check(coreHit == 0 && shockHit == 0 && pulses == 0 && !Groups.unit.contains(u -> u.type == flash),
                label + " unexpected detonation");
        }
        System.out.println("PASS Counterpoint angle=" + angle + " absorbed=" + absorbed);
    }

    void checkShield() {
        var u = launch(1f);
        var plane = UnitTypes.flare.spawn(red, u.x + 100, u.y);
        plane.controller(new NoAI());
        float startX = plane.x, startY = plane.y;
        int inner = 0, outer = 0;
        for (var a : u.abilities) if (a instanceof ShieldArcAbility shield) {
            check(!shield.pushUnits && shield.max == 800, "arc settings");
            if (shield.radius == 15 && shield.missileUnitMultiplier == 0.22f) inner++;
            if (shield.radius == 100 && shield.missileUnitMultiplier == 2f) outer++;
        }
        check(inner == 3 && outer == 3, "arc layout and missile cost");
        tick();
        check(witness.within(center + 80, center + 16, 0.01f), "unit pushed by shield");
        var incoming = new BasicBulletType(4, 25);
        var b = incoming.create(witness, red, u.x + 155, u.y, 180);
        for (int i = 0; i < 16 && b.isAdded(); i++) tick();
        boolean drained = false;
        for (var a : u.abilities) if (a instanceof ShieldArcAbility shield && shield.data < shield.max) drained = true;
        check(!b.isAdded() && drained && u.health == missile.health, "arc did not intercept");
        check(witness.within(center + 80, center + 16, 0.01f) && plane.within(startX, startY, 0.01f),
            "unit displaced after shield contact");
    }
}

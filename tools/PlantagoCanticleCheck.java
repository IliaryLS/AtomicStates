import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import java.util.Arrays;
import mindustry.ai.types.NoAI;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.type.UnitType;
import mindustry.entities.abilities.*;
import mindustry.entities.bullet.*;
import mindustry.game.EventType.UnitDamageEvent;
import mindustry.gen.*;
import mindustry.world.blocks.defense.turrets.ItemTurret;

import static mindustry.Vars.*;

/** Run with GlintGameplay.java against Mindustry v160.8. Uses actual Canticle ammunition. */
public class PlantagoCanticleCheck extends GlintGameplay {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-canticle/" + System.nanoTime()));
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
                var test = new PlantagoCanticleCheck();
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

    void runChecks() {
        loadDefinitions();
        canticleLaser();
        canticleSalvo();
        canticleAlloys();
    }

    // Isolate the actual Einsteinium laser and its Wither from the other submunitions.
    void canticleLaser() {
        var cannon = (ItemTurret)content.block("dp-canticle");
        var ammo = (MultiBulletType)cannon.ammoTypes.get(content.item("dp-einsteinium"));
        var laser = ammo.bullets[0];
        var wither = content.statusEffect("dp-wither");
        check(laser instanceof LaserBulletType && laser.status == wither && laser.statusDuration == 3600 &&
            wither.damage == 8, "Canticle laser Wither");
        for (UnitType target : new UnitType[]{UnitTypes.oct, type("lycoris")}) {
            arena();
            state.tick = 0;
            var u = target.spawn(blue, 90 * tilesize, 80 * tilesize);
            u.controller(new NoAI());
            tick();
            check(u.shield == (target == UnitTypes.oct ? 7000 : 14000), target + " spawn shield");
            laser.create(null, red, u.x - 40 * tilesize, u.y, 0f);
            check(u.getDuration(wither) == laser.statusDuration, target + " avoided Wither");
            check(!u.damaged() && u.shield > 0, target + " laser alone broke the shield");
            int brokenAt = 0;
            for (int t = 1; t <= laser.statusDuration; t++) {
                tick();
                if (brokenAt == 0 && u.shield <= 0) brokenAt = t;
            }
            check(u.isAdded() && !u.dead && u.getDuration(wither) == 0, target + " Wither result");
            check(u.damaged() && u.shield <= 0 && brokenAt > 0,
                target + " expected a depleted shield and hull damage after Wither");
            // Lycoris can still use its own Bulbils during this minute-long trial.
            if (target == type("lycoris")) check(u.maxHealth == 32000 && u.health > .9f * u.maxHealth,
                "unexpected Lycoris laser damage, remaining HP " + u.health);
            System.out.printf("PASS one Canticle laser + 3600 ticks, %s HP %.1f/%.0f, usable shield %.0f (broke t%d)%n",
                target, u.health, u.maxHealth, Math.max(0f, u.shield), brokenAt);
        }
    }

    void canticleSalvo() {
        var gun = (ItemTurret)content.block("dp-canticle");
        var salvo = (MultiBulletType)gun.ammoTypes.get(content.item("dp-einsteinium"));
        var laser = salvo.bullets[0];
        check(gun.size == 8 && gun.shoot.firstShotDelay == 60 && gun.ammoTypes.size == 3,
            "expected an 8x8 Canticle with three ammunition types and a 60-tick charge");
        check(salvo.bullets.length == 3, "unexpected Einsteinium shot count");
        var flash = salvo.bullets[1];
        var heavy = salvo.bullets[2];
        var wither = content.statusEffect("dp-wither");
        check(laser instanceof LaserBulletType && laser.status == wither && !laser.absorbable &&
            laser.damage == 1500 && flash instanceof LaserBulletType && flash.damage == 0 &&
            flash.lifetime == 50 && heavy.damage == 1000 && heavy.splashDamage == 1400 &&
            heavy.splashDamageRadius == 56 && heavy.absorbable,
            "unexpected Canticle stages");

        int[] hits = new int[4];
        Events.on(UnitDamageEvent.class, e -> {
            if (e.unit.type != type("lycoris")) return;
            var type = e.bullet.type;
            hits[type == laser ? 0 : type == flash ? 1 : type == heavy ? 2 : 3]++;
        });

        // The two controls and principal trial use the same 50-tile range.
        // Rotate only the test instance by half a sector to hit a side midpoint
        // instead of a vertex, keeping the turret and target on the same axis.
        record Shot(String mode, int range, boolean edge) {}
        float shieldOnly = 0;
        for (var shot : new Shot[]{
            new Shot("bare", 50, false), new Shot("shield-only", 50, false),
            new Shot("field", 50, false), new Shot("field", 50, true),
            new Shot("field", 35, false), new Shot("field", 35, true),
            new Shot("field", 65, false), new Shot("field", 65, true)
        }) {
            boolean active = shot.mode().equals("field"), bare = shot.mode().equals("bare");
            String mode = shot.mode() + " " + shot.range() + " tiles" +
                (active ? (shot.edge() ? " edge" : " vertex") : "");
            arena();
            state.tick = 0;
            world.tile(50, 80).setBlock(gun, red);
            var turret = world.build(50, 80);
            var unit = type("lycoris").spawn(blue, turret.x + shot.range() * tilesize, turret.y);
            unit.controller(new NoAI());
            var field = (ForceFieldAbility)Arrays.stream(unit.abilities)
                .filter(a -> a instanceof ForceFieldAbility).findFirst().orElseThrow();
            check(field.max == 14000 && field.regen == 4 && field.sides == 8 &&
                field.radius == 80 && field.cooldown == 480 && field.rotation == 0, "unexpected Lycoris field");
            if (shot.edge()) field.rotation = 180f / field.sides;
            float boundary = field.radius * arc.math.Mathf.cosDeg(field.rotation);
            if (!active) unit.abilities = Arrays.stream(unit.abilities)
                .filter(a -> a != field).toArray(Ability[]::new);
            // Let the force field reach its full radius before firing.
            for (int i = 0; i < 25; i++) tick();
            if (bare) unit.shield = 0;
            check(unit.shield == (bare ? 0 : field.max), "spawn shield " + unit.shield);

            Arrays.fill(hits, 0);
            // Fire one entire MultiBulletType from the real muzzle, bypassing
            // feed and targeting. Only the heavy shot can be stopped by the force field.
            salvo.create(turret, red, turret.x + gun.shootY, turret.y, 0f, -1f, 1f, 1f,
                null, null, unit.x, unit.y);
            check(hits[0] == 1 && unit.getDuration(wither) == 3600 &&
                (bare ? unit.damaged() : unit.shield < field.max), mode + " laser and wither");
            System.out.printf("%s t0 hp=%.1f shield=%.1f wither=%.0f%n", mode,
                unit.health, unit.shield, unit.getDuration(wither));
            var shotBody = Groups.bullet.find(b -> b.type == heavy);
            check(shotBody != null && Groups.bullet.contains(b -> b.type == flash), mode + " missing shot");
            int retired = 0;
            for (int t = 1; t <= 90; t++) {
                tick();
                if (retired != 0 || shotBody.isAdded()) continue;
                // Read the removal flags before the pool resets the bullet.
                retired = t;
                float distance = unit.dst(shotBody);
                check(shotBody.absorbed == active, mode + " heavy shot absorption");
                if (active) check(distance > heavy.splashDamageRadius && distance <= boundary,
                    mode + " missed interception at " + distance / tilesize + " tiles");
            }
            check(retired > 0 && retired < heavy.lifetime, mode + " heavy shot missed");
            check(!Groups.bullet.contains(b -> b.type == flash), mode + " lingering flash");
            check(unit.getDuration(wither) == 3510 && hits[0] == 1, mode + " lost wither");
            // Only the damaging beam and an unshielded heavy hit (impact + splash) deal damage.
            check(Arrays.equals(hits, new int[]{1, 0, active ? 0 : 2, 0}),
                mode + " hit sequence " + Arrays.toString(hits));
            check(bare ? unit.damaged() && unit.shield == 0 : !unit.damaged() && unit.shield > 0,
                mode + " damaged the wrong pool");
            if (shot.mode().equals("shield-only")) shieldOnly = unit.shield;
            if (active && shot.range() == 50) {
                check(unit.shield > shieldOnly + field.regen * 90, "no protection beyond regen");
            }
            System.out.printf("PASS %s t90 hp=%.1f shield=%.1f wither=%.0f hits=%s%n", mode,
                unit.health, unit.shield, unit.getDuration(wither), Arrays.toString(hits));
            if (active) {
                int brokenAt = 0;
                for (int t = 91; t <= laser.statusDuration; t++) {
                    tick();
                    if (brokenAt == 0 && unit.shield <= 0) brokenAt = t;
                }
                check(unit.isAdded() && !unit.dead && unit.getDuration(wither) == 0 && unit.shield <= 0 && brokenAt > 90,
                    mode + " expected survival with a depleted field after Wither");
                // Only one shell now drains the field after the laser.
                check(unit.health > .90f * unit.maxHealth && unit.health < .92f * unit.maxHealth,
                    mode + " unexpected full salvo damage, remaining HP " + unit.health);
                System.out.printf("PASS full salvo + Wither hp=%.1f usable shield=%.1f broke t%d%n",
                    unit.health, Math.max(0f, unit.shield), brokenAt);
            }
        }
    }

    void canticleAlloys() {
        var gun = (ItemTurret)content.block("dp-canticle");
        var helper = type("canticle-surge-alloy-ammo");
        var helix = helper.weapons.first().bullet;
        check(helper.hidden && !helper.useUnitCap && helix.killShooter && helix.damage == 200,
            "unexpected Surge carrier");
        for (String id : new String[]{"surge-alloy", "dp-myriad-alloy"}) {
            boolean surge = id.equals("surge-alloy");
            var ammo = gun.ammoTypes.get(content.item(id));
            arena();
            state.tick = 0;
            world.tile(50, 80).setBlock(gun, red);
            var turret = world.build(50, 80);
            float x = turret.x + gun.shootY;
            var target = UnitTypes.reign.spawn(blue, x + 545f, turret.y);
            target.controller(new NoAI());
            tick();
            ammo.create(turret, red, x, turret.y, 0f, -1f, 1f, 1f, null, null, target.x, target.y);
            check(Groups.unit.count(u -> u.type == helper) == (surge ? 1 : 0), id + " carrier");
            tick();
            check(Groups.bullet.count(b -> b.type == helix) == (surge ? 2 : 0), id + " helix count");
            tick();
            check(!Groups.unit.contains(u -> u.type == helper), id + " carrier leaked");
            for (int t = 2; t < 135; t++) tick();
            check(target.damaged() && !Groups.bullet.contains(b -> b.type == helix),
                id + " missed target or failed to expire");
            System.out.printf("PASS %s HP %.1f/%.0f, no carrier or helix left%n",
                id, target.health, target.maxHealth);
        }
    }
}

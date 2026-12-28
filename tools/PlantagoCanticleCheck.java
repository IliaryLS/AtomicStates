import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import java.util.Arrays;
import mindustry.ai.types.NoAI;
import mindustry.content.Blocks;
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
        canticleRange();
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

    // Fire the lead alone so the laser, Wither and heavy splash cannot mask an off-by-one kill.
    void canticleLead(BulletType lead) {
        check(lead.damage == 1500 && lead.pierceArmor && lead.pierce && lead.pierceBuilding &&
            lead.pierceDamageFactor == .67f && lead.buildingDamageMultiplier == 1.5f &&
            !lead.hittable && lead.absorbable, "lead damage or collision flags");
        record Trial(int hp, int shield, float expectedHP, float damageBehind) {}
        for (var trial : new Trial[]{
            new Trial(1499, 0, 0, 495.67f), new Trial(1500, 0, 0, 495f),
            new Trial(1501, 0, 1, 494.33f), new Trial(1000, 501, 1, 494.33f),
            new Trial(24000, 0, 22500, 0)
        }) {
            arena();
            var front = UnitTypes.reign.spawn(blue, 60 * tilesize, 80 * tilesize);
            var back = UnitTypes.reign.spawn(blue, 80 * tilesize, 80 * tilesize);
            front.controller(new NoAI());
            back.controller(new NoAI());
            tick();
            front.health = trial.hp();
            front.shield = trial.shield();
            lead.create(null, red, 40 * tilesize, front.y, 0f);
            for (int i = 0; i < 45; i++) tick();
            float behind = back.maxHealth - back.health;
            check(trial.expectedHP() == 0 ? front.dead || !front.isAdded() :
                front.isAdded() && !front.dead && front.health == trial.expectedHP(),
                "lead threshold " + trial + " HP " + front.health);
            check(Math.abs(behind - trial.damageBehind()) < .01f, "pierce cost " + trial + " dealt " + behind);
            System.out.printf("PASS lead %d HP + %d shield -> %.0f HP, rear damage %.2f%n",
                trial.hp(), trial.shield(), Math.max(0, front.health), behind);
        }

        arena();
        world.tile(60, 80).setBlock(Blocks.copperWall, blue);
        world.tile(80, 80).setBlock(Blocks.thoriumWallLarge, blue);
        var wall = world.build(80, 80);
        float damage = (lead.damage - world.build(60, 80).health * lead.pierceDamageFactor)
            * lead.buildingDamageMultiplier;
        lead.create(null, red, 40 * tilesize, 80 * tilesize, 0f);
        for (int i = 0; i < 45; i++) tick();
        check(world.build(60, 80) == null && Math.abs(wall.maxHealth - wall.health - damage) < .01f,
            "lead round vs. walls, expected " + damage + ", got " + (wall.maxHealth - wall.health));
        System.out.printf("PASS lead penetrated copper, %.1f damage to thorium wall%n", damage);
    }

    // A weakened front target must die before the heavy shell arrives, leaving the rear target in its path.
    void canticleLine(ItemTurret gun, MultiBulletType salvo) {
        arena();
        world.tile(40, 80).setBlock(gun, red);
        var turret = world.build(40, 80);
        var front = UnitTypes.reign.spawn(blue, turret.x + 32 * tilesize, turret.y);
        var rear = UnitTypes.reign.spawn(blue, turret.x + 60 * tilesize, turret.y);
        front.controller(new NoAI());
        rear.controller(new NoAI());
        tick();
        front.health = 2850;
        int[] hits = new int[3];
        Events.on(UnitDamageEvent.class, e -> {
            if (e.unit == front && e.bullet.type == salvo.bullets[2]) hits[0]++;
            if (e.unit == front && e.bullet.type == salvo.bullets[3]) hits[1]++;
            if (e.unit == rear && e.bullet.type == salvo.bullets[3]) hits[2]++;
        });
        salvo.create(turret, red, turret.x + gun.shootY, turret.y, 0f, -1f, 1f, 1f,
            null, null, rear.x, rear.y);
        check(front.isAdded() && front.health > 0 && front.health < 1500, "front target after beam");
        for (int t = 0; t < 50; t++) tick();
        check((front.dead || !front.isAdded()) && Arrays.equals(hits, new int[]{1, 0, 2}),
            "front lead / front heavy / rear heavy " + Arrays.toString(hits));
        System.out.println("PASS lead cleared front target, heavy hit rear target");
    }

    void canticleSalvo() {
        var gun = (ItemTurret)content.block("dp-canticle");
        var salvo = (MultiBulletType)gun.ammoTypes.get(content.item("dp-einsteinium"));
        var laser = salvo.bullets[0];
        check(gun.size == 8 && gun.shoot.firstShotDelay == 60 && gun.ammoTypes.size == 3,
            "expected an 8x8 Canticle with three ammunition types and a 60-tick charge");
        check(salvo.bullets.length == 4, "unexpected Einsteinium shot count");
        var flash = salvo.bullets[1];
        var lead = salvo.bullets[2];
        var heavy = salvo.bullets[3];
        var wither = content.statusEffect("dp-wither");
        check(laser instanceof LaserBulletType && laser.status == wither && !laser.absorbable &&
            laser.damage == 1500 && flash instanceof LaserBulletType && flash.damage == 0 &&
            flash.lifetime == 50 && heavy.damage == 1000 && heavy.splashDamage == 1400 &&
            heavy.splashDamageRadius == 56 && heavy.absorbable,
            "unexpected Canticle stages");

        canticleLead(lead);
        canticleLine(gun, salvo);

        int[] hits = new int[5];
        Events.on(UnitDamageEvent.class, e -> {
            if (e.unit.type != type("lycoris")) return;
            var type = e.bullet.type;
            hits[type == laser ? 0 : type == flash ? 1 : type == lead ? 2 : type == heavy ? 3 : 4]++;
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
            // feed and targeting. The field can now intercept both physical rounds.
            salvo.create(turret, red, turret.x + gun.shootY, turret.y, 0f, -1f, 1f, 1f,
                null, null, unit.x, unit.y);
            check(hits[0] == 1 && unit.getDuration(wither) == 3600 &&
                (bare ? unit.damaged() : unit.shield < field.max), mode + " laser and wither");
            System.out.printf("%s t0 hp=%.1f shield=%.1f wither=%.0f%n", mode,
                unit.health, unit.shield, unit.getDuration(wither));
            Bullet[] tracked = {Groups.bullet.find(b -> b.type == lead), Groups.bullet.find(b -> b.type == heavy)};
            check(tracked[0] != null && tracked[1] != null && Groups.bullet.contains(b -> b.type == flash),
                mode + " missing shot");
            int[] retired = new int[2];
            for (int t = 1; t <= 90; t++) {
                tick();
                for (int i = 0; i < tracked.length; i++) {
                    var b = tracked[i];
                    if (retired[i] != 0 || b.isAdded()) continue;
                    retired[i] = t;
                    float distance = unit.dst(b);
                    check(b.absorbed == active, mode + " stage " + i + " absorption");
                    if (active) {
                        // Check the heavy shell's blast clearance only for the shell. The lead has no splash.
                        float minimum = i == 0 ? boundary - lead.speed - .01f : heavy.splashDamageRadius;
                        check(distance > minimum && distance <= boundary,
                            mode + " stage " + i + " missed interception at " + distance / tilesize + " tiles");
                    }
                }
            }
            check(retired[0] > 0 && retired[0] < lead.lifetime && retired[1] > retired[0] &&
                retired[1] < heavy.lifetime, mode + " shot order " + Arrays.toString(retired));
            check(!Groups.bullet.contains(b -> b.type == flash), mode + " lingering flash");
            check(unit.getDuration(wither) == 3510 && hits[0] == 1, mode + " lost wither");
            // The lead makes one hit. The heavy makes a direct hit and a splash hit.
            check(Arrays.equals(hits, new int[]{1, 0, active ? 0 : 1, active ? 0 : 2, 0}),
                mode + " hit sequence " + Arrays.toString(hits));
            check(bare ? unit.damaged() && unit.shield == 0 : !unit.damaged() && unit.shield > 0,
                mode + " damaged the wrong pool");
            if (shot.mode().equals("shield-only")) shieldOnly = unit.shield;
            if (active && shot.range() == 50) {
                check(unit.shield > shieldOnly + field.regen * 90, "no protection beyond regen");
            }
            System.out.printf("PASS %s t90 hp=%.1f shield=%.1f wither=%.0f hits=%s arrival=%s%n", mode,
                unit.health, unit.shield, unit.getDuration(wither), Arrays.toString(hits), Arrays.toString(retired));
            if (active) {
                int brokenAt = 0;
                for (int t = 91; t <= laser.statusDuration; t++) {
                    tick();
                    if (brokenAt == 0 && unit.shield <= 0) brokenAt = t;
                }
                check(unit.isAdded() && !unit.dead && unit.getDuration(wither) == 0 && unit.shield <= 0 && brokenAt > 90,
                    mode + " expected survival with a depleted field after Wither");
                // Both rounds drain the shield before Wither expires.
                check(unit.health > .85f * unit.maxHealth && unit.health < .87f * unit.maxHealth,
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
            var target = UnitTypes.reign.spawn(blue, turret.x + gun.range + ammo.rangeChange - .5f, turret.y);
            target.controller(new NoAI());
            tick();
            ammo.create(turret, red, x, turret.y, 0f, -1f, 1f, (target.x - x) / ammo.range,
                null, null, target.x, target.y);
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

    // Use the turret's own targeting and lifetime scaling, including the muzzle offset.
    void canticleRange() {
        var gun = (ItemTurret)content.block("dp-canticle");
        var liquid = content.liquid("dp-liquid-doralian");
        var helix = type("canticle-surge-alloy-ammo").weapons.first().bullet;
        record Trial(String item, float range) {}
        for (var trial : new Trial[]{new Trial("surge-alloy", 640), new Trial("dp-einsteinium", 680),
            new Trial("dp-myriad-alloy", 700)}) {
            var item = content.item(trial.item());
            var ammo = gun.ammoTypes.get(item);
            BulletType[] expected = switch (trial.item()) {
                case "surge-alloy" -> new BulletType[]{ammo, helix};
                case "dp-einsteinium" -> {
                    var shots = ((MultiBulletType)ammo).bullets;
                    yield new BulletType[]{shots[0], shots[2], shots[3]};
                }
                default -> {
                    var shots = ((MultiBulletType)ammo).bullets;
                    yield new BulletType[]{shots[0], shots[0].spawnBullets.first().fragBullet, shots[1].fragBullet};
                }
            };
            arena();
            state.tick = 0;
            world.tile(30, 80).setBlock(gun, red);
            world.tile(35, 80).setBlock(Blocks.powerSource, red);
            var turret = (ItemTurret.ItemTurretBuild)world.build(30, 80);
            turret.rotation = 0;
            for (int n = 0; n < gun.maxAmmo && turret.acceptItem(turret, item); n++) turret.handleItem(turret, item);
            int stock = turret.totalAmmo;
            check(stock > 0 && turret.range() == trial.range(), trial.item() + " targeting range");
            var target = UnitTypes.reign.spawn(blue, turret.x + trial.range() + 45, turret.y);
            target.controller(new NoAI());
            target.health = target.maxHealth = 200000;
            int[] hits = new int[expected.length];
            Events.on(UnitDamageEvent.class, e -> {
                if (e.unit != target) return;
                for (int i = 0; i < expected.length; i++) if (e.bullet.type == expected[i]) hits[i]++;
            });
            for (int t = 0; t < 550; t++) {
                if (t == 40) target.set(turret.x + trial.range() - .5f, turret.y);
                turret.liquids.set(liquid, gun.liquidCapacity);
                tick();
                if (t < 40) check(turret.target != target, "out-of-range lock " + trial.item());
                if (Arrays.stream(hits).allMatch(n -> n > 0)) break;
            }
            check(turret.totalAmmo == stock - gun.ammoPerShot && Arrays.stream(hits).allMatch(n -> n > 0),
                trial.item() + " missing damage at range " + trial.range() + " " + Arrays.toString(hits));
            System.out.printf("PASS %s at %.1f tiles, hits %s%n", trial.item(), trial.range() / tilesize, Arrays.toString(hits));
        }
    }
}

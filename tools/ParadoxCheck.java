import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.Mathf;
import arc.math.geom.Geometry;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Arrays;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.bullet.ShrapnelBulletType;
import mindustry.entities.effect.MultiEffect;
import mindustry.entities.effect.ParticleEffect;
import mindustry.entities.part.DrawPart;
import mindustry.entities.part.HaloPart;
import mindustry.entities.part.RegionPart;
import mindustry.entities.part.ShapePart;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.*;
import mindustry.mod.data.*;
import mindustry.type.*;
import mindustry.world.Build;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.defense.OverdriveProjector.OverdriveBuild;
import mindustry.world.blocks.power.ImpactReactor;
import mindustry.world.blocks.power.ImpactReactor.ImpactReactorBuild;
import mindustry.world.blocks.power.NuclearReactor.NuclearReactorBuild;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.draw.DrawBlockParts;
import mindustry.world.draw.DrawGlowRegion;
import mindustry.world.draw.DrawMulti;
import static mindustry.Vars.*;

/**
 * JDK 17, v160.7/8. No map, processors, or live server required.
 * java -Dfile.encoding=UTF-8 -cp server-release.jar tools/ParadoxCheck.java [path/to/assets]
 */
public class ParadoxCheck extends Logic {
    static final int center = 40;
    static final float ratedPower = 63_000f / 60f;
    static final Team ally = Team.sharded, enemy = Team.crux;
    ImpactReactor reactor;
    ImpactReactorBuild core;
    Item operator;
    Liquid steam;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/paradox-test/" + System.nanoTime()));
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
                var test = new ParadoxCheck();
                logic = test;
                netServer = new NetServer();
                test.run(new Fi(args.length == 0 ? "assets" : args[0]));
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    void run(Fi assets) {
        var defs = new Seq<DataAsset>();
        for (var type : ContentAsset.loadableContent) {
            String folder = switch (type) {
                case status -> "statuses";
                case weather -> "weather";
                default -> type.name() + "s";
            };
            for (var f : assets.child("content").child(folder).list(".json")) {
                defs.add(new ContentAsset(f.name(), type, f.readString("UTF-8")));
            }
        }
        for (var f : assets.child("patches").list(".json")) {
            var patch = new PatchAsset(f.readString("UTF-8"));
            patch.setPath(f.name());
            defs.add(patch);
        }
        state.data.load(defs);
        for (var a : state.data.getContent()) check(!a.errored && a.warnings.isEmpty(), a.name + " " + a.warnings);
        for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.name + " " + p.warnings);
        reactor = (ImpactReactor)content.block("dp-paradox-reactor");
        operator = content.item("dp-entangle-operator");
        steam = content.liquid("dp-steam-water");
        check(reactor != null && operator != null && steam != null, "missing reactor or fuel definitions");
        check(reactor.size == 3 && !reactor.canOverdrive && reactor.itemCapacity == 1_000_000_000
            && reactor.liquidCapacity == 240 && reactor.itemDuration == 6, "reactor size, overdrive or buffers");
        var alloy = content.item("dp-myriad-alloy");
        check(alloy != null && Arrays.stream(reactor.requirements).anyMatch(s -> s.item == alloy && s.amount > 0),
            "reactor construction requires Myriad Alloy");
        var collapse = reactor.destroyBullet;
        check(collapse != null && collapse.lifetime == 300, "five-second collapse");
        int radius = ((PowerGenerator)Blocks.thoriumReactor).explosionRadius * tilesize;
        check(collapse.splashDamageRadius == radius, "blast radius differs from thorium reactor");
        check(collapse.splashDamage == ((PowerGenerator)Blocks.thoriumReactor).explosionDamage,
            "base damage differs from thorium reactor");
        var pull = collapse.intervalBullet;
        // LaserBulletType draws a line before applying its colors. Shrapnel uses the same collision path.
        check(pull.fragBullet instanceof ShrapnelBulletType, "expected invisible shrapnel");
        var ray = (ShrapnelBulletType)pull.fragBullet;
        check(pull.fragOffsetMin == pull.fragOffsetMax && pull.fragOffsetMax + ray.length == radius,
            "pull rays do not reach blast edge");
        check(ray.width == 0 && ray.serrations == 0 && ray.fromColor.a == 0 && ray.toColor.a == 0
            && ray.lightOpacity == 0 && ray.hitEffect == Fx.none && ray.despawnEffect == Fx.none,
            "visible pull rays or impact effects");
        check(!ray.hitLarge && ray.impact && ray.knockback == -3f && ray.damage == 4
            && ray.collidesTiles && ray.buildingDamageMultiplier == .75f, "pull ray damage and tile collision");
        check(collapse.intervalDelay == 24 && collapse.bulletInterval == 9 && collapse.intervalBullets == 1
            && pull.fragBullets == 40 && pull.fragSpread * pull.fragBullets == 360, "pull cadence or coverage");
        check(pull.despawnHit && pull.splashDamageRadius == 32 && pull.splashDamage == 24
            && pull.buildingDamageMultiplier == 0, "inner damage must spare structures");
        check(collapse.spawnBullets.size == 1, "expected one infall emitter");
        var emitter = collapse.spawnBullets.first();
        check(!emitter.collides && emitter.damage == 0 && emitter.trailInterval == 8, "infall emitter");
        var streams = ((MultiEffect)emitter.trailEffect).effects;
        check(streams.length == 2, "expected inner and outer infall");
        for (var effect : streams) {
            var stream = (ParticleEffect)effect;
            checkInfallLine(stream);
            check(stream.line && !stream.randLength && stream.length < 0 && stream.baseLength <= radius
                && stream.baseLength + stream.length >= 0 && stream.baseLength + stream.length < 16
                && stream.interp.apply(.5f) < .3f && emitter.lifetime + stream.lifetime <= collapse.lifetime,
                "particles must accelerate inward and finish before detonation");
        }
        checkLights(assets.child("sprites"));
        System.out.printf("Mindustry %d.%d, %d DP definitions and patches%n", Version.build, Version.revision, defs.size);
        generation();
        overdrive();
        itemBuffer();
        bufferedSupply(1);
        bufferedSupply(4);
        cutoff(true);
        cutoff(false);
        dismantle(false);
        dismantle(true);
        destroy(false, true);
        destroy(true, true);
        destroy(true, false);
        chargedInventory();
        pullField();
        structuralDamage();
        compareBlasts();
        blastBoundary();
        System.out.println("PASS paradox reactor");
    }

    // ParticleEffect anchors the line at the infalling head and draws its tail outwards.
    static void checkInfallLine(ParticleEffect p) {
        check(p.lenFrom > 0 && p.lenTo > p.lenFrom && p.strokeTo < p.strokeFrom,
            "infall must stretch and narrow towards the centre");
        check(p.baseLength + p.length + p.lenTo < 40, "infall tail remains outside the full disk");
    }

    // ShapePart uses the circumradius. Project onto an octagon face to measure sprite diameter.
    static void checkSingularity(ShapePart core, RegionPart rim) {
        check(!core.circle && !core.hollow && core.sides == 8 && core.rotation == 22.5f, "core shape");
        check(core.x == 0 && core.y == 0 && core.moveX == 0 && core.moveY == 0, "core must stay centred");
        var params = new DrawPart.PartParams();
        float saved = Time.time;
        try {
            for (float heat : new float[]{0, 0.12f, 0.25f, 0.5f, 0.75f, 1}) {
                params.warmup = heat;
                float low = Float.MAX_VALUE, high = 0;
                float centerRadius = 3.448f * heat;
                float strength = Mathf.clamp((heat - 0.12f) / 0.88f);
                for (int tick = 0; tick < 3600; tick++) {
                    Time.time = tick;
                    float p = core.progress.getClamp(params, core.clampProgress);
                    float radius = Mathf.lerp(core.radius, core.radiusTo, p);
                    float scale = rim.xScl + rim.growX * rim.growProgress.get(params);
                    check(Math.abs(scale * 3.448f - radius) < .001f, "rim detached from singularity");
                    // Keep the original phases while sampling at four times the initial speed.
                    float t = tick * 4f;
                    float pulse = Mathf.sin(t, 3.7f, 0.26f) + Mathf.sin(t + 5, 2.1f, 0.14f)
                        + Mathf.sin(t + 13, 7.9f, 0.08f);
                    check(Math.abs(radius - (centerRadius + 0.124f * strength * pulse)) < 0.001f,
                        "core growth or pulse timing at warmup " + heat + ", tick " + tick);
                    float width = 8 * radius * Mathf.cosDeg(22.5f);
                    low = Math.min(low, width);
                    high = Math.max(high, width);
                }
                check(low >= 0 && high < 27, "core crossed the next pixel on the flat edges");
                if (heat == 0) check(high == 0, "cold socket hidden");
                if (heat <= 0.12f) check(low == high, "cold core pulsed");
                if (heat == 1) {
                    // At 1:1 the diagonal crosses x+y=18 while the axial edges stay on the same pixels.
                    float diagonal = 18 * Mathf.sqrt2;
                    check(low > 25 && low < diagonal && high > diagonal && high < 26, "expected diagonal shimmer");
                }
            }
        } finally {
            Time.time = saved;
        }
    }

    // The headless atlas does not flag missing textures in effects and parts.
    void checkLights(Fi sprites) {
        int forward = 0, reverse = 0, inward = 0, cores = 0, arcs = 0;
        for (var layer : ((DrawMulti)reactor.drawer).drawers) {
            if (layer instanceof DrawBlockParts lines) {
                var params = new DrawPart.PartParams();
                float saved = Time.time;
                var rim = (RegionPart)lines.parts.find(p -> p instanceof RegionPart r && "-rim".equals(r.suffix));
                check(rim != null && !rim.outline && rim.layerOffset > 0 && rim.layerOffset < .005f
                    && rim.xScl == rim.yScl && rim.growX == rim.growY && rim.color.a == 0, "singularity rim");
                checkSprite(sprites, reactor.name + rim.suffix);
                for (var part : lines.parts) {
                    if (part == rim) continue;
                    if (part instanceof ShapePart core) {
                        checkSingularity(core, rim);
                        cores++;
                    }
                    if (part instanceof RegionPart arc) {
                        check("-arc".equals(arc.suffix) && !arc.outline && arc.color.a == 0 && arc.colorTo.a > .8f,
                            "discharge sprite or alpha");
                        checkSprite(sprites, reactor.name + arc.suffix);
                        check(arc.layerOffset > 0 && arc.layerOffset < .01f, "discharge must stay under the core");
                        int lit = 0;
                        float peak = 0;
                        for (int t = 0; t < 360; t++) {
                            Time.time = t;
                            params.warmup = (float)Math.pow(reactor.consPower.usage / reactor.powerProduction, .2);
                            check(arc.progress.get(params) == 0, "early discharge");
                            params.warmup = 1;
                            float alpha = arc.progress.get(params);
                            if (alpha > 0) lit++;
                            peak = Math.max(peak, alpha);
                        }
                        check(peak > .85f && lit < 72, "expected brief discharges");
                        arcs++;
                    }
                    if (!(part instanceof HaloPart ray)) continue;
                    check(ray.tri && ray.haloRadius > ray.haloRadiusTo && ray.radius == 0 && ray.triLength == 0,
                        "inward streak geometry");
                    float peak = 0;
                    for (int t = 0; t < 60; t++) {
                        Time.time = t;
                        params.warmup = 0;
                        check(ray.progress.get(params) == 0, "idle streak visible");
                        params.warmup = 1;
                        peak = Math.max(peak, ray.progress.get(params));
                    }
                    check(peak > .85f, "missing inward travel");
                    inward += ray.shapes;
                }
                Time.time = saved;
            }
            if (!(layer instanceof DrawGlowRegion glow)) continue;
            check(sprites.child("paradox-reactor" + glow.suffix + ".png").exists(), "missing " + glow.suffix);
            if (glow.rotateSpeed > 0) forward++;
            if (glow.rotateSpeed < 0) reverse++;
        }
        check(cores == 1, "expected a single central singularity");
        check(arcs == 2, "expected two diagonal discharges");
        check(inward == 8, "missing compression streaks");
        check(forward == 2 && reverse == 1, "counter-rotating light tracks");
        var field = reactor.destroyBullet;
        for (var part : field.parts) {
            if (part instanceof RegionPart region) checkSprite(sprites, region.name);
        }
        for (var phase : new MultiEffect[]{(MultiEffect)reactor.destroyEffect, (MultiEffect)field.despawnEffect}) {
            for (var effect : phase.effects) {
                if (!(effect instanceof ParticleEffect p)) continue;
                if (p.region.startsWith("dp-")) checkSprite(sprites, p.region);
                if (p.line && p.length < 0) checkInfallLine(p);
            }
        }
    }

    static void checkSprite(Fi sprites, String name) {
        check(name.startsWith("dp-") && sprites.child(name.substring(3) + ".png").exists(), "missing " + name);
    }

    void reset(boolean hot) {
        Time.clear();
        Time.time = 0;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1;
        state.tick = 0;
        Groups.clear();
        Mathf.rand.setSeed(42L);
        state.teams = new Teams();
        state.rules.canGameOver = false;
        state.rules.reactorExplosions = true;
        state.rules.unitCap = 100;
        world.beginMapLoad();
        world.resize(80, 80).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        world.tile(center, center).setBlock(reactor, ally);
        core = (ImpactReactorBuild)world.build(center, center);
        if (hot) {
            // Skip the already tested startup for independent destruction and supply cases.
            core.warmup = core.productionEfficiency = core.power.status = 1f;
            fill();
        }
    }

    void fill() {
        core.items.set(operator, reactor.itemCapacity);
        core.liquids.set(steam, reactor.liquidCapacity);
    }

    void ticks(int count) {
        for (int i = 0; i < count; i++) {
            state.tick += Time.delta;
            Time.update();
            state.teams.updateTeamStats();
            updateEntities();
        }
    }

    Building place(int dx, int dy, mindustry.world.Block block, Team team) {
        var tile = world.tile(center + dx, center + dy);
        tile.setBlock(block, team);
        return tile.build;
    }

    void generation() {
        reset(false);
        check(core.acceptItem(core, operator) && !core.acceptItem(core, Items.blastCompound)
            && core.acceptLiquid(core, steam) && !core.acceptLiquid(core, Liquids.water), "fuel filters");
        place(3, 0, Blocks.batteryLarge, ally).power.status = 1;
        for (int i = 0; i < 1200; i++) {
            fill();
            ticks(1);
        }
        check(core.isValid() && core.power.graph.getBatteryStored() < 1 && core.warmup < .01f
            && Groups.bullet.isEmpty(), "single battery should run flat without collapse");

        reset(false);
        place(3, 0, Blocks.batteryLarge, ally).power.status = 1;
        place(-3, 0, Blocks.batteryLarge, ally).power.status = 1;
        int firstNet = 0, firstArc = 0, full = 0;
        var params = new DrawPart.PartParams();
        var parts = ((DrawBlockParts)((DrawMulti)reactor.drawer).drawers[4]).parts;
        float flashPeak = 0;
        for (int i = 1; i <= 7200; i++) {
            fill();
            ticks(1);
            if (firstNet == 0 && core.getPowerProduction() > reactor.consPower.usage) firstNet = i;
            if (firstNet == 0 || i < firstNet + 9) {
                params.warmup = core.warmup;
                for (var part : parts) {
                    if (!(part instanceof RegionPart arc) || !"-arc".equals(arc.suffix)) continue;
                    float alpha = arc.progress.get(params);
                    if (firstArc == 0 && alpha > 0) firstArc = i;
                    flashPeak = Math.max(flashPeak, alpha);
                }
            }
            if (core.warmup == 1) {
                full = i;
                break;
            }
        }
        check(firstNet > 0 && firstNet < full, "two batteries failed to reach full output");
        check(firstArc >= firstNet && firstArc <= firstNet + 1 && flashPeak > .85f,
            "expected a bright discharge at break-even");
        System.out.printf("PASS break-even at tick %d, first arc at %d, peak %.3f%n", firstNet, firstArc, flashPeak);
        fill();
        // Feed at the rated throughput and account for the change in stored fuel.
        int delivered = 0;
        for (int i = 0; i < 60; i++) {
            ticks(1);
            check(core.warmup == 1, "reactor cooled despite a steady fuel supply");
            if (core.acceptItem(core, operator)) {
                core.handleItem(core, operator);
                delivered++;
            }
        }
        int usedItems = reactor.itemCapacity + delivered - core.items.get(operator);
        float usedSteam = reactor.liquidCapacity - core.liquids.get(steam);
        check(usedItems == 60 && usedSteam == 120, "expected 60 operators and 120 steam/s");
        check(core.getPowerProduction() == ratedPower && reactor.consPower.requestedPower(core) == 105
            && Mathf.equal(core.power.graph.getPowerBalance(), 945, .01f), "expected 63000 gross and 56700 net power/s");
        System.out.printf("PASS startup: one battery depleted, two net positive at %.2fs, full at %.2fs, "
            + "%d operators + %.0f steam/s, net %.0f/s%n", firstNet / 60f, full / 60f,
            usedItems, usedSteam, core.power.graph.getPowerBalance() * 60);
    }

    void overdrive() {
        reset(true);
        var control = place(-4, 0, Blocks.mechanicalDrill, ally);
        var projector = (OverdriveBuild)place(0, 4, Blocks.overdriveProjector, ally);
        projector.heat = projector.efficiency = 1;
        projector.charge = 1000;
        projector.updateTile();
        check(control.timeScale() > 1 && core.timeScale() == 1, "overdrive should affect the drill alone");
        ticks(60);
        check(core.getPowerProduction() == ratedPower && core.items.get(operator) == reactor.itemCapacity - 60
            && core.liquids.get(steam) == reactor.liquidCapacity - 120, "overdrive changed output or fuel use");
        System.out.println("PASS overdrive affects a nearby drill, reactor remains at 63000 power/s");
    }

    void itemBuffer() {
        reset(true);
        check(!core.acceptItem(core, operator), "full buffer still accepts operators");
        core.consume();
        check(core.items.get(operator) == reactor.itemCapacity - 6 && core.acceptItem(core, operator)
            && core.acceptStack(operator, 12, null) == 6, "wrong free space after consumption");
        core.handleStack(operator, 6, null);
        check(core.items.get(operator) == reactor.itemCapacity && core.items.total() == reactor.itemCapacity,
            "operator count overflow");
        System.out.println("PASS operator buffer at capacity");
    }

    void bufferedSupply(int delta) {
        reset(true);
        // At 5 FPS a frame spans 12 nominal ticks, but vanilla caps each update at 4.
        // Test deliveries every 12 simulation ticks at both normal and capped delta.
        // Use a small working stock, not a prefilled billion-item reactor.
        int stock = Math.min(120, reactor.itemCapacity);
        core.items.set(operator, stock);
        Time.setDeltaProvider(() -> delta);
        for (int batch = 0; batch < 50; batch++) {
            for (int t = 0; t < 12; t += delta) {
                ticks(1);
                check(core.warmup == 1 && core.getPowerProduction() == ratedPower, "lost output between deliveries");
            }
            check(core.liquids.get(steam) == reactor.liquidCapacity - 24, "unexpected steam use per delivery");
            // Item timers fire at most once per update. Top up only the amount actually used.
            core.items.add(operator, Math.min(12, stock - core.items.get(operator)));
            core.liquids.add(steam, 24);
        }
        ticks(108 / delta);
        check(core.warmup == 1 && core.getPowerProduction() == ratedPower && core.liquids.get(steam) == 24,
            "lost output during the 108-tick supply gap");
        System.out.printf("PASS 50 deliveries 12 ticks apart + 108 ticks without fuel delivery, delta=%d%n", delta);
    }

    void cutoff(boolean cutSteam) {
        reset(true);
        if (cutSteam) core.liquids.set(steam, 0);
        else core.items.set(operator, 0);
        ticks(1);
        check(core.warmup < 1 && core.warmup > .9f, "lost supply should cool gradually");
        ticks(299);
        check(core.isValid() && core.health == core.maxHealth && core.warmup < .05f
            && core.getPowerProduction() < .01f && Groups.bullet.isEmpty(), "cutoff caused damage or kept generating");
        System.out.println("PASS safe cooldown after loss of " + (cutSteam ? "steam" : "operators"));
    }

    Unit spawn(UnitType type, Team team, float dx, float dy) {
        var u = type.spawn(team, core.x + dx, core.y + dy);
        u.controller(new NoAI());
        return u;
    }

    void dismantle(boolean hot) {
        reset(hot);
        var builder = spawn(UnitTypes.alpha, ally, 0, 72);
        var guard = spawn(UnitTypes.mace, ally, -32, 0);
        var wall = place(2, 0, Blocks.thoriumWall, ally);
        ticks(3);
        Build.beginBreak(builder, ally, center, center);
        check(world.build(center, center) instanceof ConstructBlock.ConstructBuild, "did not start dismantling");
        ConstructBlock.deconstructFinish(world.tile(center, center), reactor, builder);
        check(world.build(center, center) == null && Groups.bullet.isEmpty(), "dismantling triggered a bullet");
        ticks((int)reactor.destroyBullet.lifetime + 20);
        check(wall.health == wall.maxHealth && guard.health == guard.maxHealth
            && Mathf.equal(guard.x, core.x - 32, .01f), "dismantling triggered a collapse");
        System.out.println("PASS safe dismantling, hot=" + hot);
    }

    void chargedInventory() {
        reset(true);
        // Damage from stored charge precedes the delayed blast and scales with actual stock.
        var target = spawn(UnitTypes.flare, ally, 24, 24);
        target.maxHealth = target.health = 10000;
        ticks(3);
        core.damage(core.maxHealth * 2);
        ticks(60);
        check(target.health < 0 && Groups.bullet.count(b -> b.type == reactor.destroyBullet) == 1,
            "expected lethal discharge before the collapse expires");
        ticks((int)reactor.destroyBullet.lifetime - 60 + 1);
        check(Groups.bullet.count(b -> b.type == reactor.destroyBullet) == 0, "charged field never expired");
        System.out.println("PASS full inventory discharges before the delayed blast");
    }

    void destroy(boolean hot, boolean explosions) {
        reset(hot);
        // Keep the original working stock so that the targets survive the initial lightning.
        if (hot) core.items.set(operator, 15);
        state.rules.reactorExplosions = explosions;
        var left = spawn(UnitTypes.mace, ally, -32, 0);
        var right = spawn(UnitTypes.mace, enemy, 32, 0);
        var air = spawn(UnitTypes.flare, ally, 24, 24);
        // Keep all three targets alive through the inner damage to isolate the final blast.
        left.maxHealth = left.health = right.maxHealth = right.health = 10000;
        air.maxHealth = air.health = 10000;
        var far = spawn(UnitTypes.flare, enemy, 0, -176);
        var blueWall = place(0, 2, Blocks.thoriumWall, ally);
        var redWall = place(0, -2, Blocks.thoriumWall, enemy);
        var farWall = place(22, 0, Blocks.thoriumWall, enemy);
        ticks(3);
        core.damage(core.maxHealth * 2);
        check(!core.isValid() && Groups.bullet.count(b -> b.type == reactor.destroyBullet && b.team == Team.derelict) == 1,
            "expected a single neutral collapse field");
        ticks((int)reactor.destroyBullet.lifetime - 3);
        check(left.dst(core) < 32 && right.dst(core) < 32 && air.isValid() && air.dst(core) < 33,
            "field did not pull both teams, ground and air");
        float blueBefore = blueWall.health, redBefore = redWall.health;
        float leftBefore = left.health, rightBefore = right.health;
        check(leftBefore < left.maxHealth && rightBefore < right.maxHealth, "no damage during collapse");
        ticks(25);
        check(blueWall.health < blueBefore && redWall.health < redBefore
            && left.health < leftBefore && right.health < rightBefore, "missing delayed damage to either team");
        check(farWall.health == farWall.maxHealth && far.health == far.maxHealth && Mathf.equal(far.dst(core), 176, .01f),
            "collapse reached distant target");
        check(Groups.bullet.count(b -> b.type == reactor.destroyBullet) == 0, "field never expired");
        System.out.printf("PASS destruction hot=%b reactorExplosions=%b, delayed damage ally/enemy "
            + "units=%.1f/%.1f walls=%.1f/%.1f%n", hot, explosions, leftBefore - left.health,
            rightBefore - right.health, blueBefore - blueWall.health, redBefore - redWall.health);
    }

    // Stationary targets from both teams. Measure before the final blast.
    void pullField() {
        for (var type : new UnitType[]{UnitTypes.flare, UnitTypes.mace, UnitTypes.fortress}) {
            float distance = 0, damage = 0;
            int count = 0;
            for (int seed = 42; seed < 46; seed++) {
                reset(false);
                Mathf.rand.setSeed(seed);
                Unit[] ring = new Unit[16];
                for (int i = 0; i < ring.length; i++) {
                    float angle = (i + .113f) * 360 / ring.length;
                    ring[i] = spawn(type, i % 2 == 0 ? ally : enemy,
                        Mathf.cosDeg(angle) * 16 * tilesize, Mathf.sinDeg(angle) * 16 * tilesize);
                    ring[i].health = ring[i].maxHealth = 10000;
                }
                ticks(3);
                core.damage(core.maxHealth * 2);
                ticks((int)reactor.destroyBullet.lifetime - 3);
                for (var unit : ring) {
                    float dst = unit.dst(core) / tilesize;
                    check(dst < 16 && unit.health < unit.maxHealth, "missed pull or ejected " + type + " at " + dst);
                    distance += dst;
                    damage += unit.maxHealth - unit.health;
                    count++;
                }
            }
            System.out.printf("Pull %s at 16 tiles: mean distance %.2f, mean damage %.2f (n=%d)%n",
                type.name, distance / count, damage / count, count);
            check(distance / count < (type == UnitTypes.fortress ? 12 : 7), "weak pull: " + type);
        }
    }

    // Isolate the rays from stored charge, the final blast and neighbouring explosions.
    void structuralDamage() {
        reset(false);
        var near = place(5, 0, Blocks.conveyor, ally);
        var far = place(0, 12, Blocks.conveyor, enemy);
        var wall = place(-5, 0, Blocks.copperWall, enemy);
        var outside = place(0, -21, Blocks.conveyor, ally);
        core.damage(core.maxHealth * 2);
        int nearTick = 0, farTick = 0;
        for (int tick = 1; tick < reactor.destroyBullet.lifetime; tick++) {
            ticks(1);
            if (nearTick == 0 && !near.isValid()) nearTick = tick;
            if (farTick == 0 && !far.isValid()) farTick = tick;
        }
        System.out.printf("Pull rays at 5/12 tiles: conveyors lost on ticks %d/%d, wall HP %.1f/%.1f%n",
            nearTick, farTick, wall.health, wall.maxHealth);
        check(nearTick > 25 && farTick > nearTick, "expected staggered damage before detonation");
        check(wall.isValid() && wall.health < wall.maxHealth, "wall should withstand the rays");
        check(outside.health == outside.maxHealth, "ray hit an out-of-range building");
    }

    void blastBoundary() {
        reset(false);
        core.damage(core.maxHealth * 2);
        ticks((int)reactor.destroyBullet.lifetime - 1);
        var inside = spawn(UnitTypes.dagger, enemy, 151, 0);
        var outside = spawn(UnitTypes.dagger, enemy, 0, -160);
        ticks(12);
        check(inside.health < inside.maxHealth && outside.health == outside.maxHealth, "19-tile blast boundary");
    }

    // Suppress only fire and fireballs in the reference to isolate the primary blast.
    void compareBlasts() {
        var thorium = (PowerGenerator)Blocks.thoriumReactor;
        float ignition = thorium.explosionIgnitionChance;
        int fireballs = thorium.explosionFireballs;
        try {
            thorium.explosionIgnitionChance = 0;
            thorium.explosionFireballs = 0;
            float[] reference = blastDamage(true);
            float[] actual = blastDamage(false);
            System.out.println("Thorium / paradox at 3, 10, 18, 20 tiles (units, then walls): "
                + Arrays.toString(reference) + " / " + Arrays.toString(actual));
            for (int i = 0; i < actual.length; i++) {
                check(Mathf.equal(reference[i], actual[i], 0.01f * reference[i] + .01f), "primary blast mismatch at " + i);
                check(i % 4 == 3 ? actual[i] == 0 : actual[i] > 0, "blast boundary at " + i);
            }
        } finally {
            thorium.explosionIgnitionChance = ignition;
            thorium.explosionFireballs = fireballs;
        }
    }

    float[] blastDamage(boolean reference) {
        reset(false);
        if (!reference) {
            core.damage(core.maxHealth * 2);
            // Add the targets after the last pull and before the blast.
            ticks((int)reactor.destroyBullet.lifetime - 1);
        }
        int[] radii = {3, 10, 18, 20};
        Unit[] units = new Unit[radii.length];
        Building[] walls = new Building[radii.length];
        for (int i = 0; i < radii.length; i++) {
            // Separate rays so that the nearer walls cannot shield the outer ones.
            int dx = Geometry.d4x(i) * radii[i];
            int dy = Geometry.d4y(i) * radii[i];
            Team team = i < 2 ? ally : enemy;
            units[i] = spawn(UnitTypes.flare, team, dx * tilesize, dy * tilesize);
            walls[i] = place(dx, dy, Blocks.thoriumWall, team);
            units[i].health = units[i].maxHealth = 10000;
            walls[i].health = walls[i].maxHealth = 10000;
        }
        if (reference) {
            ticks(2); // Register the new units in their teams' spatial indexes before detonation.
            var nuke = (NuclearReactorBuild)place(0, 0, Blocks.thoriumReactor, ally);
            nuke.heat = .75f;
            check(nuke.shouldExplode(), "cold reference");
            nuke.damage(nuke.maxHealth * 2);
        }
        ticks(12);
        float[] damage = new float[radii.length * 2];
        for (int i = 0; i < radii.length; i++) {
            damage[i] = units[i].maxHealth - units[i].health;
            damage[i + radii.length] = walls[i].maxHealth - walls[i].health;
        }
        return damage;
    }
}

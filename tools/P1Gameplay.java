import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Arrays;
import mindustry.ClientLauncher;
import mindustry.content.*;
import mindustry.entities.effect.MultiEffect;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.mod.data.*;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.power.NuclearReactor;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;

import static mindustry.Vars.*;

/** Run with a v160.8 desktop jar on the classpath, passing baseline and candidate asset ZIPs. */
public class P1Gameplay extends ClientLauncher {
    private static String[] paths;
    private int frame;
    private int run;
    private Unit witness, single;

    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected baseline.zip candidate.zip");
        paths = args;
        System.setProperty("mindustry.data.dir", "dist/p1/game-home");
        var config = new SdlConfig();
        config.width = 960;
        config.height = 540;
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new P1Gameplay(), config);
    }

    static void loadAssets(String path) {
        var root = new ZipFi(new Fi(path));
        var assets = new Seq<DataAsset>();
        for (var kind : DataAssetType.all) {
            var dir = root.child(kind.folder);
            if (!dir.exists()) continue;
            dir.walk(file -> {
                if (!kind.extensions.contains(file.extension())) return;
                if (kind == DataAssetType.content) {
                    for (var type : ContentAsset.loadableContent) {
                        String folder = switch (type) {
                            case status -> "statuses";
                            case weather -> "weather";
                            default -> type.name() + "s";
                        };
                        if (folder.equals(file.parent().name())) {
                            assets.add(new ContentAsset(file.name(), type, file.readString()));
                            return;
                        }
                    }
                    throw new AssertionError(file);
                }
                var asset = kind.create();
                asset.readFromZip(file.absolutePath().substring(dir.absolutePath().length() + 1), file);
                assets.add(asset);
            });
        }
        state.data.load(assets);
        for (var asset : state.data.getContent()) {
            if (asset.errored) throw new AssertionError(asset.name);
        }
        System.out.println("PACK " + path + " " + assets.size);
    }

    static void loadPack(String path) {
        loadAssets(path);
        world.beginMapLoad();
        world.resize(256, 256).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        Time.delta = 1;
    }

    static void check(boolean condition, String name) {
        if (!condition) throw new AssertionError(name);
    }

    static void menus() throws ReflectiveOperationException {
        var placement = ui.hudfrag.blockfrag;
        var byCategory = placement.getClass().getDeclaredMethod("getUnlockedByCategory", mindustry.type.Category.class);
        byCategory.setAccessible(true);
        var melter = content.block("dp-doralian-melter");
        var heater = content.block("dp-micro-electricity-heater");
        for (var block : new mindustry.world.Block[]{melter, heater}) {
            var list = (Seq<?>)byCategory.invoke(placement, block.category);
            boolean shown = list.contains(entry -> entry == block);
            System.out.println("RESULT menu " + block + " " + shown);
            check(shown == (block == melter), block.name);
        }
        state.set(mindustry.core.GameState.State.playing);
        ui.database.show();
        var icon = ui.database.find(e -> e instanceof arc.scene.ui.Image image
            && image.getDrawable() instanceof arc.scene.style.TextureRegionDrawable drawable
            && drawable.getRegion() == melter.uiIcon);
        System.out.println("RESULT database " + icon);
        ui.database.hide(null);
        state.set(mindustry.core.GameState.State.menu);
        check(icon != null && melter.uiIcon.found(), "melter database icon");
    }

    // Alternate which frame goes first to reduce bias from GPU clock changes.
    static double drawFrame(mindustry.entities.Effect[] effects, int count, int tick) {
        long start = System.nanoTime();
        Draw.flush();
        Gl.clearColor(.10f, .13f, .18f, 1);
        Gl.clear(Gl.colorBufferBit);
        Draw.proj(-1200, -675, 2400, 1350);
        Draw.reset();
        for (int i = 0; i < count; i++) {
            for (int j = 0; j < effects.length; j++) {
                var e = effects[j];
                if (tick < e.lifetime) {
                    e.render(100*i + j, Color.white, tick, e.lifetime, 0, 20*i, 20*i, null);
                }
            }
        }
        Draw.flush();
        Gl.finish();
        return (System.nanoTime() - start) / 1e6;
    }

    static void profile(String name, mindustry.entities.Effect effect) {
        var layers = ((MultiEffect)effect).effects;
        for (var e : layers) e.init();
        Draw.sort(true);
        for (int count : new int[]{1, 4}) {
            double[] samples = new double[10800];
            double[] excess = new double[60];
            int high = -1, recovery = -1, consecutive = 0;
            for (int tick = -90; tick < samples.length; tick++) {
                int t = Math.max(0, tick);
                Time.time = t;
                double empty = t % 2 == 0 ? drawFrame(layers, 0, t) : 0;
                double sample = drawFrame(layers, count, t);
                if (t % 2 != 0) empty = drawFrame(layers, 0, t);
                if (tick < 0) continue;
                samples[t] = sample;
                excess[t % 60] = sample - empty;
                if (t % 60 != 59) continue;
                Arrays.sort(excess);
                if ((excess[29] + excess[30]) / 2 > 0.01) {
                    if (high < 0) high = t / 60;
                    consecutive = 0;
                } else if (high >= 0 && ++consecutive == 3 && recovery < 0) {
                    recovery = t / 60 - 2;
                }
            }
            Arrays.sort(samples);
            System.out.printf(java.util.Locale.ROOT, "PROFILE %s x%d mean %.4f p95 %.4f firstHigh %d recovery %d%n",
                name, count, Arrays.stream(samples).average().orElseThrow(), samples[10259], high, recovery);
        }
        Draw.sort(false);
    }

    static void production() {
        var trans = (GenericCrafter)content.block("dp-atomic-transmutator");
        var exchange = (GenericCrafter)content.block("dp-heat-exchanger");
        world.tile(10, 10).setBlock(trans, Team.sharded);
        world.tile(30, 10).setBlock(exchange, Team.sharded);
        world.tile(28, 10).setBlock(Blocks.electricHeater, Team.sharded, 0);
        var heater = (HeatProducerBuild)world.build(28, 10);
        var a = world.build(10, 10);
        var b = world.build(30, 10);
        var thorium = content.item("dp-crystal-thorium");
        var es = content.item("dp-einsteinium");
        int titanium = 0, einsteinium = 0, first = 0;
        double steamA = 0, steamB = 0;
        heater.heat = 8;
        b.updateTile();
        for (int i = 1; i <= 6000; i++) {
            Time.time = i;
            a.power.status = 1;
            a.items.set(thorium, 2);
            a.items.set(Items.lead, 1);
            b.liquids.set(Liquids.water, 5);
            a.updateConsumption();
            b.updateConsumption();
            a.updateTile();
            b.updateTile();
            titanium += a.items.get(Items.titanium);
            einsteinium += a.items.get(es);
            if (first == 0 && titanium > 0) first = i;
            steamA += a.liquids.get(trans.outputLiquid.liquid);
            steamB += b.liquids.get(exchange.outputLiquid.liquid);
            a.items.clear();
            a.liquids.clear();
            b.liquids.clear();
        }
        b.liquids.set(exchange.outputLiquid.liquid, exchange.liquidCapacity);
        b.liquids.set(Liquids.water, 5);
        b.updateConsumption();
        b.updateTile();
        float blocked = b.efficiency;
        b.liquids.set(exchange.outputLiquid.liquid, 0);
        b.updateConsumption();
        b.updateTile();
        check(blocked == 0 && b.liquids.get(exchange.outputLiquid.liquid) == 0.4f, "backpressure");
        check(first == 301 && titanium == 57 && einsteinium == 19, "item production");
        check(Math.abs(steamA - 1200) < 0.01 && Math.abs(steamB - 2400) < 0.01, "steam production");
        System.out.println("RESULT blockage " + blocked + " resumed " + b.liquids.get(exchange.outputLiquid.liquid));
        System.out.printf("RESULT production %d %d %d %.3f %.3f heat %.1f%n",
            first, titanium, einsteinium, steamA, steamB, ((HeatCrafterBuild)b).heat);
    }

    static Unit target(float x, float y) {
        var unit = UnitTypes.flare.spawn(Team.crux, x, y);
        unit.health = unit.maxHealth = 4000000f;
        unit.armor = 0;
        state.teams.updateTeamStats();
        Groups.unit.updatePhysics();
        return unit;
    }

    static void damage() {
        var missile = content.unit("dp-meridian-missile-oblivion").weapons.first().bullet;
        var unit = target(400, 400);
        var bullet = Bullet.create();
        bullet.type = missile;
        bullet.team = Team.sharded;
        bullet.set(400, 400);
        missile.createSplashDamage(bullet, 400, 400);
        var status = content.statusEffect("dp-wither");
        System.out.println("RESULT missile " + (unit.maxHealth - unit.health) + " wither " + unit.getDuration(status));
        check(unit.maxHealth - unit.health == 1961000 && unit.getDuration(status) == 480, "missile");
        unit.remove();
    }

    static NuclearReactor.NuclearReactorBuild placeReactor(int x, int y) {
        var reactor = (NuclearReactor)content.block("dp-spc-thorium-reactor");
        var tile = world.tile(x, y);
        tile.setBlock(reactor, Team.sharded);
        var build = (NuclearReactor.NuclearReactorBuild)tile.build;
        build.items.set(reactor.fuelItem, 10);
        build.heat = 0.95f;
        build.productionEfficiency = 1;
        check(build.shouldExplode(), "cold reactor");
        return build;
    }

    void chain() {
        for (int i = 0; i < 4; i++) placeReactor(150 + 6*i, 150);
        var alone = placeReactor(50, 180);
        single = target(404, 1492);
        witness = target(1204, 1252);
        alone.kill();
        world.build(150, 150).kill();
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            if (frame == 0) {
                logic.reset();
                loadPack(paths[run]);
                menus();
                profile("missile", content.unit("dp-meridian-missile-oblivion").weapons.first().bullet.despawnEffect);
                profile("reactor", ((PowerGenerator)content.block("dp-spc-thorium-reactor")).explodeEffect);
                production();
                damage();
                chain();
            }
            Time.update();
            if (++frame == 100) {
                int dead = 0;
                for (int i = 0; i < 4; i++) if (world.build(150 + 6*i, 150) == null) dead++;
                System.out.println("RESULT single " + (single.maxHealth - single.health));
                System.out.println("RESULT reactors " + dead + " damage " + (witness.maxHealth - witness.health));
                check(dead == 4, "incomplete chain");
                check(single.maxHealth - single.health == 12847.75f, "single reactor");
                check(witness.maxHealth - witness.health == 43132.5f, "reactor chain");
                frame = 0;
                if (++run == paths.length) System.exit(0);
            }
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

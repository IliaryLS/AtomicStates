import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Gl;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.DataAsset;
import mindustry.mod.data.DataAssetType;
import mindustry.world.Block;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.blocks.production.AttributeCrafter.AttributeCrafterBuild;

import static mindustry.Vars.*;

/** JDK 17, Mindustry v160.8 desktop. Pass an assets directory or editor ZIP, then an output directory. */
public class MantleDrillCheck extends ClientLauncher {
    static final int pitch = 224, width = 4 * pitch, height = 2 * pitch;
    static Fi input, out;

    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected assets or pack.zip, then output directory");
        input = new Fi(args[0]);
        out = new Fi(args[1]);
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        new SdlApplication(new MantleDrillCheck(), cfg);
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
    }

    static void near(float value, float expected, String name) {
        check(Math.abs(value - expected) < .001f, name + " expected " + expected + ", got " + value);
    }

    static Block load() {
        Fi root = input.isDirectory() ? input : new ZipFi(input);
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
                        if (file.parent().name().equals(folder)) {
                            assets.add(new ContentAsset(file.name(), type, file.readString("UTF-8")));
                            return;
                        }
                    }
                    throw new AssertionError(file);
                }
                var a = kind.create();
                a.readFromZip(file.absolutePath().substring(dir.absolutePath().length() + 1).replace('\\', '/'), file);
                assets.add(a);
            });
        }
        state.data.load(assets);
        for (var a : state.data.getContent()) check(!a.errored, a.name);
        for (var p : state.data.getPatches()) check(!p.error, p.name);
        world.beginMapLoad();
        world.resize(48, 48).fill();
        for (var t : world.tiles) t.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        Time.delta = 1;
        Block b = content.block("dp-mantle-drill");
        check(b != null && b.size == 3 && b.description != null, "Mantle Drill");
        check(b.fullIcon.found() && b.uiIcon.found(), "icons");
        b.fullIcon.texture.setFilter(TextureFilter.nearest);
        b.uiIcon.texture.setFilter(TextureFilter.nearest);
        for (var suffix : new String[]{"", "-top", "-liquid", "-rotator", "-icon", "-top-icon", "-full"}) {
            var region = Core.atlas.find(b.name + suffix);
            check(region.found() && region.width == 96 && region.height == 96, b.name + suffix);
            region.texture.setFilter(TextureFilter.nearest);
        }
        System.out.printf("ASSETS %s count=%d block=%s layers=7 ui=%d full=%d%n",
            input, assets.size, b.localizedName, b.uiIcon.width, b.fullIcon.width);
        return b;
    }

    // 8 screen pixels per world unit equals 2x the native 32 pixels per tile.
    static void center(float x, float y, int col, int row) {
        Draw.flush();
        Draw.reset();
        Draw.proj(x - (col + .5f) * pitch / 8, y - (row + .5f) * pitch / 8, width / 8f, height / 8f);
    }

    static void preview(Block block) {
        var tile = world.tile(10, 10);
        tile.setBlock(block, Team.sharded);
        var b = (AttributeCrafterBuild)tile.build;
        var plan = new BuildPlan(tile.x, tile.y, 0, block);
        Gl.clearColor(.125f, .127f, .165f, 1);
        Gl.clear(Gl.colorBufferBit);
        Time.time = 0;
        center(b.x, b.y, 0, 1);
        Draw.rect(block.uiIcon, b.x, b.y, 24, 24);
        center(plan.drawx(), plan.drawy(), 1, 1);
        block.drawPlanRegion(plan, new Seq<>());
        center(b.x, b.y, 2, 1);
        b.draw();
        center(b.x, b.y, 3, 1);
        b.warmup = b.efficiency = b.power.status = 1;
        b.liquids.set(Liquids.slag, block.liquidCapacity / 2);
        b.draw();
        b.liquids.set(Liquids.slag, block.liquidCapacity);
        for (int col = 0; col < 4; col++) {
            center(b.x, b.y, col, 0);
            Time.time = b.totalProgress = col * 9;
            b.draw();
        }
        Draw.flush();
        ScreenUtils.saveScreenshot(out.child("mantle-drill.png"));
    }

    static void step(AttributeCrafterBuild b) {
        Time.time++;
        state.updateId++;
        b.power.status = 1;
        b.update();
    }

    static AttributeCrafterBuild drill(Block block, int x, int y, Block floor, int count) {
        for (int i = 0; i < count; i++)
            world.tile(x - 1 + i % 3, y - 1 + i / 3).setFloor(floor.asFloor());
        var tile = world.tile(x, y);
        tile.setBlock(block, Team.sharded);
        return (AttributeCrafterBuild)tile.build;
    }

    static void production(Block block, int x, Block floor, int count, float perSecond) {
        var b = drill(block, x, 20, floor, count);
        var steam = content.liquid("dp-steam-water");
        near(b.efficiencyMultiplier(), perSecond / 18f, "heat multiplier");
        b.liquids.set(steam, 40);
        // At 54/s, two seconds exceed the 80-unit tank. Meter the outflow each tick.
        float slag = 0;
        for (int i = 0; i < 120; i++) {
            step(b);
            slag += b.liquids.get(Liquids.slag);
            b.liquids.set(Liquids.slag, 0);
        }
        float used = 40 - b.liquids.get(steam);
        near(used, 12, "steam");
        near(slag, 2 * perSecond, "slag");
        b.power.status = 0;
        b.update();
        near(b.liquids.get(steam), 40 - used, "no power: steam");
        near(b.liquids.get(Liquids.slag), 0, "no power: slag");
        b.liquids.set(steam, 0);
        for (int i = 0; i < 120; i++) step(b);
        near(b.liquids.get(Liquids.slag), 0, "no steam");
        near(b.warmup, 0, "stopped");
        b.liquids.set(steam, 1);
        b.liquids.set(Liquids.slag, block.liquidCapacity);
        step(b);
        near(b.liquids.get(steam), 1, "full tank");
        b.liquids.set(Liquids.slag, 0);
        step(b);
        near(b.liquids.get(Liquids.slag), perSecond / 60f, "restart");
        System.out.printf("PRODUCTION %s x%d steam/s=%.3f slag/s=%.3f cutoff/full/restart OK%n",
            floor.name, count, used / 2, slag / 2);
    }

    // Supply all inputs except slag. Three adjacent smelters draw only from this drill.
    static void threeSmelters(Block block) {
        var b = drill(block, 24, 35, Blocks.magmarock, 9);
        var steam = content.liquid("dp-steam-water");
        var melt = content.liquid("dp-liquid-doralian");
        var smelter = content.block("dp-phase-quench-smelter");
        int[][] anchors = {{20, 34}, {27, 34}, {23, 38}};
        var furnaces = new Building[anchors.length];
        for (int i = 0; i < furnaces.length; i++) {
            var tile = world.tile(anchors[i][0], anchors[i][1]);
            tile.setBlock(smelter, Team.sharded);
            furnaces[i] = tile.build;
            check(b.proximity.contains(tile.build), "smelter adjacency");
        }
        int[] items = new int[furnaces.length];
        // Allow 10 seconds for slag distribution, then count all outputs for 30 seconds.
        for (int tick = 0; tick < 2400; tick++) {
            b.liquids.set(steam, 1);
            step(b);
            for (int i = 0; i < furnaces.length; i++) {
                var f = furnaces[i];
                f.power.status = 1;
                f.liquids.set(melt, 1);
                f.items.clear();
                f.items.add(Items.surgeAlloy, 1);
                f.update();
                if (tick >= 600) {
                    items[i] += f.items.total() - f.items.get(Items.surgeAlloy);
                }
            }
        }
        for (int i = 0; i < furnaces.length; i++) {
            System.out.printf("SMELTER %d outputs/30s=%d remaining slag=%.4f%n",
                i, items[i], furnaces[i].liquids.get(Liquids.slag));
            check(items[i] == 75, "sustained full throughput");
        }
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            Block block = load();
            preview(block);
            near(block.consPower.usage, 7.5f, "power");
            near(((AttributeCrafter)block).maxBoost, 2f, "terrain bonus cap");
            production(block, 6, Blocks.stone, 0, 18);
            production(block, 12, Blocks.hotrock, 9, 42);
            production(block, 18, Blocks.magmarock, 1, 22);
            production(block, 24, Blocks.magmarock, 3, 30);
            production(block, 30, Blocks.magmarock, 6, 42);
            production(block, 36, Blocks.magmarock, 9, 54);
            production(block, 42, Blocks.hotrock, 3, 26);
            threeSmelters(block);
            System.out.println("PASS Mantle Drill");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

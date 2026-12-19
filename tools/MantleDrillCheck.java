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
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.DataAsset;
import mindustry.mod.data.DataAssetType;
import mindustry.world.Block;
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

    static void production(Block block, int x, Block floor) {
        var tile = world.tile(x, 20);
        for (int i = x - 1; i <= x + 1; i++) {
            for (int j = 19; j <= 21; j++) world.tile(i, j).setFloor(floor.asFloor());
        }
        tile.setBlock(block, Team.sharded);
        var b = (AttributeCrafterBuild)tile.build;
        var steam = content.liquid("dp-steam-water");
        float factor = b.efficiencyMultiplier();
        check(floor == Blocks.stone ? factor == 1 : factor > 1 && factor <= 2, "heat bonus");
        b.liquids.set(steam, 40);
        for (int i = 0; i < 120; i++) step(b);
        float used = 40 - b.liquids.get(steam);
        float slag = b.liquids.get(Liquids.slag);
        near(used, 12, "steam");
        near(slag, 36 * factor, "slag");
        b.liquids.set(steam, 0);
        for (int i = 0; i < 120; i++) step(b);
        near(b.liquids.get(Liquids.slag), slag, "no steam");
        near(b.warmup, 0, "stopped");
        b.liquids.set(steam, 1);
        b.liquids.set(Liquids.slag, block.liquidCapacity);
        step(b);
        near(b.liquids.get(steam), 1, "full tank");
        b.liquids.set(Liquids.slag, 0);
        step(b);
        near(b.liquids.get(Liquids.slag), .3f * factor, "restart");
        System.out.printf("PRODUCTION floor=%s multiplier=%.3f ticks=120 steam=%.4f slag=%.4f, cutoff/full/restart OK%n",
            floor.name, factor, used, slag);
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            Block block = load();
            preview(block);
            production(block, 20, Blocks.stone);
            production(block, 30, Blocks.magmarock);
            System.out.println("PASS Mantle Drill");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

import arc.Core;
import arc.graphics.Color;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.GlyphLayout;
import arc.struct.Seq;
import arc.util.Align;
import arc.util.ScreenUtils;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.ui.Fonts;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import static mindustry.Vars.*;

/** v160.8. Run with the same two arguments as P1EditorRoundTrip. */
public class BoilerRotationCheck extends P1EditorRoundTrip {
    static final int side = 128;
    static final String[] directions = {"右", "上", "左", "下"};
    static final String[] states = {"放置预览", "待机", "升温", "满载"};

    public static void main(String[] args) {
        ids = new String[]{"combustion-boiler"};
        launch(args, BoilerRotationCheck::new, false);
    }

    static void label(String text, float x, float y, String color) {
        Draw.flush();
        Draw.reset();
        Draw.proj(0, 0, 1280, 720);
        var font = Fonts.def;
        var layout = new GlyphLayout(font, text, Color.valueOf(color), 0, Align.left, false);
        font.draw(layout, Math.round(x - layout.width / 2), Math.round(y + layout.height / 2));
    }

    @Override void verify(String stage) {
        super.verify(stage);
        if (stage.equals("IMPORT")) {
            new GlyphLayout(Fonts.def, "燃烧锅炉右上左下放置预览待机升温满载");
        }
        if (!stage.equals("REIMPORT")) return;
        state.set(GameState.State.playing);
        state.rules.editor = false;
        world.beginMapLoad();
        world.resize(64, 64).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        var boiler = (HeatProducer)content.block("dp-combustion-boiler");
        if (boiler.uiIcon != Core.atlas.find(boiler.name + "-full")) throw new AssertionError("icon");
        for (String suffix : new String[]{"", "-top1", "-top0", "-heat", "-full"}) {
            var region = Core.atlas.find(boiler.name + suffix);
            if (!region.found() || region.width != 64 || region.height != 64) throw new AssertionError(suffix);
            region.texture.setFilter(TextureFilter.nearest);
        }

        Draw.flush();
        Draw.sort(false);
        Core.graphics.clear(Color.valueOf("202733"));
        byte[][][] pixels = new byte[4][4][];
        label("燃烧锅炉", 84, 675, "ffd37f");
        for (int rot = 0; rot < 4; rot++) {
            int x = 232 + 166 * rot;
            label(directions[rot], x, 675, "ffd37f");
            var tile = world.tile(10 + rot * 4, 20);
            tile.setBlock(boiler, Team.sharded, rot);
            var build = (HeatProducerBuild)tile.build;
            var plan = new BuildPlan(tile.x, tile.y, rot, boiler);
            for (int row = 0; row < 4; row++) {
                int y = 572 - row * 158;
                if (rot == 0) label(states[row], 84, y, "e3edf5");
                Draw.flush();
                Draw.reset();
                Draw.proj(build.x - x / 8f, build.y - y / 8f, 160, 90);
                Draw.z(30f);
                Draw.sort(true);
                if (row == 0) {
                    boiler.drawPlanRegion(plan, new Seq<>());
                } else {
                    build.warmup = (row - 1) * .5f;
                    build.heat = boiler.heatOutput * build.warmup;
                    build.totalProgress = 38f;
                    build.draw();
                }
                Draw.flush();
                Draw.sort(false);
                pixels[rot][row] = ScreenUtils.getFrameBufferPixels(x - 64, y - 64, side, side, false);
            }
        }
        ScreenUtils.saveScreenshot(dir.child("boiler-rotation.png"), 0, 0, 820, 720);
        for (int rot = 0; rot < 4; rot++) {
            var frames = pixels[rot];
            if (!java.util.Arrays.equals(frames[0], frames[1])) throw new AssertionError("preview " + rot);
            if (java.util.Arrays.equals(frames[1], frames[2]) || java.util.Arrays.equals(frames[2], frames[3]))
                throw new AssertionError("warmup " + rot);
            // The framebuffer starts at the bottom left. Verify each exact 90-degree turn.
            for (int row = 0; row < 4; row++) {
                var previous = pixels[(rot + 3) % 4][row];
                var current = frames[row];
                if (java.util.Arrays.equals(previous, current)) throw new AssertionError("fixed layer " + row);
                for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
                    int a = (y * side + x) * 4, b = (x * side + side - 1 - y) * 4;
                    for (int c = 0; c < 3; c++) if (previous[a + c] != current[b + c])
                        throw new AssertionError("rotation " + rot + " row " + row + " at " + x + "," + y);
                }
            }
            System.out.println("PASS rotation " + rot + " preview=idle, exact 90 degree turn in all 4 states");
        }
    }
}

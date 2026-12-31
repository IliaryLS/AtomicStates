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
import mindustry.world.blocks.power.HeaterGenerator;
import mindustry.world.blocks.power.HeaterGenerator.HeaterGeneratorBuild;
import mindustry.world.draw.DrawMulti;
import java.util.Arrays;
import static mindustry.Vars.*;

/** v160.8. Run with the same two arguments as P1EditorRoundTrip. */
public class BoilerRotationCheck extends P1EditorRoundTrip {
    static final int side = 128;
    static final String[] directions = {"右", "上", "左", "下"};
    static final String[] states = {"放置预览", "待机", "升温", "满载", "底座", "顶部", "热区"};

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
            new GlyphLayout(Fonts.def, "燃烧锅炉右上左下" + String.join("", states));
        }
        if (!stage.equals("REIMPORT")) return;
        state.set(GameState.State.playing);
        state.rules.editor = false;
        world.beginMapLoad();
        world.resize(64, 64).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        var boiler = (HeaterGenerator)content.block("dp-combustion-boiler");
        if (!boiler.rotate || boiler.rotateDraw || boiler.rotateDrawEditor) throw new AssertionError("orientation");
        var layers = ((DrawMulti)boiler.drawer).drawers;
        if (layers.length != 3) throw new AssertionError("layers");
        if (boiler.uiIcon != Core.atlas.find(boiler.name + "-full")) throw new AssertionError("icon");
        for (String suffix : new String[]{"", "-top1", "-top2", "-heat", "-full"}) {
            var region = Core.atlas.find(boiler.name + suffix);
            if (!region.found() || region.width != 64 || region.height != 64) throw new AssertionError(suffix);
            region.texture.setFilter(TextureFilter.nearest);
        }

        Draw.flush();
        Draw.sort(false);
        Core.graphics.clear(Color.valueOf("202733"));
        byte[][][] pixels = new byte[4][states.length][];
        label("燃烧锅炉", 84, 675, "ffd37f");
        for (int rot = 0; rot < 4; rot++) {
            int y = 572 - rot * 158;
            label(directions[rot], 84, y, "e3edf5");
            var tile = world.tile(10 + rot * 4, 20);
            tile.setBlock(boiler, Team.sharded, rot);
            var build = (HeaterGeneratorBuild)tile.build;
            var plan = new BuildPlan(tile.x, tile.y, rot, boiler);
            for (int col = 0; col < states.length; col++) {
                int x = 210 + 163 * col;
                if (rot == 0) label(states[col], x, 675, "ffd37f");
                Draw.flush();
                Draw.reset();
                Draw.proj(build.x - x / 8f, build.y - y / 8f, 160, 90);
                Draw.z(30f);
                Draw.sort(true);
                if (col == 0) {
                    boiler.drawPlanRegion(plan, new Seq<>());
                } else {
                    build.warmup = Math.min(1f, (col - 1) * .5f);
                    build.heat = boiler.heatOutput * build.warmup;
                    build.totalTime = 38f;
                    if (col >= 4) {
                        layers[col - 4].draw(build);
                    } else {
                        build.draw();
                    }
                }
                Draw.flush();
                Draw.sort(false);
                pixels[rot][col] = ScreenUtils.getFrameBufferPixels(x - 64, y - 64, side, side, false);
            }
        }
        ScreenUtils.saveScreenshot(dir.child("boiler-rotation.png"), 0, 0, 1280, 720);
        for (int rot = 0; rot < 4; rot++) {
            var frames = pixels[rot];
            if (!Arrays.equals(frames[0], frames[1]) || Arrays.equals(frames[0], pixels[(rot + 3) % 4][0]))
                throw new AssertionError("preview/idle " + rot);
            if (Arrays.equals(frames[1], frames[2]) || Arrays.equals(frames[2], frames[3]))
                throw new AssertionError("warmup " + rot);
            if (!Arrays.equals(frames[4], pixels[0][4]) || Arrays.equals(frames[4], frames[1]))
                throw new AssertionError("fixed base " + rot);
            // Compare against the artist's directional sprite, without blending the two variants.
            var suffix = rot < 2 ? "-top1" : "-top2";
            Core.graphics.clear(Color.valueOf("202733"));
            Draw.reset();
            Draw.proj(0, 0, 160, 90);
            Draw.rect(Core.atlas.find(boiler.name + suffix), 8f, 8f, rot * 90f);
            Draw.flush();
            if (!Arrays.equals(frames[5], ScreenUtils.getFrameBufferPixels(0, 0, side, side, false)))
                throw new AssertionError("directional top " + suffix + " " + rot);
            // The independent heat mask rotates every quarter turn, even when the shading changes.
            var previous = pixels[(rot + 3) % 4][6];
            var current = frames[6];
            if (Arrays.equals(previous, current)) throw new AssertionError("fixed heat " + rot);
            for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
                int a = (y * side + x) * 4, b = (x * side + side - 1 - y) * 4;
                for (int c = 0; c < 3; c++) if (previous[a + c] != current[b + c])
                    throw new AssertionError("heat rotation " + rot + " at " + x + "," + y);
            }
            System.out.println("PASS rotation " + rot + " preview matches idle, fixed base, top " + suffix + ", heat turns 90 degrees");
        }
    }
}

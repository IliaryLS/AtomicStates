import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.world.Block;
import mindustry.world.meta.BuildVisibility;

import static mindustry.Vars.*;

/** JDK 17 and v160.8. Pass the PatchEditor export and a scratch directory. */
public class TutorialLogoCheck extends ClientLauncher {
    static String pack;
    static Fi out;
    static final int[] anchors = {29, 33};
    static final int y = 31;
    static final float center = 31.5f * tilesize;
    int frame;

    public static void main(String[] args) {
        pack = args[0];
        out = new Fi(args[1]);
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = 512;
        cfg.height = 256;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        new SdlApplication(new TutorialLogoCheck(), cfg);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static Block logo() {
        var block = content.block("dp-AtomicStates");
        check(block != null && block.size == 2 && block.buildVisibility == BuildVisibility.editorOnly, "definition");
        check(!block.solid && !block.unitMoveBreakable && !block.targetable, "decoration");
        for (var icon : new arc.graphics.g2d.TextureRegion[]{block.region, block.uiIcon, block.fullIcon}) {
            check(icon.found() && icon.width == 64 && icon.height == 64, "missing or stale icon");
        }
        return block;
    }

    static void verify(String phase, int... expectedAnchors) {
        var b = logo();
        int tiles = 0, centers = 0;
        for (var t : world.tiles) {
            if (t.block() != b) continue;
            tiles++;
            if (t.isCenter()) centers++;
        }
        System.out.printf("%s tiles=%d centers=%d ui=%dx%d%n", phase, tiles, centers, b.uiIcon.width, b.uiIcon.height);
        check(tiles == 4 * expectedAnchors.length && centers == expectedAnchors.length, "2x2 footprint");
        for (int x : expectedAnchors) {
            var build = world.build(x, y);
            check(build != null && build.block == b && build.tile == world.tile(x, y), "anchor");
            check(build.x == (x + .5f) * tilesize && build.y == center, "center offset");
            for (int dx = 0; dx < 2; dx++) for (int dy = 0; dy < 2; dy++)
                check(world.build(x + dx, y + dy) == build, "unlinked tile");
        }
    }

    static void prepare() {
        logic.reset();
        editor.beginEdit(64, 64);
        P1Gameplay.loadAssets(pack);
        var b = logo();
        editor.load(() -> {
            for (var t : world.tiles) t.setFloor((t.x < 32 ? Blocks.darkPanel1 : Blocks.sand).asFloor());
        });
        editor.drawBlock = b;
        editor.drawTeam = Team.sharded;
        for (int x : anchors) editor.drawBlocks(x, y);
        verify("EDITOR", anchors);
        state.map = new mindustry.maps.Map(StringMap.of("name", "Atomic States logo test"));
        var opts = new SaveOptions();
        opts.embedAssets = true;
        var save = out.child("logos.msav");
        SaveIO.write(save, opts);
        SaveIO.load(save);
        verify("RELOAD", anchors);
        state.rules.fog = state.rules.lighting = state.rules.editor = false;
        state.set(GameState.State.playing);
        check(!logo().buildVisibility.visible(), "normal play visibility");
        player.team(Team.sharded);
        player.set(center, center);
        Time.setDeltaProvider(() -> 1f);
        renderer.setScale(8);
        renderer.camerascale = 8;
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            if (frame == 0) prepare();
            Time.delta = 1;
            state.tick++;
            Time.update();
            Core.assets.update();
            Core.camera.position.set(center, center);
            Core.camera.resize(Core.graphics.getWidth() / 4f, Core.graphics.getHeight() / 4f);
            Core.camera.update();
            renderer.draw();
            Draw.flush();
            if (++frame == 120) {
                ScreenUtils.saveScreenshot(out.child("logos.png"));
                world.tile(anchors[0] + 1, y + 1).remove();
                verify("REMOVE", anchors[1]);
                System.out.println("PASS editor, reload, game view and removal");
                System.exit(0);
            }
        } catch (Throwable error) { error.printStackTrace(); System.exit(1); }
    }
}

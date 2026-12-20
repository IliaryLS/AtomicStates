import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.maps.Map;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import java.util.Arrays;
import static mindustry.Vars.*;

/** Replace only Xiaomu's script in a maintained tutorial. Play the second editor
 * copy for screenshots, leaving the exported map cold and the input untouched. */
public class StoryExport extends MaintenanceExport {
    public static void main(String[] args) {
        District.check(args.length == 2 || args.length == 3 && args[2].equals("--preview"),
            "StoryExport MAP NEW_DIRECTORY [--preview]");
        input = new Fi(args[0]);
        out = new Fi(args[1]);
        preview = args.length == 3;
        District.check(!out.exists() || out.list().length == 0, "Choose a fresh output directory");
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = 1440;
        cfg.height = 864;
        cfg.disableAudio = true;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        new SdlApplication(new StoryExport(), cfg);
    }

    static LogicBuild narrator() {
        var wp = (LogicBuild)world.build(262, 89);
        District.check(wp != null && wp.block == Blocks.worldProcessor && wp.links.isEmpty(), "story processor");
        return wp;
    }

    static void checkMap(Map map, String manifest) {
        var rules = map.rules();
        District.check("退潮以后".equals(map.name()) && map.width == 512 && map.height == 384
            && map.filters().isEmpty(), "wrong map");
        District.check(!rules.infiniteResources && !rules.waves && !rules.canGameOver
            && rules.deconstructRefundMultiplier == 0f, "changed tutorial rules");
        District.check("1".equals(map.tags.get("asMaintenance")) && "1".equals(rules.tags.get("asMaintenance"))
            && manifest != null && !manifest.isBlank() && manifest.equals(map.tags.get("asProtected"))
            && manifest.equals(rules.tags.get("asProtected")), "missing or changed maintenance manifest");
    }

    static void writeCopy(Fi output, Map original) throws Exception {
        for (String key : new String[]{"rules", "asMaintenance", "asProtected", "author", "description"}) {
            editor.tags.put(key, original.tags.get(key));
        }
        MapIO.writeMap(output, editor.createMap(output), true);
    }

    @Override void export() throws Exception {
        logic.reset();
        var original = MapIO.createMap(input, true);
        String manifest = original.tags.get("asProtected");
        checkMap(original, manifest);
        editor.beginEdit(original);
        var before = snapshot();
        var wp = narrator();
        for (var t : world.tiles) {
            if (t.build instanceof LogicBuild p && p != wp) code.put(p.pos(), signature(p));
        }
        verify(code);
        String src = new Fi("scripts/tutorial-story-wp.mlog").readString("UTF-8").replace("\r", "");
        editor.load(() -> wp.updateCode(src, false, null));
        District.check(wp.executor.initialized() && wp.code.replace("\r", "").equals(src), "story source");
        var ops = wp.executor.instructions;
        for (int i = 0; i < ops.length; i++) District.check(!(ops[i] instanceof LExecutor.NoopI), "story noop " + i);
        code.put(wp.pos(), signature(wp));
        verify(code);
        District.check(Arrays.equals(before, snapshot()), "script changed tiles");

        var target = out.child("interior.msav");
        writeCopy(target, original);
        logic.reset();
        var edited = MapIO.createMap(target, true);
        checkMap(edited, manifest);
        editor.beginEdit(edited);
        verify(code);
        District.check(Arrays.equals(before, snapshot()), "editor changed tiles");
        var copy = out.child("editor-copy.msav");
        writeCopy(copy, original);
        logic.reset();
        var loaded = MapIO.createMap(copy, true);
        checkMap(loaded, manifest);
        world.loadMap(loaded, loaded.rules());
        state.rules = loaded.rules();
        District.check(!world.isInvalidMap(), "invalid play copy");
        verify(code);
        District.check(Arrays.equals(before, snapshot()), "play changed tiles");
        System.out.println("PASS story editor + play, instructions=" + ops.length + " programs=" + code.size()
            + " protected=" + manifest.lines().count() + " refund=0");
    }

    record Stop(String name, int x, int y, int scene) {}
    final Stop[] route = {
        new Stop("station", 248, 173, 1), new Stop("chart", 248, 211, 49),
        new Stop("beam", 196, 201, 10),
        new Stop("east", 300, 201, 20), new Stop("isolation", 378, 108, 37),
        new Stop("blight", 414, 108, 38), new Stop("north", 248, 170, 7),
        new Stop("return", 248, 92, 29)
    };
    int captured = -1, settled = 0;

    int value(String key) {
        return (int)narrator().executor.optionalVar(key).num();
    }

    @Override void visit() {
        var stop = route[shot];
        int elapsed = frame - arrival;
        District.check(elapsed < 2400, "dialogue timed out at " + stop.name);
        if (elapsed == 0) {
            // Simulate another player repairing the northern branch while we tour the labs.
            if (stop.name.equals("beam")) {
                feed(248, 170, Items.thorium);
                District.put(248, 176, "dp-phonon-transmitter", 1);
            }
            var unit = player.unit();
            unit.set(stop.x * tilesize, stop.y * tilesize);
            unit.vel.setZero();
            unit.snapInterpolation();
            player.set(unit);
        }
        float zoom = 4f;
        renderer.setScale(zoom);
        renderer.camerascale = zoom;
        Core.camera.position.set(stop.x * tilesize, stop.y * tilesize);
        Core.camera.resize(Core.graphics.getWidth() / zoom, Core.graphics.getHeight() / zoom);
        Core.camera.update();
        if (stop.scene == 49 && elapsed >= 25 && elapsed <= 40) {
            var avatar = (mindustry.game.MapObjectives.TextureMarker)state.markers.get(value("id"));
            player.unit().aim(avatar.pos.x, avatar.pos.y);
            player.shooting = player.unit().isShooting = elapsed < 32;
        }
        Time.delta = 1;
        Core.assets.update();
        state.tick = frame++;
        logic.update();
        if (elapsed % 12 == 0) {
            renderer.draw();
            Draw.flush();
        }
        // Let the local processor change rooms, finish typing and show the actual line.
        if (elapsed < 24 || value("visible") == 0 || value("finished") == 0) {
            settled = 0;
            return;
        }
        int scene = value("scene"), beat = value("beat");
        if (scene == 0 || (stop.scene > 0 && scene != stop.scene) || beat == captured) return;
        var label = (TextMarker)state.markers.get(value("id.Textbox"));
        if (label == null || !state.markers.worldMarkers.contains(label, true)
            || !label.text.equals(narrator().executor.optionalVar("line").obj())) return;
        // Give the desktop font atlas a render pass for newly encountered glyphs.
        if (++settled < 18) return;
        String name = stop.name + "-s" + scene + "-b" + beat + ".png";
        if (elapsed % 12 != 0) {
            renderer.draw();
            Draw.flush();
        }
        ScreenUtils.saveScreenshot(out.child(name));
        System.out.println("CAPTURE " + name + " " + label.text.replace('\n', ' '));
        captured = beat;
        if (value("last") == 0) return;
        if (++shot == route.length) System.exit(0);
        arrival = frame;
        captured = -1;
    }
}

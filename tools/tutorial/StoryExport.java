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
import mindustry.io.JsonIO;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.logic.LExecutor;
import mindustry.maps.Map;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import java.util.Arrays;
import static mindustry.Vars.*;

/** Update the maintained tutorial and its flight routes. Play the second editor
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

    static void program(int x, int y, String name) {
        var wp = (LogicBuild)world.build(x,y);
        boolean title = name.equals("title");
        boolean reset = name.equals("reset");
        District.check(wp.block == Blocks.worldProcessor && (title ? wp.links.size == 1
            && wp.links.first().x == 253 && wp.links.first().y == 95
            : reset ? wp.links.size == 1 && wp.links.first().x == x-1 && wp.links.first().y == y
            : wp.links.isEmpty()), "unexpected processor at " + wp);
        String src = new Fi("scripts/tutorial-" + name + "-wp.mlog").readString("UTF-8").replace("\r", "");
        if (name.equals("supply")) {
            src = src.replace("# ELECTIVE_SUPPLY", ElectiveSupply.supplyCode());
            out.child("supply.mlog").writeString(src);
        }
        wp.updateCode(src, false, null);
        District.check(wp.executor.initialized() && wp.code.replace("\r", "").equals(src), name + " source");
        var ops = wp.executor.instructions;
        District.check(ops.length < 1000, name + " too long");
        for (int i = 0; i < ops.length; i++) District.check(!(ops[i] instanceof LExecutor.NoopI), name + " noop " + i);
        System.out.println(name + " instructions=" + ops.length);
    }

    static boolean maintenance(LogicBuild p) {
        for (var s : Maintenance.stations) if ((p.tileX() == s.x() || p.tileX() == s.x()+1) && p.tileY() == s.y()) return true;
        return false;
    }

    static void sign(int x, int y, String text) {
        var board = (MessageBuild)world.build(x,y);
        board.message = new StringBuilder(text);
    }

    static void updateSigns() {
        sign(255,95, "[#8abcd1]南堤  /  搬核心[]\n在空地按住射击，准星移到桥口核心上，停半秒。\nCtrl 点车接管，触屏双击。西侧核心留给大家重生。");
        sign(252,164, "[#8abcd1]北岸  /  接料台[]\n车停在两排传送带中间。瞄准红点，按住射击一秒。");
        sign(245,166, "[#ffb6c1]01  /  电磁离心浓缩机[]\n从西侧箱子取钍，按住核心机拖到浓缩机上。\n凑满 24 份后自动续料。");
        sign(219,172, "[#8abcd1]西翼[]\n沿蓝灯飞到辐照台。往西是热能工程和船坞。");
        sign(277,172, "[#ffb6c1]东翼[]\n沿粉色灯带飞到嬗变室。东南边是物流站和隔离岛。");
        sign(205,201, "[#8abcd1]靶墙[]\n箱子里有晶体了？看看靶墙还在不在。");
        sign(301,203, "[#ffb6c1]分料口[]\n銰进北箱，钛进南箱。上面的罐子收蒸汽。");
        sign(195,237, "[#ffd37f]井口[]\n金墙之间补一节脉冲导管，箭头朝北。沿橙色管线往东是淬相车间。");
        sign(196,247, "[#ffd37f]地幔井[]\n井停了？先看看矿渣罐满了没。");
        sign(378,101, "[#4fb648]同化[]\n右边只掉了一点血。再过三分钟就没命了。\n机身上长出绿斑，赶紧去共振晶塔。");
        sign(414,101, "[#ffb6c1]凋零[]\n留意右边晶种的血量。遇到强辐射，先用铅墙隔开。");
        for (var s : Maintenance.stations) sign(s.x()+3, s.y(), Maintenance.instructions(s));
    }

    @Override void export() throws Exception {
        logic.reset();
        var original = MapIO.createMap(input, true);
        String manifest = original.tags.get("asProtected");
        checkMap(original, manifest);
        editor.beginEdit(original);
        editor.load(IslandDetails::install);
        var before = snapshot();
        var preserved = new java.util.HashMap<Integer, String>();
        for (var t : world.tiles) {
            if (t.build instanceof LogicBuild p && p != narrator() && p != world.build(254,160)
                && p != world.build(261,89) && p != world.build(219,171) && p != world.build(263,89)
                && !maintenance(p)) preserved.put(p.pos(), signature(p));
        }
        verify(preserved);
        String[] csv = {null};
        editor.load(() -> {
            if (world.tile(248,170).block() == Blocks.itemSource) {
                StationSupply.install();
                ElectiveSupply.install();
                District.put(261,89,"world-processor");
            }
            updateSigns();
            for (var s : Maintenance.stations) program(s.x(),s.y(),"reset");
            program(219,171,"signs");
            program(263,89,"title");
            program(261,89,"supply");
            program(254,160,"station");
            program(262,89,"story");
            csv[0] = Maintenance.rebuild(out);
        });
        verify(preserved);
        var after = snapshot();
        int taps = 0;
        for (var t : world.tiles) {
            int i = t.x + t.y * 512;
            var a = before[i];
            var b = after[i];
            boolean edge = (t.x==244 || t.x==252) && t.y==161 && b.block()==Blocks.vault.id;
            District.check(a.ore()==b.ore() && a.floor()==b.floor() && (a.data()==b.data() || edge && b.data()==0), "terrain " + t);
            if (a.block()!=b.block()) District.check(a.block()==Blocks.air.id || a.block()==Blocks.itemSource.id
                || edge, "overwrote facility " + t);
            if (t.build instanceof LogicBuild p) code.put(p.pos(),signature(p));
            if (t.block() == Blocks.itemSource) {
                District.check(t.build.config()==null, "unexpected fixed feed " + t);
                taps++;
            }
        }
        District.check(taps == 21, "manual ports " + taps);
        manifest = csv[0];
        var rules = original.rules();
        // Leave the editor unrestricted. The first mapArea change also suspends remote labs.
        District.check(!rules.limitMapArea, "use the editable map, not a saved session");
        rules.tags.put("asProtected",manifest);
        original.tags.put("asProtected",manifest);
        original.tags.put("rules",JsonIO.write(rules));
        state.rules.tags.putAll(rules.tags);

        var target = out.child("interior.msav");
        writeCopy(target, original);
        logic.reset();
        var edited = MapIO.createMap(target, true);
        checkMap(edited, manifest);
        District.check(!edited.rules().limitMapArea, "restricted editor copy");
        editor.beginEdit(edited);
        verify(code);
        var reloaded = snapshot();
        for (int i=0; i<after.length; i++) {
            if (!after[i].equals(reloaded[i])) throw new AssertionError("editor changed " + i%512 + "," + i/512
                + " from " + after[i] + " to " + reloaded[i]);
        }
        var copy = out.child("editor-copy.msav");
        writeCopy(copy, original);
        logic.reset();
        var loaded = MapIO.createMap(copy, true);
        checkMap(loaded, manifest);
        world.loadMap(loaded, loaded.rules());
        state.rules = loaded.rules();
        District.check(!world.isInvalidMap(), "invalid play copy");
        verify(code);
        District.check(Arrays.equals(after, snapshot()), "play changed tiles");
        System.out.println("PASS story editor + play, manual feeds=" + taps + " programs=" + code.size()
            + " protected=" + manifest.lines().count() + " refund=0");
    }

    record Stop(String name, int x, int y, int scene) {}
    final Stop[] route = {
        new Stop("reef",248,92,1), new Stop("control",248,92,15),
        new Stop("bin",248,170,50), new Stop("carry",248,170,51),
        new Stop("warm",248,170,2)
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
            var unit = player.unit();
            if (stop.scene == 50) {
                world.tile(248,92).setAir();
                world.tile(248,162).setBlock(Blocks.coreShard, mindustry.game.Team.sharded);
            } else if (stop.scene == 51) {
                var bin = world.build(245,168);
                District.check(bin.items.get(Items.thorium) >= 24, "empty supply");
                bin.items.remove(Items.thorium,24);
                unit.addItem(Items.thorium,24);
            } else if (stop.scene == 2) {
                var machine = world.build(248,174);
                District.check(machine.acceptStack(Items.thorium,24,unit)==24, "first handoff");
                machine.handleStack(Items.thorium,24,unit);
                unit.clearItem();
            }
            unit.set(stop.x * tilesize, stop.y * tilesize);
            unit.vel.setZero();
            unit.snapInterpolation();
            player.set(unit);
        }
        float zoom = 4f;
        renderer.setScale(zoom);
        renderer.camerascale = zoom;
        if (control.input.logicCutscene) {
            Core.camera.position.lerp(control.input.logicCamPan,control.input.logicCamSpeed);
        } else {
            Core.camera.position.set(stop.x * tilesize, stop.y * tilesize);
        }
        Core.camera.resize(Core.graphics.getWidth() / zoom, Core.graphics.getHeight() / zoom);
        Core.camera.update();
        Time.delta = 1;
        Core.assets.update();
        state.tick = frame++;
        logic.update();
        if (elapsed % 12 == 0) {
            renderer.draw();
            Draw.flush();
        }
        if (elapsed == 36 && (stop.scene == 50 || stop.scene == 2)) {
            District.check(state.markers.has(12500003), "no signal at " + stop.name);
            ScreenUtils.saveScreenshot(out.child(stop.scene == 50 ? "wings.png" : "island.png"));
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
        District.check(control.input.logicCutscene == (scene == 1), "camera at scene " + scene);
        if (scene == 1) District.check(control.input.logicCamPan.dst(248*8,174*8)<1, "camera target");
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

import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.ClientLauncher;
import mindustry.content.*;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import java.util.HashMap;
import java.util.Map;
import static mindustry.Vars.*;

/** Run from the repo root with a pre-district map and a separate output directory.
 * Pass --preview as the third argument to capture a playthrough after the round trip. */
public class TutorialDistricts extends ClientLauncher {
    static Fi input, out;
    static boolean preview;
    final Map<Integer, String> preserved = new HashMap<>();
    final Map<Integer, String> code = new HashMap<>();
    int frame;
    int shot;
    int arrival;
    record View(String name, int x, int y, float zoom, int delay) {}
    final View[] views = {
        new View("wayfinding", 219, 174, 4f, 400),
        new View("heat", 126, 184, 3.3f, 200),
        new View("logistics", 308, 126, 3.8f, 200),
        new View("materials", 356, 203, 3.8f, 200),
        new View("range", 376, 276, 2.25f, 175),
        new View("hangar", 131, 128, 2.7f, 200),
        new View("launch", 120, 101, 2.7f, 80),
        new View("isolation", 378, 108, 4.2f, 200),
        new View("blight", 414, 108, 4.2f, 200)
    };

    public static void main(String[] args) {
        input = new Fi(args[0]);
        out = new Fi(args[1]);
        preview = args.length > 2 && args[2].equals("--preview");
        District.check(!out.child("interior.msav").exists(), "Choose a fresh output directory");
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = 1440;
        cfg.height = 864;
        cfg.disableAudio = true;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        new SdlApplication(new TutorialDistricts(), cfg);
    }

    record Cell(short floor, short ore, int data, short block) {
        boolean wasVacant(Cell previous) {
            return previous.block == Blocks.air.id && previous.floor == floor &&
                previous.ore == ore && previous.data == data;
        }
    }

    static Cell[] snapshot() {
        Cell[] tiles = new Cell[512 * 384];
        for (var t : world.tiles) {
            tiles[t.x + t.y * 512] = new Cell(t.floorID(), t.overlayID(), t.extraData, t.blockID());
        }
        return tiles;
    }

    static String signature(LogicBuild p) {
        var value = new StringBuilder(p.code.replace("\r", ""));
        for (var link : p.links) value.append('|').append(link.x).append(',').append(link.y).append('/').append(link.name);
        return value.toString();
    }

    void verify(Map<Integer, String> processors) {
        District.check(world.width() == 512 && world.height() == 384, "dimensions");
        // Archived terrain and maintenance bases predate the Plantago content.
        int expected = content.unit("dp-unlimited-drone") == null ? 721 : 776;
        District.check(state.data.getAllAssets().size == expected && state.data.getMissingAssets().isEmpty(), "asset list");
        if (expected == 776) {
            District.check(content.unit("dp-lycoris") != null && content.block("dp-ore-doralia-trace") != null,
                "incomplete miner resources");
        }
        for (var e : processors.entrySet()) {
            var b = world.build(e.getKey());
            District.check(b instanceof LogicBuild logic && signature(logic).equals(e.getValue()), "changed program at " + b);
        }
        var mcv = (LogicBuild)world.build(262, 87);
        District.check(mcv.links.size == 1 && mcv.links.first().x == 263 && mcv.links.first().y == 87 &&
            world.tile(263, 87).block() == Blocks.worldCell && world.tile(264, 87).block() == Blocks.air, "MCV storage");
    }

    void export() throws Exception {
        logic.reset();
        var map = MapIO.createMap(input, true);
        editor.beginEdit(map);
        District.check(map.name().equals("退潮以后") && editor.width() == 512 && editor.height() == 384, "wrong map");
        var original = snapshot();
        for (var t : world.tiles) {
            if (t.build instanceof LogicBuild p && p != world.build(262, 89)) preserved.put(p.pos(), signature(p));
        }
        verify(preserved);
        var rules = map.tags.get("rules");
        editor.tags.put("rules", rules);
        editor.load(() -> {
            HeatMaterials.build();
            LogisticsDock.build();
            Range.build();
            Isolation.build();
            District.processor(219, 171, "scripts/tutorial-signs-wp.mlog");
            District.plaque(219, 172, "[#83dbca]西站  /  旧船班[]\n西行到热能工程，往南是船坞，往北是自由堆场。\n西北的斜路通辐照台，沿着管线还能走到地幔井。");
            District.plaque(277, 172, "[#83dbca]东站  /  物资班[]\n东北去嬗变室，继续向东到材料防御，再向北去试射岬。\n东南通纠缠物流。沿栈桥穿过海峡，就是隔离岛。");
            var story = (LogicBuild)world.build(262, 89);
            story.updateCode(new Fi("scripts/tutorial-story-wp.mlog").readString("UTF-8"), false, null);
        });
        verify(preserved);
        var now = snapshot();
        int added = 0;
        for (var t : world.tiles) {
            int i = t.x + t.y * 512;
            if (!original[i].equals(now[i])) {
                District.check(now[i].wasVacant(original[i]), "overwrote tile " + t);
                added++;
            }
            if (t.build instanceof LogicBuild p && p.block == Blocks.worldProcessor && !code.containsKey(p.pos())) {
                District.check(p.executor.initialized(), "compile " + p);
                for (var ins : p.executor.instructions) District.check(!(ins instanceof LExecutor.NoopI), "noop " + p);
                code.put(p.pos(), signature(p));
                System.out.println("WP " + t.x + "," + t.y + " instructions " + p.executor.instructions.length);
            }
        }
        var target = out.child("interior.msav");
        MapIO.writeMap(target, editor.createMap(target), true);
        logic.reset();
        map = MapIO.createMap(target, true);
        editor.beginEdit(map);
        verify(code);
        District.check(map.filters().size == 0 && map.name().equals("退潮以后"), "map tags");
        var copy = out.child("editor-copy.msav");
        editor.tags.put("rules", rules);
        MapIO.writeMap(copy, editor.createMap(copy), true);
        logic.reset();
        map = MapIO.createMap(copy, true);
        world.loadMap(map, map.rules());
        state.rules = map.rules();
        District.check(!world.isInvalidMap() && !state.rules.infiniteResources && !state.rules.waves, "map load");
        verify(code);
        District.check(java.util.Arrays.equals(now, snapshot()), "round-trip changed tiles");
        System.out.println("PASS editor + play, " + added + " new tiles, " + code.size() + " programs, old MCV preserved");
    }

    static void feed(int x, int y, mindustry.type.Item item) {
        ((ItemSourceBuild)world.build(x, y)).outputItem = item;
    }

    void startPreview() {
        state.set(GameState.State.playing);
        var unit = UnitTypes.alpha.spawn(Team.sharded, 219 * 8, 174 * 8);
        player.team(Team.sharded);
        player.unit(unit);
        player.set(unit);
        player.locale = "zh_CN";
        unit.rotation = 90;
        player.add();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("bloom", false);
        Core.settings.put("animatedwater", false);
        feed(108, 189, Items.thorium);
        feed(108, 179, Items.thorium);
        feed(295, 123, Items.copper);
        feed(301, 123, Items.lead);
        feed(342, 207, Items.sand);
        feed(342, 204, content.item("dp-doralia"));
        feed(360, 207, Items.thorium);
        feed(364, 195, content.item("dp-einsteinium"));
        ((mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)world.build(341, 197))
            .source = content.liquid("dp-steam-water");
        for (int x : new int[]{114,121,128,137,144,151}) feed(x, 135, Items.titanium);
    }

    void visit() {
        var view = views[shot];
        int elapsed = frame - arrival;
        if (elapsed == 0) {
            var unit = player.unit();
            unit.set(view.x * 8, view.y * 8);
            unit.snapInterpolation();
            player.set(unit);
            if (view.name.equals("isolation") || view.name.equals("blight")) world.build(view.x, 115).enabled = true;
            if (view.name.equals("hangar")) world.build(128, 120).enabled = true;
        }
        if (view.name.equals("range") && elapsed == 50) world.build(344, 273).enabled = true;
        float z = view.zoom;
        renderer.setScale(z);
        renderer.camerascale = z;
        Core.camera.position.set(view.x * 8, view.y * 8);
        Core.camera.resize(Core.graphics.getWidth()/z, Core.graphics.getHeight()/z);
        Core.camera.update();
        Time.delta = 1;
        Core.assets.update();
        state.tick = frame++;
        logic.update();
        if (elapsed % 12 == 0 || elapsed == view.delay) {
            renderer.draw();
            Draw.flush();
        }
        if (elapsed == view.delay) {
            ScreenUtils.saveScreenshot(out.child(view.name + ".png"));
            System.out.println("CAPTURE " + view.name + " markers=" + state.markers.size());
            if (++shot == views.length) System.exit(0);
            arrival = frame;
        }
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            if (frame == 0) {
                export();
                if (!preview) System.exit(0);
                startPreview();
            }
            visit();
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}

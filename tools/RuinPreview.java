import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.Draw;
import arc.graphics.gl.FrameBuffer;
import arc.util.ScreenUtils;
import java.nio.file.Files;
import java.util.ArrayList;
import mindustry.ClientLauncher;
import mindustry.core.GameState;
import mindustry.core.Version;
import mindustry.graphics.Lod;
import mindustry.io.MapIO;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.storage.CoreBlock;
import static mindustry.Vars.*;

/**
 * Mindustry desktop v160.8. Run RuinPreview map.msav output [name,x,y,pixelsPerTile ...].
 * Writes a panorama and 1920x1080 details from the original map.
 * Editor saves stay in an isolated client directory under output.
 * Pass -Druin.ticks=2000 to fill the physical supply lines before capturing.
 */
public class RuinPreview extends ClientLauncher {
    record View(String name, float x, float y, float pixels) {}
    record Snapshot(String name, int width, int height, boolean attack, boolean polygon, boolean clear,
                    int cores, int processors,
                    int assets, int terrainHash, int codeHash) {}

    static Fi input, out;
    static final ArrayList<View> views = new ArrayList<>();
    int phase;
    long deadline;
    Fi saved;
    Snapshot initial;

    public static void main(String[] args) throws Exception {
        if (args.length < 2) throw new IllegalArgumentException("map.msav output [name,x,y,pixelsPerTile ...]");
        input = new Fi(args[0]);
        out = new Fi(args[1]);
        if (!input.exists()) throw new IllegalArgumentException("Missing map " + input);
        for (int i = 2; i < args.length; i++) {
            var a = args[i].split(",");
            if (a.length != 4 || !a[0].matches("[a-zA-Z0-9_-]+") || a[0].equals("overview"))
                throw new IllegalArgumentException(args[i]);
            var view = new View(a[0], Float.parseFloat(a[1]), Float.parseFloat(a[2]), Float.parseFloat(a[3]));
            if (!Float.isFinite(view.x) || !Float.isFinite(view.y) || !Float.isFinite(view.pixels) || view.pixels <= 0)
                throw new IllegalArgumentException(args[i]);
            views.add(view);
        }
        out.mkdirs();
        var home = Files.createTempDirectory(out.file().toPath().toAbsolutePath(), "client-");
        System.setProperty("mindustry.data.dir", home.toString());
        var cfg = new SdlConfig();
        cfg.width = 1280;
        cfg.height = 720;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        new SdlApplication(new RuinPreview(), cfg);
    }

    Snapshot inspect(String step) {
        int hash = 1, code = 1, cores = 0, processors = 0;
        if (!state.data.getMissingAssets().isEmpty()) throw new AssertionError("Missing DP assets");
        for (var asset : state.data.getContent()) {
            if (asset.errored) throw new AssertionError("Failed DP asset " + asset.name);
        }
        for (var t : world.tiles) {
            hash = 31 * hash + t.floor().name.hashCode();
            hash = 31 * hash + t.overlay().name.hashCode();
            hash = 31 * hash + t.block().name.hashCode();
            if (t.build == null || !t.isCenter()) continue;
            hash = 31 * hash + t.team().id;
            hash = 31 * hash + t.build.rotation;
            if (t.block() instanceof CoreBlock) cores++;
            if (t.build instanceof LogicBuild b) {
                processors++;
                code = 31 * code + b.code.hashCode();
                for (var link : b.links) {
                    code = 31 * code + link.x;
                    code = 31 * code + link.y;
                    code = 31 * code + link.name.hashCode();
                }
            }
        }
        var snap = new Snapshot(editor.tags.get("name"), world.width(), world.height(), state.rules.attackMode,
            state.rules.polygonCoreProtection, state.rules.coreDestroyClear,
            cores, processors, state.data.getAllAssets().size, hash, code);
        System.out.println(step + " " + snap);
        return snap;
    }

    @Override public void update() {
        try {
            // Disabling audio outright prevents the DP loader from registering sound assets.
            if (Core.audio != null && Core.audio.initialized()) {
                if (Core.audio.musicBus != null) Core.audio.musicBus.setVolume(0);
                if (Core.audio.soundBus != null) Core.audio.soundBus.setVolume(0);
            }
            super.update();
            if (!clientLoaded) return;
            if (phase == 0) {
                System.out.println("CLIENT " + Version.buildString() + " " + dataDirectory);
                ui.editor.beginEditMap(input);
                phase = 1;
                deadline = System.currentTimeMillis() + 60000;
                return;
            }
            if (System.currentTimeMillis() > deadline) throw new AssertionError("Editor timeout at stage " + phase);
            if (phase == 1 && ui.editor.isShown()) {
                initial = inspect("EDITOR IMPORT");
                var copy = ui.editor.save();
                if (copy == null || !copy.file.exists()) throw new AssertionError("Editor save failed");
                saved = copy.file;
                System.out.println("EDITOR SAVE " + saved);
                // Normal editor saves may reference the local DP cache. Exercise the
                // export-file code path too, for import into an empty data directory.
                var exported = dataDirectory.child("export.msav");
                MapIO.writeMap(exported, editor.createMap(exported));
                System.out.println("EDITOR EXPORT " + exported);
                ui.editor.hide();
                phase = 2;
            } else if (phase == 2 && !ui.editor.isShown()) {
                ui.editor.beginEditMap(saved);
                phase = 3;
            } else if (phase == 3 && ui.editor.isShown()) {
                if (!initial.equals(inspect("EDITOR REOPEN"))) throw new AssertionError("Editor roundtrip mismatch");
                ui.editor.hide();
                phase = 4;
            } else if (phase == 4 && !ui.editor.isShown()) {
                renderMap();
                System.out.println("PASS editor roundtrip and map render");
                System.exit(0);
            }
        } catch (Throwable err) {
            err.printStackTrace();
            System.exit(1);
        }
    }

    void renderMap() throws Exception {
        logic.reset();
        var map = MapIO.createMap(input, true);
        world.loadMap(map, map.rules());
        state.rules = map.rules();
        if (world.isInvalidMap() || world.width() != initial.width || world.height() != initial.height)
            throw new AssertionError("Invalid map");
        state.set(GameState.State.playing);
        state.rules.lighting = state.rules.fog = false;
        player.team(state.rules.defaultTeam);
        disableUI = Lod.disable = true;
        renderer.drawWeather = false;
        Core.settings.put("bloom", false);
        Core.settings.put("animatedwater", false);
        int ticks = Integer.getInteger("ruin.ticks", 0);
        if (ticks > 0) {
            arc.util.Time.setDeltaProvider(() -> 1f);
            logic.play();
            // A fixed simulation delta doesn't set SdlGraphics.getDeltaTime(),
            // which Logic.update() reads separately to advance the scenario clock.
            var frameTime = Core.graphics.getClass().getDeclaredField("deltaTime");
            frameTime.setAccessible(true);
            float frameBackup = frameTime.getFloat(Core.graphics);
            frameTime.setFloat(Core.graphics, 1f / 60f);
            try {
                for (int i = 0; i < ticks; i++) {
                    arc.util.Time.delta = 1f;
                    logic.update();
                }
            } finally {
                frameTime.setFloat(Core.graphics, frameBackup);
            }
            if (Math.abs(state.tick - ticks) > .01) throw new AssertionError("Clock drift " + state.tick);
            if (!state.rules.objectiveFlags.contains("lr-stock")) throw new AssertionError("Supply startup failed");
            System.out.println("CAPTURE running game at tick " + state.tick);
        }
        int w = world.width(), h = world.height();
        // Exclude the client's three-tile dark margin on all sides, even near corners.
        int innerWidth = w - 6, innerHeight = h - 6;
        capture("overview", (w-1)/2f, (h-1)/2f, tilesize, innerWidth*tilesize, innerHeight*tilesize);
        for (var v : views) {
            float ppt = Math.max(v.pixels, Math.max(1920f/innerWidth, 1080f/innerHeight));
            float dx = 960/ppt, dy = 540/ppt;
            float x = Math.max(2.5f+dx, Math.min(w-3.5f-dx, v.x));
            float y = Math.max(2.5f+dy, Math.min(h-3.5f-dy, v.y));
            capture(v.name, x, y, ppt, 1920, 1080);
        }
    }

    void capture(String name, float x, float y, float ppt, int width, int height) {
        var frame = new FrameBuffer(width, height);
        renderer.camerascale = ppt / tilesize;
        Core.camera.position.set(x * tilesize, y * tilesize);
        Core.camera.resize(width / renderer.camerascale, height / renderer.camerascale);
        Core.camera.update();
        frame.begin(Color.clear);
        renderer.draw();
        Draw.flush();
        var pixels = ScreenUtils.getFrameBufferPixmap(0, 0, width, height, true);
        frame.end();
        frame.dispose();
        // The framebuffer already contains composited colors. Keep water and shadows opaque in the PNG.
        for (int i = 3; i < width * height * 4; i += 4) pixels.pixels.put(i, (byte)255);
        PixmapIO.writePng(out.child(name + ".png"), pixels);
        pixels.dispose();
        System.out.println("CAPTURE " + name + " " + width + "x" + height + " center=" + x + "," + y + " px/tile=" + ppt);
    }
}

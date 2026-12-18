import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.Draw;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.type.Category;
import static mindustry.Vars.*;

/** Force-place a hidden legacy block, swap data packs and save it again on v160.8. */
public class P1OldMap extends ClientLauncher {
    static final String heater = "dp-micro-electricity-heater";
    static final Fi out = new Fi("dist/p1-oldmap");
    static String[] packs;
    static final int x = 24, y = 16;

    public static void main(String[] args) {
        if (args.length < 2 || args.length > 3) throw new IllegalArgumentException("Expected baseline.zip candidate.zip [map.msav]");
        packs = args;
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("home").absolutePath());
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.width = 640;
        config.height = 320;
        config.vSyncEnabled = false;
        new SdlApplication(new P1OldMap(), config);
    }

    static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
    }

    static void inspect(String stage, int id) throws ReflectiveOperationException {
        var block = content.block(heater);
        int matches = 0;
        for (var t : world.tiles) if (t.block().name.equals(heater)) matches++;
        var tile = world.tile(x, y);
        var placement = ui.hudfrag.blockfrag;
        var query = placement.getClass().getDeclaredMethod("getUnlockedByCategory", Category.class);
        query.setAccessible(true);
        var list = (Seq<?>)query.invoke(placement, block.category);
        boolean shown = list.contains(b -> b == block);
        System.out.printf("TEST %s %dx%d @(%d,%d) count=%d tile=%s id=%d current=%s visible=%s menu=%s ui=%s region=%s missingAssets=%d%n",
            stage, world.width(), world.height(), x, y, matches, tile.block().name, tile.block().id, tile.block()==block,
            block.isVisible(), shown, block.uiIcon, block.region, state.data.getMissingAssets().size);
        check(world.width() == 48 && world.height() == 32 && matches == 1, "world shape or count");
        check(tile.block() == block && block.id == id && block.name.equals(heater), "block binding");
        check(!shown && !block.isVisible(), "unexpected menu entry");
        check(state.data.getMissingAssets().isEmpty(), "external assets");
        Draw.flush();
        Gl.clearColor(.10f,.13f,.18f,1);
        Gl.clear(Gl.colorBufferBit);
        Draw.proj(tile.worldx()-8, tile.worldy()-8, 32, 16);
        Draw.reset();
        block.drawBase(tile);
        Draw.rect(block.uiIcon, tile.worldx()+16, tile.worldy(), 8, 8);
        Draw.flush();
        var image = ScreenUtils.getFrameBufferPixmap(0, 0, 640, 320, true);
        PixmapIO.writePng(out.child(stage + ".png"), image);
        image.dispose();
    }

    static void scenario() throws Exception {
        logic.reset();
        P1Gameplay.loadAssets(packs[0]);
        world.beginMapLoad();
        world.resize(48, 32).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        var block = content.block(heater);
        int id = block.id;
        world.tile(x, y).setBlock(block);
        world.endMapLoad();
        state.map = new mindustry.maps.Map(StringMap.of("name", "P1 forced heater"));
        inspect("created", id);
        var legacy = out.child("legacy.msav");
        var upgraded = out.child("upgraded.msav");
        var opts = new SaveOptions();
        opts.embedAssets = true;
        SaveIO.write(legacy, opts);
        SaveIO.load(legacy);
        inspect("legacy", id);

        // Replacing the data registry does not itself refresh references on existing tiles.
        P1Gameplay.loadAssets(packs[1]);
        var current = content.block(heater);
        var tile = world.tile(x, y).block();
        System.out.printf("TEST data.load id=%d sameObject=%s tileRegion=%s registeredRegion=%s%n",
            tile.id, tile == current, tile.region, current.region);
        check(tile.id == id && tile.name.equals(heater), "legacy tile on update");
        check(current.region.found() && current.uiIcon.found(), "missing candidate region");
        SaveIO.write(upgraded, opts);
        SaveIO.load(upgraded);
        inspect("reloaded", id);
        var finalSave = out.child("resaved.msav");
        SaveIO.write(finalSave, opts);
        SaveIO.load(finalSave);
        inspect("resaved", id);
        var end = world.tile(x, y).block();
        check(end.region.found() && end.uiIcon.found(), "missing placement or icon sprite");
        if (packs.length == 3) {
            SaveIO.load(new Fi(packs[2]));
            int width = world.width(), height = world.height();
            check(state.data.getMissingAssets().isEmpty(), "missing assets in legacy map");
            P1Gameplay.loadAssets(packs[1]);
            var copy = out.child("map-updated.msav");
            SaveIO.write(copy, opts);
            SaveIO.load(copy);
            check(world.width() == width && world.height() == height, "map dimensions");
            check(state.data.getMissingAssets().isEmpty(), "missing assets after map reload");
            check(content.unit("dp-cyano").parts.size == 4 && content.unit("dp-cyanonorm").parts.size == 3,
                "submarine parts after map reload");
            System.out.printf("TEST map %dx%d missing=0 parts=4/3%n", width, height);
        }
        System.out.println("TEST success");
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            scenario();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

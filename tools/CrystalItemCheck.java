import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.util.ScreenUtils;
import mindustry.ClientLauncher;
import mindustry.type.Item;

import static mindustry.Vars.clientLoaded;
import static mindustry.Vars.content;
import static mindustry.Vars.logic;
import static mindustry.Vars.state;

/** Compile with P1Gameplay.java and the v160.8 desktop jar. Pass pack.zip and an output directory. */
public class CrystalItemCheck extends ClientLauncher {
    static final String[] ids = {
        "thorium", "dp-crystal-thorium", "dp-einsteinium", "dp-myriad-alloy", "dp-doralia", "surge-alloy"
    };
    static final int pitch = 152, width = ids.length * pitch, height = pitch + 48;
    static String pack;
    static Fi out;

    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected pack.zip and output directory");
        pack = args[0];
        out = new Fi(args[1]);
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("game").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        new SdlApplication(new CrystalItemCheck(), cfg);
    }

    static Item loadItem(String id) {
        Item item = content.item(id);
        P1Gameplay.check(item != null && item.uiIcon != null && item.uiIcon.found(), id + " uiIcon");
        P1Gameplay.check(item.fullIcon != null && item.fullIcon.found(), id + " fullIcon");
        if (id.equals("dp-crystal-thorium") || id.equals("dp-doralia")) {
            var region = Core.atlas.find(id);
            P1Gameplay.check(region.found() && region.width == 32 && region.height == 32, id + " atlas");
            P1Gameplay.check(item.uiIcon == region && item.fullIcon == region, id + " sprite binding");
        }
        System.out.printf("ITEM %s ui=%dx%d full=%dx%d%n", id, item.uiIcon.width, item.uiIcon.height,
            item.fullIcon.width, item.fullIcon.height);
        return item;
    }

    // A valid region can still render a completely transparent sprite.
    static void checkVisible(Pixmap image, int column, int top, int rowHeight) {
        int left = column * pitch;
        int background = image.get(left, top);
        for (int y = top; y < top + rowHeight; y++) {
            for (int x = left; x < left + pitch; x++) {
                if (image.get(x, y) != background) return;
            }
        }
        throw new AssertionError(ids[column] + (top == 0 ? " blank uiIcon" : " blank fullIcon"));
    }

    static void preview() {
        Draw.flush();
        Draw.reset();
        Draw.proj(0, 0, width, height);
        Gl.clearColor(.145f, .149f, .184f, 1);
        Gl.clear(Gl.colorBufferBit);
        Draw.color(.10f, .106f, .133f, 1);
        Fill.rect(width / 2, height - 24, width, 48);
        Draw.reset();

        // ItemsDisplay and CoreItemsDisplay use 24 px at 100% UI scale. Keep the client's filtering.
        Item[] items = new Item[ids.length];
        for (int i = 0; i < ids.length; i++) {
            items[i] = loadItem(ids[i]);
            Draw.rect(items[i].uiIcon, i * pitch + pitch / 2, height - 24, 24, 24);
        }
        Draw.flush();
        for (int i = 0; i < items.length; i++) {
            var icon = items[i].fullIcon;
            icon.texture.setFilter(TextureFilter.nearest);
            Draw.rect(icon, i * pitch + pitch / 2, pitch / 2, icon.width * 4, icon.height * 4);
        }
        Draw.flush();
        var image = ScreenUtils.getFrameBufferPixmap(0, 0, width, height, true);
        try {
            for (int i = 0; i < items.length; i++) {
                checkVisible(image, i, 0, 48);
                checkVisible(image, i, 48, pitch);
            }
            PixmapIO.writePng(out.child("crystal-items.png"), image);
        } finally {
            image.dispose();
        }
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            P1Gameplay.loadAssets(pack);
            for (var patch : state.data.getPatches()) P1Gameplay.check(!patch.error, patch.name);
            preview();
            System.out.println("PASS CrystalItemCheck");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

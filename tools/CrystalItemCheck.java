import arc.Core;
import arc.Events;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.graphics.Texture.TextureFilter;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.TextureRegion;
import arc.util.ScreenUtils;
import arc.util.Time;
import java.util.BitSet;
import java.util.HashSet;
import mindustry.ClientLauncher;
import mindustry.game.EventType.Trigger;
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
    static final String[] targets = {"dp-doralia", "dp-crystal-thorium"};
    static final int[] peaks = {72, 108}; // one-based sprite suffixes
    static final int canvasHeight = 440, transitionHeight = pitch * targets.length;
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
        cfg.height = canvasHeight;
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
        Draw.proj(0, 0, width, canvasHeight);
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

    static boolean same(TextureRegion a, TextureRegion b) {
        return a.texture == b.texture && a.u == b.u && a.v == b.v && a.u2 == b.u2 && a.v2 == b.v2;
    }

    static void transitions(Item alloy) {
        Gl.clearColor(.145f, .149f, .184f, 1);
        Gl.clear(Gl.colorBufferBit);
        Draw.color(.10f, .106f, .133f, 1);
        Fill.rect(width - pitch / 2, transitionHeight / 2, pitch, transitionHeight);
        Draw.reset();
        for (int row = 0; row < targets.length; row++) {
            int y = transitionHeight - pitch / 2 - row * pitch;
            int[] offsets = {-10, -8, -5, -3, 0};
            for (int col = 0; col < offsets.length; col++) {
                var frame = Core.atlas.find(alloy.name + (peaks[row] + offsets[col]));
                Draw.rect(frame, col * pitch + pitch / 2, y, 128, 128);
            }
            Draw.rect(content.item(targets[row]).fullIcon, width - pitch / 2, y, 128, 128);
        }
        Draw.flush();
        ScreenUtils.saveScreenshot(out.child("myriad-transitions.png"), 0, 0, width, transitionHeight);
    }

    // Render each icon at 1:1, with a four-pixel gutter on all sides.
    static void cell(TextureRegion icon, int index) {
        icon.texture.setFilter(TextureFilter.nearest);
        Draw.rect(icon, index % 12 * 40 + 20, 440 - index / 12 * 40 - 20, 32, 32);
    }

    // DataImagePacker antialiases sprites before packing. Check exact colors and masks in its input.
    static BitSet silhouette(String id, boolean alloy) {
        var asset = state.data.getImages().find(a -> id.equals("dp-" + a.name));
        P1Gameplay.check(asset != null, "source " + id);
        var image = new Pixmap(asset.getCacheFileNoNull());
        var mask = new BitSet(1024);
        var colors = new HashSet<Integer>();
        try {
            P1Gameplay.check(image.width == 32 && image.height == 32, id + " source size");
            image.each((x, y) -> {
                if (image.getA(x, y) == 0) return;
                mask.set(y * 32 + x);
                colors.add(image.get(x, y) >>> 8);
            });
        } finally {
            image.dispose();
        }
        P1Gameplay.check(!mask.isEmpty(), "blank sprite " + id);
        if (alloy) {
            P1Gameplay.check(colors.size() == 3 && colors.contains(0xffb87c) && colors.contains(0xff8a47)
                && colors.contains(0xb83b2c), id + " palette " + colors);
        }
        return mask;
    }

    // v160.8's vanilla thorium occupies 27 x 25 pixels inside its untrimmed canvas.
    static void checkThorium(BitSet mask) {
        int minX = 32, maxX = -1;
        for (int p = mask.nextSetBit(0); p >= 0; p = mask.nextSetBit(p + 1)) {
            minX = Math.min(minX, p % 32);
            maxX = Math.max(maxX, p % 32);
        }
        int width = maxX - minX + 1;
        int height = (mask.length() - 1) / 32 - mask.nextSetBit(0) / 32 + 1;
        P1Gameplay.check(width == 27 && height == 25, "thorium bounds " + width + "x" + height);
    }

    static void frameSheet() {
        Item alloy = content.item("dp-myriad-alloy");
        P1Gameplay.check(alloy.frames == 120 && alloy.transitionFrames == 0 && alloy.frameTime == 8, "animation");
        Gl.clearColor(.145f, .149f, .184f, 1);
        Gl.clear(Gl.colorBufferBit);
        // Item.loadIcon switches both mutable regions on Trigger.update. Include the wrap to frame 1.
        for (int i = 0; i <= alloy.frames; i++) {
            Time.globalTime = i * alloy.frameTime;
            Events.fire(Trigger.update);
            int frame = i % alloy.frames + 1;
            var expected = Core.atlas.find(alloy.name + frame);
            P1Gameplay.check(expected.found() && expected.width == 32 && expected.height == 32, "region " + frame);
            P1Gameplay.check(same(alloy.uiIcon, expected) && same(alloy.fullIcon, expected), "frame " + frame);
            if (i < alloy.frames) cell(alloy.fullIcon, i);
        }
        for (int j = 0; j < targets.length; j++) cell(content.item(targets[j]).fullIcon, alloy.frames + j);
        Draw.flush();
        var sheet = ScreenUtils.getFrameBufferPixmap(0, 0, 480, 440, true);
        try {
            PixmapIO.writePng(out.child("myriad-frames.png"), sheet);
            transitions(alloy);
            var masks = new BitSet[alloy.frames];
            for (int i = 0; i < masks.length; i++) {
                int left = i % 12 * 40 + 4, top = i / 12 * 40 + 4;
                boolean visible = false;
                for (int k = 0; k < 1024 && !visible; k++) {
                    visible = sheet.get(left + k % 32, top + k / 32) != sheet.get(0, 0);
                }
                P1Gameplay.check(visible, "blank rendered frame " + (i + 1));
                masks[i] = silhouette(alloy.name + (i + 1), true);
            }
            int differences = 0;
            for (int j = 0; j < targets.length; j++) {
                var reference = silhouette(targets[j], false);
                if (targets[j].equals("dp-crystal-thorium")) checkThorium(reference);
                for (int frame = peaks[j] - 1; frame <= peaks[j] + 1; frame++) {
                    var mismatch = (BitSet)reference.clone();
                    mismatch.xor(masks[frame - 1]);
                    System.out.printf("FRAME %d %s silhouetteDiff=%d%n", frame, targets[j], mismatch.cardinality());
                    differences += mismatch.cardinality();
                }
            }
            P1Gameplay.check(differences == 0, "crystal silhouette pixels differ: " + differences);
        } finally {
            sheet.dispose();
        }
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            P1Gameplay.loadAssets(pack);
            for (var patch : state.data.getPatches()) P1Gameplay.check(!patch.error, patch.name);
            preview();
            frameSheet();
            System.out.println("PASS CrystalItemCheck");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

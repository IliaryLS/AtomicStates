import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Gl;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.Draw;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import arc.util.serialization.JsonReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.Arrays;
import java.util.TreeMap;
import java.util.zip.DeflaterOutputStream;
import mindustry.ClientLauncher;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.world.Block;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.draw.DrawMulti;
import mindustry.world.draw.DrawRegion;
import static mindustry.Vars.*;

/** Validate build costs, draw logistics at three zoom levels and migrate a saved P1 fixture. */
public class P2Logistics extends ClientLauncher {
    static Fi out;
    static String[] packs;
    static String[] pipes = {"dp-copper-conduit", "dp-inverted-copper-conduit"};
    static String junction = "dp-copper-junction";
    static String tank = "dp-highpress-tank";
    static TreeMap<String, Integer> copper = new TreeMap<>();
    static TreeMap<String, String> costs = new TreeMap<>();

    public static void main(String[] args) {
        if (args.length < 3) throw new IllegalArgumentException("outDir p1.zip [export.zip ...] candidate.zip");
        out = new Fi(args[0]);
        packs = Arrays.copyOfRange(args, 1, args.length);
        System.setProperty("mindustry.data.dir", out.child("home").absolutePath());
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.width = 960;
        config.height = 640;
        config.vSyncEnabled = false;
        new SdlApplication(new P2Logistics(), config);
    }

    static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    static void checkCosts(boolean baseline) {
        var actual = new TreeMap<String, String>();
        for (var asset : state.data.getContent()) {
            if (!(asset.content instanceof Block block)) continue;
            var req = new JsonReader().parse(asset.data).get("requirements");
            if (req == null) continue;
            if (baseline) for (var stack : req) {
                if (!stack.has("item")) copper.put(block.name, stack.getInt("amount"));
            }
            var bill = new TreeMap<String,Integer>();
            for (var item : block.requirements) bill.merge(item.item.name, item.amount, Integer::sum);
            actual.put(block.name, bill.toString());
            if (copper.containsKey(block.name)) {
                int amount = copper.get(block.name);
                check(Arrays.stream(block.requirements).anyMatch(s -> s.item == Items.copper && s.amount == amount), block.name);
            }
        }
        if (baseline) costs.putAll(actual);
        check(copper.size() == 18 && copper.get("dp-cutstream") == 335, copper.toString());
        var expected = new TreeMap<>(costs);
        if (actual.containsKey(junction)) {
            check(content.block(pipes[0]) == null && content.block(pipes[1]) == null, "legacy blocks still registered");
            expected.put(junction, expected.remove(pipes[0]));
            expected.remove(pipes[1]);
            var block = content.block(junction);
            System.out.println("JUNCTION visible=" + block.isVisible() + " rotate=" + block.rotate + " UI=" + block.uiIcon);
            check(block.isVisible() && block.rotate && block.uiIcon.found(), "buildable junction");
        }
        if (actual.containsKey("dp-infinite-heat-exchanger")) {
            expected.put("dp-phonon-router", "{dp-myriad-alloy=4, phase-fabric=4, silicon=12}");
            expected.put("dp-phonon-transmitter", "{dp-myriad-alloy=4, surge-alloy=8}");
            expected.put("dp-infinite-heat-exchanger", "{dp-myriad-alloy=15, metaglass=85, phase-fabric=40, titanium=65}");
            if (actual.containsKey("dp-infinite-heat-releaser")) {
                expected.put("dp-infinite-heat-releaser", expected.get("dp-infinite-heat-exchanger"));
            }
        }
        actual.forEach((name, bill) -> {
            if (!bill.equals(expected.get(name))) System.out.println("COST CHANGE " + name + " " + expected.get(name) + " -> " + bill);
        });
        check(actual.equals(expected), "changed build costs");
        check(state.data.getMissingAssets().isEmpty(), "missing assets");
        System.out.println("COSTS " + actual.size() + " blocks " + copper);
    }

    static void render(int index) {
        Draw.flush();
        Gl.clearColor(.105f, .125f, .165f, 1);
        Gl.clear(Gl.colorBufferBit);
        Draw.reset();
        Time.time = 100;
        // 3x native. Columns are E, N, W, S. Rows are empty, steam, water and both.
        boolean updated = content.block(junction) != null;
        Draw.proj(0, 0, 80, 640f / 12);
        for (int i = 0; i < 8; i++) {
            var b = (GenericCrafter)content.block(updated ? junction : pipes[i / 4]);
            check(b.uiIcon.found(), b.name);
            for (var layer : ((DrawMulti)b.drawer).drawers) {
                if (layer instanceof DrawRegion d) check(d.region.found(), d.suffix);
                if (layer instanceof mindustry.world.draw.DrawLiquidRegion l) check(l.liquid.found(), l.suffix);
            }
            world.tile(10 + i, 10).setBlock(b, Team.sharded, i % 4);
            var build = world.build(10 + i, 10);
            build.x = 5 + 10 * i;
            for (int row = 0; row < 4; row++) {
                build.y = 48 - row * 10;
                float level = b.liquidCapacity * (updated && i < 4 ? 0.5f : 1f);
                build.liquids.set(content.liquid("dp-steam-water"), (row & 1) > 0 ? level : 0);
                build.liquids.set(Liquids.water, row > 1 ? level : 0);
                build.draw();
                Draw.reset();
            }
        }
        Draw.flush();
        Draw.proj(0, 0, 240, 160);
        var block = content.block(tank);
        world.tile(40, 40).setBlock(block, Team.sharded);
        var build = world.build(40, 40);
        for (int i = 0; i < 3; i++) {
            build.x = 24 + i * 30;
            build.y = 20;
            build.liquids.set(content.liquid("dp-steam-water"), i * 0.5f * block.liquidCapacity);
            Draw.scl(1.65f);
            build.draw();
            Draw.scl();
        }
        for (int i = 0; i < 2; i++) {
            var icon = content.block(updated ? junction : pipes[i]);
            Draw.rect(updated && i == 1 ? icon.fullIcon : icon.uiIcon, 115 + 16*i, 20, 12, 12);
        }
        Draw.flush();
        Draw.proj(0, 0, 480, 320);
        for (int i = 0; i < 8; i++) {
            var pipe = world.build(10 + i, 10);
            pipe.x = 308 + 20*i;
            pipe.y = 50;
            pipe.draw();
            pipe.liquids.clear();
            pipe.y = 30;
            pipe.draw();
        }
        Draw.flush();
        var pix = ScreenUtils.getFrameBufferPixmap(0, 0, 960, 640, true);
        PixmapIO.writePng(out.child("flow-" + index + ".png"), pix);
        pix.dispose();
    }

    static void swapPatches(String sample, SaveOptions opts) throws Exception {
        int removed = 0;
        var retained = new TreeMap<String, String>();
        for (var t : world.tiles) {
            String name = t.block().name;
            if (name.equals(pipes[0]) || name.equals(pipes[1])) {
                t.setAir();
                removed++;
            } else if (name.startsWith("dp-")) retained.put(t.x + "," + t.y, name);
        }
        replacePatchRegion(sample, opts);
        var after = new TreeMap<String, String>();
        for (var t : world.tiles) if (t.block().name.startsWith("dp-")) after.put(t.x + "," + t.y, t.block().name);
        check(retained.equals(after), "changed DP tiles");
        System.out.println("MAP " + sample + " " + world.width() + "x" + world.height()
            + " removed=" + removed + " retained=" + retained.size());
    }

    // Preserve the old numeric-ID-to-name table. Writing old tiles with the new
    // registry after state.data.load() can silently change unrelated buildings.
    static void replacePatchRegion(String sample, SaveOptions opts) throws Exception {
        int w = world.width(), h = world.height();
        var original = out.child(sample + "-before.msav");
        var upgraded = out.child(sample + "-after.msav");
        SaveIO.write(original, opts);
        P1Gameplay.loadAssets(packs[packs.length - 1]);
        var patches = new ByteArrayOutputStream();
        SaveIO.getSaveWriter().writeDataPatches(new DataOutputStream(patches), true);
        try (var src = SaveIO.getStream(original);
             var dst = new DataOutputStream(new DeflaterOutputStream(upgraded.write(false)))) {
            SaveIO.readHeader(src);
            dst.write(SaveIO.header);
            int version = src.readInt();
            check(version == SaveIO.getSaveWriter().version, "save version");
            dst.writeInt(version);
            int meta = src.readInt();
            dst.writeInt(meta);
            dst.write(src.readNBytes(meta));
            src.skipNBytes(src.readInt());
            dst.writeInt(patches.size());
            patches.writeTo(dst);
            src.transferTo(dst);
        }
        SaveIO.load(upgraded);
        check(state.data.getMissingAssets().isEmpty() && content.block(junction) != null, "map assets");
        check(w == world.width() && h == world.height(), "dimensions");
    }

    static void migrate() throws Exception {
        logic.reset();
        P1Gameplay.loadPack(packs[0]);
        String[] names = {pipes[0], pipes[1], tank, "dp-phonon-waveguide"};
        for (int i = 0; i < names.length; i++) {
            var block = content.block(names[i]);
            world.tile(10 + 5*i, 10).setBlock(block, Team.sharded, i);
            world.build(10 + 5*i, 10).liquids.set(content.liquid("dp-steam-water"), 32);
        }
        state.map = new mindustry.maps.Map(StringMap.of("name", "P2 steam logistics"));
        var opts = new SaveOptions();
        opts.embedAssets = true;
        var old = out.child("legacy.msav");
        SaveIO.write(old, opts);
        SaveIO.load(old);
        for (int i = 0; i < 4; i++) check(world.build(10 + 5*i, 10).block == content.block(names[i]), names[i]);
        swapPatches("test", opts);
        for (int i = 0; i < 2; i++) {
            var tile = world.tile(10 + 5*i, 10);
            check(tile.build == null, "deleted pipe");
            tile.setBlock(content.block(junction), Team.sharded, i);
            tile.build.liquids.set(Liquids.water, 16);
            tile.build.liquids.set(content.liquid("dp-steam-water"), 32);
        }
        var result = out.child("rebuilt.msav");
        SaveIO.write(result, opts);
        SaveIO.load(result);
        for (int i = 0; i < 4; i++) {
            var build = world.build(10 + 5*i, 10);
            check(build.block == content.block(i < 2 ? junction : names[i]) && build.rotation == i &&
                build.liquids.get(content.liquid("dp-steam-water")) == 32, names[i]);
            if (i < 2) check(build.liquids.get(Liquids.water) == 16, "water");
        }
        System.out.println("MAP rebuilt rotations, bindings and inventories OK");
        if (System.getProperty("test.map") != null) {
            SaveIO.load(new Fi(System.getProperty("test.map")));
            swapPatches("repository", opts);
        }
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            for (int i = 0; i < packs.length; i++) {
                logic.reset();
                P1Gameplay.loadPack(packs[i]);
                checkCosts(i == 0);
                render(i);
            }
            migrate();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

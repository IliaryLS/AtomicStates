import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.scene.ui.Dialog;
import arc.scene.ui.ImageButton;
import arc.scene.ui.TextButton;
import arc.scene.ui.layout.Table;
import arc.util.Reflect;
import arc.util.ScreenUtils;
import java.io.IOException;
import java.util.Arrays;
import java.util.zip.ZipFile;
import mindustry.ClientLauncher;
import mindustry.editor.data.MapAssetsDialog;
import mindustry.gen.Icon;
import mindustry.mod.data.ContentAsset;
import mindustry.ui.FileChooser;
import static mindustry.Vars.*;

/**
 * Run with the v160.8 desktop JAR on the classpath. Arguments are the pack ZIP
 * and the PatchEditor v1.19 mod JAR. Use a fresh data directory for each run.
 * Exercise actual scene button handlers, supplying the OS chooser results.
 */
public class P1EditorRoundTrip extends ClientLauncher {
    static String[] ids = {
        "cyano", "cyanonorm", "crystal-thorium-wall", "neat-crystal-thorium-wall",
        "micro-electricity-heater", "doralian-melter", "meridian-missile-oblivion",
        "spc-thorium-reactor", "heat-exchanger"
    };
    static Fi input, output, dir;
    MapAssetsDialog assets;
    Fi next;
    int phase, index;
    long waitUntil;

    public static void main(String[] args) {
        launch(args, P1EditorRoundTrip::new, false);
    }

    static void launch(String[] args, java.util.function.Supplier<P1EditorRoundTrip> app, boolean audio) {
        if (args.length < 2) throw new IllegalArgumentException("Expected pack.zip PatchEditor.jar [content-id ...]");
        if (args.length > 2) ids = Arrays.copyOfRange(args, 2, args.length);
        input = new Fi(args[0]);
        dir = new Fi(System.getProperty("test.output", "dist/p1-ui")).child("run-" + System.currentTimeMillis());
        output = dir.child("roundtrip.zip");
        var home = dir.child("data");
        home.child("mods/config/PatchEditor").mkdirs();
        home.child("mods/config/PatchEditor/favorites.json").writeString("{}", false);
        new Fi(args[1]).copyTo(home.child("mods/PatchEditor.jar"));
        System.setProperty("mindustry.data.dir", home.absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = false;
        cfg.disableAudio = !audio;
        cfg.width = 1280;
        cfg.height = 720;
        cfg.vSyncEnabled = false;
        System.out.println("OUTPUT " + dir);
        new SdlApplication(app.get(), cfg);
    }

    @Override public void showFileChooser(FileChooser.FileChooserParams params) {
        if (next == null || params.open != next.exists()) throw new AssertionError("Unplanned file chooser");
        var file = next;
        next = null;
        System.out.println("PICK " + file);
        params.handleChooseResult(file);
    }

    void click(String key) {
        String label = Core.bundle.get(key);
        TextButton b = Core.scene.getDialog().find(e -> e instanceof TextButton t && label.contentEquals(t.getText()));
        if (b == null || b.isDisabled()) throw new AssertionError("Missing/disabled " + label);
        b.fireClick();
    }

    void icon(Object image) {
        if (Core.scene.getDialog() != assets) throw new AssertionError("Assets dialog covered");
        ImageButton b = assets.find(e -> e instanceof ImageButton i && i.getImage().getDrawable() == image);
        if (b == null || b.isDisabled()) throw new AssertionError("No icon " + image);
        b.fireClick();
    }

    void capture(String file) {
        ScreenUtils.saveScreenshot(dir.child(file + ".png"));
    }

    void openEditor() {
        Table list = Reflect.get(assets, "list");
        var buttons = list.getCells().select(c -> c.get() instanceof ImageButton b
            && b.getImage().getDrawable() == Icon.edit);
        var rows = state.data.getContent();
        if (buttons.size != rows.size) throw new AssertionError("PatchEditor did not mount all rows");
        buttons.get(rows.indexOf(a -> a.name.equals(ids[index]))).get().fireClick();
    }

    void apply(Dialog dialog) throws IOException {
        ContentAsset asset = Reflect.get(dialog, "asset");
        if (!asset.name.equals(ids[index])) throw new AssertionError(asset);
        next = dir.child(ids[index] + ".json");
        try (var zip = new ZipFile(input.file())) {
            next.writeBytes(zip.getInputStream(zip.getEntry(asset.getFullPath())).readAllBytes());
        }
        click("asset.content.import.file");
    }

    void compare() throws IOException {
        try (var src = new ZipFile(input.file()); var dst = new ZipFile(output.file())) {
            int checked = 0;
            for (var entry : src.stream().toList()) {
                if (entry.isDirectory() || entry.getName().startsWith("sprites/generated/")) continue;
                var copy = dst.getEntry(entry.getName());
                if (copy == null || !Arrays.equals(src.getInputStream(entry).readAllBytes(),
                        dst.getInputStream(copy).readAllBytes())) throw new AssertionError(entry.getName());
                checked++;
            }
            long count = dst.stream().filter(e -> !e.isDirectory() && !e.getName().startsWith("sprites/generated/")).count();
            if (count != checked) throw new AssertionError("Unexpected new source files");
            System.out.println("ZIP input=" + src.size() + " output=" + dst.size() + " source-identical=" + checked);
        }
    }

    static void checkAsset(ContentAsset asset) {
        if (asset == null || asset.errored) throw new AssertionError(asset);
        if (asset.warnings.isEmpty()) return;
        // The muted v160.8 editor reports this on the unmodified pack as well.
        if (!Core.audio.initialized() && asset.name.equals("wake") && asset.warnings.size == 1 &&
                asset.warnings.first().contains("Sound not found: dp-sonar")) {
            System.out.println("BASELINE warning " + asset.warnings);
            return;
        }
        throw new AssertionError(asset.name + " " + asset.warnings);
    }

    void verify(String stage) {
        for (String id : ids) {
            var asset = state.data.getContent().find(a -> id.equals(a.name));
            checkAsset(asset);
        }
        for (String name : new String[]{"cyano", "cyanonorm"}) {
            var unit = content.unit("dp-" + name);
            var part = (mindustry.entities.part.RegionPart)unit.parts.first();
            if (part.outline || !part.name.equals(unit.name + "-region") || !Core.atlas.has(part.name)
                    || !unit.cellRegion.found() || !unit.fullIcon.found()) throw new AssertionError(name);
        }
        for (String id : new String[]{"doralian-melter", "crystal-thorium-wall",
                "neat-crystal-thorium-wall", "micro-electricity-heater"}) {
            var block = content.block("dp-" + id);
            if (!block.region.found() || !block.uiIcon.found()) throw new AssertionError(id);
        }
        if (!state.data.getMissingAssets().isEmpty()) throw new AssertionError("Missing assets");
        System.out.println(stage + " total=" + state.data.getAllAssets().size +
            " content=" + state.data.getContent().size + " checked=" + ids.length + " missing=0");
    }

    @Override public void update() {
        try {
            super.update();
            if (!clientLoaded || System.currentTimeMillis() < waitUntil) return;
            var dialog = Core.scene.getDialog();
            System.out.println("STEP " + phase + " " + (dialog == null ? "-" : dialog.getClass() + " " + dialog.title.getText()));
            switch (phase++) {
                case 0 -> {} // Let deferred client initialization finish.
                case 1 -> {
                    var mod = mods.getMod("patch-editor");
                    if (!mod.enabled() || !mod.meta.version.equals("1.19")) throw new AssertionError("mod unavailable");
                    System.out.println("MOD " + mod.meta.version + " " + mod.main);
                    Object info = Reflect.get(ui.editor, "infoDialog");
                    assets = Reflect.get(info, "patches");
                    assets.show();
                }
                case 2 -> { capture("start"); click("back"); } // First-use guide.
                case 3 -> icon(Icon.menu);
                case 4 -> { capture("menu"); next = input; click("asset.importzip"); }
                case 5 -> {} // The import callback starts the result dialog animation.
                case 6 -> { capture("import"); verify("IMPORT"); click("ok"); }
                case 7 -> icon(Icon.box);
                case 8 -> {
                    if (index == 0) capture("list");
                    openEditor();
                }
                case 9 -> {
                    if (index == 0) capture("editor");
                    apply(dialog);
                }
                case 10 -> {
                    ContentAsset a = Reflect.get(dialog, "asset");
                    checkAsset(a);
                    if (next != null) throw new AssertionError("File not applied");
                    System.out.println("APPLY " + a.name);
                    click("back");
                    if (++index < ids.length) phase = 8;
                }
                case 11 -> icon(Icon.menu);
                case 12 -> { next = output; click("asset.exportzip"); }
                case 13 -> { capture("export"); compare(); icon(Icon.menu); }
                case 14 -> click("asset.clearall");
                case 15 -> click("ok");
                case 16 -> {
                    if (!state.data.getAllAssets().isEmpty()) throw new AssertionError("not cleared");
                    capture("empty");
                    icon(Icon.menu);
                }
                case 17 -> { next = output; click("asset.importzip"); }
                case 18 -> {}
                case 19 -> { capture("reimport"); verify("REIMPORT"); click("ok"); }
                case 20 -> { capture("restored"); System.exit(0); }
            }
            waitUntil = System.currentTimeMillis() + 400;
        } catch (Throwable t) {
            t.printStackTrace();
            capture("failure");
            System.exit(1);
        }
    }
}

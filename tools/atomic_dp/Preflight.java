import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Log;
import mindustry.core.Logic;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.core.Version;
import mindustry.io.MapIO;
import mindustry.mod.Mods;
import mindustry.net.Net;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static mindustry.Vars.*;

/**
 * One map per JVM, JDK 17 and a matching Mindustry server-release.jar.
 * Run in a disposable working directory:
 * java -Xmx112m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -cp JAR:CLASSES Preflight MAP
 * (use a semicolon for the classpath separator on Windows).
 * Loads only the world and embedded data. No game ticks, mod scan or network provider.
 */
public final class Preflight implements ApplicationListener {
    private final Path scratch;
    private final AtomicInteger errors = new AtomicInteger();

    private Preflight(Path source) throws IOException {
        scratch = Files.createTempDirectory(Path.of(".").toAbsolutePath(), "preflight-");
        // Keep SaveIO away from any sibling backup files and the original map.
        Files.copy(source, scratch.resolve("candidate.msav"));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Usage: Preflight <mapfile>");
        var check = new Preflight(Path.of(args[0]));
        headless = true;
        loadLocales = false;
        platform = new Platform() {};
        net = new Net(null);
        new HeadlessApplication(check, error -> {
            error.printStackTrace(System.err);
            System.exit(1);
        });
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalStateException(message);
    }

    @Override
    public void init() {
        try {
            check();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void check() throws IOException {
        var logger = Log.logger;
        Log.logger = (level, text) -> {
            if (level == Log.LogLevel.err) errors.incrementAndGet();
            logger.log(level, text);
        };
        Core.settings.setDataDirectory(new Fi(scratch.resolve("data").toFile()));
        loadSettings();
        mods = new Mods() {
            @Override public void load() {} // Never load code from an installed mod.
        };
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        logic = new Logic();

        var map = MapIO.createMap(new Fi(scratch.resolve("candidate.msav").toFile()), true);
        var rules = map.rules();
        world.loadMap(map, rules);
        require(!world.isInvalidMap() && state.map == map, "World did not load");
        require(map.width > 0 && map.height > 0 && world.width() == map.width && world.height() == map.height,
            "Invalid map dimensions");
        // Resolve the original rules again with the map's DP content registered.
        state.rules = map.rules();
        var missing = state.data.getMissingAssets();
        require(missing.isEmpty(), "Missing DP assets: " + missing);
        for (var patch : state.data.getPatches()) {
            require(!patch.error, "DP patch failed: " + patch.path + " " + patch.warnings);
        }
        for (var asset : state.data.getContent()) {
            require(!asset.errored && asset.content != null && !asset.content.hasErrored(),
                "DP content failed: " + asset.path + " " + asset.warnings);
        }
        var block = content.block("dp-atomic-transmutator");
        require(block != null && block.isPatchContent(), "Missing dp-atomic-transmutator");
        require(errors.get() == 0, "Mindustry logged " + errors.get() + " errors");
        System.out.printf("ASDP-OK build=%s size=%dx%d pvp=%s canGameOver=%s assets=%d content=%d%n",
            Version.buildString(), world.width(), world.height(), state.rules.pvp, state.rules.canGameOver,
            state.data.getAllAssets().size, state.data.getContent().size);
        System.exit(0);
    }
}

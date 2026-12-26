import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.mod.Mods;
import mindustry.net.Net;
import mindustry.type.Category;
import mindustry.ui.fragments.PlacementFragment;
import mindustry.world.Build;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.environment.OverlayFloor;
import mindustry.world.meta.Attribute;
import mindustry.world.meta.BuildVisibility;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static mindustry.Vars.*;

/** JDK 17. Run with Mindustry on the classpath, one embedded Harbor map per JVM. */
public final class HarborFloorCheck implements ApplicationListener {
    private static Path scratch;

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("HarborFloorCheck MAP.msav");
        scratch = Files.createTempDirectory("harbor-floors-");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> new Fi(scratch.toFile()).deleteDirectory()));
        Files.copy(Path.of(args[0]), scratch.resolve("test.msav"));
        headless = true;
        loadLocales = false;
        platform = new Platform() {};
        net = new Net(null);
        new HeadlessApplication(new HarborFloorCheck(), e -> {
            e.printStackTrace();
            System.exit(1);
        });
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(new Fi(scratch.resolve("data").toFile()));
            loadSettings();
            mods = new Mods() { @Override public void load() {} };
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            logic = new Logic();
            netServer = new NetServer();
            var map = MapIO.createMap(new Fi(scratch.resolve("test.msav").toFile()), true);
            world.loadMap(map, map.rules());
            state.rules = map.rules();
            if (world.isInvalidMap() || state.map != map || !state.rules.infiniteResources)
                throw new IllegalStateException("Expected a sandbox map");
            for (var patch : state.data.getPatches())
                if (patch.error) throw new IllegalStateException("Invalid patch " + patch.path);
            checkMenu();
            System.exit(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void checkMenu() throws Exception {
        var zh = new Properties();
        try (var in = HarborFloorCheck.class.getResourceAsStream("/bundles/bundle_zh_CN.properties")) {
            if (in != null) zh.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        // Use the game's package-private menu filter, including its environment checks.
        var filter = PlacementFragment.class.getDeclaredMethod("getByCategory", Category.class);
        filter.setAccessible(true);
        var menu = (Seq<?>) filter.invoke(new PlacementFragment(), Category.effect);
        var failures = new ArrayList<String>();
        int count = 0;
        for (var block : content.blocks()) {
            if (!(block instanceof Floor f) || f instanceof OverlayFloor || f.name.startsWith("dp-")) continue;
            var bonus = new StringJoiner(" ");
            for (var a : Attribute.all)
                if (f.attributes.get(a) > 0) bonus.add(a.name + "=" + f.attributes.get(a));
            if (bonus.length() == 0) continue;
            count++;
            boolean visible = menu.contains(entry -> entry == f);
            boolean free = f.buildVisibility == BuildVisibility.sandboxOnly && f.requirements.length == 0;
            boolean place = Build.validPlace(f, Team.sharded, 50, 50, 0); // Open tile in B3.
            if (!visible || !free || !place) failures.add(f.name);
            System.out.printf("%s %s %s %s menu=%b freeSandbox=%b place=%b%n", f.name,
                zh.getProperty("block." + f.name + ".name", f.localizedName), f.category, bonus, visible, free, place);
        }
        if (count != 26 || !failures.isEmpty())
            throw new IllegalStateException("Expected 26 vanilla bonus floors, found " + count + ", failed " + failures);
        System.out.printf("PASS %s floors=%d%n", Version.buildString(), count);
    }
}

import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.content.Blocks;
import mindustry.core.Logic;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.core.Version;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.maps.Map;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.DataAsset;
import mindustry.mod.data.DataAssetType;
import mindustry.net.Net;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static mindustry.Vars.*;

/** Run from the repository root with the v160.8 server jar and RuinMap on the classpath. */
public final class RuinMapIO implements ApplicationListener {
    private final Fi output;
    private final Path batteries;

    private RuinMapIO(String file, Path batteries) {
        output = new Fi(Path.of(file).toAbsolutePath().toFile());
        this.batteries = batteries;
    }

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) throw new IllegalArgumentException("RuinMapIO output.msav [batteries.json]");
        Path batteries = Path.of(args.length > 1 ? args[1] : "tools/lost-ring-batteries.json");
        headless = true;
        loadLocales = false;
        platform = new Platform() {};
        net = new Net(null);
        new HeadlessApplication(new RuinMapIO(args[0], batteries), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    // Use the checked-in atlas, sounds and patches as well as the JSON definitions.
    private static int loadAssets() throws IOException {
        var assets = new Seq<DataAsset>();
        for (var kind : DataAssetType.all) {
            var dir = Path.of("assets", kind.folder);
            if (!Files.isDirectory(dir)) continue;
            try (var files = Files.walk(dir)) {
                for (var path : files.filter(Files::isRegularFile).sorted().toList()) {
                    var file = new Fi(path.toFile());
                    if (!kind.extensions.contains(file.extension())) continue;
                    if (kind == DataAssetType.content) {
                        var folder = file.parent().name();
                        var type = java.util.Arrays.stream(ContentAsset.loadableContent)
                            .filter(t -> folder.equals(t.folderName)).findFirst().orElseThrow();
                        assets.add(new ContentAsset(file.name(), type, file.readString("UTF-8")));
                    } else {
                        var a = kind.create();
                        a.readFromZip(dir.relativize(path).toString().replace('\\', '/'), file);
                        assets.add(a);
                    }
                }
            }
        }
        assets.sort();
        state.data.load(assets);
        return assets.size;
    }

    private static void checkAssets(int total) {
        require(state.data.getAllAssets().size == total && state.data.getMissingAssets().isEmpty(), "Incomplete DP");
        require(content.block("dp-atomic-transmutator") != null, "Missing Atomic States content");
        for (var p : state.data.getPatches()) require(!p.error, p.path + " " + p.warnings);
        for (var a : state.data.getContent()) {
            require(!a.errored && a.content != null && !a.content.hasErrored(), a.path + " " + a.warnings);
        }
    }

    private record Processor(int x, int y, String script, int... cells) {
        String source() throws IOException {
            return Files.readString(Path.of("scripts", script + "-wp.mlog")).replace("\r", "");
        }

        void install() throws IOException {
            world.tile(x, y).setBlock(Blocks.worldProcessor, Team.sharded, 0);
            var wp = (LogicBuild)world.build(x, y);
            for (int i = 0; i < cells.length; i += 2) {
                int cx = cells[i], cy = cells[i + 1];
                world.tile(cx, cy).setBlock(Blocks.worldCell, Team.sharded, 0);
                wp.links.add(new LogicLink(cx, cy, "cell" + (i / 2 + 1), true));
            }
            wp.updateCode(source(), false, null);
        }

        void verify() throws IOException {
            var wp = (LogicBuild)world.build(x, y);
            require(wp.enabled && wp.team == Team.sharded && wp.code.equals(source()), script);
            require(wp.executor.initialized() && wp.links.size * 2 == cells.length, script);
            for (var ins : wp.executor.instructions) require(!(ins instanceof LExecutor.NoopI), script);
            for (int i = 0; i < cells.length; i += 2) {
                var link = wp.links.get(i / 2);
                var cell = world.tile(link.x, link.y);
                require(link.x == cells[i] && link.y == cells[i + 1] && link.name.equals("cell" + (i / 2 + 1))
                    && cell.block() == Blocks.worldCell && cell.team() == wp.team, script + " " + link.name);
            }
        }
    }

    private static final Processor[] suite = {
        new Processor(0, 0, "mcv-core", 1, 0),
        new Processor(0, 1, "entangle-logistics", 3, 1, 4, 1),
        new Processor(1, 1, "scathe-antimissile"),
        new Processor(2, 1, "doralia-ecology"),
        new Processor(5, 1, "entangle-operator"),
        new Processor(0, 2, "doralia-mining")
    };

    @Override public void init() {
        try {
            // Isolate cached assets and settings from both the installed game and previous exports.
            Core.settings.setDataDirectory(new Fi("dist/io/run-" + System.nanoTime()));
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            logic = new Logic();
            int count = loadAssets();
            checkAssets(count);
            world.beginMapLoad();
            world.resize(RuinMap.W, RuinMap.H).fill();
            RuinMap.build(batteries);
            for (int y = 0; y <= 2; y++) for (int x = 0; x <= 5; x++) {
                var t = world.tile(x, y);
                require(t.build == null, "Occupied processor bay at " + x + "," + y);
                t.setBlock(Blocks.air);
                t.setFloor(Blocks.darkPanel3.asFloor());
            }
            for (var wp : suite) wp.install();
            world.endMapLoad();

            var tags = new StringMap();
            tags.put("name", RuinMap.name);
            tags.put("description", RuinMap.description);
            tags.put("author", RuinMap.author);
            tags.put("genfilters", "[]");
            output.parent().mkdirs();
            MapIO.writeMap(output, new Map(tags), true);
            logic.reset();
            var map = MapIO.createMap(output, true);
            world.loadMap(map, map.rules());
            require(!world.isInvalidMap() && state.map == map, "Failed to reload " + output);
            state.rules = map.rules();
            require(map.width == RuinMap.W && map.height == RuinMap.H && map.name().equals(RuinMap.name), "Metadata");
            require(state.rules.attackMode && Team.sharded.core() != null && Team.crux.core() != null, "Attack mode");
            require(!state.rules.disableWorldProcessors, "World processors disabled");
            checkAssets(count);
            for (var wp : suite) wp.verify();
            require(world.tile(2, 0).block() == Blocks.air, "MCV staging tile");
            System.out.printf("PASS v%s %s %dx%d assets=%d enemy cores=%d bytes=%d%n",
                Version.buildString(), map.name(), map.width, map.height, count, Team.crux.cores().size, output.length());
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

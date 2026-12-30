import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.StringMap;
import arc.util.serialization.JsonReader;
import arc.util.serialization.JsonValue;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.net.Net;
import mindustry.world.Tile;
import mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild;
import mindustry.world.blocks.distribution.Sorter.SorterBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;

/** Two-pass MBO trial on a copy of the actual Lost Ring map. Never reshapes terrain. */
public final class RuinClusters implements ApplicationListener {
    private final Path base, dir;
    private final boolean apply;

    RuinClusters(String[] args) {
        base = Path.of(args[0]).toAbsolutePath();
        dir = Path.of(args[1]).toAbsolutePath();
        apply = args.length == 3;
    }

    static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    static void clearLine(int x, int y, String item, int gx, int gy, String gun) {
        var start = world.build(x, y);
        var target = world.build(gx, gy);
        require(start instanceof UnloaderBuild u && u.sortItem == content.item(item)
                && target != null && target.block.name.equals(gun), "Unexpected endpoints at " + x);
        var line = new LinkedHashSet<Tile>();
        int heading = start.rotation, span = 0;
        Tile t = start.tile;
        while (t.build != target) {
            require(t.team() == Team.crux && line.add(t) && line.size() < 100, "Invalid feed " + t);
            if (t.build instanceof ItemBridgeBuild b && b.link != -1) {
                Tile to = world.tile(b.link);
                require(to.build instanceof ItemBridgeBuild end && end.link == -1
                        && (t.x == to.x || t.y == to.y), "Unexpected bridge");
                span += Math.abs(t.x - to.x) + Math.abs(t.y - to.y) - 1;
                heading = t.absoluteRelativeTo(to.x, to.y);
                t = to;
                continue;
            }
            if (!(t.build instanceof ItemBridgeBuild)) {
                require(t.build == start || t.block() == Blocks.titaniumConveyor, "Branched line " + t);
                heading = t.build.rotation;
            }
            t = t.nearby(heading);
        }
        System.out.printf("BASE %s occupied=%d length=%d%n", gun, line.size(), line.size() + span);
        for (Tile tile : line) tile.setAir();
    }

    static void export(Path path) throws Exception {
        try (var out = Files.newBufferedWriter(path)) {
            out.write("x\ty\tfloor\tblock\trotation\tresource\tbuildable\twater\tslots\tinsulated\n");
            for (Tile t : world.tiles) {
                if (!(t.x >= 363 && t.x < 472 || t.x >= 762 && t.x < 870)) continue;
                var drop = t.drop();
                var floor = t.floor();
                out.write(t.x + "\t" + t.y + "\t" + floor.name + "\t" + t.block().name + "\t"
                    + (t.build == null ? 0 : t.build.rotation) + "\t" + (drop == null ? "-" : drop.name)
                    + "\t" + (floor.placeableOn && !floor.isLiquid && !floor.solid)
                    + "\t" + (floor.liquidDrop == mindustry.content.Liquids.water) + "\t"
                    + (t.block() instanceof PowerNode node && t.build != null && t.build.tile == t
                       && t.team() == Team.crux ? node.maxNodes - t.build.power.links.size : -1)
                    + "\t" + t.block().insulated + "\n");
            }
        }
    }

    static void install(JsonValue entry) {
        int x = entry.getInt("x"), y = entry.getInt("y");
        var block = content.block(entry.getString("block"));
        require(block != null && block.size == entry.getInt("size"), "DP size mismatch at " + entry);
        for (int a = -(block.size - 1)/2; a <= block.size/2; a++)
            for (int b = -(block.size - 1)/2; b <= block.size/2; b++) {
                var tile = world.tile(x + a, y + b);
                require(tile != null && tile.block() == Blocks.air, "Collision at " + tile);
                var floor = tile.floor();
                boolean water = floor.liquidDrop == mindustry.content.Liquids.water;
                require(block == Blocks.mechanicalPump ? water : (floor.placeableOn && !floor.isLiquid
                    && !floor.solid || block == Blocks.conduit && water), "Floor at " + tile);
            }
        var tile = world.tile(x, y);
        tile.setBlock(block, Team.crux, entry.getInt("rotation"));
        if (tile.build instanceof UnloaderBuild u) {
            u.sortItem = entry.has("filter") ? content.item(entry.getString("filter")) : null;
            require(!entry.has("filter") || u.sortItem != null, "Unknown unloader filter");
        } else if (tile.build instanceof SorterBuild sorter) {
            sorter.sortItem = content.item(entry.getString("filter"));
            require(sorter.sortItem != null, "Missing sorter filter");
        }
        if (entry.has("link")) {
            var p = entry.require("link");
            ((ItemBridgeBuild)tile.build).link = world.tile(p.getInt(0), p.getInt(1)).pos();
        }
    }

    static void wire(int x, int y, int tx, int ty) {
        Building n = world.build(x,y), b = world.build(tx,ty);
        require(n.block instanceof PowerNode node && n.team == Team.crux && n.team == b.team
            && node.linkValid(n,b) && n.power.links.size < node.maxNodes, "Bad wire " + n + " -> " + b);
        if (!n.power.links.contains(b.pos())) n.power.links.add(b.pos());
        if (!b.power.links.contains(n.pos())) b.power.links.add(n.pos());
    }

    void trial() throws Exception {
        var input = MapIO.createMap(new Fi(base.toFile()), true);
        world.loadMap(input, input.rules());
        state.rules = input.rules();
        require(input.width == 1008 && input.height == 96 && !world.isInvalidMap()
            && state.rules.attackMode && Team.crux.cores().size == 8 && state.data.getMissingAssets().isEmpty(),
            "Expected original Lost Ring with embedded DP");
        var wp = (LogicBuild)world.build(6,1);
        require(wp.code.equals(Files.readString(Path.of("scripts/lost-ring-wp.mlog")).replace("\r", "")),
            "Unexpected mission script");
        clearLine(413,39,"graphite",379,37,"ripple");
        clearLine(810,44,"surge-alloy",799,45,"foreshadow");
        if (!apply) {
            export(dir.resolve("terrain.tsv"));
            return;
        }
        var plan = new JsonReader().parse(Files.readString(dir.resolve("install.json")));
        for (var e : plan.require("placements")) install(e);
        for (var p : plan.require("power")) wire(p.getInt(0), p.getInt(1), p.getInt(2), p.getInt(3));
        // Allocate finite raw materials once using the original saved-game flag.
        StringBuilder grant = new StringBuilder();
        for (var e : plan.require("stock")) {
            require(content.item(e.name) != null && e.asInt() > 0, "Bad initial stock");
            grant.append("setprop @").append(e.name).append(" depot ").append(e.asInt()).append('\n');
        }
        wp.updateCode(wp.code.replace("setprop @surge-alloy depot 300\n", grant.toString())
            .replace("setprop @silicon depot 1800", "setprop @silicon depot 2760"), false, null);
        for (var i : wp.executor.instructions) require(!(i instanceof LExecutor.NoopI), "Broken mission script");
        var tags = new StringMap();
        String label = switch (plan.getString("supply_mode", "hybrid")) {
            case "factory" -> "厂间共享试排";
            case "belt" -> "带式试排";
            case "hybrid" -> "试排";
            default -> throw new IllegalArgumentException("Unknown supply mode");
        };
        tags.put("name", input.name() + " [#f9c27a]" + label + "[]");
        tags.put("author", input.author());
        tags.put("description", "MBO · 航站贴炮，铸炮厂就近冶炼。\n" + input.description());
        tags.put("genfilters", "[]");
        var path = dir.resolve("A-失环-集群试排.msav");
        require(!path.equals(base) && !Files.isSymbolicLink(path), "Unsafe output");
        MapIO.writeMap(new Fi(path.toFile()), new mindustry.maps.Map(tags), true);
        System.out.printf("WROTE %s bytes=%d%n", path, Files.size(path));
    }

    @Override public void init() {
        try {
            Files.createDirectories(dir);
            Core.settings.setDataDirectory(new Fi(Files.createTempDirectory(dir, "game-").toFile()));
            headless = true;
            loadLocales = false;
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic();
            netServer = new NetServer();
            trial();
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    public static void main(String[] args) {
        if (args.length != 2 && !(args.length == 3 && args[2].equals("--apply")))
            throw new IllegalArgumentException("RuinClusters original.msav workdir [--apply]");
        platform = new Platform(){};
        net = new Net(platform.getNet());
        new HeadlessApplication(new RuinClusters(args), e -> {e.printStackTrace(); System.exit(1);});
    }
}

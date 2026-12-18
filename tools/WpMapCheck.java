import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.*;
import mindustry.logic.LAssembler;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;
import static mindustry.Vars.*;

/**
 * JDK 17, Mindustry headless v160.8. Run once per map, from the repository root.
 * java -Dfile.encoding=UTF-8 -cp server-release.jar tools/WpMapCheck.java MAP [--quick|--full|--blocked|--sealed]
 * No mode = inventory only. Simulation modes are for the 360x360 Radiation Sickness map.
 * The optional third argument is a directory of source scripts for a strict comparison.
 */
public class WpMapCheck implements ApplicationListener {
    private static final String FLAG = "as-radiation-outbreak-v1";
    private static final Set<String> SUITE = Set.of("mcv-core", "scathe-antimissile",
        "entangle-logistics", "doralia-ecology", "radiation-sickness");
    private static final Pattern DP = Pattern.compile("@(?:status-)?dp-[a-zA-Z0-9-]+");
    private final Map<String, LogicBuild> processors = new TreeMap<>();
    private static String[] argv;

    public static void main(String[] args) {
        if (args.length < 1 || args.length > 3) throw new IllegalArgumentException("MAP [mode [sourceDir]]");
        argv = args;
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpMapCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("dist/wp-check-" + System.nanoTime()));
            loadLocales = false;
            headless = true;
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
            var map = MapIO.createMap(new Fi(Path.of(argv[0]).toAbsolutePath().toFile()), true);
            var rules = map.rules();
            world.loadMap(map, rules);
            state.rules = rules;
            System.out.printf("map=%s size=%dx%d pvp=%s canGameOver=%s%n",
                argv[0], world.width(), world.height(), rules.pvp, rules.canGameOver);
            inventory();
            if (argv.length > 1) exercise(argv[1]);
            System.exit(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static String identify(String code) {
        if (code.contains("@dp-aleph") && code.contains("cell1")) return "mcv-core";
        if (code.contains("@dp-entangle-anchor") && code.contains("@dp-entangle-vault")) return "entangle-logistics";
        if (code.contains("@scathe-missile") && code.contains("@titanium")) return "scathe-antimissile";
        if (code.contains("set doralia.team ") && code.contains("@dp-activated-doralia")) return "doralia-ecology";
        if (code.contains("outbreakSec") && code.contains("@dp-activated-doralia")) return "radiation-sickness";
        return null;
    }

    private static String normalize(String code) {
        return LAssembler.write(LAssembler.read(code, true)).strip();
    }

    private static String hash(String code) throws Exception {
        var bytes = MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(bytes).substring(0, 16);
    }

    private void inventory() throws Exception {
        int total = 0;
        var missing = new TreeSet<String>();
        var src = Path.of(argv.length > 2 ? argv[2] : "scripts");
        for (var b : Groups.build) {
            if (!(b instanceof LogicBuild l) || !b.block.privileged) continue;
            total++;
            String name = identify(l.code);
            if (name == null) continue;
            var source = Files.readString(src.resolve(name + "-wp.mlog"));
            // Only this map opts into restoring the normal victory rule.
            if (name.equals("mcv-core") && l.code.contains("set manage.gameover 1") && state.rules.canGameOver)
                source = source.replace("set manage.gameover 0", "set manage.gameover 1");
            var raw = normalize(l.code);
            if (name.equals("mcv-core") && raw.contains("set manage.gameover 1"))
                System.out.println("  MCV manages last-core protection");
            var ref = normalize(source);
            var tokens = DP.matcher(raw.replaceAll("\"[^\"]*\"", ""));
            while (tokens.find()) {
                var value = logicVars.get(tokens.group(), true);
                if (value == null || value.obj() == null) missing.add(tokens.group());
            }
            System.out.printf("%s (%d,%d) team=%d enabled=%s instructions=%d code=%s source=%s %s%n",
                name, b.tileX(), b.tileY(), b.team.id, b.enabled, l.executor.instructions.length,
                hash(raw), hash(ref), raw.equals(ref) ? "MATCH" : "DIFF");
            for (var link : l.links) {
                var t = world.tile(link.x, link.y);
                System.out.printf("  %s=(%d,%d) %s%n", link.name, link.x, link.y, t == null ? "OUTSIDE" : t.block());
            }
            if (name.equals("entangle-logistics"))
                raw.lines().filter(s -> s.startsWith("set logScale ") || s.startsWith("set blockReward ")
                    || s.startsWith("sensor synEff ")).distinct().forEach(s -> System.out.println("  " + s));
            if (argv.length > 2) require(raw.equals(ref), "script mismatch " + name);
            if (processors.put(name, l) != null && argv.length > 1)
                throw new IllegalStateException("duplicate processor " + name);
        }
        var absent = new TreeSet<>(SUITE);
        absent.removeAll(processors.keySet());
        System.out.printf("privileged=%d missingScripts=%s missingDP=%s%n", total, absent, missing);
        if (argv.length > 1) require(missing.isEmpty(), "unresolved DP references " + missing);
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    private static void tick() {
        Time.delta = 1;
        logic.update();
    }

    private static Set<Integer> crystals() {
        var result = new TreeSet<Integer>();
        var crystal = content.block("dp-activated-doralia");
        for (var tile : world.tiles) if (tile.block() == crystal && tile.team().id == 4)
            result.add(tile.x * 360 + tile.y);
        return result;
    }

    private void exercise(String mode) {
        require(Set.of("--full", "--quick", "--blocked", "--sealed").contains(mode), "unknown mode");
        require(world.width() == 360 && world.height() == 360 && state.rules.pvp, "not Radiation Sickness");
        require(processors.keySet().equals(SUITE), "missing processors");
        require(state.rules.canGameOver && !state.rules.objectiveFlags.contains(FLAG), "unexpected launch rules");
        require(Team.get(4).cores().isEmpty(), "ecology team in use");
        var mcv = processors.get("mcv-core");
        var cell = world.tile(mcv.tileX()+1, mcv.tileY());
        require(cell.block() == Blocks.worldCell && cell.team() == mcv.team && mcv.links.size == 1
            && mcv.links.first().name.equals("cell1") && mcv.links.first().x == cell.x && mcv.links.first().y == cell.y
            && world.tile(mcv.tileX()+2, mcv.tileY()).block() == Blocks.air, "bad cell1 or staging tile");
        for (var wp : processors.values()) require(wp.enabled && wp.team.id == 1, "disabled or wrong owner " + wp);
        var event = processors.get("radiation-sickness");
        var blocked = mode.equals("--blocked");
        var sealed = mode.equals("--sealed");
        logic.play();
        Core.graphics = new arc.mock.MockGraphics(){ public float getDeltaTime(){ return 1f/60f; }};
        for (int i=0; i<180; i++) tick();
        for (var entry : processors.entrySet()) {
            var wp = entry.getValue();
            System.out.printf("running %s counter=%d ipt=%d%n", entry.getKey(), wp.executor.counter.numi(), wp.ipt);
            require(wp.enabled && wp.executor.counter.numi()>0 && !wp.executor.stop, "inactive " + entry.getKey());
        }
        require(mcv.executor.optionalVar("ready.cell").obj() == cell.build, "MCV cell not initialized");
        require(mcv.executor.optionalVar("manage.gameover").numi() == 1, "last core protection disabled");
        var logistics = processors.get("entangle-logistics");
        require(logistics.executor.optionalVar("frameCnt").numi() > 0, "no transfer scan");
        checkLogisticsCell(logistics, mcv);
        require(content.block("dp-entangle-anchor").itemCapacity == 60, "sender capacity mismatch");
        require(processors.get("doralia-ecology").executor.optionalVar("as.base").numi() > 0, "no ecology scan");
        if (blocked) world.tile(179,162).setBlock(Blocks.copperWall, Team.sharded);
        if (sealed) {
            for (int x=176; x<=183; x++) for (int y=159; y<=166; y++)
                world.tile(x,y).setBlock(Blocks.copperWall, Team.sharded);
        }
        if (!mode.equals("--full")) state.tick = 35995;
        for (int i=0; i<36200 && !state.rules.objectiveFlags.contains(FLAG); i++) tick();
        require(state.tick >= 36000 && state.tick < 36150 && state.rules.objectiveFlags.contains(FLAG),
            "outbreak timing " + state.tick);
        System.out.println("event counter=" + event.executor.counter.numi() + " candidate=" + event.executor.optionalVar("candidate").numi());
        var sites = crystals();
        require(sites.size() == (sealed ? 0 : 16), "unexpected crystal sites " + sites);
        for (int pos : sites) require(sites.contains((359-pos%360)*360 + pos/360), "asymmetric cluster");
        if (sealed) {
            require(event.executor.optionalVar("candidate").numi() == 49, "search not exhausted");
            for (int x=176; x<=183; x++) for (int y=159; y<=166; y++)
                require(world.tile(x,y).block() == Blocks.copperWall, "overwritten wall in sealed zone");
        } else if (blocked) require(world.tile(179,162).block() == Blocks.copperWall, "wall overwritten");
        else require(sites.contains(179*360+162), "unexpected outbreak site");
        System.out.printf("PASS %s outbreak tick=%.0f nodes=%d blocked=%s%n", mode, state.tick, sites.size(), blocked);
        for (int i=0; i<10; i++) tick();
        require(event.executor.stop && !state.gameOver, "event failed to finish");
        for (var wp : processors.values()) if (wp != event) require(wp.enabled && !wp.executor.stop, "stopped " + wp);
        var copy = Core.settings.getDataDirectory().child("after.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        require(state.rules.objectiveFlags.contains(FLAG), "event flag not persisted");
        // Recompile only the event in the reloaded copy. No ecology tick during this assertion.
        var reloaded = (LogicBuild)world.tile(2,1).build;
        var before = crystals();
        reloaded.updateCode(reloaded.code, false, null);
        reloaded.executor.stop = false;
        reloaded.executor.counter.numval = 0;
        for (int i=0; i<500 && !reloaded.executor.stop; i++) reloaded.executor.runOnce();
        require(reloaded.executor.stop && before.equals(crystals()), "duplicated outbreak after reload");
        System.out.println("PASS save/load and one-shot event");
        // Resume the saved game before checking live links. A saved instruction
        // counter alone can be nonzero even while the world is still paused.
        var restored = (LogicBuild)world.tile(1,1).build;
        double oldFrame = restored.executor.optionalVar("frameCnt").num();
        double savedTick = state.tick;
        state.set(GameState.State.playing);
        for (int i=0; i<180; i++) tick();
        require(state.tick > savedTick && restored.executor.optionalVar("frameCnt").num() > oldFrame,
            "logistics did not resume after reload");
        for (var wp : processors.values()) {
            var loaded = (LogicBuild)world.tile(wp.tileX(), wp.tileY()).build;
            require(loaded.enabled, "disabled after reload " + loaded);
            if (wp != event) require(!loaded.executor.stop && loaded.executor.counter.numi() > 0,
                "not active after reload " + loaded);
        }
        checkLogisticsCell((LogicBuild)world.tile(1,1).build, (LogicBuild)world.tile(0,0).build);
        System.out.println("PASS all five enabled after reload, four continuing");
        checkReloadedRefill(restored);
    }

    // Only mutate the in-memory test world after all map and save assertions.
    // Five requests in one pass distinguish the linked queue from the 4-slot fallback.
    private static void checkReloadedRefill(LogicBuild logistics) {
        var team = Team.get(6);
        require(team.cores().isEmpty(), "need a free test team");
        var fuel = content.item("dp-entangle-operator");
        var copper = mindustry.content.Items.copper;
        world.tile(100,80).setBlock(Blocks.coreShard, team);
        var source = team.core().items;
        source.clear();
        source.set(copper, 1000);
        source.set(fuel, 1030);
        for (int i=0; i<5; i++) {
            int x = 110+i*5;
            world.tile(x,80).setBlock(content.block("dp-entangle-vault"), team);
            world.tile(x,80).build.items.set(fuel, 200);
            world.tile(x,82).setBlock(Blocks.unloader, team);
        }
        state.teams.updateTeamStats();
        int start = logistics.executor.optionalVar("frameCnt").numi();
        for (int i=0; i<40 && logistics.executor.optionalVar("frameCnt").numi()==start; i++) {
            Time.delta=1;
            state.tick++;
            logicVars.update();
            logistics.updateTile();
        }
        require(logistics.executor.optionalVar("frameCnt").numi()==start+1
            && logistics.executor.optionalVar("spool").obj()==world.tile(1,2).build,
            "reloaded processor did not use private memory");
        require(source.get(copper)==0 && source.get(fuel)==30, "wrong core debit after reload");
        for (int i=0; i<5; i++) {
            var stock=world.tile(110+i*5,80).build.items;
            require(stock.get(copper)==200 && stock.get(fuel)==0, "wrong refill after reload");
        }
        System.out.println("PASS reloaded logistics delivered 5 x 200 in one pass");
    }

    private static void checkLogisticsCell(LogicBuild logistics, LogicBuild mcv) {
        var scratch = world.tile(1,2);
        require(scratch.block() == Blocks.worldCell && scratch.team() == logistics.team
            && logistics.links.size == 1 && logistics.optionalLink("cell1") == scratch.build
            && logistics.executor.optionalVar("cell1").obj() == scratch.build,
            "bad logistics scratch at (1,2), tile=" + scratch.build + ", links=" + logistics.links.size
                + ", cell1=" + logistics.optionalLink("cell1") + ", var=" + logistics.executor.optionalVar("cell1").obj());
        require(mcv.optionalLink("cell1") == world.tile(1,0).build && mcv.optionalLink("cell1") != scratch.build,
            "MCV and logistics must have separate memory");
        System.out.println("PASS logistics cell (1,2), MCV cell (1,0)");
    }
}

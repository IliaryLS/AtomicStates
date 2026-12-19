import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.logic.LExecutor;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static mindustry.Vars.*;

/** v160.8, in memory only. WpEntangleCheck map.msav [script.mlog] [--cell]. */
public class WpEntangleCheck implements ApplicationListener {
    private static String map, source;
    private static boolean useCell, perTeam;
    private static final Team team = Team.get(6);
    private LExecutor exec;
    private int waitPc;

    public static void main(String[] args) throws Exception {
        var inputs = new ArrayList<>(List.of(args));
        useCell = inputs.remove("--cell");
        if (inputs.isEmpty() || inputs.size()>2)
            throw new IllegalArgumentException("WpEntangleCheck map.msav [script.mlog] [--cell]");
        map = inputs.get(0);
        var path = Path.of(inputs.size()==2 ? inputs.get(1) : "scripts/entangle-logistics-wp.mlog");
        // Resolve labels before loading the exact candidate, irrespective of the embedded version.
        var lines = new ArrayList<String>();
        var labels = new HashMap<String, Integer>();
        for (String raw : Files.readAllLines(path)) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.endsWith(":")) {
                check(labels.put(line.substring(0, line.length()-1), lines.size()) == null, "duplicate " + line);
            } else lines.add(line);
        }
        perTeam = lines.contains("sensor ti @this @team");
        check(perTeam || lines.contains("set ti minTeams"), "unknown team selection logic");
        lines.replaceAll(line -> {
            if (!line.startsWith("jump ")) return line;
            var parts = line.split(" ", 3);
            check(labels.containsKey(parts[1]), "unresolved " + line);
            return "jump " + labels.get(parts[1]) + " " + parts[2];
        });
        check(lines.size() <= 1000, "instruction limit");
        source = String.join("\n", lines);
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpEntangleCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/wp-stress/reg-team/entangle-" + System.nanoTime()));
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
        SaveIO.load(new Fi(map));
        // The in-memory test grid must preserve all embedded processors and private cells.
        var embedded = new IdentityHashMap<mindustry.gen.Building,Team>();
        for (var build : mindustry.gen.Groups.build) {
            if (build.block==Blocks.worldProcessor || build.block==Blocks.worldCell)
                embedded.put(build,build.team);
        }
        state.rules.disableWorldProcessors=false;
        logicVars.update();
        // Do not run or reconfigure any of the map's existing processors.
        check(world.build(94,90)==null,"processor test site occupied");
        world.tile(94,90).setBlock(Blocks.worldProcessor,team);
        var processor = (LogicBuild)world.build(94,90);
        if (useCell) {
            check(world.build(95,90)==null,"world-cell test site occupied");
            for (var build : mindustry.gen.Groups.build) if (build instanceof LogicBuild existing)
                for (var link : existing.links)
                    check(link.x!=95 || link.y!=90, "world-cell test site already linked");
            world.tile(95,90).setBlock(Blocks.worldCell,team);
            processor.links.add(new LogicLink(95,90,"cell1",true));
        }
        processor.updateCode(source);
        exec = processor.executor;
        check(exec.thisv.obj()==processor && processor.team==team && exec.privileged,
            "wrong world processor context");
        check(useCell ? exec.links.length==1 && exec.links[0]==world.build(95,90)
            && exec.links[0].team==team : exec.links.length==0, "unexpected processor links");
        waitPc = exec.instructions.length - 2;
        check(source.lines().count() == waitPc + 2 && source.split("\n")[waitPc].startsWith("wait "), "frame layout");
        testWithoutCore();
        testLogistics();
        testMining();
        embedded.forEach((build,owner) -> check(build.isValid() && build.team==owner,
            "test grid overwrote a map processor or world cell at " + build.tile));
        System.out.println("PASS " + exec.instructions.length + " instructions, perTeam=" + perTeam + ", cell=" + useCell);
        System.exit(0);
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    // Count one pass, omitting the scheduler wait. This is not a TPS benchmark.
    int runFrame() {
        state.teams.updateTeamStats();
        exec.team=exec.build.team;
        if (exec.counter.numval == waitPc) {
            exec.counter.numval++;
            exec.runOnce();
        }
        int steps = 0;
        int inTick = 0;
        while (exec.counter.numval != waitPc && steps++ < 500000) {
            exec.runOnce();
            if (++inTick==1000 || exec.yield) {
                exec.yield=false;
                inTick=0;
                state.tick++;
                logicVars.update();
            }
        }
        check(steps < 500000, "step limit");
        return steps;
    }

    void testWithoutCore() {
        // Shared maps may already have a team 6 core. Recolor just this test copy
        // to a free team for direct delivery, then restore it for the main suite.
        Team ownerWithoutCore=team;
        if (team.core()!=null) {
            for (int id=1;id<= (perTeam ? 255 : 6);id++) {
                if (id!=4 && Team.get(id).core()==null) {
                    ownerWithoutCore=Team.get(id);
                    break;
                }
            }
        }
        if (perTeam) check(ownerWithoutCore.core()==null,"fixture needs a coreless team");
        if (ownerWithoutCore!=team) exec.build.changeTeam(ownerWithoutCore);
        var fuel = content.item("dp-entangle-operator");
        // Lab maps can already contain logic near the conventional test grid.
        int start = -1;
        outer: for (int left=10;left+14<world.width();left++) {
            for (int x=left-1;x<=left+12;x++) for (int y=53;y<=57;y++)
                if (world.build(x,y)!=null) continue outer;
            start = left;
            break;
        }
        check(start>=0,"no free strip for coreless delivery");
        // Direct node delivery must work even with no Core. A per-team copy
        // must also leave the otherwise identical foreign pair untouched.
        for (int i=0;i<2;i++) {
            int x=start+8*i;
            var owner = i==0 ? ownerWithoutCore : Team.get(4);
            world.tile(x,54).setBlock(content.block("dp-entangle-anchor"),owner);
            world.tile(x+2,54).setBlock(content.block("dp-entangle-vault"),owner);
            world.tile(x+2,56).setBlock(Blocks.unloader,owner);
            ((UnloaderBuild)world.build(x+2,56)).sortItem=Items.copper;
            world.build(x,54).items.set(Items.copper,60);
            world.build(x+2,54).items.set(fuel,60);
        }
        runFrame();
        for (int i=0;i<2;i++) {
            int x=start+8*i;
            int sent = i==0 || !perTeam ? 60 : 0;
            var v=world.build(x+2,54).items;
            check(v.get(Items.copper)==sent && v.get(fuel)==60-sent &&
                world.build(x,54).items.get(Items.copper)==60-sent,"coreless transfer for pair " + i);
            if (perTeam && i==0) testPlayerSwitches(start,ownerWithoutCore);
            world.tile(x,54).setAir();
            world.tile(x+2,54).setAir();
            world.tile(x+2,56).setAir();
        }
        if (ownerWithoutCore!=team) exec.build.changeTeam(team);
        check(exec.build.team==team,"test processor failed to return to team 6");
    }

    // Use the ordinary, unprivileged control instruction, not an assignment
    // to Building.enabled. No core is available to absorb an unmatched stack.
    void testPlayerSwitches(int x, Team owner) {
        var a = world.build(x,54);
        var v = world.build(x+2,54);
        var u = (UnloaderBuild)world.build(x+2,56);
        var fuel = content.item("dp-entangle-operator");
        world.tile(x+5,54).setBlock(Blocks.microProcessor,owner);
        var micro = (LogicBuild)world.build(x+5,54);
        var devices = List.of(a,v,u);
        var program = new StringBuilder();
        for (int i=0; i<devices.size(); i++) {
            var device = devices.get(i);
            check(micro.validLink(device), "cannot link " + device);
            micro.links.add(new LogicLink(device.tileX(),device.tileY(),"target"+i,true));
            program.append("getlink target ").append(i).append("\n")
                   .append("control enabled target 0 0 0 0\nsensor active target @enabled\n")
                   .append("control enabled target 1 0 0 0\nsensor active target @enabled\n");
        }
        micro.updateCode(program.toString());
        var player = micro.executor;
        check(!player.privileged && player.links.length==3, "expected three regular player links");
        for (var device : devices) {
            a.items.set(Items.copper,60);
            v.items.set(Items.copper,0);
            v.items.set(fuel,60);
            for (int j=0; j<3; j++) player.runOnce();
            check(player.optionalVar("active").num()==0 && !device.enabled, "disable " + device);
            runFrame();
            check(!device.enabled && u.sortItem==Items.copper && a.items.get(Items.copper)==60 &&
                v.items.get(Items.copper)==0 && v.items.get(fuel)==60, "ignored player disable " + device);
            player.runOnce();
            player.runOnce();
            check(player.optionalVar("active").num()==1 && device.enabled, "enable " + device);
            runFrame();
            check(a.items.get(Items.copper)==0 && v.items.get(Items.copper)==60 && v.items.get(fuel)==0,
                "no recovery after enabling " + device);
            System.out.println("PASS micro-processor switch " + device.block.name);
        }
        micro.tile.setAir();
    }

    void testLogistics() {
        var vault = content.block("dp-entangle-vault");
        var anchor = content.block("dp-entangle-anchor");
        var fuel = content.item("dp-entangle-operator");
        check(anchor.itemCapacity == 60, "update the fixture DP to 60 first");
        var cu = Items.copper;
        var pb = Items.lead;
        world.tile(55,55).setBlock(Blocks.coreShard,team);
        var c = world.tile(55,55).build.items;
        c.clear();
        for (int i=0; i<32; i++) {
            int x = 30 + 4*i;
            world.tile(x,30).setBlock(vault, team);
            world.tile(x,32).setBlock(Blocks.unloader, team);
            world.tile(x,40).setBlock(anchor, team);
            world.tile(x,30).build.items.set(fuel,200);
            world.tile(x,40).build.items.set(cu,60);
            ((UnloaderBuild)world.tile(x,32).build).sortItem = pb;
        }
        runFrame();
        int mismatch = runFrame();
        System.out.println("32 unmatched pairs, steady instructions " + mismatch);
        check(mismatch < 15000, "demand filter regression");
        c.set(fuel,2500);
        runFrame();
        check(c.get(cu)==1200, "first 20 exact return slots");
        runFrame();
        check(c.get(cu)==1920 && c.get(fuel)==580, "overflow must drain in next pass");
        c.clear();
        var a = world.tile(30,40).build.items;
        var v = world.tile(30,30).build.items;
        var u = (UnloaderBuild)world.tile(30,32).build;
        for (int i=1; i<32; i++) world.tile(30+i*4,30).build.items.clear();
        u.sortItem = cu;
        v.set(fuel,10);
        v.set(cu,99);
        a.set(cu,60);
        a.set(pb,45);
        c.set(fuel,500);
        runFrame();
        check(v.get(cu)==109 && a.get(cu)==50 && c.get(cu)==0, "partial must stay at source");
        check(c.get(pb)==45 && c.get(fuel)==455, "only unmatched item should return");
        c.clear();
        u.sortItem = null;
        v.set(fuel,200);
        v.set(cu,200);
        a.set(pb,31);
        runFrame();
        check(v.get(pb)==31 && v.get(cu)==200 && a.get(cu)==50, "blocked first item");
        a.clear();
        v.clear();
        a.set(cu,30);
        v.set(fuel,100);
        runFrame();
        check(a.get(cu)==30, "30 must stay");
        a.set(cu,31);
        runFrame();
        check(a.get(cu)==0 && v.get(cu)==31 && v.get(fuel)==69, "31 must send");
    }

    static double read(MemoryBuild cell, int index) {
        var at = new LVar("at");
        var value = new LVar("value");
        at.setnum(index);
        cell.read(at,value);
        return value.num();
    }

    static void write(MemoryBuild cell, int index, double number) {
        var at = new LVar("at");
        var value = new LVar("value");
        at.setnum(index);
        value.setnum(number);
        cell.write(at,value);
    }

    void testMining() {
        var fuel = content.item("dp-entangle-operator");
        world.tile(70,70).setBlock(content.block("dp-operator-synthesizer"),team);
        world.tile(70,72).setBlock(Blocks.memoryCell,team);
        var syn = world.tile(70,70).build;
        var cell = (MemoryBuild)world.tile(70,72).build;
        syn.items.set(Items.phaseFabric,50);
        syn.efficiency = 1;
        for (int i: new int[]{0,1,2,5,63}) write(cell,i,1);
        runFrame();
        check(syn.items.get(fuel)==0, "forged table was accepted");
        write(cell,63,0);
        runFrame();
        int target = (int)read(cell,0), seed = (int)read(cell,1);
        int k = 1;
        while (k <= 60 && read(cell,3+((k+seed)*k)%61)!=target) k++;
        check(k<=60, "no solution");
        write(cell,2,k);
        runFrame();
        check(syn.items.get(fuel)==8 && read(cell,2)==0, "valid solution reward");
    }
}

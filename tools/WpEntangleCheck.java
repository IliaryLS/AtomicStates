import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.logic.LExecutor;
import mindustry.logic.LogicOp;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static mindustry.Vars.*;

/** v160.8, in memory only. WpEntangleCheck map.msav [logistics.mlog [operator.mlog]] [--cell]. */
public class WpEntangleCheck implements ApplicationListener {
    private static String map, logisticsSource, operatorSource;
    private static boolean useCell, perTeam;
    private static final Team team = Team.get(6);
    private LExecutor exec;
    private int waitPc;
    private LVar salt;
    private int saltDraws;

    public static void main(String[] args) throws Exception {
        var inputs = new ArrayList<>(List.of(args));
        useCell = inputs.remove("--cell");
        if (inputs.isEmpty() || inputs.size()>3)
            throw new IllegalArgumentException("WpEntangleCheck map.msav [logistics.mlog [operator.mlog]] [--cell]");
        map = inputs.get(0);
        logisticsSource = loadScript(Path.of(inputs.size()>=2 ? inputs.get(1) : "scripts/entangle-logistics-wp.mlog"));
        operatorSource = loadScript(Path.of(inputs.size()>=3 ? inputs.get(2) : "scripts/entangle-operator-wp.mlog"));
        perTeam = logisticsSource.contains("sensor ti @this @team");
        check(perTeam || logisticsSource.contains("set ti minTeams"), "unknown team selection logic");
        check(!logisticsSource.contains("@dp-operator-synthesizer") && !operatorSource.contains("@dp-entangle-vault"),
            "replace the combined processor before enabling split programs");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpEntangleCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    static String loadScript(Path path) throws Exception {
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
        lines.replaceAll(line -> {
            if (!line.startsWith("jump ")) return line;
            var parts = line.split(" ", 3);
            check(labels.containsKey(parts[1]), "unresolved " + line);
            return "jump " + labels.get(parts[1]) + " " + parts[2];
        });
        check(lines.size() <= 1000, "instruction limit");
        return String.join("\n", lines);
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
        var logistics = install(94,logisticsSource,useCell ? 2 : 0);
        testWithoutCore();
        testLogistics();

        var operator = install(97,operatorSource,0);
        salt = exec.optionalVar("salt");
        check(salt != null, "missing per-challenge salt");
        testPassiveGeneration();
        // Clear the perimeter fixture's jobs before the independent legacy tests.
        operator.updateCode(operatorSource,false,null);
        exec=operator.executor;
        salt=exec.optionalVar("salt");
        saltDraws=0;
        testMining();
        testNativeMining(operator);
        embedded.forEach((build,owner) -> check(build.isValid() && build.team==owner,
            "test grid overwrote a map processor or world cell at " + build.tile));
        System.out.println("PASS logistics=" + logistics.executor.instructions.length +
            " operator=" + exec.instructions.length + " instructions, perTeam=" + perTeam + ", cells=" + useCell);
        System.exit(0);
    }

    LogicBuild install(int x, String source, int cellCount) {
        for (int i=0; i<=cellCount; i++) {
            check(world.build(x+i,90)==null,"occupied processor test site at " + (x+i));
            for (var build : mindustry.gen.Groups.build) if (build instanceof LogicBuild existing)
                for (var link : existing.links)
                    check(link.x!=x+i || link.y!=90, "processor test site already linked");
        }
        world.tile(x,90).setBlock(Blocks.worldProcessor,team);
        var processor = (LogicBuild)world.build(x,90);
        for (int i=1; i<=cellCount; i++) {
            world.tile(x+i,90).setBlock(Blocks.worldCell,team);
            processor.links.add(new LogicLink(x+i,90,"cell"+i,true));
        }
        processor.updateCode(source);
        exec = processor.executor;
        check(exec.thisv.obj()==processor && processor.team==team && exec.privileged,
            "wrong world processor context");
        check(exec.links.length==cellCount, "unexpected processor links");
        for (int i=1; i<=cellCount; i++)
            check(exec.links[i-1]==world.build(x+i,90) && world.build(x+i,90).team==team,
                "incorrect cell"+i+" link");
        waitPc = exec.instructions.length - 2;
        check(source.lines().count()==waitPc+2 && source.split("\n")[waitPc].startsWith("wait "), "frame layout");
        return processor;
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    void checkTickEnd() {
        // Assigning null to an LVar can leave its numeric field intact.
        if (saltDraws > 0) check(!salt.isobj && salt.numval == 0,
            "salt survived tick " + state.tick + " at pc " + exec.counter.numval);
    }

    int runFrame() {
        return runFrame(null);
    }

    // Count one pass, omitting the scheduler wait. This is not a TPS benchmark.
    int runFrame(Runnable duringCommit) {
        Time.delta=1f; // Positive wait instructions accumulate Time.delta / 60 per yield.
        state.teams.updateTeamStats();
        exec.team=exec.build.team;
        if (exec.counter.numval == waitPc) {
            exec.counter.numval++;
            exec.runOnce();
        }
        int steps = 0;
        int inTick = 0;
        while (exec.counter.numval != waitPc && steps++ < 500000) {
            var instruction=exec.instructions[(int)exec.counter.numval];
            if (instruction instanceof LExecutor.OpI op && op.op==LogicOp.rand && op.dest==salt)
                saltDraws++;
            exec.runOnce();
            if (++inTick==1000 || exec.yield) {
                checkTickEnd();
                if (duringCommit!=null && exec.yield && instruction instanceof LExecutor.WaitI wait
                    && wait.value.num()>0 && exec.optionalVar("pay").num()==1) {
                    duringCommit.run();
                    duringCommit=null;
                }
                exec.yield=false;
                inTick=0;
                state.tick++;
                logicVars.update();
            }
        }
        check(steps < 500000, "step limit");
        check(duringCommit==null, "did not reach the payment wait");
        checkTickEnd();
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
            if (perTeam && i==0) {
                testPlayerSwitches(start,ownerWithoutCore);
                testExplicitPriority(start,ownerWithoutCore);
            }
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

    void testExplicitPriority(int x, Team owner) {
        var fuel = content.item("dp-entangle-operator");
        var anchor = world.build(x,54);
        var dedicated = world.build(x+2,54);
        // An empty wildcard must not take a sample ahead of a low explicit request.
        world.tile(x+5,54).setBlock(content.block("dp-entangle-vault"),owner);
        world.tile(x+5,56).setBlock(Blocks.unloader,owner);
        var wildcard = world.build(x+5,54);
        ((UnloaderBuild)world.build(x+5,56)).sortItem = null;
        anchor.items.set(Items.copper,60);
        dedicated.items.set(Items.copper,20);
        dedicated.items.set(fuel,100);
        wildcard.items.set(fuel,100);
        runFrame();
        check(anchor.items.get(Items.copper)==0 && dedicated.items.get(Items.copper)==80 &&
              dedicated.items.get(fuel)==40 && wildcard.items.get(Items.copper)==0 &&
              wildcard.items.get(fuel)==100, "wildcard preempted an explicit delivery");
        world.tile(x+5,56).setAir();
        wildcard.tile.setAir();
        System.out.println("PASS explicit request ahead of lower-stock wildcard");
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
        check(c.get(cu)==0 && c.get(fuel)==2500,"bare Core accepted returns");
        world.tile(55,57).setBlock(vault,team);
        var inlet = world.build(55,57);
        check(inlet.items==c,"return Vault did not merge with Core");
        runFrame();
        check(c.get(cu)==0 && c.get(fuel)==2500,"no request on Core-linked Vault");
        world.tile(55,59).setBlock(Blocks.unloader,team);
        runFrame();
        check(c.get(cu)==1920 && c.get(fuel)==580,"all 32 unmatched stacks should return once");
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
        a.set(pb,60);
        runFrame();
        check(v.get(pb)==1 && a.get(pb)==59 && v.get(cu)==200 && a.get(cu)==50 && v.get(fuel)==199,
            "wildcard must sample one lead past blocked copper");
        runFrame();
        check(v.get(pb)==1 && a.get(pb)==59 && v.get(fuel)==199, "repeated unconsumed sample");
        v.remove(pb,1);
        runFrame();
        int supplied=useCell ? 59 : 1;
        check(v.get(pb)==supplied && a.get(pb)==59-supplied && v.get(fuel)==199-supplied,
            "sample consumption and subsequent transfer");
        // A linked receiving Vault cannot offer goods from the Core.
        a.clear();
        v.clear();
        v.set(fuel,200);
        c.set(Items.silicon,300);
        c.set(fuel,500);
        runFrame();
        check(v.get(Items.silicon)==0 && c.get(Items.silicon)==300 && c.get(fuel)==500,
            "Core supplied without a merged Anchor");
        world.tile(57,55).setBlock(anchor,team);
        check(world.build(57,55).items==c,"supply Anchor did not merge with Core");
        // Both sources compete for one wildcard. A direct sample costs no
        // core fuel, and must not trigger a core refill in the same pass.
        a.set(Items.silicon,60);
        runFrame();
        check(v.get(Items.silicon)==1 && a.get(Items.silicon)==59 && v.get(fuel)==199 &&
              c.get(Items.silicon)==300 && c.get(fuel)==500, "duplicate sample across routes");
        a.clear();
        runFrame();
        check(v.get(Items.silicon)==1 && c.get(Items.silicon)==300 && v.get(fuel)==199 &&
              c.get(fuel)==500, "core refilled an unconsumed direct sample");
        v.remove(Items.silicon,1);
        runFrame();
        int refill=useCell ? 199 : 1;
        check(v.get(Items.silicon)==refill && c.get(Items.silicon)==300-refill &&
              v.get(fuel)==199-refill && c.get(fuel)==500-refill, "core ignored direct sample consumption");
        System.out.println("PASS wildcard sample accounting shared by anchor and core");

        c.clear();
        u.sortItem = cu;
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

    static MemoryBuild placeMiner(int x) {
        for (int dx=-2; dx<=2; dx++) for (int dy=-2; dy<=2; dy++)
            check(world.build(x+dx,70+dy)==null, "occupied miner test site near " + x);
        world.tile(x,70).setBlock(content.block("dp-operator-synthesizer"),team);
        world.tile(x,72).setBlock(Blocks.memoryCell,team);
        var syn = world.build(x,70);
        syn.items.set(Items.phaseFabric,50);
        syn.efficiency = 1;
        return (MemoryBuild)world.build(x,72);
    }

    // An old miner needs only slots 0..63. It never reads processor variables.
    record Puzzle(int target, int seed) {
        int entry(MemoryBuild cell, int k) {
            return (int)read(cell,3+((k+seed)*k)%61);
        }

        int solve(MemoryBuild cell) {
            for (int k=1; k<=60; k++) if (entry(cell,k)==target) return k;
            return 0;
        }
    }

    static Puzzle pending(MemoryBuild cell) {
        double target=read(cell,0), seed=read(cell,1);
        check(target==(int)target && target>=1 && target<=61, "invalid target " + target);
        check(seed==(int)seed && seed>=1 && seed<=60, "invalid seed " + seed);
        check(read(cell,2)==0, "submission slot still occupied at " + cell.tile);
        for (int i=0; i<61; i++)
            check(read(cell,3+i)==(i*37+11)%61+1, "legacy table changed at " + i);
        var puzzle=new Puzzle((int)target,(int)seed);
        check(puzzle.solve(cell)!=0, "no legacy solution for " + puzzle);
        return puzzle;
    }

    void reject(MemoryBuild cell, Puzzle issued, double submission, String reason) {
        var fuel=content.item("dp-entangle-operator");
        var syn=world.build(cell.tileX(),cell.tileY()-2);
        int before=syn.items.get(fuel);
        write(cell,2,submission);
        runFrame();
        check(syn.items.get(fuel)==before, "awarded " + reason);
        check(pending(cell).equals(issued), "did not restore puzzle after " + reason);
    }

    void testPassiveGeneration() {
        // The no-link generator has its own frame counter. A single weight-2
        // microprocessor yields floor(ln(3) * 40) operators in 120 passes.
        for (int x=80; x<=84; x++) for (int y=68; y<=72; y++)
            check(world.build(x,y)==null, "occupied passive-generation test site");
        world.tile(82,70).setBlock(content.block("dp-operator-synthesizer"),team);
        world.tile(82,72).setBlock(Blocks.microProcessor,team);
        var syn=world.build(82,70);
        var micro=world.build(82,72);
        var fuel=content.item("dp-entangle-operator");
        syn.efficiency=0;
        for (int i=0; i<120; i++) runFrame();
        check(syn.items.get(fuel)==0,"passive output without supply");
        syn.items.set(Items.phaseFabric,50);
        syn.efficiency=1;
        for (int i=0; i<120; i++) runFrame();
        check(!micro.enabled && syn.items.get(fuel)==43,"wrong passive output or processor state");
        micro.tile.setAir();
        syn.items.set(fuel,0);
        testPerimeter(syn);
        syn.tile.setAir();
        System.out.println("PASS operator passive generation, phase supply and processor control");
    }

    void testPerimeter(mindustry.gen.Building syn) {
        // A lone contact after any number of empty tiles must be found exactly once.
        int[][] offsets={{-1,2},{0,2},{1,2},{2,1},{2,0},{2,-1},
                         {1,-2},{0,-2},{-1,-2},{-2,-1},{-2,0},{-2,1}};
        for (var d: offsets) {
            var tile=world.tile(syn.tileX()+d[0],syn.tileY()+d[1]);
            tile.setBlock(Blocks.microProcessor,team);
            runFrame();
            check(!tile.build.enabled && exec.optionalVar("rawCompute").numi()==2,
                "missed or duplicate contact at " + tile);
            tile.setAir();
        }

        // A fully occupied ring must issue and pay in the same clockwise order.
        var fuel=content.item("dp-entangle-operator");
        syn.items.set(fuel,0);
        var ring=new ArrayList<MemoryBuild>();
        for (var d: offsets) {
            var tile=world.tile(syn.tileX()+d[0],syn.tileY()+d[1]);
            tile.setBlock(Blocks.memoryCell,team);
            ring.add((MemoryBuild)tile.build);
        }
        for (var cell:ring) {
            runFrame();
            check(pending(cell).seed()==1, "wrong issue order at " + cell.tile);
        }
        for (var cell:ring) write(cell,2,pending(cell).solve(cell));
        int paid=0;
        for (var cell:ring) {
            runFrame();
            paid+=8;
            check(syn.items.get(fuel)==paid && pending(cell).seed()==2, "wrong payment order at " + cell.tile);
        }
        for (var cell:ring) cell.tile.setAir();
        System.out.println("PASS isolated contacts and 12 clockwise legacy payouts");
    }

    void testMining() {
        var fuel = content.item("dp-entangle-operator");
        var cell=placeMiner(70);
        var syn=world.build(70,70);
        for (int i: new int[]{0,1,2,5,63}) write(cell,i,1);
        runFrame();
        check(syn.items.get(fuel)==0, "forged table was accepted");
        pending(cell); // The first issue must rebuild even a nonzero stale table.

        var other=placeMiner(76);
        var second=world.build(76,70);
        write(cell,63,0);
        int before=saltDraws;
        runFrame();
        check(saltDraws>=before+2, "missing independent salt draws on initialization");
        var first=pending(cell);
        var waiting=pending(other);
        int wrong=1;
        while (first.entry(cell,wrong)==first.target()) wrong++;
        reject(cell,first,wrong,"wrong answer");
        reject(cell,first,first.solve(cell)+0.5,"fractional answer");
        reject(cell,first,-1,"negative answer");

        // Change one field at a time and submit a solution valid for that altered display.
        write(cell,0,first.entry(cell,wrong));
        reject(cell,first,wrong,"changed target");
        int alternate=0;
        for (int seed=1; seed<=60; seed++) {
            if (seed==first.seed()) continue;
            alternate=new Puzzle(first.target(),seed).solve(cell);
            if (alternate!=0) {
                write(cell,1,seed);
                break;
            }
        }
        check(alternate!=0, "missing alternate seed for test");
        reject(cell,first,alternate,"changed seed");
        write(cell,2,first.solve(cell));
        runFrame(() -> write(cell,2,0));
        check(syn.items.get(fuel)==0 && pending(cell).equals(first),
            "paid or replaced a submission withdrawn during the wait");
        check(pending(other).equals(waiting), "unrelated pending puzzle changed");

        write(cell,2,first.solve(cell));
        write(other,2,waiting.solve(other));
        before=saltDraws;
        runFrame();
        check(syn.items.get(fuel)==8 && second.items.get(fuel)==8, "concurrent +8 rewards");
        check(saltDraws>=before+2, "missing independent salt draws after rewards");
        var next=pending(cell);
        check(next.seed()!=first.seed() && pending(other).seed()!=waiting.seed(),
            "legacy miners must see a new seed after payment");
        waiting=pending(other);
        runFrame();
        check(syn.items.get(fuel)==8 && second.items.get(fuel)==8, "duplicate rewards");
        check(pending(cell).equals(next) && pending(other).equals(waiting), "idle puzzles changed");

        write(cell,0,first.target());
        write(cell,1,first.seed());
        reject(cell,next,first.solve(cell),"replayed puzzle");

        syn.efficiency=0;
        write(cell,2,pending(cell).solve(cell));
        runFrame();
        check(syn.items.get(fuel)==8, "reward without supply");
        syn.efficiency=1;
        runFrame();
        if (syn.items.get(fuel)==8) {
            write(cell,2,pending(cell).solve(cell));
            runFrame();
        }
        check(syn.items.get(fuel)==16 && second.items.get(fuel)==8, "recovery after supply resumed");
        pending(cell);
        check(pending(other).equals(waiting), "second miner changed during recovery");
        System.out.println("PASS legacy mining, per-issue salt, invalid submissions, replay, two miners and supply");
        testSharedSynthesizer(other);
    }

    void testSharedSynthesizer(MemoryBuild center) {
        // Perimeter scan order is foreign, center, right. Only one payout per pass.
        var syn=world.build(76,70);
        var fuel=content.item("dp-entangle-operator");
        int before=syn.items.get(fuel);
        world.tile(75,72).setBlock(Blocks.memoryCell,Team.get(4));
        world.tile(77,72).setBlock(Blocks.memoryCell,team);
        var foreign=(MemoryBuild)world.build(75,72);
        var right=(MemoryBuild)world.build(77,72);
        write(foreign,2,17);
        var current=pending(center);
        runFrame();
        var extra=pending(right);
        check(pending(center).equals(current), "adding a neighbor replaced the pending puzzle");
        write(center,2,current.solve(center));
        write(right,2,extra.solve(right));
        runFrame();
        check(syn.items.get(fuel)==before+8 && pending(center).seed()!=current.seed(),
            "expected one payment for the first cell");
        check(read(right,2)==extra.solve(right), "lost the second submission");
        runFrame();
        check(syn.items.get(fuel)==before+16 && pending(right).seed()!=extra.seed(),
            "second cell did not receive its own payment");
        for (int i=0; i<64; i++)
            check(read(foreign,i)==(i==2 ? 17 : 0), "wrote foreign cell slot " + i);
        System.out.println("PASS shared synthesizer, one reward per pass and foreign cell untouched");

        // A cancelled payment must still count the remaining cell on this perimeter.
        // Otherwise the following synthesizer will load the right-hand cell's job.
        var later=placeMiner(82);
        var third=world.build(82,70);
        runFrame();
        var held=pending(center);
        var neighbor=pending(right);
        var independent=pending(later);
        check(neighbor.seed()!=independent.seed(), "need distinct jobs to expose a shifted index");
        int answer=held.solve(center);
        write(center,2,answer);
        write(later,2,independent.solve(later));
        runFrame(() -> syn.enabled=false);
        check(syn.items.get(fuel)==before+16 && read(center,2)==answer && pending(right).equals(neighbor),
            "pausing the first miner disturbed another cell");
        check(third.items.get(fuel)==8 && pending(later).seed()!=independent.seed(),
            "skipping the rest of a paused perimeter shifted the next miner's job");
        syn.enabled=true;
        runFrame();
        check(syn.items.get(fuel)==before+24 && pending(center).seed()!=held.seed() &&
            pending(right).equals(neighbor) && third.items.get(fuel)==8, "wrong job after resuming");
        System.out.println("PASS paused shared synthesizer keeps subsequent miner slots aligned");
    }

    void testNativeMining(LogicBuild processor) {
        // The same cell is on the north edge of one synthesizer and the south
        // edge of another. Only the southern building may issue or collect.
        var fuel=content.item("dp-entangle-operator");
        var cell=(MemoryBuild)world.build(70,72);
        var first=world.build(70,70);
        var current=pending(cell);
        for (int x=69; x<=71; x++) for (int y=73; y<=75; y++)
            check(world.build(x,y)==null, "occupied shared miner site");
        world.tile(70,74).setBlock(content.block("dp-operator-synthesizer"),team);
        var other=world.build(70,74);
        other.items.set(Items.phaseFabric,50);
        other.efficiency=1;
        runFrame();
        check(pending(cell).equals(current), "shared cell has competing issuers");

        // Observe the actual LogicBuild instruction accumulator, including a
        // delta small enough to force the pre-draw wait across many updates.
        processor.enabled=true;
        processor.efficiency=1; // Standalone updateTile skips updateConsumption.
        int[] draws={0};
        for (int i=0; i<exec.instructions.length; i++) {
            if (exec.instructions[i] instanceof LExecutor.OpI op && op.op==LogicOp.rand && op.dest==salt) {
                exec.instructions[i]=executor -> { draws[0]++; op.run(executor); };
            }
        }
        var intermediate=exec.optionalVar("ht");
        for (float delta: new float[]{1f,0.01f,0.25f,1f}) {
            int before=first.items.get(fuel), start=draws[0];
            write(cell,2,current.solve(cell));
            for (int tick=0; tick<5000 && draws[0]==start; tick++) {
                Time.delta=delta;
                state.tick+=delta;
                logicVars.update();
                processor.updateTile();
                check(processor.executor==exec, "native executor replaced");
                checkTickEnd();
                if (draws[0]>start) check(!intermediate.isobj && intermediate.numval==0,
                    "uncleared intermediate at delta " + delta);
            }
            check(draws[0]==start+1 && first.items.get(fuel)==before+8 && other.items.get(fuel)==0,
                "shared cell issue/reward at delta " + delta + ", draws=" + draws[0] + ", pc="
                    + exec.counter.numval + ", fuel=" + first.items.get(fuel) + "/" + other.items.get(fuel));
            var next=pending(cell);
            check(next.seed()!=current.seed(),"missing seed advance");
            current=next;
        }
        System.out.println("PASS native tick cleanup, shared cell owner, delta 1/0.01/0.25");
    }
}

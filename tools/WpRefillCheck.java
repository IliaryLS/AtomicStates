import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.SaveIO;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LVar;
import mindustry.type.Item;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import mindustry.world.modules.ItemModule;
import java.nio.file.*;
import java.util.*;

import static mindustry.Vars.*;
import static mindustry.content.Items.*;

/**
 * v160.8 headless regression. Loads a patched map in memory.
 * WpRefillCheck <map.msav> [script.mlog] [--baseline | --cell] [--limit N]
 * The baseline switch expects the old limit of one Core refill per team.
 * Runs full passes with synthetic tick boundaries at wait 0 or after 1000
 * instructions. No other building updates, network or wall-clock measurements.
 */
public class WpRefillCheck implements ApplicationListener {
    static String map, source;
    static boolean baseline, useCell, perTeam, samples, ports;
    static int limit;
    static int commitPc = -1, fencePc = -1, directPc, returnPc;
    static final Team team = Team.get(6);
    static final int count = 8;
    final ItemModule[] vault = new ItemModule[count];
    final UnloaderBuild[] gates = new UnloaderBuild[count];
    ItemModule core, anchor;
    Building outlet, inlet;
    UnloaderBuild inletGate;
    final List<ItemModule> extra = new ArrayList<>();
    UnloaderBuild second;
    Item op, doralia;
    LExecutor exec;
    int waitPc, cases;
    final List<ItemModule> commits = new ArrayList<>();

    public static void main(String[] args) throws Exception {
        var inputs = new ArrayList<>(List.of(args));
        baseline = inputs.remove("--baseline");
        useCell = inputs.remove("--cell");
        check(!baseline || !useCell, "baseline uses no world cell");
        int opt = inputs.indexOf("--limit");
        limit = baseline ? 1 : useCell ? 96 : 4;
        if (opt >= 0) {
            inputs.remove(opt);
            limit = Integer.parseInt(inputs.remove(opt));
        }
        check(baseline ? limit == 1 : limit >= 3 && limit <= 128, "invalid batch limit");
        if (inputs.isEmpty() || inputs.size() > 2)
            throw new IllegalArgumentException("WpRefillCheck map.msav [script.mlog] [--baseline | --cell] [--limit N]");
        map = inputs.get(0);
        var path = Path.of(inputs.size() == 2 ? inputs.get(1) : "scripts/entangle-logistics-wp.mlog");
        var lines = new ArrayList<String>();
        var labels = new HashMap<String, Integer>();
        for (String raw : Files.readAllLines(path)) {
            var line = raw.strip();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.endsWith(":")) {
                check(labels.put(line.substring(0, line.length()-1), lines.size()) == null, "duplicate " + line);
            } else lines.add(line);
        }
        samples = labels.containsKey("probe_limit");
        ports = labels.containsKey("dispatch_done");
        perTeam = lines.contains("sensor ti @this @team");
        check(perTeam || lines.contains("set ti minTeams"), "unknown team selection logic");
        if (perTeam) {
            directPc=labels.get("a2v_deliver");
            returnPc=ports ? directPc : labels.get("s3_core_done");
        }
        // Locate the final Core -> Vault read/validate/write sequence, independent of jump offsets.
        for (int i = labels.get("stage2c_core_pull"); i < labels.get(ports ? "dispatch_done" : "stage3_return"); i++) {
            var line = lines.get(i);
            if (line.startsWith("set ") && line.endsWith(" @tick")) commitPc = i;
            if (line.startsWith("jump ") && line.endsWith(" @tick")) fencePc = i;
        }
        check(commitPc >= 0 && fencePc > commitPc, "missing Core -> Vault tick guard");
        for (int i=1;i<=4;i++)
            check(lines.get(fencePc+i).startsWith("setprop "), "unexpected Core -> Vault write layout");
        lines.replaceAll(s -> {
            if (!s.startsWith("jump ")) return s;
            String[] parts = s.split(" ", 3);
            return "jump " + Objects.requireNonNull(labels.get(parts[1]), s) + " " + parts[2];
        });
        check(lines.size() <= 1000, "instruction limit");
        source = String.join("\n", lines);
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpRefillCheck(), failure -> {
            failure.printStackTrace();
            System.exit(1);
        });
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/wp-stress/reg-team/refill-" + System.nanoTime()));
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
        logicVars.update();
        // The in-memory test grid must preserve all embedded processors and private cells.
        var embedded = new IdentityHashMap<Building,Team>();
        for (var build : Groups.build) {
            if (build.block==Blocks.worldProcessor || build.block==Blocks.worldCell)
                embedded.put(build,build.team);
        }
        state.rules.disableWorldProcessors=false;
        exec = processorFor(team,0).executor;
        waitPc = exec.instructions.length - 2;
        check(source.lines().count() == waitPc + 2 && source.split("\n")[waitPc].startsWith("wait "), "frame layout");
        op = content.item("dp-entangle-operator");
        doralia = content.item("dp-doralia");
        check(content.block("dp-entangle-anchor").itemCapacity == 60 && op != null && doralia != null, "wrong DP fixture");
        // Some shared maps already have one or more team 6 cores.
        world.tile(100,80).setBlock(Blocks.coreShard,team);
        core = world.build(100,80).items;
        check(team.core()!=null && team.core().items==core,"team 6 core is not shared");
        world.tile(100,90).setBlock(content.block("dp-entangle-anchor"), team);
        anchor = world.tile(100,90).build.items;
        for (int i=0;i<count;i++) {
            int x = 110+5*i;
            vault[i] = vaultAt(x,80,team);
            gates[i] = gateAt(x,82,team,copper);
        }
        second = gateAt(110,79,team,op);
        if (ports) testPorts();
        testRefill();
        testSources();
        testInterleaving();
        if (perTeam) {
            testOwnershipChanges();
            testEnabled();
            if (samples) testRouting();
        }
        testQueue();
        testBatches();
        if (useCell) testForeignCell();
        testTeams();
        embedded.forEach((build,owner) -> check(build.isValid() && build.team==owner,
            "test grid overwrote a map processor or world cell at " + build.tile));
        System.out.println("PASS " + cases + " cases, " + exec.instructions.length + " instructions, baseline=" + baseline +
            ", perTeam=" + perTeam + ", cell=" + useCell + ", limit=" + limit);
        System.exit(0);
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    LogicBuild processorFor(Team owner, int index) {
        // Leave every embedded script and link untouched, including MCV cell1.
        int x=94-3*index, y=90;
        check(world.build(x,y)==null, "processor test site occupied");
        world.tile(x,y).setBlock(Blocks.worldProcessor,owner);
        var processor = (LogicBuild)world.build(x,y);
        check(processor.team==owner && processor.isValid(), "wrong processor owner");
        if (useCell) {
            var cell = world.tile(x+1,y);
            check(cell.build == null, "world-cell test site occupied");
            for (var build : Groups.build) if (build instanceof LogicBuild existing)
                for (var link : existing.links)
                    check(link.x!=x+1 || link.y!=y, "test world-cell already linked");
            cell.setBlock(Blocks.worldCell,owner);
            processor.links.add(new LogicLink(x+1,y,"cell1",true));
            if (samples) {
                var ledger=world.tile(x+1,y+1);
                check(ledger.build==null,"sample ledger site occupied");
                for (var build : Groups.build) if (build instanceof LogicBuild existing)
                    for (var link : existing.links)
                        check(link.x!=x+1 || link.y!=y+1, "sample ledger site already linked");
                ledger.setBlock(Blocks.worldCell,owner);
                processor.links.add(new LogicLink(x+1,y+1,"cell2",true));
            }
        }
        processor.updateCode(source);
        var ex = processor.executor;
        check(ex.thisv.obj()==processor && ex.privileged, "missing world processor context");
        if (useCell) {
            check(ex.links.length==(samples ? 2 : 1) && ex.links[0]==world.build(x+1,y) &&
                ex.links[0].team==owner && ex.optionalVar("cell1").obj()==ex.links[0], "cell1 link missing");
            if(samples) check(ex.optionalVar("cell2").obj()==world.build(x+1,y+1), "cell2 link missing");
        } else check(ex.links.length==0, "unexpected processor link");
        return processor;
    }

    static ItemModule vaultAt(int x, int y, Team owner) {
        var tile = world.tile(x,y);
        tile.setBlock(content.block("dp-entangle-vault"),owner);
        return tile.build.items;
    }

    static Building portAt(int x, int y, Building parent, String id) {
        check(world.build(x,y)==null, "occupied port site at "+x+","+y);
        world.tile(x,y).setBlock(content.block("dp-entangle-"+id),parent.team);
        var port=world.build(x,y);
        check(port instanceof StorageBuild storage && storage.linkedCore==parent && port.items==parent.items,
            id+" did not join the core at "+parent.tile+" (check coreMerge in the map)");
        return port;
    }

    static UnloaderBuild gateAt(int x, int y, Team owner, Item type) {
        var tile = world.tile(x,y);
        tile.setBlock(Blocks.unloader,owner);
        var gate = (UnloaderBuild)tile.build;
        gate.sortItem = type;
        return gate;
    }

    void reset(int operators, int cargo) {
        core.clear();
        core.set(op,operators);
        core.set(copper,cargo);
        anchor.clear();
        second.sortItem = op;
        for (int i=0;i<count;i++) {
            gates[i].sortItem = copper;
            vault[i].clear();
        }
    }

    int total(Item item) {
        int sum = core.get(item) + anchor.get(item);
        for (var v : extra) sum += v.get(item);
        for (var v : vault) sum += v.get(item);
        return sum;
    }

    void run(String name) {
        run(name, -1, null);
    }

    void run(String name, int hookPc, Runnable hook) {
        state.teams.updateTeamStats();
        // Mirror LogicBuild.updateTile before invoking runOnce directly.
        exec.team = exec.build.team;
        var stock = new HashMap<Item,Integer>();
        for (var it : content.items()) if (it != op) stock.put(it,total(it));
        int reserve = Math.min(core.get(op),30);
        if (exec.counter.numval == waitPc) {
            exec.counter.numval++;
            exec.runOnce();
        }
        int steps = 0, inTick = 0;
        commits.clear();
        boolean fired = false;
        while (exec.counter.numval != waitPc && ++steps < 500000) {
            if (!fired && exec.counter.numval == hookPc) {
                hook.run();
                fired = true;
            }
            // The final instruction of the four setprops identifies a successful transfer.
            if (exec.counter.numval == fencePc+4) {
                var recipient = (Building)exec.optionalVar("bestV").obj();
                commits.add(recipient.items);
            }
            exec.runOnce();
            if (++inTick == 1000 || exec.yield) {
                if (!baseline) check(exec.counter.numval <= fencePc || exec.counter.numval > fencePc+4,
                    "core refill writes split across ticks in " + name);
                exec.yield = false;
                inTick = 0;
                nextTick();
            }
        }
        check(hook == null || fired, "hook never reached in " + name);
        check(steps < 500000,"step limit in " + name);
        check(core.get(op) >= reserve, "spent reserve in " + name);
        for (var entry : stock.entrySet())
            check(total(entry.getKey()) == entry.getValue(), "lost or duplicated " + entry.getKey() + " in " + name);
        for (var v : vault) for (var item : content.items())
            check(v.get(item) >= 0 && v.get(item) <= 200, "vault bounds in " + name);
        System.out.println(++cases + ". " + name + " steps=" + steps);
    }

    void testPorts() {
        var main=world.build(100,80);
        reset(500,60);
        vault[0].set(op,60);
        anchor.set(lead,60);
        run("bare core neither supplies nor accepts returns");
        check(vault[0].get(copper)==0 && core.get(copper)==60 && anchor.get(lead)==60 &&
            core.get(lead)==0 && core.get(op)==500, "used a core without ports");

        outlet=portAt(102,80,main,"anchor");
        inlet=portAt(100,82,main,"vault");
        run("outlet without a filter and inlet without a request");
        check(vault[0].get(copper)==60 && core.get(copper)==0 && anchor.get(lead)==60 &&
            core.get(lead)==0 && core.get(op)==440, "wrong unconfigured port behavior");

        inletGate=gateAt(100,84,team,copper);
        run("return gate rejects unrequested lead");
        check(anchor.get(lead)==60 && core.get(lead)==0 && core.get(op)==440, "ignored inlet filter");
        inletGate.sortItem=null;
        run("blank return gate takes a whole stack without sampling");
        check(anchor.get(lead)==0 && core.get(lead)==60 && core.get(op)==380, "wrong blank inlet");

        int cap=(int)main.sense(LAccess.itemCapacity);
        check(cap>200, "expected shared core capacity");
        reset(500,cap-12);
        anchor.set(copper,60);
        run("return uses actual capacity beyond 200");
        check(core.get(copper)==cap && anchor.get(copper)==48 && core.get(op)==488,
            "return exceeded shared capacity or used vault limits");
        reset(36,100);
        anchor.set(copper,60);
        inletGate.sortItem=copper;
        run("specified return honors reserve and ignores ordinary 100 threshold");
        check(core.get(copper)==106 && anchor.get(copper)==54 && core.get(op)==30, "return reserve");
        inletGate.sortItem=null;

        var filter=gateAt(103,80,team,lead);
        reset(500,60);
        vault[0].set(op,60);
        run("outlet whitelist excludes copper");
        check(core.get(copper)==60 && core.get(op)==500 && vault[0].get(copper)==0,"ignored outlet whitelist");
        filter.sortItem=copper;
        filter.control(LAccess.enabled,0,0,0,0);
        run("disabled outlet filter cannot grant access");
        check(core.get(copper)==60 && core.get(op)==500 && vault[0].get(copper)==0,"disabled filter opened outlet");
        filter.control(LAccess.enabled,1,0,0,0);
        run("outlet filter switched after bid",commitPc,()->filter.sortItem=lead);
        check(core.get(copper)==60 && core.get(op)==500 && vault[0].get(copper)==0,"stale outlet permission");
        filter.sortItem=null;
        run("enabled blank filter allows all");
        check(core.get(copper)==0 && core.get(op)==440 && vault[0].get(copper)==60,"blank export filter");
        filter.tile.setAir();

        var exportSwitch=world.tile(103,80);
        var importSwitch=world.tile(102,83);
        check(exportSwitch.build==null && importSwitch.build==null, "occupied port switches");
        exportSwitch.setBlock(Blocks.switchBlock,team);
        importSwitch.setBlock(Blocks.switchBlock,team);
        reset(500,60);
        vault[0].set(op,60);
        run("merged sender switch closed after queueing",commitPc,()->exportSwitch.build.enabled=false);
        check(core.get(copper)==60 && core.get(op)==500 && vault[0].get(copper)==0,"late export switch");
        anchor.set(lead,60);
        run("merged receiver switch closed after matching",returnPc,()->importSwitch.build.enabled=false);
        check(anchor.get(lead)==60 && core.get(lead)==0 && core.get(op)==500,"late import switch");
        run("both merged switches closed");
        check(anchor.get(lead)==60 && core.get(copper)==60 && core.get(op)==500,"closed port still active");
        exportSwitch.setAir();
        importSwitch.setAir();
        run("both merged switches removed");
        check(anchor.get(lead)==0 && core.get(lead)==60 && core.get(copper)==0 &&
            vault[0].get(copper)==60 && core.get(op)==380,"independent port permissions");

        // Removing a queued endpoint invalidates the order, even if another
        // building of the same type is immediately merged at the same site.
        reset(500,60);
        vault[0].set(op,60);
        run("rebuild exporting node before commit",commitPc,()->{
            outlet.tile.setAir();
            outlet=portAt(102,80,main,"anchor");
            nextTick();
        });
        check(core.get(copper)==60 && core.get(op)==500 && vault[0].get(copper)==0,"rebuilt outlet inherited order");

        reset(500,0);
        anchor.set(copper,60);
        run("remove receiving port before return",returnPc,()->{
            inlet.tile.setAir();
            nextTick();
        });
        check(core.get(copper)==0 && core.get(op)==500 && anchor.get(copper)==60,"returned into a removed port");
        inlet=portAt(100,82,main,"vault");
        run("reconnect return port");
        check(core.get(copper)==60 && core.get(op)==440 && anchor.get(copper)==0,"return failed after reconnect");
    }

    void testRefill() {
        reset(1630,1600);
        for (var v : vault) v.set(op,200);
        run("eight identical requests");
        int done=0;
        for (var v : vault) {
            if (v.get(copper)==200) done++;
            check(v.get(copper)+v.get(op)==200, "unexpected vault cost");
        }
        check(done == Math.min(limit,count), "expected "+Math.min(limit,count)+" full vaults, got "+done);
        check(core.get(op)==1630-200*done && core.get(copper)==1600-200*done, "core debit");

        reset(230,500);
        vault[0].set(op,200);
        vault[0].set(copper,1);
        vault[7].set(op,200);
        run("lowest stock wins over distance");
        check(vault[7].get(copper)==200 && vault[0].get(copper)==1, "distant low stock lost priority");

        reset(230,500);
        vault[0].set(op,200);
        vault[7].set(op,200);
        run("equal stock prefers nearest");
        check(vault[0].get(copper)==200 && vault[7].get(copper)==0, "distance tie-break");

        reset(45,500);
        vault[0].set(op,200);
        run("preserve thirty");
        check(vault[0].get(copper)==15 && vault[0].get(op)==185 && core.get(op)==30, "partial supply");
        run("no further spend at reserve");
        check(vault[0].get(copper)==15 && core.get(op)==30,"reserve exhausted");

        reset(500,230);
        vault[0].set(op,200);
        vault[1].set(op,200);
        vault[1].set(copper,1);
        run("scarce cargo split");
        int rest=baseline?0:30;
        check(vault[0].get(copper)==200 && vault[1].get(copper)==1+rest &&
            vault[1].get(op)==200-rest && core.get(op)==300-rest,"stale stock after first refill");

        reset(500,500);
        gates[0].sortItem=null;
        core.set(doralia,250);
        vault[0].set(copper,200);
        vault[0].set(op,200);
        run("wildcard skips full first item and finds DP cargo");
        int batch=samples ? 1 : 200;
        check(vault[0].get(copper)==200 && vault[0].get(doralia)==batch && core.get(op)==500-batch,
            "wildcard blocked");
        if (samples) {
            run("DP sample remains untouched");
            check(vault[0].get(doralia)==1 && core.get(op)==499,"repeated DP sample");
            vault[0].remove(doralia,1);
            run("DP sample removed");
            check(vault[0].get(doralia)==(useCell?199:1),"DP sample did not activate independently");
        }

        reset(500,500);
        gates[0].sortItem=null;
        vault[0].set(op,200);
        vault[0].set(copper,3);
        core.set(lead,200);
        vault[0].set(lead,2);
        run("two stocked items with no recorded sample consumption");
        check(vault[0].get(lead)==(samples?2:200) && vault[0].get(copper)==3 &&
            vault[0].get(op)==(samples?200:2),"unexpected refill of pre-existing stock");

        reset(500,500);
        gates[0].sortItem=lead;
        second.sortItem=copper;
        core.set(lead,200);
        vault[0].set(lead,50);
        vault[0].set(op,200);
        run("two gates select lowest stock");
        check(vault[0].get(copper)==200 && vault[0].get(lead)==50, "multiple gate priority");
        vault[0].set(op,200);
        run("second gate after first is full");
        check(vault[0].get(lead)==200 && vault[0].get(op)==50, "second request starved");

        reset(500,500);
        vault[0].set(op,200);
        vault[0].set(copper,99);
        vault[1].set(op,200);
        vault[1].set(copper,100);
        run("threshold 99/100");
        check(vault[0].get(copper)==200 && vault[0].get(op)==99 && vault[1].get(copper)==100, "threshold");
    }

    void testSources() {
        reset(500,500);
        vault[0].set(copper,99);
        vault[0].set(op,200);
        anchor.set(copper,60);
        run("node satisfies demand before core");
        check(vault[0].get(copper)==159 && vault[0].get(op)==140 && anchor.get(copper)==0 &&
            core.get(op)==500 && core.get(copper)==500, "unexpected core-first delivery");

        reset(500,500);
        vault[0].set(op,200);
        anchor.set(copper,60);
        run("node then core fills remaining gap");
        check(vault[0].get(copper)==200 && vault[0].get(op)==0 && anchor.get(copper)==0 &&
            core.get(op)==360 && core.get(copper)==360, "core request did not refresh after node delivery");

        reset(500,500);
        vault[0].set(op,10);
        anchor.set(copper,60);
        anchor.set(lead,45);
        run("partial delivery and mixed return");
        check(vault[0].get(copper)==10 && anchor.get(copper)==50 && core.get(copper)==500 &&
            core.get(lead)==45 && core.get(op)==455,"partial or wrong return");

        reset(500,500);
        gates[0].sortItem = op;
        vault[0].set(op,100);
        anchor.set(op,60);
        run("operators are fuel only");
        check(vault[0].get(op)==100 && anchor.get(op)==60 && core.get(op)==500, "transported operators");
    }

    static void nextTick() {
        double before = logicVars.get("@tick", true).num();
        state.tick++;
        logicVars.update();
        check(logicVars.get("@tick", true).num() > before, "clock did not advance");
    }

    void testInterleaving() {
        reset(500,500);
        vault[0].set(op,200);
        run("gate reselected before final validation", commitPc, () -> gates[0].sortItem=lead);
        check(gates[0].sortItem==lead && vault[0].get(copper)==0 && vault[0].get(op)==200 &&
            core.get(op)==500, "stale request after gate reselection");

        reset(500,500);
        vault[0].set(op,200);
        run("gate reselected between validation and tick guard", fencePc, () -> {
            gates[0].sortItem=lead;
            nextTick();
        });
        check(gates[0].sortItem==lead && vault[0].get(copper)==0 && vault[0].get(op)==200 &&
            core.get(op)==500, "stale request after tick change");

        reset(500,500);
        vault[0].set(op,200);
        vault[1].set(op,200);
        run("gate rebuilt with same selection before refill", commitPc, () -> {
            var old = gates[0];
            old.tile.setBlock(Blocks.air);
            gates[0] = gateAt(110,82,team,copper);
            check(old!=gates[0], "replacement did not create a new gate");
        });
        check(vault[0].get(copper)==0 && vault[0].get(op)==200 &&
            vault[1].get(copper)==(baseline?0:200) && core.get(op)==(baseline?500:300),
            "rebuilt gate inherited a stale request or blocked the queue");

        reset(500,500);
        vault[0].set(op,200);
        run("unload operators during refill", fencePc, () -> {
            vault[0].set(op,15);
            nextTick();
        });
        int sent = vault[0].get(copper);
        check((sent==0 || sent==15) && vault[0].get(op)==15-sent && core.get(op)==500-sent,
            "operator inventory overwritten on retry");

        reset(500,500);
        vault[0].set(op,200);
        run("core operator supply falls to 34 mid-refill", fencePc, () -> {
            core.set(op,34);
            nextTick();
        });
        int paid = vault[0].get(copper);
        check((paid==0 || paid==4) && core.get(op)==34-paid && vault[0].get(op)==200-paid,
            "core reserve not refreshed on tick change");

        reset(500,500);
        vault[0].set(op,200);
        run("stock reaches threshold during refill", fencePc, () -> {
            core.set(copper,400);
            vault[0].set(copper,100);
            nextTick();
        });
        check(vault[0].get(copper)==100 && vault[0].get(op)==200 && core.get(op)==500,
            "threshold not refreshed on tick change");
    }

    void testOwnershipChanges() {
        // Simulate a recolor after choosing a route, before any inventory writes.
        var processor = exec.build;
        Runnable recolor = () -> {
            processor.changeTeam(Team.get(4));
            nextTick();
        };
        reset(500,500);
        vault[0].set(op,200);
        run("owner changed before core refill",commitPc,recolor);
        check(vault[0].get(copper)==0 && vault[0].get(op)==200 && core.get(op)==500,
            "old owner charged after processor recolor");
        processor.changeTeam(team);

        reset(500,0);
        anchor.set(copper,60);
        vault[0].set(op,200);
        run("owner changed before node delivery",directPc,recolor);
        check(anchor.get(copper)==60 && vault[0].get(copper)==0 && vault[0].get(op)==200,
            "old owner dispatched cargo after processor recolor");
        processor.changeTeam(team);

        reset(500,0);
        anchor.set(copper,60);
        run("owner changed before node return",returnPc,recolor);
        check(anchor.get(copper)==60 && core.get(op)==500 && core.get(copper)==0,
            "old owner accepted cargo after processor recolor");
        processor.changeTeam(team);
    }

    void testEnabled() {
        var receiver = world.build(110,80);
        var sender = world.build(100,90);

        // Only one route is funded per test. Check both ends of its ledger,
        // including the first pass after the player turns the endpoint back on.
        for (String path : List.of("core refill","direct","return")) {
            boolean refill = path.equals("core refill"), toCore = path.equals("return");
            int route = refill ? commitPc : toCore ? returnPc : directPc;
            var endpoints = new ArrayList<Building>();
            if (!toCore) Collections.addAll(endpoints,receiver,gates[0]);
            if (!refill) endpoints.add(sender);
            if (ports && refill) endpoints.add(outlet);
            if (ports && toCore) Collections.addAll(endpoints,inlet,inletGate);
            for (Building endpoint : endpoints) {
                for (boolean queued : new boolean[]{false,true}) {
                    int coreFuel = refill || toCore ? 90 : 0;
                    int vaultFuel = toCore ? 0 : 60;
                    reset(coreFuel, refill ? 60 : 0);
                    if (!refill) anchor.set(copper,60);
                    vault[0].set(op,vaultFuel);
                    if (samples && !queued && !toCore) {
                        gates[0].sortItem=op;
                        run("reset the previous blank subscription");
                    }
                    if (!queued) gates[0].sortItem = null;
                    String name = path + " " + endpoint.block.name + (queued ? " disabled at commit" : " disabled before scan");
                    Runnable disable = () -> endpoint.control(LAccess.enabled,0,0,0,0);
                    if (queued) run(name,route,() -> {
                        disable.run();
                        nextTick();
                    });
                    else {
                        disable.run();
                        run(name);
                    }
                    check(!endpoint.enabled && core.get(op)==coreFuel && vault[0].get(op)==vaultFuel &&
                        anchor.get(copper)==(refill ? 0 : 60) && core.get(copper)==(refill ? 60 : 0) &&
                        vault[0].get(copper)==0, "disabled endpoint was changed or charged: " + name);
                    endpoint.control(LAccess.enabled,1,0,0,0);
                    run(path + " resume " + endpoint.block.name);
                    int sent=(samples && !queued && !toCore) ? 1 : 60;
                    check(endpoint.enabled && anchor.get(copper)==(refill ? 0 : 60-sent) &&
                        vault[0].get(copper)==(toCore ? 0 : sent) &&
                        core.get(copper)==(toCore ? 60 : refill ? 60-sent : 0) &&
                        core.get(op)==(refill || toCore ? 90-sent : 0) &&
                        vault[0].get(op)==(toCore ? 0 : 60-sent), "incorrect resume or fuel cost: " + name);
                }
            }
        }

        // Reject disabled candidates during selection, not just at commit.
        for (boolean refill : new boolean[]{false,true}) {
            for (Building skip : new Building[]{receiver, gates[0]}) {
                reset(refill ? 90 : 0,refill ? 60 : 0);
                if (!refill) anchor.set(copper,60);
                vault[0].set(op,60);
                vault[1].set(op,60);
                vault[1].set(copper,1);
                skip.control(LAccess.enabled,0,0,0,0);
                run((refill ? "refill" : "direct") + " bypasses disabled " + skip.block.name);
                check(!skip.enabled && vault[0].get(copper)==0 && vault[0].get(op)==60 &&
                    vault[1].get(copper)==61 && vault[1].get(op)==0 && core.get(op)==(refill ? 30 : 0),
                    "disabled low-stock candidate blocked a valid route");
                skip.control(LAccess.enabled,1,0,0,0);
            }
        }

        reset(90,60);
        core.set(lead,60);
        vault[0].set(lead,1);
        vault[0].set(op,60);
        gates[0].sortItem = null;
        gates[0].control(LAccess.enabled,0,0,0,0);
        second.sortItem = lead;
        run("disabled wildcard does not mask a live explicit request");
        check(!gates[0].enabled && gates[0].sortItem==null && second.sortItem==lead && second.enabled &&
            vault[0].get(copper)==0 && vault[0].get(lead)==61 && vault[0].get(op)==0 && core.get(op)==30,
            "inactive wildcard overrode a live gate or a gate was reconfigured");
        gates[0].control(LAccess.enabled,1,0,0,0);

        reset(90,60);
        vault[0].set(op,60);
        run("gate disabled after final validation; tick fence must retry", fencePc, () -> {
            gates[0].control(LAccess.enabled,0,0,0,0);
            nextTick();
        });
        check(!gates[0].enabled && vault[0].get(copper)==0 && vault[0].get(op)==60 &&
            core.get(copper)==60 && core.get(op)==90, "late disable bypassed tick check");
        gates[0].control(LAccess.enabled,1,0,0,0);
    }

    void checkTint(String wanted) {
        var marker=(mindustry.game.MapObjectives.ShapeMarker)state.markers.get(exec.optionalVar("vBase").numi());
        check(marker!=null && marker.color.toString().startsWith(wanted),
            "expected vault tint " + wanted + ", got " + (marker==null ? "none" : marker.color));
    }

    void testRouting() {
        reset(0,0);
        gates[0].sortItem=op;
        run("no valid unloader");
        checkTint("868c99");
        gates[0].sortItem=copper;
        run("waiting for fuel");
        checkTint("ff5252");
        vault[0].set(op,80);
        run("waiting for cargo");
        checkTint("ffcf62");
        anchor.set(copper,60);
        run("supplied");
        checkTint("b67dff");

        reset(31,200);
        gates[0].sortItem=null;
        vault[0].set(op,200);
        vault[7].set(copper,90);
        vault[7].set(op,200);
        run("last available core operator goes to explicit request first");
        check(vault[7].get(copper)==91 && vault[0].get(copper)==0 && core.get(op)==30, "wildcard stole a scarce item");

        reset(500,500);
        gates[0].sortItem=null;
        second.sortItem=lead;
        vault[0].set(op,200);
        vault[0].set(lead,20);
        core.set(lead,200);
        run("explicit request behind blank on the same vault");
        check(vault[0].get(lead)==200 && vault[0].get(copper)==0, "blank gate hid a selected one");
        run("sample after explicit request fulfilled");
        check(vault[0].get(copper)==1 && vault[0].get(op)==19, "missing copper sample");
        core.set(silicon,100);
        run("probe silicon independently while copper remains");
        check(vault[0].get(copper)==1 && vault[0].get(silicon)==1, "different samples interfered");
        vault[0].remove(copper,1);
        run("activate just copper");
        check(vault[0].get(copper)==(useCell?18:1) && vault[0].get(silicon)==1, "activation leaked to another item");
        gates[0].enabled=false;
        run("remove last blank request");
        gates[0].enabled=true;
        vault[0].set(copper,0);
        vault[0].set(op,200);
        run("restored blank starts with a new sample");
        check(vault[0].get(copper)==1,"reactivated without a new trial");
        if (useCell) {
            var ledger=(MemoryBuild)exec.optionalVar("cell2").obj();
            ledger.changeTeam(Team.crux);
            vault[0].set(copper,0);
            run("foreign ledger never authorizes bulk");
            check(vault[0].get(copper)==1,"used a foreign subscription");
            ledger.changeTeam(team);
            core.set(lead,0);
            core.set(silicon,0);
            var receiver=world.tile(110,80);
            receiver.setAir();
            vault[0]=vaultAt(110,80,team);
            vault[0].set(op,200);
            run("rebuilt vault gets a fresh sample");
            check(vault[0].get(copper)==1,"rebuilt vault inherited the previous sample");
        }

        var out=world.tile(100,91);
        var in=world.tile(112,81);
        var other=world.tile(109,81);
        for (var site:List.of(out,in,other)) {
            check(site.build==null,"occupied switch site");
            site.setBlock(Blocks.switchBlock,team);
            site.build.enabled=false;
        }
        reset(500,500);
        anchor.set(copper,60);
        vault[0].set(op,200);
        run("both switches closed still permit direct dispatch");
        check(anchor.get(copper)==0 && vault[0].get(copper)==60 && core.get(copper)==500
            && core.get(op)==500,"ignored vault switch or suppressed direct transfer");
        in.build.enabled=true;
        run("one closed switch still vetoes core supply");
        check(vault[0].get(copper)==60 && core.get(copper)==500,"open switch overrode veto");
        other.build.changeTeam(Team.crux);
        run("foreign switch cannot block allied refill");
        check(vault[0].get(copper)==200 && core.get(copper)==360,"foreign switch blocked");
        reset(500,500);
        vault[0].set(op,200);
        run("close receiver switch after queueing",commitPc,()->in.build.enabled=false);
        check(vault[0].get(copper)==0 && core.get(op)==500,"late switch missed");
        reset(500,0);
        anchor.set(copper,60);
        run("unmatched shipment stays when return disabled");
        check(anchor.get(copper)==60 && core.get(op)==500,"ignored sender switch");
        out.build.enabled=true;
        run("close sender switch at commit",returnPc,()->out.build.enabled=false);
        check(anchor.get(copper)==60 && core.get(op)==500,"late sender switch missed");
        out.build.enabled=true;
        run("sender switch reopened");
        check(core.get(copper)==60 && anchor.get(copper)==0 && core.get(op)==440,"return did not resume");
        for(var site:List.of(out,in,other))site.setAir();
    }

    void testQueue() {
        reset(250,1600);
        for(var v : vault) v.set(op,200);
        run("fuel runs out during the batch");
        check(vault[0].get(copper)==200 && vault[1].get(copper)==(baseline?0:20) &&
            core.get(op)==(baseline?50:30),"fuel or distance order in partial batch");

        reset(500,60);
        core.set(lead,250);
        for(int i=0;i<3;i++) vault[i].set(op,200);
        gates[2].sortItem=lead;
        run("one cargo depleted, independent cargo remains");
        check(vault[0].get(copper)==60 && vault[1].get(copper)==0 && vault[1].get(op)==200 &&
            vault[2].get(lead)==(baseline?0:200) && core.get(op)==(baseline?440:240),
            "out-of-stock request drained fuel or stopped other items");

        reset(500,500);
        second.sortItem=copper;
        vault[0].set(op,200);
        vault[1].set(op,200);
        gates[0].enabled=false;
        run("duplicate selections with disabled gate");
        check(!gates[0].enabled && vault[0].get(copper)==200 && vault[1].get(copper)==(baseline?0:200),
            "duplicate gate or unauthorized control");
        gates[0].enabled=true;

        reset(230,500);
        vault[0].set(op,200);
        vault[7].set(op,200);
        var another=world.tile(150,80);
        another.setBlock(Blocks.coreShard,team);
        check(another.build.items==core,"expected shared core inventory");
        Building near = ports ? portAt(148,80,another.build,"anchor") : null;
        run("equal stock uses closest of two cores");
        check(vault[7].get(copper)==200 && vault[0].get(copper)==0,
            "distance based on first core instead of nearest");
        if (ports) {
            reset(500,60);
            var receiver=portAt(150,82,another.build,"vault");
            var gate=gateAt(150,84,team,null);
            check(outlet.items==receiver.items && inlet.items==near.items && near.items==core,
                "both cores must share one real inventory");
            run("merged endpoints on both cores never pay to transport to themselves");
            check(core.get(copper)==60 && core.get(op)==500,"shared inventory copied, lost or charged");
            near.control(LAccess.enabled,0,0,0,0);
            inlet.control(LAccess.enabled,0,0,0,0);
            run("export and return on different cores still share one inventory");
            check(core.get(copper)==60 && core.get(op)==500,"cross-core self transfer");
            anchor.set(copper,60);
            run("normal anchor returns into the second core");
            check(anchor.get(copper)==0 && core.get(copper)==120 && core.get(op)==440,
                "missing return to second core");
            inlet.control(LAccess.enabled,1,0,0,0);
            reset(230,500);
            vault[0].set(op,200);
            vault[7].set(op,200);
            run("disabled nearest exporter cannot influence supply distance");
            check(vault[0].get(copper)==200 && vault[7].get(copper)==0 &&
                core.get(copper)==300 && core.get(op)==30,"disabled outlet kept its priority");
            // Remove the second core while its exporter remains enabled.
            // Empty inventories first so vanilla detachment has nothing to split.
            reset(0,0);
            gate.tile.setAir();
            receiver.tile.setAir();
            near.control(LAccess.enabled,1,0,0,0);
            outlet.control(LAccess.enabled,0,0,0,0);
            another.setAir();
            check(near.isValid() && ((StorageBuild)near).linkedCore==null && near.items!=core,
                "removed core left its exporter attached");
            reset(90,60);
            vault[7].set(op,60);
            run("detached node cannot export another core's inventory");
            check(core.get(copper)==60 && core.get(op)==90 && vault[7].get(copper)==0,
                "stale core link after disconnection");
            near.tile.setAir();
            outlet.control(LAccess.enabled,1,0,0,0);
        } else {
            another.setAir();
        }

        reset(1630,1600);
        // One request from each possible position around a 2x2 vault.
        int[] dx = {0,1,0,1,2,2,-1,-1};
        int[] dy = {2,2,-1,-1,0,1,0,1};
        for (int i=1;i<count;i++) {
            gates[i].tile.setBlock(Blocks.air);
            gates[i] = gateAt(110+5*i+dx[i],80+dy[i],team,copper);
        }
        for (var v : vault) v.set(op,200);
        run("all eight adjacent unloader positions");
        for (int i=0;i<count;i++)
            check(vault[i].get(copper)==(i>=limit ? 0 : 200), "missed adjacent position " + i);

        reset(230,500);
        for (var v : vault) {
            v.set(copper,1);
            v.set(op,200);
        }
        // This last low-stock request must win even after the candidate list fills.
        var tail = vaultAt(165,80,team);
        gateAt(165,82,team,copper);
        tail.set(op,200);
        extra.add(tail);
        run("ninth warehouse displaces an earlier candidate");
        check(tail.get(copper)==200 && tail.get(op)==0 && core.get(op)==30,
            "priority arbitrarily truncated to first eight");

        reset(1830,1800);
        for (var v : vault) v.set(op,200);
        tail.clear();
        tail.set(op,200);
        run("bounded first pass over nine requests");
        for (int i=0;i<count;i++)
            check(vault[i].get(copper)==(i>=limit ? 0 : 200), "ordering among nine requests");
        check(tail.get(copper)==(limit>=9?200:0) && tail.get(op)+tail.get(copper)==200, "refill batch limit");
        run("next pass over nine requests");
        int left = 200*Math.max(0,9-2*limit);
        check(core.get(op)==left+30 && core.get(copper)==left && tail.get(copper)==(left==0?200:0),
            "remaining request failed");
        tail.clear();
    }

    void testBatches() {
        // More than two full queues. A low-stock order arrives last.
        int n = 2*limit + 1;
        int unit = 7;
        reset(30+unit*n, unit*n);
        var stores = new ItemModule[n];
        var stock = new int[n];
        var rank = new IdentityHashMap<ItemModule,Long>();
        var selectors = new UnloaderBuild[n];
        int slot=0;
        for (int i=0;i<n;i++) {
            int x, y;
            // Leave holes for pre-existing buildings on shared maps.
            do {
                x=105+4*(slot%16);
                y=112+4*(slot/16);
                slot++;
                check(y+2<world.height() && x+1<world.width(),"no free batch test site");
            } while (world.build(x,y)!=null || world.build(x+1,y)!=null ||
                world.build(x,y+1)!=null || world.build(x+1,y+1)!=null || world.build(x,y+2)!=null);
            stores[i] = vaultAt(x,y,team);
            extra.add(stores[i]);
            selectors[i] = gateAt(x,y+2,team,copper);
            stock[i] = i==n-1 ? 0 : 1+(53*i)%97;
            stores[i].set(copper,stock[i]);
            stores[i].set(op,unit);
            // Distances to the supply endpoint in half-tile units.
            long dx=2*(x-(ports ? 102 : 100))+1, dy=2*(y-80)+1;
            rank.put(stores[i],1000000L*stock[i]+dx*dx+dy*dy);
        }
        long previous = Long.MIN_VALUE;
        for (int pass=1;pass<=3;pass++) {
            run("capacity and priority over " + n + " requests, pass " + pass);
            for (var dest : commits) {
                long current = rank.get(dest);
                check(current>=previous, "out-of-order delivery " + current + " after " + previous);
                previous = current;
            }
            int expected = Math.min(n,pass*limit);
            int done = 0;
            long last = Long.MIN_VALUE, next = Long.MAX_VALUE;
            for (int i=0;i<n;i++) {
                int amount = stores[i].get(copper)-stock[i];
                check((amount==0 || amount==unit) && stores[i].get(op)==unit-amount,
                    "unexpected debit at " + i);
                if (amount==unit) {
                    last = Math.max(last,rank.get(stores[i]));
                    done++;
                } else next = Math.min(next,rank.get(stores[i]));
            }
            check(done==expected, "expected " + expected + " cumulative refills, got " + done);
            check(last<=next, "earlier eligible request bypassed at the capacity boundary");
            check(core.get(copper)==unit*(n-done) && core.get(op)==30+unit*(n-done),
                "core charge in pass " + pass);
        }

        // Exercise the final heap slot and the wildcard cache in the same pass.
        reset(30+unit*limit, unit*limit);
        core.set(lead,unit*limit);
        core.set(doralia,unit*limit);
        var kinds = new Item[]{copper,lead,doralia};
        for (int i=0;i<limit;i++) {
            var v = stores[i];
            selectors[i].sortItem = null;
            v.clear();
            v.set(op,unit);
            for (var it : kinds) if (it != kinds[i%3]) v.set(it,200);
        }
        run("full queue with different wildcard cargo per vault");
        if(samples) {
            for (int i=0;i<limit;i++) {
                check(stores[i].get(kinds[i%3])==1 && stores[i].get(op)==unit-1,"wrong sample " + i);
                stores[i].remove(kinds[i%3],1);
            }
            if (!useCell) {
                check(core.get(op)==30+(unit-1)*limit,"unlinked sample fuel cost");
                for (var v:stores) v.clear();
                return;
            }
            run("full queue after consuming one of each sample");
        }
        for (int i=0;i<limit;i++)
            check(stores[i].get(kinds[i%3])==(samples?unit-1:unit) && stores[i].get(op)==0,
                "mixed wildcard cache failed at " + i);
        check(core.get(op)==30, "wildcard batch fuel cost");
    }

    void testForeignCell() {
        var cell = (MemoryBuild)exec.links[0];
        var owner = cell.team;
        cell.changeTeam(owner == Team.sharded ? Team.crux : Team.sharded);
        var key = new LVar("key");
        var value = new LVar("value");
        int size = ((MemoryBlock)cell.block).memoryCapacity;
        for (int i=0;i<size;i++) {
            key.setnum(i);
            value.setnum(9000+i);
            cell.write(key,value);
        }
        reset(230,200);
        vault[0].set(op,200);
        run("foreign world-cell must be ignored");
        check(vault[0].get(copper)==200 && core.get(op)==30, "missing fallback for foreign cell");
        for (int i=0;i<size;i++) {
            key.setnum(i);
            cell.read(key,value);
            check(!value.isobj && value.num()==9000+i, "wrote foreign cell slot " + i);
        }
        cell.changeTeam(owner);
    }

    void testTeams() {
        reset(500,500);
        vault[0].set(op,200);
        var owners = new Team[]{Team.get(1),Team.get(2),Team.get(3),Team.get(5)};
        var stock = new ItemModule[owners.length];
        var cores = new Building[owners.length];
        for(int i=0;i<owners.length;i++) {
            Team owner = owners[i];
            int x = 110+5*i;
            // The Blueprint Lab and other single-team maps need synthetic opponents.
            if (ports || owner.core()==null) {
                for (int dx=-1; dx<=1; dx++) for (int dy=-1; dy<=1; dy++)
                    check(world.build(x+dx,100+dy)==null, "occupied core site for "+owner);
                world.tile(x,100).setBlock(Blocks.coreShard,owner);
                if (ports) portAt(x,102,world.build(x,100),"anchor");
            }
            cores[i] = owner.core();
            var c = cores[i].items;
            c.clear();
            c.set(op,230);
            c.set(lead,50+i);
            stock[i] = vaultAt(x,105,owner);
            stock[i].set(op,200);
            gateAt(x,107,owner,lead);
        }
        gates[0].sortItem=op;
        gateAt(112,80,owners[0],copper);
        run("four PvP teams and a foreign gate");
        checkTeams(owners,cores,stock,perTeam ? 0 : owners.length);
        if (!perTeam) return;

        // Keep @this and its instruction state. Only the building team changes.
        var primary = exec.build;
        gates[0].sortItem=copper;
        primary.changeTeam(owners[0]);
        run("transfer ownership to first PvP team between passes");
        checkTeams(owners,cores,stock,1);
        primary.changeTeam(team);
        run("restore original owner without recompiling");
        check(vault[0].get(copper)==200 && core.get(op)==300 && core.get(copper)==300,
            "restored processor did not service its own team");

        // Share the map, never a cell. Run copies one at a time to expose cross-team writes.
        var copies = new LogicBuild[owners.length];
        for(int i=0;i<owners.length;i++) copies[i]=processorFor(owners[i],i+1);
        stock[0].clear();
        stock[0].set(op,200);
        cores[0].items.set(op,230);
        cores[0].items.set(lead,50);
        reset(500,500);
        vault[0].set(op,200);
        for(int i=0;i<owners.length;i++) {
            exec = copies[i].executor;
            run("isolated PvP processor for team " + owners[i].id);
            checkTeams(owners,cores,stock,i+1);
            for(int j=0;j<copies.length;j++)
                check(copies[j].isValid() && copies[j].team==owners[j],"processor missing or reassigned");
        }
        exec = primary.executor;
    }

    void checkTeams(Team[] owners, Building[] cores, ItemModule[] stock, int processed) {
        for(int i=0;i<owners.length;i++) {
            check(cores[i].isValid() && cores[i].team==owners[i] && owners[i].core()==cores[i],
                "core missing or reassigned for team " + owners[i].id);
            int sent = i<processed ? 50+i : 0;
            var c = cores[i].items;
            check(stock[i].get(lead)==sent && stock[i].get(op)==200-sent &&
                c.get(lead)==50+i-sent && c.get(op)==230-sent,"cross-team stock or cost " + owners[i]);
        }
        check(vault[0].get(copper)==0 && vault[0].get(op)==200 &&
            core.get(op)==500 && core.get(copper)==500, "foreign processor or gate served team 6");
    }
}

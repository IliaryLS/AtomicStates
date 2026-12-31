import arc.*;
import arc.files.Fi;
import arc.backend.headless.HeadlessApplication;
import java.util.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.logic.*;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.StorageBlock;
import mindustry.world.blocks.storage.StorageBlock.StorageBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;
import static mindustry.content.Items.copper;

/**
 * Offline v160.7 / v160.8 MCV regression, launched from a scratch directory.
 * javac -cp server-release.jar -d . ../tools/WpMcvCheck.java
 * java -cp ".;server-release.jar" WpMcvCheck <blueprint-lab.msav> <mcv-core-wp.mlog>
 * java -cp ".;server-release.jar" WpMcvCheck <pvp-or-lab.msav> <mcv-core-wp.mlog> --entangle
 * Loads a copy in memory, never saves a map. The only file output is test settings.
 */
public class WpMcvCheck implements ApplicationListener {
    static String map, script;
    static boolean entangleOnly;
    final Map<String, Integer> labels = new HashMap<>();
    LExecutor ex;
    LogicBuild proc;
    MemoryBuild cell;
    Team ti = Team.get(3);
    Unit pilot;
    int tests;
    int[] deployPeak = new int[6];
    int tick;
    boolean yieldedUnderGuard;
    Boolean fixedRule;

    public static void main(String[] args) {
        map = args[0];
        script = args[1];
        entangleOnly = args.length==3 && args[2].equals("--entangle");
        if(args.length>2 && !entangleOnly) throw new IllegalArgumentException("MAP SCRIPT [--entangle]");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpMcvCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    public void init() {
        Core.settings.setDataDirectory(Core.files.local("mcv-check-" + System.nanoTime()));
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
        for (Building b : Groups.build) {
            if (b instanceof LogicBuild l && l.code.contains("@dp-aleph") && l.code.contains("cell1")) proc = l;
        }
        if (entangleOnly) {
            if (!(content.block("dp-entangle-anchor") instanceof StorageBlock anchor && anchor.coreMerge &&
                  content.block("dp-entangle-vault") instanceof StorageBlock receiver && receiver.coreMerge)) {
                System.out.println("SKIP merged ports unavailable on this map");
                System.exit(0);
            }
            // P already uses team 3. Do not delete any of the original player cores.
            for (int i=6; i>0; i--) if (i!=4 && Team.get(i).cores().isEmpty()) {
                ti = Team.get(i);
                break;
            }
        }
        if (proc == null || !ti.cores().isEmpty()) throw new AssertionError("Expected MCV and free team " + ti.id);
        var lines = new ArrayList<String>();
        for (String raw : new Fi(script).readString().split("\\R")) {
            var line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.endsWith(":")) {
                if (labels.put(line.substring(0, line.length()-1), lines.size()) != null) throw new AssertionError(line);
            } else lines.add(line);
        }
        lines.replaceAll(s -> {
            if (!s.startsWith("jump ")) return s;
            String[] parts = s.split(" ", 3);
            return "jump " + Objects.requireNonNull(labels.get(parts[1]), s) + " " + parts[2];
        });
        proc.updateCode(String.join("\n", lines));
        ex = proc.executor;
        check(ex.instructions.length == lines.size() && lines.size() <= 1000, lines.size()+" instructions");
        cell = (MemoryBuild)v("cell1").obj();
        runTo("frame_start");
        check(v("keep.last").num()==1 && v("manage.gameover").num()==0, "default lock leaves game-over rules alone");
        state.rules.canGameOver = false;
        frame();
        check(v("ready.cell").obj() == cell && cell.sense(LAccess.memoryCapacity) >= 301, "valid linked storage");
        check(!state.rules.canGameOver, "scenario game-over rule unchanged");
        var stage=world.tile(proc.tileX()+2,proc.tileY());
        check(stage!=null && stage.block()==air, "empty MCV staging tile " + stage);
        if (entangleOnly) entangleRegression();
        else regression();
        for(int size=3;size<=5;size++) if(deployPeak[size]>0)
            System.out.println("peak deployment steps/tick size="+size+" steps="+deployPeak[size]);
        System.out.println("PASS " + tests);
        System.exit(0);
    }

    void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name+" at pc="+ex.counter.numi());
        System.out.println("ok " + name);
        tests++;
    }

    LVar v(String name) { return Objects.requireNonNull(ex.optionalVar(name), name); }
    void go(String label) { ex.counter.numval = labels.get(label); }
    void step() {
        int cores = ti.cores().size;
        boolean before = state.rules.canGameOver;
        ex.runOnce();
        boolean after = state.rules.canGameOver;
        if (fixedRule != null && after != fixedRule)
            throw new AssertionError("unexpected canGameOver=" + after + " at pc=" + ex.counter.numi());
        if (before || after) yieldedUnderGuard = false;
        if (cores == 1 && ti.cores().isEmpty() && fixedRule == null) {
            check(!before && !after, "game over disabled before removing last core");
            // Logic.update samples canGameOver before world processors run.
            check(yieldedUnderGuard, "yielded under guard before removing last core");
        }
        if (ex.yield) {
            yieldedUnderGuard = !after;
            ex.yield = false;
            logicVars.set("@tick", ++tick);
        }
    }
    int runTo(String label) {
        int n = 0;
        while (ex.counter.numi() != labels.get(label)) {
            if (++n > 20000) throw new AssertionError("timeout at "+ex.counter.numi()+" heading to "+label);
            step();
        }
        return n;
    }
    void frame() {
        state.teams.updateTeamStats();
        step();
        runTo("frame_start");
    }
    double read(int index) {
        var key = new LVar("key");
        key.setnum(index);
        var value = new LVar("value");
        cell.read(key, value);
        return value.num();
    }
    void aim(Unit unit, float x, float y) {
        unit.aimX = x*8;
        unit.aimY = y*8;
        unit.isShooting = true;
    }
    Tile clear(int x, int y) {
        for (int i=x-6; i<=x+6; i++) for (int j=y-6; j<=y+6; j++) {
            Tile t = world.tile(i,j);
            if (t!=null) {
                t.setBlock(air);
                t.setFloor(stone.asFloor());
            }
        }
        return world.tile(x,y);
    }
    // Jump at the hold boundary with real units and tiles. No live clients needed.
    int pack(Tile from) {
        float x=from.build.x/8, y=from.build.y/8;
        aim(pilot,x,y);
        v("i.team").setnum(ti.id);
        v("stock").setnum(25*(ti.id-1));
        v("pack.slot").setnum(150+10*(ti.id-1));
        v("deploy.slot").setnum(154+10*(ti.id-1));
        v("player").setobj(pilot);
        v("x").setnum(x);
        v("y").setnum(y);
        v("core").setobj(from.build);
        v("size").setnum(from.block().size);
        v("build.ty").setobj(from.block());
        state.teams.updateTeamStats();
        go("pack_preflight");
        return runTo("next_player");
    }

    void preview(Unit car, mindustry.world.Block type, int x, int y) {
        float shift = type.size == 4 ? 0.5f : 0;
        preview(car,type,x+shift,y+shift,x+shift,y+shift);
    }

    void preview(Unit car, mindustry.world.Block type, float x, float y, float aimX, float aimY) {
        car.set(x*8,y*8);
        car.aim(aimX*8,aimY*8,true);
        car.isShooting = true;
        v("MCV").setobj(car);
        v("MCV.typ").setobj(car.type);
        v("deploy.typ").setobj(type);
        v("ctrl").setnum(car.sense(LAccess.controlled));
        v("owner").setobj(car.senseObject(LAccess.controller));
        v("frame").setnum(v("frame").num()+3);
        go("deploy_aim");
        runTo("next_mcv_unit");
        if(proc.ipt!=v("normal.ipt").numi()) throw new AssertionError("preview leaked its rate");
    }

    int deploy() {
        go("deploy_preflight");
        int size=v("size").numi(), steps=0, batch=0, peak=0;
        // Preflight and refill both yield. Each individual batch, including
        // revalidation of the entire 5x5 footprint, must still fit one tick.
        while(ex.counter.numi()!=labels.get("next_mcv_unit")) {
            if(++steps>20000 || ++batch>1000) throw new AssertionError("deployment exceeded tick budget");
            if(ex.counter.numi()==labels.get("deploy_scan") && proc.ipt!=1000)
                throw new AssertionError("incorrect commit rate "+proc.ipt);
            if(ex.instructions[ex.counter.numi()] instanceof LExecutor.ExplosionI)
                throw new AssertionError("crush pulse during commit");
            peak=Math.max(peak,batch);
            int before=tick;
            step();
            if(tick!=before) batch=0;
        }
        if(proc.ipt!=v("normal.ipt").numi()) throw new AssertionError("commit leaked its rate");
        deployPeak[size]=Math.max(deployPeak[size],peak);
        return steps;
    }

    Unit carrier() {return (Unit)v("MCV").obj();}

    mindustry.type.Item registered(int i) {
        var at = new LVar("at");
        at.setnum(250+i);
        var item = new LVar("item");
        cell.read(at,item);
        return (mindustry.type.Item)item.obj();
    }

    // Count each ItemModule once, even when both cores and the vault share it.
    void conserved(int expected, Tile... tiles) {
        var pools = new HashSet<mindustry.world.modules.ItemModule>();
        for(var t:tiles) if(t.build!=null) pools.add(t.build.items);
        for(int i=0; i<25; i++) {
            var item = registered(i);
            double total = read(25*(ti.id-1)+i);
            for(var pool:pools) total += pool.get(item);
            if(total!=expected) throw new AssertionError(item+" total="+total+" expected="+expected);
        }
    }

    void nextPoll() {
        pilot.isShooting = false;
        logicVars.set("@tick",tick+=31);
        go("frame_start");
        frame();
    }

    // Simulate a server dropping just the operator write while allowing the
    // previous 24 items. The normal script still has to verify each result.
    void blockOperatorWrites() {
        var op = content.item("dp-entangle-operator");
        for(int i=0; i<ex.instructions.length; i++) {
            if(ex.instructions[i] instanceof LExecutor.SetPropI prop)
                ex.instructions[i] = e -> { if(prop.type.obj()!=op) prop.run(e); };
        }
    }

    // Directly attached sender and receiver must share exactly one ItemModule
    // with every surviving core. Their reported capacity also controls routing.
    void checkPort(Tile port, Building core) {
        var b = (StorageBuild)port.build;
        int capacity = core==null ? b.block.itemCapacity : (int)core.sense(LAccess.itemCapacity);
        check(b.linkedCore==core && b.sense(LAccess.itemCapacity)==capacity &&
            (core==null ? b.items.total()==0 : b.items==core.items), "port " + port + " capacity=" + capacity);
    }

    Tile emptyPortSite(int x, int y) {
        for(int i=x-3; i<=x+3; i++) for(int j=y-3; j<=y+3; j++) {
            var t=world.tile(i,j);
            if(t==null || t.build!=null) throw new AssertionError("occupied port test site at "+i+","+j);
            t.setBlock(air);
            t.setFloor(stone.asFloor());
        }
        return world.tile(x,y);
    }

    void entangleRegression() {
        var sender = content.block("dp-entangle-anchor");
        var receiver = content.block("dp-entangle-vault");
        Tile home=emptyPortSite(40,40), away=emptyPortSite(70,70);
        pilot=mindustry.content.UnitTypes.alpha.spawn(ti,40*8,44*8);
        state.rules.canGameOver=true;
        fixedRule=true;
        home.setBlock(coreShard,ti);
        away.setBlock(coreShard,ti);
        for (Tile host : List.of(home,away)) {
            world.tile(host.x-2,host.y).setBlock(sender,ti);
            world.tile(host.x+2,host.y).setBlock(receiver,ti);
        }
        Tile a=world.tile(38,40), b=world.tile(42,40);
        Tile c=world.tile(68,70), d=world.tile(72,70);
        int perCore=coreShard.itemCapacity+sender.itemCapacity+receiver.itemCapacity;
        int base=25*(ti.id-1);
        for (boolean last : new boolean[]{false,true}) {
            if (last) {
                // The mechanical map allows the last core to move.
                home.build.items.clear();
                away.setBlock(air);
                fixedRule=null;
                v("keep.last").setnum(0);
                v("manage.gameover").setnum(1);
            }
            int total=last?perCore:2*perCore;
            int live=last?0:perCore;
            check(home.build.sense(LAccess.itemCapacity)==total &&
                (last || away.build.items==home.build.items), "shared inventory capacity=" + total);
            for(int i=0;i<25;i++) home.build.items.set(registered(i),total);
            checkPort(a,home.build);
            checkPort(b,home.build);
            checkPort(c,away.build);
            checkPort(d,away.build);
            conserved(total,home,a,b,away,c,d);
            Building senderRef=a.build, receiverRef=b.build;
            pack(home);
            var car=carrier();
            check(home.block()==air && car!=null && !car.dead && a.build==senderRef && b.build==receiverRef,
                "ports survive packing last=" + last);
            checkPort(a,null);
            checkPort(b,null);
            checkPort(c,away.build);
            checkPort(d,away.build);
            for(int i=0;i<25;i++) {
                if(read(base+i)!=total-live || (!last && away.build.items.get(registered(i))!=live))
                    throw new AssertionError("wrong split for " + registered(i));
            }
            conserved(total,home,a,b,away,c,d);
            preview(car,coreShard,home.x,home.y);
            deploy();
            check(home.block()==coreShard && car.dead && a.build==senderRef && b.build==receiverRef &&
                home.build.sense(LAccess.itemCapacity)==total && (last || away.build.items==home.build.items),
                "redeployed core relinked to original ports");
            checkPort(a,home.build);
            checkPort(b,home.build);
            checkPort(c,away.build);
            checkPort(d,away.build);
            conserved(total,home,a,b,away,c,d);
            nextPoll();
            conserved(total,home,a,b,away,c,d);
            for(int i=0;i<25;i++) if(read(base+i)!=0 || home.build.items.get(registered(i))!=total)
                throw new AssertionError("unexpected balance after recovery for " + registered(i));
            check(state.rules.canGameOver, "25 items conserved and guard released last=" + last);
        }
    }

    void linkedStorage(Tile a, Tile b) {
        var box = world.tile(43,40);
        var small = world.tile(40,42);
        var other = clear(90,90);
        var op = content.item("dp-entangle-operator");
        a.setBlock(coreShard,ti);
        box.setBlock(vault,ti);
        other.setBlock(coreShard,ti);
        a.build.items.set(copper,1000);
        pack(a);
        check(a.block()==air && box.build.items.get(copper)==0 && other.build.items.get(copper)==1000
            && read(50)==0, "empty detached vault, low inventory returned to the other core");
        carrier().kill();
        a.setBlock(coreShard,ti);
        small.setBlock(container,ti);
        var vaultRef = box.build;
        var smallRef = small.build;
        int cap = (int)a.build.sense(LAccess.itemCapacity);
        check(cap==9300, "both vault and container linked");
        for(int i=0; i<25; i++) a.build.items.set(registered(i),cap);
        var instructions = ex.instructions.clone();
        blockOperatorWrites();
        pack(a);
        check(a.block()==coreShard && carrier().dead && read(50)==0
            && a.build.items.get(copper)==cap && a.build.items.get(op)==cap, "failed debit rolled back");
        conserved(cap,a,box,small,other);
        ex.instructions = instructions;

        // Simulate a server declining the removal itself, with and without
        // permission to return the withdrawn items to the original core.
        for(boolean refund : new boolean[]{true,false}) {
            ex.instructions = instructions.clone();
            for(int i=0;i<ex.instructions.length;i++) {
                if(instructions[i] instanceof LExecutor.SetBlockI) ex.instructions[i] = e -> {};
                if(!refund && instructions[i] instanceof LExecutor.SetPropI prop)
                    ex.instructions[i] = e -> {
                        if(!(prop.type.obj() instanceof mindustry.type.Item) || prop.value.num()==0) prop.run(e);
                    };
            }
            int steps=pack(a);
            check(steps<=1000 && a.block()==coreShard && carrier().dead && read(50)==(refund?0:cap),
                "removal rejected, refund="+refund+" steps="+steps);
            conserved(cap,a,box,small,other);
            ex.instructions = instructions;
            nextPoll();
            check(a.build.items.get(op)==cap && read(50)==0 && read(74)==0, "refund recovered");
            conserved(cap,a,box,small,other);
        }

        int maxSteps=0;
        for(int i=0;i<10;i++) {
            Tile from=i%2==0?a:b, to=i%2==0?b:a;
            maxSteps = Math.max(maxSteps,pack(from));
            Unit car = carrier();
            check(from.block()==air && !car.dead && box.build==vaultRef && small.build==smallRef,
                "pack without demolition "+i);
            check(other.build.items.get(copper)==4000 && read(50)==cap-4000
                && box.build.items.total()==0 && small.build.items.total()==0, "empty detached storage "+i);
            conserved(cap,a,b,box,small,other);
            preview(car,coreShard,to.x,to.y);
            deploy();
            check(to.block()==coreShard, "mixed storage redeploy "+i);
            conserved(cap,a,b,box,small,other);
            nextPoll();
            conserved(cap,a,b,box,small,other);
        }
        check(maxSteps<=1000 && read(50)==0, "full stacks, ten trips, peak pack steps="+maxSteps);

        // Full core, dead vehicle, partial use, blocked DP credit, then more space.
        pack(a);
        carrier().kill();
        nextPoll();
        int held=(int)read(50);
        check(held>0 && other.build.items.get(copper)==4000 && read(74)==held, "refill after MCV death");
        conserved(cap,a,box,small,other);
        other.build.items.remove(copper,137);
        other.build.items.remove(op,51);
        frame();
        check(read(50)==held, "poll cooldown");
        instructions = ex.instructions.clone();
        blockOperatorWrites();
        nextPoll();
        check(other.build.items.get(copper)==4000 && read(50)==held-137 && read(74)==held
            && other.build.items.get(op)==3949, "only verified credits debit reserves");
        ex.instructions = instructions;
        // Force a registry rebuild, as on a new processor with a populated cell.
        v("ready.cell").objval=null;
        nextPoll();
        check(other.build.items.get(op)==4000 && read(74)==held-51, "relink recovers existing reserve");
        a.setBlock(coreShard,ti);
        nextPoll();
        check(a.build.items.get(copper)==cap-137 && a.build.items.get(op)==cap-51
            && read(50)==0 && read(74)==0 && read(212)==-1, "expansion drains reserve, empty poll sleeps");

        a.build.items.clear();
        small.setBlock(air);
        other.setBlock(air);
        var farSide=world.tile(46,40);
        farSide.setBlock(coreShard,ti);
        a.build.items.set(copper,9000);
        pack(a);
        carrier().kill();
        nextPoll();
        check(box.build==vaultRef && box.build.items==farSide.build.items
            && farSide.build.items.get(copper)==5000 && read(50)==4000,
            "vault still connected to second core counted once");
        farSide.build.items.remove(copper,4000);
        nextPoll();
        check(read(50)==0 && farSide.build.items.get(copper)==5000, "full remaining reserve delivered");
        farSide.build.items.clear();
        farSide.setBlock(air);
        box.setBlock(air);
        // More than ten cores must still reclaim the whole surviving capacity.
        var extra = new ArrayList<Tile>();
        for(int i=0;i<12;i++) {
            Tile t = clear(130+i*15,120);
            t.setBlock(coreShard,ti);
            extra.add(t);
        }
        a.setBlock(coreShard,ti);
        for(int i=0;i<25;i++) a.build.items.set(registered(i),52000);
        int steps = pack(a);
        check(a.block()==air && steps<=1000, "13 cores, 25 full stacks, pack steps="+steps);
        carrier().kill();
        nextPoll();
        var first = extra.get(0);
        conserved(52000,first);
        check(read(50)==4000 && first.build.items.get(copper)==48000, "remaining cores reclaim all free space");
        for(int i=0;i<25;i++) first.build.items.remove(registered(i),4000);
        nextPoll();
        conserved(48000,first);
        check(read(50)==0 && read(74)==0, "large team's reserve drained after consumption");
        first.build.items.clear();
        for(var t:extra) t.setBlock(air);
        a.setBlock(coreShard,ti);
    }

    void regression() {
        Tile a = clear(40,40);
        Tile b = clear(70,70);
        pilot = mindustry.content.UnitTypes.alpha.spawn(ti,40*8,44*8);
        a.setBlock(coreShard,ti);
        // Run the unmodified default script with normal victory conditions.
        state.rules.canGameOver = true;
        fixedRule = true;
        pack(a);
        check(a.block()==coreShard && carrier()==null, "last core locked at commit");
        b.setBlock(coreShard,ti);
        pack(a);
        check(a.block()==air && b.block()==coreShard && carrier()!=null, "spare core packed");
        Unit spare = carrier();
        pack(b);
        check(b.block()==coreShard && carrier()==spare, "MCV does not count as deployed core");
        spare.kill();
        a.setBlock(coreShard,ti);
        aim(pilot,40,40);
        v("x").setnum(40);
        v("y").setnum(40);
        // Re-enter the commit with both cores, then lose the other before removal.
        go("pack_preflight");
        v("core").setobj(a.build);
        runTo("pack_remove");
        b.setBlock(air);
        runTo("next_player");
        check(a.block()==coreShard && carrier().dead, "abort when second core disappears");
        linkedStorage(a,b);
        fixedRule = null;
        // Recompile with just the public switch changed, then run the legacy suite.
        String mobile = proc.code.replace("set keep.last 1", "set keep.last 0");
        proc.updateCode(mobile, false, null);
        ex = proc.executor;
        ex.counter.numval = 0;
        runTo("frame_start");
        pilot.isShooting = false;
        frame();
        check(v("keep.last").num()==0 && v("manage.gameover").num()==1, "single switch arms mobile victory guard");
        pack(a);
        Unit lost = carrier();
        check(a.block() == air && lost != null && !lost.dead && !state.rules.canGameOver, "legacy last core guarded");
        fixedRule = false;
        go("frame_start");
        frame();
        frame();
        check(!state.rules.canGameOver, "pilotless mobile core remains protected across scans");
        fixedRule = null;
        lost.kill();
        frame();
        check(lost.dead && state.rules.canGameOver, "last carrier death restores game over");
        a.setBlock(coreShard,ti);
        a.build.items.set(copper,1000);
        var box=world.tile(43,40);
        box.setBlock(vault,ti);
        pack(a);
        check(a.block()==air && box.block()==vault && box.build.items.get(copper)==0 && read(50)==1000,
            "single core packs once without dismantling vault");
        carrier().kill();
        nextPoll();
        check(ti.cores().isEmpty() && read(50)==1000 && state.rules.canGameOver, "retain balance without carrier or core");
        a.setBlock(coreShard,ti);
        nextPoll();
        check(read(50)==0 && a.build.items.get(copper)==1000, "new core recovers team cache");
        var other=clear(90,90);
        box.setBlock(air);
        a.build.items.set(copper,1000);
        var pad=world.tile(proc.tile.x+2,proc.tile.y);
        pad.setBlock(conveyor,ti);
        pack(a);
        check(a.block()==coreShard && pad.block()==conveyor && read(50)==0, "occupied staging tile untouched");
        pad.setBlock(air);
        a.build.items.set(content.item("dormant-cyst"),1);
        pack(a);
        check(a.block()==coreShard && read(50)==0, "untracked cargo rejected");
        a.build.items.set(content.item("dormant-cyst"),0);
        a.build.items.set(content.item("dp-entangle-operator"),13);
        var near=world.tile(42,40);
        near.setBlock(conveyor,ti);
        for(int i=0;i<10;i++){
            Tile from=i%2==0?a:b, to=i%2==0?b:a;
            int packSteps=pack(from);
            Unit car=carrier();
            check(from.block()==air && car!=null && !car.dead && read(50)==1000 && read(74)==13 && !state.rules.canGameOver, "pack "+i+" steps="+packSteps);
            preview(car,coreShard,to.x,to.y);
            int restoreSteps=deploy();
            check(to.block()==coreShard && to.build.items.get(copper)==1000 && to.build.items.get(content.item("dp-entangle-operator"))==13 && read(50)==0 && read(74)==0, "restore "+i+" steps="+restoreSteps);
            go("frame_start");
            frame();
            check(state.rules.canGameOver, "redeployment restores game over " + i);
        }
        check(near.block()==conveyor,"adjacent unrelated building preserved");
        // Simulate a target replacement while the player is holding.
        var oldCore=a.build;
        a.setBlock(air);
        a.setBlock(coreShard,ti);
        v("core").setobj(oldCore);
        aim(pilot,40,40);
        v("x").setnum(40);
        v("y").setnum(40);
        go("pack_preflight");runTo("next_player");
        check(a.block()==coreShard && a.build!=oldCore, "replaced core cannot finish an old hold");

        // A broken link cannot write or clear stock. Mutate the test executor, not the map file.
        var linked=v("cell1");
        var bad=clear(120,120);
        for(var block:new mindustry.world.Block[]{air,memoryCell,memoryBank}){
            bad.setBlock(block,block==memoryBank ? Team.get(2) : proc.team);
            linked.objval=bad.build;
            pack(a);
            check(a.block()==coreShard && v("cell.ok").num()==0, "reject wrong storage "+block);
        }
        linked.objval=cell;
        a.setBlock(air);
        for(var type:new mindustry.world.Block[]{coreShard,coreFoundation,coreNucleus}){
            var start=clear(130,130);
            var goal=clear(160,160);
            start.setBlock(type,ti);
            for (var item:content.items()) if(!item.name.equals("fissile-matter") && !item.name.equals("dormant-cyst")) start.build.items.set(item,11);
            int cost=pack(start);
            Unit car=carrier();
            check(start.block()==air && !car.dead && read(50)==11,"full catalog pack "+type+" steps="+cost);
            int left=(type.size-1)/2, right=type.size/2;
            for(int x:new int[]{left-1,world.width()-right})for(int y:new int[]{left-1,world.height()-right}){
                preview(car,type,x,y);
                check(v("available").num()==0 && !car.dead && read(50)==11, "invalid corner "+type+" "+x+" "+y);
            }
            Tile edge=world.tile(goal.x+right,goal.y+right);
            edge.setBlock(conveyor,ti);
            preview(car,type,goal.x,goal.y);
            check(v("available").num()==1 && car.isValid() && edge.block()==conveyor,"friendly conveyor allowed "+type);
            check(!conveyor.solid && !payloadConveyor.solid && payloadConveyor.size==3,"non-solid fixtures");
            for(var block:new mindustry.world.Block[]{conveyor,payloadConveyor}){
                edge.setAir();
                edge.setBlock(block,Team.get(2));
                var enemy=edge.build;
                preview(car,type,goal.x,goal.y);
                check(v("available").num()==0 && car.isValid() && read(50)==11 && edge.build==enemy,
                    "enemy "+block+" blocks preview "+type);
            }
            edge.setAir();
            edge.setBlock(copperWall,ti);
            preview(car,type,goal.x,goal.y);
            check(v("available").num()==0 && !car.dead && edge.block()==copperWall,"solid wall blocked "+type);
            edge.setBlock(air);
            edge.setFloor(deepwater.asFloor());
            preview(car,type,goal.x,goal.y);
            check(v("available").num()==0 && !car.dead, "deep water blocked "+type);
            edge.setFloor(stone.asFloor());
            preview(car,type,goal.x,goal.y);
            edge.setBlock(copperWall,ti);
            deploy();
            check(edge.block()==copperWall && !car.dead && read(50)==11, "late obstruction "+type);
            edge.setBlock(air);
            float cx=goal.x+type.offset/8, cy=goal.y+type.offset/8;
            preview(car,type,cx-2,cy,cx,cy);
            car.isShooting=false;
            deploy();
            check(!car.dead && goal.block()==air && read(50)==11, "late release "+type);
            preview(car,type,cx-2,cy,cx,cy);
            car.aim((cx-2)*8,(cy+2)*8,true);
            deploy();
            check(!car.dead && goal.block()==air && read(50)==11, "late aim change "+type);
            preview(car,type,cx-2,cy,cx,cy);
            car.set((cx-4)*8,cy*8);
            deploy();
            check(!car.dead && goal.block()==air && read(50)==11, "left deployment range "+type);
            preview(car,type,cx,cy,cx+4,cy);
            check(v("displaymod").num()==1 && v("tile.x").num()==goal.x && v("tile.y").num()==goal.y,
                "far aim previews under carrier "+type);
            goal.setBlock(titaniumConveyor,ti);
            // At the three-tile limit the rounded center can be farther away.
            preview(car,type,cx-3.25f,cy,cx-0.25f,cy);
            check(v("tile.x").num()==goal.x && car.x==(cx-3.25f)*8 && car.y==cy*8,
                "near aim stays put at range limit "+type);
            edge.setBlock(conveyor,Team.get(2));
            var late=edge.build;
            deploy();
            check(car.isValid() && read(50)==11 && goal.block()==titaniumConveyor && edge.build==late,
                "late enemy conveyor prevents deployment "+type);
            edge.setAir();
            preview(car,type,cx-3.25f,cy,cx-0.25f,cy);
            edge.setBlock(conveyor,ti);
            // The friendly conveyor can be covered, but a late allied unit
            // must veto setblock, keep this hold and leave the shared pool alone.
            var newcomer=mindustry.content.UnitTypes.dagger.spawn(ti,cx*tilesize,cy*tilesize);
            state.teams.updateTeamStats();
            deploy();
            var key=new LVar("deploy key");
            key.setnum(v("deploy.slot").num());
            var lock=new LVar("lock");
            cell.read(key,lock);
            check(lock.obj()==car && newcomer.isValid() && newcomer.vel.isZero() && car.isValid() &&
                read(50)==11 && goal.block()==titaniumConveyor && edge.block()==conveyor,
                "late ally preserves hold, carrier, tiles and stock "+type);
            newcomer.remove();
            state.teams.updateTeamStats();
            int steps=deploy();
            check(goal.block()==type && goal.build.team==ti && goal.build.items.get(copper)==11 && read(50)==0,
                "replace own and late friendly conveyors "+type+" steps="+steps);
            check(world.tile(goal.x-left,goal.y-left).build==goal.build && edge.build==goal.build && world.tile(goal.x+right+1,goal.y).block()==air, "footprint "+type);
            goal.setBlock(air);
        }
        // Verify residual stock on limited-capacity restore.
        a.setBlock(coreShard,ti);
        a.build.items.set(copper,500);
        pack(a);
        Unit pending=carrier();
        // Another packed core of the same team contributes to the same legacy slice.
        b.setBlock(coreShard,ti);
        int room = (int)b.build.sense(LAccess.itemCapacity);
        b.build.items.set(copper,room-100);
        pack(b);
        Unit second=carrier();
        preview(pending,coreShard,a.x,a.y);
        deploy();
        check(a.build.items.get(copper)==room && read(50)==400, "overflow remains in storage");
        second.kill();
        a.build.items.remove(copper,400);
        nextPoll();
        check(a.build.items.get(copper)==room && read(50)==0, "two MCVs share reserve even after second dies");
        a.build.items.clear();
        a.setBlock(air);
        b.setBlock(air);
        // Run actual frame scheduling with an independent, pilotless vehicle.
        Team otherTeam = Team.get(2);
        Unit idle=content.unit("dp-aleph").spawn(otherTeam,160*8,180*8);
        go("frame_start");
        frame();
        check(!state.rules.canGameOver, "another team with a vehicle and no core remains protected");
        other.setBlock(coreShard,otherTeam);
        frame();
        check(state.rules.canGameOver, "release owned rule when all surviving vehicles have cores");
        // The same player may not redirect a pending hold to a different core.
        a.setBlock(coreShard,ti);
        b.setBlock(coreShard,ti);
        var user=Player.create();
        user.team(ti);
        user.unit(pilot);
        user.add();
        fixedRule = true;
        aim(pilot,40,40);
        logicVars.set("@time",1000);
        frame();
        check(a.block()==coreShard && read(172)==1000,"first hold yields to other teams");
        aim(pilot,70,70);
        logicVars.set("@time",1550);
        frame();
        check(b.block()==coreShard && read(172)==1550,"retargeting restarts timer");
        logicVars.set("@time",2051);
        frame();
        check(a.block()==coreShard && b.block()==air,"completed hold packs only the locked core");
        check(state.rules.canGameOver, "packing a non-final core never disables game over");

        // Release the trigger exactly at the protected tick boundary.
        aim(pilot,40,40);
        logicVars.set("@time",2300);
        frame();
        fixedRule = null;
        logicVars.set("@time",2801);
        state.teams.updateTeamStats();
        int vehicles = Groups.unit.count(u -> u.team == ti && u.type == content.unit("dp-aleph"));
        for (int i=0; i<20000 && !yieldedUnderGuard; i++) step();
        check(yieldedUnderGuard && a.block()==coreShard, "last core stays in place while guard takes effect");
        pilot.isShooting = false;
        runTo("frame_start");
        check(a.block()==coreShard && state.rules.canGameOver &&
              Groups.unit.count(u -> u.team == ti && u.type == content.unit("dp-aleph")) == vehicles,
              "cancelled hold restores rule without spawning a carrier");

        aim(pilot,40,40);
        logicVars.set("@time",3100);
        frame();
        logicVars.set("@time",3601);
        frame();
        check(ti.cores().isEmpty() && !state.rules.canGameOver, "completed last-core hold ends its scan guarded");
        pilot.isShooting = false;
        a.setBlock(coreShard,ti);
        frame();
        check(state.rules.canGameOver, "replacement core releases guard");

        // A plugin that owns the rule may explicitly opt out.
        fixedRule = true;
        v("manage.gameover").setnum(0);
        pack(a);
        go("frame_start");
        frame();
        check(ti.cores().isEmpty() && state.rules.canGameOver, "explicit opt-out leaves game over enabled");
    }
}

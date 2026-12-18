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
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;
import static mindustry.content.Items.copper;

/**
 * Offline v160.8 MCV regression, launched from a scratch directory.
 * javac -cp server-release.jar -d . ../tools/WpMcvCheck.java
 * java -cp ".;server-release.jar" WpMcvCheck <blueprint-lab.msav> <mcv-core-wp.mlog>
 * Loads a copy in memory, never saves a map. The only file output is test settings.
 */
public class WpMcvCheck implements ApplicationListener {
    static String map, script;
    final Map<String, Integer> labels = new HashMap<>();
    LExecutor ex;
    LogicBuild proc;
    MemoryBuild cell;
    Team ti = Team.get(3);
    Unit pilot;
    int tests;
    int tick;
    boolean yieldedUnderGuard;
    Boolean fixedRule;

    public static void main(String[] args) {
        map = args[0];
        script = args[1];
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
        if (proc == null || !ti.cores().isEmpty()) throw new AssertionError("Expected Blueprint Lab fixture and free team 3");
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
        regression();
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
        v("i.team").setnum(3);
        v("stock").setnum(50);
        v("pack.slot").setnum(170);
        v("deploy.slot").setnum(174);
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
        car.set((x+shift)*8,(y+shift)*8);
        aim(car,x+shift,y+shift);
        v("MCV").setobj(car);
        v("MCV.typ").setobj(car.type);
        v("deploy.typ").setobj(type);
        v("x").setnum(x+shift);
        v("y").setnum(y+shift);
        v("displaymod").setnum(0);
        v("ctrl").setnum(car.sense(LAccess.controlled));
        v("owner").setobj(car.senseObject(LAccess.controller));
        v("frame").setnum(v("frame").num()+3);
        go("deploy_use_self");
        runTo("next_mcv_unit");
    }

    int deploy() {
        go("deploy_preflight");
        return runTo("next_mcv_unit");
    }

    Unit carrier() {return (Unit)v("MCV").obj();}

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
        check(a.block()==coreShard && a.build.items.get(copper)==1000 && read(50)==0, "single core + linked vault blocked");
        var other=clear(90,90);
        other.setBlock(coreFoundation,ti);
        world.tile(40,43).setBlock(container,ti);
        int shared=(int)a.build.sense(LAccess.itemCapacity)-1;
        a.build.items.set(copper,shared);
        pack(a);
        check(a.block()==coreShard && a.build.items.get(copper)==shared && read(50)==0, "two cores + mixed linked storage at capacity");
        a.build.items.clear();
        world.tile(40,43).setBlock(air);
        box.setBlock(air);
        other.setBlock(air);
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
            edge.setBlock(conveyor,Team.get(2));
            preview(car,type,goal.x,goal.y);
            check(v("available").num()==0 && !car.dead && edge.block()==conveyor,"enemy conveyor blocked "+type);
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
            preview(car,type,goal.x,goal.y);
            int steps=deploy();
            check(goal.block()==type && goal.build.team==ti && goal.build.items.get(copper)==11 && read(50)==0, "valid "+type+" steps="+steps);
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
        second.remove();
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

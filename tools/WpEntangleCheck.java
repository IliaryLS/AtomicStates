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
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static mindustry.Vars.*;

/** Headless v160.8 tests. Only modifies the in-memory copy of the Blueprint Lab map. */
public class WpEntangleCheck implements ApplicationListener {
    private static String map, source;
    private static final Team team = Team.get(6);
    private LExecutor exec;
    private int waitPc;

    public static void main(String[] args) throws Exception {
        if (args.length < 1) throw new IllegalArgumentException("Provide Blueprint Lab .msav");
        map = args[0];
        // Resolve labels before loading the exact candidate, irrespective of the embedded version.
        var lines = new ArrayList<String>();
        var labels = new HashMap<String, Integer>();
        for (String raw : Files.readAllLines(Path.of("scripts/entangle-logistics-wp.mlog"))) {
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
        source = String.join("\n", lines);
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpEntangleCheck(), e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/wp-entangle-test/config-" + System.nanoTime()));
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
        var processor = (LogicBuild) mindustry.gen.Groups.build.find(
            b -> b instanceof LogicBuild l && l.code.contains("dp-entangle-vault"));
        check(processor != null, "no entangle processor");
        processor.updateCode(source);
        exec = processor.executor;
        waitPc = exec.instructions.length - 2;
        check(source.lines().count() == waitPc + 2 && source.split("\n")[waitPc].startsWith("wait "), "frame layout");
        testLogistics();
        testMining();
        System.out.println("PASS " + exec.instructions.length + " instructions");
        System.exit(0);
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    // Count one pass, omitting the scheduler wait. This is not a TPS benchmark.
    int runFrame() {
        state.teams.updateTeamStats();
        if (exec.counter.numval == waitPc) {
            exec.counter.numval++;
            exec.runOnce();
        }
        int steps = 0;
        while (exec.counter.numval != waitPc && steps++ < 500000) exec.runOnce();
        check(steps < 500000, "step limit");
        return steps;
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

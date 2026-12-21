import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.logic.GlobalVars;
import mindustry.world.*;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import static mindustry.Vars.*;

/**
 * Compile with GlintGameplay.java against the v160.8 server JAR.
 * Exercises the actual world processor, time, unit sensors and ore index.
 * Force only the indicated dice / sample coordinates for boundary cases.
 */
public class PlantagoEcologyCheck extends GlintGameplay {
    static final Team wild = Team.get(4);
    static final String source = new Fi("scripts/doralia-mining-wp.mlog").readString("UTF-8");
    static final String always = source.replace("op rand dissolve 8 0", "set dissolve 0")
        .replace("op rand roll 16 0", "set roll 0");
    static final String[] names = {"lilium", "nelumbo", "lycoris"};
    LogicBuild wp;
    Block node;
    Block[] grades;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-ecology/" + System.nanoTime()));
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
                var test = new PlantagoEcologyCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override void tick() {
        state.tick++;
        logicVars.update();
        super.tick();
    }

    void ticks(int count) {
        for (int i = 0; i < count; i++) tick();
    }

    void fresh(String program) {
        arena();
        state.tick = 0;
        world.tile(10, 10).setBlock(Blocks.coreShard, blue);
        world.tile(2, 2).setBlock(Blocks.worldProcessor, blue);
        wp = (LogicBuild)world.build(2, 2);
        logicVars.update();
        wp.updateCode(program, false, null);
        long lines = program.lines().map(String::strip)
            .filter(l -> !l.isEmpty() && !l.startsWith("#") && !l.endsWith(":")).count();
        check(wp.executor.instructions.length == lines && lines <= 1000, "compile " + lines);
        GlobalVars.rand.setSeed(41);
    }

    Unit parked(String name, Team team, int x, int y) {
        var u = type(name).spawn(team, x * tilesize, y * tilesize);
        u.controller(new NoAI());
        return u;
    }

    Unit miningAt(Team team, Tile tile, int offset) {
        var u = parked("lilium", team, tile.x + offset, tile.y);
        check(u.validMine(tile), "invalid Lilium mining fixture " + tile + " at offset " + offset);
        u.mineTile(tile);
        return u;
    }

    Tile crystal(int x, int y) {
        var t = world.tile(x, y);
        t.setBlock(node, wild);
        return t;
    }

    Tile deposit(int x, int y, int grade) {
        var t = world.tile(x, y);
        // Use the same block change as a newly dissociated crystal.
        t.setBlock(node, wild);
        t.setOverlay(grades[grade]);
        t.setBlock(Blocks.air);
        return t;
    }

    void runChecks() {
        loadDefinitions();
        node = content.block("dp-activated-doralia");
        grades = new Block[]{content.block("dp-ore-doralia"), content.block("dp-ore-doralia-normal"),
            content.block("dp-ore-doralia-poor"), content.block("dp-ore-doralia-trace"), Blocks.air};
        fresh(source);
        ticks(4);
        check(!wp.executor.stop && wp.ipt == 1000, "processor failed to start " + wp.ipt);
        System.out.println("PASS native compilation " + wp.executor.instructions.length);
        hovering();
        degradation();
        recovery();
        mining();
        immunity();
        reload();
    }

    void hovering() {
        fresh(always);
        var one = parked("lilium", blue, 30, 30);
        var near = crystal(33, 34); // exactly five tiles
        var another = crystal(35, 31); // sqrt(26), still intersects the query
        var otherTeam = world.tile(30, 31);
        otherTeam.setBlock(node, red);
        var wall = world.tile(31, 30);
        wall.setBlock(Blocks.copperWall, wild);
        parked("nelumbo", red, 80, 80);
        var nearTwo = crystal(80, 81);
        var farTwo = crystal(80, 82);
        parked("lycoris", Team.get(6), 110, 110);
        var nearThree = crystal(111, 110);
        parked("centaurea", blue, 70, 10);
        var untouched = crystal(71, 10);
        ticks(30);
        check(near.block() == node && nearTwo.block() == node, "first observation dissolved a crystal");
        ticks(10);
        for (var t : new Tile[]{near, nearTwo, nearThree}) {
            check(t.block() == Blocks.air && t.overlay() == grades[0], "failed dissociation " + t);
        }
        check(one.stack.amount == 0 && blue.core().items.get(content.item("dp-doralia")) == 0, "free cargo");
        check(farTwo.block() == node, "more than one target in a round");
        ticks(30);
        check(farTwo.block() == Blocks.air && another.block() == node, "radius / retarget");
        check(untouched.block() == node && otherTeam.team() == red && wall.block() == Blocks.copperWall, "bystander");

        fresh(always);
        var flyer = parked("lilium", blue, 30, 30);
        var flyby = crystal(32, 30);
        for (int i = 0; i < 65; i++) {
            flyer.vel.set(0.5f, 0);
            tick();
        }
        check(flyer.x > 33 * tilesize && flyby.block() == node, "flyby");

        fresh(always);
        parked("lilium", blue, 30, 30);
        var replaced = crystal(32, 30);
        ticks(12);
        wp.executor.optionalVar("dissolve").setnum(9);
        for (int k = 0; k < 28 && wp.executor.optionalVar("dissolve").num() == 9; k++) tick();
        check(wp.executor.optionalVar("dissolve").num() == 0 && replaced.block() == node,
            "dissociation not at yield");
        replaced.setBlock(Blocks.copperWall, red);
        ticks(5);
        check(replaced.block() == Blocks.copperWall && replaced.team() == red && replaced.overlay() == Blocks.air,
            "dissolved a replacement");
        System.out.println("PASS hover, exact radius, flyby, T2 exclusion, nearest only, three teams, replacement");
    }

    void degradation() {
        fresh(always);
        var item = content.item("dp-doralia");
        var t = deposit(50, 50, 0);
        var original = t.floor();
        var u = miningAt(blue, t, -8);
        check(indexer.findClosestOre(u, item) == t, "fixture not indexed");
        tick();
        for (int stage = 1; stage <= 4; stage++) {
            ticks(stage == 1 ? 5 : 30);
            check(t.overlay() == grades[stage], "stage " + stage + " got " + t.overlay());
            check(t.block() == Blocks.air && t.floor() == original, "changed block / floor");
            check(indexer.findClosestOre(u, item) == (stage == 4 ? null : t), "stale index at " + stage);
        }
        check(!indexer.hasOre(item), "last tile apparently still available");

        fresh(always);
        var shared = deposit(60, 60, 0);
        miningAt(blue, shared, -8);
        miningAt(red, shared, 8);
        var copper = world.tile(110, 90);
        copper.setOverlay(Blocks.oreCopper);
        miningAt(blue, copper, -8);
        ticks(8);
        check(shared.overlay() == grades[2], "two independent rolls on one tile");
        check(copper.overlay() == Blocks.oreCopper, "touched another resource");

        fresh(always);
        var covered = deposit(50, 50, 3);
        miningAt(blue, covered, -8);
        for (int i = 0; i < 10 && wp.executor.optionalVar("grade").obj() == null; i++) tick();
        check(wp.executor.optionalVar("grade").obj() == grades[3], "fixture did not reach commit");
        covered.setBlock(Blocks.copperWall, red);
        ticks(4);
        check(covered.block() == Blocks.copperWall && covered.overlay() == grades[3], "overwrote construction");
        System.out.println("PASS depletion 4 stages, index removal, concurrent mining and replacement guards");
    }

    void recovery() {
        String fixed = source.replace("op rand rx @mapw 0", "set rx 50")
            .replace("op rand ry @maph 0", "set ry 50")
            .replace("op rand roll 16 0", "set roll 15")
            .replace("op div samples area interval", "set samples 1");
        fresh(fixed);
        var t = deposit(50, 50, 3);
        var u = miningAt(blue, t, -8);
        ticks(6);
        check(u.mining() && u.mineTile == t && t.overlay() == grades[3], "regenerated under active mining");
        u.mineTile(null);
        for (int stage = 2; stage >= 0; stage--) {
            tick();
            check(t.overlay() == grades[stage] && t.block() == Blocks.air, "recovery " + stage);
        }
        ticks(3);
        check(t.overlay() == grades[0], "above cap");
        t.clearOverlay();
        ticks(4);
        check(t.overlay() == Blocks.air && t.block() == Blocks.air, "created a new deposit");
        t.setOverlay(grades[2]);
        t.setBlock(Blocks.blastDrill, blue);
        ticks(4);
        check(t.overlay() == grades[2] && t.block() == Blocks.blastDrill, "regenerated under a drill");
        System.out.println("PASS independent recovery, active miner excluded at 8 tiles, no resurrection");
    }

    void mining() {
        fresh(source);
        var item = content.item("dp-doralia");
        var first = deposit(40, 12, 3);
        for (int x = 70; x < 80; x++) deposit(x, 14, 0);
        var u = type("lilium").spawn(blue, 14 * tilesize, 12 * tilesize);
        if (u.isCommandable()) u.command().command(UnitCommand.mineCommand);
        boolean started = false, switched = false;
        for (int i = 0; i < 6000; i++) {
            tick();
            if (u.mineTile == first) started = true;
            if (started && first.overlay() == Blocks.air && u.mineTile != null && u.mineTile.x >= 70)
                switched = true;
            if (switched && blue.core().items.get(item) >= u.itemCapacity()) break;
        }
        check(started && switched && blue.core().items.get(item) >= u.itemCapacity(),
            "auto-retarget / delivery " + started + "/" + switched + "/" + blue.core().items.get(item));
        System.out.printf("PASS unmodified processor, AI retarget and %d received at tick %.0f%n",
            blue.core().items.get(item), state.tick);
    }

    // Drive the stock scheduler without ticking unit regeneration. Exactly 20%
    // HP must still be the value seen by both assimilation branches.
    void ecologyTicks(int count) {
        for (int k = 0; k < count; k++) {
            state.tick++;
            logicVars.update();
            state.teams.updateTeamStats();
            wp.update();
        }
        check(!wp.executor.stop, "ecology stopped");
    }

    void immunity() {
        String ecology = new Fi("scripts/doralia-ecology-wp.mlog").readString("UTF-8");
        var infection = content.statusEffects().find(s -> s.name.equals("dp-assimtherizing"));
        var acid = StatusEffects.corroded;
        fresh(ecology);
        var miners = new Unit[names.length];
        for (int i = 0; i < names.length; i++) {
            var u = miners[i] = parked(names[i], blue, 80, 80);
            u.health = u.maxHealth * 0.2f;
            u.apply(infection, 600);
            u.apply(acid, 300);
            check(u.getDuration(infection) == 0 && u.getDuration(acid) == 0, "double immunity " + u.type);
            // Simulate a stale effect from an old save. Restore the definition
            // before running the unchanged global conversion code.
            u.type.immunities.remove(infection);
            try { u.apply(infection, 600); }
            finally { u.type.immunities.add(infection); }
            check(u.getDuration(infection) > 0, "missing injected effect");
        }
        var ordinary = parked("centaurea", blue, 80, 80);
        ordinary.health = ordinary.maxHealth * 0.2f;
        ordinary.apply(infection, 600);
        ecologyTicks(25);
        check(ordinary.team == wild, "ordinary global conversion");
        for (var u : miners) check(u.team == blue, "global conversion " + u.type);

        for (int grade = 0; grade < 4; grade++) {
            fresh(ecology);
            // A non-crystal ecology building only runs the local infection
            // branch on a Doralia overlay. This tests all four normalized IDs.
            var t = world.tile(80, 80);
            t.setOverlay(grades[grade]);
            t.setBlock(Blocks.copperWall, wild);
            for (int i = 0; i < names.length; i++) {
                var u = miners[i] = parked(names[i], blue, 80, 81);
                u.health = u.maxHealth * 0.2f;
            }
            ordinary = parked("centaurea", blue, 81, 80);
            ordinary.health = ordinary.maxHealth * 0.2f;
            var healthy = parked("centaurea", red, 81, 80);
            ecologyTicks(25);
            check(ordinary.team == wild, "ordinary local conversion " + grade);
            check(healthy.team == red && healthy.getDuration(infection) > 0 && healthy.getDuration(acid) > 0,
                "ordinary local statuses " + grade);
            for (var u : miners) {
                check(u.team == blue && u.getDuration(infection) == 0 && u.getDuration(acid) == 0,
                    "local conversion / status " + u.type);
            }
        }
        System.out.println("PASS native ecology " + wp.executor.instructions.length +
            " instructions, four grades, both immunities and both 20% conversion paths");
    }

    void reload() {
        fresh(source);
        for (int i = 0; i <= 3; i++) deposit(40+i, 25, i);
        ticks(10);
        var copy = Core.settings.getDataDirectory().child("grades.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        wp = (LogicBuild)world.build(2, 2);
        ticks(4);
        check(!wp.executor.stop && wp.ipt == 1000, "processor after reload");
        for (int i = 0; i <= 3; i++) {
            var t = world.tile(40 + i, 25);
            check(t.overlay().name.equals(grades[i].name) && t.drop() == content.item("dp-doralia"),
                "saved grade " + i);
        }
        System.out.println("PASS SaveIO round trip for all grades and running processor");
    }
}

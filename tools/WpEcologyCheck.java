import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.nio.file.*;
import java.util.*;

import static mindustry.Vars.*;

/**
 * Mindustry v160.8, JDK 17+. Run from the repository root.
 * java -Dfile.encoding=UTF-8 -cp <server-release.jar> tools/WpEcologyCheck.java
 * Reads the tracked Radiation Sickness map. Only the in-memory copy is changed.
 */
public class WpEcologyCheck implements ApplicationListener {
    private final List<String> code = new ArrayList<>();
    private final Map<String, Integer> labels = new HashMap<>();
    private final String source;
    private final Path map;
    private LogicBuild processor;
    private LExecutor ex;

    public static void main(String[] args) throws Exception {
        var probe = new WpEcologyCheck();
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(probe, error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    WpEcologyCheck() throws Exception {
        source = Files.readString(Path.of("scripts/doralia-ecology-wp.mlog"));
        map = Path.of("maps/\u8f90\u5c04\u75c5-\u539f\u5b50\u7269\u60014\u961fPvP.msav").toAbsolutePath();
        for (String line : source.lines().map(String::strip).toList()) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.endsWith(":")) labels.put(line.substring(0, line.length()-1), code.size());
            else code.add(line);
        }
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/ecology-check-" + System.nanoTime()));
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
        SaveIO.load(new Fi(map.toFile()));
        logicVars.update();
        for (var b : mindustry.gen.Groups.build) {
            if (b instanceof LogicBuild l && l.code.contains("doralia.team")) processor = l;
        }
        check(processor != null, "Missing ecology processor on test map");
        var team = Team.get(6);
        var survivor = UnitTypes.dagger.spawn(team, 200, 200);
        state.teams.updateTeamStats();
        for (String token : List.of("@dp-doralia-seed", "@dp-activated-doralia",
                "@dp-ore-doralia", "@dp-resonance", "@status-dp-assimtherizing")) {
            load(source.replace(token, "@dp-missing"));
            for (int i = 0; i < 200 && !ex.stop; i++) ex.runOnce();
            check(ex.stop && survivor.health == survivor.maxHealth, "Missing " + token);
        }
        load(source);
        advance(0, labels.get("L_43"));
        System.out.println("PASS dependency guards and native compilation, " + code.size() + " instructions");

        for (int i = 0; i < 8; i++) {
            UnitTypes.dagger.spawn(Team.get(1), 240, 240);
            if (i > 0) UnitTypes.dagger.spawn(team, 200, 200);
        }
        state.teams.updateTeamStats();
        int scan = code.indexOf("fetch unit as.u as.t as.idx 0");
        int start = code.indexOf("set as.t 1");
        int end = code.indexOf("jump L_59 lessThan @tick beat.next");
        var seen = new HashSet<String>();
        for (int round = 0; round < 2; round++) {
            ex.counter.numval = start;
            for (int i = 0; i < 2000 && ex.counter.numi() != end; i++) {
                if (ex.counter.numi() == scan) {
                    int id = ex.optionalVar("as.t").numi();
                    if (id == 1 || id == 6) seen.add(id + "/" + ex.optionalVar("as.idx").numi());
                }
                ex.runOnce();
            }
            check(ex.counter.numi() == end, "unit scan did not finish");
        }
        check(seen.size() == 16, "missed units " + seen);
        System.out.println("PASS both teams covered in two rounds");

        var assimilation = content.statusEffects().find(s -> s.name.equals("dp-assimtherizing"));
        var units = team.data().units.copy();
        Time.delta = 1;
        for (int i = 0; i < units.size; i++) {
            var u = units.get(i);
            if (i != 0) u.apply(assimilation, 600);
            if (i == 1) u.apply(StatusEffects.freezing, 120);
            if (i == 2) u.apply(StatusEffects.overdrive, 120);
            if (i == 3) u.unapply(assimilation);
            u.update();
            u.health = u.maxHealth * (i == 4 ? 0.5f : 0.2f);
            if (i == 0) u.speedMultiplier = 0.79674f;
        }
        advance(start, end);
        advance(start, end);
        for (int i = 0; i < units.size; i++) {
            boolean converted = i != 0 && i != 3 && i != 4;
            check(units.get(i).team == (converted ? Team.get(4) : team), "assimilation " + i);
        }
        System.out.println("PASS direct status, stacked effects, removal, low HP and speed lookalike");
        checkChangingPopulation(start, end, scan);
        checkSeeds();
        checkWrites();
        System.exit(0);
    }

    void checkChangingPopulation(int start, int end, int scan) {
        Team team = Team.get(6);
        for (int size : new int[]{0, 1, 4, 5, 13, 8, 1, 0}) {
            for (var u : mindustry.gen.Groups.unit.copy()) if (u.team == team) u.remove();
            for (int i = 0; i < size; i++) UnitTypes.dagger.spawn(team, 200, 200);
            state.teams.updateTeamStats();
            var seen = new HashSet<Integer>();
            for (int r = 0; r < Math.max(1, (size+3)/4); r++) {
                ex.counter.numval = start;
                int visits = 0;
                for (int i = 0; i < 2000 && ex.counter.numi() != end; i++) {
                    if (ex.counter.numi() == scan && ex.optionalVar("as.t").numi() == team.id) {
                        seen.add(ex.optionalVar("as.idx").numi());
                        visits++;
                    }
                    ex.runOnce();
                }
                check(ex.counter.numi() == end && visits == Math.min(4, size), "scan budget " + size);
            }
            check(seen.size() == size, "coverage " + size + " " + seen);
        }
        System.out.println("PASS changed team sizes 0/1/4/5/13/8/1/0 and per-round budget");
    }

    void load(String program) {
        processor.updateCode(program, false, null);
        ex = processor.executor;
        ex.stop = false;
        ex.counter.numval = 0;
        check(code.size() <= 1000 && ex.instructions.length == code.size(), "instruction count");
    }

    void advance(int start, int end) {
        check(start >= 0 && end >= 0, "missing test boundary");
        ex.counter.numval = start;
        for (int i = 0; i < 10000 && !ex.stop && ex.counter.numi() != end; i++) ex.runOnce();
        check(ex.counter.numi() == end, "unexpected branch " + start + " -> " + ex.counter.numi());
    }

    void checkSeeds() {
        var team = Team.get(6);
        var node = content.block("dp-activated-doralia");
        var ore = content.block("dp-ore-doralia");
        var seed = content.unit("dp-doralia-seed");
        for (int x = 78; x <= 82; x++) {
            for (int y = 78; y <= 82; y++) {
                var tile = world.tile(x, y);
                tile.setBlock(Blocks.air);
                tile.setFloor(Blocks.stone.asFloor());
            }
        }
        var u = seed.spawn(team, 80 * tilesize, 80 * tilesize);
        state.teams.updateTeamStats();
        advance(labels.get("L_43"), code.indexOf("set as.t 1"));
        check(u.health <= 0 && world.tile(80, 80).block() == node, "seed landing " + u.health + " " + ex.optionalVar("seed.flr").obj() + " " + ex.optionalVar("seed.x").num() + " " + logicVars.get("@mapw").num());
        for (int x = 78; x <= 82; x++) {
            for (int y = 78; y <= 82; y++) {
                boolean cross = Math.abs(x-80) + Math.abs(y-80) <= 1;
                check((world.tile(x, y).overlay() == ore) == cross, "seed cross " + x + "/" + y);
            }
        }
        System.out.println("PASS real seed consumed and five-tile ore cross planted");
    }

    void checkWrites() {
        var team = Team.get(4);
        var node = content.block("dp-activated-doralia");
        var tile = world.tile(120, 120);
        for (int x = 118; x <= 122; x++) {
            for (int y = 118; y <= 122; y++) world.tile(x, y).setBlock(node, team);
        }
        state.teams.updateTeamStats();
        ex.optionalVar("crowd.qx").setnum(120);
        ex.optionalVar("crowd.qy").setnum(120);
        for (int limit : new int[]{4, 9}) {
            ex.optionalVar("crowd.limit").setnum(limit);
            advance(labels.get("L_855"), labels.get("L_866"));
            check(ex.optionalVar("crowd.cnt").numi() == limit, "crowd cap " + limit);
        }
        ex.optionalVar("arc.tgt").setobj(tile.build);
        ex.optionalVar("arc.x1").setnum(120);
        ex.optionalVar("arc.y1").setnum(120);
        ex.optionalVar("arc.is.heal").setnum(1);
        ex.optionalVar("best.arc.h").setnum(150);
        tile.build.health = 50;
        advance(labels.get("L_380"), labels.get("L_386"));
        check(Math.abs(tile.build.health - (50 + 45 + tile.build.maxHealth*0.08)) < 0.01, "stale HP");
        tile.setBlock(Blocks.copperWall, Team.get(1));
        ex.optionalVar("best.x").setnum(120);
        ex.optionalVar("best.y").setnum(120);
        for (var label : List.of("L_380", "L_817", "L_834")) {
            advance(labels.get(label), labels.get("L_101"));
            check(tile.block() == Blocks.copperWall, "replacement overwritten " + label);
        }
        System.out.println("PASS crowd caps, fresh healing, replacement guards");
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.nio.file.*;
import java.util.*;

import static mindustry.Vars.*;

/**
 * Mindustry v160.8, JDK 17+. Run from the repository root.
 * java -Dfile.encoding=UTF-8 -cp <server-release.jar> tools/WpScatheCheck.java [MAP]
 * Reads Radiation Sickness by default. Only the in-memory copy is changed.
 */
public class WpScatheCheck implements ApplicationListener {
    private final List<String> code = new ArrayList<>();
    private final Map<String, Integer> labels = new HashMap<>();
    private final String source;
    private final Path map;
    private LogicBuild processor;
    private LExecutor ex;

    public static void main(String[] args) throws Exception {
        var probe = new WpScatheCheck(args);
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(probe, error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    WpScatheCheck(String[] args) throws Exception {
        source = Files.readString(Path.of("scripts/scathe-antimissile-wp.mlog"));
        map = Path.of(args.length == 0 ? "maps/辐射病-原子物态4队PvP.msav" : args[0]).toAbsolutePath();
        for (String line : source.lines().map(String::strip).toList()) {
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.endsWith(":")) labels.put(line.substring(0, line.length()-1), code.size());
            else code.add(line);
        }
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/scathe-check-" + System.nanoTime()));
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
        launcher = content.block("dp-peregrine");
        if (launcher == null) launcher = Blocks.scathe;
        else missiles.addAll(List.of("dp-peregrine-missile-requiem", "dp-peregrine-missile-photolysis", "dp-peregrine-missile-fractal"));
        for (String type : missiles) check(content.unit(type) != null, "missing " + type);
        world.tile(0, 1).setBlock(Blocks.worldProcessor, Team.sharded);
        processor = (LogicBuild)world.tile(0, 1).build;
        processor.enabled = true;
        Time.delta = 1;
        gun = scathe(60, 60);
        clear();
        load(source);
        System.out.println("PASS compiled " + code.size() + " instructions, " + launcher + " range " + gun.range()/8);
        testTraffic();
        testTargets();
        testPartialAmmo();
        testControl();
        testFirstShot();
        testCapacity();
        System.exit(0);
    }

    Block launcher;
    final List<String> missiles = new ArrayList<>(List.of("scathe-missile", "scathe-missile-phase",
            "scathe-missile-surge", "dp-meridian-missile-oblivion"));
    TurretBuild gun;
    int shots, stops, first, fetched;
    Unit aimed;

    TurretBuild scathe(int x, int y) {
        var tile = world.tile(x, y);
        tile.setBlock(launcher, Team.get(6));
        var result = (TurretBuild)tile.build;
        result.liquids.add(Liquids.oil, 90);
        result.efficiency = 1;
        ammo(result, Items.titanium);
        return result;
    }

    void ammo(TurretBuild turret, Item item) {
        turret.ammo.clear();
        turret.totalAmmo = 0;
        for (int i = 0; i < 35 && turret.acceptItem(turret, item); i++) turret.handleItem(turret, item);
        turret.updateConsumption();
        check(turret.hasAmmo() && turret.getAmmoContent() == item, "cannot load " + item);
    }

    void load(String program) {
        processor.updateCode(program, false, null);
        ex = processor.executor;
        ex.stop = false;
        check(code.size() <= 1000 && ex.instructions.length == code.size(), "instruction count");
    }

    void clear() {
        for (var u : Groups.unit.copy()) u.remove();
    }

    Unit add(int kind, int team, int x) {
        return content.unit(missiles.get(kind)).spawn(Team.get(team), x*8, gun.y);
    }

    int round() {
        return round(null);
    }

    // One deterministic scan, including initialization, excluding wait and the back-edge.
    // Keep the world still during a scan except for an optional mid-scan invalidation.
    int round(Runnable mutate) {
        state.tick += 4;
        logicVars.update();
        state.teams.updateTeamStats();
        ex.counter.numval = 0;
        int steps = 0;
        shots = stops = first = fetched = 0;
        aimed = null;
        while (ex.counter.numi() != labels.get("finish")) {
            check(!ex.stop && ++steps < 100000, "loop stalled");
            int pc = ex.counter.numi();
            if (mutate != null && pc == labels.get("check_target")) {
                mutate.run();
                mutate = null;
            }
            String op = code.get(pc);
            if (op.startsWith("control shootp ") && op.endsWith(" 1 0 0")) {
                shots++;
                if (first == 0) first = steps;
                aimed = (Unit)ex.optionalVar("target").obj();
            }
            if (op.startsWith("control shoot ")) stops++;
            if (op.startsWith("fetch unit ")) fetched++;
            ex.runOnce();
        }
        check(mutate == null, "missed mid-scan mutation");
        check(ex.optionalVar("launcher").obj() == launcher, "wrong interceptor block");
        return steps;
    }

    void testTraffic() {
        for (boolean missing : new boolean[]{false, true}) {
            clear();
            load(missing ? source.replace("@dp-meridian-missile-oblivion", "@dp-missing") : source);
            int empty = round();
            for (int i = 0; i < 256; i++) UnitTypes.dagger.spawn(Team.get(2), 640+i%8, 640+i/8);
            int full = round();
            check(fetched == 0 && shots == 0 && stops == 0 && empty == full, "unfiltered ordinary units");
            System.out.printf("PASS missingDP=%s 0/256 daggers: %d/%d steps%n", missing, empty, full);
            if (missing) {
                add(3, 2, 74);
                round();
                check(shots == 0 && fetched == 0, "missing filter broadened");
                Unit vanilla = add(0, 3, 84);
                round();
                check(aimed == vanilla, "missing DP disabled vanilla missiles");
                clear();
                round();
            }
        }
        clear();
        load(source);
        Unit missile = add(0, 2, 90);
        int sparse = round(), at = first;
        check(aimed == missile, "sparse intercept");
        clear();
        round();
        missile = add(0, 2, 90);
        for (int i = 0; i < 256; i++) UnitTypes.dagger.spawn(Team.get(2), 640+i%8, 640+i/8);
        int busy = round();
        check(aimed == missile && sparse == busy && first == at, "ordinary units delayed intercept");
        System.out.printf("PASS one missile + 0/256 daggers: %d/%d steps, shootp at %d%n", sparse, busy, first);
        clear();
        round();
    }

    void testTargets() {
        for (int i = 0; i < missiles.size(); i++) {
            Unit missile = add(i, 2, 90);
            int steps = round();
            check(shots == 1 && aimed == missile && gun.logicShooting, "typed fetch " + missiles.get(i));
            System.out.printf("PASS %s %d steps, shootp at %d%n", missiles.get(i), steps, first);
            clear();
            gun.update();
            int empty = round();
            check(stops == 1 && !gun.logicShooting && gun.logicControlTime == 120, "lost target");
            gun.update();
            round();
            check(stops == 0 && gun.logicControlTime == 119, "repeated stop");
            if (i == 0) System.out.printf("PASS removal in %d steps, stop timer 120 -> 119%n", empty);
        }
        add(0, 6, 62);
        add(1, 2, 90).x = gun.x + gun.range() + tilesize;
        round();
        check(shots == 0 && stops == 0, "friendly or out of range");
        Unit edge = add(0, 3, 90);
        edge.x = gun.x + gun.range();
        round();
        check(aimed == edge, "exact range");
        add(0, 2, 130);
        Unit near = add(2, 5, 90);
        int steps = round();
        check(aimed == near, "later team nearer");
        System.out.printf("PASS later team wins, %d steps, shootp at %d%n", steps, first);
        Unit nearer = add(2, 5, 75);
        round();
        check(aimed == nearer, "second same-type candidate");
        clear();
        round();
        for (int i = 0; i < 32; i++) add(i % missiles.size(), 2, 140-i);
        steps = round();
        check(aimed != null && aimed.x == 109*8, "dense missiles");
        System.out.printf("PASS dense 32 missiles %d steps, shootp at %d%n", steps, first);
        clear();
        round();
        Unit moved = add(1, 2, 80);
        round(() -> moved.x = gun.x + gun.range() + tilesize);
        check(shots == 0 && stops == 0, "moved after selection");
        moved.x = 80*8;
        round(() -> moved.team = gun.team);
        check(shots == 0 && stops == 0, "changed team");
        clear();
        System.out.println("PASS range, friendly, movement and team change");
        // Team 6 fills bits 35..41 (7 bits per team). A 32-bit mask silently loses its upper bits.
        var high = add(missiles.size() - 1, 6, 90);
        round();
        check(shots == 0 && ex.optionalVar("mask").num() == (1L << (35 + missiles.size() - 1)),
            "sixth-team missile mask");
        high.remove();
        System.out.println("PASS high team bits");
    }

    void testPartialAmmo() {
        var turret = (mindustry.world.blocks.defense.turrets.ItemTurret)launcher;
        boolean single = launcher == content.block("dp-peregrine") && turret.maxAmmo == 25;
        int points = single ? 1 : 2;
        check(turret.ammoPerShot == (single ? 13 : 25) && !turret.predictTarget &&
            gun.sense(LAccess.ammoCapacity) == turret.maxAmmo, "interceptor assumptions");
        add(0, 2, 90);
        gun.ammo.clear();
        gun.totalAmmo = 0;
        for (int n = 1; n <= 13; n++) {
            check(gun.acceptItem(gun, Items.titanium), "refused titanium " + n);
            gun.handleItem(gun, Items.titanium);
            gun.updateConsumption();
            round();
            check(shots == (n == 13 ? 1 : 0), "titanium threshold at " + n);
        }
        System.out.println("PASS titanium threshold 13 items, capacity " + turret.maxAmmo);
        if (single) {
            ammo(gun, Items.titanium);
            check(gun.totalAmmo == 25 && !gun.acceptItem(gun, Items.titanium), "single-round capacity");
            gun.useAmmo();
            gun.updateConsumption();
            round();
            check(gun.totalAmmo == 12 && stops == 1 && !gun.logicShooting, "single-round stop");
            gun.handleItem(gun, Items.titanium);
            gun.updateConsumption();
            round();
            check(shots == 1 && gun.logicShooting, "one titanium must restore tracking");
            System.out.println("PASS full stock -> 12 titanium -> 13 titanium");
        }
        clear();
        round();
        gun.update();
        add(0, 2, 90);
        for (String id : List.of("dp-crystal-thorium", "dp-einsteinium", "dp-doralia")) {
            var other = content.item(id);
            if (other == null || !turret.ammoTypes.containsKey(other)) continue;
            for (int n : new int[]{0, 12, 13}) {
                gun.ammo.clear();
                gun.totalAmmo = 0;
                for (int i = 0; i < n; i++) gun.handleItem(gun, other);
                gun.updateConsumption();
                // Simulate a feeder immediately before the scan, ahead of the turret update.
                gun.handleItem(gun, Items.titanium);
                check(gun.getAmmoContent() == Items.titanium && gun.sense(LAccess.ammo) == (n + 1) * points,
                    "partially loaded fixture " + id);
                round();
                check(shots == 0 && !gun.logicShooting, "partial titanium triggered " + id + " n=" + n);
                if (n == 13) check(gun.getAmmoContent() == other, "usable round not selected");
            }
            System.out.println("PASS partial titanium over 0, 12, 13 " + id);
        }
        clear();
        ammo(gun, Items.titanium);
        gun.update();
        round();
    }

    void testControl() {
        add(0, 2, 90);
        round();
        check(shots == 1, "ammo fixture");
        for (String id : List.of("dp-crystal-thorium", "dp-einsteinium", "dp-doralia")) {
            var other = content.item(id);
            if (other == null || !((mindustry.world.blocks.defense.turrets.ItemTurret)launcher).ammoTypes.containsKey(other)) continue;
            check(other != null, "missing " + id);
            round(() -> ammo(gun, other));
            check(stops == 1 && shots == 0 && !gun.logicShooting, "ammo changed mid-scan " + id);
            round();
            check(stops == 0 && shots == 0, "unexpected command for " + id);
            ammo(gun, Items.titanium);
            round();
            check(shots == 1, "interceptor ammo restored");
            System.out.println("PASS " + Items.titanium + " -> " + id + " -> " + Items.titanium);
        }
        gun.liquids.clear();
        gun.updateConsumption();
        round();
        check(stops == 1 && !gun.logicShooting, "out of oil");
        gun.liquids.add(Liquids.oil, 90);
        gun.updateConsumption();
        round();
        check(shots == 1, "oil restored");

        var player = Player.create();
        player.team(gun.team);
        player.unit((Unit)gun.unit());
        check(gun.sense(LAccess.controlled) == 2, "player fixture");
        round();
        check(stops == 0 && shots == 0, "player override");
        clear();
        round();
        check(stops == 0, "player stop");
        player.clearUnit();
        gun.control(LAccess.shoot, 0, 0, 0, 0);
        gun.update();

        add(0, 2, 90);
        round();
        check(shots == 1, "control fixture");
        gun.control(LAccess.shoot, 75, 76, 1, 0);
        round();
        check(stops == 0 && shots == 0 && gun.targetPos.x == 75*8, "foreign override");
        clear();
        round();
        check(stops == 0 && gun.logicShooting, "foreign release");
        add(0, 2, 90);
        round();
        check(stops == 0 && shots == 0, "unowned foreign aim");
        gun.update();
        round();
        check(stops == 0 && shots == 0 && gun.logicShooting, "unowned firing");
        gun.control(LAccess.shoot, 73, 74, 0, 0);
        gun.update();
        round();
        check(shots == 0 && stops == 0, "foreign hold");
        round();
        check(shots == 0 && stops == 0, "foreign hold renewed");
        state.tick += 121;
        round();
        check(shots == 1, "reclaim");
        clear();
        state.tick += 121;
        round();
        check(stops == 0, "expired owner");
        System.out.println("PASS ammo, oil, player, logic override and expiry");
    }

    void testFirstShot() {
        // Let LogicBuild itself schedule instructions. Keep missiles stationary.
        int coldRate = processor.ipt;
        for (int n : new int[]{0, 256}) {
            // A tick can end between shootp and the claim write. Reset firing
            // even if the preceding test did not own a completed claim.
            gun.control(LAccess.shoot, 0, 0, 0, 0);
            gun.update();
            check(!gun.logicShooting, "inherited shoot command");
            load(source);
            processor.ipt = coldRate;
            processor.accumulator = 0;
            ex.counter.numval = 0;
            add(missiles.size() - 1, 2, 90);
            for (int i = 0; i < n; i++) UnitTypes.dagger.spawn(Team.get(2), 640+i%8, 640+i/8);
            state.teams.updateTeamStats();
            int ticks = 0;
            while (!gun.logicShooting && ticks < 20) {
                state.tick++;
                logicVars.update();
                processor.update();
                ticks++;
            }
            check(gun.logicShooting && ticks > 0 && ticks <= 4, "missed scheduled shootp " + ticks);
            System.out.printf("PASS one missile + %d daggers: first shootp within %d LogicBuild updates (initial ipt %d)%n", n, ticks, coldRate);
            clear();
            round();
            gun.update();
        }
    }

    void testCapacity() {
        gun.control(LAccess.shoot, 0, 0, 0, 0);
        gun.update();
        for (int i = 0; i < 16; i++) scathe(72 + i%4*8, 60 + i/4*8);
        add(0, 2, 120);
        int steps = round();
        check(shots == 17, "overflow guns: " + shots);
        clear();
        int empty = round();
        check(stops == 16, "only known owners: " + stops);
        round();
        check(stops == 0, "repeated group stop");
        System.out.printf("PASS 17 shots, 16 managed stops: %d / %d steps%n", steps, empty);
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}

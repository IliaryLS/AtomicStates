import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.NoAI;
import mindustry.ai.types.RepairAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.type.Item;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against Mindustry v160.8 server, run at repository root. */
public class PlantagoLogisticsCheck extends GlintGameplay {
    static final Team wild = Team.get(4);
    static final String source = new Fi("scripts/plantago-logistics-wp.mlog").readString("UTF-8");
    LogicBuild wp;
    Item fee, ore;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-logistics/" + System.nanoTime()));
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
                var test = new PlantagoLogisticsCheck();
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
        state.rules.disableWorldProcessors = false;
        world.tile(12, 12).setBlock(Blocks.coreShard, blue);
        world.tile(2, 2).setBlock(Blocks.worldProcessor, blue);
        wp = (LogicBuild)world.build(2, 2);
        logicVars.update();
        wp.updateCode(program, false, null);
        long lines = program.lines().map(String::strip)
            .filter(l -> !l.isEmpty() && !l.startsWith("#") && !l.endsWith(":")).count();
        check(wp.executor.instructions.length == lines && lines <= 1000, "compile " + lines);
        ticks(4);
    }

    Unit parked(String name, Team team, int x, int y, Item item) {
        var u = type(name).spawn(team, x * tilesize, y * tilesize);
        u.controller(new NoAI());
        if (item != null) u.addItem(item, u.itemCapacity());
        return u;
    }

    void runChecks() {
        loadDefinitions();
        fee = content.item("dp-entangle-operator");
        ore = content.item("dp-doralia");
        fresh(source);
        check(!wp.executor.stop && wp.ipt == 1000 && wp.executor.privileged, "processor failed to start");
        System.out.println("PASS native world processor compilation " + wp.executor.instructions.length);
        transfer();
        capacity();
        competition();
        rollback();
        mining("nelumbo", true);
        mining("lycoris", true);
        mining("nelumbo", false);
        mining("lycoris", false);
        repair();
        repairQueue();
        companions();
        unitLimit();
        saveAndReload();
    }

    void transfer() {
        fresh(source);
        world.tile(12, 130).setBlock(Blocks.coreShard, red);
        world.tile(110, 90).setBlock(Blocks.coreShard, blue);
        world.tile(120, 120).setBlock(Blocks.coreShard, wild);
        blue.core().items.set(fee, 7);
        wild.core().items.set(fee, 2);
        var a = parked("nelumbo", blue, 50, 10, ore);
        var b = parked("lycoris", blue, 55, 30, Items.titanium);
        var c = parked("nelumbo", blue, 85, 12, Items.thorium);
        var half = parked("lycoris", blue, 10, 75, ore);
        half.stack.amount--;
        var near = parked("nelumbo", blue, 110, 115, ore);
        var wrong = parked("lycoris", blue, 145, 25, fee);
        var other = parked("nelumbo", red, 72, 118, ore);
        var idle = parked("lycoris", wild, 42, 120, ore);
        var lost = parked("lycoris", Team.get(6), 25, 20, ore);
        var lower = parked("lilium", blue, 30, 80, ore);
        var child = parked("bulbil", blue, 25, 125, null);
        ticks(100);
        var stock = blue.core().items;
        check(a.stack.amount == 0 && b.stack.amount == 0 && c.stack.amount == 0, "eligible cargo");
        check(stock.get(ore) == 100 && stock.get(Items.titanium) == 140 &&
            stock.get(Items.thorium) == 100 && stock.get(fee) == 4, "conservation or duplicate debit");
        check(half.stack.amount == 139 && near.stack.amount == 100 && wrong.stack.amount == 140 &&
            lower.stack.amount == 60 && child.itemCapacity() == 0 && !child.hasItem(), "unexpected transfer");
        check(other.stack.amount == 100 && red.core().items.get(ore) == 0 &&
            lost.stack.amount == 140 && idle.stack.amount == 140 && wild.core().items.get(fee) == 2 &&
            idle.flag == 0, "team isolation");
        red.core().items.set(fee, 1);
        ticks(80);
        check(other.stack.amount == 0 && red.core().items.get(ore) == 100 && red.core().items.get(fee) == 0,
            "last operator");
        check(stock.get(fee) == 4, "foreign debit");
        System.out.println("PASS distances, teams, filters, partial holds, last operator and repeat passes");
    }

    void capacity() {
        fresh(source);
        var core = blue.core();
        var u = parked("nelumbo", blue, 100, 100, ore);
        core.items.set(fee, 1);
        core.items.set(ore, core.storageCapacity - 99);
        ticks(50);
        check(u.stack.amount == 100 && core.items.get(fee) == 1 &&
            core.items.get(ore) == core.storageCapacity - 99, "partial credit");
        core.items.remove(ore, 1);
        ticks(50);
        check(u.stack.amount == 0 && core.items.get(fee) == 0 &&
            core.items.get(ore) == core.storageCapacity, "exact fit");
        System.out.println("PASS no split on short capacity, exact fit");
    }

    void competition() {
        fresh(source);
        var stock = blue.core().items;
        stock.set(fee, 1);
        var a = parked("nelumbo", blue, 80, 80, ore);
        var b = parked("lycoris", blue, 80, 120, ore);
        ticks(50);
        check(stock.get(fee) == 0 && stock.get(ore) + a.stack.amount + b.stack.amount == 240 &&
            (a.stack.amount == 0 ^ b.stack.amount == 0), "duplicate spend");
        stock.set(fee, 1);
        ticks(50);
        check(stock.get(fee) == 0 && stock.get(ore) == 240 && a.stack.amount == 0 &&
            b.stack.amount == 0, "deferred transfer");
        System.out.println("PASS two ships competing for one operator");
    }

    void rollback() {
        // Fault injection only: replace either credit or debit with a no-op
        // in the in-memory program, leaving the real readback and undo path.
        for (String failed : new String[]{"setprop cargo best after", "setprop @dp-entangle-operator best fee"}) {
            check(source.contains(failed), "missing injection point");
            fresh(source.replace(failed, "set injected 1"));
            var stock = blue.core().items;
            stock.set(ore, 90);
            stock.set(fee, 2);
            var ship = parked("lycoris", blue, 100, 100, ore);
            ticks(50);
            check(wp.executor.optionalVar("injected").num() == 1 && stock.get(ore) == 90 &&
                stock.get(fee) == 2 && ship.stack.amount == 140 && ship.item() == ore, "rollback " + failed);
        }
        System.out.println("PASS injected rejected credit and rejected debit");
    }

    // No test-side cargo mutation. The mining command, ore transfer delay,
    // native return path and world processor all run in the game loop.
    void mining(String name, boolean fueled) {
        fresh(source);
        var tile = world.tile(135, 12);
        tile.setBlock(Blocks.copperWall, blue);
        tile.setOverlay(content.block("dp-ore-doralia"));
        tile.setBlock(Blocks.air);
        check(indexer.hasOre(ore), "missing real ore");
        var core = blue.core();
        if (fueled) core.items.set(fee, 1);
        var u = type(name).spawn(blue, core.x, core.y + 40);
        u.command().command(UnitCommand.mineCommand);
        int peak = 0;
        for (int t = 0; t < 4800 && core.items.get(ore) == 0; t++) {
            tick();
            peak = Math.max(peak, u.stack.amount);
        }
        float distance = u.dst(core) / tilesize;
        check(peak == u.itemCapacity(), name + " hold did not fill " + peak);
        check(core.items.get(ore) == u.itemCapacity() && core.items.get(fee) == 0,
            name + " delivery " + core.items.get(ore) + " fee=" + core.items.get(fee));
        check(fueled ? distance >= 30 : distance < 30, name + " wrong path " + distance);
        System.out.printf("PASS %s fueled=%s peak=%d received=%d distance=%.1f tiles%n",
            name, fueled, peak, core.items.get(ore), distance);
    }

    int buds(Team owner, double family) {
        return Groups.unit.count(u -> u.team == owner && !u.dead && u.type == type("bulbil") && u.flag == family);
    }

    void repair() {
        fresh(source);
        var parent = parked("lycoris", blue, 30, 80, null);
        world.tile(118, 80).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(114, 83).setBlock(Blocks.titaniumWallLarge, red);
        var ally = world.build(118, 80);
        var enemy = world.build(114, 83);
        ally.damage(180);
        enemy.damage(180);
        var hostile = UnitTypes.mono.spawn(red, 114 * tilesize, 78 * tilesize);
        hostile.controller(new NoAI());
        hostile.health -= 20;
        float initial = ally.health, enemyHealth = enemy.health, unitHealth = hostile.health;
        ticks(1820);
        var bud = Groups.unit.find(u -> u.type == type("bulbil") && u.flag == parent.flag);
        check(bud != null && bud.team == blue && buds(blue, parent.flag) == 1, "first repair drone");
        check(bud.controller() instanceof RepairAI && bud.type.defaultCommand == UnitCommand.repairCommand
            && bud.type.canHeal && !bud.type.canAttack && !bud.canMine() && bud.mounts.length == 1,
            "repair AI or command " + bud.controller() + " / " + bud.type.commands + " / "
                + bud.type.defaultCommand + " / canHeal=" + bud.type.canHeal + " canAttack=" + bud.type.canAttack);
        check(ally.health == initial && bud.dst(ally) > 60 * tilesize, "fixture already healed or in range");
        // The mother is far outside repair range. Do not replace the child's
        // controller, aim it, set a target, or issue a command after birth.
        float start = 0;
        int measuring = -1, finished = -1;
        boolean approached = false;
        for (int i = 0; i < 1400; i++) {
            tick();
            check(enemy.health == enemyHealth && hostile.health == unitHealth && Groups.bullet.size() == 0,
                "enemy healed, damaged, or bullet fired");
            check(bud.mounts[0].target == null || bud.mounts[0].target == ally, "wrong repair target");
            if (ally.health > initial && !approached) {
                check(bud.within(ally, 14 * tilesize), "remote repair without approaching");
                approached = true;
                measuring = i + 60;
            }
            if (approached && i == measuring) {
                ally.damage(10);
                start = ally.health;
            }
            if (approached && i == measuring + 60) {
                float rate = ally.health - start;
                check(Math.abs(rate - 27) < 0.05f, "single-beam repair " + rate);
                System.out.printf("PASS automatic allied building repair %.2f HP/s%n", rate);
            }
            if (!ally.damaged() && finished < 0) finished = i;
            if (finished >= 0 && i >= finished + 180) break;
        }
        check(approached && start > 0 && finished >= measuring + 60 && finished + 180 < 1400 &&
            buds(blue, parent.flag) == 1, "incomplete repair or unexpected companion");
        System.out.println("PASS single spawned drone crossed map, fully repaired ally, left enemies intact");
    }

    void repairQueue() {
        fresh(source);
        var parent = type("lycoris").spawn(blue, 78 * tilesize, 78 * tilesize);
        var drone = type("bulbil");
        // Both allies are inside the mother's field but too far apart for one
        // stationary beam. The enemy mender witnesses actual suppression pulses.
        world.tile(69, 78).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(93, 78).setBlock(Blocks.titaniumWallLarge, blue);
        world.tile(78, 88).setBlock(Blocks.mender, red);
        var first = world.build(69, 78);
        var second = world.build(93, 78);
        var witness = world.build(78, 88);
        first.damage(155);
        second.damage(155);
        float startA = first.health, startB = second.health;
        var queue = new Building[24];
        for (int i = 0; i < queue.length; i++) {
            var tile = world.tile(112 + i % 6 * 5, 66 + i / 6 * 8);
            tile.setBlock(Blocks.titaniumWallLarge, blue);
            queue[i] = tile.build;
            queue[i].damage(650);
        }

        // Observe every spawned ID across four release intervals, without
        // issuing orders or assigning a repair target to either drone.
        var seen = new java.util.HashSet<Integer>();
        Unit lead = null;
        int doneA = -1, doneB = -1;
        for (int t = 1; t <= 7500; t++) {
            tick();
            int alive = 0;
            for (var u : Groups.unit) {
                if (u.type != drone) continue;
                seen.add(u.id);
                check(u.team == blue && u.flag == parent.flag && !u.dead, "unattached repair drone");
                if (lead == null) lead = u;
                alive++;
            }
            check(seen.size() <= 2 && (t < 3700 || alive == 2), "repair queue exceeded cap or lost a drone");
            if (doneB >= 0) continue;
            check(parent.within(first, 18 * tilesize) && parent.within(second, 18 * tilesize) &&
                !first.isHealSuppressed() && !second.isHealSuppressed(), "ally outside field or suppressed");
            if (first.health == startA && second.health == startB) continue;
            check(alive == 1 && lead != null && lead.isAdded() && witness.isHealSuppressed(),
                "expected one drone repairing during active suppression at " + t + " drones=" +
                    alive + " suppressed=" + witness.isHealSuppressed());
            if (first.damaged()) {
                check(second.health == startB && lead.mounts[0].target == first, "did not finish nearest wall first");
            } else {
                if (doneA < 0) doneA = t;
                if (second.health > startB && second.damaged()) {
                    check(lead.mounts[0].target == second, "no automatic retarget");
                }
                if (!second.damaged()) doneB = t;
            }
        }
        int pending = 0;
        for (var b : queue) if (b.damaged()) pending++;
        check(doneA > 0 && doneB > doneA && doneB < 3600 && pending > 0 && pending < queue.length,
            "repair queue stalled or exhausted " + doneA + "/" + doneB + " pending=" + pending);
        System.out.printf("PASS one drone repaired allies under suppression at ticks %d/%d, " +
            "%d drones in 7500 ticks, %d walls pending%n", doneA, doneB, seen.size(), pending);
    }

    void companions() {
        fresh(source);
        var a = parked("lycoris", blue, 50, 55, null);
        var b = parked("lycoris", blue, 110, 65, null);
        var marked = parked("lycoris", blue, 80, 90, null);
        marked.flag = 123;
        var markedChild = parked("bulbil", blue, 85, 125, null);
        markedChild.flag = -42;
        var tile = world.tile(135, 12);
        tile.setBlock(Blocks.copperWall, blue);
        tile.setOverlay(Blocks.oreTitanium);
        tile.setBlock(Blocks.air);
        ticks(1700);
        check(a.flag < 0 && b.flag < 0 && a.flag != b.flag &&
            buds(blue, a.flag) + buds(blue, b.flag) == 0, "premature or shared family");
        ticks(200);
        check(buds(blue, a.flag) == 1 && buds(blue, b.flag) == 1, "first spawn");
        ticks(1800);
        check(buds(blue, a.flag) == 2 && buds(blue, b.flag) == 2, "second spawn");
        wp.updateCode(source, false, null);
        ticks(2000);
        check(buds(blue, a.flag) == 2 && buds(blue, b.flag) == 2 && marked.flag == 123 &&
            blue.data().countType(type("bulbil")) == 5 && !markedChild.dead && markedChild.flag == -42,
            "spawn cap or unrelated flag");
        check(blue.core().items.get(Items.titanium) == 0, "repair companions mined titanium");
        var lost = Groups.unit.find(u -> u.type == type("bulbil") && u.flag == a.flag);
        lost.kill();
        ticks(90);
        check(buds(blue, a.flag) == 2 && buds(blue, b.flag) == 2, "replenishment");
        var old = a.flag;
        a.kill();
        ticks(160);
        check(buds(blue, old) == 0 && buds(blue, b.flag) == 2, "orphan handling");
        System.out.println("PASS 30s cadence, family cap, no mining, flags, script reload, losses, orphans");
    }

    void unitLimit() {
        fresh(source);
        state.rules.unitCapVariable = false;
        state.rules.unitCap = 1;
        var parent = parked("lycoris", blue, 80, 80, null);
        ticks(3900);
        check(buds(blue, parent.flag) == 1 && blue.data().countType(type("bulbil")) == 1, "unit cap bypass");
        state.rules.unitCap = 2;
        ticks(45);
        check(buds(blue, parent.flag) == 2, "cap recovery");
        System.out.println("PASS per-type unit limit and recovery");
    }

    void saveAndReload() {
        fresh(source);
        var parent = parked("lycoris", blue, 80, 80, null);
        ticks(1900);
        double family = parent.flag;
        check(buds(blue, family) == 1, "missing pre-save family");
        var copy = Core.settings.getDataDirectory().child("family.msav");
        SaveIO.write(copy);
        SaveIO.load(copy);
        wp = (LogicBuild)world.build(2, 2);
        var restored = Groups.unit.find(u -> u.type == type("lycoris") && u.flag == family);
        ticks(1500);
        check(restored != null && restored.flag == family && buds(blue, family) == 1 &&
            !wp.executor.stop && wp.ipt == 1000, "saved family or cooldown lost");
        ticks(420);
        check(buds(blue, restored.flag) == 2 && blue.data().countType(type("bulbil")) == 2,
            "post-reload family");
        System.out.println("PASS SaveIO reload preserved attachment and cooldown");
    }
}

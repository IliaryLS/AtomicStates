import arc.*;
import arc.backend.headless.HeadlessApplication;
import java.util.ArrayList;
import mindustry.ai.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.type.*;
import mindustry.world.Block;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.consumers.*;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against the v160.8 server. No map or world processor required. */
public class PlantagoGameplay extends GlintGameplay {
    static final String[] line = {"plantago", "centaurea", "lilium", "nelumbo", "lycoris"};

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-gameplay/" + System.nanoTime()));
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
                var test = new PlantagoGameplay();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    void runChecks() {
        var machines = new Reconstructor[]{null, (Reconstructor)Blocks.additiveReconstructor,
            (Reconstructor)Blocks.multiplicativeReconstructor, (Reconstructor)Blocks.exponentialReconstructor,
            (Reconstructor)Blocks.tetrativeReconstructor};
        var original = new ArrayList<UnitType[][]>();
        for (int i = 1; i < machines.length; i++) {
            var rows = machines[i].upgrades;
            var copy = new UnitType[rows.size][];
            for (int j = 0; j < rows.size; j++) copy[j] = rows.get(j).clone();
            original.add(copy);
        }
        loadDefinitions();
        machines[0] = (Reconstructor)content.block("dp-spcific-reconstructor");
        for (int i = 1; i < machines.length; i++) {
            var prior = original.get(i - 1);
            var block = machines[i];
            check(block.upgrades.size == prior.length + (i <= 2 ? 2 : 1), "upgrade count " + block);
            for (var row : prior) verifyPair(block, row[0], row[1]);
        }
        check(machines[0].upgrades.size == 6, "specialization count");
        verifyPair(machines[0], UnitTypes.flare, type("glint"));
        verifyPair(machines[1], type("glint"), type("skim"));
        verifyPair(machines[2], type("skim"), type("equinox"));
        verifyPair(machines[0], UnitTypes.crawler, type("mygalix"));
        verifyPair(machines[0], UnitTypes.nova, type("prelude"));
        verifyPair(machines[0], UnitTypes.risso, type("wake"));
        verifyPair(machines[0], UnitTypes.retusa, type("cyanonorm"));
        System.out.println("PASS all vanilla recipes, Glint line and specialization siblings");
        buildLine(machines);
        plantago();
        centaurea();
        crystalMiners();
        survival();
    }

    static void verifyPair(Reconstructor block, UnitType in, UnitType out) {
        check(block.upgrades.count(row -> row[0] == in) == 1 &&
            block.upgrades.contains(row -> row[0] == in && row[1] == out), block + " changed " + in);
    }

    // The very same payload traverses all five real machines. Supply items once,
    // replenish liquids and simulate a fully powered grid. Never write efficiency or progress.
    void buildLine(Reconstructor[] machines) {
        arena();
        var payload = new UnitPayload(UnitTypes.mono.create(blue));
        for (int i = 0; i < machines.length; i++) {
            var block = machines[i];
            UnitType from = payload.unit.type, to = type(line[i]);
            verifyPair(block, from, to);
            int x = 15 + i * 25;
            world.tile(x, 20).setBlock(block, blue, 0);
            var b = (ReconstructorBuild)world.build(x, 20);
            check(b.acceptPayload(b, payload), block + " rejected " + from);
            b.handlePayload(b, payload);
            b.payVector.setZero();
            b.updateConsumption();
            b.updateTile();
            check(b.progress == 0 && b.efficiency == 0, block + " ran without supplies");
            var inputs = new ArrayList<ItemStack>();
            ConsumeLiquid coolant = null;
            for (var consumer : block.consumers) {
                if (consumer instanceof ConsumeItems items) for (var stack : items.items) {
                    check(b.acceptStack(stack.item, stack.amount, null) == stack.amount, "rejected " + stack);
                    b.handleStack(stack.item, stack.amount, null);
                    inputs.add(stack);
                }
                if (consumer instanceof ConsumeLiquid liquid) coolant = liquid;
            }
            check(!inputs.isEmpty(), "missing recipe " + block);
            int elapsed = 0;
            while (payload.unit.type == from && elapsed <= block.constructTime + 2) {
                if (b.power != null) b.power.status = 1;
                if (coolant != null) {
                    check(b.acceptLiquid(b, coolant.liquid), "rejected " + coolant.liquid);
                    b.handleLiquid(b, coolant.liquid, coolant.amount);
                }
                b.updateConsumption();
                b.updateTile();
                elapsed++;
            }
            check(payload.unit.type == to && payload.unit.team == blue && elapsed == block.constructTime,
                block + " output=" + payload.unit.type + " elapsed=" + elapsed + " progress=" + b.progress);
            check(b.items.total() == 0, block + " leftover materials");
            check(payload.unit.command().currentCommand() == (i < 2 ? UnitCommand.mineCommand : UnitCommand.moveCommand),
                "factory command " + to);
            System.out.printf("PASS %s -> %s in %d ticks, %s, fluid=%s power/tick=%.2f%n", from, to, elapsed,
                inputs, coolant == null ? "none" : coolant.liquid + "/" + (elapsed * coolant.amount),
                block.consPower == null ? 0f : block.consPower.usage);
            if (i < machines.length - 1) check(b.takePayload() == payload, "payload handoff " + block);
        }
        ticks(200);
        check(payload.unit.isAdded() && payload.unit.type == type("lycoris"), "T5 failed to exit");
    }

    void ticks(int count) {
        for (int i = 0; i < count; i++) tick();
    }

    void fresh() {
        arena();
        state.rules.coreIncinerates = false;
        world.tile(12, 12).setBlock(Blocks.coreShard, blue);
    }

    void deposit(int x, int y, Block overlay) {
        var t = world.tile(x, y);
        t.setBlock(Blocks.copperWall, blue);
        t.setOverlay(overlay);
        t.setBlock(Blocks.air);
        check(indexer.hasOre(t.drop()), "ore not indexed " + overlay);
    }

    Unit launch(String name) {
        return type(name).spawn(blue, 16 * tilesize, 12 * tilesize);
    }

    void delivery(Unit u, Item item) {
        var stock = blue.core().items;
        int initial = stock.get(item), peak = 0, first = -1, full = -1;
        for (int i = 0; i < 5000 && stock.get(item) == initial; i++) {
            tick();
            if (u.stack.amount == 0) continue;
            check(u.item() == item, u.type + " picked " + u.item() + " instead of " + item);
            if (first < 0) first = i;
            peak = Math.max(peak, u.stack.amount);
            if (full < 0 && peak == u.itemCapacity()) full = i;
        }
        check(peak == u.itemCapacity() && stock.get(item) - initial == peak && u.stack.amount == 0,
            u.type + " delivery " + item + " peak=" + peak + " received=" + (stock.get(item) - initial));
        if (u.type == type("centaurea"))
            check(full - first == 29 * 20, "nonconstant T2 mining period " + (full - first));
        System.out.printf("PASS %s delivered %d %s, first to last item %d ticks%n",
            u.type, peak, item, full - first);
    }

    void plantago() {
        fresh();
        var u = launch("plantago");
        ticks(420);
        check(u.mineTile == null && !u.hasItem(), "mined without ore");
        deposit(120, 30, Blocks.oreTitanium);
        deposit(40, 30, Blocks.oreCopper);
        ticks(420);
        check(!u.canMine(Items.titanium) && u.canMine(Items.coal) && u.mineTile == null && !u.hasItem(),
            "T1 mined titanium or auto-selected copper");
        var core = blue.core();
        core.items.set(Items.coal, core.storageCapacity);
        deposit(120, 80, Blocks.oreCoal);
        ticks(480);
        check(!u.hasItem() && u.mineTile == null && core.items.get(Items.coal) == core.storageCapacity,
            "mined into a full core");
        core.items.remove(Items.coal, u.itemCapacity());
        delivery(u, Items.coal);
        check(core.items.get(Items.coal) == core.storageCapacity, "did not resume after freeing space");
        System.out.println("PASS T1 idle without coal, titanium locked, full-core pause and resume");
    }

    void centaurea() {
        fresh();
        deposit(18, 20, Blocks.oreCoal);
        deposit(120, 30, Blocks.oreTitanium);
        deposit(120, 100, Blocks.oreThorium);
        var u = launch("centaurea");
        check(!u.canMine(content.item("dp-doralia")), "T2 mined Doralia");
        blue.core().items.set(Items.titanium, 20);
        delivery(u, Items.thorium);
        delivery(u, Items.titanium);
        check(blue.core().items.get(Items.coal) == 0, "T2 auto-selected coal");
    }

    void crystalMiners() {
        for (String name : new String[]{"lilium", "nelumbo", "lycoris"}) {
            fresh();
            deposit(95, 30, Blocks.oreTitanium);
            deposit(95, 60, Blocks.oreThorium);
            deposit(110, 105, content.block("dp-ore-doralia"));
            var u = launch(name);
            check(!u.canMine(content.item("dp-crystal-thorium")) && !u.type.mineWalls, name + " mining ceiling");
            float x = u.x, y = u.y;
            ticks(360);
            // Hovering aircraft wobble slightly even with no movement order.
            check(u.command().currentCommand() == UnitCommand.moveCommand && u.within(x, y, tilesize) &&
                u.mineTile == null && !u.hasItem(), name + " did not wait, command=" + u.command().currentCommand()
                + " distance=" + u.dst(x, y) + " mine=" + u.mineTile + " stack=" + u.stack);
            u.command().command(UnitCommand.mineCommand);
            delivery(u, content.item("dp-doralia"));
            for (Item target : new Item[]{Items.titanium, Items.thorium}) {
                u.command().setStance(UnitStance.mineAuto);
                u.command().setStance(ItemUnitStance.getByItem(target));
                delivery(u, target);
            }
        }
    }

    void survival() {
        var assimilation = content.statusEffect("dp-assimtherizing");
        check(assimilation != null, "missing assimilation");
        float[] regen = {6f, 6f, 12f, 21f, 36f};
        for (int i = 0; i < line.length; i++) {
            fresh();
            var u = launch(line[i]);
            u.health -= 100;
            float before = u.health;
            ticks(60);
            check(Math.abs(u.health - before - regen[i]) < 0.05f, line[i] + " regen " + (u.health - before));
            for (var status : new StatusEffect[]{assimilation, StatusEffects.corroded}) {
                check(u.isImmune(status) == (i >= 2), line[i] + " immunity " + status);
                if (i >= 2) {
                    u.apply(status, 120);
                    tick();
                    check(!u.hasEffect(status), line[i] + " affected by " + status);
                }
            }
        }
        System.out.println("PASS regen 6/6/12/21/36 per second, T3-T5 assimilation and corrosion immunity");
    }
}

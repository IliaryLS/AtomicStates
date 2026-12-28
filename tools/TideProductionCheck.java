import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.func.Boolf;
import arc.util.Structs;
import java.util.ArrayList;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.abilities.UnitSpawnAbility;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import mindustry.world.consumers.*;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java and AssemblyDroneCheck.java against v160.8. */
public class TideProductionCheck extends AssemblyDroneCheck {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/tide-production/" + System.nanoTime()));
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
                var test = new TideProductionCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    record Feed(Building build, ConsumeLiquid fluid) {}
    final ArrayList<Feed> fluids = new ArrayList<>();
    final ArrayList<Building> machines = new ArrayList<>();

    static void supplyItems(Building b, ItemStack[] stacks) {
        for (var s : stacks) {
            check(b.acceptStack(s.item, s.amount, null) == s.amount, b.block + " rejected " + s);
            b.handleStack(s.item, s.amount, null);
        }
    }

    // One adjacent line for each playable hull and one feeding the carrier dock directly.
    // The game transports every hull. Only material and aircraft inputs are pre-supplied.
    Building line(int y, int last) {
        var blocks = new Block[]{Blocks.navalFactory, content.block("dp-spcific-reconstructor"),
            Blocks.additiveReconstructor, Blocks.multiplicativeReconstructor, Blocks.exponentialReconstructor,
            content.block("dp-unlimited-assembler")};
        int left = 20;
        Building b = null;
        for (int i = 0; i <= last; i++) {
            var block = blocks[i];
            int x = left + (block.size - 1) / 2;
            world.tile(x, y).setBlock(block, blue, 0);
            b = world.build(x, y);
            if (block.hasPower) world.tile(x, y + block.size / 2 + 1).setBlock(Blocks.powerSource, blue);
            if (b instanceof UnitFactoryBuild factory) {
                var plans = ((UnitFactory)block).plans;
                factory.currentPlan = plans.indexOf(p -> p.unit == UnitTypes.risso);
                supplyItems(b, plans.get(factory.currentPlan).requirements);
            } else if (block instanceof Reconstructor) {
                for (var c : block.consumers) {
                    if (c instanceof ConsumeItems items) supplyItems(b, items.items);
                    if (c instanceof ConsumeLiquid fluid) fluids.add(new Feed(b, fluid));
                }
            }
            machines.add(b);
            left += block.size;
        }
        for (int x = left; x < world.width(); x++)
            for (int dy = -11; dy <= 11; dy++) world.tile(x, y + dy).setFloor(Blocks.deepwater.asFloor());
        return b;
    }

    Unit production() {
        var hulls = new String[]{"wake", "flux", "momentum", "apex"};
        for (int i = 0; i < hulls.length; i++) line(20 + i * 28, i + 1);
        var dock = (UnitAssemblerBuild)line(132, 5);
        var plan = dock.plan();
        var apex = type("apex");
        var jet = type("equinox");
        check(plan.unit == type("frontier") && plan.time == 24000 && plan.requirements.size == 2
            && plan.requirements.contains(s -> s.item == apex && s.amount == 1)
            && plan.requirements.contains(s -> s.item == jet && s.amount == 24), "carrier recipe");
        check(plan.itemReq.length == 2 && plan.liquidReq.length == 1 && dock.block.consPower.usage == 48
            && Structs.contains(plan.itemReq, s -> s.item == content.item("dp-crystal-thorium") && s.amount == 1200)
            && Structs.contains(plan.itemReq, s -> s.item == Items.graphite && s.amount == 120)
            && plan.liquidReq[0].liquid == content.liquid("dp-liquid-doralian")
            && plan.liquidReq[0].amount == 0.4f, "carrier resource costs");
        check(!dock.acceptPayload(dock, new UnitPayload(UnitTypes.omura.create(blue))), "legacy Omura accepted");
        check(!dock.acceptPayload(dock, new UnitPayload(type("frontier-equinox").create(blue))), "onboard jet accepted");
        for (int t = 0; t < 13000 && dock.getPayloads().get(apex) == 0; t++) {
            for (var f : fluids) {
                var b = f.build;
                var c = f.fluid;
                if (b.liquids.get(c.liquid) < c.amount) {
                    check(b.acceptLiquid(b, c.liquid), b.block + " rejected " + c.liquid);
                    b.handleLiquid(b, c.liquid, c.amount);
                }
            }
            tick();
        }
        for (var name : hulls) {
            var hull = type(name);
            check(Groups.unit.count(u -> u.team == blue && u.type == hull && u.floorOn().isLiquid) == 1,
                "failed to launch " + name);
        }
        check(dock.getPayloads().get(apex) == 1, "missing direct delivery of Apex to dock");
        for (var b : machines) check(b.items.total() == 0, "unconsumed inputs at " + b);
        System.out.println("PASS naval factories, four independent launches and one Apex delivered to dock");

        crew(dock, type("unlimited-drone"));
        supplyItems(dock, plan.itemReq);
        for (int i = 0; i < 24; i++) {
            var cargo = new UnitPayload(jet.create(blue));
            cargo.unit.set(dock);
            check(dock.acceptPayload(dock, cargo), "rejected ordinary Equinox " + i);
            dock.handlePayload(dock, cargo);
            tick();
        }
        ticks(8);
        check(dock.getPayloads().contains(plan.requirements) && dock.progress == 0, "receipt or liquid gating");
        assemble(dock, (int)plan.time - 12);
        check(dock.progress > 0.99f && !Groups.unit.contains(u -> u.type == plan.unit), "assembly timing");
        assemble(dock, 24);
        var ship = Groups.unit.find(u -> u.type == plan.unit && u.team == blue);
        check(ship != null && ship.floorOn().isLiquid && dock.items.total() == 0
            && dock.getPayloads().get(apex) == 0 && dock.getPayloads().get(jet) == 0, "assembly or consumption");
        System.out.println("PASS full Frontier assembly, 1 Apex and 24 ordinary Equinox consumed");
        return ship;
    }

    void operations(Unit ship) {
        ship.controller(new NoAI());
        ship.rotation = 0;
        var ally = UnitTypes.risso.spawn(blue, ship.x + 80, ship.y);
        ally.controller(new NoAI());
        ally.damage(100);
        check(ally.damaged(), "invalid ship repair setup");
        ticks(150);
        check(ally.health == ally.maxHealth, "ship repairs " + ally.health);
        var tile = world.tile(ship.tileX() + 12, ship.tileY() + 5);
        tile.setFloor(Blocks.stone.asFloor());
        tile.setBlock(Blocks.copperWall, blue);
        var wall = tile.build;
        wall.damage(40);
        check(wall.damaged(), "invalid building repair setup");
        ticks(180);
        check(wall.health == wall.maxHealth, "building repairs " + wall.health);

        ship.aim(ship.x + 320, ship.y);
        ship.controlWeapons(true, true);
        ticks(125);
        ship.controlWeapons(false, false);
        check(ship.mounts[0].totalShots == 1 && Groups.unit.contains(u -> u.team == blue && u.type == type("frontier-saiun")),
            "no catapult launch");
        var jet = type("frontier-equinox");
        var spawn = (UnitSpawnAbility)Structs.find(ship.abilities, a -> a instanceof UnitSpawnAbility s && s.unit == jet);
        check(spawn != null && spawn.spawnTime == (ship.type.health == 16000 ? 960 : 600), "interceptor profile");
        int period = (int)Math.ceil(spawn.spawnTime / state.rules.unitBuildSpeed(blue));
        // The carrier was already active during assembly cleanup, repairs and catapult checks.
        // Time one complete interval from the first observed spawn.
        Boolf<Unit> interceptors = u -> u.team == blue && u.type == jet;
        check(!Groups.unit.contains(interceptors), "premature carrier interceptor");
        for (int i = 0; i < period && !Groups.unit.contains(interceptors); i++) tick();
        check(Groups.unit.count(interceptors) == 1, "missing or duplicate first carrier interceptor");
        ticks(period - 1);
        check(Groups.unit.count(interceptors) == 1, "premature second carrier interceptor");
        tick();
        check(Groups.unit.count(interceptors) == 2, "missing or duplicate second carrier interceptor");
        System.out.printf("PASS repairs, Saiun catapult and carrier Equinox every %d ticks%n", period);
    }

    void detonation() {
        // Isolate blast witnesses from the surface fleet and the catapult's live ordnance.
        arena();
        for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
        var ship = type("frontier").spawn(blue, 80 * tilesize, 80 * tilesize);
        ship.kill();
        var wreck = Groups.unit.find(u -> u.type == type("frontier-wreck"));
        check(wreck != null && wreck.team == blue && wreck.within(ship, 1), "missing Frontier wreck");
        var near = UnitTypes.omura.spawn(red, ship.x + 120, ship.y);
        var far = UnitTypes.omura.spawn(red, ship.x + 320, ship.y);
        near.controller(new NoAI());
        far.controller(new NoAI());
        ticks(60);
        check(wreck.isAdded() && near.health == near.maxHealth, "premature wreck detonation");
        int t = 60;
        while (wreck.isAdded() && t < 660) {
            tick();
            t++;
        }
        ticks(5);
        check(!wreck.isAdded() && near.health < near.maxHealth && far.health == far.maxHealth,
            "wreck blast: added=" + wreck.isAdded() + " warmup=" + wreck.mounts[0].warmup + " shots="
            + wreck.mounts[0].totalShots + " near=" + near.health + "/" + near.maxHealth + " far=" + far.health
            + "/" + far.maxHealth + " dists=" + near.dst(wreck) + "/" + far.dst(wreck));
        System.out.printf("PASS wreck detonation after %d ticks, damage at 15/40 tiles %.1f/%.1f%n",
            t, near.maxHealth - near.health, far.maxHealth - far.health);
    }

    void legacyHull() {
        // Simulate an Omura already loaded at the time the plan changes. SaveIO reloads the
        // embedded, unmodified definitions from disk, restoring the actual Apex recipe.
        arena();
        world.tile(10, 10).setBlock(Blocks.coreShard, blue);
        for (int y = 34; y < 57; y++)
            for (int x = 36; x < 60; x++) world.tile(x, y).setFloor(Blocks.deepwater.asFloor());
        var dock = place((UnitAssembler)content.block("dp-unlimited-assembler"), 30, 45);
        var hull = dock.plan().requirements.find(s -> s.item == type("apex"));
        hull.item = UnitTypes.omura;
        ticks(1400);
        supply(dock);
        assemble(dock, 120);
        float progress = dock.progress;
        check(progress > 0 && dock.getPayloads().get(UnitTypes.omura) == 1, "legacy setup");
        var save = Core.settings.getDataDirectory().child("hull-change.msav");
        SaveIO.write(save);
        SaveIO.load(save);
        dock = (UnitAssemblerBuild)world.build(30, 45);
        ticks(15);
        assemble(dock, 20);
        var apex = new UnitPayload(type("apex").create(blue));
        apex.unit.set(dock);
        int oldHulls = dock.getPayloads().get(UnitTypes.omura);
        check(dock.progress == progress && dock.getPayloads().get(type("equinox")) == 24 &&
            dock.acceptPayload(dock, apex), "missing Apex must pause progress and keep the aircraft");
        dock.handlePayload(dock, apex);
        ticks(5);
        assemble(dock, 24000);
        check(dock.getPayloads().get(UnitTypes.omura) == 0 && Groups.unit.count(u -> u.type == type("frontier")) == 1,
            "failed to complete the new recipe");
        System.out.println("PASS legacy recipe, Omura count at reload=" + oldHulls +
            ", kept progress and 24 jets, supplied Apex to complete, no Omura in dock");
    }

    @Override void runChecks() {
        loadDefinitions();
        arena();
        world.tile(10, 10).setBlock(Blocks.coreShard, blue);
        operations(production());
        detonation();
        legacyHull();
    }
}

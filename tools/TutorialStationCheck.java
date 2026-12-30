import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.input.InputHandler;
import mindustry.io.MapIO;
import mindustry.type.Item;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import static mindustry.Vars.*;

/** Load the shipping map with a clean cache. All repairs are made in memory. */
public class TutorialStationCheck implements ApplicationListener {
    static Fi file, home;

    public static void main(String[] args) {
        check(args.length == 2, "Expected map.msav and new test directory");
        file = new Fi(args[0]);
        home = new Fi(args[1]);
        check(!home.exists(), "Use a new test directory");
        System.setProperty("mindustry.data.dir", home.absolutePath());
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new TutorialStationCheck(), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static void ticks(int count) {
        for (int i = 0; i < count; i++) {
            // Logic.update derives @tick from graphics time even with a fixed Time.delta.
            // Direct headless updates have no render loop to advance that clock.
            double next = state.tick + 1;
            logic.update();
            state.tick = next;
        }
    }

    static void supply(int x, int y, String item) {
        var source = (ItemSourceBuild)world.build(x, y);
        check(source.outputItem == null, "source already running");
        source.outputItem = content.item(item);
        check(source.outputItem != null, item);
    }

    static float steam(int x) {
        return world.build(x, 177).liquids.get(content.liquid("dp-steam-water"));
    }

    static void repair(int x, int y, String block, int direction) {
        var b = content.block(block);
        check(mindustry.world.Build.validPlace(b, Team.sharded, x, y, direction), "placement " + block);
        world.tile(x, y).setBlock(b, Team.sharded, direction);
    }

    static void checkTerrain() {
        check(world.width() == 512 && world.height() == 384, "dimensions");
        check(world.build(253, 95).block == content.block("dp-AtomicStates"), "emblem");
        for (int[] pos : new int[][]{{248, 92}, {238, 94}}) {
            check(Team.sharded.cores().contains(c -> c == world.build(pos[0], pos[1]) && c.block == Blocks.coreShard), "landing core");
        }
        for (int x = 109; x <= 132; x++) {
            for (int y = 0; y < 115; y++) {
                var t = world.tile(x, y);
                check(t.floor() == Blocks.deepwater && t.block() == Blocks.air, "ship lane " + t);
            }
        }
        check(world.tile(120, 119).block() == content.block("dp-unlimited-assembler")
            && world.build(120, 119).rotation == 3, "southbound shipyard");
        for (int x : new int[]{378, 414}) {
            check(world.tile(x, 115).block() == Blocks.switchBlock && !world.build(x, 115).enabled,
                "isolation chamber must be idle");
        }
        // Older drafts reserved the entire plot. The playable map has elective labs on both sides.
        boolean electives = world.tile(117, 276).block() == content.block("dp-warp-gate");
        if (electives) {
            check(world.tile(156, 276).block() == content.block("dp-warp-gate")
                && world.tile(160, 253).block() == content.block("dp-paradox-reactor")
                && world.tile(114, 254).block() == content.block("dp-spc-thorium-reactor")
                && world.tile(114, 245).block() == content.block("dp-spcific-reconstructor"), "elective labs");
            check(world.tile(137, 276).block() == Blocks.message, "gate sign");
        }
        int[][] areas = {
            {102, 239, 72, 48}, {323, 112, 12, 12},
            {245, 173, 2, 2}, {248, 176, 1, 1},
            {247, 161, 3, 3}, {247, 94, 3, 67}
        };
        for (var r : areas) {
            for (int x = r[0]; x < r[0] + r[2]; x++) {
                for (int y = r[1]; y < r[1] + r[3]; y++) {
                    var t = world.tile(x, y);
                    if (electives && r[0] == 102 && ((x >= 108 && x <= 121 && y >= 245 && y <= 280)
                        || (x >= 154 && x <= 166 && y >= 246 && y <= 280) || (x == 137 && y == 276))) continue;
                    check(t.block() == Blocks.air && t.floor().placeableOn && !t.floor().isLiquid && t.overlay() == Blocks.air, "occupied " + t);
                }
            }
        }
    }

    // Only the tutorial reserves the western spawn. Allow the bridge to own
    // the temporary speed modifier instead of installing a permanent one.
    static String tutorialMcv() {
        return new Fi("scripts/mcv-core-wp.mlog").readString("UTF-8").replace("\r", "")
            .replace("set max.team 6", "set max.team 1")
            .replace("pack_type_ok:\n", "pack_type_ok:\ngetblock building home 238 94\njump next_player equal core home\n")
            .replace("setprop @speed MCV MCV.speed", "# The tutorial bridge handles speed.")
            .replace("jump deploy_prompt equal fire.enable 0", "# Long presses on the HUD must not deploy here.")
            .replace("frame_end:\n", "frame_end:\n" +
                new Fi("scripts/tutorial-mcv-recovery.mlog").readString("UTF-8").replace("\r", "") + "\n");
    }

    static boolean onlyLogisticsMarkers() {
        int offset = Team.sharded.id * 256;
        return state.markers.size() == 2 && state.markers.has(9100 + offset) && state.markers.has(9196 + offset);
    }

    static void checkScript(int x, int y, String path) {
        var processor = (LogicBuild)world.build(x, y);
        var script = new Fi("scripts/" + path + ".mlog").readString("UTF-8").replace("\r", "").strip();
        var code = processor.code.replace("\r", "").strip();
        if (path.equals("tutorial-supply-wp")) {
            // The exporter inserts the elective rooms' generated refill instructions here.
            var parts = script.split("# ELECTIVE_SUPPLY");
            check(parts.length == 2 && code.startsWith(parts[0]) && code.endsWith(parts[1].stripLeading())
                && !code.contains("# ELECTIVE_SUPPLY"), "embedded supply template");
        } else {
            check(code.equals(script), "embedded " + path);
        }
        check(processor.executor.initialized(), "not initialized " + path);
        for (var op : processor.executor.instructions) {
            check(!(op instanceof mindustry.logic.LExecutor.NoopI), "unrecognized instruction in " + path);
        }
    }

    static void checkColdFeed(HeatProducerBuild machine, int amount) {
        check(machine.items.get(Items.thorium) == amount && machine.heat == 0, "premature start at " + amount);
        check(!world.build(247, 168).enabled, "thorium gate open at " + amount);
        for (int y = 168; y <= 172; y++) {
            var belt = world.build(248, y);
            check(belt.block == Blocks.titaniumConveyor && belt.rotation == 1 && belt.items.total() == 0,
                "cold thorium belt at " + y);
        }
    }

    static void testFirstLoad(HeatProducerBuild machine) {
        var box = world.build(245, 168);
        var gate = world.build(247, 168);
        check(box.block == Blocks.container && box.items.get(Items.thorium) == 96, "starter box");
        check(gate.block == Blocks.unloader && gate.config() == Items.thorium, "thorium filter");
        checkColdFeed(machine, 0);
        var operator = pilot(247, 171);
        InputHandler.requestItem(operator, box, Items.thorium, 23);
        InputHandler.transferInventory(operator, machine);
        checkColdFeed(machine, 23);

        // The separate MCV test covers deploying by hand. Exercise all six real
        // lanes long enough to require more than one full load of each item.
        Item[][] cargo = {{Items.graphite, Items.metaglass, Items.copper},
                          {Items.titanium, Items.surgeAlloy, Items.lead}};
        var before = Team.sharded.core().items.copy();
        check(!before.has(Items.metaglass), "delivery before docking");
        world.tile(248, 162).setBlock(Blocks.coreShard, Team.sharded);
        var dock = world.build(248, 162);
        check(dock.items == world.build(238, 94).items, "dock must share core inventory");
        for (int tick = 0; tick < 1080; tick++) {
            ticks(1);
            checkColdFeed(machine, 23);
            for (int side = 0; side < 2; side++) {
                int sign = side == 0 ? -1 : 1;
                var vault = world.build(248 + 5 * sign, 162);
                check(vault.block == Blocks.vault && vault.items != dock.items, "linked supply vault");
                for (int row = 0; row < 3; row++) {
                    var item = cargo[side][row];
                    var outlet = world.build(248 + 3 * sign, 161 + row);
                    var belt = world.build(248 + 2 * sign, 161 + row);
                    check(outlet.block == Blocks.unloader && outlet.config() == item, "dock filter " + item);
                    check(belt.block == Blocks.titaniumConveyor && belt.items.total() == belt.items.get(item),
                        "mixed dock lane " + item);
                    check(vault.items.get(item) <= 160, "vault overfilled " + item);
                }
            }
        }
        for (var bank : cargo) for (var item : bank) {
            check(dock.items.get(item) - before.get(item) > 160, "dock did not replenish " + item);
        }
        check(box.items.get(Items.thorium) == 73, "unexpected withdrawal before first load");
        InputHandler.requestItem(operator, box, Items.thorium, 1);
        InputHandler.transferInventory(operator, machine);
        check(machine.items.get(Items.thorium) == 24 && box.items.get(Items.thorium) == 72, "24th thorium");
        operator.unit().remove();
        operator.remove();
        System.out.println("PASS six isolated dock lanes, cold at 0 and 23, pilot loaded 24 thorium");
    }

    static void testSigns() {
        var unit = UnitTypes.alpha.create(Team.sharded);
        var client = logicVars.get("@clientUnit", true);
        var signs = world.build(219, 171);
        int[][] junctions = {{219,174}, {277,174}, {126,158}, {352,132}, {325,201}, {248,128}};
        String[] text = {"辐照台", "纠缠物流", "机库船坞", "隔离岛", "试射岬"};
        unit.add();
        client.setconst(unit);
        for (int i = 0; i < junctions.length; i++) {
            unit.set(junctions[i][0] * tilesize, junctions[i][1] * tilesize);
            for (int tick = 0; tick < 20; tick++) signs.updateTile();
            var marker = (mindustry.game.MapObjectives.TextMarker)state.markers.get(12500000);
            if (i == text.length) check(marker == null, "direction sign leaked to bridge");
            else check(marker != null && marker.text.contains(text[i]), "direction sign " + i);
        }
        client.setconst(null);
        unit.remove();
        System.out.println("PASS five junctions and bridge clearance");
    }

    static void checkJointRelease() {
        // Historical maintenance maps are still used to reproduce the earlier layout.
        if (content.unit("dp-unlimited-drone") == null) {
            check(state.data.getAllAssets().size == 721, "legacy tutorial assets");
            return;
        }
        if (content.block("dp-entangle-conveyor") == null) {
            check(state.data.getAllAssets().size == 776, "joint tutorial assets");
        } else {
            check(state.data.getContent().size >= 133 && world.build(350, 276) != null
                && world.build(350, 276).block == content.block("dp-canticle")
                && world.build(350, 276).block.size == 8, "V3.2 tutorial contents");
            for (var part : state.data.getContent()) {
                check(!part.errored && part.content != null && !part.content.hasErrored(), "invalid " + part.path);
            }
        }
        var heat = (mindustry.world.blocks.production.HeatCrafter)world.tile(133, 188).block();
        var release = (mindustry.world.blocks.heat.HeatProducer)world.tile(141, 188).block();
        check(heat.heatRequirement == 10 && heat.maxEfficiency == 40 && heat.outputLiquid.amount == .5f,
            "10 heat rating and 400 cap");
        check(release.heatOutput == 400 && release.requirements.length == 4, "releaser");
        var cost = java.util.Map.of(Items.metaglass, 75, Items.titanium, 60, Items.phaseFabric, 35,
            content.item("dp-myriad-alloy"), 13);
        for (var stack : release.requirements) check(cost.getOrDefault(stack.item, -1) == stack.amount, "releaser cost");
        var bulbil = content.unit("dp-bulbil");
        var lycoris = content.unit("dp-lycoris");
        check(bulbil != null && lycoris != null && lycoris.abilities.count(a ->
            a instanceof mindustry.entities.abilities.UnitSpawnAbility spawn
                && spawn.unit == bulbil && spawn.spawnTime == 1800) == 1, "native Bulbil deployment");
        check(world.tile(263, 90).block() == Blocks.air, "obsolete Plantago logistics processor");
        String[] markers = {"L_seed_next_u equal seed.x 373", "@status-dp-lilium-dwell"};
        for (int i=0; i<markers.length; i++) {
            var proc = (LogicBuild)world.build(261 + i, 90);
            check(proc != null && proc.enabled && proc.links.isEmpty() && proc.code.contains(markers[i])
                && proc.executor.initialized(), "miner program " + i);
            for (var op : proc.executor.instructions) {
                check(!(op instanceof mindustry.logic.LExecutor.NoopI), "invalid miner instruction " + i);
            }
        }
        System.out.println("PASS heat rating, releaser cost, two miner programs and native Bulbil deployment");
    }

    static void test() {
        checkJointRelease();
        checkScript(261, 89, "tutorial-supply-wp");
        checkScript(143, 185, "tutorial-heat-materials");
        checkScript(303, 118, "entangle-logistics-wp");
        checkScript(306, 118, "entangle-operator-wp");
        checkScript(128, 119, "tutorial-harbor-wp");
        checkScript(344, 272, "tutorial-range-wp");
        checkScript(387, 100, "tutorial-isolation-wp");
        checkScript(423, 100, "tutorial-isolation-wp");
        checkScript(219, 171, "tutorial-signs-wp");
        ticks(3); // resolve named links after loading the map
        var cargo = (LogicBuild)world.build(303, 118);
        var operator = (LogicBuild)world.build(306, 118);
        check(cargo.team == Team.sharded && cargo.enabled && cargo.links.size == 2
            && operator.team == cargo.team && operator.enabled && operator.links.isEmpty(), "B controllers");
        for (int i = 1; i <= 2; i++) {
            var cell = world.build(303 + i, 118);
            check(cell != null && cell.block == Blocks.worldCell && cell.team == cargo.team
                && cargo.optionalLink("cell" + i) == cell, "B cell" + i);
        }
        var hud = (LogicBuild)world.build(262, 88);
        var displayCode = new Fi("scripts/mcv-display-wp.mlog").readString("UTF-8")
            .replace("set max.team 6", "set max.team 1").replace("set near.only 0", "set near.only 1");
        check(hud != null && hud.links.isEmpty() && hud.enabled && hud.executor.initialized()
            && hud.code.replace("\r", "").strip().equals(displayCode.replace("\r", "").strip()),
            "MCV tutorial display");
        var mcv = (LogicBuild)world.build(262, 87);
        check(mcv.links.size == 1 && mcv.optionalLink("cell1") == world.build(263, 87)
            && world.tile(263, 87).block() == Blocks.worldCell && world.tile(264, 87).block() == Blocks.air,
            "MCV storage or staging tile");
        var processor = (LogicBuild)world.build(263, 89);
        check(processor.links.size == 1 && processor.validLink(world.build(253, 95)), "logo link");
        var panel = (LogicBuild)world.build(254, 160);
        var labs = (LogicBuild)world.build(205, 194);
        var north = (LogicBuild)world.build(260, 238);
        var story = (LogicBuild)world.build(262, 89);
        check(story != null && story.links.isEmpty(), "local story needs no links");
        check(processor.code.contains("sage   Gemini4-Neon"), "art credit");
        for (var name : new String[]{"Yumu", "Yumu-working", "Yumu-gracias", "Yumu-blinking", "Yumu-confused"}) {
            check(content.block("dp-" + name) != null, "portrait " + name);
        }
        for (var block : new LogicBuild[]{processor, panel, labs, north, story, mcv}) {
            String id = block == processor ? "title" : block == panel ? "station" : block == labs ? "labs" :
                block == north ? "north" : block == mcv ? "mcv" : "story";
            String source = block == mcv ? tutorialMcv() : new Fi("scripts/tutorial-" + id + "-wp.mlog").readString("UTF-8");
            check(source.replace("\r", "").strip().equals(block.code.replace("\r", "").strip()), "source mismatch " + id);
            check(block.executor.initialized(), "processor not initialized");
            for (var instruction : block.executor.instructions) {
                check(!(instruction instanceof mindustry.logic.LExecutor.NoopI), "invalid instruction");
            }
        }
        var c = (HeatProducerBuild)world.build(248, 174);
        var e = (HeatCrafterBuild)world.build(250, 173);
        var n = (HeatCrafterBuild)world.build(248, 177);
        check(world.tile(248, 176).block() == Blocks.air, "north gap");
        ticks(600);
        System.out.printf("cold heat %.2f water %.2f power %.2f markers %d%n", c.heat, c.liquids.get(Liquids.water), c.power.status, state.markers.size());
        check(c.heat == 0 && n.heat == 0 && e.heat == 0 && state.markers.size()==0, "cold or marker outside map");
        check(state.rules.limitMapArea && !world.build(319,131).allowUpdate(), "locked labs at spawn");
        testFirstLoad(c);
        ticks(1350);
        System.out.printf("heat %.2f east %.2f thorium %d water %.2f power %.2f%n", c.heat, e.heat, c.items.get(Items.thorium), c.liquids.get(Liquids.water), c.power.status);
        check(c.heat > 14.9f, "start");
        check(!state.rules.limitMapArea && onlyLogisticsMarkers(), "heating opens the island");
        check(world.build(247, 168).enabled && c.items.get(Items.thorium) == 48, "automatic thorium feed");
        check(world.build(245, 168).items.get(Items.thorium) > 72, "thorium box not replenished");
        repair(245, 173, "dp-heat-exchanger", 0);
        var w = (HeatCrafterBuild)world.build(245, 173);
        supply(250, 171, "dp-doralia");
        supply(251, 171, "dp-einsteinium");
        ticks(900);
        float melt = world.build(254, 173).liquids.get(content.liquid("dp-liquid-doralian"));
        System.out.printf("open west %.2f east %.2f north %.2f steam %.2f/%.2f melt %.2f%n", w.heat, e.heat, n.heat, steam(243), steam(251), melt);
        check(Math.abs(w.heat - 10) < 0.01f && Math.abs(e.heat - 10) < 0.01f, "contact");
        check(steam(243) > 0 && melt > 0 && steam(251) == 0 && n.heat == 0, "two branches");
        repair(248, 176, "dp-phonon-transmitter", 1);
        ticks(900);
        System.out.printf("north %.2f steam %.2f%n", n.heat, steam(251));
        check(Math.abs(n.heat - 5) < 0.01f && steam(251) > 0, "north");
        world.build(248, 176).rotation = 3;
        ticks(400);
        float stopped = steam(251);
        ticks(200);
        System.out.printf("reversed %.2f steam %.2f/%.2f%n", n.heat, stopped, steam(251));
        check(n.heat == 0 && Math.abs(steam(251) - stopped) < 0.01f, "reverse");
        world.build(248, 176).rotation = 1;
        ticks(2100);
        var output = world.build(249, 168).items;
        int recovered = output.get(content.item("dp-crystal-thorium"));
        System.out.printf("restored %.2f steam %.2f product %d total %d%n", n.heat, steam(251), recovered, output.total());
        check(n.heat > 4.9f && steam(251) > stopped && recovered == 8 && output.total() == recovered, "recovery");
        check(c.items.get(Items.thorium) == 48, "no refill after first batch");
    }

    static void testLabs() {
        var crystals = content.item("dp-doralia");
        var es = content.item("dp-einsteinium");
        var steam = content.liquid("dp-steam-water");
        var beam = world.build(191, 201);
        var target = world.tile(195, 201);
        var box = world.build(191, 204).items;
        var north = world.build(306, 204).items;
        var south = world.build(306, 196).items;
        check(beam.rotation == 0 && beam.liquids.get(steam) > 0, "steam supply");
        for (int x = 192; x <= 195; x++) check(world.tile(x, 201).block() == Blocks.air, "beam path");
        check(box.total() == 0 && north.total() == 0 && south.total() == 0, "inactive labs");
        check(world.build(188, 197).config() == null, "optional booster");
        repair(195, 201, "surge-wall", 0);
        supply(293, 196, "dp-crystal-thorium");
        supply(295, 196, "lead");
        int firstCrystal = 0, firstBatch = 0;
        for (int tick = 1; tick <= 1700; tick++) {
            ticks(1);
            if (firstCrystal == 0 && box.get(crystals) > 0) firstCrystal = tick;
            if (firstBatch == 0 && north.get(es) == 1 && south.get(Items.titanium) == 3) firstBatch = tick;
        }
        System.out.printf("labs first batch=%d first crystal=%d, inventory %d/%d/%d%n",
            firstBatch, firstCrystal, box.get(crystals), north.get(es), south.get(Items.titanium));
        check(firstBatch > 300 && firstBatch < 600 && firstCrystal > 1300 && firstCrystal < 1450, "first deliveries");
        check(target.block() == Blocks.surgeWall && target.build.health == target.build.maxHealth, "target integrity");
        check(world.build(293, 205).liquids.get(steam) > 0, "steam recovery");
        target.remove();
        ticks(1500);
        check(box.get(crystals) == 1, "beam stops after removing target");
        repair(195, 201, "surge-wall", 0);
        ((mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)world.build(188, 197)).source =
            content.liquid("dp-liquid-doralian");
        ticks(670);
        check(box.get(crystals) > 2, "booster");
        check(north.get(es) >= 10 && north.get(es) == north.total(), "north output");
        check(south.get(Items.titanium) >= 30 && south.get(Items.titanium) == south.total(), "south output");
        check(south.total() == 3 * north.total(), "batch ratio at conveyor idle");
        System.out.printf("boosted crystals=%d separated outputs=%d/%d%n", box.total(), north.total(), south.total());
    }

    static void testNorth() {
        var drill = world.build(190, 244);
        var furnace = world.build(240, 244);
        var steam = content.liquid("dp-steam-water");
        var melt = content.liquid("dp-liquid-doralian");
        var alloy = content.item("dp-myriad-alloy");
        var wellBuffer = world.build(202, 244);
        var intake = world.build(232, 245);
        var main = world.build(240, 252).items;
        var side = world.build(257, 249).items;
        var spares = world.build(257, 238).items;
        var standby = (mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)world.build(232, 241);
        var right = (mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)world.build(249, 244);
        check(world.tile(190, 241).block() == Blocks.air, "missing steam pipe");
        check(drill.block == content.block("dp-mantle-drill") && drill.power.status > 0.99f, "well power");
        check(furnace.block == content.block("dp-phase-quench-smelter") && furnace.power.status > 0.99f, "furnace power");
        check(world.build(189, 238).liquids.get(steam) > 0, "well inlet");
        check(standby.source == null && right.source == null, "independent inlets");
        check(world.build(253, 238).config() == null && spares.total() == 0, "spares idle");
        check(world.build(240, 250).config() == alloy, "sorter");
        check(drill.efficiency == 0 && main.total() + side.total() == 0, "north idle");
        right.source = melt;
        supply(240, 236, "surge-alloy");
        ticks(300);
        check(furnace.liquids.get(melt) > 0 && furnace.items.get(Items.surgeAlloy) > 0, "two supplies");
        check(furnace.liquids.get(Liquids.slag) == 0 && furnace.efficiency == 0, "waiting for slag");
        repair(190, 241, "pulse-conduit", 1);
        int arrival = 0, sample = 0;
        for (int i = 1; i <= 1800; i++) {
            ticks(1);
            if (arrival == 0 && furnace.liquids.get(Liquids.slag) > 0) arrival = i;
            if (sample == 0 && main.total() + side.total() > 0) sample = i;
        }
        check(drill.efficiency > 0.99f && drill.liquids.get(steam) > 0, "steam-powered drilling");
        check(wellBuffer.liquids.get(Liquids.slag) > 0 && intake.liquids.get(Liquids.slag) > 0, "slag route");
        check(arrival > 0 && sample > arrival && sample < 600 && main.total() + side.total() > 45, "quench batch");
        // Any of the thirteen outcomes is valid, including consecutive by-products.
        check(main.total() == main.get(alloy) && side.get(alloy) == 0 && spares.total() == 0, "sample isolation");
        System.out.printf("north slag=%d first sample=%d at 1800 ticks alloy=%d side=%d%n",
            arrival, sample, main.total(), side.total());
        world.tile(190, 241).remove();
        ticks(1400);
        check(drill.efficiency == 0 && furnace.efficiency == 0, "drained after disconnection");
        int before = main.total() + side.total();
        standby.source = Liquids.slag;
        supply(253, 238, "dp-myriad-alloy");
        ticks(600);
        check(drill.efficiency == 0 && furnace.efficiency > 0, "independent furnace");
        check(main.total() + side.total() > before && spares.get(alloy) > 0, "separate spare delivery");
        check(main.total() == main.get(alloy) && side.get(alloy) == 0, "no foreign samples");
        System.out.printf("standalone furnace delivered %d samples, spare box %d%n",
            main.total() + side.total() - before, spares.get(alloy));

        int capacity = world.build(257, 249).block.itemCapacity;
        for (var result : ((mindustry.world.blocks.production.Separator)furnace.block).results) {
            if (result.item != alloy) side.set(result.item, capacity);
        }
        int full = side.total();
        boolean spilled = false;
        for (int i = 0; i < 900; i++) {
            ticks(1);
            if (world.build(254, 251).items.total() > 0) spilled = true;
        }
        check(spilled && side.total() == full && furnace.efficiency > 0, "overflow at full capacity");
        side.clear();
        ticks(400);
        check(side.total() > 0 && side.get(alloy) == 0, "recover after emptying by-product box");
    }

    static mindustry.gen.Player pilot(float x, float y) {
        var p = mindustry.gen.Player.create();
        p.team(Team.sharded);
        p.unit(UnitTypes.alpha.spawn(Team.sharded, x * 8, y * 8));
        p.set(p.unit());
        p.add();
        return p;
    }

    static void movePilot(mindustry.gen.Player p, float x, float y) {
        p.unit().set(x * 8, y * 8);
        p.set(p.unit());
        p.unit().snapInterpolation();
    }

    static void testBridge() {
        var first = pilot(248, 103);
        var second = pilot(249, 104);
        var returning = pilot(247, 104);
        var west = pilot(245, 103);
        var east = pilot(251, 103);
        var boosted = pilot(248, 103);
        var custom = pilot(249, 104);
        boosted.unit().apply(StatusEffects.fast, 180f);
        custom.unit().statusSpeed(19f);
        var ai = UnitTypes.alpha.spawn(Team.sharded, 246 * 8, 104 * 8);
        var previous = second.unit();
        for (int i = 0; i < 24; i++) {
            for (var p : new mindustry.gen.Player[]{first, second, west, east, boosted, custom}) p.unit().vel.set(0, 0.75f);
            returning.unit().vel.set(0, -0.75f);
            ai.vel.set(0, 0.75f);
            ticks(1);
        }
        float capped = 4f / (UnitTypes.alpha.speed * 60 / 8);
        check(Math.abs(first.unit().speedMultiplier - capped) < 0.001f &&
              Math.abs(previous.speedMultiplier - capped) < 0.001f, "4 tiles per second");
        check(!first.unit().hasEffect(StatusEffects.slow), "no slow effect");
        check(returning.unit().speedMultiplier == 1f && west.unit().speedMultiplier == 1f &&
              east.unit().speedMultiplier == 1f, "south and sea bypass");
        check(boosted.unit().hasEffect(StatusEffects.fast) && !boosted.unit().hasEffect(StatusEffects.dynamic), "preserve boost");
        check(Math.abs(custom.unit().speedMultiplier - 19f / (UnitTypes.alpha.speed * 60 / 8)) < 0.001f, "preserve custom speed");
        check(ai.speedMultiplier == 1f && onlyLogisticsMarkers(), "no AI slowdown or extra host markers");
        movePilot(first, 248, 158);
        movePilot(west, 248, 144);
        movePilot(east, 248, 126);
        second.unit(ai);
        movePilot(second, 255, 131);
        for (int i = 0; i < 14; i++) {
            west.unit().vel.set(0, 0.75f);
            east.unit().vel.set(0, 0.75f);
            ticks(1);
        }
        check(!first.unit().hasEffect(StatusEffects.dynamic) && !previous.hasEffect(StatusEffects.dynamic), "exit and transfer");
        check(first.unit().speedMultiplier == 1f && previous.speedMultiplier == 1f, "restore original speed");
        check(second.unit().speedMultiplier == 1f, "replacement outside");
        check(west.unit().speedMultiplier == 1f && east.unit().speedMultiplier == 1f, "no mid-bridge start");
        for (int direction : new int[]{-1, 0, 1}) {
            movePilot(first, 248, 103);
            for (int i = 0; i < 12; i++) {
                first.unit().vel.set(0, 0.75f);
                ticks(1);
            }
            check(Math.abs(first.unit().speedMultiplier - capped) < 0.001f, "northbound again");
            movePilot(first, 248 + direction * 4, 126);
            for (int i = 0; i < 14; i++) {
                first.unit().vel.set(0, direction == 0 ? -0.75f : 0.75f);
                ticks(1);
            }
            check(first.unit().speedMultiplier == 1f, "reverse or leave by sea");
        }
        System.out.println("Bridge PASS: 7 simulated players, 1 AI, both sea lanes, reversal, transfer, pre-existing modifiers");
    }

    public void init() {
        try {
            Core.settings.setDataDirectory(home);
            headless = true;
            loadLocales = false;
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
            logic.reset();
            var map = MapIO.createMap(file, true);
            world.loadMap(map, map.rules());
            state.rules = map.rules();
            check(!world.isInvalidMap() && Team.sharded.cores().size == 2, "invalid world");
            check(state.data.getMissingAssets().isEmpty(), "missing assets");
            System.out.println(map.name() + " " + world.width() + "x" + world.height() + " assets=" + state.data.getAllAssets().size + " sandbox=" + state.rules.infiniteResources);
            state.set(GameState.State.playing);
            Time.setDeltaProvider(() -> 1f);
            Time.delta = 1;
            check(!state.rules.isInfiniteResources(Team.sharded) && !state.rules.waves && !state.rules.canGameOver, "tutorial rules");
            check(!map.applyRules(mindustry.game.Gamemode.sandbox).isInfiniteResources(Team.sharded), "sandbox override");
            checkTerrain();
            test();
            testLabs();
            testNorth();
            testBridge();
            testSigns();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

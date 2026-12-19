import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.math.geom.Geometry;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.Time;
import java.util.HashMap;
import java.util.Locale;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.game.Schematics;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.input.InputHandler;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.type.Liquid;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;

import static mindustry.Vars.*;

/** Compare the P1 copper pipes with the current water/steam junction in the v160.8 client. */
public class HeatRecoveryCheck extends ClientLauncher {
    static final String reverse = "dp-inverted-copper-conduit", junction = "dp-copper-junction";
    static String[] paths;
    static Fi out;
    static Liquid steam;

    public static void main(String[] args) {
        if (args.length != 4) throw new IllegalArgumentException("outDir p1.zip main.zip candidate.zip");
        paths = new String[]{args[1], args[2], args[3]};
        out = new Fi(args[0]);
        out.mkdirs();
        System.setProperty("mindustry.data.dir", out.child("home").absolutePath());
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new HeatRecoveryCheck(), config);
    }

    static void near(double actual, double expected, String label) {
        P1Gameplay.check(Math.abs(actual - expected) < .002, label + " expected " + expected + ", got " + actual);
    }

    static void step(Building b) {
        b.updateConsumption();
        b.updateTile();
    }

    // A full, stationary liquid router models a blocked side. Only empty receivers are drained.
    static void sideReturns(int mask, boolean saturated) {
        int x = 150 + 8 * mask, y = 20;
        if (saturated) y += 8;
        world.tile(x, y).setBlock(content.block(reverse), Team.sharded, 0);
        var pipe = (HeatProducerBuild)world.build(x, y);
        if (saturated) pipe.liquids.set(steam, pipe.block.liquidCapacity);
        Building[] sinks = new Building[3];
        int[] sides = {1, 3, 0};
        for (int i = 0; i < 3; i++) {
            var d = Geometry.d4[sides[i]];
            world.tile(x + d.x, y + d.y).setBlock(Blocks.liquidRouter, Team.sharded);
            sinks[i] = world.build(x + d.x, y + d.y);
            if ((mask & (1 << i)) != 0) sinks[i].liquids.set(steam, sinks[i].block.liquidCapacity);
        }
        double[] totals = new double[3];
        double start = 0, heat = 0, supplied = 0;
        for (int tick = -80; tick < 600; tick++) {
            Time.time++;
            if (tick == 0) start = pipe.liquids.get(steam);
            float add = Math.min(.05f, pipe.block.liquidCapacity - pipe.liquids.get(steam));
            if (tick >= 0) supplied += add;
            pipe.liquids.add(steam, add);
            step(pipe);
            if (tick >= 0) heat += sinks[2].calculateHeat(new float[4]);
            for (int i = 0; i < 3; i++) {
                var inventory = sinks[i].liquids;
                near(inventory.get(i == 2 ? steam : Liquids.water), 0, "wrong outlet");
                if ((mask & (1 << i)) != 0) {
                    near(inventory.get(steam), sinks[i].block.liquidCapacity, "blocked return");
                    continue;
                }
                if (tick >= 0) totals[i] += inventory.get(i == 2 ? Liquids.water : steam);
                inventory.clear();
            }
        }
        double delta = pipe.liquids.get(steam) - start;
        double net = supplied - totals[0] - totals[1] - delta;
        System.out.printf(Locale.ROOT, "RETURN blocked=%d supplied=%.6f left=%.6f right=%.6f steamDelta=%.6f water=%.6f net=%.6f heat=%.4f ratio=%.4f%n",
            mask, supplied, totals[0], totals[1], delta, totals[2], net, heat, heat / (20 * net));
        // At capacity, the three consecutive float operations lose ~0.00001 per tick.
        float cap = pipe.block.liquidCapacity;
        float remaining = cap - .05f + .02f + .02f;
        near(net, saturated ? 600d * (cap - remaining) : 6, "net steam");
        near(delta, mask == 3 && !saturated ? 24 : 0, "stored steam");
        near(totals[2], 6, "condensed water");
        near(heat, 600, "recovered heat");
        for (int i = 0; i < 2; i++) {
            P1Gameplay.check((totals[i] > 0) == ((mask & (1 << i)) == 0), "side " + i);
        }
    }

    // Prime the exchanger with a sandbox heat source, then disconnect it. The next update
    // spends the heat cached at the previous step. Start measuring only after that update.
    static void closedLoop(String name, int y) {
        int x = 160;
        world.tile(x, y).setBlock(content.block(name), Team.sharded, name.equals(junction) ? 1 : 0);
        var recovery = world.build(x, y);
        world.tile(x + 1, y).setBlock(content.block("dp-heat-exchanger"), Team.sharded);
        var exchanger = (HeatCrafterBuild)world.build(x + 1, y);
        exchanger.liquids.set(Liquids.water, 9);
        world.tile(x + 3, y).setBlock(Blocks.heatSource, Team.sharded, 2);
        Time.time++;
        step(world.build(x + 3, y));
        step(exchanger);
        world.tile(x + 3, y).setAir();
        Time.time++;
        step(exchanger);
        double start = recovery.liquids.get(steam) + exchanger.liquids.get(steam);
        near(start, 1.6, "seed steam");
        near(exchanger.heat, 0, "external source removed");
        double peak = 0;
        for (int tick = 1; tick <= 120; tick++) {
            Time.time++;
            step(recovery);
            step(exchanger);
            peak = Math.max(peak, exchanger.heat);
            double gas = recovery.liquids.get(steam) + exchanger.liquids.get(steam);
            double water = recovery.liquids.get(Liquids.water) + exchanger.liquids.get(Liquids.water);
            near(gas + water, 9, "closed mass " + name);
            if (tick == 120) {
                System.out.printf(Locale.ROOT, "LOOP %s initial=%.6f final=%.6f water=%.6f peakHeat=%.4f endHeat=%.4f%n",
                    name, start, gas, water, peak, exchanger.heat);
                if (name.equals(reverse)) {
                    P1Gameplay.check(gas > start + 3 && exchanger.heat == 1, "legacy loop not reproduced");
                } else if (name.equals(junction)) {
                    P1Gameplay.check(gas <= start && peak == 0, "junction introduced heat");
                } else {
                    P1Gameplay.check(gas < start && peak > 0, "recovery loop " + name);
                }
            }
        }
    }

    // Supply and meter one rated dose at a time. Check every adjacent consumer independently.
    static void efficiency(String name, int y, float dose, float expected) {
        int x = 190;
        world.tile(x, y).setBlock(content.block(name), Team.sharded);
        var producer = (HeatProducerBuild)world.build(x, y);
        P1Gameplay.check(producer.block.rotate == name.equals("dp-phonon-waveguide"), "direction " + name);
        for (var d : Geometry.d4) world.tile(x + d.x, y + d.y).setBlock(Blocks.liquidRouter, Team.sharded);
        double net = 0, heat = 0, water = 0;
        for (int tick = -80; tick < 600; tick++) {
            Time.time++;
            producer.liquids.set(steam, dose);
            step(producer);
            double returned = producer.liquids.get(steam);
            double condensed = producer.liquids.get(Liquids.water);
            for (var d : Geometry.d4) {
                var neighbor = world.build(x + d.x, y + d.y);
                returned += neighbor.liquids.get(steam);
                condensed += neighbor.liquids.get(Liquids.water);
                neighbor.liquids.clear();
                if (tick >= 0) near(neighbor.calculateHeat(new float[4]), d.x == 1 || !producer.block.rotate ? expected : 0, name);
            }
            producer.liquids.clear();
            if (tick >= 0) {
                net += dose - returned;
                water += condensed;
                heat += producer.heat;
            }
        }
        near(net, 600 * dose, name + " net");
        near(water, net, name + " water");
        near(heat, 600 * expected, name + " heat");
        System.out.printf(Locale.ROOT, "RECOVER %s net=%.6f water=%.6f heat=%.4f ratio=%.6f rotate=%s%n",
            name, net, water, heat, heat / (20 * net), producer.block.rotate);
    }

    static void schematics(boolean old) throws Exception {
        for (String name : P2Logistics.pipes) {
            var file = out.child(name + ".msch");
            if (old) {
                var tiles = Seq.with(new Stile(content.block(name), 0, 0, null, (byte)1),
                    new Stile(Blocks.conduit, 0, 1, null, (byte)1));
                Schematics.write(new Schematic(tiles, StringMap.of("name", name), 1, 2), file);
            }
            var loaded = Schematics.read(file).tiles;
            P1Gameplay.check(loaded.size == (old ? 2 : 1) && loaded.peek().block == Blocks.conduit, "schematic " + name);
            if (old) P1Gameplay.check(loaded.first().block == content.block(name), name);
            System.out.println("SCHEMATIC " + name + " old=" + old + " count=" + loaded.size);
        }
    }

    // Inputs are filtered by liquid only. Feed from a perpendicular conduit and track each exit.
    static void crossedInputs() {
        for (int rot = 0; rot < 4; rot++) {
            for (int axis = 0; axis < 2; axis++) {
                int x = 160 + rot * 5, y = 120 + axis * 5;
                var liquid = axis == 0 ? steam : Liquids.water;
                world.tile(x, y).setBlock(content.block(junction), Team.sharded, rot);
                var center = world.build(x, y);
                Building[] pipes = new Building[4];
                int input = 1 - axis;
                for (int i = 0; i < 4; i++) {
                    int side = (rot + i) % 4;
                    var d = Geometry.d4[side];
                    world.tile(x + d.x, y + d.y).setBlock(Blocks.conduit, Team.sharded, (side + (i == input ? 2 : 0)) % 4);
                    pipes[i] = world.build(x + d.x, y + d.y);
                }
                pipes[input].liquids.set(liquid, 1);
                Time.time++;
                pipes[input].updateTile();
                step(center);
                double total = center.liquids.get(steam) + center.liquids.get(Liquids.water);
                for (int i = 0; i < 4; i++) {
                    var stock = pipes[i].liquids;
                    total += stock.get(steam) + stock.get(Liquids.water);
                    if (i != input) P1Gameplay.check((stock.get(liquid) > 0) == (i % 2 == axis), "wrong exit axis");
                }
                near(total, 1, "crossed flow");
            }
        }
        System.out.println("AXES eight perpendicular inputs accepted and routed to the correct exits");
    }

    static void upgradeMain() throws Exception {
        logic.reset();
        P1Gameplay.loadPack(paths[1]);
        String[] names = {junction, "dp-phonon-waveguide", "dp-steam-router", "dp-heat-exchanger",
            "dp-phonon-router", "dp-phase-quench-smelter"};
        for (int i = 0; i < names.length; i++) {
            var tile = world.tile(20 + i * 10, 20);
            tile.setBlock(content.block(names[i]), Team.sharded, i % 4);
            if (i < 4) {
                tile.build.liquids.set(content.liquid("dp-steam-water"), 3 + i);
                tile.build.liquids.set(Liquids.water, 1 + i);
            }
        }
        // Even though the old placeholder was unavailable in the menu, an editor could
        // have placed it. Save a live heat path through its opposite perimeter cells.
        world.tile(58, 20).setBlock(Blocks.heatSource, Team.sharded, 0);
        world.tile(62, 20).setBlock(Blocks.liquidRouter, Team.sharded);
        var expected = new HashMap<Integer, String>();
        for (var tile : world.tiles) {
            if (!tile.block().name.startsWith("dp-")) continue;
            if (tile.block().name.equals("dp-phonon-router") && !tile.isCenter()) continue;
            expected.put(tile.pos(), tile.block().name);
        }
        P1Gameplay.check(world.build(60, 20).block.size == 3 && expected.size() == 24, "main layout");
        state.updateId++;
        ((HeatProducerBuild)world.build(58, 20)).heat = 90;
        step(world.build(60, 20));
        near(world.build(62, 20).calculateHeat(new float[4]), 10, "old contact");
        var smelter = world.build(70, 20);
        smelter.liquids.set(Liquids.slag, 24);
        smelter.liquids.set(content.liquid("dp-liquid-doralian"), 10);
        smelter.items.set(content.item("dp-myriad-alloy"), 5);
        state.map = new mindustry.maps.Map(StringMap.of("name", "Stable thermal IDs"));
        var opts = new SaveOptions();
        opts.embedAssets = true;
        P2Logistics.replacePatchRegion("main", opts);
        for (var tile : world.tiles) {
            if (tile.block().name.startsWith("dp-")) {
                P1Gameplay.check(tile.block().name.equals(expected.remove(tile.pos())), "moved tile " + tile);
            }
        }
        P1Gameplay.check(expected.isEmpty(), "lost tiles " + expected);
        for (int i = 0; i < names.length; i++) {
            var b = world.build(20 + i * 10, 20);
            P1Gameplay.check(b.block == content.block(names[i]) && b.rotation == i % 4, "binding " + names[i]);
            if (i < 4) {
                near(b.liquids.get(content.liquid("dp-steam-water")), 3 + i, "stored steam");
                near(b.liquids.get(Liquids.water), 1 + i, "stored water");
            }
        }
        smelter = world.build(70, 20);
        near(smelter.liquids.get(Liquids.slag), 24, "slag");
        near(smelter.liquids.get(content.liquid("dp-liquid-doralian")), 10, "doralian");
        near(smelter.items.get(content.item("dp-myriad-alloy")), 5, "alloy");
        P1Gameplay.check(world.build(60, 20).block.size == 1, "new footprint");
        for (int x = 59; x <= 61; x++) {
            for (int y = 19; y <= 21; y++) {
                if (x != 60 || y != 20) P1Gameplay.check(world.tile(x, y).block() == Blocks.air, "old footprint");
            }
        }
        state.updateId++;
        ((HeatProducerBuild)world.build(58, 20)).heat = 90;
        step(world.build(60, 20));
        near(world.build(62, 20).calculateHeat(new float[4]), 0, "gap");
        for (int x : new int[]{59, 61}) world.tile(x, 20).setBlock(content.block("dp-phonon-transmitter"), Team.sharded);
        state.updateId++;
        for (int x = 59; x <= 61; x++) step(world.build(x, 20));
        near(world.build(62, 20).calculateHeat(new float[4]), 30, "reconnected");
        System.out.println("MAP main IDs, rotations, item and liquid inventories OK");
    }

    static void rotateSave() {
        var opts = new SaveOptions();
        opts.embedAssets = true;
        state.map = new mindustry.maps.Map(StringMap.of("name", "Junction rotation"));
        for (int i = 0; i < 4; i++) {
            world.tile(180 + 5*i, 180).setBlock(content.block(junction), Team.sharded, i);
            var build = world.build(180 + 5*i, 180);
            build.liquids.set(steam, 28 + i);
            build.liquids.set(Liquids.water, 12 + i);
            InputHandler.rotateBlock(null, build, true);
            near(build.liquids.get(steam), 28 + i, "steam after rotation");
            near(build.liquids.get(Liquids.water), 12 + i, "water after rotation");
        }
        var save = out.child("rotations.msav");
        SaveIO.write(save, opts);
        SaveIO.load(save);
        for (int i = 0; i < 4; i++) {
            var build = world.build(180 + 5*i, 180);
            P1Gameplay.check(build.block == content.block(junction) && build.rotation == (i + 1) % 4, "loaded rotation");
            near(build.liquids.get(content.liquid("dp-steam-water")), 28 + i, "loaded steam");
            near(build.liquids.get(Liquids.water), 12 + i, "loaded water");
        }
        System.out.println("ROTATIONS four filled junctions survived rotation and save/load");
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            logic.reset();
            P1Gameplay.loadPack(paths[0]);
            steam = content.liquid("dp-steam-water");
            schematics(true);
            P2Waveguide.ports("copper-conduit", 30, "13", "0", "");
            P2Waveguide.ports("inverted-copper-conduit", 40, "0", "13", "0");
            for (int mask = 0; mask < 4; mask++) sideReturns(mask, false);
            sideReturns(3, true);
            closedLoop(reverse, 60);

            logic.reset();
            P1Gameplay.loadPack(paths[2]);
            steam = content.liquid("dp-steam-water");
            P1Gameplay.check(content.block(reverse) == null && content.block("dp-copper-conduit") == null,
                "legacy copper pipes still available");
            schematics(false);
            efficiency("dp-steam-router", 40, .4f, 2);
            efficiency("dp-phonon-waveguide", 50, .512f, 10);
            closedLoop(junction, 60);
            closedLoop("dp-steam-router", 70);
            closedLoop("dp-phonon-waveguide", 80);
            P2Waveguide.ports("copper-junction", 30, "13", "02", "");
            P2Waveguide.junction((GenericCrafter)content.block(junction), steam);
            crossedInputs();
            rotateSave();
            P2Logistics.out = out;
            P2Logistics.packs = paths;
            upgradeMain();
            P2Logistics.migrate();
            System.out.println("HEAT RECOVERY OK");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

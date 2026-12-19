import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.math.geom.Geometry;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Arrays;
import java.util.Locale;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.blocks.heat.HeatBlock;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.meta.Stat;

import static mindustry.Vars.*;

/** Isolated 1-tick steps and real adjacent liquid receivers. See docs/issue-14-p2/waveguide.md. */
public class P2Waveguide extends ClientLauncher {
    private static String[] paths;

    public static void main(String[] args) {
        if (args.length == 0) throw new IllegalArgumentException("Pass one or more assets ZIPs.");
        paths = args;
        System.setProperty("mindustry.data.dir", System.getProperty("mindustry.data.dir", "dist/p2-wave/game-home"));
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new P2Waveguide(), config);
    }

    static void tick(Building build) {
        Time.time += Time.delta;
        build.updateConsumption();
        build.updateTile();
    }

    static void production(HeatProducer wave, Liquid steam) {
        P1Gameplay.check(wave.rotate && !wave.dumpExtraLiquid && !wave.ignoreLiquidFullness, "wave settings");
        P1Gameplay.check(wave.liquidCapacity == 307, "liquid capacity " + wave.liquidCapacity);
        var outputs = wave.outputLiquids;
        P1Gameplay.check(outputs.length == 2 && outputs[0].liquid == Liquids.water && outputs[0].amount == 0.512f
            && outputs[1].liquid == steam && outputs[1].amount == 0 && outputs[0].equals(wave.outputLiquid),
            "outputs " + Arrays.toString(outputs) + " alias " + wave.outputLiquid);
        world.tile(10, 10).setBlock(wave, Team.sharded);
        var build = (HeatProducerBuild)world.build(10, 10);
        tick(build);
        P1Gameplay.check(build.efficiency == 0 && build.heat == 0, "dry start");
        double consumed = 0, produced = 0;
        int peak = 0;
        for (int i = 1; i <= 600; i++) {
            build.liquids.set(steam, 2);
            build.liquids.set(Liquids.water, 0);
            tick(build);
            consumed += 2 - build.liquids.get(steam);
            produced += build.liquids.get(Liquids.water);
            if (peak == 0 && build.heat == 10) peak = i;
        }
        System.out.printf(Locale.ROOT, "RESULT 600 ticks: steam %.4f water %.4f heat %.1f reached at %d%n",
            consumed, produced, build.heat, peak);
        // #15 prevents pulse-fed steam from yielding heat during the empty ticks.
        int expectedPeak = content.block("dp-infinite-heat-exchanger") == null ? 67 : 1;
        P1Gameplay.check(Math.abs(consumed - 307.2) < 0.001 && Math.abs(produced - 307.2) < 0.001
            && peak == expectedPeak && build.heat == 10, "production");

        for (var full : new Liquid[]{Liquids.water, steam}) {
            build.liquids.set(steam, 2);
            build.liquids.set(Liquids.water, 0);
            build.liquids.set(full, wave.liquidCapacity);
            float input = build.liquids.get(steam), output = build.liquids.get(Liquids.water);
            for (int i = 0; i < 80; i++) tick(build);
            P1Gameplay.check(build.efficiency == 0 && build.heat == 0 && build.liquids.get(steam) == input
                && build.liquids.get(Liquids.water) == output, "backpressure " + full);
            build.liquids.set(full, full == steam ? 2 : 0);
            tick(build);
            P1Gameplay.check(build.efficiency == 1 && build.liquids.get(Liquids.water) == 0.512f
                && Math.abs(build.liquids.get(steam) - 1.488f) < 0.00001f, "restart " + full);
            System.out.println("RESULT blocked " + full + " at " + wave.liquidCapacity + " 80 ticks, resumed "
                + build.liquids.get(Liquids.water) + " heat " + build.heat);
        }
    }

    static void ports(String name, int y, String water, String steam, String heat) {
        var block = (GenericCrafter)content.block("dp-" + name);
        var vapor = content.liquid("dp-steam-water");
        if (!name.equals("phonon-waveguide")) {
            int[] dirs = name.equals("copper-junction") ? new int[]{0, 1, 2, 3} : new int[]{0, 1, 3};
            P1Gameplay.check(Arrays.equals(block.liquidOutputDirections, dirs)
                && block.outputLiquids.length == dirs.length, "port indices " + name);
        }
        for (int rot = 0; rot < 4; rot++) {
            int x = 20 + 10 * rot;
            world.tile(x, y).setBlock(block, Team.sharded, rot);
            var build = (GenericCrafterBuild)world.build(x, y);
            for (var dir : Geometry.d4) {
                world.tile(x + dir.x, y + dir.y).setBlock(Blocks.liquidRouter, Team.sharded);
            }
            // Test each liquid alone so a full receiver of a different liquid cannot mask a valid exit.
            String[] actual = {"", "", ""};
            for (int pass = 0; pass < 3; pass++) {
                build.liquids.clear();
                var liquid = pass == 0 ? Liquids.water : vapor;
                if (pass == 2) {
                    // Supply one tick's steam to avoid sending surplus to the receivers.
                    for (int i = 0; i < 80; i++) {
                        build.liquids.set(vapor, name.equals("phonon-waveguide") ? 0.512f : 0.05f);
                        build.liquids.set(Liquids.water, 0);
                        tick(build);
                    }
                    if (block instanceof HeatProducer producer) {
                        P1Gameplay.check(((HeatProducerBuild)build).heat == producer.heatOutput, "heat " + name);
                    } else {
                        P1Gameplay.check(!(build instanceof HeatBlock), "unexpected heat source " + name);
                    }
                } else {
                    build.liquids.set(liquid, 8);
                    build.dumpOutputs();
                }
                for (int side = 0; side < 4; side++) {
                    var dir = Geometry.d4[(side + rot) % 4];
                    var receiver = world.build(x + dir.x, y + dir.y);
                    float received = pass == 2 ? receiver.calculateHeat(new float[4]) : receiver.liquids.get(liquid);
                    if (received > 0) actual[pass] += side;
                    receiver.liquids.clear();
                }
            }
            System.out.printf("RESULT %s rotation %d relative sides water=%s steam=%s heat=%s%n",
                name, rot, actual[0], actual[1], actual[2]);
            P1Gameplay.check(Arrays.equals(actual, new String[]{water, steam, heat}), "directions " + name);
        }
    }

    static void inputLabels(GenericCrafter block, Liquid steam) {
        var inputs = block.computeStats().toMap().get(Stat.input.category).get(Stat.input);
        boolean waterFound = false, steamFound = false;
        for (var input : inputs) {
            var table = new Table();
            input.display(table);
            var labels = new Seq<String>();
            table.forEach(e -> {
                if (e instanceof Label label) labels.add(label.getText().toString());
            });
            System.out.println("RESULT junction input " + labels);
            if (labels.contains(Liquids.water.localizedName)) waterFound = labels.first().equals("0");
            if (labels.contains(steam.localizedName)) steamFound = labels.first().equals("3");
        }
        P1Gameplay.check(waterFound && steamFound, "database must show 0 water and 3 steam per second");
    }

    static void junction(GenericCrafter block, Liquid steam) {
        P1Gameplay.check(block.rotate && !block.canOverdrive && !block.hasPower, "junction settings");
        inputLabels(block, steam);
        for (int port = 0; port < 4; port++) {
            var output = block.outputLiquids[port];
            boolean gas = port % 2 == 0;
            P1Gameplay.check(output.liquid == (gas ? steam : Liquids.water)
                && output.amount == (gas ? .0245f : .0005f), "unexpected output " + port);
        }
        world.tile(90, 10).setBlock(block, Team.sharded);
        var build = world.build(90, 10);
        world.tile(89, 10).setBlock(Blocks.battery, Team.sharded);
        world.tile(91, 10).setBlock(Blocks.battery, Team.sharded);
        boolean joined = world.build(89, 10).power.graph == world.build(91, 10).power.graph;
        System.out.println("RESULT junction power module=" + (build.power != null) + " joined=" + joined);
        P1Gameplay.check(!joined && build.power == null, "unexpected battery connection");
        tick(build);
        P1Gameplay.check(build.efficiency == 0 && Float.isFinite(build.optionalEfficiency), "dry junction");
        build.liquids.set(Liquids.water, 2);
        tick(build);
        P1Gameplay.check(build.liquids.get(Liquids.water) == 2 && build.liquids.get(steam) == 0, "water only");
        double water = 0, returned = 0;
        for (int i = 0; i < 600; i++) {
            build.liquids.set(Liquids.water, 0);
            build.liquids.set(steam, .05f);
            tick(build);
            P1Gameplay.check(build.efficiency == 1 && Float.isFinite(build.optionalEfficiency), "steam only");
            returned += build.liquids.get(steam);
            water += build.liquids.get(Liquids.water);
        }
        System.out.printf(Locale.ROOT, "RESULT junction 600 ticks: steam 30 -> %.6f water %.6f%n", returned, water);
        P1Gameplay.check(Math.abs(returned - 29.4) < .00001 && Math.abs(water - .6) < .00001, "condensation");
        build.liquids.set(steam, .025f);
        build.liquids.set(Liquids.water, 0);
        tick(build);
        P1Gameplay.check(build.efficiency == .5f && build.liquids.get(Liquids.water) == .0005f
            && build.liquids.get(steam) == .0245f, "partial load");
        for (var full : new Liquid[]{Liquids.water, steam}) {
            build.liquids.set(steam, .05f);
            build.liquids.set(Liquids.water, 0);
            build.liquids.set(full, block.liquidCapacity);
            float input = build.liquids.get(steam), output = build.liquids.get(Liquids.water);
            for (int i = 0; i < 80; i++) tick(build);
            P1Gameplay.check(build.efficiency == 0 && build.liquids.get(steam) == input
                && build.liquids.get(Liquids.water) == output, "junction full " + full);
            build.liquids.set(full, full == steam ? .05f : 0);
            tick(build);
            P1Gameplay.check(build.efficiency == 1 && build.liquids.get(Liquids.water) == .001f
                && build.liquids.get(steam) == .049f, "junction restart " + full);
        }
        for (int rot = 0; rot < 4; rot++) {
            split(block, steam, rot);
            for (int sourceMask = 0; sourceMask < 4; sourceMask++) network(block, steam, rot, sourceMask);
        }
        backpressure(block, steam, Liquids.water, 70);
        backpressure(block, Liquids.water, steam, 80);
    }

    // All four drains are equally empty. Meter each relative side before the next tick.
    static void split(GenericCrafter block, Liquid steam, int rot) {
        int x = 90 + 10 * rot, y = 100;
        world.tile(x, y).setBlock(block, Team.sharded, rot);
        var center = world.build(x, y);
        var drains = new Building[4];
        var amount = new double[4];
        for (int i = 0; i < 4; i++) {
            int side = (rot + i) % 4;
            var d = Geometry.d4[side];
            var tile = world.tile(x + d.x, y + d.y);
            tile.setBlock(Blocks.conduit, Team.sharded, side);
            drains[i] = tile.build;
        }
        for (int step = 0; step < 600; step++) {
            center.liquids.add(steam, 0.5f);
            center.liquids.add(Liquids.water, 0.5f);
            tick(center);
            for (int i = 0; i < 4; i++) {
                var inventory = drains[i].liquids;
                amount[i] += inventory.get(i % 2 == 0 ? steam : Liquids.water);
                P1Gameplay.check(inventory.get(i % 2 == 0 ? Liquids.water : steam) == 0, "wrong drain");
                inventory.clear();
            }
        }
        System.out.println("RESULT split " + rot + " " + Arrays.toString(amount));
        for (double n : amount) P1Gameplay.check(n > 0, "inactive port");
    }

    // Let one undrained outlet back up naturally. The other axis must continue carrying liquid.
    static void backpressure(GenericCrafter block, Liquid blocked, Liquid free, int y) {
        world.tile(90, y).setBlock(block, Team.sharded, blocked == Liquids.water ? 1 : 0);
        var center = world.build(90, y);
        for (var dir : Geometry.d4) {
            world.tile(90 + dir.x, y + dir.y).setBlock(Blocks.conduit, Team.sharded, dir.x == 0 ? 1 : 0);
        }
        var input = world.build(89, y);
        var output = world.build(91, y);
        var otherIn = world.build(90, y - 1);
        var otherOut = world.build(90, y + 1);
        int stopped = 0;
        for (int i = 0; i < 180; i++) {
            Time.time += Time.delta;
            input.liquids.set(blocked, input.block.liquidCapacity);
            otherIn.liquids.set(free, 1);
            otherOut.liquids.clear();
            input.updateTile();
            otherIn.updateTile();
            center.updateConsumption();
            center.updateTile();
            if (center.efficiency == 0 && center.liquids.get(blocked) >= block.liquidCapacity - .001f) stopped++;
            P1Gameplay.check(output.liquids.get(free) == 0 && otherOut.liquids.get(blocked) == 0, "backflow");
        }
        float held = center.liquids.get(blocked);
        System.out.printf(Locale.ROOT, "RESULT blocked %s inventory %.6f stopped %d free %.6f%n",
            blocked, held, stopped, otherOut.liquids.get(free));
        P1Gameplay.check(held > block.liquidCapacity - .01f && otherOut.liquids.get(free) > .1f,
            "outlet blocked " + blocked);
        // A blocked steam line still loses 0.001/tick to the draining water line.
        if (blocked == Liquids.water) {
            P1Gameplay.check(stopped > 80 && center.efficiency == 0, "no water backpressure");
        } else {
            P1Gameplay.check(center.efficiency == 1, "no condensation despite free water outlet");
        }
        output.liquids.clear();
        tick(center);
        P1Gameplay.check(output.liquids.get(blocked) > 0, "no discharge " + blocked);
        tick(center);
        P1Gameplay.check(center.efficiency == 1, "no restart " + blocked);
    }

    // Two vanilla conduits inject by pressure. Leave the two receiving conduits stationary and meter
    // their inventories before draining. No direct writes to the junction's liquid module here.
    static void network(GenericCrafter block, Liquid steam, int rot, int sourceMask) {
        int x = 90 + 10 * rot, y = 30 + 10 * sourceMask;
        world.tile(x, y).setBlock(block, Team.sharded, rot);
        var center = world.build(x, y);
        Building[] pipes = new Building[4];
        Liquid[] liquids = {steam, Liquids.water};
        for (int i = 0; i < 4; i++) {
            // Bit 0 reverses the steam pair, bit 1 reverses the water pair independently.
            boolean reverse = (sourceMask & (1 << (i % 2))) != 0;
            int side = (i + rot + (reverse ? 2 : 0)) % 4;
            var dir = Geometry.d4[side];
            var tile = world.tile(x + dir.x, y + dir.y);
            tile.setBlock(Blocks.conduit, Team.sharded, i < 2 ? (side + 2) % 4 : side);
            pipes[i] = tile.build;
            P1Gameplay.check(center.acceptLiquid(tile.build, steam) && center.acceptLiquid(tile.build, Liquids.water)
                && !center.acceptLiquid(tile.build, Liquids.oil), "liquid filter");
        }
        double[] supplied = {0, 0}, collected = {0, 0};
        double converted = 0;
        for (int i = 0; i < 600; i++) {
            Time.time += Time.delta;
            for (int j = 0; j < 2; j++) {
                float amount = j == 0 ? .5f : .25f;
                pipes[j].liquids.add(liquids[j], amount);
                supplied[j] += amount;
                pipes[j].updateTile();
            }
            center.updateConsumption();
            center.updateTile();
            converted += center.efficiency * .001;
            for (int j = 0; j < 2; j++) {
                var receiver = pipes[j + 2];
                P1Gameplay.check(pipes[j].liquids.get(liquids[1 - j]) == 0
                    && receiver.liquids.get(liquids[1 - j]) == 0, "mixed lines");
                collected[j] += receiver.liquids.get(liquids[j]);
                receiver.liquids.clear();
            }
        }
        P1Gameplay.check(converted > .5999, "junction under load");
        double[] totals = new double[2];
        for (int j = 0; j < 2; j++) {
            totals[j] = collected[j] + center.liquids.get(liquids[j]) + pipes[j].liquids.get(liquids[j]);
            double expected = supplied[j] + (j == 0 ? -converted : converted);
            P1Gameplay.check(collected[j] > supplied[j] * .95 && Math.abs(totals[j] - expected) < .001,
                "junction balance " + liquids[j] + " expected " + expected + " got " + totals[j]);
        }
        System.out.printf(Locale.ROOT, "RESULT rot=%d mask=%d out %.6f %.6f totals %.6f %.6f condensed %.6f%n",
            rot, sourceMask, collected[0], collected[1], totals[0], totals[1], converted);
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            for (String path : paths) {
                logic.reset();
                P1Gameplay.loadPack(path);
                production((HeatProducer)content.block("dp-phonon-waveguide"), content.liquid("dp-steam-water"));
                ports("phonon-waveguide", 20, "0123", "0123", "0");
                var crossing = (GenericCrafter)content.block("dp-copper-junction");
                boolean legacy = content.block("dp-copper-conduit") != null;
                P1Gameplay.check(legacy == (content.block("dp-inverted-copper-conduit") != null)
                    && legacy != (crossing != null), "expected the old pair or the new junction");
                if (legacy) {
                    ports("copper-conduit", 30, "13", "0", "");
                    ports("inverted-copper-conduit", 40, "0", "13", "0");
                } else {
                    ports("copper-junction", 30, "13", "02", "");
                    junction(crossing, content.liquid("dp-steam-water"));
                }
            }
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

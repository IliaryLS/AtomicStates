import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.geom.Geometry;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Locale;
import mindustry.content.Blocks;
import mindustry.content.Liquids;
import mindustry.core.Logic;
import mindustry.core.Platform;
import mindustry.core.UI;
import mindustry.core.Version;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.mod.data.*;
import mindustry.type.Liquid;
import mindustry.world.Block;
import mindustry.world.blocks.heat.HeatConductor;
import mindustry.world.blocks.heat.HeatConductor.HeatConductorBuild;
import mindustry.world.blocks.heat.HeatProducer;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.power.NuclearReactor;
import mindustry.world.blocks.power.NuclearReactor.NuclearReactorBuild;
import mindustry.world.blocks.production.HeatCrafter;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;

import static mindustry.Vars.*;

/** JDK 17 + Mindustry v160.8 server-release.jar. Run from the repo root, see docs/issue-15/flow.md. */
public class HeatFlowCheck implements ApplicationListener {
    static Liquid steam;
    static HeatConductor transmitter, router;
    static HeatCrafter exchanger;
    static HeatProducer releaser;
    static final float releaseRate = 20.48f;

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new HeatFlowCheck(), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/flow/game-" + System.nanoTime()));
        loadLocales = false;
        headless = true;
        loadSettings();
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        logic = new Logic();
        loadDefinitions();
        world.beginMapLoad();
        world.resize(160, 160).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        Time.delta = 1;
        checkFlow();
        System.exit(0);
    }

    static void checkFlow() {
        steam = content.liquid("dp-steam-water");
        transmitter = (HeatConductor)content.block("dp-phonon-transmitter");
        router = (HeatConductor)content.block("dp-phonon-router");
        exchanger = (HeatCrafter)content.block("dp-infinite-heat-exchanger");
        releaser = (HeatProducer)content.block("dp-infinite-heat-releaser");
        check(transmitter.size == 1 && transmitter.rotate && !transmitter.splitHeat, "transmitter");
        check(router.size == 1 && router.rotate && router.splitHeat, "router");
        check(exchanger.size == 2 && !exchanger.canOverdrive && !exchanger.ignoreLiquidFullness, "exchanger");
        near(exchanger.heatRequirement, 10, "rating");
        near(exchanger.maxEfficiency, 40, "max multiplier");
        near(exchanger.liquidCapacity, 600, "liquid buffer");
        check(releaser.size == 1 && releaser.rotate && !releaser.canOverdrive, "releaser");
        check(releaser.ignoreLiquidFullness, "condensate overflow must not block heating");
        check(releaser.outputLiquids.length == 1 && releaser.outputLiquids[0].liquid == Liquids.water,
            "only condensate leaves the releaser");
        near(releaser.liquidCapacity, 600, "releaser buffer");
        near(releaser.heatOutput, 400, "releaser maximum");
        supercritical();
        distribution();
        heatLoop();
        production();
        pressure(10, 2, 1, 0);
        pressure(25, 2, .5f, .5f);
        pressure(40, 1, 1, 0);
        pressure(55, 2, 1, 1);
        pressure(70, 2, .01f, 0);
        pressure(85, 2, 1, .98f);
        pulses((HeatProducer)content.block("dp-phonon-waveguide"), .512f, .15f, 1);
        pulses((HeatProducer)content.block("dp-steam-router"), .4f, .1f, 4);
        closedLoop((HeatProducer)content.block("dp-phonon-waveguide"), 50, .512f);
        variableStep();
        releasePorts();
        releaseFlow();
        closedLoop(releaser, 90, releaseRate);
        releasePipes(20, 1);
        releasePipes(40, .01f);
        pair(40, 10, false);
        pair(60, 10.24f, false);
        pair(80, 163.84f, false);
        pair(100, 400, false);
        pair(120, 400, true);
        System.out.println("PASS fixed-step heat tests");
    }

    static void loadDefinitions() {
        var assets = new Seq<DataAsset>();
        for (var type : ContentAsset.loadableContent) {
            String folder = switch (type) {
                case status -> "statuses";
                case weather -> "weather";
                default -> type.name() + "s";
            };
            for (var f : new Fi("assets/content/" + folder).list(".json")) {
                assets.add(new ContentAsset(f.name(), type, f.readString("UTF-8")));
            }
        }
        for (var f : new Fi("assets/patches").list(".json")) {
            var patch = new PatchAsset(f.readString("UTF-8"));
            patch.setPath(f.name());
            assets.add(patch);
        }
        state.data.load(assets);
        for (var a : state.data.getContent()) check(!a.errored && a.warnings.isEmpty(), a.name + " " + a.warnings);
        for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.name + " " + p.warnings);
        System.out.printf("Mindustry %s, %d definitions%n", Version.buildString(), assets.size);
    }

    static void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    static void near(double actual, double expected, String label) {
        if (!(Math.abs(actual - expected) < .0001)) {
            throw new AssertionError(label + " expected " + expected + ", got " + actual);
        }
    }

    static Building place(Block block, int x, int y, int rot) {
        world.tile(x, y).setBlock(block, Team.sharded, rot);
        return world.build(x, y);
    }

    // Keep the sandbox source at the specified level; update the real adjacent devices only.
    static HeatProducerBuild source(int x, int y, int rot, float heat) {
        var b = (HeatProducerBuild)place(Blocks.heatSource, x, y, rot);
        b.heat = heat;
        return b;
    }

    static void tick(Building... builds) {
        Time.time += Time.delta;
        state.updateId++; // HeatConductor.updateHeat() caches per updateId.
        for (var b : builds) if (b != null) b.update();
    }

    static int runReactor(NuclearReactorBuild reactor, int ticks, float waterPerTick) {
        var block = (NuclearReactor)reactor.block;
        int fuelUsed = 0;
        for (int i = 0; i < ticks; i++) {
            reactor.items.set(block.fuelItem, block.itemCapacity);
            reactor.liquids.add(Liquids.water, waterPerTick);
            tick(reactor);
            fuelUsed += block.itemCapacity - reactor.items.get(block.fuelItem);
        }
        return fuelUsed;
    }

    static void supercritical() {
        int x = 140, y = 20;
        var block = (NuclearReactor)content.block("dp-spc-thorium-reactor");
        var reactor = (NuclearReactorBuild)place(block, x, y, 0);
        check(block.size == 4 && block.itemCapacity == 120, "supercritical footprint and capacity");
        check(block.fuelItem == content.item("dp-crystal-thorium"), "supercritical fuel");
        // Even-sized footprints occupy -1..+2 from the placement tile.
        var taps = new HeatConductorBuild[16];
        for (int side = 0; side < 4; side++) {
            int edge = side < 2 ? 3 : -2;
            for (int i = 0; i < 4; i++) {
                int dx = side % 2 == 0 ? edge : i - 1;
                int dy = side % 2 == 0 ? i - 1 : edge;
                taps[4 * side + i] = (HeatConductorBuild)place(transmitter, x + dx, y + dy, side);
            }
        }
        check(reactor.acceptLiquid(reactor, Liquids.water), "reactor accepts water");
        reactor.items.set(block.fuelItem, block.itemCapacity / 2);
        reactor.liquids.add(Liquids.water, 100);
        tick(reactor);
        var graph = reactor.power.graph;
        near(graph.getPowerProduced() - graph.getPowerNeeded(), 3170d / 60, "half fuel power");
        reactor.items.set(block.fuelItem, block.itemCapacity);
        float water = reactor.liquids.get(Liquids.water);
        tick(reactor);
        near(water - reactor.liquids.get(Liquids.water), 1.22, "full fuel water per tick");
        near(reactor.heat(), 0, "fully cooled reactor");
        near(graph.getPowerProduced() - graph.getPowerNeeded(), 6340d / 60, "full fuel power");
        // Raise core temperature naturally, then supply 1.2 for the liquid consumer
        // and .02 for direct reactor cooling. Heat output takes longer to catch up.
        reactor.liquids.clear();
        runReactor(reactor, 85, 0);
        near(reactor.heat, .85, "reactor temperature");
        check(reactor.heat() < 160, "reactor output ramps up");
        int fuelUsed = runReactor(reactor, 5 * 23, 1.22f);
        tick(taps);
        System.out.printf("REACTOR temperature=%.8f net/s=%.3f fuel/115t=%d tap=%.8f face=%.8f%n",
            reactor.heat, (graph.getPowerProduced() - graph.getPowerNeeded()) * 60,
            fuelUsed, taps[0].heat, reactor.heat());
        check(fuelUsed == 5, "fuel consumption while hot");
        near(reactor.sense(mindustry.logic.LAccess.heat), .85, "sustained reactor temperature");
        near(reactor.heat(), 160, "sustained heat per face at 85% temperature");
        near(graph.getPowerProduced() - graph.getPowerNeeded(), 6340d / 60, "net power while hot");
        for (int side = 0; side < 4; side++) {
            float sum = 0;
            for (int i = 0; i < 4; i++) {
                float heat = taps[4 * side + i].heat;
                check(heat >= 40, "port below 40 heat at 85% temperature");
                near(heat, 40, "face " + side + " tap " + i);
                sum += heat;
            }
            near(sum, 160, "total heat from face " + side);
        }
        // Unconnected ports do not redirect their share to the remaining tap.
        for (int i = 1; i < taps.length; i++) taps[i].tile.setAir();
        var sink = (HeatCrafterBuild)place(exchanger, x + 4, y - 1, 0);
        sink.liquids.add(Liquids.water, 100);
        tick(taps[0], sink);
        tick(taps[0], sink);
        near(taps[0].heat, 40, "single connected port");
        near(sink.heat, 40, "single port exchanger input");
        near(sink.efficiency, 4, "single port exchanger efficiency");
        runReactor(reactor, 5, 0);
        runReactor(reactor, 15, 1.22f);
        tick(taps[0]);
        near(reactor.heat, .90, "higher reactor temperature");
        near(reactor.heat(), 160d * 90 / 85, "heat continues increasing above 85%");
        near(taps[0].heat, 40d * 90 / 85, "single port heat at 90%");
        System.out.printf("REACTOR temperature=%.8f tap=%.8f face=%.8f%n",
            reactor.heat, taps[0].heat, reactor.heat());

        // The processor reads core temperature, even while delivered heat is still catching up.
        var probe = (LogicBuild)place(Blocks.microProcessor, x, y + 5, 0);
        probe.links.add(new LogicLink(x, y, probe.findLinkName(block), true));
        probe.updateCode("getlink target 0\nsensor temp target @heat\n" +
            "op lessThanEq run temp 0.85\ncontrol enabled target run 0 0 0\nend", false, null);
        boolean stopped = false, restarted = false;
        for (int i = 0; i < 20; i++) {
            reactor.liquids.add(Liquids.water, 1.22f);
            tick(probe, reactor);
            if (!reactor.enabled && reactor.getPowerProduction() == 0) stopped = true;
            if (stopped && reactor.enabled && reactor.getPowerProduction() > 0) {
                restarted = true;
                break;
            }
        }
        check(stopped && restarted, "logic processor stops the hot reactor and restarts it after cooling");
    }

    static void distribution() {
        for (int rot = 0; rot < 4; rot++) {
            int x = 20 + rot * 20, y = 20;
            var f = Geometry.d4[rot];
            var s = source(x - 2 * f.x, y - 2 * f.y, rot, 300);
            var line = (HeatConductorBuild)place(transmitter, x - f.x, y - f.y, rot);
            var hub = (HeatConductorBuild)place(router, x, y, rot);
            var taps = new HeatConductorBuild[4];
            for (int mask : new int[]{0b0001, 0b0011, 0b1011, 0b1010, 0, 0b1011}) {
                float total = 0;
                for (int i : new int[]{0, 1, 3}) {
                    int side = (rot + i) % 4;
                    var d = Geometry.d4[side];
                    if ((mask & (1 << i)) != 0) {
                        if (taps[i] == null) taps[i] = (HeatConductorBuild)place(transmitter, x + d.x, y + d.y, side);
                    } else if (taps[i] != null) {
                        taps[i].tile.setAir();
                        taps[i] = null;
                    }
                }
                tick(line, hub, taps[0], taps[1], taps[3]);
                near(line.heat, 300, "no backfeed");
                near(hub.heat, 300, "router input");
                for (var tap : taps) {
                    if (tap == null) continue;
                    near(tap.heat, 100, "available thirds");
                    total += tap.heat;
                }
                near(total, 100 * Integer.bitCount(mask), "sum of outlets");
                System.out.printf("SPLIT rot=%d mask=%4s total=%.2f%n", rot, Integer.toBinaryString(mask), total);
            }
            // Rotate the straight link off the splitter, then restore its orientation.
            line.rotation = (rot + 1) % 4;
            tick(line, hub, taps[0], taps[1], taps[3]);
            near(line.heat, 300, "transmitter accepts from side");
            near(hub.heat, 0, "wrong direction");
            near(taps[0].heat + taps[1].heat + taps[3].heat, 0, "cut");
            line.rotation = rot;
            tick(line, hub, taps[0], taps[1], taps[3]);
            near(taps[0].heat + taps[1].heat + taps[3].heat, 300, "reconnected");
            s.tile.setAir();
            tick(line, hub, taps[0], taps[1], taps[3]);
            near(taps[0].heat + taps[1].heat + taps[3].heat, 0, "source removed");
        }
        source(19, 40, 0, 170);
        source(20, 39, 1, 180);
        source(20, 41, 3, 250);
        var one = (HeatConductorBuild)place(transmitter, 20, 40, 0);
        var two = (HeatConductorBuild)place(transmitter, 21, 40, 0);
        var three = (HeatConductorBuild)place(transmitter, 22, 40, 0);
        tick(one, two, three);
        near(three.heat, 600, "three contributions");
        one.tile.setAir();
        tick(two, three);
        near(three.heat, 0, "broken chain");
        one = (HeatConductorBuild)place(transmitter, 20, 40, 0);
        tick(one, two, three);
        near(three.heat, 600, "restored chain");
        System.out.println("CHAIN 170+180+250 -> 600 -> 0 -> 600");
    }

    // Feed a branch back to the splitter. Leave a separate tap on its third outlet.
    static void heatLoop() {
        var s = source(100, 20, 0, 300);
        var hub = (HeatConductorBuild)place(router, 101, 20, 0);
        var right = (HeatConductorBuild)place(transmitter, 102, 20, 1);
        var top = (HeatConductorBuild)place(transmitter, 102, 21, 2);
        var left = (HeatConductorBuild)place(transmitter, 101, 21, 3);
        var tap = (HeatConductorBuild)place(transmitter, 101, 19, 3);
        for (int i = 0; i < 120; i++) {
            if (i == 60) s.tile.setAir();
            tick(hub, right, top, left, tap);
            near(hub.heat, i < 60 ? 300 : 0, "loop not counted twice");
            near(tap.heat, i < 60 ? 100 : 0, "one third outside loop");
            if (i >= 60) near(right.heat + top.heat + left.heat, 0, "cold loop");
        }
    }

    static void production() {
        source(39, 40, 0, 8);
        var old = (HeatCrafterBuild)place(content.block("dp-heat-exchanger"), 40, 40, 0);
        old.liquids.set(Liquids.water, 1);
        tick(old);
        tick(old);
        near(old.liquids.get(steam), .4, "legacy rating steam");
        near(old.liquids.get(Liquids.water), .6, "legacy rating water");
        var shared = (HeatCrafterBuild)place(exchanger, 50, 40, 0);
        source(49, 40, 0, 40);
        source(51, 39, 1, 80);
        source(52, 41, 2, 120);
        source(50, 42, 3, 160);
        shared.liquids.set(Liquids.water, 20);
        tick(shared);
        near(shared.heat, 400, "four sides");
        near(shared.liquids.get(steam), 0, "first sample");
        tick(shared);
        near(shared.liquids.get(steam), 20, "four inputs combined");
        var s = source(29, 40, 0, 0);
        var b = (HeatCrafterBuild)place(exchanger, 30, 40, 0);
        check(b.acceptLiquid(b, Liquids.water) && !b.acceptLiquid(b, steam), "water inlet filter");
        for (float heat : new float[]{0, .5f, 1, 8, 10, 40, 100, 200, 400, 600}) {
            s.heat = heat;
            b.liquids.clear();
            tick(b); // The heat sample affects the next updateConsumption().
            near(b.heat, heat, "source");
            near(b.efficiencyScale(), Math.min(heat, 400) / 10d, "exchanger efficiency");
            double q = Math.min(heat, 400) / 20d;
            double water = 0, gas = 0;
            for (int t = 0; t < 600; t++) {
                if (t == 300) b.applyBoost(3, 360);
                b.liquids.set(Liquids.water, exchanger.liquidCapacity);
                b.liquids.set(steam, 0);
                tick(b);
                near(b.timeScale(), 1, "boost rejected");
                double used = exchanger.liquidCapacity - b.liquids.get(Liquids.water);
                double made = b.liquids.get(steam);
                near(used, q, "water rate");
                near(made, q, "steam rate");
                water += used;
                gas += made;
            }
            System.out.printf("PRODUCTION H=%.1f water/t=%.6f steam/t=%.6f%n", heat, water / 600, gas / 600);
        }
        b.liquids.clear();
        tick(b);
        near(b.liquids.get(steam), 0, "dry");
        b.liquids.set(Liquids.water, .125f);
        tick(b);
        near(b.liquids.get(steam), .125, "partial water");
        near(b.liquids.get(Liquids.water), 0, "partial water exhausted");
        b.liquids.set(Liquids.water, 100);
        b.liquids.set(steam, exchanger.liquidCapacity - .25f);
        tick(b);
        System.out.printf("LAST SPACE water=%.4f steam=%.4f%n", 100 - b.liquids.get(Liquids.water),
            b.liquids.get(steam) - (exchanger.liquidCapacity - .25f));
        near(b.liquids.get(steam), exchanger.liquidCapacity, "steam capped");
        float held = b.liquids.get(Liquids.water);
        // v160.8 can charge up to the entire input before clipping the output to free space.
        check(held >= 80 && held <= 99.75f, "last-space water cost");
        for (int i = 0; i < 120; i++) tick(b);
        near(b.liquids.get(Liquids.water), held, "no water consumed when full");
        b.liquids.set(steam, 0);
        tick(b);
        near(b.liquids.get(steam), 20, "restart");
        s.tile.setAir();
        tick(b);
        near(b.heat, 0, "disconnected");
        near(b.liquids.get(steam), 40, "last sample");
        for (int i = 0; i < 120; i++) tick(b);
        near(b.liquids.get(steam), 40, "no residual steam");
        near(b.liquids.get(Liquids.water), held - 40, "no residual consumption");
    }

    // Feed water and drain steam only at remote reservoirs. No direct writes inside the exchanger or pipes.
    static void pressure(int x, int lanes, float feed, float back) {
        int y = 60;
        var b = (HeatCrafterBuild)place(exchanger, x, y, 0);
        source(x, y - 1, 1, 400);
        var input = place(Blocks.liquidContainer, x - 3, y, 0);
        var output = place(content.block("dp-highpress-tank"), x + 3, y, 0);
        for (int i = 0; i < lanes; i++) {
            place(Blocks.pulseConduit, x - 1, y + i, 0);
            place(Blocks.pulseConduit, x + 2, y + i, 0);
        }
        Building[] steps = {input, world.build(x - 1, y), world.build(x - 1, y + 1), b,
            world.build(x + 2, y), world.build(x + 2, y + 1)};
        float in = input.block.liquidCapacity * feed, out = output.block.liquidCapacity * back;
        double used = 0, made = 0;
        for (int t = -600; t < 600; t++) {
            input.liquids.set(Liquids.water, in);
            output.liquids.set(steam, out);
            tick(steps);
            if (t >= 0) {
                used += in - input.liquids.get(Liquids.water);
                made += output.liquids.get(steam) - out;
            }
        }
        System.out.printf("PIPE n=%d feed=%.2f back=%.2f in/t=%.5f out/t=%.5f stored=%.4f/%.4f%n",
            lanes, feed, back, used / 600, made / 600, b.liquids.get(Liquids.water), b.liquids.get(steam));
        if (back == 1) {
            near(used, 0, "full tank, stable consumption");
            near(made, 0, "full tank");
            output.liquids.clear();
            for (int i = 0; i < 120; i++) {
                input.liquids.set(Liquids.water, in);
                tick(steps);
            }
            check(output.liquids.get(steam) > 0 && b.efficiency > 0, "unblocked");
        } else if (feed >= .5f && back <= .5f) {
            near(used / 600, 20, "full throughput water");
            near(made / 600, 20, "full throughput steam");
        } else if (back == 0) {
            check(used > 0 && used < 20 * 600, "water starvation");
            near((used - made) / 600, 0, "low feed balance");
        } else {
            check(made > 0 && made < 20 * 600 && made <= used + .01, "restricted steam outlet");
        }
    }

    static void pulses(HeatProducer block, float rate, float oldWarmup, int sides) {
        check(!block.canOverdrive, "unexpected overdrive " + block.name);
        float current = block.warmupRate;
        block.warmupRate = oldWarmup;
        double legacy = pulse(block, rate, 1);
        block.warmupRate = current;
        check(legacy > 1, "expected excess recovery with old warmup rate");
        for (float step : new float[]{1, .25f, .1f}) {
            double actual = pulse(block, rate, step);
            near(actual, sides * block.heatOutput / (20 * rate), "pulse recovery");
            check(actual <= 1.00001, "excess recovery");
        }
    }

    static double pulse(HeatProducer block, float rate, float delta) {
        int x = 40, y = 90;
        world.tile(x, y).setAir();
        var b = (HeatProducerBuild)place(block, x, y, 0);
        b.applyBoost(3, 1800);
        var taps = new HeatConductorBuild[4];
        for (int i = 0; i < 4; i++) {
            var d = Geometry.d4[i];
            taps[i] = (HeatConductorBuild)place(transmitter, x + d.x, y + d.y, i);
        }
        double consumed = 0, heat = 0, water = 0;
        Time.delta = delta;
        for (int i = 0; i < 1400; i++) {
            float input = i < 100 || (i < 1300 && i % 2 == 0) ? rate * delta : 0;
            b.liquids.clear();
            b.liquids.set(steam, input);
            tick(b, taps[0], taps[1], taps[2], taps[3]);
            near(b.timeScale(), 1, "boost rejected");
            if (i == 99 && delta == 1) {
                near(taps[0].heat, block.heatOutput, "front");
                for (int j = 1; j < 4; j++) near(taps[j].heat, block.rotate ? 0 : block.heatOutput, "side");
            }
            consumed += input - b.liquids.get(steam);
            water += b.liquids.get(Liquids.water);
            for (var tap : taps) heat += tap.heat * delta;
        }
        Time.delta = 1;
        near(water, consumed, "condensate");
        near(b.heat, 0, "no residual heat");
        double ratio = heat / (20 * consumed);
        System.out.printf("PULSE %s dt=%.2f warmup=%g consumed=%.5f heat=%.4f ratio=%.6f%n",
            block.name, delta, block.warmupRate, consumed, heat, ratio);
        return ratio;
    }

    // The single outlet delivers the same heat to a one-tile link and a wider consumer.
    static void releasePorts() {
        for (int rot = 0; rot < 4; rot++) {
            int x = 20 + 12 * rot, y = 108;
            var b = (HeatProducerBuild)place(releaser, x, y, rot);
            b.liquids.set(steam, releaser.liquidCapacity);
            var taps = new HeatConductorBuild[4];
            for (int i = 0; i < taps.length; i++) {
                var d = Geometry.d4[i];
                taps[i] = (HeatConductorBuild)place(transmitter, x + d.x, y + d.y, i);
            }
            tick(b, taps[0], taps[1], taps[2], taps[3]);
            for (int i = 0; i < taps.length; i++) near(taps[i].heat, i == rot ? 400 : 0, "edge heat");
            float front = taps[rot].heat;
            taps[rot].tile.setAir();
            var d = Geometry.d4[rot];
            // Even-sized blocks are anchored at the lower left tile.
            var load = (HeatCrafterBuild)place(exchanger, x + (d.x < 0 ? -2 : d.x), y + (d.y < 0 ? -2 : d.y), 0);
            tick(b, load);
            near(load.heat, 400, "direct 2x2 consumer");
            System.out.printf("RELEASE rot=%d single=%.0f direct=%.0f side/back=0%n", rot, front, load.heat);
        }
    }

    static void releaseFlow() {
        var b = (HeatProducerBuild)place(releaser, 80, 108, 0);
        check(b.acceptLiquid(b, steam) && !b.acceptLiquid(b, Liquids.water), "steam inlet filter");
        b.applyBoost(3, 10000);
        for (float input : new float[]{0, .0512f, .512f, 5.12f, 8.192f, 10.24f, 20, releaseRate, 600, 0, releaseRate}) {
            b.liquids.clear();
            b.liquids.set(steam, input);
            tick(b);
            float used = Math.min(input, releaseRate);
            near(input - b.liquids.get(steam), used, "steam used");
            near(b.liquids.get(Liquids.water), used, "water returned");
            near(b.heat, 400 * (used / releaseRate), "heat from steam");
            near(b.timeScale(), 1, "boost rejected");
            System.out.printf("RELEASE steam=%.4f water=%.4f heat=%.5f%n", input, b.liquids.get(Liquids.water), b.heat);
        }
        for (int i = 0; i < 600; i++) {
            b.liquids.clear();
            b.liquids.set(steam, 8.192f);
            tick(b);
            near(b.heat, 160, "sustained 160 heat");
            near(b.liquids.get(steam), 0, "measured feed consumed");
            near(b.liquids.get(Liquids.water), 8.192, "metered condensate");
        }
        releaseOverflow(b);
        for (float step : new float[]{1, .25f, .1f}) {
            Time.delta = step;
            releasePulse(b, false);
            releasePulse(b, true);
        }
        Time.delta = 1;
    }

    // With no drain, retain the old inventory and discard only newly condensed water over capacity.
    static void releaseOverflow(HeatProducerBuild b) {
        float capacity = releaser.liquidCapacity;
        b.liquids.set(Liquids.water, capacity - .25f);
        for (int i = 0; i <= 120; i++) {
            b.liquids.set(steam, 100);
            tick(b);
            near(b.liquids.get(Liquids.water), capacity, "retain water at capacity");
            near(100 - b.liquids.get(steam), releaseRate, "steam used while overflowing");
            near(b.heat, 400, "uninterrupted heat while overflowing");
        }
        System.out.printf("RELEASE overflow space=.25 stored=%.2f blocked=120 used/t=%.5f heat=%.0f%n",
            b.liquids.get(Liquids.water), 100 - b.liquids.get(steam), b.heat);
        b.liquids.set(steam, 8.192f);
        tick(b);
        near(b.heat, 160, "partial steam with full water");
        near(b.liquids.get(steam), 0, "partial steam consumed");
        tick(b);
        near(b.heat, 0, "no heat without steam");
        near(b.liquids.get(Liquids.water), capacity, "steam cutoff retains condensate");
        b.liquids.set(steam, 100);
        tick(b);
        near(b.heat, 400, "full water after steam restored");
        b.control(mindustry.logic.LAccess.enabled, 0, 0, 0, 0);
        tick(b);
        near(b.heat, 0, "logic disable with full water");
        near(100 - b.liquids.get(steam), releaseRate, "no steam used while disabled");
        near(b.liquids.get(Liquids.water), capacity, "logic cutoff retains condensate");
        b.control(mindustry.logic.LAccess.enabled, 1, 0, 0, 0);
        b.liquids.remove(Liquids.water, 100);
        tick(b);
        near(b.heat, 400, "logic restart");
        near(b.liquids.get(Liquids.water), capacity - 100 + releaseRate, "no deferred water after overflow");
    }

    // Both runs start at full heat. Alternate steam cutoff or logic disable with a full-load step.
    static void releasePulse(HeatProducerBuild b, boolean control) {
        double consumed = 0, heat = 0;
        for (int i = 0; i < 1200; i++) {
            boolean on = i % 2 == 1;
            float input = on || control ? releaseRate * Time.delta : 0;
            b.liquids.clear();
            b.liquids.set(steam, input);
            if (control) b.control(mindustry.logic.LAccess.enabled, on ? 1 : 0, 0, 0, 0);
            tick(b);
            near(b.heat, on ? 400 : 0, "no residual release");
            near(b.liquids.get(Liquids.water), on ? input : 0, "pulse condensate");
            near(input - b.liquids.get(steam), on ? input : 0, "pulse consumption");
            consumed += input - b.liquids.get(steam);
            heat += b.heat * Time.delta;
        }
        double ratio = heat / (20 * consumed);
        near(ratio, .9765625, "pulsed recovery");
        System.out.printf("RELEASE %s dt=%.2f used=%.5f heat=%.4f ratio=%.7f%n",
            control ? "enabled" : "supply", Time.delta, consumed, heat, ratio);
    }

    // One inlet, one drain and one heat link. Only the two remote reservoirs are controlled.
    static void releasePipes(int x, float feed) {
        int y = 130;
        var b = place(releaser, x, y, 1);
        var input = place(content.block("dp-highpress-tank"), x - 3, y, 0);
        var gas = place(Blocks.pulseConduit, x - 1, y, 0);
        var drain = place(Blocks.pulseConduit, x + 1, y, 0);
        var output = place(Blocks.liquidContainer, x + 2, y, 0);
        var link = (HeatConductorBuild)place(transmitter, x, y + 1, 1);
        float level = input.block.liquidCapacity * feed;
        double used = 0, returned = 0, heat = 0;
        for (int i = -600; i < 600; i++) {
            input.liquids.set(steam, level);
            output.liquids.clear();
            tick(input, gas, b, drain, link);
            if (i >= 0) {
                used += level - input.liquids.get(steam);
                returned += output.liquids.get(Liquids.water);
                heat += link.heat;
            }
        }
        System.out.printf("RELEASE feed=%.2f steam/t=%.6f water/t=%.6f heat=%.5f%n",
            feed, used / 600, returned / 600, heat / 600);
        near((used - returned) / 600, 0, "releaser pipe mass");
        near(heat / (20 * used), .9765625, "releaser pipe efficiency");
        if (feed == 1) {
            near(used / 600, releaseRate, "releaser pipe capacity");
            near(heat / 600, 400, "loaded full heat");
            // Back up the real drain, then reopen it without touching either pipe or the releaser.
            output.liquids.set(Liquids.water, output.block.liquidCapacity);
            for (int i = 0; i < 600; i++) {
                input.liquids.set(steam, level);
                if (i >= 300) output.liquids.clear();
                tick(input, gas, b, drain, link);
                near(link.heat, 400, "heat through drain blockage and recovery");
                if (i == 299) near(b.liquids.get(Liquids.water), releaser.liquidCapacity, "blocked drain");
                if (i >= 540) near(output.liquids.get(Liquids.water), releaseRate, "condensate flow recovers");
            }
            System.out.printf("RELEASE drain blocked=300 reopened=300 water/t=%.6f heat=%.0f%n",
                output.liquids.get(Liquids.water), link.heat);
        } else {
            check(heat > 0 && heat < 400 * 600, "limited steam pressure");
        }
    }

    // Ideal lossless return pipe: transfer only the liquids already produced by the two devices.
    static void closedLoop(HeatProducer producer, int x, float initial) {
        var wave = (HeatProducerBuild)place(producer, x, 90, 0);
        var link = (HeatConductorBuild)place(transmitter, x + 1, 90, 0);
        var b = (HeatCrafterBuild)place(exchanger, x + 2, 90, 0);
        wave.liquids.set(steam, initial);
        for (int i = 0; i < 120; i++) {
            tick(wave, link, b);
            near(link.heat, wave.heat, "waveguide to link");
            near(b.heat, wave.heat, "link to exchanger");
            b.liquids.add(Liquids.water, wave.liquids.get(Liquids.water));
            wave.liquids.add(steam, b.liquids.get(steam));
            wave.liquids.set(Liquids.water, 0);
            b.liquids.set(steam, 0);
            near(b.liquids.get(Liquids.water) + wave.liquids.get(steam), initial, "closed mass");
            if (i % 2 == 1) near(wave.liquids.get(steam), initial * Math.pow(.9765625, (i + 1) / 2), "closed steam");
        }
        System.out.printf("RETURN %s 60 cycles steam=%.6f water=%.6f%n",
            producer.name, wave.liquids.get(steam), b.liquids.get(Liquids.water));
    }

    // Feed the actual two machines through a pulse conduit. Only the heat source,
    // upstream water supply and empty return tank are held at a fixed level.
    static void pair(int x, float inputHeat, boolean control) {
        int y = 130;
        var hot = (HeatCrafterBuild)place(exchanger, x, y, 0);
        source(x, y - 1, 1, inputHeat);
        var tank = place(Blocks.liquidContainer, x - 3, y, 0);
        var water = place(Blocks.pulseConduit, x - 1, y, 0);
        var gas = place(Blocks.pulseConduit, x + 2, y, 0);
        var cold = (HeatProducerBuild)place(releaser, x + 3, y, 1);
        var drain = place(Blocks.pulseConduit, x + 4, y, 0);
        var out = place(Blocks.liquidContainer, x + 5, y, 0);
        var link = (HeatConductorBuild)place(transmitter, x + 3, y + 1, 1);
        LogicBuild processor = null;
        if (control) {
            processor = (LogicBuild)place(Blocks.microProcessor, x, y + 4, 0);
            processor.links.add(new LogicLink(x, y, processor.findLinkName(exchanger), true));
            processor.updateCode(new Fi("docs/issue-15/release-control.mlog").readString("UTF-8"), false, null);
        }
        // 7500 ticks cover full control periods at a target of 160 and 2 instructions/tick.
        double used = 0, returned = 0, heat = 0;
        float low = 400, high = 0;
        for (int t = -1800; t < 7500; t++) {
            tank.liquids.set(Liquids.water, tank.block.liquidCapacity);
            out.liquids.clear();
            tick(processor, tank, water, hot, gas, cold, drain, link);
            if (t >= 0) {
                used += tank.block.liquidCapacity - tank.liquids.get(Liquids.water);
                returned += out.liquids.get(Liquids.water);
                heat += link.heat;
                low = Math.min(low, link.heat);
                high = Math.max(high, link.heat);
            }
        }
        double expected = control ? 160 : inputHeat * .9765625;
        near(heat / 7500, expected, "paired average heat");
        near(returned / 7500, expected * .0512, "paired steam converted to water");
        near((used - returned) / 7500, 0, "paired water balance");
        if (control) check(low < expected && high > expected, "expected pulses");
        else near(high - low, 0, "steady heat through a conduit");
        System.out.printf("PAIR control=%s in=%.3f water/t=%.6f returned/t=%.6f heat=%.5f range=%.4f..%.4f%n",
            control, inputHeat, used / 7500, returned / 7500, heat / 7500, low, high);
    }

    // Diagnostic only. HeatCrafter samples heat one update before spending the water.
    static void variableStep() {
        var wave = (HeatProducerBuild)place(content.block("dp-phonon-waveguide"), 60, 90, 0);
        var link = (HeatConductorBuild)place(transmitter, 61, 90, 0);
        var b = (HeatCrafterBuild)place(exchanger, 62, 90, 0);
        b.liquids.set(Liquids.water, 100);
        double used = 0;
        for (int i = 0; i < 200; i++) {
            boolean on = i % 2 == 0;
            Time.delta = on ? .95f : 1.05f;
            float input = on ? .512f * Time.delta : 0;
            wave.liquids.clear();
            wave.liquids.set(steam, input);
            tick(wave, link, b);
            used += input - wave.liquids.get(steam);
        }
        Time.delta = 1;
        System.out.printf("DIAGNOSTIC delta=.95/1.05 input=%.5f output=%.5f%n", used, b.liquids.get(steam));
    }
}

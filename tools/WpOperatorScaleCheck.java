import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.MapIO;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;
import static mindustry.content.Items.phaseFabric;

/**
 * Compile with WpEntangleCheck.java. Run WpOperatorScaleCheck Radiation.msav [operator.mlog].
 * Drive the full game update on a disposable grid with a single unlinked world processor.
 * A fixed number of script passes would hide the extra wait per grant in v1.1.
 */
public class WpOperatorScaleCheck implements ApplicationListener {
    static final Team team = Team.get(6);
    static final int seconds = 120, supply = 10;
    static String fixture, source;
    final Building[] machines = new Building[65];
    LogicBuild issuer;
    Item operator;
    int count, delta = 1;

    static class Runner extends HeadlessApplication {
        Runner() {
            super(new WpOperatorScaleCheck(), e -> { e.printStackTrace(); System.exit(1); });
        }
        void flush() { runnables.run(); }
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2)
            throw new IllegalArgumentException("WpOperatorScaleCheck Radiation.msav [operator.mlog]");
        fixture = args[0];
        source = WpEntangleCheck.loadScript(Path.of(args.length == 2 ? args[1] : "scripts/entangle-operator-wp.mlog"));
        platform = new Platform(){};
        net = new Net(null);
        new Runner();
    }

    static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    @Override public void init() {
        try { run(); } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
    }

    void run() throws java.io.IOException {
        Core.settings.setDataDirectory(Core.files.local("dist/scale13/home-" + System.nanoTime()));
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
        netClient = new NetClient();
        var map = MapIO.createMap(new Fi(Path.of(fixture).toAbsolutePath().toFile()), true);
        world.loadMap(map, map.rules());
        state.rules = map.rules();
        check(team.cores().isEmpty() && !state.rules.disableWorldProcessors, "expected free team 6 and enabled processors");
        for (var b : Groups.build) if (b instanceof LogicBuild l) l.enabled = false;
        state.rules.canGameOver = false;
        Core.graphics = new arc.mock.MockGraphics() {
            public float getDeltaTime() { return delta / 60f; }
        };
        logic.play();
        Time.setDeltaProvider(() -> delta);
        operator = content.item("dp-entangle-operator");
        check(operator != null && content.block("dp-operator-synthesizer") != null, "map needs Atomic States patches");
        // Eight columns, nine rows. Leave clear space around the last machine at (40,156).
        check(world.width() >= 165 && world.height() >= 170, "map too small for the scale grid");
        for (int x = 30; x < 165; x++) for (int y = 35; y < 170; y++) {
            var t = world.tile(x, y);
            t.setBlock(air);
            t.setFloor(stone.asFloor());
        }
        world.tile(40, 40).setBlock(worldProcessor, team);
        issuer = (LogicBuild)world.build(40, 40);
        issuer.updateCode(source);
        System.out.println("instructions=" + issuer.executor.instructions.length + " window(s)=" + seconds);
        check(issuer.executor.instructions.length == source.lines().count(), "failed to assemble operator script");

        // Keep existing machines and the processor running through each expansion and removal.
        for (int n : new int[]{1,3,4,3,8,12}) measure(n, 1, Layout.uniform);
        for (Layout mix : new Layout[]{Layout.mixed, Layout.boosted}) {
            int before = measure(3, 1, mix);
            check(measure(4, 1, mix) > before, "extra unboosted machine lowered team output");
            check(measure(3, 1, mix) == before, "removal did not restore team output");
        }
        // Record the scan limit and exercise both the old and new batch boundaries.
        for (int step = 1; step <= 3; step++) {
            if (step == 1) {
                measure(13, step, Layout.uniform);
                measure(14, step, Layout.uniform);
            } else {
                measure(4, step, Layout.uniform);
                measure(12, step, Layout.uniform);
            }
            int sixteen = measure(16, step, Layout.uniform);
            check(measure(17, step, Layout.uniform) >= sixteen * 0.98, "throughput cliff at 17");
            measure(18, step, Layout.uniform);
            measure(24, step, Layout.uniform);
            for (int limit : new int[]{32,64}) {
                int before = measure(limit, step, Layout.uniform);
                int after = measure(limit + 1, step, Layout.uniform);
                check(after >= before * 0.98, "throughput cliff after " + limit + " at delta=" + step);
                if (step == 3) {
                    // These two full batches both reach ~1205/s. Guard against slowing both sides.
                    check(before >= 1100 * seconds, "full batch below 1100 items/s at " + limit);
                    // The extra machine stays on the map. Removing its fabric must remove its grant.
                    int dry = measure(limit + 1, step, Layout.uniform, 0, limit);
                    check(dry >= before * 0.98, "idle machine slowed a batch of " + limit);
                    check(measure(limit, step, Layout.uniform) >= before * 0.98, "lost output after removal");
                }
            }
        }
        // Only 20 grants in a 33-machine scan. Moving all idle machines to the front must
        // not force a second wait. The two layouts each produce about 753 items/s at delta=3.
        int first = measure(33, 3, Layout.uniform, 0, 20);
        int last = measure(33, 3, Layout.uniform, 13, 33);
        check(Math.min(first, last) >= 700 * seconds, "sparse batch below 700 items/s");
        check(Math.abs(first - last) <= first * 0.02, "sparse throughput depends on scan order");
        int mixed = measure(33, 3, Layout.alternating, 0, 32);
        check(measure(33, 3, Layout.alternating) >= mixed * 0.98, "mixed throughput fell on resupply");
        System.out.println("PASS operator expansion, batch boundaries, sparse feed, phase use and mixed speeds");
        System.exit(0);
    }

    enum Layout {
        uniform, mixed, boosted, alternating;
        float speed(int i) {
            if (this == uniform) return 2.75f;
            if (this == alternating) return i % 2 == 0 ? 2.75f : 1f;
            if (i > 0) return 1f;
            return this == boosted ? 5f : 2.75f;
        }
    }

    void resize(int n) {
        for (int i = Math.min(count, n); i < Math.max(count, n); i++) {
            int x = 40 + 15 * (i % 8), y = 60 + 12 * (i / 8);
            if (i < n) {
                world.tile(x, y).setBlock(content.block("dp-operator-synthesizer"), team);
                world.tile(x-3, y).setBlock(content.block("dp-quantum-processor"), team);
                world.tile(x+2, y).setBlock(content.block("dp-overdrive-compacted"), team);
                world.tile(x+3, y).setBlock(powerSource, team);
                machines[i] = world.build(x, y);
            } else {
                for (int dx : new int[]{0,-3,2,3}) world.tile(x+dx, y).setAir();
                machines[i] = null;
            }
        }
        count = n;
        state.teams.updateTeamStats();
    }

    int frames() { return issuer.executor.optionalVar("frameCnt").numi(); }

    int measure(int n, int step, Layout layout) {
        return measure(n, step, layout, 0, n);
    }

    int measure(int n, int step, Layout layout, int from, int to) {
        delta = step;
        resize(n);
        int[] items = new int[n], fabric = new int[n], feed = new int[n];
        Arrays.fill(feed, from, to, supply);
        for (int i = 0; i < n; i++) {
            var b = machines[i];
            world.build(b.tileX()+2, b.tileY()).enabled = layout.speed(i) > 1;
        }
        Building projector = world.build(machines[0].tileX()+2, machines[0].tileY());
        Item booster = content.item("dp-einsteinium");
        int start = 0;
        double clock = 0;
        // Warm up for 30 seconds. Drain on every update to avoid the 100-item capacity limit.
        // Feed only the first projector in the 5x case so the engine applies its own boost.
        for (int t = -30 * 60; t < seconds * 60; t += delta) {
            if (t == 0) {
                start = frames();
                clock = state.tick;
            }
            for (int i = 0; i < n; i++) machines[i].items.set(phaseFabric, feed[i]);
            projector.items.set(booster, layout == Layout.boosted ? 1 : 0);
            projector.liquids.set(mindustry.content.Liquids.water, layout == Layout.boosted ? 5f : 0f);
            Time.delta = delta;
            logic.update();
            ((Runner)Core.app).flush();
            for (int i = 0; i < n; i++) {
                var b = machines[i];
                if (t >= 0) {
                    items[i] += b.items.get(operator);
                    fabric[i] += feed[i] - b.items.get(phaseFabric);
                }
                b.items.set(operator, 0);
            }
        }
        int rounds = frames() - start, total = Arrays.stream(items).sum();
        System.out.printf(Locale.ROOT, "%s n=%d delta=%d speed=%.2f/%.2f rounds/s=%.3f first/s=%.3f last/s=%.3f total/s=%.3f fabric=%d/%d fed=[%d,%d)%n",
            layout, n, step, machines[0].timeScale(), machines[n-1].timeScale(), rounds/(double)seconds,
            items[0]/(double)seconds, items[n-1]/(double)seconds, total/(double)seconds, fabric[0], fabric[n-1], from, to);
        check(state.tick - clock == seconds * 60 && !state.gameOver, "simulation stalled");
        check(issuer.executor.optionalVar("synCount").numi() == n, "wrong machine count after resize");
        check(rounds > 0 && (n > 12 || rounds == 20 * seconds), "unexpected rounds in 120s: " + rounds);
        if (n > 12 && to - from == n) check(total >= 800 * seconds, "large-team throughput below 800 items/s");
        for (int i = 0; i < n; i++) {
            float scale = layout.speed(i);
            check(Math.abs(machines[i].timeScale() - scale) < 0.01, "wrong speed at " + i);
            if (feed[i] == 0) {
                check(items[i] == 0 && fabric[i] == 0, "unfed machine got a grant or fabric at " + i);
                continue;
            }
            // A craft takes 120 ticks. Allow 2% for overdrive pulses (e.g. 296 vs 300 at 5x).
            double expectedFabric = seconds * 60 / (Math.ceil(120 / (scale * step)) * step);
            check(Math.abs(fabric[i] - expectedFabric) <= expectedFabric * 0.02,
                "unexpected phase use at " + i + " = " + fabric[i]);
            // One quantum processor has weight 60. Every 120 rounds the remainder phase repeats.
            int perCycle = (int)(Math.log(61) * 40 * scale);
            // For incomplete cycles, allow for staggered remainders and a batch crossing the window.
            double expected = perCycle * rounds / 120d;
            check(Math.abs(items[i] - expected) <= (n <= 12 ? 0 : 12), "wrong output at " + i + " = " + items[i]);
        }
        return total;
    }
}

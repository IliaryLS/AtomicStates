import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.MapIO;
import mindustry.net.Net;
import mindustry.net.Packet;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;
import static mindustry.content.Items.copper;

/**
 * Compile with WpEntangleCheck.java. From a scratch directory run
 * WpEntangleReplayCheck <4-team PvP.msav> <logistics.mlog> [v0.16.mlog].
 * One native server pass, then fresh client fixtures replay the encoded packets.
 * No sockets. At 60 simulated ticks/s, trigger native block snapshots every 6 s.
 * Packet sizes exclude transport headers, fan-out and compression.
 */
public class WpEntangleReplayCheck implements ApplicationListener {
    static final Team owner = Team.get(6);
    static final int interval = 360, duration = 6 * interval, batch = 31;
    static Path input;
    static String route, baseline;
    final WireNet wire = new WireNet();
    Item fuel;
    LogicBuild wp;
    Tile sender, vault, gate, belt, sink;
    byte[] savedProcessor;
    int savedPC;

    static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    public static void main(String[] args) throws Exception {
        input = Path.of(args[0]).toAbsolutePath();
        route = WpEntangleCheck.loadScript(Path.of(args[1]));
        if (args.length > 2) baseline = WpEntangleCheck.loadScript(Path.of(args[2]));
        platform = new Platform(){};
        var test = new WpEntangleReplayCheck();
        net = test.wire;
        new HeadlessApplication(test, e -> { e.printStackTrace(); System.exit(1); });
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(Core.files.local("settings-" + System.nanoTime()));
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
            netClient = new NetClient();
            var map = MapIO.createMap(new Fi(input.toFile()), true);
            world.loadMap(map, map.rules());
            state.rules = map.rules();
            check(owner.cores().isEmpty() && !state.rules.disableWorldProcessors, "need free team 6 and enabled processors");
            fuel = content.item("dp-entangle-operator");
            for (int center : new int[]{40, 70, 90}) {
                for (int x = center - 3; x <= center + 3; x++) for (int y = center - 3; y <= center + 10; y++) {
                    Tile t = world.tile(x, y);
                    check(t != null && t.build == null, "occupied test site " + t);
                    t.setAir();
                    t.setFloor(stone.asFloor());
                }
            }
            world.tile(40, 40).setBlock(coreShard, owner);
            System.out.printf("Core=%s map=%s%n", Tile.class.getProtectionDomain().getCodeSource().getLocation(), map.plainName());
            if (baseline != null) suite(baseline, true);
            suite(route, false);
            extraItem();
            burst();
            stress(false);
            stress(true);
            System.out.println("PASS packet replay");
            System.exit(0);
        } catch (Throwable e) { e.printStackTrace(); System.exit(1); }
    }

    // Decode into new packets only after rebuilding the world fixture. The
    // building reference must resolve by position to this client's processor.
    record Frame(int tick, boolean sync, byte[] data) {
        Packet decode(LogicBuild wp) {
            Packet p = sync ? new SyncVariableCallPacket() : new BlockSnapshotCallPacket();
            p.read(new Reads(new DataInputStream(new ByteArrayInputStream(data))), data.length);
            p.handled();
            if (p instanceof SyncVariableCallPacket s) check(s.building == wp, "bad processor address");
            return p;
        }
        void apply(LogicBuild wp) { decode(wp).handleClient(); }
    }

    static class WireNet extends Net {
        final List<Frame> frames = new ArrayList<>();
        boolean live, joining;
        int tick, blocks;
        WireNet() { super(null); }
        @Override public boolean server() { return live && !joining; }
        @Override public boolean client() { return live && joining; }
        @Override public boolean active() { return live; }
        @Override public void send(Object message, boolean reliable) {
            if (!live) return;
            check(!joining, "client emitted " + message.getClass());
            boolean sync = message instanceof SyncVariableCallPacket;
            if (message instanceof BlockSnapshotCallPacket p) blocks += p.amount;
            else check(message instanceof SyncVariableCallPacket s && s.value instanceof Double,
                "unexpected server packet " + message.getClass());
            check(!reliable, "unexpected reliable packet");
            var out = new ByteArrayOutputStream();
            ((Packet)message).write(new Writes(new DataOutputStream(out)));
            frames.add(new Frame(tick, sync, out.toByteArray()));
        }
    }

    void setup(String script, boolean client) {
        wire.live = false;
        state.tick = Time.time = 0;
        Time.delta = 1;
        sender = world.tile(70, 70);
        vault = world.tile(90, 90);
        gate = world.tile(90, 92);
        belt = world.tile(90, 93);
        sink = world.tile(90, 94);
        var processor = world.tile(90, 100);
        for (var tile : List.of(processor, sender, vault, gate, belt, sink)) tile.setAir();
        processor.setBlock(worldProcessor, owner);
        wp = (LogicBuild)processor.build;
        for (int i = 1; i <= 2; i++) {
            var cell = world.tile(90 + i, 100);
            cell.setAir();
            cell.setBlock(worldCell, owner);
            wp.links.add(new LogicLink(cell.x, cell.y, "cell" + i, true));
        }
        wp.updateCode(script);
        wp.efficiency = 1;
        check(wp.executor.links.length == 2 && wp.executor.instructions.length == script.lines().count(), "failed to compile");
        sender.setBlock(content.block("dp-entangle-anchor"), owner);
        vault.setBlock(content.block("dp-entangle-vault"), owner);
        vault.build.items.set(fuel, 200);
        gate.setBlock(unloader, owner);
        ((UnloaderBuild)gate.build).sortItem = copper;
        belt.setBlock(titaniumConveyor, owner, 1);
        sink.setBlock(container, owner);
        state.teams.updateTeamStats();
        wire.joining = client;
        wire.live = true;
        logicVars.update();
        check(logicVars.get("@client", true).numi() == (client ? 1 : 0) &&
            logicVars.get("@server", true).numi() == (client ? 0 : 1), "wrong role");
    }

    enum Mode { HOST, NORMAL, DUPLICATE, LOSS }
    record Result(int delivered, int unloaded, int output, int visible, int source, int vault, int fuel, int sink) {}

    void advance(int count) {
        for (int i = 0; i < count; i++) {
            state.tick++;
            wire.tick = (int)state.tick;
            logicVars.update();
            wp.updateTile();
            Time.time++;
        }
    }

    void downstream() {
        for (var tile : List.of(gate, belt)) {
            tile.build.efficiency = 1;
            tile.build.updateTile();
        }
    }

    Result run(String script, int phase, Mode mode) throws Exception {
        boolean host = mode == Mode.HOST;
        setup(script, !host);
        if (host) {
            wire.frames.clear();
            wire.blocks = 0;
        }
        int delivered = 0, unloaded = 0, output = 0, visible = 0, index = 0;
        var repeats = new ArrayList<Frame>();
        for (int tick = 1; tick <= duration; tick++) {
            if ((tick - 1) % interval == phase) {
                // SyncI checks real milliseconds independently of the game clock.
                // Keep the stock 50 ms guard intact between isolated host sends.
                if (host && tick > interval && !wire.frames.isEmpty()) Thread.sleep(55);
                sender.build.items.add(copper, batch);
            }
            int before = vault.build.items.get(copper);
            if (!host) {
                while (index < wire.frames.size() && wire.frames.get(index).tick == tick && wire.frames.get(index).sync) {
                    Frame f = wire.frames.get(index++);
                    if (mode == Mode.LOSS && tick <= interval) continue;
                    f.apply(wp);
                    if (mode == Mode.DUPLICATE) repeats.add(new Frame(tick + 24, true, f.data));
                }
                while (!repeats.isEmpty() && repeats.get(0).tick == tick) repeats.remove(0).apply(wp);
            }
            advance(1);
            int stock = vault.build.items.get(copper);
            delivered += stock - before;
            if (stock > 0) visible++;
            int oldSink = sink.build.items.get(copper);
            downstream();
            unloaded += stock - vault.build.items.get(copper);
            output += sink.build.items.get(copper) - oldSink;
            if (tick % interval == 0) {
                if (host) {
                    netServer.writeBlockSnapshots();
                    if (tick == interval) {
                        var bytes = new ByteArrayOutputStream();
                        wp.write(new Writes(new DataOutputStream(bytes)));
                        savedProcessor = bytes.toByteArray();
                        savedPC = wp.executor.counter.numi();
                    }
                } else while (index < wire.frames.size() && wire.frames.get(index).tick == tick) {
                    var snapshot = wire.frames.get(index++);
                    check(!snapshot.sync, "late sync");
                    snapshot.apply(wp);
                }
            }
        }
        if (!host) check(index == wire.frames.size() && repeats.isEmpty(), "unconsumed packets");
        var result = new Result(delivered, unloaded, output, visible, sender.build.items.get(copper),
            vault.build.items.get(copper), vault.build.items.get(fuel), sink.build.items.get(copper));
        System.out.printf("phase=%d %s %s%n", phase, mode, result);
        return result;
    }

    // A saved sync slot must not issue the first batch again on a joining client.
    // Reload just the native processor and synced blocks, not the whole world.
    void reconnect(String script, int phase) {
        setup(script, true);
        state.tick = Time.time = interval;
        logicVars.update();
        wp.read(new Reads(new DataInputStream(new ByteArrayInputStream(savedProcessor))), wp.version());
        wp.enabled = false;
        wp.updateTile();
        wp.enabled = true;
        wp.efficiency = 1;
        check(wp.executor.counter.numi() == savedPC, "join lost program counter");
        for (Frame f : wire.frames) if (!f.sync && f.tick == interval) f.apply(wp);
        int remaining = phase == 0 ? 0 : 20;
        check(sink.build.items.get(copper) == (phase == 0 ? batch : 9) &&
            vault.build.items.get(copper) == remaining, "join stock");
        int start = wp.executor.optionalVar("frameCnt").numi();
        int moved = 0;
        for (int tick = interval + 1; tick <= interval * 2 - 1; tick++) {
            // For phase zero simulate a quiet period with no further receipts.
            // In phase 300 the receiver drains before the next real delivery.
            if (phase != 0) {
                if (tick == interval + phase + 1) sender.build.items.add(copper, batch);
                for (Frame f : wire.frames) if (f.sync && f.tick == tick) f.apply(wp);
            }
            advance(1);
            int stock = vault.build.items.get(copper);
            if (phase == 0 || tick <= interval + phase) check(sender.build.items.get(copper) == 0 &&
                moved + stock == remaining && vault.build.items.get(fuel) == 200 - batch,
                "join replayed a stale delivery");
            downstream();
            moved += stock - vault.build.items.get(copper);
        }
        check(wp.executor.optionalVar("frameCnt").numi() > start + 1 &&
            moved + vault.build.items.get(copper) == remaining + (phase == 0 ? 0 : batch),
            "join failed to resume delivery");
        System.out.printf("PASS join pc=%d remaining=%d phase=%d%n", savedPC, remaining, phase);
    }

    void suite(String script, boolean old) throws Exception {
        System.out.println("instructions=" + script.lines().count() + " baseline=" + old);
        for (int phase : new int[]{0, 300}) {
            var host = run(script, phase, Mode.HOST);
            var sync = wire.frames.stream().filter(Frame::sync).toList();
            System.out.printf("blocks=%d variablePackets=%d variableBytes=%d%n",
                wire.blocks, sync.size(), sync.stream().mapToInt(f -> f.data.length).sum());
            check(wire.blocks >= 18, "missing block snapshots");
            check(host.delivered == 186 && host.source == 0 && host.fuel == 14 &&
                host.output == (phase == 0 ? 186 : 164) && host.sink == host.output, "host accounting");
            var normal = run(script, phase, Mode.NORMAL);
            check(normal.sink == host.sink && normal.vault == host.vault && normal.fuel == host.fuel, "native correction");
            if (old) {
                check(sync.isEmpty() && normal.output == (phase == 0 ? 0 : 100), "v0.16 negative control");
                continue;
            }
            check(sync.size() == 12 && sync.stream().allMatch(f -> f.data.length == 17),
                "unexpected receipt count or payload");
            check(normal.delivered == host.delivered && Math.abs(normal.output - host.output) <= 2,
                "client belt output mismatch");
            check(run(script, phase, Mode.DUPLICATE).equals(normal), "duplicate replay");
            var loss = run(script, phase, Mode.LOSS);
            check(loss.delivered == host.delivered - batch && loss.sink == host.sink &&
                loss.vault == host.vault && loss.fuel == host.fuel,
                "loss escaped native correction");
            reconnect(script, phase);
        }
    }

    void extraItem() {
        Item alloy = Objects.requireNonNull(content.item("dp-myriad-alloy"));
        wire.frames.clear();
        for (boolean client : new boolean[]{false, true}) {
            setup(route, client);
            ((UnloaderBuild)gate.build).sortItem = alloy;
            sender.build.items.set(alloy, batch);
            if (client) for (Frame f : wire.frames) f.apply(wp);
            advance(60);
            check(wire.frames.size() == 2 && sender.build.items.get(alloy) == 0 &&
                vault.build.items.get(alloy) == batch && vault.build.items.get(copper) == 0 &&
                vault.build.items.get(fuel) == 200 - batch, "DP item mismatch client=" + client);
        }
        System.out.println("PASS dp-myriad-alloy receipt and fuel");
    }

    Tile burstSetup(boolean client) {
        setup(route, client);
        wire.live = false;
        var extra = world.tile(72, 70);
        extra.setAir();
        extra.setBlock(content.block("dp-entangle-anchor"), owner);
        state.teams.updateTeamStats();
        wire.live = true;
        advance(20);
        wp.executor.optionalVar("sentSeq").setnum(1022);
        sender.build.items.set(copper, batch);
        extra.build.items.set(copper, 39);
        return extra;
    }

    // Exercise all four slots and 1023 -> 0 with two deliveries to the same
    // vault. The newer absolute balance must survive a late, older correction.
    void burst() {
        wire.frames.clear();
        var extra = burstSetup(false);
        advance(40);
        var group = List.copyOf(wire.frames);
        check(group.size() == 4 && group.stream().allMatch(f -> f.sync && f.tick == group.get(0).tick),
            "expected four receipts in one burst");
        check(sender.build.items.get(copper) == 0 && extra.build.items.get(copper) == 0 &&
            vault.build.items.get(copper) == 70 && vault.build.items.get(fuel) == 130 &&
            wp.executor.optionalVar("sentSeq").numi() == 2, "burst host");
        extra = burstSetup(true);
        for (int i = 3; i >= 0; i--) group.get(i).apply(wp);
        advance(20);
        check(sender.build.items.get(copper) == 0 && extra.build.items.get(copper) == 0 &&
            vault.build.items.get(copper) == 70 && vault.build.items.get(fuel) == 130 &&
            wp.executor.optionalVar("sentSeq").numi() == 2, "four-slot client");
        burstSetup(true);
        group.get(2).apply(wp);
        advance(20);
        check(vault.build.items.get(copper) == 70, "newer receipt depends on a missed one");
        group.get(0).apply(wp);
        advance(20);
        check(vault.build.items.get(copper) == 70 && vault.build.items.get(fuel) == 130,
            "older packet rolled back receiver");
        System.out.println("PASS four receipts, reverse arrival, sequence wrap, missing and late earlier stock");

        // A receiver may be captured or become part of shared core storage
        // between sending and applying a receipt.
        burstSetup(true);
        vault.setAir();
        vault.setBlock(content.block("dp-entangle-vault"), Team.get(2));
        group.get(2).apply(wp);
        advance(20);
        check(vault.build.items.total() == 0, "captured receiver accepted a stale packet");
        burstSetup(true);
        var core = world.tile(88, 90);
        core.setBlock(coreShard, owner);
        check(core.build.items == vault.build.items, "receiver failed to merge");
        core.build.items.set(copper, 120);
        core.build.items.set(fuel, 321);
        group.get(2).apply(wp);
        advance(20);
        check(core.build.items.get(copper) == 120 && core.build.items.get(fuel) == 321,
            "stale receipt overwrote shared core storage");
        System.out.println("PASS reject wrong owner and newly merged core");
    }

    // Real ports and processor. The load generator supplies each sender, drains
    // each receiver and replaces the fuel every tick. No periodic engine traffic
    // is injected here, so every captured packet must be a variable receipt.
    void stress(boolean fromCore) {
        wire.live = false;
        world.tile(88, 90).setAir();
        world.tile(72, 70).setAir();
        setup(route, false);
        wire.live = false;
        sender.setAir();
        final int n = 16, ticks = 7200;
        var sources = new Building[n];
        var targets = new Building[n];
        if (fromCore) {
            world.tile(42, 40).setBlock(content.block("dp-entangle-anchor"), owner);
            world.build(40, 40).onProximityUpdate();
            check(world.build(42, 40).items == world.build(40, 40).items, "missing shared sender");
            world.build(42, 40).items.clear();
        }
        for (int i = 0; i < n; i++) {
            int x = 90 + i * 4;
            world.tile(x, 84).setAir();
            if (!fromCore) world.tile(x, 84).setBlock(content.block("dp-entangle-anchor"), owner);
            if (i > 0) {
                world.tile(x, 90).setAir();
                world.tile(x, 92).setAir();
                world.tile(x, 90).setBlock(content.block("dp-entangle-vault"), owner);
                world.tile(x, 92).setBlock(unloader, owner);
                ((UnloaderBuild)world.build(x, 92)).sortItem = copper;
            }
            if (!fromCore) sources[i] = world.build(x, 84);
            targets[i] = world.build(x, 90);
            targets[i].items.set(fuel, 200);
        }
        state.teams.updateTeamStats();
        wire.frames.clear();
        wire.live = true;
        advance(600);
        check(wire.frames.isEmpty(), "idle port traffic");
        int[] orders = new int[n], hits = new int[n], previous = new int[n];
        int[] lastSend = new int[4];
        int bytes = 0, peak = 0, window = 0, maxGap = 0;
        for (int t = 1; t <= ticks; t++) {
            // Only this accelerated stress pass converts game ticks to elapsed
            // wall time for SyncI. Leave its native 50 ms comparison in place.
            for (int k = 0; k < 4; k++) if (lastSend[k] > 0)
                wp.executor.optionalVar("mail" + k).syncTime = Time.millis() - (t - lastSend[k]) * 1000L / 60;
            if (fromCore) {
                world.build(42, 40).items.set(copper, 4000);
                world.build(42, 40).items.set(fuel, 4000);
            } else for (var src : sources) src.items.set(copper, batch);
            int start = wire.frames.size();
            advance(1);
            for (int i = 0; i < n; i++) {
                int cargo = targets[i].items.get(copper);
                int qty = fromCore ? 200 : batch;
                check(cargo % qty == 0 && targets[i].items.get(fuel) == 200 - cargo, "load accounting");
                orders[i] += cargo / qty;
                targets[i].items.set(copper, 0);
                targets[i].items.set(fuel, 200);
            }
            for (int j = start; j < wire.frames.size(); j++) {
                Frame f = wire.frames.get(j);
                check(f.sync && f.data.length == 17, "unexpected load packet");
                var p = (SyncVariableCallPacket)f.decode(wp);
                bytes += f.data.length;
                int slot = j - start;
                check(slot < 4 && p.variable == wp.executor.optionalVar("mail" + slot).id, "invalid slot");
                check(wp.executor.optionalVar(p.variable).num() == 0, "old receipt retained after flush");
                lastSend[slot] = t;
                long word = ((Double)p.value).longValue();
                int x = (int)(word >>> 32 & 2047), y = (int)(word >>> 21 & 2047);
                int i = (x - 90) / 4;
                check(i >= 0 && i < n && x == 90 + i * 4, "unexpected endpoint x");
                if ((word & 255) == 255) check(!fromCore && y == 84, "bad sender address");
                else {
                    check(y == 90, "bad receiver address");
                    hits[i]++;
                    maxGap = Math.max(maxGap, t - previous[i]);
                    previous[i] = t;
                }
            }
            while (window < wire.frames.size() && wire.frames.get(window).tick <= wire.tick - 8) window++;
            peak = Math.max(peak, wire.frames.size() - window);
            check(peak <= 4, "exceeded 4 packets per 8 ticks at " + t);
        }
        for (int last : previous) maxGap = Math.max(maxGap, ticks - last);
        System.out.printf("load core=%s ticks=%d idle600=0 trades=%d packets=%d bytes=%d peak8=%d maxGap=%d%n",
            fromCore, ticks, Arrays.stream(orders).sum(), wire.frames.size(), bytes, peak, maxGap);
        System.out.println("trades per receiver " + Arrays.toString(orders));
        System.out.println("receipts per receiver " + Arrays.toString(hits));
        check(peak == 4 && Arrays.stream(orders).min().orElseThrow() > 0, "insufficient traffic");
        // Restore an independent processor and same-coordinate receiver stock,
        // then observe applications, not just addresses in outgoing packets.
        setup(route, true);
        wire.live = false;
        sender.setAir();
        if (fromCore) world.build(42, 40).items.clear();
        else for (var src : sources) src.items.clear();
        targets[0] = vault.build;
        state.teams.updateTeamStats();
        wire.live = true;
        advance(600);
        int[] applied = new int[n];
        int index = 0;
        for (int t = 1; t <= ticks + 30; t++) {
            while (index < wire.frames.size() && wire.frames.get(index).tick == wire.tick + 1)
                wire.frames.get(index++).apply(wp);
            advance(1);
            for (int i = 0; i < n; i++) {
                var items = targets[i].items;
                if (items.get(copper) == 0) continue;
                check(items.get(copper) + items.get(fuel) == 200, "load receiver mismatch");
                applied[i]++;
                items.set(copper, 0);
                items.set(fuel, 200);
            }
        }
        System.out.println("applied per receiver " + Arrays.toString(applied));
        check(index == wire.frames.size() && Arrays.equals(applied, hits), "published and applied counts differ");
        check(Arrays.stream(applied).min().orElseThrow() > 0 && maxGap < ticks / 2,
            "receiver missing receipts for a minute or longer");
    }
}

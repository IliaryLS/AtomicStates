import arc.ApplicationListener;
import arc.Core;
import arc.math.Mathf;
import arc.util.Time;
import arc.util.io.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import mapScript.StraitSalvo;
import mindustry.core.*;
import mindustry.ctype.ContentType;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import mindustry.net.Net;
import static mindustry.Vars.*;

/**
 * Run beside the staged Strait assets/ with GlintGameplay, TideCombatCheck and StraitSalvo.
 * In separate JVMs, record with "TideSyncCheck shots.bin", then replay with
 * "TideSyncCheck shots.bin 11" and "TideSyncCheck shots.bin 12". Add a final
 * 0.5 or 2 for a client with a different projectile simulation step.
 * Tests packet serialization and client dispatch, not socket delivery or late joins.
 */
public class TideSyncCheck extends TideCombatCheck {
    public static void main(String[] args) {
        if (args.length < 1 || args.length > 3)
            throw new IllegalArgumentException("TideSyncCheck shots.bin [nonzeroClientSeed [0.5|1|2]]");
        int seed = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        float step = args.length > 2 ? Float.parseFloat(args[2]) : 1f;
        check(args.length == 1 || seed != 0, "Seed zero is reserved for recording");
        check(step == .5f || step == 1f || step == 2f, "Expected a 0.5, 1 or 2 tick step");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new SteppedApp(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/sync-test/" + System.nanoTime()));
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
                logic = new TideSyncCheck();
                netServer = new NetServer();
                loadDefinitions();
                try {
                    run(Path.of(args[0]), seed, step);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                System.exit(0);
            }
        });
    }

    // A moving Apex firing broadside at 200 tiles. Each run samples the local weapon RNG.
    static Bullet[] salvo(int seed) {
        var u = vessel("apex", blue, 20);
        u.rotation = 90;
        u.vel.set(.19f, -.30f);
        var guns = Arrays.stream(u.mounts)
            .filter(m -> m.weapon.controllable && m.weapon.bullet instanceof EmptyBulletType)
            .toList();
        check(guns.size() == 9, "Expected nine proxy barrels");
        Mathf.rand.setSeed(seed);
        for (int tick = 0; tick <= 120; tick++) {
            for (var m : guns) {
                m.aimX = u.x + 200 * tilesize;
                m.aimY = u.y;
                m.rotate = true;
                m.shoot = tick == 120;
                m.weapon.update(u, m);
            }
            Time.update();
        }
        check(Groups.bullet.size() == 9, "Incomplete broadside");
        return Groups.bullet.copy().toArray(Bullet.class);
    }

    // Run the actual script update (including release) twice. Intercept only the transport
    // so duplicated, unreliable, or missing broadcasts fail without opening a server.
    static Queue<CreateBulletCallPacket> broadcast() {
        var packets = new ArrayDeque<CreateBulletCallPacket>();
        var salvo = new StraitSalvo(List.of("wake", "flux", "momentum", "apex"));
        var original = net;
        try {
            net = new Net(platform.getNet()) {
                @Override public boolean server() { return true; }
                @Override public void send(Object packet, boolean reliable) {
                    if (packet instanceof CreateBulletCallPacket shot) {
                        check(reliable, "Unreliable artillery packet");
                        packets.add(shot);
                    }
                }
            };
            salvo.update();
            salvo.update();
            check(packets.size() == 9 && Groups.bullet.size() == 9, "Expected nine shots and broadcasts");
            return packets;
        } finally {
            net = original;
        }
    }

    static void record(DataOutputStream out, CreateBulletCallPacket packet) throws IOException {
        var bytes = new ByteArrayOutputStream();
        packet.write(new Writes(new DataOutputStream(bytes)));
        out.writeInt(bytes.size());
        bytes.writeTo(out);
    }

    static CreateBulletCallPacket replay(DataInputStream in) throws IOException {
        var packet = new CreateBulletCallPacket();
        packet.read(new Reads(in), in.readInt());
        packet.handled();
        packet.handleClient();
        return packet;
    }

    // Advance only the projectile. A fractional client step needs more updates.
    static int fly(Bullet bullet) {
        int ticks = 0;
        while (bullet.isAdded() && ticks * Time.delta < 600) {
            bullet.update();
            ticks++;
        }
        check(!bullet.isAdded(), "Projectile did not expire");
        return ticks;
    }

    static void run(Path file, int seed, float step) throws IOException {
        sea();
        boolean client = seed != 0;
        if (client) net.setClientConnected();
        var proxies = salvo(seed);
        var packets = client ? null : broadcast();
        Time.delta = step;
        int divergent = 0;
        float maxError = 0;
        try (var in = client ? new DataInputStream(Files.newInputStream(file)) : null;
             var out = client ? null : new DataOutputStream(Files.newOutputStream(file))) {
            for (var b : proxies) {
                var real = b.type.fragBullet;
                check(!b.type.hittable && !b.type.collides && b.type.fragBullets == 0, "Unsafe proxy");
                check(real instanceof ArtilleryBulletType && real.hittable &&
                    content.getByID(ContentType.bullet, real.id) == real, "Unregistered DP artillery");
                float vx = b.vel.x, vy = b.vel.y, life = b.lifetime;
                int before = Groups.bullet.size();
                if (client) fly(b);
                var packet = client ? replay(in) : packets.remove();
                check(!b.isAdded() && Groups.bullet.size() == before, "Expected one shell per proxy");
                check(packet.type == real && packet.team == blue, "Wrong DP packet type or team");
                var shell = Groups.bullet.find(other -> other.type == real);
                check(shell != null && shell.damage == real.damage, "Missing shell or wrong interception HP");
                if (!client) check(shell.owner == b.owner && packet.x == b.originX && packet.y == b.originY,
                    "Lost server attribution or muzzle origin");
                float delta = Mathf.dst(vx, vy, shell.vel.x, shell.vel.y);
                if (client) {
                    if (delta > .01f || life != shell.lifetime) divergent++;
                } else {
                    check(delta < .005f && Math.abs(life - shell.lifetime) < .001f, "Lost sampled velocity or lifetime");
                    record(out, packet);
                }
                int ticks = fly(shell);
                if (client) {
                    float x = in.readFloat(), y = in.readFloat();
                    int hostTicks = in.readInt();
                    float error = Mathf.dst(shell.x, shell.y, x, y) / tilesize;
                    maxError = Math.max(maxError, error);
                    // The first update skips motion and the last rounds up to a whole step.
                    if (step == 1f) {
                        check(shell.x == x && shell.y == y && ticks == hostTicks,
                            "Client impact differs for DP bullet " + real.id);
                    } else {
                        check(error <= 1f && Math.abs(ticks * step - hostTicks) <= Math.max(1f, step),
                            "Excessive drift for DP bullet " + real.id + ": " + error + " tiles");
                    }
                } else {
                    out.writeFloat(shell.x);
                    out.writeFloat(shell.y);
                    out.writeInt(ticks);
                }
                System.out.printf("bullet=%d seed=%d localVel=%.4f/%.4f impact=%.4f/%.4f ticks=%d%n",
                    real.id, seed, vx, vy, shell.x, shell.y, ticks);
            }
            if (client) check(divergent > 0 && in.read() == -1, "No RNG difference or incomplete replay");
        }
        System.out.printf("PASS %s seed=%d step=%.1f shells=%d different local samples=%d max error=%.5f tiles%n",
            Version.buildString(), seed, step, proxies.length, divergent, maxError);
    }
}

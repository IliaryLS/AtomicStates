import arc.ApplicationListener;
import arc.Core;
import arc.math.Mathf;
import arc.util.Time;
import arc.util.io.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import mapScript.StraitSalvo;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.ctype.ContentType;
import mindustry.entities.bullet.*;
import mindustry.gen.*;
import mindustry.net.Net;
import mindustry.net.NetConnection;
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

    static class Viewer extends NetConnection {
        final Queue<CreateBulletCallPacket> shots = new ArrayDeque<>();
        Viewer(boolean ready) {
            super("in-memory");
            hasConnected = ready;
            player = Player.create();
            player.con = this;
            player.team(blue);
            player.add();
        }
        @Override public void send(Object packet, boolean reliable) {
            if (packet instanceof CreateBulletCallPacket shot) {
                check(hasConnected && reliable, "Unconfirmed recipient or unreliable artillery packet");
                shots.add(shot);
            }
        }
        @Override public void close() {}
    }

    static Viewer broadcast(StraitSalvo salvo) {
        net = new Net(null) {
            @Override public boolean active() { return true; }
            @Override public boolean server() { return true; }
            @Override public void send(Object packet, boolean reliable) {
                check(!(packet instanceof CreateBulletCallPacket), "Global broadcast to loading players");
            }
        };
        new Viewer(false);
        var viewer = new Viewer(true);
        salvo.update();
        salvo.update();
        salvo.afterUpdate();
        check(viewer.shots.size() == 9 && Groups.bullet.size() == 9, "Expected nine shots and packets");
        return viewer;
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
    static int fly(Bullet bullet, StraitSalvo host) {
        int ticks = 0;
        while (bullet.isAdded() && ticks * Time.delta < 600) {
            if (host != null) host.update();
            bullet.update();
            if (host != null) host.afterUpdate();
            ticks++;
        }
        check(!bullet.isAdded(), "Projectile did not expire");
        return ticks;
    }

    static void impact(CreateBulletCallPacket packet, BulletType type, float x, float y) {
        check(packet.type == type && type instanceof EmptyBulletType && packet.team == blue &&
            packet.x == x && packet.y == y && packet.damage == 0f, "Wrong server impact packet");
        check(!type.collides && !type.hittable && type.damage == 0 && type.splashDamageRadius <= 0 &&
            type.fragBullet == null && type.speed == 0 && type.despawnHit, "Invalid impact effect");
    }

    // Removing a round with point defence still detonates it. Shield absorption does not.
    static void intercept(StraitSalvo salvo, Viewer viewer, Bullet proxy, boolean absorb) {
        proxy.type.create(proxy.owner,blue,proxy.originX,proxy.originY,0f);
        salvo.update();
        check(viewer.shots.remove().type == proxy.type.lightningType, "Missing flight packet");
        var shell = Groups.bullet.find(b -> b.type == proxy.type.fragBullet);
        shell.update();
        shell.update();
        if (absorb) shell.absorb(); else shell.remove();
        salvo.afterUpdate();
        salvo.afterUpdate();
        if (!absorb) impact(viewer.shots.remove(),proxy.type.lightningType.fragBullet,shell.x,shell.y);
        check(viewer.shots.isEmpty(), "Duplicate or absorbed impact");
    }

    static void run(Path file, int seed, float step) throws IOException {
        arena();
        // Keep the 200-tile impact area inside the world so client damage has a live witness.
        world.beginMapLoad();
        world.resize(320,160).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
        world.endMapLoad();
        boolean client = seed != 0;
        if (client) net.setClientConnected();
        var proxies = salvo(seed);
        var host = client ? null : new StraitSalvo(List.of("wake", "flux", "momentum", "apex"));
        var viewer = client ? null : broadcast(host);
        var packets = client ? null : new ArrayDeque<>(viewer.shots);
        if (!client) viewer.shots.clear();
        var witness = client ? vessel("apex", red, 220) : null;
        Time.delta = step;
        int divergent = 0;
        float maxError = 0;
        try (var in = client ? new DataInputStream(Files.newInputStream(file)) : null;
             var out = client ? null : new DataOutputStream(Files.newOutputStream(file))) {
            for (var b : proxies) {
                var real = b.type.fragBullet;
                var visual = b.type.lightningType;
                check(!b.type.hittable && !b.type.collides && b.type.fragBullets == 0, "Unsafe proxy");
                check(real instanceof ArtilleryBulletType && real.hittable &&
                    content.getByID(ContentType.bullet, real.id) == real, "Unregistered DP artillery");
                check(visual instanceof ArtilleryBulletType && visual != real && visual.hittable &&
                    !visual.collides && !visual.despawnHit && visual.splashDamageRadius <= 0 &&
                    visual.fragBullets == 0 && !visual.fragOnHit && !visual.fragOnDespawn &&
                    !visual.fragOnAbsorb, "Unsafe client flight");
                float vx = b.vel.x, vy = b.vel.y, life = b.lifetime;
                int before = Groups.bullet.size();
                if (client) fly(b,null);
                var packet = client ? replay(in) : packets.remove();
                check(!b.isAdded() && Groups.bullet.size() == before, "Expected one shell per proxy");
                check(packet.type == visual && packet.team == blue, "Wrong DP packet type or team");
                var shell = Groups.bullet.find(other -> other.type == (client ? visual : real));
                check(shell != null && shell.damage == packet.damage && shell.damage == real.damage,
                    "Missing shell or wrong interception HP");
                float delta = Mathf.dst(vx, vy, shell.vel.x, shell.vel.y);
                if (client) {
                    if (delta > .01f || life != shell.lifetime) divergent++;
                    float x = in.readFloat(), y = in.readFloat();
                    int hostTicks = in.readInt();
                    check(world.tileWorld(x,y) != null, "Witness outside map");
                    witness.set(x,y);
                    state.teams.updateTeamStats();
                    float hp = witness.health;
                    int ticks = fly(shell,null);
                    check(Groups.bullet.size() == before - 1, "Local flight produced a secondary bullet");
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
                    var effect = replay(in);
                    impact(effect,visual.fragBullet,x,y);
                    var fx = Groups.bullet.find(other -> other.type == effect.type);
                    check(fx != null && fx.damage == 0f, "Missing or damaging impact");
                    fly(fx,null);
                    check(fx.x == x && fx.y == y && witness.health == hp, "Impact moved or predicted damage");
                    // Railgun lightning consists of short-lived harmless spark bullets.
                    for (var child : Groups.bullet.copy()) {
                        if (child.type != fx.type.lightningType) continue;
                        check(!child.type.collides && child.damage == 0f, "Unexpected secondary damage");
                        fly(child,null);
                    }
                    check(Groups.bullet.size() == before - 1, "Unexpected client fragments");
                } else {
                    check(shell.owner == b.owner && packet.x == b.originX && packet.y == b.originY,
                        "Lost server attribution or muzzle origin");
                    check(delta < .005f && Math.abs(life - shell.lifetime) < .001f, "Lost sampled velocity or lifetime");
                    record(out, packet);
                    int ticks = fly(shell,host);
                    host.afterUpdate();
                    check(viewer.shots.size() == 1, "Expected one authoritative impact");
                    var effect = viewer.shots.remove();
                    impact(effect,visual.fragBullet,shell.x,shell.y);
                    out.writeFloat(shell.x);
                    out.writeFloat(shell.y);
                    out.writeInt(ticks);
                    record(out,effect);
                }
                System.out.printf("bullet=%d seed=%d localVel=%.4f/%.4f flightEnd=%.4f/%.4f%n",
                    real.id, seed, vx, vy, shell.x, shell.y);
            }
            if (client) check(divergent > 0 && in.read() == -1, "No RNG difference or incomplete replay");
            else {
                intercept(host,viewer,proxies[0],false);
                intercept(host,viewer,proxies[0],true);
            }
        }
        System.out.printf("PASS %s seed=%d step=%.1f shells=%d different local samples=%d max flight error=%.5f tiles, exact impacts%n",
            Version.buildString(), seed, step, proxies.length, divergent, maxError);
    }
}

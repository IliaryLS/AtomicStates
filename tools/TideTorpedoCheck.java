import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.Angles;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import mapScript.StraitSalvo;
import mindustry.core.*;
import mindustry.entities.bullet.*;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.net.NetConnection;
import static mindustry.Vars.*;

/**
 * Run TideTorpedoCheck MAP.msav SALVO.bin and then repeat with --client in another JVM.
 * Both runs load the same deployed map. The client fires from deliberately stale ship
 * positions and replays stock packet bytes, without a connector or network transport.
 */
public class TideTorpedoCheck {
    static final int segment = 12;
    static final List<Team> teams = List.of(Team.sharded, Team.crux);
    static final Map<BulletType, BulletType> visuals = new HashMap<>();

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static class Viewer extends NetConnection {
        final List<CreateBulletCallPacket> packets = new ArrayList<>();
        Viewer(Team team, boolean ready) {
            super("test");
            hasConnected = ready;
            player = Player.create();
            player.con = this;
            player.team(team);
            player.add();
        }
        public void close() {}
        public void send(Object packet, boolean reliable) {
            if (packet instanceof CreateBulletCallPacket p) {
                check(reliable && hasConnected, "Unreliable flight or delivery before confirmation");
                packets.add(p);
            }
        }
    }

    static void launch(boolean client) {
        boolean newport = "newport-v1".equals(state.rules.tags.get("tide-mode"));
        for (var team : teams) {
            float x = (newport ? 210 : 140) * tilesize;
            float y = (newport ? 310 : 144) * tilesize + (team == Team.crux ? 3 : -3) * tilesize;
            var ship = content.unit("dp-flux").spawn(team, x, y);
            ship.rotation = 90;
            ship.vel.set(0, .5f);
            var tubes = Arrays.stream(ship.mounts).filter(m -> m.weapon.bullet.underwater).toList();
            check(tubes.size() == 2, "Expected two triple tubes");
            for (var mount : tubes) {
                var proxy = mount.weapon.bullet;
                check(proxy instanceof EmptyBulletType && proxy.collidesGround && !proxy.collides &&
                    !proxy.hittable && !proxy.fragOnHit && !proxy.fragOnDespawn && proxy.fragBullets == 0 &&
                    proxy.damage == 0 && proxy.fragBullet instanceof BasicBulletType &&
                    proxy.lightningType instanceof BasicBulletType, "Unsafe or missing network tube");
                visuals.put(proxy.fragBullet, proxy.lightningType);
            }
            for (int i = -60; i <= 0; i++) {
                ship.y = y + i * ship.vel.y + (client ? 8 : 0);
                for (var m : tubes) {
                    m.rotate = true;
                    m.aimX = x + 80 * tilesize;
                    m.aimY = y + (client ? 48 : 0);
                    m.shoot = i == 0;
                    m.weapon.update(ship, m);
                }
            }
            check(Groups.bullet.count(b -> b.owner == ship && b.type instanceof EmptyBulletType) == 6,
                "Expected exactly six muzzle proxies for " + team);
        }
        check(Groups.bullet.size() == 12, "Local weapons leaked extra torpedoes");
    }

    static void record(Viewer viewer, DataOutputStream out, int life) throws IOException {
        var live = Groups.bullet.copy().select(b -> visuals.containsKey(b.type));
        check(live.size == 12 && viewer.packets.size() == 12, "Expected six rounds per side, got " +
            live.size + " live and " + viewer.packets.size() + " sent");
        for (var p : viewer.packets) {
            var real = live.find(b -> visuals.get(b.type) == p.type && b.team == p.team &&
                b.x == p.x && b.y == p.y && Angles.angleDist(b.vel.angle(), p.angle) < .01f);
            check(real != null && real.owner instanceof Unit && real.damage == 3050 * real.damageMultiplier() &&
                real.type.underwater && real.type.hittable && real.type.collides &&
                real.type.status == content.statusEffect("dp-flooding"), "Wrong owner, damage or flight");
            live.remove(real);
            out.writeFloat(real.x);
            out.writeFloat(real.y);
            out.writeFloat(real.vel.x);
            out.writeFloat(real.vel.y);
            out.writeInt(life);
            var bytes = new ByteArrayOutputStream();
            p.write(new Writes(new DataOutputStream(bytes)));
            out.writeInt(bytes.size());
            bytes.writeTo(out);
        }
        viewer.packets.clear();
    }

    static void host(DataOutputStream out) throws IOException {
        var salvo = new StraitSalvo(List.of("wake", "flux", "momentum", "apex", "frontier"));
        Events.on(EventType.UnitDamageEvent.class, e -> salvo.hit(e.bullet));
        salvo.setOnMainShot(ship -> { throw new AssertionError("Launching a torpedo revealed its owner"); });
        net = new Net(null) {
            public boolean active() { return true; }
            public boolean server() { return true; }
            public void send(Object p, boolean reliable) {
                check(!(p instanceof CreateBulletCallPacket), "Global broadcast reaches loading players");
            }
        };
        var peer = new Viewer(Team.sharded, true);
        var late = new Viewer(Team.crux, false);
        launch(false);
        for (int tick = 0; tick <= segment; tick++) {
            salvo.update();
            if (tick == 0 || tick == segment) record(peer, out, segment);
            if (tick == 5) {
                salvo.joined(late.player);
                late.hasConnected = true;
                salvo.joined(late.player);
                record(late, out, segment - tick);
            }
            if (tick == segment) record(late, out, segment);
            check(peer.packets.isEmpty() && late.packets.isEmpty(), "Duplicate segment at tick " + tick);
            for (var b : Groups.bullet.copy()) b.update();
            salvo.afterUpdate();
            state.tick++;
        }
        endings(salvo, peer, late);
    }

    static void endings(StraitSalvo salvo, Viewer peer, Viewer late) {
        // End several live runs inside one segment. Only an actual collision damages a unit.
        var torps = Groups.bullet.copy().select(b -> b.team == Team.sharded);
        var hit = torps.get(0);
        var shore = torps.get(1);
        var intercepted = torps.get(2);
        var expired = torps.get(3);
        var target = content.unit("dp-apex").spawn(Team.crux, hit.x, hit.y);
        float hp = target.health;
        salvo.update();
        hit.collision(target, hit.x, hit.y);
        check(target.health < hp && !hit.isAdded(), "Missing server hit");
        var land = Team.sharded.core().tile;
        shore.tileRaycast(land.x, land.y, land.x, land.y);
        check(!shore.isAdded() && shore.hit, "No terrain collision");
        intercepted.remove();
        expired.time = expired.lifetime - 1;
        expired.update();
        torps.get(4).absorb();
        salvo.afterUpdate();
        salvo.afterUpdate();
        for (var viewer : List.of(peer, late)) {
            check(viewer.packets.size() == 4, "Duplicate, missing or absorbed ending");
            for (var b : List.of(hit, shore, intercepted, expired)) {
                var flight = visuals.get(b.type);
                var effect = b == hit ? flight.fragBullet : flight.lightningType;
                check(viewer.packets.stream().filter(p -> p.type == effect && p.team == b.team &&
                    p.damage == 0 && p.x == b.x && p.y == b.y).count() == 1,
                    "Wrong torpedo ending at " + b.x + "," + b.y);
            }
            viewer.packets.clear();
        }
        salvo.joined(late.player);
        check(late.packets.size() == 7 && peer.packets.isEmpty(), "Removed torpedoes replayed");
        System.out.println("PASS hit, shore, interception, expiry, absorption, late survivors");
    }

    static void client(DataInputStream in) throws IOException {
        net.setClientConnected();
        launch(true);
        for (var b : Groups.bullet.copy()) {
            for (int i = 0; i < 600 && b.isAdded(); i++) b.update();
        }
        check(Groups.bullet.isEmpty(), "Client fired a local torpedo");
        var target = content.unit("dp-apex").spawn(Team.crux, 0, 0);
        float hp = target.health;
        for (int batch = 0; batch < 4; batch++) {
            int blue = 0;
            for (int i = 0; i < 12; i++) {
                float x = in.readFloat(), y = in.readFloat(), vx = in.readFloat(), vy = in.readFloat();
                int life = in.readInt();
                var p = new CreateBulletCallPacket();
                p.read(new Reads(in), in.readInt());
                p.handled();
                p.handleClient();
                if (p.team == Team.sharded) blue++;
                var visual = Groups.bullet.first();
                check(Groups.bullet.size() == 1 && visuals.containsValue(visual.type) &&
                    visual.x == x && visual.y == y && visual.vel.dst(vx, vy) < .005f &&
                    Math.abs(visual.lifetime - life) < .001f, "Client segment diverged from real torpedo");
                check(visual.damage == 0 && !visual.type.collides && !visual.type.hittable &&
                    !visual.type.absorbable && !visual.type.despawnHit && visual.type.splashDamageRadius <= 0,
                    "Client flight can hit, intercept or detonate");
                target.set(x, y);
                check(!visual.collides(target), "Local hit prediction");
                for (int t = 0; t < life; t++) visual.update();
                check(Groups.bullet.isEmpty() && target.health == hp &&
                    !target.hasEffect(content.statusEffect("dp-flooding")), "Local damage, flood or extra flight");
            }
            check(blue == 6, "Wrong torpedo teams");
        }
        check(in.read() == -1, "Unexpected flight data");
    }

    public static void main(String[] args) {
        check(args.length == 2 || args.length == 3 && args[2].equals("--client"),
            "TideTorpedoCheck MAP.msav SALVO.bin [--client]");
        platform = new Platform(){};
        net = new Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            public void init() {
                try {
                    Core.settings.setDataDirectory(Core.files.local("dist/torpedo-" + System.nanoTime()));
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
                    SaveIO.load(new Fi(args[0]));
                    state.set(GameState.State.playing);
                    Time.delta = 1;
                    var file = Path.of(args[1]);
                    if (args.length == 2) {
                        try (var out = new DataOutputStream(Files.newOutputStream(file))) { host(out); }
                    } else {
                        try (var in = new DataInputStream(Files.newInputStream(file))) { client(in); }
                    }
                    System.out.printf("PASS %s %s torpedo %s: 6 per side, late join and next segment%n",
                        Version.buildString(), state.rules.tags.get("tide-mode"), args.length == 2 ? "host" : "client");
                    System.exit(0);
                } catch (Throwable error) { error.printStackTrace(); System.exit(1); }
            }
        }, error -> { error.printStackTrace(); System.exit(1); });
    }
}

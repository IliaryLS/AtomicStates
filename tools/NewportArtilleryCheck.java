import arc.util.io.Reads;
import arc.util.io.Writes;
import java.io.*;
import java.util.*;
import mapScript.StraitSalvo;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.EmptyBulletType;
import mindustry.gen.*;
import mindustry.net.Net;
import mindustry.net.NetConnection;
import static mindustry.Vars.*;

/** Run with the scripted Newport map. Exercises real fleet multipliers and a loading connection. */
public class NewportArtilleryCheck extends NewportCheck {
    public static void main(String[] args) { launch(args, new NewportArtilleryCheck()); }

    static class Viewer extends NetConnection {
        final Queue<CreateBulletCallPacket> queue = new ArrayDeque<>();
        Viewer(boolean connected) {
            super("test");
            player = Player.create();
            player.con = this;
            player.team(blue);
            player.add();
            hasConnected = connected;
        }
        @Override public void close() {}
        @Override public void send(Object packet, boolean reliable) {
            if (!(packet instanceof CreateBulletCallPacket p)) return;
            check(reliable && hasConnected, "Broadcast before world load");
            var out = new ByteArrayOutputStream();
            p.write(new Writes(new DataOutputStream(out)));
            var copy = new CreateBulletCallPacket();
            copy.read(new Reads(new DataInputStream(new ByteArrayInputStream(out.toByteArray()))), out.size());
            copy.handled();
            queue.add(copy);
        }
    }

    @Override void checkProfile(mindustry.maps.Map map) {
        check("newport-v1".equals(state.rules.tags.get("tide-mode")), "Wrong map");
    }

    static void flight(CreateBulletCallPacket p, Bullet shell) {
        check(p.type instanceof ArtilleryBulletType && p.type != shell.type && p.team == shell.team,
            "Expected inert network artillery");
        check(p.damage == shell.damage && p.x == shell.x && p.y == shell.y,
            "Wrong interception HP or position");
        p.handleClient();
        var display = Groups.bullet.find(b -> b.type == p.type);
        check(display != null && display.damage == shell.damage && display.vel.dst(shell.vel) < .005f &&
            Math.abs(display.lifetime - (shell.lifetime - shell.time)) < .001f, "Replay diverged");
        check(!display.type.despawnHit && display.type.splashDamageRadius <= 0 && display.type.fragBullets == 0,
            "Client can still predict damage");
        display.remove();
    }

    @Override void prepareFleet() {
        for (int wave=1; wave<=10; wave++) {
            for (var u : Groups.unit.copy()) if (u.team == red) u.remove();
            logic.runWave();
            tick(30);
        }
        var friend = content.unit("dp-apex").spawn(blue, 210 * tilesize, 305 * tilesize);
        var regular = Groups.unit.find(u -> u.team == red && u.type.name.equals("dp-apex") && u.flag != 702);
        var boss = Groups.unit.find(u -> u.team == red && u.flag == 702);
        var cruiser = Groups.unit.find(u -> u.team == red && u.type.name.equals("dp-momentum"));
        tick(3);
        for (var b : Groups.bullet.copy()) b.remove();
        var guns = new StraitSalvo(List.of("wake","flux","momentum","apex","frontier"));
        net = new Net(null) {
            @Override public boolean active() { return true; }
            @Override public boolean server() { return true; }
            @Override public void send(Object p, boolean reliable) {
                check(!(p instanceof CreateBulletCallPacket), "Duplicate global broadcast");
            }
        };
        var peer = new Viewer(true);
        var joining = new Viewer(false);
        int total = 0;
        for (var ship : new Unit[]{friend, regular, boss, cruiser}) {
            int barrels = 0;
            for (var mount : ship.mounts) {
                if (!(mount.weapon.bullet instanceof EmptyBulletType proxy) ||
                    !(proxy.fragBullet instanceof ArtilleryBulletType real)) continue;
                proxy.create(ship, ship.team, ship.x, ship.y, 170f, -1f, 1f, .7f, null);
                guns.update();
                var shell = Groups.bullet.find(b -> b.type == real && b.owner == ship);
                check(shell.owner == ship && shell.damage == real.damage * shell.damageMultiplier(),
                    "Lost server owner or applied multipliers twice");
                flight(peer.queue.remove(), shell);
                if (barrels++ == 0) {
                    System.out.printf("PASS %s %s boss=%s first round HP %.2f%n",
                        ship.team, ship.type.name, ship == boss, shell.damage);
                }
                total++;
            }
            check(barrels == (ship == cruiser ? 8 : 9), "Missing barrels");
        }
        check(total == 35 && peer.queue.isEmpty() && joining.queue.isEmpty(), "Shot count");
        var rounds = Groups.bullet.copy().select(b -> b.type instanceof ArtilleryBulletType);
        check(rounds.size == total, "Unexpected real artillery count");
        for (Bullet b : rounds) {
            for (int i=0; i<12; i++) b.update();
            b.damage -= 20f; // Partially intercepted in flight.
        }
        rounds.first().absorb();
        guns.afterUpdate();
        guns.joined(joining.player);
        check(joining.queue.isEmpty(), "Unconfirmed connection received a replay");
        joining.hasConnected = true;
        guns.joined(joining.player);
        check(joining.queue.size() == total - 1 && peer.queue.isEmpty(), "Join replay duplicated or incomplete");
        for (var p : joining.queue) {
            var shell = Groups.bullet.find(b -> b.type instanceof ArtilleryBulletType &&
                b.team == p.team && b.x == p.x && b.y == p.y && b.damage == p.damage);
            check(shell != null, "Unknown replayed round");
            flight(p, shell);
        }
        joining.queue.clear();
        guns.update();
        for (var b : rounds) if (b.isAdded()) b.remove();
        guns.afterUpdate();
        check(peer.queue.size() == total - 1 && joining.queue.size() == total - 1, "Wrong impact count");
        check(peer.queue.stream().allMatch(p -> p.type instanceof EmptyBulletType && p.damage == 0f),
            "Wrong impact payload");
        System.out.println("PASS 35 server/peer rounds, 1 absorbed, 34 late flights at current HP and TTL, 34 impacts per peer");
        System.exit(0);
    }
}

import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.EventType.UnitDamageEvent;
import mindustry.game.Team;
import mindustry.gen.*;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against the v160.8 server and run from the repository root. */
public class TideCombatCheck extends GlintGameplay {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/tide-test/" + System.nanoTime()));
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
                var test = new TideCombatCheck();
                logic = test;
                netServer = new NetServer();
                loadDefinitions();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    static void sea() {
        arena();
        for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
        state.tick = 0;
    }

    @Override void tick() {
        state.tick += Time.delta;
        super.tick();
    }

    void ticks(int frames) {
        for (int i = 0; i < frames; i++) tick();
    }

    static Unit vessel(String name, Team team, int x) {
        var u = type(name).spawn(team, x * tilesize, 80 * tilesize);
        u.controller(new NoAI());
        u.rotation = team == blue ? 0 : 180;
        return u;
    }

    int torpedoHits;

    void runChecks() {
        wake();
        Events.on(UnitDamageEvent.class, e -> {
            if (e.bullet.team == blue && e.bullet.type.underwater) torpedoHits++;
        });
        // Isolate torpedo damage, then include the deck guns in actual salvos.
        flux(14, true, false, 6);
        flux(17, true, false, 5);
        flux(14, false, false, 6);
        flux(17, false, false, 5);
        flux(20, false, false, 4);
        flux(35, false, false, 2);
        flux(35, false, true, 0);
        dodge();
        momentum();
        apex(0, 6);
        apex(90, 9);
        apex(180, 3);
        // Repeat the triangle with the standard player command AI, no direct weapon input.
        commanded("flux", "apex", 14);
        commanded("momentum", "flux", 30);
        commanded("apex", "momentum", 35);
    }

    static int shots(Unit u, int from, int to) {
        int result = 0;
        for (int i = from; i < to; i++) result += u.mounts[i].totalShots;
        return result;
    }

    void wake() {
        sea();
        var wake = vessel("wake", blue, 50);
        var sub = vessel("cyanonorm", red, 64);
        var surface = vessel("cyanonorm", red, 36);
        check(wake.type.fogRadius == 32 && type("flux").fogRadius == 38 &&
            type("apex").fogRadius == 24 && type("apex").range == 52 * tilesize, "scouting ranges");
        var echo = content.statusEffect("dp-echoing");
        var diving = content.statusEffect("dp-diving");
        sub.aim(wake);
        sub.controlWeapons(true);
        ticks(35);
        sub.controlWeapons(false);
        check(shots(sub, 0, 2) == 1 && sub.getDuration(diving) > 0 &&
            sub.healthMultiplier == 5 && sub.speedMultiplier == .5f, "Cyanonorm did not dive after firing");
        wake.aim(sub);
        wake.controlWeapons(true);
        ticks(4);
        wake.controlWeapons(false);
        check(shots(wake, 0, 2) == 1 && !sub.damaged(), "sonar should precede the cannon hit");
        check(sub.getDuration(diving) == 0 && sub.getDuration(echo) > 0 &&
            sub.healthMultiplier == 1 && sub.speedMultiplier == .5f, "sonar did not replace Diving with Echoing");
        check(surface.getDuration(echo) == 0 && surface.speedMultiplier == 1, "sonar slowed surfaced sub");
        ticks(45);
        check(shots(wake, 2, 4) == 0, "depth charge wasted on distant target");
        check(shots(wake, 4, 5) == 1 && sub.health == sub.maxHealth - 80, "expected full cannon damage");
        System.out.printf("PASS Wake 14 tiles, sonar removed Diving and retained half speed, cannon HP %.0f%n", sub.health);
        ticks(480);
        check(sub.getDuration(echo) == 0 && sub.speedMultiplier == 1, "Echoing did not expire");

        // No manual firing. Only the independent depth charges may engage at this distance.
        sea();
        wake = vessel("wake", blue, 50);
        sub = vessel("cyanonorm", red, 55);
        sub.apply(diving, 80);
        ticks(65);
        check(shots(wake, 0, 2) == 0 && shots(wake, 4, 5) == 0 && shots(wake, 2, 4) > 0,
            "automatic depth charge attack failed");
        check(sub.damaged() && sub.getDuration(diving) == 0 && sub.getDuration(echo) > 0 &&
            sub.healthMultiplier == 1 && sub.speedMultiplier == .5f, "depth charges failed to break Diving");
        System.out.printf("PASS Wake 5 tiles, depth charges fired %d, alone triggered Echoing, HP %.2f%n",
            shots(wake, 2, 4), sub.health);
    }

    // Two real triple launchers, no edits to bullet trajectories, target health or armor.
    void flux(int distance, boolean tubesOnly, boolean island, int expected) {
        sea();
        torpedoHits = 0;
        if (island) {
            for (int y = 70; y <= 90; y++) world.tile(64, y).setFloor(Blocks.stone.asFloor());
        }
        var flux = vessel("flux", blue, 50);
        var apex = vessel("apex", red, 50 + distance);
        check(apex.health == 15000 && apex.armor == 18, "Apex HP/armor");
        if (tubesOnly) flux.mounts[2].reload = flux.mounts[3].reload = 60;
        flux.aim(apex);
        flux.controlWeapons(true);
        ticks(5);
        flux.controlWeapons(false);
        ticks(162);
        check(shots(flux, 0, 1) == 3 && shots(flux, 1, 2) == 3, "expected two triple torpedo salvos");
        check(shots(flux, 2, 4) == (tubesOnly ? 0 : 2), "unexpected deck gun count");
        check(torpedoHits == expected, "torpedo hits at " + distance + " tiles: " + torpedoHits);
        check(apex.dead == (expected == 6), "unexpected sinking at " + expected + " hits");
        if (tubesOnly && expected == 5) check(apex.health == 1090, "five torpedoes should leave 1090 HP");
        if (island) check(!apex.damaged(), "torpedoes crossed dry land");
        System.out.printf("PASS Flux %d tiles (%s), %d/6 torpedoes hit, Apex %s%n", distance,
            tubesOnly ? "tubes only" : island ? "island" : "all guns", torpedoHits, apex.dead ? "sunk" : apex.health + " HP");
    }

    // Keep the salvo aimed at the original position, move the ship under its own propulsion.
    void dodge() {
        sea();
        torpedoHits = 0;
        var flux = vessel("flux", blue, 50);
        var apex = vessel("apex", red, 85);
        apex.rotation = 90;
        float y = apex.y;
        flux.aim(apex);
        flux.controlWeapons(true);
        var course = new arc.math.geom.Vec2(0, apex.speed());
        for (int t = 0; t < 165; t++) {
            if (t >= 5) apex.moveAt(course);
            tick();
        }
        check(apex.y > y && shots(flux, 0, 2) == 6 && torpedoHits == 1 && apex.health == 12218,
            "moving Apex should take one hit instead of two");
        System.out.printf("PASS Apex moved %.1f tiles across a 35-tile salvo, one hit%n", (apex.y - y) / tilesize);
        ticks(1035);
        check(shots(flux, 0, 2) == 6, "tubes reloaded before 1200 ticks");
        tick();
        check(shots(flux, 0, 2) == 12, "second salvo delayed after 1200 ticks");
        System.out.println("PASS Flux fired its second six-torpedo salvo after 1200 ticks");
    }

    void commanded(String hull, String target, int distance) {
        sea();
        var ship = type(hull).spawn(blue, 50 * tilesize, 80 * tilesize);
        ship.rotation = 90;
        var enemy = vessel(target, red, 50 + distance);
        ship.command().commandTarget(enemy);
        ticks(230);
        check(enemy.dead, hull + " did not engage " + target + " under CommandAI");
        System.out.printf("PASS CommandAI %s sank stationary %s at %d tiles%n", hull, target, distance);
    }

    void momentum() {
        sea();
        var cruiser = vessel("momentum", blue, 50);
        var flux = vessel("flux", red, 80);
        var air = UnitTypes.zenith.spawn(red, cruiser.x, cruiser.y + 16 * tilesize);
        air.controller(new NoAI());
        cruiser.aim(flux);
        cruiser.controlWeapons(true);
        ticks(85);
        check(shots(cruiser, 0, 4) == 8 && flux.health == 400, "cruiser failed to hit with all eight shells");
        check(shots(cruiser, 4, cruiser.mounts.length) > 0 && air.damaged(), "AA did not engage aircraft");
        System.out.printf("PASS Momentum 30 tiles, 8 shells, Flux HP %.0f, simultaneous AA at 16 tiles dealt %.2f%n",
            flux.health, air.maxHealth - air.health);
    }

    void apex(int angle, int expected) {
        sea();
        var apex = vessel("apex", blue, 50);
        apex.rotation = angle;
        var cruiser = vessel("momentum", red, 85);
        apex.aim(cruiser);
        apex.controlWeapons(true);
        ticks(200);
        check(shots(apex, 0, 3) == expected && shots(apex, 3, apex.mounts.length) == 0, "firing arcs at " + angle);
        check(cruiser.damaged() && cruiser.dead == (angle == 90), "unexpected cruiser outcome at " + angle);
        System.out.printf("PASS Apex 35 tiles at %d degrees, %d shells, Momentum %s%n", angle, expected,
            cruiser.dead ? "sunk" : cruiser.health + " HP");
    }
}

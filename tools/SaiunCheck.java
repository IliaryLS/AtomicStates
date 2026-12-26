import arc.*;
import arc.backend.headless.HeadlessApplication;
import arc.util.Time;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.EventType.UnitDamageEvent;
import mindustry.ai.types.MissileAI;
import mindustry.gen.*;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java against the v160.8 server and run from the repository root. */
public class SaiunCheck extends GlintGameplay {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/saiun-test/" + System.nanoTime()));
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
                var test = new SaiunCheck();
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

    // Use the actual catapult, steering provided by the carrier and the aircraft's own weapons.
    Unit launch(Building target) {
        var ship = type("frontier").spawn(blue, 30 * tilesize, 80 * tilesize);
        ship.rotation = 0;
        ship.controller(new NoAI());
        ship.aim(target);
        ship.controlWeapons(true);
        Unit jet = null;
        for (int t = 0; t < 200 && jet == null; t++) {
            tick();
            jet = Groups.unit.find(u -> u.type == type("frontier-saiun"));
        }
        ship.controlWeapons(false);
        check(jet != null && jet.controller() instanceof MissileAI ai && ai.shooter == ship,
            "missing catapult launch or guidance");
        return jet;
    }

    void overflight() {
        sea();
        world.tile(70, 80).setBlock(Blocks.thoriumWallLarge, red);
        world.tile(90, 80).setBlock(Blocks.thoriumWallLarge, red);
        var obstacle = world.build(70, 80);
        var target = world.build(90, 80);
        var jet = launch(target);
        var rocket = jet.mounts[0].weapon.bullet;
        var bomb = jet.mounts[4].weapon.bullet;
        boolean fired = false, dropped = false;
        int first = 0, second = 0;
        for (int t = 1; t < 1800; t++) {
            tick();
            check(jet.isValid() && !jet.damaged(), "premature loss at tick " + t + ", x=" + jet.x / tilesize);
            if (first == 0 && jet.buildOn() == obstacle) first = t;
            if (second == 0 && jet.buildOn() == target) second = t;
            if (!fired) fired = Groups.bullet.contains(b -> b.type == rocket && b.owner == jet);
            if (!dropped) dropped = Groups.bullet.contains(b -> b.type == bomb && b.owner == jet);
        }
        check(first > 0 && second > first, "did not fly over both buildings");
        int rockets = jet.mounts[0].totalShots + jet.mounts[1].totalShots;
        check(fired && dropped && rockets >= 16 && obstacle.damaged(), "missing rockets, bomb or ground hits");
        System.out.printf("PASS Saiun crossed obstacle t%d and aim point t%d, %d rockets, bomb released, HP %.0f%n",
            first, second, rockets, jet.health);
        tick();
        check(jet.dead, "fuel did not expire at 1800 ticks");
        for (int i = 0; i < 12; i++) tick();
        check(!jet.isAdded(), "wreck was not removed");
        System.out.println("PASS Saiun expired at 1800 ticks and was removed");
    }

    void flak() {
        sea();
        world.tile(90, 80).setBlock(Blocks.thoriumWallLarge, red);
        var jet = launch(world.build(90, 80));
        int[] hits = {0};
        Events.on(UnitDamageEvent.class, e -> {
            if (e.unit == jet && e.bullet.team == red && e.bullet.type instanceof mindustry.entities.bullet.FlakBulletType)
                hits[0]++;
        });
        for (int x : new int[]{65, 78, 91}) {
            for (int y : new int[]{72, 88}) {
                var ship = type("momentum").spawn(red, x * tilesize, y * tilesize);
                ship.controller(new NoAI());
            }
        }
        int t = 0;
        while (!jet.dead && t < 600) {
            tick();
            t++;
        }
        check(hits[0] > 0 && jet.dead, "cruiser flak did not shoot down Saiun, hits=" + hits[0] + " HP=" + jet.health);
        System.out.printf("PASS Momentum AA shot down Saiun at t%d, %d damage events%n", t, hits[0]);
    }

    void runChecks() {
        overflight();
        flak();
    }
}

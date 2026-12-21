import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.math.Angles;
import arc.math.geom.Vec2;
import java.util.Locale;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.core.*;
import mindustry.type.UnitType;

import static mindustry.Vars.*;

/** Compile alongside GlintGameplay.java against server v160.8 and run from the repository root. */
public class PlantagoFlightCheck extends GlintGameplay {
    record Flight(float speed, float accel, float drag, float rotate) {
        Flight(UnitType t) { this(t.speed, t.accel, t.drag, t.rotateSpeed); }
        void apply(UnitType t) {
            t.speed = speed;
            t.accel = accel;
            t.drag = drag;
            t.rotateSpeed = rotate;
        }
    }

    record Result(int ramp, int brake, float carry, float drift) {}

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/plantago-flight/" + System.nanoTime()));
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
                var test = new PlantagoFlightCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    void runChecks() {
        loadDefinitions();
        arena();
        System.out.println("Distances in tiles. Ticks at 60 Hz. Turn rate in degrees/tick. * = test CommandAI.");
        System.out.println("group    unit                    speed accel  drag  rot   hit omni face strafe " +
            " 90%  coast60  5%  brake  carry  headRate  head90  vel45  drift90");
        for (String id : new String[]{"mono","poly","mega","quad","oct","flare","horizon","zenith","antumbra","eclipse"})
            measure("vanilla", content.unit(id));
        for (String id : new String[]{"glint","skim","equinox","frontier-equinox"}) measure("glint", type(id));

        // Only flight parameters change in the bceb474 replay. All runs use the same move commands.
        compare("plantago", 2.1f, new Flight(1.95f, .12f, .06f, 8));
        compare("centaurea", 3.6f, new Flight(2.95f, .1f, .05f, 12));
        compare("lilium", 2.6f, new Flight(2.45f, .06f, .026f, 5));
        compare("nelumbo", 2.25f, new Flight(1.5f, .05f, .021f, 2.4f));
        compare("lycoris", 1.85f, new Flight(1.1f, .04f, .018f, 1.5f));
        compare("bulbil", 3.25f, new Flight(2.9f, .12f, .06f, 11));
        System.out.println("PASS six flight profiles, release, reversal and right-angle orders");
    }

    void compare(String id, float oldSpeed, Flight expected) {
        var t = type(id);
        var current = new Flight(t);
        check(t.omniMovement && current.equals(expected), "flight settings " + t + " " + current);
        Result before;
        try {
            new Flight(oldSpeed, .5f, .05f, 5f).apply(t);
            before = measure("bceb474", t);
        } finally {
            current.apply(t);
        }
        var after = measure("current", t);
        check(after.ramp > before.ramp && after.brake > before.brake &&
            after.carry > before.carry && after.drift > before.drift, "inertia regression " + id);
    }

    Result measure(String group, UnitType t) {
        // Wobble changes x/y by a unit-ID-dependent sine wave, independent of velocity.
        boolean wobble = t.wobble;
        try {
            t.wobble = false;
            return maneuvers(group, t);
        } finally {
            t.wobble = wobble;
        }
    }

    Result maneuvers(String group, UnitType t) {
        int ramp = 0, release = 0, brake = 0, head = 0, bend = 0;
        float coast = 0, carry = 0, drift = 0, rate = 0;
        boolean override = false;
        for (int test = 0; test < 3; test++) {
            var u = t.spawn(blue, 60 * tilesize, 50 * tilesize);
            u.rotation = 0;
            // Autonomous drones cannot normally receive player orders. Only in this isolated
            // measurement, give them the same CommandAI as the other aircraft.
            if (!(u.controller() instanceof CommandAI)) {
                u.controller(new CommandAI());
                override = true;
            }
            var ai = u.command();
            ai.command(UnitCommand.moveCommand);
            check(ai.currentCommand() == UnitCommand.moveCommand, "move order " + t);
            ai.commandPosition(new Vec2(150 * tilesize, u.y));
            for (int n = 1; n <= 250; n++) {
                tick();
                if (ramp == 0 && u.vel.x >= t.speed * .90f) ramp = n;
                if (u.vel.x >= t.speed * .999f) break;
            }
            check(u.isFlying() && Math.abs(u.vel.x / t.speed - 1) < .0011f, "cruise " + t + " " + u.vel);
            float startX = u.x, speed = u.vel.x;
            if (test == 0) {
                ai.clearCommands();
                for (int n = 1; n <= 300; n++) {
                    tick();
                    if (n == 60) coast = (u.x - startX) / tilesize;
                    if (release == 0 && u.vel.x <= speed * .05f) release = n;
                    if (n >= 60 && release > 0) break;
                }
                double predicted = speed * (1 - Math.pow(1 - t.drag, 60)) / (t.drag * tilesize);
                check(Math.abs(coast - predicted) < .03 && release > 0, "unexpected coast " + t + " " + coast);
            } else if (test == 1) {
                ai.commandPosition(new Vec2(8 * tilesize, u.y));
                for (int n = 1; n <= 200; n++) {
                    tick();
                    carry = Math.max(carry, (u.x - startX) / tilesize);
                    if (u.vel.x <= 0) { brake = n; break; }
                }
            } else {
                // Peak eastward displacement after a northbound order, with actual AI course correction.
                ai.commandPosition(new Vec2(startX, u.y + 80 * tilesize));
                float heading = u.rotation;
                for (int n = 1; n <= 160; n++) {
                    tick();
                    if (n == 1) rate = Angles.angleDist(heading, u.rotation);
                    if (head == 0 && Angles.angleDist(heading, u.rotation) >= 89.99f) head = n;
                    if (bend == 0 && u.vel.y >= Math.abs(u.vel.x)) bend = n;
                    drift = Math.max(drift, (u.x - startX) / tilesize);
                    if (head > 0 && bend > 0 && u.vel.x <= 0) break;
                }
            }
            check(u.isAdded() && !u.dead, "lost aircraft " + t);
            u.remove();
        }
        System.out.printf(Locale.ROOT, "%-8s %-23s %5.2f %5.3f %5.3f %4.1f %5.1f  %3s  %3s %6.2f " +
            "%4d %8.2f %3d %6d %6.2f %9.2f %7d %6d %8.2f%n", group, t.name + (override ? "*" : ""),
            t.speed, t.accel, t.drag, t.rotateSpeed, t.hitSize, t.omniMovement ? "yes" : "no",
            t.faceTarget ? "yes" : "no", t.strafePenalty, ramp, coast, release, brake, carry, rate, head, bend, drift);
        check(ramp > 0 && brake > 0 && head > 0 && bend > 0 && drift > 0, "incomplete maneuver " + t);
        if (t.omniMovement) check(Math.abs(rate - t.rotateSpeed) < .01, "unexpected turn speed " + t);
        return new Result(ramp, brake, carry, drift);
    }
}

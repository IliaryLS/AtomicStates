import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.math.Angles;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.Time;
import java.util.Arrays;
import mindustry.ai.types.NoAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.entities.bullet.*;
import mindustry.game.Team;
import mindustry.game.Teams;
import mindustry.gen.*;
import mindustry.logic.LAccess;
import mindustry.mod.data.*;
import mindustry.type.*;
import mindustry.world.blocks.defense.turrets.PowerTurret;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.meta.BuildVisibility;
import static mindustry.Vars.*;

/**
 * JDK 17, v160.7/8. Runs two powered firing cycles on isolated test maps.
 * java -Dfile.encoding=UTF-8 -cp server-release.jar tools/CaesuraCheck.java [path/to/assets]
 */
public class CaesuraCheck extends Logic {
    static final int center = 48;
    static final int spacing = 18, delay = 72, pause = 14;
    static final int[] angles = {0, 28, 56};
    static final float hp = 100000;
    PowerTurret gun;
    TurretBuild turret;
    StatusEffect daze, freeze;

    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/caesura-test/" + System.nanoTime()));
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
                var test = new CaesuraCheck();
                logic = test;
                netServer = new NetServer();
                test.run(new Fi(args.length == 0 ? "assets" : args[0]));
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    void run(Fi assets) {
        var defs = new Seq<DataAsset>();
        for (var type : ContentAsset.loadableContent) {
            String folder = switch (type) {
                case status -> "statuses";
                case weather -> "weather";
                default -> type.name() + "s";
            };
            for (var f : assets.child("content").child(folder).list(".json")) {
                defs.add(new ContentAsset(f.name(), type, f.readString("UTF-8")));
            }
        }
        for (var f : assets.child("patches").list(".json")) {
            var patch = new PatchAsset(f.readString("UTF-8"));
            patch.setPath(f.name());
            defs.add(patch);
        }
        state.data.load(defs);
        for (var a : state.data.getContent()) check(!a.errored && a.warnings.isEmpty(), a.name + " " + a.warnings);
        for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.name + " " + p.warnings);
        System.out.printf("Mindustry %d.%d, %d DP definitions and patches%n", Version.build, Version.revision, defs.size);
        gun = (PowerTurret)content.block("dp-caesura");
        daze = content.statusEffect("dp-daze");
        freeze = content.statusEffect("dp-phasepause");
        check(gun != null && gun.size == 4 && gun.range == 30 * tilesize && gun.category == Category.turret
            && gun.buildVisibility == BuildVisibility.shown && gun.shownPlanets.contains(Planets.serpulo)
            && gun.targetGround && gun.targetAir, "size, range, build visibility or targeting");
        for (var id : new String[]{"dp-myriad-alloy", "dp-entangle-operator"}) {
            var item = content.item(id);
            check(item != null && Arrays.stream(gun.requirements).anyMatch(s -> s.item == item && s.amount > 0),
                "missing construction material " + id);
        }
        check(gun.consumers.length == 1 && gun.consumers[0] == gun.consPower && gun.consPower.usage == 90,
            "expected only 90 power/tick");
        check(daze != null && daze.speedMultiplier < 0 && freeze != null && freeze.disarm && freeze.speedMultiplier == 0,
            "status definitions");
        cycle(true);
        cycle(false);
        System.out.println("PASS caesura");
    }

    void aimAndTick(float angle, boolean shoot) {
        var pos = new Vec2().trns(angle, 200).add(turret.x, turret.y);
        turret.control(LAccess.shoot, pos.x / tilesize, pos.y / tilesize, shoot ? 1 : 0, 0);
        state.tick++;
        Time.update();
        state.teams.updateTeamStats();
        updateEntities();
    }

    Unit target(UnitType type, float angle, int distance) {
        var pos = new Vec2().trns(angle, distance).add(turret.x, turret.y);
        Unit unit = type.spawn(Team.crux, pos.x, pos.y);
        unit.controller(new NoAI());
        unit.health = unit.maxHealth = hp;
        return unit;
    }

    void cycle(boolean sweep) {
        Time.clear();
        Time.time = 0;
        Time.setDeltaProvider(() -> 1f);
        Time.delta = 1;
        state.tick = 0;
        Groups.clear();
        state.teams = new Teams();
        state.rules.canGameOver = false;
        state.rules.unitCap = 100;
        world.beginMapLoad();
        world.resize(96, 96).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        world.tile(center, center).setBlock(gun, Team.sharded);
        turret = (TurretBuild)world.build(center, center);
        turret.rotation = 0;
        for (int t = 0; t < gun.reload + 10; t++) aimAndTick(0, true);
        check(turret.reloadCounter == 0 && turret.totalShots == 0, "unpowered turret charged or fired");
        world.tile(center - 2, center).setBlock(Blocks.powerSource, Team.sharded);
        for (int t = 0; t < gun.reload + 10; t++) aimAndTick(0, false);
        check(turret.power.status == 1 && turret.reloadCounter >= gun.reload, "power-only reload failed");
        Unit[] front = new Unit[3], rear = new Unit[3];
        for (int i = 0; i < 3; i++) {
            UnitType type = i == 2 ? UnitTypes.flare : UnitTypes.mace;
            front[i] = target(type, angles[i], 90);
            rear[i] = target(type, angles[i], 196);
        }
        Unit decoy = target(UnitTypes.mace, 100, 196);
        int marks = 0, replays = 0;
        // Frame zero includes the first bullet update, so a 72-tick timer expires in frame 71.
        for (int t = 0; t < 150; t++) {
            int aim = !sweep || t < 3 ? 0 : t < 22 ? 28 : t < 40 ? 56 : 100;
            float[] before = {front[0].health, front[1].health, front[2].health};
            aimAndTick(aim, true);
            for (var b : Groups.bullet) {
                if (b.time > 1.01f) continue;
                boolean echo = b.type instanceof LaserBulletType && b.type.status == freeze;
                if (!echo && !(b.type instanceof ContinuousLaserBulletType && b.type.status == daze)) continue;
                int index = echo ? replays++ : marks++;
                check(index < 3 && t == index * spacing + (echo ? delay - 1 : 0), "unexpected shot at " + t);
                int path = sweep ? index : 0;
                check(Angles.angleDist(b.rotation(), angles[path]) < 0.2, "wrong path at " + t);
                if (sweep && echo) check(Angles.angleDist(turret.rotation, 100) < .2, "turret did not turn away");
                System.out.printf("  t=%d %s %.1f deg, near/far lost %.1f each%n", t,
                    echo ? "echo" : "beam", b.rotation(), before[path] - front[path].health);
            }
            for (int i = 0; i < 3; i++) {
                Unit u = front[i];
                check(Mathf.equal(u.health, rear[i].health, .01f), "unequal near/far damage at " + t);
                if (!sweep && i > 0) { check(u.health == hp, "stray hit"); continue; }
                int age = t - i * spacing;
                int beam = sweep ? age : sinceLatestShot(t);
                int elapsed = sweep ? age - (delay - 1) : sinceLatestShot(t - (delay - 1));
                // Four pulses per recording and one later hit. Check every intervening tick too.
                float raw = elapsed == 0 ? 620 : beam >= 0 && beam < 15 && beam % 4 == 0 ? 96 : 0;
                check(Mathf.equal(before[i] - u.health, Math.max(0, raw - u.armor), .01f),
                    "unexpected damage on path " + i + " at " + t);
                if (beam > 0 && beam < 15) check(u.speedMultiplier < 0 && u.getDuration(daze) > 0, "daze at " + t);
                boolean stopped = elapsed >= 0 && elapsed < pause;
                for (var victim : new Unit[]{u, rear[i]}) {
                    check((victim.getDuration(freeze) > 0) == stopped
                        && (victim.getDuration(StatusEffects.invincible) > 0) == stopped, "pause window at " + t);
                    // Status multipliers are refreshed on the next unit update after impact.
                    if (stopped && elapsed > 0) {
                        check(victim.disarmed && victim.speedMultiplier == 0, "not immobilized at " + t);
                        float health = victim.health;
                        victim.damage(60);
                        check(victim.health == health, "not invincible at " + t);
                    } else if (elapsed == pause) {
                        float health = victim.health;
                        victim.damage(60);
                        check(!victim.disarmed && victim.speedMultiplier != 0 && victim.health < health, "recovery at " + t);
                    }
                }
            }
        }
        check(marks == 3 && replays == 3 && decoy.health == hp, "missing burst or hit current aim");
        for (var victim : front) check(victim.speedMultiplier == 1 && !victim.disarmed, "lingering status");
        System.out.println("PASS " + (sweep ? "three stored directions" : "three hits on one path"));
    }

    int sinceLatestShot(int frame) {
        return frame < 0 ? frame : frame - spacing * Math.min(frame / spacing, angles.length - 1);
    }
}

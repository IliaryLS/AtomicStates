import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.util.Time;
import mindustry.ai.types.NoAI;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.entities.part.DrawPart.PartParams;
import mindustry.entities.part.ShapePart;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import java.util.Arrays;

import static mindustry.Vars.*;

/** Compile alongside PlantagoRender and TideRender. Run in a fresh scratch directory with assets/ as argument. */
public class TideLights extends TideRender {
    static final int[] apexOffsets = {4, -4, 0};

    public static void main(String[] args) {
        source = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", new Fi("tide-lights-home").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.initialVisible = false;
        cfg.disableAudio = true;
        cfg.vSyncEnabled = false;
        new SdlApplication(new TideLights(), cfg);
    }

    static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    // Extra barrels share the visible mount's pivot but are appended after the secondary weapons.
    static WeaponMount[][] turrets(Unit u, int count) {
        var result = new WeaponMount[count][];
        for (int i = 0; i < count; i++) {
            var pivot = u.mounts[i];
            result[i] = Arrays.stream(u.mounts).filter(m -> m == pivot ||
                (!m.weapon.display && m.weapon.controllable &&
                 m.weapon.x == pivot.weapon.x && m.weapon.y == pivot.weapon.y)).toArray(WeaponMount[]::new);
        }
        return result;
    }

    // One mirrored column per turret. Its visible mount must represent every barrel.
    static void checkLights(Unit u, WeaponMount[][] turrets) {
        require(u.type.parts.size == turrets.length * 4, "Wrong lamp count on " + u.type.name);
        for (int i = 0; i < turrets.length; i++) {
            var m = turrets[i][0];
            for (var barrel : turrets[i]) {
                require(barrel.reload == m.reload && barrel.totalShots == m.totalShots,
                    "Barrels out of sync on " + u.type.name + " turret " + i);
            }
            var params = new PartParams();
            params.reload = m.reload / m.weapon.reload;
            for (int j = 0; j < 4; j++) {
                var light = (ShapePart)u.type.parts.get(i*4+j);
                require(light.weaponIndex == i && light.mirror, "Wrong mount for lamp " + i + "/" + j);
                float actual = light.progress.getClamp(params);
                float expected = j == 3 ? (m.reload == 0 ? 1 : 0)
                    : Math.min(1,Math.max(0,(1-params.reload)*3-j));
                require(Math.abs(actual-expected) < .0001f, u.type.name + " " + light.weaponIndex + "/" + j
                    + " remaining=" + m.reload + " progress=" + actual + " expected=" + expected);
            }
        }
    }

    static void train(Unit u, WeaponMount m, boolean fire) {
        m.aimX = u.x;
        m.aimY = u.y + (m.weapon.baseRotation == 180 ? -250 : 250);
        m.rotate = true;
        m.shoot = fire;
        m.weapon.update(u,m);
    }

    // Hold through the two faster turrets' second salvos, release, then tap at 605.
    // Only the bow turret should be ready and it must fire all three barrels together.
    static void releaseMidSalvo(Unit u, WeaponMount[][] mounts) {
        int initialShots = mounts[0][0].totalShots;
        int[] secondSalvo = {605, 596, 600};
        for (int tick = 0; tick <= 1209; tick++) {
            int before = Groups.bullet.size();
            for (int i = 0; i < mounts.length; i++) for (var m : mounts[i]) {
                train(u,m,tick <= 600 || tick == 605);
                require(m.totalShots == initialShots + (tick >= secondSalvo[i] ? 2 : 1),
                    "Wrong shot count on apex turret " + i + " at tick " + tick);
            }
            if (tick == 604) {
                require(mounts[0][0].reload == 0 && mounts[1][0].reload == 588 && mounts[2][0].reload == 596,
                    "Wrong turret readiness after releasing fire");
            }
            if (tick == 605) require(Groups.bullet.size() == before + 3, "Expected a complete bow salvo");
            checkLights(u,mounts);
            Time.update();
        }
        for (var turret : mounts) for (var m : turret) require(m.reload == 0, "Incomplete final reload");
        System.out.println("PASS apex turret lamps, release at tick 600, three bow shots at 605");
    }

    // Let the real weapon code set and drain reload. Pause AI, keep barrels
    // trained over open water, including extra barrels of shared turrets.
    static void exercise(String id, int count, int frames) {
        Groups.clear();
        var u = hull(id).spawn(Team.sharded,400,400);
        u.controller(new NoAI());
        u.rotation = 90;
        var mounts = turrets(u,count);
        boolean split = id.equals("apex") && u.type.range > 100 * tilesize;
        int last = frames;
        for (int i = 0; i < count; i++) {
            require(mounts[i].length == (split ? 3 : 1), "Wrong barrel count on " + id + " turret " + i);
            for (int j = 0; j < mounts[i].length; j++) {
                var w = mounts[i][j].weapon;
                int period = frames + (split ? apexOffsets[i] : 0);
                require(w.reload == period && w.display == (j == 0), "Wrong timer or pivot " + id + " " + i + "/" + j);
                last = Math.max(last, period);
            }
        }
        checkLights(u,mounts);
        for (int tick = 0; tick <= last; tick++) {
            for (int i = 0; i < count; i++) for (var m : mounts[i]) {
                train(u,m,tick == 0);
                require(m.reload == Math.max(0, m.weapon.reload - tick),
                    "Unexpected timer " + id + " " + i + " at " + tick + ": " + m.reload);
                if (tick == 0 && m.weapon.shoot.firstShotDelay > 0)
                    require(m.charging && m.heat == 0, "Delayed mount not charging");
                if (tick == last) require(m.totalShots == (split ? 1 : 3) && !m.charging,
                    "Missing salvo " + id + " " + i);
            }
            if (split && tick == 0) require(Groups.bullet.size() == 9, "Split barrels did not fire together");
            checkLights(u,mounts);
            Time.update();
        }
        require(Groups.bullet.size() == 3*count, "Wrong projectile count on " + id);
        System.out.println("PASS " + id + " lamps for " + count + " turrets, " + last + " ticks");
        if (split) releaseMidSalvo(u,mounts);
    }

    // From left to right: just spent, halfway, independent mounts, ready.
    static void sample(boolean broadside) {
        Groups.clear();
        float w = 296;
        frame(w, Color.valueOf("203345"));
        for (int col = 0; col < 4; col++) {
            for (String id : new String[]{"flux","apex"}) {
                boolean flux = id.equals("flux");
                int count = flux ? 2 : 3;
                var u = hull(id).spawn(Team.sharded, 74*col + (flux ? 13 : 48), w * height/width/2);
                u.rotation = 90;
                u.shield = 0;
                var mounts = turrets(u,count);
                for (int i = 0; i < count; i++) for (var m : mounts[i]) {
                    m.reload = m.weapon.reload * switch (col) {
                        case 0 -> 1f;
                        case 1 -> .5f;
                        case 2 -> (float)i/(count-1);
                        default -> 0f;
                    };
                    if (broadside) m.rotation = -90;
                }
                checkLights(u,mounts);
                u.draw();
            }
        }
        save(broadside ? "reload-side" : "reload",width,488);
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            logic.reset();
            loadAssets();
            world.beginMapLoad();
            world.resize(128,128).fill();
            for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
            world.endMapLoad();
            state.set(GameState.State.playing);
            renderer.animateShields = false;
            Time.setDeltaProvider(() -> 1f);
            Time.delta = 1;
            exercise("flux",2,1200);
            exercise("apex",3,hull("apex").range > 100 * tilesize ? 600 : 540);
            sample(false);
            sample(true);
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

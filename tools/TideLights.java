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
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;

import static mindustry.Vars.*;

/** Compile alongside PlantagoRender and TideRender. Run in a fresh scratch directory with assets/ as argument. */
public class TideLights extends TideRender {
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

    // UnitType supplies remaining cooldown / reload to each mount's parts.
    static void checkLights(Unit u, int count) {
        require(u.type.parts.size == count*4, "Missing parts on " + u.type.name);
        for (int i = 0; i < count; i++) {
            var m = u.mounts[i];
            var params = new PartParams();
            params.reload = m.reload / m.weapon.reload;
            for (int j = 0; j < 4; j++) {
                var light = (ShapePart)u.type.parts.get(i*4+j);
                require(light.weaponIndex == i && light.mirror, "Wrong mount for lamp " + i + "/" + j);
                float actual = light.progress.getClamp(params);
                float expected = j == 3 ? (m.reload == 0 ? 1 : 0)
                    : Math.min(1,Math.max(0,(1-params.reload)*3-j));
                require(Math.abs(actual-expected) < .0001f, u.type.name + " " + i + "/" + j
                    + " remaining=" + m.reload + " progress=" + actual + " expected=" + expected);
            }
        }
    }

    // Let the real weapon code set and drain reload. Pause AI, keep barrels
    // trained over open water, including extra barrels of shared turrets.
    static void exercise(String id, int count, int frames) {
        Groups.clear();
        var u = hull(id).spawn(Team.sharded,400,400);
        u.controller(new NoAI());
        u.rotation = 90;
        checkLights(u,count);
        for (int tick = 0; tick <= frames; tick++) {
            for (int i = 0; i < u.mounts.length; i++) {
                var m = u.mounts[i];
                if (i >= count && !(id.equals("apex") && m.weapon.controllable &&
                    m.weapon.bullet instanceof mindustry.entities.bullet.ArtilleryBulletType)) continue;
                m.aimX = u.x;
                m.aimY = u.y + (m.weapon.baseRotation == 180 ? -250 : 250);
                m.rotate = true;
                m.shoot = tick == 0;
                m.weapon.update(u,m);
                require(m.reload == frames-tick, "Unexpected timer " + id + " " + i + " at " + tick + ": " + m.reload);
                if (tick == 0 && m.weapon.shoot.firstShotDelay > 0)
                    require(m.charging && m.heat == 0, "Delayed mount not charging");
                if (tick == frames) require(m.totalShots == m.weapon.shoot.shots && !m.charging,
                    "Missing salvo " + id + " " + i);
            }
            checkLights(u,count);
            Time.update();
        }
        require(Groups.bullet.size() == 3*count, "Wrong projectile count on " + id);
        System.out.println("PASS " + id + " lamps for " + count + " mounts, " + frames + " ticks");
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
                for (int i = 0; i < count; i++) {
                    var m = u.mounts[i];
                    m.reload = m.weapon.reload * switch (col) {
                        case 0 -> 1f;
                        case 1 -> .5f;
                        case 2 -> (float)i/(count-1);
                        default -> 0f;
                    };
                    if (broadside) m.rotation = -90;
                }
                checkLights(u,count);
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
            exercise("apex",3,540);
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

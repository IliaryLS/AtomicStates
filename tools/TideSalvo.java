import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.g2d.Draw;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Fx;
import mindustry.core.GameState;
import mindustry.entities.Effect;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.effect.MultiEffect;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Weapon;
import java.util.Arrays;
import static mindustry.Vars.*;

/** Compile alongside PlantagoRender. Run TideSalvo ASSETS from an empty working directory. */
public class TideSalvo extends PlantagoRender {
    static final int[] captures = {0, 3, 10, 20, 40, 75, 120};
    static final Effect[] broadside = {
        Fx.shootBigSmoke, Fx.shootBigSmoke2, Fx.shootSmokeDisperse, Fx.shootSmokeDisperse,
        Fx.shootSmokeTitan, Fx.shootSmokeTitan, Fx.shootSmokeTitan
    };
    Unit ship;
    int tick = -12, next;

    static boolean mainGun(Weapon w) {
        return w.controllable && w.bullet instanceof ArtilleryBulletType;
    }

    static void checkSmoke(String hull, int turrets, int barrels, Effect... smoke) {
        var type = content.unit("dp-" + hull);
        var guns = type.weapons;
        // Only the long-range variant splits a multi-barrel turret into independent weapons.
        boolean split = type.range > 100 * tilesize && barrels > 1;
        int visible = 0, hidden = 0, shells = 0;
        for (var w : guns) {
            if (!mainGun(w)) continue;
            if (!(w.bullet.smokeEffect instanceof MultiEffect fx) || !Arrays.equals(fx.effects, smoke))
                throw new AssertionError("Unexpected vanilla smoke effects on " + w.name);
            if (w.shoot.shots != (split ? 1 : barrels)) throw new AssertionError("Wrong shot count " + hull);
            shells += w.shoot.shots;
            if (w.display) {
                visible++;
                if (!w.region.found()) throw new AssertionError("Missing turret " + w.name);
                int count = guns.count(g -> mainGun(g) && g.x == w.x && g.y == w.y);
                if (count != (split ? barrels : 1)) throw new AssertionError("Wrong barrel count at " + w.y);
            } else {
                hidden++;
                // Weapon.draw uses atlas regions independently of the stats display flag.
                if (w.region.found() || w.cellRegion.found() || w.heatRegion.found() ||
                    w.outlineRegion.found() || w.shadow > 0 || w.parts.any())
                    throw new AssertionError("Extra barrel draws a second turret on " + hull);
                var pivot = guns.find(g -> mainGun(g) && g.display && g.x == w.x && g.y == w.y);
                if (pivot == null || !w.rotate || w.rotateSpeed != pivot.rotateSpeed || w.baseRotation != pivot.baseRotation ||
                    w.rotationLimit != pivot.rotationLimit || w.shootY != pivot.shootY || w.reload != pivot.reload)
                    throw new AssertionError("Extra barrel out of alignment on " + hull);
            }
        }
        if (visible != turrets || hidden != (split ? turrets * (barrels - 1) : 0) || shells != turrets * barrels)
            throw new AssertionError("Unexpected turret arrangement on " + hull);
        System.out.printf("PASS %s smoke: %d turrets, %d hidden mounts, %d shells%n", hull, visible, hidden, shells);
    }

    public static void main(String[] args) {
        source = new Fi(args[0]);
        System.setProperty("mindustry.data.dir", new Fi("salvo-home").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1600;
        cfg.height = 960;
        new SdlApplication(new TideSalvo(), cfg);
    }

    void begin() {
        logic.reset();
        loadAssets();
        checkSmoke("wake", 1, 1, Fx.shootSmallSmoke, Fx.shootBigSmoke, Fx.shootBigSmoke2);
        checkSmoke("flux", 2, 1, Fx.shootSmallSmoke, Fx.shootBigSmoke, Fx.shootBigSmoke2, Fx.shootSmokeDisperse);
        checkSmoke("momentum", 4, 2, Fx.shootBigSmoke, Fx.shootBigSmoke2, Fx.shootSmokeDisperse, Fx.shootSmokeTitan);
        checkSmoke("apex", 3, 3, broadside);
        state.rules = Gamemode.sandbox.apply(new Rules());
        state.rules.waves = state.rules.canGameOver = false;
        state.rules.disableUnitCap = true;
        world.beginMapLoad();
        world.resize(128, 128).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
        world.tile(5, 5).setBlock(Blocks.coreNucleus, Team.sharded);
        world.endMapLoad();
        logic.play();
        ship = content.unit("dp-apex").spawn(Team.sharded, 48 * tilesize, 64 * tilesize);
        ship.rotation = 90;
        player.team(Team.sharded);
        player.unit(ship);
        player.set(ship);
        player.add();
        state.set(GameState.State.playing);
        // Start with all three turrets bearing on one point in open water.
        for (var mount : ship.mounts) {
            if (!mainGun(mount.weapon)) continue;
            mount.allowShootEffects = true;
            mount.rotation = -90 - (float)Math.toDegrees(Math.atan2(mount.weapon.y, 35 * tilesize - mount.weapon.x));
        }
        Core.settings.put("pauseonminimize", false);
        Core.settings.put("animatedwater", false);
        renderer.toggleBloom(Boolean.getBoolean("tide.bloom"));
        Core.settings.put("effects", true);
        renderer.enableEffects = true;
        Time.setDeltaProvider(() -> 1);
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            if (ship == null) begin();
            float zoom = 7.8f;
            renderer.setScale(zoom);
            renderer.camerascale = zoom;
            Core.camera.position.set(ship.x + 39, ship.y);
            Core.camera.resize(Core.graphics.getWidth()/zoom, Core.graphics.getHeight()/zoom);
            Core.camera.update();
            Core.assets.update();
            Time.delta = 1;
            if (state.isPaused()) state.set(GameState.State.playing);
            ship.aim(ship.x + 35 * tilesize, ship.y);
            ship.controlWeapons(tick >= 0 && tick < 18);
            // The state counter normally uses wall time. Keep it in sync with the fixed entity timestep.
            double previous = state.tick;
            logic.update();
            state.tick = previous + 1;
            renderer.draw();
            Draw.flush();
            if (++tick != captures[next]) return;
            int shots = 0;
            for (var m : ship.mounts) {
                if (!mainGun(m.weapon)) continue;
                if (tick >= 20 && m.totalShots != m.weapon.shoot.shots)
                    throw new AssertionError("Missing or repeated shot at " + m.weapon.y);
                shots += m.totalShots;
            }
            // totalShots also counts queued shots. Verify nine real shells after the last delay.
            if (tick == 20 && Groups.bullet.count(b -> b.owner == ship && b.type instanceof ArtilleryBulletType) != 9)
                throw new AssertionError("Expected nine shells in flight");
            var layers = Arrays.asList(broadside);
            int smoke = Groups.effect.count(e -> layers.contains(e.effect));
            System.out.printf("tick %d shots %d effects %d smoke %d%n", tick, shots, Groups.effect.size(), smoke);
            if ((tick == 0 || tick == 120) && smoke != 0) throw new AssertionError("Lingering muzzle smoke");
            if (tick >= 3 && tick <= 20 && smoke == 0) throw new AssertionError("Missing muzzle smoke");
            if (tick == 40 && smoke < 27) throw new AssertionError("Expected three long plumes per shell");
            if (tick >= 20 && shots != 9) throw new AssertionError("Incomplete broadside");
            ScreenUtils.saveScreenshot(new Fi(String.format("salvo-%03d.png", tick)));
            if (++next == captures.length) System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

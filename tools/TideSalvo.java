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

    static void checkSmoke(String hull, int expected, Effect... smoke) {
        int guns = 0;
        for (var w : content.unit("dp-" + hull).weapons) {
            if (!w.controllable || !(w.bullet instanceof ArtilleryBulletType)) continue;
            if (!(w.bullet.smokeEffect instanceof MultiEffect fx) || !Arrays.equals(fx.effects, smoke))
                throw new AssertionError("Unexpected vanilla smoke effects on " + w.name);
            guns++;
        }
        if (guns != expected) throw new AssertionError("Expected " + expected + " heavy mounts on " + hull);
        System.out.println("PASS " + hull + " smoke on " + guns + " mounts");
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
        checkSmoke("wake", 1, Fx.shootSmallSmoke, Fx.shootBigSmoke, Fx.shootBigSmoke2);
        checkSmoke("flux", 2, Fx.shootSmallSmoke, Fx.shootBigSmoke, Fx.shootBigSmoke2, Fx.shootSmokeDisperse);
        checkSmoke("momentum", 4, Fx.shootBigSmoke, Fx.shootBigSmoke2, Fx.shootSmokeDisperse, Fx.shootSmokeTitan);
        checkSmoke("apex", 3, broadside);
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
        for (int i = 0; i < 3; i++) {
            var mount = ship.mounts[i];
            mount.allowShootEffects = true;
            mount.rotation = -90 - (float)Math.toDegrees(Math.atan2(mount.weapon.y, 35 * tilesize));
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
            for (int i = 0; i < 3; i++) shots += ship.mounts[i].totalShots;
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

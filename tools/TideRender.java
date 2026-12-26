import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Color;
import arc.graphics.Texture;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.type.UnitType;
import static mindustry.Vars.*;

/** Run with PlantagoRender and the desktop JAR from a fresh scratch directory. */
public class TideRender extends PlantagoRender {
    static final String[] fleet = {"wake", "flux", "momentum", "apex", "frontier"};

    public static void main(String[] args) {
        if (args.length != 1) throw new IllegalArgumentException("Expected assets directory or editor export");
        source = new Fi(args[0]);
        if (source.extension().equals("zip")) source = new ZipFi(source);
        System.setProperty("mindustry.data.dir", new Fi("tide-test-home").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = width;
        cfg.height = height;
        cfg.initialVisible = false;
        cfg.disableAudio = !Boolean.getBoolean("tide.audio");
        cfg.vSyncEnabled = false;
        new SdlApplication(new TideRender(), cfg);
    }

    static UnitType hull(String id) {
        var t = content.unit("dp-" + id);
        if (t == null || !t.region.found() || !t.cellRegion.found() || !t.fullIcon.found()
            || !t.uiIcon.found() || t.cellRegion != Core.atlas.find(t.name + "-cell"))
            throw new AssertionError("Missing hull or cell " + id);
        for (var w : t.weapons) {
            // The two sonar mounts on Wake have no turret graphics.
            if (!(id.equals("wake") && w.name.equals("dp-")) && !w.region.found())
                throw new AssertionError("Missing turret " + w.name);
        }
        t.region.texture.setFilter(Texture.TextureFilter.nearest);
        return t;
    }

    static void line(Team team, float heading, boolean broadside, String file) {
        Groups.clear();
        float span = 340f, y = span * height / width / 2;
        frame(span, Color.valueOf("203345"));
        float[] x = {41, 84, 136, 201, 285};
        for (int i = 0; i < fleet.length; i++) {
            var type = hull(fleet[i]);
            var u = type.spawn(team, x[i], y);
            u.rotation = heading;
            u.shield = 0;
            if (broadside) {
                for (var m : u.mounts) if (m.weapon.rotate) m.rotation = -90;
            }
            u.draw();
            System.out.println(type.name + " " + type.localizedName + " " + type.region.width + "x"
                + type.region.height + " mounts=" + u.mounts.length);
        }
        save(file, width, height);
    }

    static void compare() {
        String[] peers = {"risso", "minke", "bryde", "sei", "omura"};
        for (int i = 0; i < fleet.length; i++) {
            Groups.clear();
            var ship = hull(fleet[i]);
            var peer = content.unit(peers[i]);
            float h = Math.max(ship.region.height * ship.region.scl(), peer.region.height * peer.region.scl()) + 14;
            float w = h * width / height;
            frame(w, Color.valueOf("203345"));
            for (var t : new UnitType[]{ship, peer}) {
                var u = t.spawn(Team.sharded, w * (t == ship ? 0.33f : 0.67f), h / 2);
                u.rotation = 90;
                u.draw();
            }
            save("compare-" + fleet[i], width, height);
        }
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
            world.resize(128, 128).fill();
            for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
            world.endMapLoad();
            state.set(GameState.State.playing);
            renderer.animateShields = false;
            line(Team.sharded, 90, false, "fleet");
            line(Team.crux, 90, true, "broadside");
            line(Team.green, 110, false, "turn");
            compare();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

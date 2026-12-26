import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.files.ZipFi;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.GameState;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.bullet.InterceptorBulletType;
import mindustry.entities.effect.ParticleEffect;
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
            // Sonar and the additional barrels of a shared turret have no sprite of their own.
            boolean shared = (id.equals("momentum") || id.equals("apex")) && !w.display
                && w.controllable && w.bullet instanceof mindustry.entities.bullet.ArtilleryBulletType;
            if (!((id.equals("wake") || shared) && w.name.equals("dp-")) && !w.region.found())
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

    // Sample each projectile just after launch, halfway through flight and on approach.
    static void ordnance() {
        Groups.clear();
        var tubes = hull("flux").weapons;
        var torpedo = (BasicBulletType)tubes.first().bullet;
        var ciws = hull("momentum").weapons.find(w -> w.bullet instanceof InterceptorBulletType);
        if (ciws == null) throw new AssertionError("Missing Momentum interceptor");
        var sprite = Core.atlas.find("missile");
        for (int i = 0; i < 2; i++) {
            var t = (BasicBulletType)tubes.get(i).bullet;
            if (!sprite.found() || t.frontRegion != sprite || t.trailLength != 0 ||
                (t.trailInterval != 8 && t.trailInterval != 48) || t.trailInterval != torpedo.trailInterval ||
                !(t.trailEffect instanceof ParticleEffect p) || !"circle".equals(p.region) ||
                !Core.atlas.has(p.region) || p.line || p.particles < 1 || p.colorFrom.a >= .5f || p.colorTo.a != 0)
                throw new AssertionError("Unexpected torpedo sprite or bubbles at mount " + i);
        }
        System.out.println("PASS " + torpedo.sprite + " " + torpedo.frontRegion.width + "x" + torpedo.frontRegion.height);
        BulletType[] rows = {torpedo, hull("apex").weapons.first().bullet, ciws.bullet};
        float span = 304, h = span * height / width, start = world.width() * tilesize - span;
        frame(span, Color.valueOf("203345"));
        Draw.proj(start, 0, span, h); // Leave room for full-length trajectories, including the duel map.
        Core.camera.position.x += start;
        Core.camera.update();
        renderer.enableEffects = true;
        arc.math.Mathf.rand.setSeed(43L);
        Time.delta = 1;
        int bubbles = 0;
        for (int i = 0; i < rows.length; i++) {
            var type = rows[i];
            for (int j = 0; j < 3; j++) {
                int age = Math.round(type.lifetime * (.08f + .42f * j));
                float x = start + 38 + 118*j, y = h/2 + 30*(1-i);
                Groups.clear();
                var b = type.create(null, Team.sharded, x - type.speed * (age-1), y, 0);
                for (int tick = 0; tick < age; tick++) {
                    Time.update();
                    Groups.effect.update();
                    b.update();
                }
                if (!b.isAdded() || type != torpedo && (b.trail == null || b.trail.size() == 0))
                    throw new AssertionError("Missing projectile or trail " + type);
                if (type == torpedo) {
                    int count = Groups.effect.count(e -> e.effect == type.trailEffect);
                    // In the duel variant the interval is longer than the life of each bubble.
                    bubbles += count;
                    System.out.println("Torpedo age=" + age + " interval=" + type.trailInterval + " bubbles=" + count);
                    for (var e : Groups.effect) if (e.effect == type.trailEffect) e.draw();
                }
                type.draw(b);
            }
        }
        if (bubbles == 0) throw new AssertionError("No torpedo bubbles in any sample");
        save("ordnance", width, 456);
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
            world.resize(320, 128).fill();
            for (var tile : world.tiles) tile.setFloor(Blocks.deepwater.asFloor());
            world.endMapLoad();
            state.set(GameState.State.playing);
            renderer.animateShields = false;
            line(Team.sharded, 90, false, "fleet");
            line(Team.crux, 90, true, "broadside");
            line(Team.green, 110, false, "turn");
            compare();
            ordnance();
            System.out.println("PASS");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

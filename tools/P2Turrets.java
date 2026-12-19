import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Gl;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.graphics.Pixmaps;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.PixmapRegion;
import arc.graphics.g2d.TextureRegion;
import arc.graphics.gl.FrameBuffer;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import java.io.IOException;
import java.util.zip.ZipFile;
import mindustry.ClientLauncher;
import mindustry.content.Liquids;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.draw.DrawMulti;
import mindustry.world.draw.DrawTurret;

import static mindustry.Vars.*;

/** v160.8 desktop client. Compare one asset ZIP and its PatchEditor export, using the same camera. */
public class P2Turrets extends ClientLauncher {
    static final int side = 208;
    static final Fi out = new Fi(System.getProperty("p2.output", "dist/p2-turrets"));
    static String[] paths;
    static FrameBuffer frame;

    static void check(boolean condition, String name) {
        P1Gameplay.check(condition, name);
    }

    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected source.zip roundtrip.zip");
        paths = args;
        System.setProperty("mindustry.data.dir", out.child("home").absolutePath());
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new P2Turrets(), config);
    }

    static Pixmap png(ZipFile file, String name, boolean generated) throws IOException {
        String path = "sprites/" + name + ".png";
        var entries = file.stream().filter(e -> generated
            ? e.getName().startsWith("sprites/generated/block_") && e.getName().endsWith("/" + name + ".png")
            : e.getName().equals(path)).toList();
        check(entries.size() == 1, path);
        try (var in = file.getInputStream(entries.get(0))) {
            return new Pixmap(in.readAllBytes());
        }
    }

    static int differences(Pixmap a, Pixmap b) {
        check(a.width == b.width && a.height == b.height, "size");
        int n = 0;
        for (int y = 0; y < a.height; y++) {
            for (int x = 0; x < a.width; x++) {
                if (a.get(x, y) != b.get(x, y) && (a.getA(x, y) | b.getA(x, y)) != 0) n++;
            }
        }
        return n;
    }

    static void sources(ZipFile zip, Turret t, String name, Pixmap section) throws IOException {
        var src = png(zip, name, false);
        var icon = png(zip, "block-dp-" + name + "-full", true);
        var body = png(zip, name + (t.outlineRadius == 0 ? "-outline" : ""), true);
        int r = t.outlineRadius;
        var padded = new Pixmap(src.width + 2*r, src.height + 2*r);
        padded.draw(src, r, r);
        var expanded = Pixmaps.outline(new PixmapRegion(padded), t.outlineColor, r);
        padded.draw(body, r, r);
        int diff = differences(expanded, padded);
        System.out.printf("%s source %dx%d outline radius %d padded diff %d generated full %dx%d%n",
            name, src.width, src.height, r, diff, icon.width, icon.height);
        check(diff == 0, "outline cropped or changed");
        check(t.uiIcon == t.fullIcon && t.uiIcon == arc.Core.atlas.find(t.name + "-full"), "fullOverride");
        if (name.equals("annealing")) {
            var top = png(zip, name + "-top", false);
            check(differences(src, top) == 0, "top");
            check(differences(src, body) == 0, "outline");
            top.dispose();
        }
        if (name.equals("starweave")) {
            var heat = png(zip, name + "-heat", false);
            var full = png(zip, name + "-full", false);
            int pixels = 0, holes = 0, outlined = 0, bright = 0, lit = 0;
            for (int y = 0; y < heat.height; y++) {
                for (int x = 0; x < heat.width; x++) {
                    if (heat.getA(x, y) == 0) continue;
                    pixels++;
                    if (src.getA(x, y) == 0) holes++;
                    if (body.getA(x, y) != 0) outlined++;
                    if ((full.get(x, y) >>> 24) >= 200) bright++;
                    // The last row is a north-facing turret, aligned with the source PNG.
                    int sx = x + (side - heat.width) / 2, sy = y + (side - heat.height) / 2 + 2 * side;
                    int cold = section.get(sx, sy) >>> 24, hot = section.get(sx + side, sy) >>> 24;
                    if (hot > cold + 64) lit++;
                }
            }
            System.out.printf("heat %d source holes %d outlined %d bright icon %d lit %d%n",
                pixels, holes, outlined, bright, lit);
            check(pixels == 178 && holes == pixels && outlined == pixels && bright == pixels && lit == pixels,
                "starweave heat");
            heat.dispose();
            full.dispose();
        }
        src.dispose();
        icon.dispose();
        body.dispose();
        padded.dispose();
        expanded.dispose();
    }

    // One atlas pixel per framebuffer pixel. Use the actual building position for even and odd footprints.
    static Pixmap snap(TurretBuild b, Runnable draw) {
        frame.begin(Color.valueOf("1b202b"));
        Draw.proj(b.x - side/8f, b.y - side/8f, side/4f, side/4f);
        Draw.reset();
        Draw.z(30);
        Draw.sort(true);
        draw.run();
        Draw.flush();
        Draw.sort(false);
        var result = ScreenUtils.getFrameBufferPixmap(0, 0, side, side, true);
        frame.end();
        return result;
    }

    static Pixmap scene(Turret t, TurretBuild b, boolean active) {
        if (t.name.equals("dp-cutstream")) {
            b.liquids.set(Liquids.water, active ? t.liquidCapacity : 0);
        } else {
            b.heat = active ? 1 : 0;
        }
        return snap(b, b::draw);
    }

    static void pair(Turret t, TurretBuild b, TextureRegion layer, Pixmap sheet, int angle, int recoil) {
        b.rotation = angle;
        b.curRecoil = recoil;
        if (t.recoil > 0) {
            Time.delta = 0;
            b.updateTile();
            Time.delta = 1;
        }
        float offset = b.recoilOffset.len();
        check(Math.abs(offset - t.recoil * recoil) < .001f, "recoil");
        var idle = scene(t, b, false);
        var active = scene(t, b, true);
        var mask = snap(b, () -> Draw.rect(layer, b.x + b.recoilOffset.x, b.y + b.recoilOffset.y, b.drawrot()));
        int visible = 0, outside = 0;
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                boolean marked = mask.get(x, y) != mask.get(0, 0);
                if (marked) visible++;
                if (!marked && idle.get(x, y) != active.get(x, y)) outside++;
                if (x == 0 || y == 0 || x == side - 1 || y == side - 1) {
                    check(active.get(x, y) == active.get(0, 0), "camera edge");
                }
            }
        }
        int changed = differences(idle, active);
        System.out.printf("%s angle %d offset %.2f layer %d changed %d outside %d%n",
            t.name, angle, offset, visible, changed, outside);
        check(changed > 0 && outside == 0, "layer alignment");
        sheet.draw(idle, recoil * 2 * side, angle / 45 * side);
        sheet.draw(active, (recoil * 2 + 1) * side, angle / 45 * side);
        idle.dispose();
        active.dispose();
        mask.dispose();
    }

    // Disable one lookup at a time in this process, keeping files intact.
    static void annealing(TurretBuild b, DrawTurret d) {
        check(d.parts.isEmpty() && d.outline.found() && d.top.found() && !d.liquid.found(), "annealing");
        b.rotation = 45;
        b.heat = 0;
        var top = d.top;
        var outline = d.outline;
        var normal = snap(b, b::draw);
        d.outline = d.liquid;
        var noOutline = snap(b, b::draw);
        d.outline = outline;
        d.top = d.liquid;
        var noTop = snap(b, b::draw);
        d.top = top;
        int a = differences(normal, noOutline), c = differences(normal, noTop);
        System.out.printf("annealing 45 degree pixels without outline %d without top %d%n", a, c);
        check(a == 0 && c > 0, "annealing draw layers");
        normal.dispose();
        noOutline.dispose();
        noTop.dispose();
    }

    static Pixmap run(String path) throws IOException {
        logic.reset();
        P1Gameplay.loadPack(path);
        Time.time = 0;
        var sheet = new Pixmap(4 * side, 9 * side);
        try (var zip = new ZipFile(path)) {
            int i = 0;
            for (var name : new String[]{"cutstream", "starweave", "annealing"}) {
                var t = (Turret)content.block("dp-" + name);
                var d = (DrawTurret)(t.drawer instanceof DrawMulti m ? m.drawers[1] : t.drawer);
                System.out.printf("%s body %s preview %s top %s heat %s liquid %s outline %s parts %d ui %s full %s%n",
                    t.name, t.region, d.preview, d.top, d.heat, d.liquid, d.outline, d.parts.size, t.uiIcon, t.fullIcon);
                check(t.uiIcon.found() && t.fullIcon.found() && t.region.found() && d.preview.found(), t.name);
                int x = 10 + i * 8;
                world.tile(x, 10).setBlock(t, Team.sharded);
                var b = (TurretBuild)world.build(x, 10);
                var section = new Pixmap((t.recoil == 0 ? 2 : 4) * side, 3 * side);
                var layer = name.equals("cutstream") ? d.liquid : d.heat;
                check(layer.found(), "active layer");
                for (int angle : new int[]{0, 45, 90}) {
                    pair(t, b, layer, section, angle, 0);
                    if (t.recoil > 0) pair(t, b, layer, section, angle, 1);
                }
                sources(zip, t, name, section);
                if (name.equals("annealing")) annealing(b, d);
                sheet.draw(section, 0, 3 * side * i);
                section.dispose();
                var plan = new BuildPlan(x, 10, 0, t);
                var ui = snap(b, () -> Draw.rect(t.uiIcon, b.x, b.y));
                var preview = snap(b, () -> t.drawPlanRegion(plan, Seq.with(plan)));
                sheet.draw(ui, 2 * side, (6 + i) * side);
                sheet.draw(preview, 3 * side, (6 + i) * side);
                ui.dispose();
                preview.dispose();
                i++;
            }
        }
        return sheet;
    }

    // Repacking the atlas can round a filtered sample differently on the diagonal.
    // Require exact axial, UI and plan views, unchanged alpha and at most one RGB level at 45 degrees.
    static void compare(Pixmap before, Pixmap after) {
        int count = 0, max = 0;
        for (int y = 0; y < before.height; y++) {
            for (int x = 0; x < before.width; x++) {
                int a = before.get(x, y), b = after.get(x, y);
                if (a == b) continue;
                count++;
                check(y / side % 3 == 1 && (y < 6 * side || x < 2 * side), "non-diagonal change");
                check((a & 255) == (b & 255), "alpha change");
                for (int shift = 8; shift <= 24; shift += 8) {
                    max = Math.max(max, Math.abs(((a >>> shift) & 255) - ((b >>> shift) & 255)));
                }
            }
        }
        check(max <= 1, "diagonal change " + max);
        System.out.printf("PASS roundtrip 45 degree pixels %d max RGB delta %d%n", count, max);
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            out.mkdirs();
            System.out.println("GPU " + Gl.getString(Gl.renderer) + " " + mindustry.core.Version.buildString());
            frame = new FrameBuffer(side, side);
            var before = run(paths[0]);
            PixmapIO.writePng(out.child("turrets.png"), before);
            var after = run(paths[1]);
            PixmapIO.writePng(out.child("turrets-export.png"), after);
            compare(before, after);
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }
}

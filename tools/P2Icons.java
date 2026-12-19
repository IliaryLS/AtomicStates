import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.Element;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Image;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import java.util.Set;
import mindustry.ClientLauncher;
import mindustry.content.*;
import mindustry.entities.units.AIController;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.type.Liquid;
import mindustry.type.StatusEffect;
import mindustry.type.weather.ParticleWeather;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.world.blocks.defense.turrets.LiquidTurret;
import mindustry.world.blocks.liquid.Conduit.ConduitBuild;

import static mindustry.Vars.*;

/** Capture v160.8's own inventory and status bars, pipes, teams and shots in a controlled map. */
public class P2Icons extends ClientLauncher {
    static String pack;
    static Fi output;
    static final Team home = Team.sharded;
    static final String[] items = {"crystal-thorium", "doralia", "einsteinium"};
    static final String[] states = {"annealed", "assimtherizing", "diving", "echoing", "resonancing", "wither"};
    Liquid[] liquids;
    Unit pilot;
    ParticleWeather weather;
    Bullet crystal, fluid;
    int frame = -1;

    public static void main(String[] args) {
        if (args.length != 2) throw new IllegalArgumentException("Expected assets.zip outputDirectory");
        pack = args[0];
        output = new Fi(args[1]);
        output.mkdirs();
        System.setProperty("mindustry.data.dir", output.child("data").absolutePath());
        var config = new SdlConfig();
        config.width = 1280;
        config.height = 720;
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new P2Icons(), config);
    }

    static StatusEffect status(String name) {
        return content.statusEffect("dp-" + name);
    }

    void start() {
        Core.settings.put("fpscap", 0);
        Core.settings.put("backgroundpause", false);
        Core.settings.put("effects", true);
        Core.settings.put("bloom", false);
        Core.settings.put("showfps", false);
        Core.settings.put("coreitems", true);
        Core.settings.put("autosave", false);
        Core.settings.put("weather", true);
        logic.reset();
        P1Gameplay.loadPack(pack);
        Mathf.rand.setSeed(140216);
        state.map = new mindustry.maps.Map(StringMap.of("name", "P2 icons"));
        state.rules.waves = state.rules.waveTimer = state.rules.canGameOver = false;
        liquids = new Liquid[]{content.liquid("dp-steam-water"), content.liquid("dp-liquid-doralian")};
        world.beginMapLoad();
        world.tile(108, 128).setBlock(Blocks.coreNucleus, home, 0);
        world.tile(148, 128).setBlock(Blocks.coreNucleus, Team.crux, 0);
        for (int x = 98; x <= 158; x++) {
            for (int y = 112; y <= 121; y++) world.tile(x, y).setFloor(Blocks.water.asFloor());
        }
        for (int x = 116; x <= 140; x++) {
            for (int y : new int[]{144, 141, 138}) world.tile(x, y).setBlock(Blocks.conduit, home, 0);
        }
        for (int y : new int[]{144, 141, 138}) world.tile(141, y).setBlock(Blocks.titaniumWall, home, 0);
        world.endMapLoad();
        Time.setDeltaProvider(() -> 1);
        logic.play();
        renderer.minZoomInGame = 0.5f;
        renderer.setScale(2);
        weather = (ParticleWeather)content.weather("dp-nuclear-winter");
        String testMultiplier = System.getProperty("p2.winter");
        if (testMultiplier != null) weather.opacityMultiplier = Float.parseFloat(testMultiplier);
        for (var name : states) {
            var s = status(name);
            P1Gameplay.check(s.uiIcon.found() && !s.isHidden(), s.name);
            System.out.println("STATUS " + s.name + " icon=" + s.uiIcon + " found=" + s.uiIcon.found()
                + " hidden=" + s.isHidden() + " reactive=" + s.reactive + " echoReaction=" + s.reactsWith(status("echoing")));
        }
        System.out.println("WEATHER " + weather.region + " status=" + weather.status + " duration=" + weather.statusDuration
            + " noise=" + weather.opacityMultiplier);
        P1Gameplay.check(weather.region.found() && weather.status == StatusEffects.sapped && weather.statusDuration == 480,
            "winter effect");
        for (var liquid : liquids) {
            System.out.println("LIQUID " + liquid + " icon=" + liquid.uiIcon + " color=" + liquid.color);
            P1Gameplay.check(liquid.uiIcon.found(), liquid.name);
        }
        for (int i = 0; i < items.length; i++) home.core().items.set(content.item("dp-" + items[i]), 111 * (i + 1));
        for (int dir : new int[]{-1, 1}) {
            for (var name : new String[]{"dp-cyano", "dp-cyanonorm"}) {
                var sub = content.unit(name).spawn(dir < 0 ? home : Team.crux,
                    (128 + dir * (name.equals("dp-cyano") ? 12 : 6)) * 8, 116 * 8);
                sub.rotation = dir < 0 ? 0 : 180;
                sub.controller(new AIController() {
                    @Override public void updateUnit() {}
                });
            }
        }
    }

    static boolean matches(Element e, TextureRegion icon) {
        return e instanceof Image image && image.getDrawable() instanceof TextureRegionDrawable region
            && region.getRegion() == icon;
    }

    static void measure(String name, Element icon, int size) {
        P1Gameplay.check(icon != null, name + " missing in HUD");
        for (var e = icon; e != null; e = e.parent) P1Gameplay.check(e.visible, name + " not visible");
        var pos = icon.localToStageCoordinates(new Vec2());
        System.out.println("HUD " + name + " " + pos + " " + icon.getWidth() + "x" + icon.getHeight());
        P1Gameplay.check(icon.getWidth() == size && icon.getHeight() == size, name + " icon size");
    }

    // Compare corresponding RGB channels in two fixed rows, using top-left image coordinates.
    static void compare(Pixmap image, String name, int x, int y, int dx, int dy, int width) {
        int total = 0;
        for (int i = 0; i < width; i++) {
            int a = image.get(x + i, y), b = image.get(x + dx + i, y + dy);
            for (int shift = 8; shift <= 24; shift += 8) {
                total += Math.abs((a >>> shift & 255) - (b >>> shift & 255));
            }
        }
        System.out.printf(java.util.Locale.ROOT, "ROW %s (%d,%d) (%d,%d) width=%d mean=%.2f%n",
            name, x, y, x + dx, y + dy, width, total / (3f * width));
    }

    void inspect(int phase, Set<String> expected) {
        boolean snow = frame > 260;
        System.out.println("FRAME " + frame + " camera=" + Core.camera.position + " width=" + Core.camera.width
            + " weather=" + (weather.isActive() ? weather.instance().opacity : 0)
            + " sapped=" + pilot.getDuration(StatusEffects.sapped) + " pilot=" + player.unit());
        P1Gameplay.check(Core.camera.width == 640 && Core.camera.position.epsilonEquals(1024, 1024, .1f), "camera");
        P1Gameplay.check(player.unit() == pilot && !pilot.dead(), "pilot");
        P1Gameplay.check(weather.isActive() == snow && pilot.hasEffect(StatusEffects.sapped) == snow, "sapped");
        if (snow) {
            P1Gameplay.check(weather.instance().opacity > .99f, "weather opacity");
            measure("sapped", Core.scene.find(e -> matches(e, StatusEffects.sapped.uiIcon)), 32);
        }
        for (String name : items) {
            var item = content.item("dp-" + name);
            P1Gameplay.check(item.uiIcon.found(), name);
            measure(name, ui.hudfrag.coreItems.find(e -> matches(e, item.uiIcon)), 24);
        }
        for (String name : states) {
            var s = status(name);
            var icon = Core.scene.find(e -> matches(e, s.uiIcon));
            System.out.println("CHECK " + s + " active=" + pilot.hasEffect(s) + " time=" + pilot.getDuration(s)
                + " widget=" + (icon != null));
            P1Gameplay.check(pilot.hasEffect(s) == expected.contains(name) && (icon != null) == pilot.hasEffect(s), name);
            if (pilot.hasEffect(s)) measure(s.name, icon, 32);
        }
        for (int i = 0; i < liquids.length; i++) {
            var pipe = (ConduitBuild)world.build(128, 144 - i * 3);
            System.out.println("PIPE " + pipe.liquids.current() + " fill=" + pipe.smoothLiquid);
            P1Gameplay.check(pipe.liquids.current() == liquids[i] && pipe.smoothLiquid > .95f, liquids[i].name);
        }
        boolean full = phase == 239;
        var pix = full ? ScreenUtils.getFrameBufferPixmap(0, 0, 1280, 720, true)
            : ScreenUtils.getFrameBufferPixmap(0, 600, 192, 40, true);
        if (full) {
            P1Gameplay.check(crystal.isAdded() && fluid.isAdded(), "shots");
            compare(pix, "team", 280, 360, 640, 0, 80);
            compare(pix, "starweave", 320, 280, 0, 12, 92);
            compare(pix, "cutstream", 680, 424, 0, 12, 96);
            compare(pix, "steam/empty", 480, 104, 0, 96, 320);
            compare(pix, "doralian/empty", 480, 152, 0, 48, 320);
        }
        String name = System.getProperty("p2.winter", "icons");
        PixmapIO.writePng(output.child(name + "-" + frame + ".png"), pix);
        pix.dispose();
    }

    void fire() {
        var starweave = (ItemTurret)content.block("dp-starweave");
        var cutstream = (LiquidTurret)content.block("dp-cutstream");
        crystal = starweave.ammoTypes.get(content.item("dp-doralia")).create(null, home, 108*8, 133*8, 0);
        fluid = cutstream.ammoTypes.get(liquids[1]).create(null, Team.crux, 148*8, 124*8, 180);
    }

    @Override public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            if (frame == -1) start();
            frame++;
            renderer.camerascale = renderer.targetscale = 2;
            Core.camera.position.set(1024, 1024);
            for (int x = 116; x <= 140; x++) {
                for (int i = 0; i < liquids.length; i++) {
                    var pipe = world.build(x, 144 - i * 3);
                    pipe.liquids.set(liquids[i], pipe.block.liquidCapacity);
                }
            }
            if (frame == 90) {
                pilot = UnitTypes.reign.spawn(home, 1024, 1024);
                player.unit(pilot);
            }
            // Repeat the same status sequence when the snowfall has reached >99% opacity.
            int phase = frame >= 1390 ? frame - 1300 : frame;
            if (phase == 90) pilot.apply(status("echoing"), 360);
            if (phase == 130) {
                pilot.apply(status("annealed"), 1200);
                pilot.apply(status("assimtherizing"), 1200);
                pilot.apply(status("diving"), 80);
                pilot.apply(status("wither"), 60);
            }
            if (phase == 160) pilot.apply(status("echoing"), 360);
            if (phase == 195) {
                pilot.unapply(status("assimtherizing"));
                pilot.apply(status("resonancing"), 1200);
            }
            if (frame == 260) weather.create(1, 2400);
            if (phase == 230) fire();
            super.update();
            switch (phase) {
                case 120 -> inspect(phase, Set.of());
                case 150 -> inspect(phase, Set.of("annealed", "assimtherizing", "diving", "wither"));
                case 180 -> inspect(phase, Set.of("annealed", "assimtherizing", "echoing", "wither"));
                case 239 -> inspect(phase, Set.of("annealed", "resonancing", "echoing"));
            }
            if (frame == 1539) System.exit(0);
        } catch (Throwable error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}

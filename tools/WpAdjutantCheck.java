import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.core.*;
import mindustry.game.MapMarkers;
import mindustry.game.MapObjectives.LineMarker;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.MapObjectives.TextureMarker;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.logic.*;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.nio.file.*;
import static mindustry.Vars.*;

/**
 * JDK 17, Mindustry v160.8 server-release.jar. Pass MAP and tutorial-adjutant-wp.mlog.
 * Runs the unmodified Mlog in two world processors on a disposable in-memory map.
 * Simulates client sensors and per-client markers, not a network or a renderer.
 */
public class WpAdjutantCheck implements ApplicationListener {
    private final Fi map;
    private final String source;
    private int tick;
    private Client a, b;

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Expected MAP and MLOG paths");
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new WpAdjutantCheck(args), failure -> {
            failure.printStackTrace();
            System.exit(1);
        });
    }

    WpAdjutantCheck(String[] args) throws Exception {
        map = new Fi(Path.of(args[0]).toAbsolutePath().toFile());
        source = Files.readString(Path.of(args[1]));
    }

    static void check(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }

    static Tile empty() {
        for (var tile : world.tiles) if (tile.block() == Blocks.air) return tile;
        throw new AssertionError("no free test site");
    }

    class Client implements Senseable {
        final MapMarkers markers = new MapMarkers();
        final LogicBuild wp;
        boolean spawned, dead, pressed;
        double cx, width, height, mx, my, px, py;

        Client(double cx, double width, double height, Tile target) {
            this.cx = cx;
            this.width = width;
            this.height = height;
            var tile = empty();
            tile.setBlock(Blocks.worldProcessor, Team.sharded);
            wp = (LogicBuild)tile.build;
            if (target != null) wp.links.add(new LogicLink(target.x, target.y, "transmitter1", true));
            wp.updateCode(source, false, null);
            check(wp.executor.initialized(), "failed to assemble");
            for (var instruction : wp.executor.instructions) {
                check(!(instruction instanceof LExecutor.NoopI), "unrecognized instruction");
            }
        }

        @Override public double sense(LAccess what) {
            return switch (what) {
                case cameraX -> cx;
                case cameraY -> 100;
                case x -> px;
                case y -> py;
                case cameraWidth -> width;
                case cameraHeight -> height;
                case shootX -> cx + width * (mx - 0.5);
                case shootY -> 100 + height * (my - 0.5);
                case dead -> dead ? 1 : 0;
                case shooting -> pressed ? 1 : 0;
                default -> throw new AssertionError("unexpected sensor " + what);
            };
        }

        void frame() {
            state.markers = markers;
            logicVars.get("@clientUnit", true).setconst(spawned ? this : null);
            logicVars.get("@clientLocale", true).setconst(this == a ? "zh_CN" : "en");
            logicVars.set("@client", this == a ? 0 : 1);
            wp.update();
        }

        double number(String name) {
            var value = wp.executor.optionalVar(name);
            check(value != null, "unknown variable " + name);
            return value.num();
        }

        String text() {
            return ((TextMarker)markers.get((int)number("id.Textbox"))).text;
        }

        boolean complete() {
            return number("finished") == 1 && text().equals(wp.executor.optionalVar("line").obj());
        }

        void checkAvatar() {
            var avatar = (TextureMarker)markers.get((int)number("id"));
            check(avatar.texture.value instanceof mindustry.world.Block face && face.name.startsWith("dp-Yumu"), "missing portrait");
            check(avatar.pos.epsilonEquals((float)((cx + (number("x.UI.set") - .5) * width) * tilesize),
                (float)((100 + (number("y.UI.set") - .5) * height) * tilesize), .01f), "camera tracking");
        }

        void point(double x, double y, boolean down) {
            mx = x;
            my = y;
            pressed = down;
            advance(3);
        }

        void click(double dy) {
            point(number("x.UI.set"), number("y.UI.set") + dy, true);
            point(mx, my, false);
        }
    }

    void advance(int frames) {
        for (int i = 0; i < frames; i++) {
            logicVars.set("@tick", ++tick);
            logicVars.set("@time", tick * 1000.0 / 60);
            a.frame();
            b.frame();
        }
    }

    void checkGuide() {
        var target = empty();
        target.setBlock(content.block("dp-phonon-transmitter"), Team.sharded);
        b = new Client(220, 120, 90, target);
        b.spawned = true;
        b.px = target.x + 9;
        b.py = target.y;
        advance(360);
        check(b.number("guide") == 1 && b.number("english") == 1 && b.complete(), "English guide");
        String directions = b.text();
        var line = (LineMarker)b.markers.get((int)b.number("id.Line.Pinglocation"));
        check(line.endPos.epsilonEquals(target.worldx(), target.worldy(), .01f), "guide endpoint");
        b.px--;
        advance(360);
        check(b.number("guide") == 0 && b.number("arrived") == 1 && b.complete()
            && !directions.equals(b.text()), "station arrival");
        a = new Client(160, 160, 90, target);
        a.spawned = true;
        a.px = target.x;
        a.py = target.y;
        String[] cn = {"右", "上", "左", "下"};
        String[] en = {"right", "up", "left", "down"};
        for (int rotation = 0; rotation < 4; rotation++) {
            target.build.rotation = rotation;
            advance(390);
            check(a.complete() && a.text().contains(cn[rotation]), "Chinese direction " + rotation);
            check(b.complete() && b.text().contains(en[rotation]), "English direction " + rotation);
        }
        a.click(-.12);
        target.build.rotation = 0;
        advance(390);
        check(a.number("visible") == 0 && b.complete() && b.text().contains("right"), "turn reopened dismissed guide");
        b.click(-.12);
        b.px++;
        advance(5);
        b.px--;
        advance(5);
        check(b.number("visible") == 0 && a.number("visible") == 0, "repeated or shared arrival");
        System.out.println("PASS linked station, 8-tile trigger, all four directions in Chinese and English, no repeated arrival");
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/luna-tests/" + System.nanoTime()));
        headless = true;
        loadLocales = false;
        loadSettings();
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        mods.loadModPatches();
        logic = new Logic();
        netServer = new NetServer();
        try {
            var level = MapIO.createMap(map, true);
            world.loadMap(level, level.rules());
            state.rules = level.rules();
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
        check(!world.isInvalidMap(), "failed to load map");
        Time.delta = 1;
        logicVars.update();
        a = new Client(160, 160, 90, null);
        b = new Client(220, 120, 90, null);
        advance(60);
        check(a.number("ready") == 0 && b.number("visible") == 0, "started without player");
        a.spawned = true;
        advance(30);
        check(a.number("visible") == 1 && b.number("ready") == 0, "late join");
        a.checkAvatar();
        b.spawned = true;
        advance(24);
        b.checkAvatar();
        String partial = a.text();
        check(!partial.isEmpty() && a.number("finished") == 0, "typewriter not running");
        a.click(-.12);
        check(a.number("english") == 0 && a.complete() && a.text().length() > partial.length(), "skip");
        a.click(-.12);
        check(a.number("visible") == 0 && b.number("visible") == 1 && b.number("finished") == 0, "independent close");
        System.out.println("PASS native assembly, spawn, late join, typewriter, skip and local close");

        double x = b.number("x.UI.set");
        a.point(a.number("x.UI.set"), a.number("y.UI.set"), true);
        a.point(.37, .55, true);
        a.point(.37, .55, false);
        check(Math.abs(a.number("x.UI.set") - .37) < .01 && b.number("x.UI.set") == x, "drag");
        check(a.number("visible") == 0, "drag treated as tap");
        a.cx += 10;
        a.width *= .5;
        a.height *= .5;
        advance(5);
        a.checkAvatar();
        a.click(.03);
        check(a.number("visible") == 1, "off-center replay tap mistaken for drag");
        a.dead = true;
        advance(5);
        check(a.number("ready") == 0 && a.number("visible") == 0 && a.markers.size() == 0
            && b.number("visible") == 1, "death");
        a.spawned = false;
        advance(10);
        a.dead = false;
        a.spawned = true;
        advance(30);
        a.checkAvatar();
        if (a.number("visible") == 0) a.click(0);
        check(a.number("visible") == 1, "respawn");
        advance(60 * 20);
        check(a.number("visible") == 0 && b.number("visible") == 0, "dialog timeout");
        System.out.println("PASS drag, camera tracking, replay, death, respawn and timeout");
        checkGuide();
        System.exit(0);
    }
}

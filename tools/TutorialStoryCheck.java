import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.core.*;
import mindustry.game.MapMarkers;
import mindustry.game.MapObjectives.LineMarker;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.MapObjectives.TextureMarker;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.logic.*;
import mindustry.world.Tile;
import mindustry.world.blocks.heat.HeatProducer.HeatProducerBuild;
import mindustry.world.blocks.production.HeatCrafter.HeatCrafterBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static mindustry.Vars.*;

/**
 * Run the story on a disposable copy of the tutorial map with JDK 17 and v160.8.
 * As in WpAdjutantCheck, real processors see simulated client inputs and isolated
 * marker lists. This does not exercise rendering, touch devices or networking.
 */
public class TutorialStoryCheck implements ApplicationListener {
    final Fi map, home;
    final String source;
    int tick;
    Client host, a, b;

    public static void main(String[] args) throws IOException {
        check(args.length == 2, "Expected MAP and tutorial-story-wp.mlog");
        var test = new TutorialStoryCheck(args);
        System.setProperty("mindustry.data.dir", test.home.absolutePath());
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(test, error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    TutorialStoryCheck(String[] args) throws IOException {
        map = new Fi(Path.of(args[0]).toAbsolutePath().toFile());
        source = Files.readString(Path.of(args[1]));
        Path root = Files.createDirectories(Path.of("dist", "storycheck70"));
        home = new Fi(Files.createTempDirectory(root, "run-").toAbsolutePath().toFile());
    }

    static void check(boolean valid, String description) {
        if (!valid) throw new AssertionError(description);
    }

    static Tile empty() {
        for (var tile : world.tiles) if (tile.block() == Blocks.air) return tile;
        throw new AssertionError("no free test tile");
    }

    class Client implements Senseable {
        final MapMarkers markers = new MapMarkers();
        final LogicBuild wp;
        final String locale;
        boolean spawned, dead, pressed;
        Object craft = mindustry.content.UnitTypes.alpha;
        Object cargo;
        double cx, cy, width, height, mx, my, px, py;

        Client(String locale, double width, double height) {
            this.locale = locale;
            this.width = width;
            this.height = height;
            // No links or shared scratch data. The original file is never saved.
            var tile = empty();
            tile.setBlock(Blocks.worldProcessor, Team.sharded);
            wp = (LogicBuild)tile.build;
            wp.updateCode(source, false, null);
            check(wp.executor.initialized(), "failed to assemble");
            int i = 0;
            for (var instruction : wp.executor.instructions) {
                check(!(instruction instanceof LExecutor.NoopI), "unrecognized instruction " + i++);
            }
        }

        @Override public Object senseObject(LAccess what) {
            return what == LAccess.type ? craft : what == LAccess.firstItem ? cargo : Senseable.noSensed;
        }

        @Override public double sense(LAccess what) {
            return switch (what) {
                case cameraX -> cx;
                case cameraY -> cy;
                case x -> px;
                case y -> py;
                case cameraWidth -> width;
                case cameraHeight -> height;
                case shootX -> cx + width * (mx - .5);
                case shootY -> cy + height * (my - .5);
                case dead -> dead ? 1 : 0;
                case shooting -> pressed ? 1 : 0;
                default -> throw new AssertionError("unexpected sensor " + what);
            };
        }

        void frame() {
            state.markers = markers;
            logicVars.get("@clientUnit", true).setconst(spawned ? this : null);
            logicVars.get("@clientLocale", true).setconst(locale);
            logicVars.set("@client", this == host ? 0 : 1);
            wp.update();
        }

        double number(String name) {
            var value = wp.executor.optionalVar(name);
            check(value != null, "unknown variable " + name);
            return value.num();
        }

        boolean shown(String id) {
            var marker = markers.get((int)number(id));
            return marker != null && markers.worldMarkers.contains(marker, true);
        }

        boolean visible() {
            return number("visible") == 1 && shown("id.Textbox");
        }

        void hidden() {
            check(number("visible") == 0 && !shown("id.Textbox") && !shown("id.TextboxBackground"),
                locale + " expected a closed dialog at " + px + "," + py);
        }

        String text() {
            return ((TextMarker)markers.get((int)number("id.Textbox"))).text;
        }

        boolean complete() {
            return visible() && number("finished") == 1 && text().equals(wp.executor.optionalVar("line").obj());
        }

        void ghost(String block, double x, double y, float size, float degrees) {
            var ghost = (TextureMarker)markers.get((int)number("id.Ghost"));
            check(shown("id.Ghost") && shown("id.Border") && ghost.texture.value == content.block(block)
                && ghost.pos.epsilonEquals((float)x * tilesize, (float)y * tilesize, 0.01f)
                && number("span") == size && number("angle") == degrees, "missing or misaligned ghost " + block);
        }

        void clearSite() {
            check(!shown("id.Ghost") && !shown("id.Border"), "stale ghost in scene " + number("scene"));
        }

        void checkAvatar() {
            check(shown("id"), locale + " missing portrait");
            var avatar = (TextureMarker)markers.get((int)number("id"));
            check(avatar.texture.value instanceof mindustry.world.Block face && face.name.startsWith("dp-Yumu"), "invalid portrait");
            check(avatar.pos.epsilonEquals((float)((cx + (number("x.UI.set") - .5) * width) * tilesize),
                (float)((cy + (number("y.UI.set") - .5) * height) * tilesize), .01f), "camera tracking");
        }

        void enter(double x, double y) {
            spawned = true;
            cx = px = x;
            cy = py = y;
        }

        void expect(int expected) {
            check(visible() && number("scene") == expected,
                locale + " expected scene " + expected + ", got " + number("scene") + " visible=" + visible());
        }

        void point(double x, double y, boolean down) {
            mx = x;
            my = y;
            pressed = down;
            advance(3);
        }

        void clickText() {
            check(visible(), "no text to tap");
            var pos = ((TextMarker)markers.get((int)number("id.Textbox"))).pos;
            point(.5 + (pos.x / tilesize - cx) / width, .5 + (pos.y / tilesize - cy) / height, true);
            point(mx, my, false);
        }

        String readEnding() {
            for (int i = 0; i < 12 && visible(); i++) {
                if (complete() && number("last") == 1) return text();
                clickText();
            }
            throw new AssertionError("final line missing");
        }

        void clickAvatar() {
            point(number("x.UI.set"), number("y.UI.set"), true);
            point(mx, my, false);
        }
    }

    void advance(int frames) {
        for (int i = 0; i < frames; i++) {
            state.tick = ++tick;
            logicVars.set("@tick", tick);
            logicVars.set("@time", tick * 1000.0 / 60);
            host.frame();
            a.frame();
            b.frame();
            check(host.markers.size() == 0, "dedicated host created story markers");
        }
    }

    void run() {
        advance(60);
        check(a.markers.size() == 0 && b.markers.size() == 0, "started without players");
        a.enter(248, 92);
        advance(90);
        check(a.shown("id.Frame") && !a.shown("id") && a.text().contains("通讯请求"), "incoming call");
        boolean reveal=false, reef=false, guide=false;
        for(int t=0;t<640 && a.number("opening")==1;t++){
            advance(1);
            reveal |= a.number("reveal") > 0 && a.number("reveal") < 1;
            if(a.number("scene")==1 && a.complete()) {
                reef |= a.text().contains("屋顶");
                guide |= a.text().contains("涨潮");
            }
        }
        check(reveal && reef && guide && a.number("opening")==0, "opening and camera release");
        advance(30);
        a.expect(15);
        a.checkAvatar();
        for (int i = 0; i < 2 && a.number("beat") == 0; i++) a.clickText();
        if (!a.complete()) a.clickText();
        check(a.text().contains("物品菜单") && a.text().contains("空地按住射击") && a.text().contains("别松手")
            && a.number("y.Ping") == 95 && world.tile(248, 95).block() == Blocks.air, "first aim at open ground");
        String steps = a.readEnding();
        check(steps.contains("移到核心") && steps.contains("半秒") && a.number("y.Ping") == 92,
            "drag onto the core without releasing");
        b.enter(238, 94);
        checkLanding();
        a.enter(248, 125);
        b.enter(252, 146);
        advance(90);
        check(a.markers.size() == 0 && b.markers.size() == 0, "interrupted credits or sea bypass");

        a.enter(248, 170);
        advance(42);
        check(a.visible() && a.number("scene") == 50 && a.number("beat") == 0 &&
            a.number("english") == 0 && !a.text().isEmpty() && !a.complete(), "first line typing");
        check(b.markers.size() == 0, "started for distant player");
        a.checkAvatar();
        String prefix = a.text();
        a.clickText();
        check(a.complete() && a.text().startsWith(prefix) && a.text().length() > prefix.length() &&
            a.text().codePoints().anyMatch(Character::isIdeographic), "Chinese skip");
        check(a.text().contains("24") && a.text().contains("钍") && a.number("x.Ping")==245.5,
            "pick up thorium at the west bin");
        b.enter(248, 170);
        advance(36);
        check(b.visible() && b.number("english") == 1 && !b.complete(), "late English arrival");
        b.clickText();
        check(b.complete() && b.text().codePoints().noneMatch(Character::isIdeographic), "English skip");
        a.clickText();
        check(a.visible() && a.number("beat") == 1 && b.complete() && b.number("beat") == 0, "manual advance");
        a.clickAvatar();
        a.hidden();
        System.out.println("PASS bridge, sea bypass, local arrival, bilingual typing, skip, advance and collapse");

        double otherX = b.number("x.UI.set");
        a.point(a.number("x.UI.set"), a.number("y.UI.set"), true);
        a.point(.37, .55, true);
        a.point(.37, .55, false);
        check(Math.abs(a.number("x.UI.set") - .37) < .01 && b.number("x.UI.set") == otherX, "local drag");
        a.hidden();
        a.cx += 10;
        a.width *= .5;
        a.height *= .5;
        advance(5);
        a.checkAvatar();
        for (int i = 0; i < 900 && b.number("beat") == 0; i++) advance(1);
        check(b.visible() && b.number("beat") == 1, "automatic advance");
        a.hidden();
        a.enter(220, 220);
        advance(60);
        a.hidden();
        a.checkAvatar();
        a.clickAvatar();
        a.expect(49);
        check(a.readEnding().contains("那支笔") && a.number("penStory")==1 && b.number("penStory")==0,
            "chart recollection must stay with the listener");
        a.clickAvatar();
        a.hidden();
        a.enter(248, 170);
        advance(60);
        a.expect(50);
        a.clickAvatar();
        a.hidden();
        a.clickAvatar();
        check(a.visible() && a.number("scene") == 50, "reopen by tapping the portrait");
        for (int i = 0; i < 12 && a.visible(); i++) a.clickText();
        a.hidden();
        advance(120);
        a.hidden();
        System.out.println("PASS camera scale, drag, auto advance, quiet re-entry, replay and final close");

        a.cargo=Items.thorium;
        advance(30);
        a.expect(51);
        check(a.number("x.Ping")==248 && a.number("y.Ping")==174 && a.readEnding().contains("拖到"),"centrifuge handoff");
        a.cargo=null;
        var machine=world.build(248,174);
        machine.items.set(Items.thorium,23);
        advance(30);
        a.expect(50);
        machine.items.set(Items.thorium,24);
        advance(30);
        a.expect(52);
        b.expect(52);
        System.out.println("PASS west bin, carried thorium, 23/24 boundary and shared first batch");
        checkStation();
        checkLabs();
        checkSamples();
        checkRepair();
        checkElectives();
        checkCargoAndPier();
        checkInterrupted();
        checkCameraExit();
    }

    void checkElectives() {
        // Two independent routes, visiting different rooms at the same time.
        int[][] rooms = {
            {126,184,108,189}, {310,127,295,123}, {356,203,342,207}, {350,276,344,273},
            {132,128,121,135}, {378,108,378,115}, {414,108,414,115}, {138,263,138,263}
        };
        b = new Client("en_US", 36, 27);
        for (int i = 0; i < rooms.length; i++) {
            int j = rooms.length - 1 - i;
            a.enter(rooms[i][0], rooms[i][1]);
            b.enter(rooms[j][0], rooms[j][1]);
            advance(i == 0 ? 330 : 90);
            a.expect(32 + i);
            b.expect(32 + j);
            check(a.number("x.Ping") == rooms[i][2] && a.number("y.Ping") == rooms[i][3], "wrong A waypoint");
            check(b.number("x.Ping") == rooms[j][2] && b.number("y.Ping") == rooms[j][3], "wrong B waypoint");
        }
        a.enter(248, 128);
        b.enter(396, 108);
        advance(36);
        a.hidden();
        b.hidden();
        a.enter(126, 184);
        advance(60);
        a.hidden();
        a.clickAvatar();
        advance(30);
        a.expect(32);
        System.out.println("PASS 6 electives, 2 isolation rooms, free yard, bridge silence, local replay");
    }

    void checkLanding() {
        var team = Team.sharded;
        var shard = world.tile(248, 92);
        var dock = world.tile(248, 162);
        shard.remove();
        var truck = content.unit("dp-aleph").spawn(team, 248 * tilesize, 92 * tilesize);
        state.teams.updateTeamStats();
        advance(30);
        a.expect(16);
        a.craft = truck.type;
        advance(30);
        a.expect(17);
        a.enter(248, 162);
        advance(30);
        a.expect(18);
        a.ghost("core-shard", 248, 162, 3, 0);
        a.clickAvatar();
        a.ghost("core-shard", 248, 162, 3, 0);
        world.tile(247, 161).setBlock(Blocks.copperWall, team);
        advance(15);
        a.clearSite();
        world.tile(247, 161).remove();
        truck.remove();
        a.craft = mindustry.content.UnitTypes.alpha;
        dock.setBlock(Blocks.coreShard, team);
        state.teams.updateTeamStats();
        advance(30);
        a.expect(19);
        a.clearSite();
        dock.build.items.set(Items.metaglass, 50);
        advance(30);
        a.expect(25);
        a.cargo = content.item("dp-myriad-alloy");
        advance(30);
        a.expect(26);
        a.cargo = null;
        dock.build.items.set(content.item("dp-myriad-alloy"), 4);
        advance(30);
        a.expect(27);
        dock.build.items.set(content.item("dp-myriad-alloy"), 0);
        System.out.println("PASS incoming call, MCV steps, dock ghost, collision, shared delivery");
    }

    // Feed observations into the map in memory. TutorialStationCheck runs the actual production chains.
    void checkLabs() {
        a.enter(196, 201);
        b.enter(300, 201);
        advance(60);
        check(a.visible() && a.number("scene") == 10 && b.visible() && b.number("scene") == 20, "simultaneous labs");
        a.ghost("surge-wall", 195, 201, 1, 0);
        b.clearSite();
        b.dead = true;
        advance(8);
        check(b.markers.size() == 0 && b.number("ready") == 0 && a.visible(), "local death");
        b.spawned = false;
        advance(10);
        b.dead = false;
        b.enter(300, 201);
        advance(60);
        b.checkAvatar();
        if (!b.visible()) b.clickAvatar();
        check(b.visible() && b.number("scene") == 20, "respawn and replay");
        var target = world.tile(195, 201);
        target.setBlock(Blocks.surgeWall, Team.sharded);
        world.build(306, 204).items.add(content.item("dp-einsteinium"), 1);
        advance(30);
        a.expect(11);
        a.clearSite();
        b.expect(20);
        world.build(191, 204).items.add(content.item("dp-doralia"), 1);
        world.build(306, 196).items.add(Items.titanium, 3);
        advance(30);
        a.expect(12);
        b.expect(21);
        target.remove();
        advance(30);
        a.hidden();
        a.clickAvatar();
        a.expect(10);
        a.enter(248, 135);
        advance(12);
        check(a.markers.size() == 0 && b.visible(), "return bridge clearance");
        System.out.println("PASS two independent lab scenes, death, respawn and bridge clearance");
    }

    void checkStation() {
        b = new Client("zh_CN", 36, 27);
        b.enter(220, 220);
        advance(330);
        ((HeatProducerBuild)world.build(248, 174)).heat = 15;
        advance(30);
        a.expect(2);
        b.enter(248, 170);
        advance(30);
        b.expect(2);
        a.ghost("dp-heat-exchanger", 245.5, 173.5, 2, 0);
        world.tile(245, 173).setBlock(content.block("dp-heat-exchanger"), Team.sharded);
        advance(15);
        a.clearSite();
        if (!a.complete()) a.clickText();
        if (!b.complete()) b.clickText();
        check(a.complete() && b.complete() && !a.text().equals(b.text()), "late arrival at a running station");
        world.build(243, 177).liquids.add(content.liquid("dp-steam-water"), 1);
        advance(30);
        a.expect(3);
        world.build(254, 173).liquids.add(content.liquid("dp-liquid-doralian"), 1);
        advance(30);
        a.expect(4);
        System.out.println("PASS station start, steam and melt");
    }

    void checkSamples() {
        a.enter(190, 244);
        b.enter(248, 244);
        advance(30);
        a.expect(30);
        a.ghost("pulse-conduit", 190, 241, 1, 90);
        world.tile(190, 241).setBlock(Blocks.pulseConduit, Team.sharded, 1);
        b.expect(40);
        var pipe = world.build(190,241);
        pipe.rotation=3;
        advance(30);
        a.expect(47);
        a.clearSite();
        pipe.rotation=1;
        advance(30);
        a.expect(48);
        a.clearSite();
        world.build(202, 244).liquids.add(Liquids.slag, 2f);
        var furnace = world.build(240, 244);
        furnace.liquids.add(content.liquid("dp-liquid-doralian"), 2f);
        furnace.items.add(Items.surgeAlloy, 1);
        var alloy = content.item("dp-myriad-alloy");
        world.build(257, 238).items.add(alloy, 4);
        advance(30);
        a.expect(31);
        b.expect(43);
        furnace.efficiency = 1;
        advance(30);
        b.expect(41);
        world.build(240, 252).items.add(alloy, 1);
        advance(30);
        b.expect(42);
        b.clickAvatar();
        b.enter(220, 220);
        advance(30);
        b.enter(248, 244);
        advance(30);
        b.hidden();
        a.enter(248, 244);
        advance(30);
        a.expect(42);
        b.hidden();
        System.out.println("PASS well, empty feed, spare isolation, first alloy and independent high scene flags");
    }

    void checkRepair() {
        var socket = world.tile(248, 176);
        check(socket.block() == Blocks.air, "north repair slot");
        a.enter(248, 170);
        advance(30);
        a.clearSite();
        Team.sharded.core().items.set(content.item("dp-myriad-alloy"), 4);
        advance(30);
        a.expect(8);
        a.ghost("dp-phonon-transmitter", 248, 176, 1, 90);
        var heater = (HeatProducerBuild)world.build(248, 174);
        heater.heat = 0;
        socket.setBlock(content.block("dp-phonon-transmitter"), Team.sharded, 1);
        advance(30);
        a.expect(9);
        a.clearSite();
        heater.heat = 15;
        advance(30);
        a.expect(14);
        socket.build.rotation = 0;
        advance(30);
        a.expect(5);
        socket.build.rotation = 3;
        advance(60);
        a.expect(6);
        var guide = (LineMarker)a.markers.get((int)a.number("id.Line.Pinglocation"));
        check(a.shown("id.Line.Pinglocation") && guide.endPos.epsilonEquals(248 * tilesize, 176 * tilesize, .01f), "repair pin");
        check(socket.build.rotation == 3, "story changed a player building");
        a.clickAvatar();
        advance(60);
        a.hidden();
        var steam = content.liquid("dp-steam-water");
        world.build(251, 177).liquids.add(steam, 1);
        advance(30);
        a.hidden();
        socket.build.rotation = 1;
        advance(30);
        check(a.number("place")==14 && a.number("logged")==0, "residual steam ended the story");
        ((HeatCrafterBuild)world.build(248,177)).heat=5;
        advance(30);
        a.expect(7);
        String ending = a.readEnding();
        check(a.number("beat") == 2, "opening callback");
        b = new Client("zh_CN", 48, 27);
        b.enter(248, 170);
        advance(330);
        b.expect(7);
        check(b.number("beat") == 0 && a.number("beat") == 2, "local rejoin");
        check(!b.readEnding().equals(ending), "late arrival ending");
        advance(60 * 30);
        a.hidden();
        b.hidden();
        a.enter(248,162);
        b.enter(248,92);
        advance(40);
        a.expect(13);
        b.expect(28);
        check(b.readEnding().contains("蚀月沙洲"),"ordinary return");
        a.enter(248,92);
        advance(40);
        a.expect(28);
        check(a.readEnding().contains("蚀月沙洲"),"pen return");
        System.out.println("PASS reversed transmitter, residual steam, final scene, rejoin and automatic close");
    }

    void checkCargoAndPier() {
        a = new Client("zh_CN", 48, 27);
        b = new Client("en_US", 36, 27);
        a.enter(310,127);
        b.enter(220,184);
        advance(340);
        a.expect(33);
        b.clickAvatar();
        b.expect(0);
        check(b.readEnding().contains("Drag"), "help before the reef");
        var bin=world.build(317,131).items;
        var filter=(UnloaderBuild)world.build(319,131);
        bin.set(Items.copper,31);
        advance(30);
        a.expect(44);
        check(a.readEnding().contains("清空") && filter.sortItem==Items.copper,"only prompt the player");
        filter.sortItem=null;
        advance(30);
        a.expect(46);
        bin.set(Items.lead,1);
        b.enter(310,127);
        advance(30);
        a.expect(45);
        b.expect(45);
        if (!a.complete()) a.clickText();
        if (!b.complete()) b.clickText();
        check(a.text().contains("拿走") && b.text().contains("sample"), "explain wildcard pickup");
        check(a.readEnding().contains("隔离舱") && b.readEnding().contains("quarantine"),"cargo callback");
        a.enter(378,108);
        b.enter(414,108);
        advance(45);
        a.expect(37);
        b.expect(38);
        check(a.readEnding().contains("碎屑"), "quarantine precautions");
        b.clickAvatar();
        check(a.number("caution")==1 && b.number("caution")==0, "only finished warnings count");
        a.enter(248,170);
        b.enter(248,170);
        advance(50);
        a.expect(7);
        b.expect(7);
        a.readEnding();
        b.readEnding();
        a.enter(248,92);
        b.enter(248,92);
        advance(30);
        a.expect(29);
        b.expect(28);
        check(a.readEnding().contains("蚀月沙洲") && b.readEnding().contains("Shoals"), "separate return lines");
        System.out.println("PASS staged cargo prompts, quarantine, different bilingual endings on one map");
    }

    void checkInterrupted() {
        a=new Client("zh_CN",48,27);
        b=new Client("en_US",36,27);
        a.enter(220,184);
        b.enter(220,184);
        advance(340);
        var socket=world.tile(248,176);
        socket.remove();
        ((HeatProducerBuild)world.build(248,174)).heat=0;
        a.enter(248,211);
        b.enter(248,211);
        advance(28);
        a.clickAvatar();
        b.clickAvatar();
        a.expect(1);
        b.expect(1);
        b.clickText();
        a.enter(196,201);
        b.enter(196,201);
        advance(35);
        check(a.number("knewReef")==0 && b.number("knewReef")==1,"interrupted reveal");
        a.enter(248,211);
        advance(32);
        a.clickAvatar();
        a.expect(1);
        a.readEnding();
        a.clickAvatar();
        a.enter(220,220);
        advance(25);
        a.clickAvatar();
        a.expect(49);
        check(a.readEnding().contains("那支笔"), "optional recollection");
        a.enter(414,108);
        advance(40);
        a.expect(38);
        check(a.readEnding().contains("安全") && a.number("caution")==1,"blight warning");
        socket.setBlock(content.block("dp-phonon-transmitter"), Team.sharded, 1);
        ((HeatProducerBuild)world.build(248,174)).heat=15;
        a.enter(248,170);
        advance(30);
        a.expect(7);
        a.readEnding();
        a.enter(248,92);
        advance(40);
        a.expect(29);
        a.clickText();
        check(a.text().contains("那支笔"),"chart callback");
        check(a.readEnding().contains("蚀月沙洲"),"end after personal callback");
        System.out.println("PASS interrupted opening, local pen memory, blight route and chart callback");
    }

    void checkCameraExit(){
        a=new Client("zh_CN",48,27);
        b=new Client("en_US",36,27);
        a.enter(238,94);
        advance(350);
        a.expect(25);
        check(a.number("opening")==0 && a.number("knewReef")==0,"late join replay");
        tick=1;
        world.tile(248,162).remove();
        world.tile(248,92).setBlock(Blocks.coreShard,Team.sharded);
        b.enter(238,94);
        advance(60);
        check(b.number("opening")==1 && a.number("opening")==0,"independent cutscenes");
        b.dead=true;
        advance(15);
        check(b.number("opening")==0 && b.markers.size()==0,"death left camera locked");
        b.dead=false;
        advance(45);
        b.expect(15);
        check(b.number("opening")==0,"respawn replayed opening");
        System.out.println("PASS late join, independent cutscene state, death and respawn");
    }

    @Override public void init() {
        try {
            Core.settings.setDataDirectory(home);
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
            logic.reset();
            var level = MapIO.createMap(map, true);
            world.loadMap(level, level.rules());
            state.rules = level.rules();
            check(!world.isInvalidMap() && world.width() == 512 && world.height() == 384, "expected the tutorial map");
            check(state.data.getMissingAssets().isEmpty(), "missing assets");
            Time.delta = 1;
            logicVars.update();
            host = new Client("zh_CN", 0, 0);
            a = new Client("zh_CN", 48, 27);
            b = new Client("en_US", 36, 27);
            run();
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

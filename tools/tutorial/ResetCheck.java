import arc.files.Fi;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.MapObjectives.TextureMarker;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;

import static mindustry.Vars.*;

/** DistrictCheck MAP ResetCheck --build uses two isolated test benches on an older map.
 * Without --build the embedded controllers talk to the real repair workers. */
class ResetCheck extends District {
    static final String script = "scripts/tutorial-reset-wp.mlog";
    static boolean fixture;

    static void build() {
        fixture = true;
        for (int x : new int[]{130, 156}) {
            put(x - 2, 261, "switch").enabled = false;
            put(x - 1, 261, "world-cell");
            put(x + 2, 261, "switch").enabled = false;
            processor(x, 261, script, x - 1, 261);
        }
        put(135, 266, "container");
    }

    record Console(LogicBuild wp, Building left, Building right, MemoryBuild memory) {
        Console(LogicBuild p) {
            this(p, world.build(p.tileX()-2, p.tileY()), world.build(p.tileX()+2, p.tileY()),
                 (MemoryBuild)world.build(p.tileX()-1, p.tileY()));
            check(left.block == Blocks.switchBlock && right.block == Blocks.switchBlock &&
                wp.optionalLink("cell1") == memory, "console wiring " + p);
        }

        int id() { return 13000000 + 3 * (wp.tileY() * world.width() + wp.tileX()); }

        double cell(int index) {
            var key = new LVar("index");
            var value = new LVar("value");
            key.setnum(index);
            memory.read(key, value);
            return value.num();
        }

        void mock(int index, double number) {
            check(fixture, "mock data on real map");
            var key = new LVar("index");
            var value = new LVar("value");
            key.setnum(index);
            value.setnum(number);
            memory.write(key, value);
        }

        void stage(int expected) {
            var found = wp.executor.optionalVar("stage").num();
            check(found == expected, "stage " + found + ", expected " + expected);
        }

        void label(String text) {
            var marker = (TextMarker)state.markers.get(id());
            check(marker != null && marker.text.contains(text), "expected " + text + ", actual " +
                  (marker == null ? "missing" : marker.text));
        }
    }

    static void verify() {
        ticks(40);
        var consoles = new java.util.ArrayList<Console>();
        String src = new Fi(script).readString("UTF-8").replace("\r", "").strip();
        for (var t : world.tiles) {
            if (t.build instanceof LogicBuild wp && wp.code.replace("\r", "").strip().equals(src)) {
                consoles.add(new Console(wp));
            }
        }
        check(consoles.size() >= 2, "expected independent consoles");
        var a = consoles.get(0);
        var b = consoles.get(1);
        for (var console : consoles) {
            check(!console.left.enabled && !console.right.enabled && console.cell(0) == 0, "unsafe boot");
            check(!state.markers.has(console.id()), "headless sign leak");
            console.stage(0);
        }
        var pilot = UnitTypes.alpha.spawn(Team.sharded, a.wp.x, a.wp.y);
        var unit = logicVars.get("@clientUnit", true);
        unit.setconst(pilot);
        ticks(30);
        a.label("返还");
        a.right.enabled = true;
        ticks(20);
        check(!a.right.enabled, "confirmation without request");
        a.left.enabled = a.right.enabled = true;
        ticks(20);
        check(!a.left.enabled && !a.right.enabled && a.cell(0) == 0, "simultaneous switches");
        a.left.enabled = true;
        ticks(24);
        a.stage(1);
        a.label("清空");
        ticks(475);
        a.label("取消");
        check(!a.left.enabled && !a.right.enabled && a.cell(0) == 0, "no timeout");
        a.left.enabled = true;
        ticks(24);
        a.right.enabled = true;
        ticks(250);
        a.stage(2);
        a.label("本区将在");
        a.left.enabled = false;
        ticks(90);
        a.stage(6);
        check(!a.right.enabled && a.cell(0) == 0, "cancelled but still reset");
        a.left.enabled = true;
        ticks(24);
        a.right.enabled = true;
        ticks(275);
        check(a.cell(0) == 0, "reset before five seconds");
        ticks(60);
        check(a.cell(0) == 1 && b.cell(0) == 0 && !a.right.enabled && !a.left.enabled, "single request");
        if (fixture) {
            a.mock(1, 1);
            ticks(20);
            a.stage(3);
            a.mock(1, 2);
        }
        ticks(90);
        a.label("已复位");
        check(a.cell(0) == 1 && a.cell(1) == 2, "normal completion");
        if (fixture) verifyFeedback(a, b);
        unit.setconst(null);
        pilot.remove();
        ticks(30);
        for (var console : consoles) {
            for (int n = 0; n < 3; n++) check(!state.markers.has(console.id()+n), "marker exit");
        }
        System.out.println("PASS two-step reset, timeout, cancel, isolation and local signage for " + consoles.size() + " consoles");
    }

    static void verifyFeedback(Console a, Console b) {
        a.mock(3, 135);
        a.mock(4, 266);
        a.mock(6, 2);
        a.mock(2, 1);
        ticks(20);
        var ghost = (TextureMarker)state.markers.get(a.id()+1);
        check(ghost != null && ghost.texture.value == Blocks.container &&
            ghost.pos.epsilonEquals(135.5f * tilesize, 266.5f * tilesize, .01f), "repair ghost");
        float alpha = ghost.color.a;
        ticks(12);
        check(ghost.color.a < alpha, "ghost not fading");
        ticks(44);
        check(!state.markers.has(a.id()+1) && state.markers.has(a.id()+2), "repair message");
        a.left.enabled = b.left.enabled = true;
        ticks(20);
        a.right.enabled = b.right.enabled = true;
        ticks(330);
        check(a.cell(0) == 2 && b.cell(0) == 1, "overlapping requests");
        a.mock(1, 3);
        b.mock(1, 2);
        ticks(30);
        a.label("占位");
        b.stage(4);
        a.left.enabled = true;
        ticks(24);
        a.right.enabled = true;
        ticks(120);
        a.right.tile.remove();
        ticks(230);
        a.stage(7);
        check(a.cell(0) == 2 && !a.left.enabled, "removed switch must cancel");
        verifyClient(b);
        System.out.println("PASS duplicate-safe serial, simultaneous requests, repair pulse, conflict and missing switch");
    }

    static void receive(Console c, int packet) {
        c.wp.executor.optionalVar("packet").setnum(packet);
        for (int i = 0; i < 24; i++) {
            logicVars.set("@client", 1);
            c.wp.updateTile();
        }
    }

    static void verifyClient(Console c) {
        // Model a replicated tileConfig without changing the host's request sequence.
        double request = c.cell(0);
        var unit = logicVars.get("@clientUnit", true);
        var observer = UnitTypes.alpha.spawn(Team.sharded, c.wp.x, c.wp.y);
        unit.setconst(observer);
        receive(c, 0);
        c.left.enabled = c.right.enabled = true;
        receive(c, 124);
        c.label("4 秒");
        check(c.left.enabled && c.right.enabled, "premature client release");
        receive(c, 260);
        check(!c.left.enabled && !c.right.enabled, "lamp correction on cancellation");
        c.left.enabled = true;
        receive(c, 260);
        check(c.left.enabled, "repeated packet cancelled a newer click");
        c.right.enabled = true;
        receive(c, 340);
        c.label("已复位");
        check(!c.left.enabled && !c.right.enabled && c.cell(0) == request, "client wrote a reset");
        logicVars.set("@client", 0);
        unit.setconst(null);
        observer.remove();
        System.out.println("PASS simulated client countdown, release lamps and deduplication");
    }
}

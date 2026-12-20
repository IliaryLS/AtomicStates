import arc.files.Fi;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild;

import static mindustry.Vars.*;

/** Shared placement checks for the optional labs on the 512 x 384 bay. */
abstract class District {
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    static Building put(int x, int y, String id) {
        return put(x, y, id, 0);
    }

    static Building put(int x, int y, String id, int rotation) {
        var b = content.block(id);
        check(b != null, "Unknown block " + id);
        int low = -(b.size - 1) / 2;
        for (int i = low; i <= b.size / 2; i++) {
            for (int j = low; j <= b.size / 2; j++) {
                var t = world.tile(x + i, y + j);
                check(t != null && t.block() == Blocks.air, "Occupied at " + t + " placing " + id + " " + x + "," + y);
            }
        }
        var t = world.tile(x, y);
        t.setBlock(b, Team.sharded, rotation);
        check(t.block() == b, "Placement rejected " + id);
        return t.build;
    }

    static void plaque(int x, int y, String msg) {
        ((MessageBuild)put(x, y, "message")).message = new StringBuilder(msg);
    }

    static void source(int x, int y, String item) {
        check(content.item(item) != null, "Missing item " + item);
        ((ItemSourceBuild)put(x, y, "item-source")).outputItem = content.item(item);
    }

    static void liquid(int x, int y, String fluid) {
        check(content.liquid(fluid) != null, "Missing fluid " + fluid);
        ((LiquidSourceBuild)put(x, y, "liquid-source")).source = content.liquid(fluid);
    }

    static void power(int x, int y, int... pairs) {
        var p = put(x, y, "power-source");
        for (int k = 0; k < pairs.length; k += 2) {
            var b = world.build(pairs[k], pairs[k + 1]);
            check(b != null && b.power != null, "Invalid power target " + pairs[k] + "," + pairs[k + 1]);
            b.power.links.add(p.pos());
            p.power.links.add(b.pos());
            if (b.power.graph != p.power.graph) p.power.graph.addGraph(b.power.graph);
        }
    }

    static LogicBuild processor(int x, int y, String source, int... pairs) {
        var p = (LogicBuild)put(x, y, "world-processor");
        for (int k = 0; k < pairs.length; k += 2) {
            var b = world.build(pairs[k], pairs[k + 1]);
            check(b != null && p.validLink(b), "Invalid link " + pairs[k] + "," + pairs[k + 1]);
            p.links.add(new LogicLink(b.tileX(), b.tileY(), p.findLinkName(b.block), true));
        }
        p.updateCode(new Fi(source).readString("UTF-8"), false, null);
        check(p.executor.initialized(), "Failed to load " + source);
        for (var ins : p.executor.instructions) check(!(ins instanceof LExecutor.NoopI), "Unrecognized instruction " + source);
        return p;
    }

    static void ticks(int count) {
        for (int i = 0; i < count; i++) {
            double next = state.tick + 1;
            logic.update();
            state.tick = next;
        }
    }
}

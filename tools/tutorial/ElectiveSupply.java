import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;

import static mindustry.Vars.*;

/** Replace the fixed feeds in the electives without starting the player's experiments. */
class ElectiveSupply extends District {
    record Store(int x, int y, String block, String... goods) {}
    static final Store[] stores = {
        new Store(127,187,"container","thorium"),
        new Store(135,237,"container","dp-myriad-alloy"), // existing yard box
        new Store(315,137,"container","phase-fabric"),
        new Store(335,275,"container","dp-einsteinium"),
        new Store(139,120,"container","graphite"),
        new Store(144,129,"vault","metaglass","silicon","titanium")
    };

    private static void replace(int x, int y, String item) {
        var source = world.build(x,y);
        check(source instanceof ItemSourceBuild tap && tap.team == Team.sharded
            && tap.outputItem == content.item(item), "Unexpected elective feed at " + x + "," + y);
        source.tile.remove();
    }

    private static void outlet(int x, int y, String item) {
        ((UnloaderBuild)put(x,y,"unloader")).sortItem = content.item(item);
    }

    static void install() {
        for (var store : stores) {
            if (store.x == 135 && store.y == 237) {
                var box = world.build(store.x,store.y);
                check(box != null && box.block == Blocks.container && box.team == Team.sharded
                    && box.tileX() == store.x && box.tileY() == store.y, "Missing yard box");
            } else {
                put(store.x,store.y,store.block);
            }
        }
        replace(134,237,"dp-myriad-alloy");
        replace(129,188,"thorium");
        outlet(129,188,"thorium");
        replace(315,136,"phase-fabric");
        outlet(315,136,"phase-fabric");
        // The range's single-tile opening runs between two intact walls.
        replace(338,276,"dp-einsteinium");
        outlet(337,276,"dp-einsteinium");
        put(338,276,"titanium-conveyor",0);
        replace(140,122,"graphite");
        outlet(140,122,"graphite");
        for (int i=0; i<3; i++) {
            String item = stores[5].goods[i];
            replace(143+i,127,item);
            outlet(143+i,127,item);
        }
    }

    /** Inline in the host's refill loop. Linked StorageBuilds report the core's
     * combined item capacity, so they are excluded even after an MCV moves. */
    static String supplyCode() {
        var code = new StringBuilder();
        for (var store : stores) {
            var block = content.block(store.block);
            String done = "electDone" + store.x;
            String skip = "jump " + done + " notEqual electValue ";
            float offset = block.size % 2 == 0 ? .5f : 0f;
            code.append("getblock building electBox ").append(store.x).append(" ").append(store.y).append("\n")
                .append("sensor electValue electBox @type\n").append(skip).append("@").append(store.block).append("\n")
                .append("sensor electValue electBox @team\n").append(skip).append("@sharded\n")
                .append("sensor electValue electBox @x\n").append(skip).append(store.x + offset).append("\n")
                .append("sensor electValue electBox @y\n").append(skip).append(store.y + offset).append("\n")
                .append("sensor electValue electBox @itemCapacity\n").append(skip).append(block.itemCapacity).append("\n");
            for (int i=0; i<store.goods.length; i++) {
                String item = "@" + store.goods[i];
                String next = "electNext" + store.x + "_" + i;
                code.append("sensor electStock electBox ").append(item).append("\n")
                    .append("jump ").append(next).append(" greaterThanEq electStock 60\n")
                    .append("setprop ").append(item).append(" electBox 120\n")
                    .append(next).append(":\n");
            }
            code.append(done).append(":\n");
        }
        return code.toString();
    }
}

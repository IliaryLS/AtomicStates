import mindustry.content.Items;
import mindustry.game.Team;
import mindustry.type.Item;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;

import static mindustry.Vars.*;

/** Replace the old station's seven sources before generating its maintenance table. */
class StationSupply extends District {
    static void remove(int x, int y, String expected) {
        var tile = world.tile(x, y);
        check(tile.block().name.equals(expected) && (tile.team() == Team.sharded ||
                expected.equals("colored-wall") && tile.team() == Team.derelict),
            "unexpected supply site " + x + "," + y + " " + tile.block());
        tile.remove();
        if (expected.equals("colored-wall")) tile.extraData = 0; // tint belonged to the removed wall
    }

    static void unload(int x, int y, Item item, boolean enabled) {
        var gate = (UnloaderBuild)put(x, y, "unloader");
        gate.sortItem = item;
        gate.enabled = enabled;
    }

    static void dock(int sign, Item... items) {
        remove(248 + sign * 4, 161, "colored-wall");
        put(248 + sign * 5, 162, "vault");
        for (int i = 0; i < items.length; i++) {
            int x = 248 + sign * 3, y = 161 + i;
            check(world.build(x, y).config() == items[i], "wrong dock item " + x + "," + y);
            remove(x, y, "item-source");
            unload(x, y, items[i], true);
        }
    }

    static void install() {
        dock(-1, Items.graphite, Items.metaglass, Items.copper);
        dock(1, Items.titanium, Items.surgeAlloy, Items.lead);
        remove(248, 170, "item-source");
        put(245, 168, "container");
        unload(247, 168, Items.thorium, false);
        for (int y = 168; y <= 170; y++) put(248, y, "titanium-conveyor", 1);
    }
}

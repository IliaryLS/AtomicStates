import mindustry.content.Blocks;
import mindustry.world.blocks.environment.Floor;

import static mindustry.Vars.*;

/** Painted approaches and remnants on the exposed seabed of 退潮以后. */
final class IslandDetails {
    static void install() {
        District.check(world.width() == 512 && world.height() == 384, "expected the tutorial island");

        // South quay. The tide staffs face each other. The eastern apron has lost
        // two of its enamel bars and the grating at its foot.
        stamp(236, 80, "|+W", "|..", "|.W", "|..", "|WW", "|..", "/+W");
        stamp(257, 80, "W+|", "..|", "x.|", "..|", "WW|", "..x", "x./");
        stamp(226, 94, "_##/", "x==.", "|+x.", ".=+.", "_##/");
        stamp(266, 94, "/##_", ".+=|", ".=#x", ".x=|", "/##_");
        // Sand-filled gaps between the dry hinges and their underwater footings.
        stamp(218, 94, "~.~~", "...~", "....", ".~..", "..~~~");
        stamp(274, 94, "~~", ".~", "..", "..~", "~.~");

        // Blue approach lights repeat at the bridge piers. Neither bypass
        // changes depth and the MCV retains the full width of the deck.
        for (int y : new int[]{102, 114, 126, 138, 150, 159}) stamp(247, y, ".B.", "B.B");
        stamp(254, 153, "##/|||x.#_", "|.._..x.#+", "...x..x..x");
        stamp(236, 149, "~~..~.~~.", "....~...~", "....~.~~~");

        // Outbound branch lights pick up the wall colours of each laboratory.
        stamp(232, 175, ".B", "B.", ".B");
        stamp(263, 175, "R.", ".R", "R.");
        for (int y : new int[]{180, 187}) {
            stamp(397 - y, y + 1, "BB", "B.");
            stamp(98 + y, y + 1, "RR", ".R");
        }

        // Old service turnout below the quench room. Vegetation has reclaimed
        // the west end. The amber centreline continues to the north door.
        stamp(243, 213, ".x|", "_=+", "x=+", ".#|");
        stamp(251, 214, "...|##|.", "..|/xx#_", "|#/_..+|", "+==...x.", "x=/_.x+|", "..|#x.._", "....##..");
        for (int y : new int[]{190, 202, 211, 220}) stamp(247, y, ".A.", "A.A");
    }

    // Coordinates are the north-west corner. Dots leave the original tile intact.
    private static void stamp(int x, int y, String... rows) {
        for (int row = 0; row < rows.length; row++) {
            for (int col = 0; col < rows[row].length(); col++) {
                char mark = rows[row].charAt(col);
                if (mark == '.') continue;
                int tint = switch (mark) {
                    case 'W' -> 0xc9d9dfff;
                    case 'B' -> 0x8abcd1ff;
                    case 'R' -> 0xdf9eaaff;
                    case 'A' -> 0xdca659ff;
                    default -> 0;
                };
                String id = switch (mark) {
                    case '|' -> "metal-tiles-2";
                    case '#' -> "metal-tiles-1";
                    case '_' -> "metal-tiles-10";
                    case '+' -> "metal-floor-2";
                    case '=' -> "metal-floor";
                    case 'x' -> "metal-floor-damaged";
                    case '/' -> "metal-floor-5";
                    case '~' -> "darksand-water";
                    case 'W', 'B', 'R', 'A' -> "colored-floor";
                    default -> throw new IllegalArgumentException("Unknown detail " + mark);
                };
                var t = world.tile(x + col, y - row);
                var from = t.floor();
                var to = (Floor)content.block(id);
                District.check(t.block() == Blocks.air && t.overlay() == Blocks.air, "occupied detail " + t);
                if (from == to && t.extraData == tint) continue;
                // Only use bare, resource-neutral rock and deck. Sand, basalt
                // and grass on this shore have different extraction yields.
                boolean compatible = switch (from.name) {
                    case "sand-water" -> mark == '~';
                    case "beryllic-stone", "arkyic-stone", "stone", "dacite",
                         "metal-floor", "metal-floor-2", "metal-floor-3",
                         "metal-floor-5", "metal-floor-damaged" -> mark != '~';
                    default -> false;
                };
                District.check(compatible && t.extraData == 0, "incompatible floor " + t);
                t.setFloor(to);
                t.extraData = tint;
            }
        }
    }
}

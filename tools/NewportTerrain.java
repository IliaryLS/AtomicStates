import mindustry.world.Block;
import mindustry.world.Tile;

import static java.lang.Math.*;
import static mindustry.Vars.world;
import static mindustry.content.Blocks.*;

/**
 * 448 x 448 archipelago recreating World of Warships' "Defense of Naval Station Newport":
 * - Southeast sheltered naval base & repair harbor behind twin breakwaters
 * - Three wide naval approach channels (North, West, South) separated by tactical island chains
 * - Three forward radar-outpost islands overlooking each sector
 * - Rich mainland & island mineral deposits for full naval shipyard production
 */
final class NewportTerrain {
    static final int SIZE = 448;
    // Key geographic anchors shared with NewportOperation & newport-wp.mlog
    static final int CORE_X = 392, CORE_Y = 58;
    static final int REPAIR_X = 344, REPAIR_Y = 92, REPAIR_R = 26;
    static final int PERIM_R = 148;
    static final int[][] RADARS = {{276, 294}, {148, 214}, {192, 92}};
    static final int[][] SPAWNS = {{210, 428}, {22, 232}, {116, 26}};

    // Island lobes: {cx, cy, rx, ry, shear}
    private static final double[][] islands = {
        // === Southeast Mainland (Naval Station Newport) ===
        {438, 12, 74, 62, -.15}, {440, 82, 54, 68, .12}, {382, 16, 62, 44, -.25},
        {426, 152, 34, 42, .22}, {336, 12, 42, 28, .20},

        // === Eastern Coastline Cliff Chain (shields NE reinforcement lane) ===
        {444, 248, 22, 46, -.12}, {446, 355, 24, 52, .18}, {388, 392, 36, 26, -.35},
        {346, 336, 24, 18, .40}, {360, 260, 18, 14, -.45},

        // === North Radar Island (276, 294) & North-Central Screening Archipelago ===
        {276, 294, 22, 18, .25}, {252, 304, 15, 11, -.35},
        {314, 378, 22, 16, -.30}, {288, 412, 18, 14, .45},
        {154, 388, 24, 18, .35}, {122, 358, 22, 15, -.40},
        {178, 332, 17, 12, .50},

        // === Northwest Outer Barrier Islands (separates North & West channels) ===
        {58, 404, 36, 30, .25}, {26, 346, 30, 32, -.20}, {96, 306, 20, 14, .45},

        // === West Radar Island (148, 214) & Central Cover Islands ===
        {148, 214, 21, 17, -.25}, {124, 198, 14, 10, .35},
        {214, 218, 16, 12, .55}, {238, 192, 14, 10, -.45},
        {162, 152, 16, 11, .30},

        // === Southwest Reef Chain (separates West & South channels) ===
        {24, 152, 28, 34, .22}, {66, 126, 22, 16, -.35}, {36, 62, 34, 36, .18},
        {102, 86, 16, 11, .50},

        // === South Radar Island (192, 92) & Southern Flanking Shoals ===
        {192, 92, 20, 16, .20}, {176, 72, 13, 10, -.30},
        {242, 24, 28, 22, .30}, {286, 16, 24, 18, -.25}
    };

    private static double random(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0x7fffffff) / 2147483648.0;
    }

    private static double wave(double x, double y, double scale, int seed) {
        x /= scale;
        y /= scale;
        int a = (int)floor(x), b = (int)floor(y);
        double u = x - a, v = y - b;
        u *= u * (3 - 2 * u);
        v *= v * (3 - 2 * v);
        return (1 - v) * ((1 - u) * random(a, b, seed) + u * random(a + 1, b, seed))
             + v * ((1 - u) * random(a, b + 1, seed) + u * random(a + 1, b + 1, seed)) - .5;
    }

    private static double segDist(double px, double py, double ax, double ay, double bx, double by) {
        double dx = bx - ax, dy = by - ay;
        double t = max(0, min(1, ((px - ax) * dx + (py - ay) * dy) / (dx * dx + dy * dy)));
        return hypot(px - (ax + t * dx), py - (ay + t * dy));
    }

    /** Guaranteed open deep-water fairways so large Apex/Frontier hulls never ground or wedge. */
    static boolean fairway(int x, int y) {
        // Harbor basin & repair bay (stays strictly inside open water clear of x>=374 quay & piers)
        if (hypot(x - REPAIR_X, y - REPAIR_Y) <= 24) return true;
        // Main NW harbor entrance mouth (between North Fort 342,152 and West Fort 292,86)
        if (segDist(x, y, 344, 92, 316, 126) <= 16) return true;
        if (segDist(x, y, 316, 126, 288, 152) <= 18) return true;
        // Secondary SW harbor mouth (between West Breakwater y>=72 and South Supply Pier y<=51)
        if (segDist(x, y, 344, 92, 316, 62) <= 9) return true;
        if (segDist(x, y, 316, 62, 266, 52) <= 9) return true;
        // North Channel: (210, 428) -> (216, 336) -> (288, 224) -> (288, 152)
        if (segDist(x, y, 210, 428, 216, 336) <= 22) return true;
        if (segDist(x, y, 216, 336, 288, 224) <= 15) return true;
        if (segDist(x, y, 288, 224, 288, 152) <= 20) return true;
        // West Channel: (22, 232) -> (98, 248) -> (184, 262) -> (288, 152)
        if (segDist(x, y, 22, 232, 98, 248) <= 24) return true;
        if (segDist(x, y, 98, 248, 184, 262) <= 20) return true;
        if (segDist(x, y, 184, 262, 288, 152) <= 20) return true;
        // Alternate central-west corridor south of West Radar Island
        if (segDist(x, y, 98, 248, 92, 176) <= 18) return true;
        if (segDist(x, y, 92, 176, 206, 138) <= 18) return true;
        if (segDist(x, y, 206, 138, 288, 152) <= 18) return true;
        // South Channel: (116, 26) -> (156, 46) -> (234, 68) -> (266, 56)
        if (segDist(x, y, 116, 26, 156, 46) <= 20) return true;
        if (segDist(x, y, 156, 46, 234, 68) <= 18) return true;
        if (segDist(x, y, 234, 68, 266, 56) <= 15) return true;
        // Northeast Allied Reinforcement Lane: (406, 296) -> (382, 210) -> (318, 182) -> (288, 152)
        if (segDist(x, y, 406, 296, 382, 210) <= 18) return true;
        if (segDist(x, y, 382, 210, 318, 182) <= 18) return true;
        if (segDist(x, y, 318, 182, 288, 152) <= 16) return true;
        // Spawn pockets
        for (var sp : SPAWNS) {
            if (hypot(x - sp[0], y - sp[1]) <= 22) return true;
        }
        return false;
    }

    private static void coast(Tile t) {
        int x = t.x, y = t.y;
        double u = x + 11 * wave(x, y, 18, 51) + 5 * wave(x, y, 7, 32);
        double v = y + 10 * wave(x, y, 16, 63) + 4 * wave(x, y, 6, 49);
        double h = -100;
        for (var island : islands) {
            double dx = (u - island[0] - (v - island[1]) * island[4]) / island[2];
            double dy = (v - island[1]) / island[3];
            h = max(h, (1 - sqrt(dx * dx + dy * dy)) * min(island[2], island[3]));
        }
        h += 2.6 * wave(x, y, 3.2, 17) + 1.1 * wave(x, y, 1.6, 4);
        double ridge = wave(x, y, 12, 37) + .55 * wave(x, y, 5, 19);
        double grove = wave(x, y, 8.5, 87);
        double grain = random(x, y, 11);

        Block base, cover = air;
        if (h < 0 || fairway(x, y)) {
            double bar = wave(x, y, 26, 7) * 8 + wave(x, y, 10, 22) * 3;
            base = h < -10 + bar ? deepwater : h < -3 + ridge * 3 ? water
                 : ridge < -.1 ? darksandWater : sandWater;
        } else if (h < 2.3 + ridge * 2) {
            base = ridge < -.12 ? darksand : sand;
            if (grain < .045) cover = base == sand ? sandBoulder : shaleBoulder;
        } else if (ridge > .23 || (h > 10 && grove < -.1)) {
            base = ridge > .39 ? dacite : stone;
            if (h > 4.5 && (ridge > .27 || grove < -.15)) cover = base == dacite ? daciteWall : stoneWall;
            else if (grain < .15) cover = boulder;
        } else {
            base = grove < -.24 ? dirt : grove > .16 ? moss : grass;
            if (grove > .07 && grain < .13) cover = pine;
            else if (grain < .08 + max(0, grove) * .32) cover = shrubs;
            else if (grain > .965) cover = boulder;
        }
        t.setFloor(base.asFloor());
        if (cover != air) t.setBlock(cover);
    }

    private static void deck(int x, int y, Block floor) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return;
        var t = world.tile(x, y);
        if (t.block() != air) t.setAir();
        t.setFloor(floor.asFloor());
        t.extraData = 0;
    }

    private static void paint(int x, int y, int rgba) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return;
        deck(x, y, coloredFloor);
        world.tile(x, y).extraData = rgba;
    }

    private static void pad(int cx, int cy, int rx, int ry, Block inner, Block trim) {
        for (int x = cx - rx; x <= cx + rx; x++) {
            for (int y = cy - ry; y <= cy + ry; y++) {
                boolean edge = x == cx - rx || x == cx + rx || y == cy - ry || y == cy + ry;
                deck(x, y, edge ? trim : inner);
            }
        }
    }

    private static final int GOLD = 0xffce65ff, WHITE = 0xe6edf0ff, EMERALD = 0x56f0a4ff;

    private static void newportBase() {
        // Main concrete naval station apron around Core (392, 58) & shipyard quay
        for (int x = 374; x <= 436; x++) {
            for (int y = 26; y <= 116; y++) {
                if (x < 386 && y > 88 && (386 - x) + (y - 88) > 20) continue;
                if (x > 426 && y > 106) continue;
                Block f = metalFloor2;
                if (x == 374 || x == 384 || x == 408 || x == 436 || y == 26 || y == 86 || y == 116) f = metalTiles7;
                if (abs(x - CORE_X) <= 10 && abs(y - CORE_Y) <= 10) f = darkPanel3;
                if (abs(x - CORE_X) <= 4 && abs(y - CORE_Y) <= 4) f = metalFloor;
                deck(x, y, f);
                if (x == 375 && y >= 50 && y <= 106 && y % 6 < 4) paint(x, y, GOLD);
            }
        }
        // Clear water slipway directly west of the shipyard quay for launching Risso -> Wake -> Apex -> Frontier
        for (int x = 362; x <= 373; x++) {
            for (int y = 52; y <= 110; y++) {
                var t = world.tile(x, y);
                t.setAir();
                t.setFloor((x <= 366 ? deepwater : water).asFloor());
            }
        }
        // North Supply Pier (370, 118)
        pad(370, 122, 10, 9, darkPanel2, metalTiles7);
        for (int x = 362; x <= 378; x++) if (x % 3 != 0) paint(x, 114, GOLD);
        // South Supply Pier (322, 42)
        pad(322, 42, 11, 9, darkPanel2, metalTiles7);
        for (int y = 34; y <= 50; y++) if (y % 3 != 0) paint(332, y, GOLD);
        // Causeway connecting South Supply Pier to mainland
        for (int x = 333; x <= 374; x++) {
            for (int y = 38; y <= 46; y++) {
                deck(x, y, (y == 38 || y == 46) ? metalTiles7 : darkPanel3);
                if (y == 42 && x % 4 < 2) paint(x, y, WHITE);
            }
        }

        // Twin Harbor Breakwaters (North Fort at 342, 152 and West Fort at 292, 86)
        // North breakwater jetty extending west from NE mainland
        for (int x = 332; x <= 406; x++) {
            for (int y = 148; y <= 156; y++) {
                deck(x, y, (y == 148 || y == 156 || x == 332) ? metalTiles7 : darkPanel3);
                if (y == 152 && x % 5 < 3) paint(x, y, GOLD);
            }
        }
        pad(342, 152, 9, 8, darkPanel2, metalTiles7);

        // West breakwater seawall island protecting the repair basin
        for (int x = 286; x <= 298; x++) {
            for (int y = 71; y <= 105; y++) {
                deck(x, y, (x == 286 || x == 298 || y == 71 || y == 105) ? metalTiles7 : darkPanel3);
                if (x == 292 && y % 5 < 3) paint(x, y, GOLD);
            }
        }
        pad(292, 86, 8, 10, darkPanel2, metalTiles7);
        // Emerald pier beacon on west quay pointing toward the repair ring
        for (int y = 89; y <= 95; y++) paint(374, y, EMERALD);

        // Forward Radar Outpost Concrete Pads (North, West, South)
        for (var r : RADARS) {
            pad(r[0], r[1], 9, 7, darkPanel2, metalTiles7);
            paint(r[0] - 8, r[1] - 6, GOLD);
            paint(r[0] + 8, r[1] - 6, GOLD);
            paint(r[0] - 8, r[1] + 6, GOLD);
            paint(r[0] + 8, r[1] + 6, GOLD);
        }
    }

    private static void orePatch(int cx, int cy, int r, Block ore, int seed) {
        for (int x = cx - r; x <= cx + r; x++) {
            for (int y = cy - r; y <= cy + r; y++) {
                if (x < 2 || y < 2 || x >= SIZE - 2 || y >= SIZE - 2) continue;
                var t = world.tile(x, y);
                if (t.floor().isLiquid || t.block() != air || !t.floor().placeableOn) continue;
                double d = hypot(x - cx, y - cy) / r + wave(x, y, 3.0, seed) * 0.65;
                if (d < 0.85) t.setOverlay(ore);
            }
        }
    }

    private static void ores() {
        // Rich SE Newport Mainland deposits (copper, lead, coal, titanium, thorium, scrap, sand)
        orePatch(418, 42, 7, oreCopper, 101);
        orePatch(424, 68, 7, oreLead, 102);
        orePatch(402, 22, 6, oreCoal, 103);
        orePatch(428, 96, 6, oreTitanium, 104);
        orePatch(416, 134, 6, oreThorium, 105);
        orePatch(354, 18, 6, oreCopper, 106);
        orePatch(366, 20, 6, oreLead, 107);
        orePatch(386, 14, 5, oreTitanium, 108);
        orePatch(422, 162, 5, oreThorium, 109);
        orePatch(340, 20, 5, oreScrap, 110);
        // Secondary island deposits for mid-game expansion
        orePatch(282, 286, 5, oreTitanium, 201);
        orePatch(154, 206, 5, oreThorium, 202);
        orePatch(198, 86, 5, oreCoal, 203);
        orePatch(246, 26, 6, oreTitanium, 204);
        orePatch(350, 336, 6, oreThorium, 205);
    }

    static void build() {
        if (world.width() != SIZE || world.height() != SIZE)
            throw new IllegalArgumentException("Expected " + SIZE + " x " + SIZE);
        for (Tile t : world.tiles) coast(t);
        newportBase();
        ores();
        // Verify all key channels and spawn entries are unobstructed open water
        for (Tile t : world.tiles) {
            if (fairway(t.x, t.y) && (!t.floor().isLiquid || t.block() != air))
                throw new IllegalStateException("Obstructed fairway at " + t);
        }
        // Verify Core & Radar pads are solid buildable land
        if (world.tile(CORE_X, CORE_Y).floor().isLiquid)
            throw new IllegalStateException("Core pad flooded");
        for (var r : RADARS) {
            if (world.tile(r[0], r[1]).floor().isLiquid)
                throw new IllegalStateException("Radar pad flooded at " + r[0] + "," + r[1]);
        }
    }
}

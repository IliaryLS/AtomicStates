import mindustry.world.Block;
import mindustry.world.Tile;

import static java.lang.Math.*;
import static mindustry.Vars.world;
import static mindustry.content.Blocks.*;

/** The five berths and three sea lanes of the fleet exercise. Call after
 * world.resize(384,272).fill() and before placing buildings or units. */
final class TideBayTerrain {
    // Island lobes: centre, radii, shear. Overlapping lobes form headlands.
    private static final double[][] islands = {
        // Western shoreline and the sheltered harbour.
        {-4,238,48,80,.38}, {42,258,36,23,.65}, {39,210,17,12,-.4},
        {0,154,40,69,-.26}, {29,136,25,48,.08}, {22,88,27,34,.32},
        {49,64,16,11,.85}, {3,26,36,54,-.35}, {44,5,32,22,.32},
        // Northern slalom. Leave two mouths into the submarine lagoon.
        {88,222,17,12,-.75}, {97,213,10,10,.2}, {122,265,18,23,-.7},
        {158,222,24,13,.55}, {173,231,10,9,.65}, {134,206,9,7,.75},
        {183,273,31,15,.45}, {213,262,18,9,-.35},
        {201,220,8,11,.5}, {228,199,15,6,-.35}, {243,204,7,7,.7},
        {260,238,9,18,.27}, {277,255,18,13,.6}, {294,205,15,9,-.5},
        // Southern reefs have longer sight lines and gentler bends.
        {92,22,23,14,.5}, {114,30,9,7,.4}, {132,68,17,7,-.7},
        {172,11,26,15,-.35}, {184,60,9,7,.75}, {216,-5,22,15,.33},
        {273,65,16,7,.3}, {296,25,15,13,-.7}, {310,10,28,14,-.5},
        // Staggered eastern cliffs frame the gunnery range.
        {352,279,52,37,-.3}, {375,223,34,34,.4}, {334,215,11,20,-.5},
        {326,161,13,17,.25}, {337,145,10,10,-.5}, {387,156,25,53,.35},
        {363,111,21,23,.45}, {324,83,12,9,.6}, {391,46,46,42,-.63},
        {347,13,25,24,-.3}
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
        double u = x-a, v = y-b;
        u *= u*(3-2*u);
        v *= v*(3-2*v);
        return (1-v)*((1-u)*random(a,b,seed)+u*random(a+1,b,seed))
             + v*((1-u)*random(a,b+1,seed)+u*random(a+1,b+1,seed)) - .5;
    }

    private static boolean channel(int x, int y) {
        return x >= 65 && x <= 120 && y >= 99 && y <= 173
            || x >= 118 && x <= 300 && y >= 84 && y <= 188
            || hypot(x-230,y-227) <= 14 || hypot(x-230,y-45) <= 20;
    }

    private static void coast(Tile t) {
        int x = t.x, y = t.y;
        double u = x + 11*wave(x,y,16,51) + 5*wave(x,y,7,32);
        double v = y + 10*wave(x,y,14,63) + 4*wave(x,y,6,49);
        double h = -100;
        for (var island : islands) {
            double dx = (u-island[0] - (v-island[1])*island[4])/island[2];
            double dy = (v-island[1])/island[3];
            h = max(h,(1-sqrt(dx*dx+dy*dy))*min(island[2],island[3]));
        }
        h += 2.6*wave(x,y,3,17) + 1.1*wave(x,y,1.6,4);
        double ridge = wave(x,y,11,37) + .55*wave(x,y,5,19);
        double grove = wave(x,y,8,87);
        double grain = random(x,y,11);
        Block base, cover = air;
        if (h < 0 || channel(x,y)) {
            // The wings of the main channel are shallow. No walls or props in water.
            double bar = wave(x,y,24,7)*8 + wave(x,y,9,22)*3;
            base = h < -10+bar ? deepwater : h < -3+ridge*3 ? water
                : ridge < -.1 ? darksandWater : sandWater;
        } else if (h < 2.4 + ridge*2) {
            base = ridge < -.12 ? darksand : sand;
            if (grain < .055) cover = base == sand ? sandBoulder : shaleBoulder;
        } else if (ridge > .22 || (h > 9 && grove < -.1)) {
            base = ridge > .38 ? dacite : stone;
            if (h > 4 && (ridge > .26 || grove < -.14)) cover = base == dacite ? daciteWall : stoneWall;
            else if (grain < .17) cover = boulder;
        } else {
            base = grove < -.24 ? dirt : grove > .16 ? moss : grass;
            if (grove > .06 && grain < .14) cover = pine;
            else if (grain < .09 + max(0,grove)*.35) cover = shrubs;
            else if (grain > .96) cover = boulder;
        }
        t.setFloor(base.asFloor());
        if (cover != air) t.setBlock(cover);
    }

    private static void deck(int x, int y, Block floor) {
        var t = world.tile(x,y);
        if (t.block() != air) t.setAir();
        t.setFloor(floor.asFloor());
        t.extraData = 0;
    }

    private static void paint(int x, int y, int rgba) {
        deck(x,y,coloredFloor);
        world.tile(x,y).extraData = rgba;
    }

    private static final int gold = 0xffce65ff, white = 0xe6edf0ff;
    private static final String[] numbers = {
        "010110010010111", "111001111100111", "111001111001111",
        "101101111001001", "111100111001111"
    };

    private static void harbour() {
        // Stone-backed deck, central lane and two paved service aprons.
        for (int x = 26; x <= 62; x++) {
            for (int y = 94; y <= 178; y++) {
                if (x < 38 && abs(y-136) > 40 - (38-x)) continue;
                Block f = x < 31 ? metalFloor4 : x < 39 ? darkPanel2 : metalFloor2;
                if (x == 30 || x == 38 || x == 46 || x == 56 || x == 62) f = metalTiles7;
                if (abs(x-52)+abs(y-136) <= 8) f = darkPanel3;
                if (abs(x-52) <= 3 && abs(y-136) <= 3) f = metalFloor;
                deck(x,y,f);
                if (x == 42 && y%7 < 4) paint(x,y,white);
                if (x == 61 && y%14 != 3) paint(x,y,gold);
            }
        }
        for (int i = 0; i < numbers.length; i++) {
            int y = 164 - 14*i;
            for (int dx = 0; dx < 3; dx++) {
                for (int dy = 0; dy < 5; dy++) {
                    if (numbers[i].charAt(dy*3+dx) == '1') paint(57+dx,y+2-dy,white);
                }
            }
            for (int dy = -2; dy <= 2; dy++) paint(61-abs(dy), y+6+dy, gold);
            for (int dy = -3; dy <= 3; dy++) deck(62,y+dy,darkPanel3);
        }
        // Twin angular sea walls with illuminated tips. Keep the exit wide.
        for (int side : new int[]{-1,1}) {
            for (int x = 46; x <= 88; x++) {
                int y = 136 + side*(40 + min(5,max(0,x-60)) - max(0,x-84));
                for (int d = -2; d <= 2; d++) {
                    int row = y + side*d;
                    deck(x,row,abs(d) == 2 ? metalTiles7 : darkPanel3);
                    if (d == 0 && (x%5 < 3 || x >= 84)) paint(x,row,gold);
                    if (d == 2 && x%4 < 2) world.tile(x,row).setBlock(metalWall1);
                    if (x == 88 && abs(d) < 2) paint(x,row,white);
                }
            }
        }
    }

    static void build() {
        if (world.width() != 384 || world.height() != 272) throw new IllegalArgumentException("Expected 384 x 272");
        for (Tile t : world.tiles) coast(t);
        harbour();
        for (Tile t : world.tiles) {
            if (channel(t.x,t.y) && (!t.floor().isLiquid || t.block() != air))
                throw new IllegalStateException("Obstructed fairway " + t);
            if (t.x >= 50 && t.x <= 62 && t.y >= 105 && t.y <= 167 &&
                (!t.floor().placeableOn || t.floor().isLiquid || t.block() != air))
                throw new IllegalStateException("Obstructed dock " + t);
        }
    }
}

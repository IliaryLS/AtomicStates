import mindustry.game.Team;
import mindustry.world.Block;

import static java.lang.Math.*;
import static mindustry.Vars.world;
import static mindustry.content.Blocks.*;

/** Three open objectives between two mirrored archipelagos. Coordinates are in tiles. */
final class TideStraitTerrain {
    static final int WIDTH = 384, HEIGHT = 288;
    static final int CORE = 14, SPAWN = 40, CENTER = 192, RADIUS = 20;
    static final int[] ZONES = {52, 144, 236};
    static final int SHIELD_RADIUS = 14;
    record Ridge(int x, int y) {
        int powerX() { return x < CENTER ? x-2 : x+2; }
    }
    static final Ridge[] SHIELDS = {
        new Ridge(158,95), new Ridge(mirror(158),95),
        new Ridge(147,182), new Ridge(mirror(147),182)
    };

    // Western half only. Overlapping, tilted ridges give the islands sheltered inner lagoons.
    // Each row is x, y, half-width, half-height, eastward slope.
    static final double[][] ridges = {
        {14,14,11,11,0}, {1,85,9,23,-.28}, {-3,191,16,29,.18},
        {7,266,16,32,.22}, {27,280,21,16,.45}, {49,291,23,14,.1},
        // Southern passage: a long firing lane along A and a second channel behind the sandbar.
        {72,7,25,14,.5}, {87,23,13,12,.55}, {114,9,7,6,-.28},
        {142,33,13,7,.65}, {158,39,6,4,.4}, {188,0,18,11,0},
        {91,86,13,17,-.4}, {76,98,12,11,-.5}, {105,71,6,6,.3},
        // Staggered middle capes screen the central objective from long straight torpedo runs.
        {151,94,22,13,-.5}, {134,107,10,8,-.5}, {169,89,6,8,-.16},
        {99,151,16,22,.25}, {115,141,12,11,-.42}, {83,166,7,6,.2},
        {146,183,16,15,-.38}, {132,198,14,15,-.42}, {156,170,6,6,.3},
        // Northern approach: two flanking routes and a narrow, central pair of rock spires.
        {190,193,7,10,0}, {177,200,4,4,.23},
        {74,218,13,18,.36}, {89,228,9,10,.7}, {77,242,5,5,.35},
        {132,262,8,6,.45}, {153,281,28,15,-.65}, {114,285,15,10,.5}
    };

    static int mirror(int x) {
        return WIDTH - 1 - x;
    }

    static double grain(int x, int y, int seed) {
        int h = x * 0x1f123bb5 + y * 0x54cb1169 + seed * 0x7ed55d16;
        h = (h ^ h >>> 16) * 0x45d9f3b;
        h = (h ^ h >>> 16) * 0x45d9f3b;
        return ((h ^ h >>> 16) & 0x7fffffff) / 2147483648.0;
    }

    static double noise(double x, double y, double scale, int seed) {
        x /= scale;
        y /= scale;
        int a = (int)floor(x), b = (int)floor(y);
        double u = x - a, v = y - b;
        u *= u * (3 - 2*u);
        v *= v * (3 - 2*v);
        return (1-v) * ((1-u)*grain(a,b,seed) + u*grain(a+1,b,seed))
             + v * ((1-u)*grain(a,b+1,seed) + u*grain(a+1,b+1,seed)) - .5;
    }

    static boolean spawnLane(int x, int y) {
        return abs(x - SPAWN) <= 15 && y >= 43 && y <= 245;
    }

    static boolean captureZone(int x, int y) {
        for (int cy : ZONES) if (hypot(x - CENTER, y - cy) <= RADIUS) return true;
        return false;
    }

    static void coast(int x, int y) {
        double u = x + 10*noise(x,y,21,8) + 4*noise(x,y,6,18);
        double v = y + 9*noise(x,y,19,9) + 5*noise(x,y,7,19);
        double h = -100;
        for (var r : ridges) {
            double dx = (u-r[0]-(v-r[1])*r[4])/r[2], dy = (v-r[1])/r[3];
            h = max(h, (1-sqrt(dx*dx+dy*dy))*min(r[2],r[3]));
        }
        h += 2.6*noise(x,y,3.2,1) + 1.2*noise(x,y,1.7,2);
        // Smoothly sweep the shelves away from the two staging lanes and the three circles.
        double berth = hypot(x - SPAWN, max(0, abs(y - 144) - 90));
        h = min(h, berth - 34);
        for (int cy : ZONES) h = min(h, hypot(CENTER-1-x,y-cy) - 28);
        double bar = 8*noise(x,y,25,3) + 3*noise(x,y,9,4);
        double ridge = noise(x,y,12,5) + .45*noise(x,y,5,6);
        double fern = noise(x,y,8,7), scatter = grain(x,y,12);
        Block ground, decor = air;
        if (spawnLane(x,y) || h < -12 + bar) {
            ground = deepwater;
        } else if (h < -4 + 3*ridge) {
            ground = water;
        } else if (h < 0) {
            ground = ridge < -.16 ? darksandWater : sandWater;
        } else if (h < 2.1 + ridge*1.5) {
            ground = ridge < -.20 ? darksand : sand;
            if (scatter < .04) decor = ground == sand ? sandBoulder : shaleBoulder;
        } else if ((h > 6 && ridge < .05) || ridge < -.21) {
            ground = ridge < -.08 ? stone : dacite;
            if ((h > 5 || ridge < -.28) && scatter > .19) decor = ground == stone ? stoneWall : daciteWall;
            else if (scatter < .14) decor = boulder;
        } else {
            ground = fern < -.26 ? dirt : fern < .18 ? grass : moss;
            if (scatter < .12 && fern > -.05) decor = pine;
            else if (scatter > .86) decor = shrubs;
        }
        for (int px : new int[]{x, mirror(x)}) {
            var t = world.tile(px,y);
            t.setFloor(ground.asFloor());
            if (decor != air) t.setBlock(decor);
        }
    }

    static void base(int x, Team team) {
        // An octagonal non-buildable rock rim surrounds the lobby core on each corner island.
        for (int i = -7; i <= 7; i++) for (int j = -7; j <= 7; j++) {
            if (abs(i)+abs(j) > 10) continue;
            var t = world.tile(x+i,CORE+j);
            t.setAir();
            int d = max(abs(i), abs(j));
            boolean rim = d == 7 || abs(i) + abs(j) == 10;
            t.setFloor((rim ? dacite : d == 4 ? metalFloor : darkPanel3).asFloor());
            if (rim) t.setBlock(daciteWall);
        }
        world.tile(x,CORE).setBlock(coreNucleus, team);
    }

    static void build() {
        for (int x = 0; x < WIDTH / 2; x++) for (int y = 0; y < HEIGHT; y++) coast(x,y);
        base(CORE, Team.sharded);
        base(mirror(CORE), Team.crux);
        for (var ridge : SHIELDS) {
            for (int dx=-2; dx<=2; dx++) for (int dy=-1; dy<=1; dy++) {
                var tile = world.tile(ridge.x+dx,ridge.y+dy);
                if (tile.floor().isLiquid) throw new AssertionError("Off-ridge shield pad");
                tile.setAir();
                tile.setFloor((abs(dx)==2 ? dacite : darkPanel3).asFloor());
            }
            world.tile(ridge.x,ridge.y).setBlock(forceProjector,Team.derelict);
            world.tile(ridge.powerX(),ridge.y).setBlock(powerSource,Team.derelict);
        }
    }
}

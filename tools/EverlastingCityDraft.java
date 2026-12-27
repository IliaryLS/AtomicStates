import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.PixmapIO;
import arc.graphics.g2d.Draw;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.struct.IntQueue;
import arc.struct.Seq;
import arc.util.ScreenUtils;
import arc.util.Time;
import arc.util.noise.Simplex;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.StatusEffects;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Rules;
import mindustry.game.SpawnGroup;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.io.JsonIO;
import mindustry.io.MapIO;
import mindustry.logic.LExecutor;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;

import java.util.*;

import static mindustry.Vars.*;

/**
 * Generates the initial vanilla-safe 448x448 terrain draft of 《恒存城》 (Issue #122),
 * verifies round-trip loading, connectivity, and zero-DP compliance, and captures
 * bird's-eye overview + ruin close-up screenshots via the real Mindustry v160.8 client.
 */
public class EverlastingCityDraft extends ClientLauncher {
    static final int W = 448;
    static final int H = 448;
    static final int SEED = 1220448;

    // Color palette matching 《退潮以后》 (colored-floor & colored-wall)
    static final int TINT_WHITE = 0xc9d9dfff; // 潮尺 / 泊位
    static final int TINT_BLUE  = 0x8abcd1ff; // 航道 / 物流 / 算子
    static final int TINT_PINK  = 0xdf9eaaff; // 热力 / 核能区
    static final int TINT_AMBER = 0xdca659ff; // 能源主轴 / 登岛指引

    static Fi outDir;
    static Fi mapOut;
    static boolean renderPreview;
    static boolean verifyOnly;

    // Key landmarks (asymmetric organic placement around 448x448)
    static final int CX = 224, CY = 224;       // Central Concourse / MCV Berth
    static final int PIER_X = 224, PIER_Y = 92; // South Breakwater MCV Landing Pier
    static final int NW_X = 112, NW_Y = 330;    // NW Old Thermal Station (深炉残站)
    static final int SW_X = 102, SW_Y = 136;    // SW Submerged Drydock (向光旧坞)
    static final int NE_X = 338, NE_Y = 334;    // NE Silent Warp Gate (天穹环台)
    static final int E_X  = 358, E_Y  = 214;    // E Operator Relay Station (万机旧廊)
    static final int SE_X = 332, SE_Y = 110;    // SE Broken-Bridge Bastion (守望礁垒)

    static final int[][] SPAWNS = {
        {223, 398}, // North reef headland, clear of the high-tide channel
        {56,  372}, // NW outer shoal (ground/air)
        {392, 376}, // NE outer shoal (ground/air)
        {50,  232}, // West shoal reef (ground/air)
        {396, 152}  // SE outer shoal (ground/air)
    };

    // Moving the north spawn must not also move the island or its tidal channel.
    static final int[][] REEF_CENTERS = {
        {220, 398}, SPAWNS[1], SPAWNS[2], SPAWNS[3], SPAWNS[4]
    };

    // 3 Dedicated Offshore Deep-Water Naval Spawns (overlay only on deep-water, matching Weathered Channels)
    static final int[][] SEA_SPAWNS = {
        {224, 424}, // North deep ocean channel (naval/air)
        {26,  224}, // West deep ocean channel (naval/air)
        {422, 224}  // East deep ocean channel (naval/air)
    };

    // 4 Low-Tide Rich Mineral Sandbars (exposed at LOW_TIDE, flooded at HIGH_TIDE)
    static final int[][] SANDBARS = {
        {150, 212, 13, 10}, // West tidal sandbar (titanium + scrap)
        {170, 304, 12, 10}, // NW cove sandbar (thorium)
        {306, 250, 13, 10}, // East lagoon sandbar (titanium + coal)
        {286, 152, 12, 10}  // SE shoal sandbar (thorium + scrap)
    };

    static final int WP_X = 4, WP_Y = 5;
    static final int CELL_Y = 4;

    record View(String name, int x, int y, float zoom, boolean squareCrop) {}
    final View[] views = {
        new View("overview",    CX, CY, 0.251f, true),
        new View("main-core",   CX, CY, 1.75f, false),
        new View("south-pier",  PIER_X, 114, 1.90f, false),
        new View("nw-thermal",  NW_X, NW_Y, 1.85f, false),
        new View("sw-drydock",  SW_X, SW_Y, 1.80f, false),
        new View("ne-warpgate", NE_X, NE_Y, 1.85f, false),
        new View("e-relay",     E_X, E_Y, 1.85f, false),
        new View("se-bastion",  SE_X, SE_Y, 1.85f, false),
        new View("tide-low-sandbar", 160, 294, 1.65f, false)
    };
    final View[] highTideViews = {
        new View("tide-high-overview", CX, CY, 0.251f, true),
        new View("tide-high-sandbar",  160, 294, 1.65f, false)
    };

    int frame = 0;
    int shot = 0;
    int shotStart = 0;
    boolean inHighTideCapture = false;
    int verifyStage = 0;
    MemoryBuild verifyCtrl = null;
    int[] dockIds;
    float verifyDarkAlpha = 0f;
    int totalTidalTiles = 0;
    int sampleFordX = -1, sampleFordY = -1;
    int sampleBarX = -1, sampleBarY = -1;

    boolean[][] keepClear = new boolean[W][H];
    boolean[][] archMask  = new boolean[W][H];
    byte[][] tideKind     = new byte[W][H]; // 0=none, 1=channel/ford(sand-water<->deep), 2=sandbar(sand-floor<->shallow)
    float[][] elev        = new float[W][H];
    int[][] biomeId       = new int[W][H];

    public static void main(String[] args) {
        mapOut = new Fi(args[0]);
        outDir = new Fi(args[1]);
        renderPreview = args.length > 2 && (args[2].equals("--preview") || args[2].equals("--verify-dp"));
        verifyOnly = args.length > 2 && args[2].equals("--verify-dp");
        outDir.mkdirs();
        if (mapOut.parent() != null) mapOut.parent().mkdirs();
        System.setProperty("mindustry.data.dir", outDir.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.width = 1440;
        cfg.height = 900;
        cfg.disableAudio = !verifyOnly;
        cfg.initialVisible = cfg.vSyncEnabled = false;
        new SdlApplication(new EverlastingCityDraft(), cfg);
    }

    static Floor fl(String id) {
        Block b = content.block(id);
        if (!(b instanceof Floor f)) throw new AssertionError("Missing floor: " + id);
        return f;
    }

    static Block blk(String id) {
        Block b = content.block(id);
        if (b == null) throw new AssertionError("Missing block: " + id);
        return b;
    }

    static double memGet(MemoryBuild c, int idx) {
        var addr = new mindustry.logic.LVar("a"); addr.numval = idx;
        var out = new mindustry.logic.LVar("o");
        c.read(addr, out);
        return out.numval;
    }

    static void memSet(MemoryBuild c, int idx, double val) {
        var addr = new mindustry.logic.LVar("a"); addr.numval = idx;
        var in = new mindustry.logic.LVar("v"); in.numval = val;
        c.write(addr, in);
    }

    static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    double fbm(double x, double y, int octaves, double scale, int seedOffset) {
        return Simplex.noise2d(SEED + seedOffset, octaves, 0.52, 1.0 / scale, x, y);
    }

    float radialBlob(float x, float y, float cx, float cy, float rx, float ry, float rotRad) {
        float dx = x - cx, dy = y - cy;
        float c = (float)Math.cos(rotRad), s = (float)Math.sin(rotRad);
        float lx = dx * c - dy * s;
        float ly = dx * s + dy * c;
        float d = (float)Math.sqrt((lx * lx) / (rx * rx) + (ly * ly) / (ry * ry));
        return Math.max(0f, 1.0f - d);
    }

    float segDist(float px, float py, float ax, float ay, float bx, float by) {
        float vx = bx - ax, vy = by - ay;
        float wx = px - ax, wy = py - ay;
        float len2 = vx * vx + vy * vy;
        float t = len2 < 1e-6f ? 0f : Mathf.clamp((wx * vx + wy * vy) / len2, 0f, 1f);
        float dx = px - (ax + t * vx);
        float dy = py - (ay + t * vy);
        return (float)Math.sqrt(dx * dx + dy * dy);
    }

    void markClearRect(int x0, int y0, int x1, int y1) {
        for (int x = Math.max(0, x0); x <= Math.min(W - 1, x1); x++) {
            for (int y = Math.max(0, y0); y <= Math.min(H - 1, y1); y++) {
                keepClear[x][y] = true;
            }
        }
    }

    void markClearCircle(int cx, int cy, int r) {
        int r2 = r * r;
        for (int x = Math.max(0, cx - r); x <= Math.min(W - 1, cx + r); x++) {
            for (int y = Math.max(0, cy - r); y <= Math.min(H - 1, cy + r); y++) {
                int dx = x - cx, dy = y - cy;
                if (dx * dx + dy * dy <= r2) keepClear[x][y] = true;
            }
        }
    }

    void setArchFloor(int x, int y, Floor floor, int tint) {
        if (x < 0 || y < 0 || x >= W || y >= H) return;
        Tile t = world.tile(x, y);
        t.setFloor(floor);
        t.setBlock(Blocks.air);
        t.setOverlay(Blocks.air);
        t.extraData = tint;
        archMask[x][y] = true;
    }

    void placeDerelict(int x, int y, String blockId, int rot) {
        Block b = blk(blockId);
        int low = -(b.size - 1) / 2;
        int high = b.size / 2;
        for (int dx = low; dx <= high; dx++) {
            for (int dy = low; dy <= high; dy++) {
                Tile t = world.tile(x + dx, y + dy);
                if (t == null || t.floor().isLiquid || t.block() != Blocks.air) return;
            }
        }
        world.tile(x, y).setBlock(b, Team.derelict, rot);
        markClearRect(x + low - 2, y + low - 2, x + high + 2, y + high + 2);
    }

    void buildTerrain() {
        // 1. Domain-warped elevation field + biome assignment
        for (int x = 0; x < W; x++) {
            for (int y = 0; y < H; y++) {
                int edge = Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y));
                float edgeMask = Mathf.clamp((edge - 26f) / 30f, 0f, 1f);

                float wx = x + (float)(fbm(x, y, 4, 54.0, 11) - 0.5) * 38f;
                float wy = y + (float)(fbm(x, y, 4, 54.0, 29) - 0.5) * 38f;

                // Generous, richly sculpted Central Main Island (4-12 player industrial heartland)
                float hMain = Math.max(
                    radialBlob(wx, wy, CX, CY + 6, 102, 92, 0.12f),
                    Math.max(
                        radialBlob(wx, wy, CX - 52, CY + 24, 62, 54, -0.28f) * 0.94f,
                        Math.max(
                            radialBlob(wx, wy, CX + 54, CY + 22, 60, 50, 0.32f) * 0.92f,
                            Math.max(
                                radialBlob(wx, wy, CX - 36, CY - 34, 48, 38, -0.2f) * 0.86f,
                                radialBlob(wx, wy, CX + 38, CY - 32, 48, 36, 0.25f) * 0.86f
                            )
                        )
                    )
                );

                // Sculpted southern bay framing the MCV causeway (like 《退潮以后》)
                float southBay = radialBlob(x, y, CX, 134, 60, 38, 0f);
                hMain -= southBay * 0.46f;

                // South Breakwater Landing Islet (224, 92)
                float hPier = radialBlob(wx, wy, PIER_X, PIER_Y, 28, 22, 0f) * 0.88f;

                // 5 Outer Ruin Islands with distinct geological massing
                float hNW = Math.max(
                    radialBlob(wx, wy, NW_X, NW_Y, 58, 50, -0.35f),
                    radialBlob(wx, wy, NW_X - 20, NW_Y - 14, 38, 32, 0.2f) * 0.88f
                ) * 0.96f;

                float hSW = Math.max(
                    radialBlob(wx, wy, SW_X, SW_Y, 54, 48, 0.25f),
                    radialBlob(wx, wy, SW_X + 24, SW_Y + 20, 34, 28, -0.2f) * 0.85f
                ) * 0.94f;

                float hNE = Math.max(
                    radialBlob(wx, wy, NE_X, NE_Y, 56, 48, 0.38f),
                    radialBlob(wx, wy, NE_X + 18, NE_Y - 16, 36, 28, -0.15f) * 0.86f
                ) * 0.95f;

                float hE = Math.max(
                    radialBlob(wx, wy, E_X, E_Y, 48, 54, -0.16f),
                    radialBlob(wx, wy, E_X - 14, E_Y + 26, 32, 26, 0.3f) * 0.84f
                ) * 0.93f;

                float hSE = Math.max(
                    radialBlob(wx, wy, SE_X, SE_Y, 50, 42, -0.30f),
                    radialBlob(wx, wy, SE_X + 20, SE_Y + 14, 32, 24, 0.2f) * 0.84f
                ) * 0.94f;

                // Outer enemy spawn reefs/atolls + stepping-stone reef islets (organic, not thin noodles!)
                float hSpawns = 0f;
                for (int[] sp : REEF_CENTERS) {
                    hSpawns = Math.max(hSpawns, radialBlob(wx, wy, sp[0], sp[1], 30, 26, 0.2f) * 0.84f);
                }
                // Stepping-stone tidal islets between spawns and outer ruins
                float hIslets = 0f;
                int[][] islets = {
                    {222, 348, 28, 22}, // North reef bar
                    {84,  352, 24, 20}, // NW outer reef
                    {368, 356, 24, 20}, // NE outer reef
                    {66,  278, 24, 22}, // W-NW skerry
                    {68,  184, 24, 22}, // W-SW skerry
                    {374, 178, 24, 22}, // E-SE skerry
                    {364, 130, 24, 20}, // SE outer skerry
                    {156, 86,  22, 16}, // South-west offshore reef
                    {290, 76,  20, 15}  // South-east offshore reef
                };
                for (int[] is : islets) {
                    hIslets = Math.max(hIslets, radialBlob(wx, wy, is[0], is[1], is[2], is[3], 0.1f) * 0.68f);
                }

                // Broad tidal shoals connecting outer spawns -> stepping-stone islets -> ruin islands
                float hFord = 0f;
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, REEF_CENTERS[0][0], REEF_CENTERS[0][1], CX, CY + 80) / 22f) * 0.43f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[1][0], SPAWNS[1][1], NW_X - 16, NW_Y + 14) / 20f) * 0.44f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[2][0], SPAWNS[2][1], NE_X + 16, NE_Y + 14) / 20f) * 0.44f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[3][0], SPAWNS[3][1], SW_X - 10, SW_Y + 26) / 20f) * 0.42f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[3][0], SPAWNS[3][1], NW_X - 22, NW_Y - 26) / 20f) * 0.42f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[4][0], SPAWNS[4][1], SE_X + 18, SE_Y + 14) / 20f) * 0.44f);
                hFord = Math.max(hFord, Math.max(0f, 1f - segDist(wx, wy, SPAWNS[4][0], SPAWNS[4][1], E_X + 14, E_Y - 22) / 20f) * 0.43f);

                float detailNoise = (float)fbm(x, y, 5, 28.0, 73);
                float microNoise  = (float)fbm(x, y, 3, 11.0, 109);
                float reefNoise   = (float)fbm(x, y, 4, 34.0, 151);

                float maxIsland = Math.max(hMain, Math.max(hPier, Math.max(hNW, Math.max(hSW, Math.max(hNE, Math.max(hE, Math.max(hSE, Math.max(hSpawns, Math.max(hIslets, hFord)))))))));
                float h = (maxIsland + (detailNoise - 0.5f) * 0.24f + (microNoise - 0.5f) * 0.08f) * edgeMask;

                // Scattered tiny offshore shale/sand reefs
                if (edgeMask > 0.65f && maxIsland < 0.14f && reefNoise > 0.77f) {
                    h = Math.max(h, (reefNoise - 0.71f) * 1.45f);
                }

                elev[x][y] = h - 0.19f;

                int b = 0;
                float best = hMain + 0.05f;
                if (hNW > best) { best = hNW; b = 1; }
                if (hSW > best) { best = hSW; b = 2; }
                if (hNE > best) { best = hNE; b = 3; }
                if (hE  > best) { best = hE;  b = 4; }
                if (hSE > best) { b = 5; }
                biomeId[x][y] = b;
            }
        }

        // 2. Paint natural seabed, intertidal zone, beaches, rock strata, and vegetation
        Floor fDeep = fl("deep-water"), fWater = fl("shallow-water"), fSandW = fl("sand-water"), fDarkW = fl("darksand-water");
        Floor fSand = fl("sand-floor"), fDarkS = fl("darksand"), fShale = fl("shale");
        Floor fStone = fl("stone"), fCrater = fl("crater-stone"), fDacite = fl("dacite");
        Floor fBasalt = fl("basalt"), fBeryl = fl("beryllic-stone"), fArky = fl("arkyic-stone");
        Floor fCarbon = fl("carbon-stone"), fFerric = fl("ferric-stone"), fFerricC = fl("ferric-craters");
        Floor fRhyo = fl("rough-rhyolite"), fHot = fl("hotrock"), fMagma = fl("magmarock"), fGrass = fl("grass");

        for (int x = 0; x < W; x++) {
            for (int y = 0; y < H; y++) {
                float h = elev[x][y];
                int b = biomeId[x][y];
                double n1 = fbm(x, y, 3, 22.0, 201);
                double n2 = fbm(x, y, 3, 14.0, 241);
                double nVeg = fbm(x, y, 4, 26.0, 281);

                Floor floor;
                if (h < 0.00f) {
                    floor = fDeep;
                } else if (h < 0.10f) {
                    floor = fWater;
                } else if (h < 0.18f) {
                    floor = (b == 2 || b == 4 || n1 < 0.42) ? fDarkW : fSandW;
                } else if (h < 0.25f) {
                    if (b == 1) floor = n1 < 0.45 ? fBasalt : fDarkS;
                    else if (b == 5) floor = n1 < 0.55 ? fShale : fDarkS;
                    else if (b == 3) floor = n1 < 0.4 ? fShale : fSand;
                    else floor = n1 < 0.34 ? fDarkS : fSand;
                } else {
                    switch (b) {
                        case 1 -> {
                            if (h > 0.46f && n2 > 0.68) floor = fMagma;
                            else if (h > 0.36f && n2 > 0.56) floor = fHot;
                            else if (n1 > 0.62) floor = fFerric;
                            else if (n1 > 0.50) floor = fFerricC;
                            else if (n1 < 0.28) floor = fRhyo;
                            else floor = fBasalt;
                        }
                        case 2 -> {
                            if (nVeg > 0.68 && h > 0.30f) floor = fGrass;
                            else if (n1 < 0.38) floor = fShale;
                            else if (n1 < 0.66) floor = fStone;
                            else floor = fDacite;
                        }
                        case 3 -> {
                            if (n1 < 0.36) floor = fArky;
                            else if (n1 < 0.68) floor = fBeryl;
                            else if (nVeg > 0.66) floor = fGrass;
                            else floor = fStone;
                        }
                        case 4 -> {
                            if (nVeg > 0.50 && h > 0.27f) floor = fGrass;
                            else if (n1 < 0.42) floor = fBeryl;
                            else if (n1 < 0.72) floor = fStone;
                            else floor = fDacite;
                        }
                        case 5 -> {
                            if (n1 < 0.35) floor = fCarbon;
                            else if (n1 < 0.65) floor = fDacite;
                            else floor = fShale;
                        }
                        default -> {
                            boolean westThermal = (x < CX - 40 && y > CY - 10 && y < CY + 50);
                            if (westThermal && n2 > 0.64) floor = fHot;
                            else if (westThermal && n1 < 0.45) floor = fBasalt;
                            else if (nVeg > 0.56 && h > 0.29f && h < 0.53f) floor = fGrass;
                            else if (n1 < 0.26) floor = fArky;
                            else if (n1 < 0.48) floor = fBeryl;
                            else if (n1 < 0.72) floor = fStone;
                            else if (n1 < 0.85) floor = fDacite;
                            else floor = fCrater;
                        }
                    }
                }
                Tile t = world.tile(x, y);
                t.setFloor(floor);
                t.setBlock(Blocks.air);
                t.setOverlay(Blocks.air);
                t.extraData = 0;
            }
        }

        // 3. Reserve clear corridors & build zones
        markClearCircle(CX, CY, 28);
        markClearRect(PIER_X - 7, PIER_Y - 5, PIER_X + 7, CY);
        for (int[] sp : SPAWNS) markClearCircle(sp[0], sp[1], 10);

        // 4. Stamp Architectural Ruins
        buildCentralConcourse();
        buildSouthBreakwater();
        buildNWThermalStation();
        buildSWDrydock();
        buildNEWarpGate();
        buildEOperatorRelay();
        buildSEBastion();
        buildCauseways();

        // 5. Place Natural Coastal Cliffs, Outcrops & Vegetation
        placeNaturalCliffsAndProps();

        // 6. Apply Asymmetric Decay & Tidal Intrusion along Ruin Margins
        applyRuinDecay();

        // 7. Place Natural Geology-Driven Ores & Oil Pools
        placeGeologicalResources();

        // 8. Place Derelict Vanilla Facilities, Interior Micro-Details, Offshore Ruins & Gameplay Markers
        enrichInteriorDecks();
        placeDerelictFacilities();
        placeGameplayMarkers();

        // 9. Build Low-Tide Mineral Sandbars, Tide Buoys, Offshore Drowned Ruins & Tide World Processor
        buildTidalSandbarsAndZones();
        placeOffshoreRuinsAndBuoys();
        installTideController();
    }

    // --- Architectural Helpers ---

    void buildCentralConcourse() {
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10");
        Floor mf = fl("metal-floor"), mf2 = fl("metal-floor-2"), mf3 = fl("metal-floor-3"), mf5 = fl("metal-floor-5");
        Floor cf = fl("colored-floor");
        Block mw1 = blk("metal-wall-1"), mw2 = blk("metal-wall-2"), mw3 = blk("metal-wall-3"), dm = blk("dark-metal"), cw = blk("colored-wall");

        for (int dx = -24; dx <= 24; dx++) {
            for (int dy = -24; dy <= 24; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                int oct = Math.max(Math.max(ax, ay), (ax + ay) * 7 / 10);
                if (oct > 23) continue;
                int x = CX + dx, y = CY + dy;
                Floor f;
                if (oct >= 21) f = m10;
                else if (ax <= 5 || ay <= 5) f = m2;
                else if (oct <= 11) f = mf3;
                else if ((ax + ay) % 2 == 0) f = mf;
                else f = mf2;
                setArchFloor(x, y, f, 0);
            }
        }

        for (int dx = -23; dx <= 23; dx++) {
            for (int dy = -23; dy <= 23; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                int oct = Math.max(Math.max(ax, ay), (ax + ay) * 7 / 10);
                if (oct != 22 && oct != 23) continue;
                if (ax <= 6 || ay <= 6) continue;
                if (Math.abs(ax - ay) <= 3 && ax >= 14) continue;
                int x = CX + dx, y = CY + dy;
                Block w = (oct == 23) ? mw3 : ((ax + ay) % 3 == 0 ? dm : mw1);
                world.tile(x, y).setBlock(w);
                archMask[x][y] = true;
            }
        }

        // Inner corner light ticks framing the 11x11 MCV Berth + 3x3 core-zone pad
        int[][] berthCorners = {{-7,-7},{-7,7},{7,-7},{7,7}};
        for (int[] c : berthCorners) {
            setArchFloor(CX + c[0], CY + c[1], cf, TINT_WHITE);
            setArchFloor(CX + c[0] - Integer.signum(c[0]), CY + c[1], cf, TINT_WHITE);
            setArchFloor(CX + c[0], CY + c[1] - Integer.signum(c[1]), cf, TINT_WHITE);
        }
        Floor cz = fl("core-zone");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                setArchFloor(CX + dx, CY + dy, cz, 0);
            }
        }
        for (int d : new int[]{-3, 3}) {
            setArchFloor(CX + d, CY, cf, TINT_AMBER);
            setArchFloor(CX, CY + d, cf, TINT_AMBER);
        }

        // Directional color beacons at the 4 cardinal gateways
        for (int s : new int[]{-6, 6}) {
            setArchFloor(CX + s, CY - 21, cf, TINT_AMBER);
            setArchFloor(CX + s, CY + 21, cf, TINT_WHITE);
            setArchFloor(CX - 21, CY + s, cf, TINT_PINK);
            setArchFloor(CX + 21, CY + s, cf, TINT_BLUE);
        }
        world.tile(CX - 7, CY - 22).setBlock(cw); world.tile(CX - 7, CY - 22).extraData = TINT_AMBER;
        world.tile(CX + 7, CY - 22).setBlock(cw); world.tile(CX + 7, CY - 22).extraData = TINT_AMBER;
        world.tile(CX - 7, CY + 22).setBlock(cw); world.tile(CX - 7, CY + 22).extraData = TINT_WHITE;
        world.tile(CX + 7, CY + 22).setBlock(cw); world.tile(CX + 7, CY + 22).extraData = TINT_WHITE;
        world.tile(CX - 22, CY - 7).setBlock(cw); world.tile(CX - 22, CY - 7).extraData = TINT_PINK;
        world.tile(CX - 22, CY + 7).setBlock(cw); world.tile(CX - 22, CY + 7).extraData = TINT_PINK;
        world.tile(CX + 22, CY - 7).setBlock(cw); world.tile(CX + 22, CY - 7).extraData = TINT_BLUE;
        world.tile(CX + 22, CY + 7).setBlock(cw); world.tile(CX + 22, CY + 7).extraData = TINT_BLUE;

        // Chamfered, framed industrial service aprons N/W/E connected by crisp walkways
        stampChamferedApron(CX, CY + 42, 13, 8, mf3, m10, mw1, TINT_WHITE);
        stampChamferedApron(CX - 44, CY, 10, 11, mf2, m10, mw1, TINT_PINK);
        stampChamferedApron(CX + 44, CY, 10, 11, mf2, m10, mw1, TINT_BLUE);

        // Short orthogonal walkways joining Central Concourse to N/W/E aprons
        buildOrthogonalSpan(CX, CY + 23, CX, CY + 34, 3, -1f, -1f, TINT_WHITE);
        buildOrthogonalSpan(CX - 23, CY, CX - 34, CY, 3, -1f, -1f, TINT_PINK);
        buildOrthogonalSpan(CX + 23, CY, CX + 34, CY, 3, -1f, -1f, TINT_BLUE);
    }

    void stampChamferedApron(int cx, int cy, int hw, int hh, Floor inner, Floor border, Block wall, int tint) {
        Floor cf = fl("colored-floor");
        for (int dx = -hw; dx <= hw; dx++) {
            for (int dy = -hh; dy <= hh; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                if (ax + ay > hw + hh - 3) continue; // Chamfered corners
                boolean rim = (ax == hw || ay == hh || ax + ay == hw + hh - 3);
                setArchFloor(cx + dx, cy + dy, rim ? border : inner, 0);
                // Partial architectural low curbs on corners only
                if (rim && ax >= hw - 3 && ay >= hh - 3 && (ax + ay) % 2 == 0) {
                    world.tile(cx + dx, cy + dy).setBlock(wall);
                }
            }
        }
        setArchFloor(cx, cy, cf, tint);
        markClearRect(cx - hw + 2, cy - hh + 2, cx + hw - 2, cy + hh - 2);
    }

    void stampPad(int cx, int cy, int hw, int hh, Floor inner, Floor border) {
        for (int dx = -hw; dx <= hw; dx++) {
            for (int dy = -hh; dy <= hh; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                if (ax + ay > hw + hh - 2) continue;
                boolean edge = ax == hw || ay == hh || ax + ay == hw + hh - 2;
                setArchFloor(cx + dx, cy + dy, edge ? border : inner, 0);
            }
        }
        markClearRect(cx - hw + 2, cy - hh + 2, cx + hw - 2, cy + hh - 2);
    }

    void buildSouthBreakwater() {
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10");
        Floor mf = fl("metal-floor"), mf3 = fl("metal-floor-3"), cf = fl("colored-floor");
        Block mw2 = blk("metal-wall-2"), mw3 = blk("metal-wall-3"), dm = blk("dark-metal");

        for (int dx = -14; dx <= 14; dx++) {
            for (int dy = -8; dy <= 9; dy++) {
                int x = PIER_X + dx, y = PIER_Y + dy;
                boolean rim = Math.abs(dx) == 14 || dy == -8 || dy == 9;
                setArchFloor(x, y, rim ? m10 : (Math.abs(dx) <= 4 ? m2 : mf3), 0);
            }
        }
        for (int dx = -28; dx <= -15; dx++) {
            for (int dy = -6; dy <= -3; dy++) {
                if (dx < -22 && Math.abs(dy + 4) > 1) continue;
                setArchFloor(PIER_X + dx, PIER_Y + dy, m1, 0);
            }
            if (dx > -25 && dx % 3 != 0) world.tile(PIER_X + dx, PIER_Y - 6).setBlock(mw3);
        }
        for (int dx = 15; dx <= 26; dx++) {
            for (int dy = -6; dy <= -3; dy++) {
                if (dx > 21 && dy == -3) continue;
                setArchFloor(PIER_X + dx, PIER_Y + dy, m1, 0);
            }
            if (dx < 23 && dx % 4 != 0) world.tile(PIER_X + dx, PIER_Y - 6).setBlock(mw3);
        }
        for (int sx : new int[]{-14, 14}) {
            for (int dy = -8; dy <= 8; dy++) {
                if (Math.abs(dy) <= 3) continue;
                world.tile(PIER_X + sx, PIER_Y + dy).setBlock(Math.abs(dy) == 8 ? dm : mw2);
            }
        }
        // Twin Tide-Staffs (冷白潮尺)
        for (int dy : new int[]{-4, -2, 0, 2, 4}) {
            setArchFloor(PIER_X - 11, PIER_Y + dy, cf, TINT_WHITE);
            if (dy != 2) setArchFloor(PIER_X + 11, PIER_Y + dy, cf, TINT_WHITE);
        }

        // Grand Amber Causeway north to Central Concourse
        for (int y = PIER_Y + 9; y <= CY - 22; y++) {
            for (int dx = -5; dx <= 5; dx++) {
                Floor f = (Math.abs(dx) == 5) ? m10 : (Math.abs(dx) <= 2 ? m2 : mf);
                setArchFloor(PIER_X + dx, y, f, 0);
            }
            if (y >= 108 && y <= 180 && (y - 108) % 14 == 0) {
                for (int s : new int[]{-6, 6}) {
                    setArchFloor(PIER_X + s, y, m1, 0);
                    setArchFloor(PIER_X + s, y + 1, m1, 0);
                    world.tile(PIER_X + s, y).setBlock(mw2);
                }
                setArchFloor(PIER_X, y + 1, cf, TINT_AMBER);
                setArchFloor(PIER_X - 1, y, cf, TINT_AMBER);
                setArchFloor(PIER_X + 1, y, cf, TINT_AMBER);
            }
        }
    }

    /** Crisp orthogonal (H/V) or exact 45-degree causeway span with optional collapsed ford gap. */
    void buildOrthogonalSpan(int x0, int y0, int x1, int y1, int halfW, float breakStart, float breakEnd, int beaconTint) {
        Floor m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10"), mf = fl("metal-floor"), dmg = fl("metal-floor-damaged");
        Floor sandW = fl("sand-water"), cf = fl("colored-floor");
        Block mw2 = blk("metal-wall-2");

        int dxTotal = x1 - x0, dyTotal = y1 - y0;
        int steps = Math.max(Math.abs(dxTotal), Math.abs(dyTotal));
        if (steps == 0) return;
        int sx = Integer.signum(dxTotal), sy = Integer.signum(dyTotal);
        boolean diag = (sx != 0 && sy != 0);

        for (int i = 0; i <= steps; i++) {
            float t = i / (float)steps;
            int cx = x0 + Math.round(dxTotal * t);
            int cy = y0 + Math.round(dyTotal * t);
            boolean inBreak = breakStart >= 0 && t > breakStart && t < breakEnd;
            boolean nearBreak = breakStart >= 0 && !inBreak && (Math.abs(t - breakStart) < 0.08f || Math.abs(t - breakEnd) < 0.08f);

            for (int w = -halfW; w <= halfW; w++) {
                int tx = diag ? (cx - sy * w) : (sx == 0 ? cx + w : cx);
                int ty = diag ? (cy + sx * w) : (sy == 0 ? cy + w : cy);
                // For 45-deg diagonals, fill the 1-tile seam so there are zero checkerboard holes
                for (int seam = 0; seam <= (diag ? 1 : 0); seam++) {
                    int px = tx + (seam == 1 ? sx : 0);
                    int py = ty;
                    if (px < 2 || py < 2 || px >= W - 2 || py >= H - 2) continue;
                    markClearRect(px - 1, py - 1, px + 1, py + 1);
                    if (inBreak) {
                        Tile tile = world.tile(px, py);
                        if (tile.floor() == fl("deep-water") || tile.floor() == fl("shallow-water")) {
                            tile.setFloor(sandW);
                        }
                        tile.setBlock(Blocks.air);
                        if (tile.floor() == sandW) {
                            tideKind[px][py] = 1; // Tidal channel ford (sand-water <-> deep-water)
                            if (sampleFordX < 0) { sampleFordX = px; sampleFordY = py; }
                        }
                        if (Math.abs(w) == halfW && i % 10 == 0 && seam == 0) {
                            setArchFloor(px, py, dmg, 0);
                            tideKind[px][py] = 0;
                        }
                    } else {
                        Floor f;
                        if (nearBreak && ((px * 31 + py * 17) & 3) == 0) f = dmg;
                        else if (Math.abs(w) == halfW) f = m10;
                        else if (Math.abs(w) <= 1) f = m2;
                        else f = mf;
                        setArchFloor(px, py, f, 0);
                    }
                }
            }
            if (!inBreak && !nearBreak && i > 6 && i < steps - 6 && i % 14 == 0) {
                setArchFloor(cx, cy, cf, beaconTint);
                int px = diag ? (cx - sy * (halfW + 1)) : (sx == 0 ? cx + halfW + 1 : cx);
                int py = diag ? (cy + sx * (halfW + 1)) : (sy == 0 ? cy + halfW + 1 : cy);
                if (px > 2 && py > 2 && px < W - 2 && py < H - 2 && !keepClear[px][py]) {
                    world.tile(px, py).setBlock(mw2);
                }
            }
        }
    }

    /** Connects two points cleanly with an orthogonal + exact 45-degree elbow causeway. */
    void buildSteppedCauseway(int x0, int y0, int x1, int y1, int halfW, float breakStart, float breakEnd, int beaconTint) {
        int dx = x1 - x0, dy = y1 - y0;
        int diagLen = Math.min(Math.abs(dx), Math.abs(dy));
        int mx = x0 + Integer.signum(dx) * diagLen;
        int my = y0 + Integer.signum(dy) * diagLen;
        if (diagLen > 0) {
            buildOrthogonalSpan(x0, y0, mx, my, halfW, breakStart, breakEnd, beaconTint);
        }
        if (mx != x1 || my != y1) {
            // Intact landing stub into the ruin island
            buildOrthogonalSpan(mx, my, x1, y1, halfW, -1f, -1f, beaconTint);
        }
    }

    void buildCauseways() {
        // Clean orthogonal + exact 45-deg causeways connecting right into every ruin entrance!
        buildSteppedCauseway(CX - 16, CY + 16, NW_X + 12, NW_Y - 12, 3, 0.44f, 0.62f, TINT_PINK);
        buildSteppedCauseway(CX - 17, CY - 17, SW_X + 15, SW_Y + 11, 3, 0.48f, 0.68f, TINT_BLUE);
        buildSteppedCauseway(CX + 16, CY + 16, NE_X - 12, NE_Y - 12, 3, 0.38f, 0.56f, TINT_WHITE);
        buildSteppedCauseway(CX + 54, CY,      E_X  - 12, E_Y,       3, 0.42f, 0.60f, TINT_BLUE);
        buildSteppedCauseway(CX + 16, CY - 16, SE_X - 11, SE_Y + 11, 3, 0.42f, 0.64f, TINT_AMBER);
    }

    void buildNWThermalStation() {
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10");
        Floor mf = fl("metal-floor"), mf4 = fl("metal-floor-4"), cf = fl("colored-floor");
        Block mw1 = blk("metal-wall-1"), mw3 = blk("metal-wall-3"), cw = blk("colored-wall");

        for (int dx = -16; dx <= 16; dx++) {
            for (int dy = -16; dy <= 16; dy++) {
                int d2 = dx * dx + dy * dy;
                if (d2 > 16 * 16) continue;
                int x = NW_X + dx, y = NW_Y + dy;
                Floor f = (d2 > 13 * 13) ? m10 : (Math.abs(dx) <= 2 || Math.abs(dy) <= 2 ? m2 : mf4);
                setArchFloor(x, y, f, 0);
                if (d2 >= 14 * 14 && d2 <= 16 * 16 && !(dx > 4 && dy < -4) && !(dx < -5 && dy > 5) && Math.abs(dx) > 3 && Math.abs(dy) > 3) {
                    world.tile(x, y).setBlock((dx + dy) % 2 == 0 ? mw3 : mw1);
                }
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                if (dx * dx + dy * dy <= 10) {
                    setArchFloor(NW_X + dx, NW_Y + dy, (dx * dx + dy * dy <= 3) ? fl("magmarock") : fl("hotrock"), 0);
                }
            }
        }
        for (int d : new int[]{-10, 10}) {
            setArchFloor(NW_X + d, NW_Y, cf, TINT_PINK);
            setArchFloor(NW_X, NW_Y + d, cf, TINT_PINK);
        }
        world.tile(NW_X + 10, NW_Y - 11).setBlock(cw); world.tile(NW_X + 10, NW_Y - 11).extraData = TINT_PINK;
        world.tile(NW_X + 11, NW_Y - 10).setBlock(cw); world.tile(NW_X + 11, NW_Y - 10).extraData = TINT_PINK;
        stampPad(NW_X - 24, NW_Y - 6, 8, 7, mf, m10);
        // Authentic 3x3 basalt steam vents on the volcanic ridge
        placeSteamVent(NW_X + 18, NW_Y + 18);
        placeSteamVent(NW_X - 18, NW_Y + 20);
        markClearCircle(NW_X, NW_Y, 12);
        markClearRect(NW_X - 24, NW_Y - 8, NW_X - 15, NW_Y - 4);
    }

    void placeSteamVent(int cx, int cy) {
        Floor vent = fl("basalt-vent");
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                Tile t = world.tile(cx + dx, cy + dy);
                if (t != null && !t.floor().isLiquid) {
                    t.setFloor(vent);
                    t.setBlock(Blocks.air);
                    t.setOverlay(Blocks.air);
                    keepClear[cx + dx][cy + dy] = true;
                }
            }
        }
    }

    void buildSWDrydock() {
        Floor m1 = fl("metal-tiles-1"), m10 = fl("metal-tiles-10");
        Floor mf = fl("metal-floor"), mf3 = fl("metal-floor-3"), cf = fl("colored-floor");
        Floor deep = fl("deep-water"), shallow = fl("shallow-water"), darkW = fl("darksand-water");
        Block mw1 = blk("metal-wall-1"), mw2 = blk("metal-wall-2"), dm = blk("dark-metal"), cw = blk("colored-wall");

        for (int dx = -18; dx <= 18; dx++) {
            for (int dy = -18; dy <= 16; dy++) {
                int x = SW_X + dx, y = SW_Y + dy;
                boolean inBasin = (dx >= -8 && dx <= 8 && dy <= 4);
                if (inBasin) {
                    Floor water = (dy < -10) ? deep : (dy < -2 ? shallow : darkW);
                    setArchFloor(x, y, water, 0);
                    markClearRect(x, y, x, y);
                } else if (dy >= -14) {
                    boolean rim = Math.abs(dx) == 18 || dy == 16 || dy == -14 || Math.abs(dx) == 9;
                    setArchFloor(x, y, rim ? m10 : (dy >= 8 ? mf3 : mf), 0);
                }
            }
        }
        for (int y = SW_Y - 40; y <= SW_Y - 14; y++) {
            for (int dx = -8; dx <= 8; dx++) {
                Tile t = world.tile(SW_X + dx, y);
                if (t != null) {
                    t.setFloor(Math.abs(dx) <= 6 ? deep : shallow);
                    t.setBlock(Blocks.air);
                    keepClear[SW_X + dx][y] = true;
                }
            }
        }
        for (int y = SW_Y - 26; y <= SW_Y - 14; y++) {
            for (int sx : new int[]{-10, -9, 9, 10}) {
                if (sx > 0 && y < SW_Y - 21) continue;
                setArchFloor(SW_X + sx, y, m1, 0);
            }
            if (y % 4 == 0) {
                world.tile(SW_X - 10, y).setBlock(mw2);
                if (y >= SW_Y - 20) world.tile(SW_X + 10, y).setBlock(mw2);
            }
        }
        for (int dx = -16; dx <= 16; dx++) {
            if (Math.abs(dx) <= 4) continue;
            world.tile(SW_X + dx, SW_Y + 16).setBlock(Math.abs(dx) % 5 == 0 ? dm : mw1);
        }
        for (int dy : new int[]{-10, -4, 2, 8}) {
            setArchFloor(SW_X - 11, SW_Y + dy, cf, TINT_BLUE);
            setArchFloor(SW_X + 11, SW_Y + dy, cf, TINT_BLUE);
        }
        world.tile(SW_X - 10, SW_Y + 15).setBlock(cw); world.tile(SW_X - 10, SW_Y + 15).extraData = TINT_BLUE;
        world.tile(SW_X + 10, SW_Y + 15).setBlock(cw); world.tile(SW_X + 10, SW_Y + 15).extraData = TINT_BLUE;
        markClearRect(SW_X - 15, SW_Y + 6, SW_X + 15, SW_Y + 14);
    }

    void buildNEWarpGate() {
        Floor dp3 = fl("dark-panel-3"), dp4 = fl("dark-panel-4"), m10 = fl("metal-tiles-10"), m2 = fl("metal-tiles-2");
        Floor cf = fl("colored-floor");
        Block mw3 = blk("metal-wall-3"), dm = blk("dark-metal"), cw = blk("colored-wall");

        for (int dx = -17; dx <= 17; dx++) {
            for (int dy = -17; dy <= 17; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                int oct = Math.max(Math.max(ax, ay), (ax + ay) * 7 / 10);
                if (oct > 17) continue;
                int x = NE_X + dx, y = NE_Y + dy;
                Floor f;
                if (oct <= 5) f = dp4;
                else if (oct <= 10) f = dp3;
                else if (oct <= 14) f = m2;
                else f = m10;
                setArchFloor(x, y, f, 0);
                if (oct == 16 && ((dx < -3 && dy > 3) || (dx > 3 && dy < -3))) {
                    world.tile(x, y).setBlock((ax + ay) % 3 == 0 ? dm : mw3);
                }
            }
        }
        for (int d : new int[]{-7, 7}) {
            setArchFloor(NE_X + d, NE_Y, cf, TINT_WHITE);
            setArchFloor(NE_X, NE_Y + d, cf, TINT_WHITE);
            setArchFloor(NE_X + d, NE_Y + d, cf, TINT_BLUE);
            setArchFloor(NE_X + d, NE_Y - d, cf, TINT_BLUE);
        }
        world.tile(NE_X - 12, NE_Y + 12).setBlock(cw); world.tile(NE_X - 12, NE_Y + 12).extraData = TINT_WHITE;
        world.tile(NE_X + 12, NE_Y - 12).setBlock(cw); world.tile(NE_X + 12, NE_Y - 12).extraData = TINT_BLUE;
        markClearCircle(NE_X, NE_Y, 11);
        markClearRect(NE_X - 1, NE_Y + 9, NE_X + 2, NE_Y + 12);
    }

    void buildEOperatorRelay() {
        // Restrained steel/blue relay corridor (no neon-red metal-tiles-6!)
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10");
        Floor mf3 = fl("metal-floor-3"), mf4 = fl("metal-floor-4"), dp3 = fl("dark-panel-3");
        Floor cf = fl("colored-floor");
        Block mw1 = blk("metal-wall-1"), mw2 = blk("metal-wall-2"), cw = blk("colored-wall");

        stampPad(E_X, E_Y, 12, 16, mf3, m10);
        stampPad(E_X + 12, E_Y + 10, 7, 7, dp3, m1);
        stampPad(E_X - 10, E_Y - 12, 7, 6, mf4, m1);

        // Central dark steel operator conduit spine
        for (int dy = -13; dy <= 13; dy++) {
            setArchFloor(E_X - 1, E_Y + dy, m2, 0);
            setArchFloor(E_X,     E_Y + dy, m2, 0);
            setArchFloor(E_X + 1, E_Y + dy, m2, 0);
        }
        for (int dy = -14; dy <= 14; dy++) {
            if (Math.abs(dy) <= 4) continue;
            if (dy % 5 != 0) world.tile(E_X + 12, E_Y + dy).setBlock(mw2);
        }
        for (int dx = -10; dx <= 10; dx++) {
            if (Math.abs(dx) <= 3) continue;
            world.tile(E_X + dx, E_Y + 16).setBlock(mw1);
        }
        for (int dy : new int[]{-10, -4, 4, 10}) {
            setArchFloor(E_X, E_Y + dy, cf, TINT_BLUE);
        }
        world.tile(E_X - 5, E_Y + 16).setBlock(cw); world.tile(E_X - 5, E_Y + 16).extraData = TINT_BLUE;
        world.tile(E_X + 5, E_Y + 16).setBlock(cw); world.tile(E_X + 5, E_Y + 16).extraData = TINT_BLUE;
        markClearRect(E_X - 8, E_Y - 10, E_X + 8, E_Y + 11);
    }

    void buildSEBastion() {
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m10 = fl("metal-tiles-10");
        Floor mf = fl("metal-floor"), dmg = fl("metal-floor-damaged"), cf = fl("colored-floor");
        Block mw2 = blk("metal-wall-2"), mw3 = blk("metal-wall-3"), dm = blk("dark-metal"), cw = blk("colored-wall");

        for (int dx = -15; dx <= 15; dx++) {
            for (int dy = -13; dy <= 13; dy++) {
                int ax = Math.abs(dx), ay = Math.abs(dy);
                if (ax + ay > 22) continue;
                int x = SE_X + dx, y = SE_Y + dy;
                boolean rim = (ax == 15 || ay == 13 || ax + ay >= 21);
                setArchFloor(x, y, rim ? m10 : (ax <= 4 && ay <= 4 ? m1 : mf), 0);
                if (rim && (dy < -4 || dx > 6) && (dx + dy) % 4 != 0) {
                    world.tile(x, y).setBlock((ax + ay) % 2 == 0 ? dm : mw3);
                }
            }
        }
        // Broken bridge piers jutting west toward South Breakwater
        for (int dx = -34; dx <= -16; dx++) {
            if (dx < -23 && dx > -30) continue;
            for (int dy = -2; dy <= 2; dy++) {
                setArchFloor(SE_X + dx, SE_Y + dy, (dx == -23 || dx == -30) ? dmg : m2, 0);
            }
            if (dx == -21 || dx == -32) {
                world.tile(SE_X + dx, SE_Y - 3).setBlock(mw2);
                world.tile(SE_X + dx, SE_Y + 3).setBlock(mw2);
            }
        }
        setArchFloor(SE_X + 8, SE_Y - 6, cf, TINT_PINK);
        setArchFloor(SE_X - 8, SE_Y - 6, cf, TINT_AMBER);
        setArchFloor(SE_X, SE_Y - 8, cf, TINT_AMBER);
        world.tile(SE_X + 10, SE_Y - 10).setBlock(cw); world.tile(SE_X + 10, SE_Y - 10).extraData = TINT_PINK;
        world.tile(SE_X - 10, SE_Y - 10).setBlock(cw); world.tile(SE_X - 10, SE_Y - 10).extraData = TINT_AMBER;
        markClearCircle(SE_X, SE_Y, 8);
    }

    void placeNaturalCliffsAndProps() {
        Block wStone = blk("stone-wall"), wDacite = blk("dacite-wall"), wShale = blk("shale-wall");
        Block wSand = blk("sand-wall"), wDune = blk("dune-wall"), wRhyo = blk("rhyolite-wall");
        Block wFerric = blk("ferric-stone-wall"), wArky = blk("arkyic-wall"), wBeryl = blk("beryllic-stone-wall");
        Block wCarbon = blk("carbon-wall");
        Block pBoulder = blk("boulder"), pBasaltB = blk("basalt-boulder"), pSandB = blk("sand-boulder");
        Block pPine = blk("pine"), pShrub = blk("shrubs"), pDead = blk("white-tree-dead");

        for (int x = 2; x < W - 2; x++) {
            for (int y = 2; y < H - 2; y++) {
                if (archMask[x][y] || keepClear[x][y]) continue;
                Tile t = world.tile(x, y);
                if (t.block() != Blocks.air || t.floor().isLiquid) continue;

                float h = elev[x][y];
                double ridge = fbm(x, y, 4, 24.0, 311);
                double propN = fbm(x, y, 2, 7.0, 353);
                String fn = t.floor().name;

                boolean isRidge = (h > 0.56f && ridge > 0.56) || (h > 0.34f && h < 0.44f && ridge > 0.77);
                if (isRidge) {
                    Block wall = switch (fn) {
                        case "sand-floor" -> wSand;
                        case "darksand" -> wDune;
                        case "shale" -> wShale;
                        case "dacite" -> wDacite;
                        case "arkyic-stone" -> wArky;
                        case "beryllic-stone" -> wBeryl;
                        case "ferric-stone", "ferric-craters" -> wFerric;
                        case "rough-rhyolite", "basalt", "hotrock", "magmarock" -> wRhyo;
                        case "carbon-stone" -> wCarbon;
                        default -> wStone;
                    };
                    t.setBlock(wall);
                } else if (propN > 0.81) {
                    if (fn.equals("grass")) {
                        t.setBlock(propN > 0.88 ? pPine : pShrub);
                    } else if (fn.equals("sand-floor") || fn.equals("darksand")) {
                        if (propN > 0.87) t.setBlock(pSandB);
                    } else if (fn.equals("basalt") || fn.equals("ferric-stone")) {
                        if (propN > 0.86) t.setBlock(pBasaltB);
                    } else if (fn.equals("arkyic-stone") || fn.equals("beryllic-stone")) {
                        // Sparse lone dead white trees for poetic accent
                        if (propN > 0.935 && ((x + y) % 3 == 0)) t.setBlock(pDead);
                        else if (propN > 0.85) t.setBlock(pBoulder);
                    } else if (propN > 0.87) {
                        t.setBlock(pBoulder);
                    }
                }
            }
        }
    }

    void applyRuinDecay() {
        Floor dmg = fl("metal-floor-damaged"), sand = fl("sand-floor"), grass = fl("grass"), darkW = fl("darksand-water");
        Block shrubs = blk("shrubs");

        for (int x = 2; x < W - 2; x++) {
            for (int y = 2; y < H - 2; y++) {
                if (!archMask[x][y] || keepClear[x][y]) continue;
                Tile t = world.tile(x, y);
                if (t.block() != Blocks.air || t.floor().isLiquid || t.extraData != 0) continue;

                int nonArch = 0;
                if (!archMask[x - 1][y]) nonArch++;
                if (!archMask[x + 1][y]) nonArch++;
                if (!archMask[x][y - 1]) nonArch++;
                if (!archMask[x][y + 1]) nonArch++;

                double n = fbm(x, y, 3, 9.0, 409);
                if (nonArch >= 2 && n > 0.65) {
                    if (elev[x][y] < 0.16f) t.setFloor(darkW);
                    else if (biomeId[x][y] == 4 || n > 0.77) {
                        t.setFloor(grass);
                        if (n > 0.84) t.setBlock(shrubs);
                    } else {
                        t.setFloor(sand);
                    }
                } else if (nonArch >= 1 && n > 0.55) {
                    t.setFloor(dmg);
                } else if (n > 0.81) {
                    t.setFloor(dmg);
                }
            }
        }
    }

    void paintOreVein(int cx, int cy, int rx, int ry, String oreId, int seedOff, double threshold) {
        Block ore = blk(oreId);
        for (int x = Math.max(2, cx - rx); x <= Math.min(W - 3, cx + rx); x++) {
            for (int y = Math.max(2, cy - ry); y <= Math.min(H - 3, cy + ry); y++) {
                Tile t = world.tile(x, y);
                if (t.floor().isLiquid || t.block() != Blocks.air || archMask[x][y]) continue;
                float dx = (x - cx) / (float)rx;
                float dy = (y - cy) / (float)ry;
                float d = (float)Math.sqrt(dx * dx + dy * dy);
                if (d > 1.0f) continue;
                double n = fbm(x, y, 3, 8.5, seedOff);
                if (n - d * 0.45 > threshold) {
                    t.setOverlay(ore);
                }
            }
        }
    }

    void paintTarPool(int cx, int cy, int r, int seedOff) {
        Floor tar = fl("tar");
        for (int x = Math.max(2, cx - r); x <= Math.min(W - 3, cx + r); x++) {
            for (int y = Math.max(2, cy - r); y <= Math.min(H - 3, cy + r); y++) {
                Tile t = world.tile(x, y);
                if (t.floor().isLiquid || t.block() != Blocks.air || archMask[x][y] || keepClear[x][y]) continue;
                float d = (float)Math.hypot(x - cx, y - cy) / r;
                double n = fbm(x, y, 3, 7.0, seedOff);
                if (d < 0.85f && n - d * 0.5 > 0.30) {
                    t.setFloor(tar);
                    t.setOverlay(Blocks.air);
                }
            }
        }
    }

    void placeGeologicalResources() {
        // Main Island: generous natural veins for 4-12 player survival
        paintOreVein(CX - 36, CY - 20, 15, 13, "ore-copper",   501, 0.34);
        paintOreVein(CX + 34, CY - 22, 15, 12, "ore-copper",   503, 0.35);
        paintOreVein(CX - 30, CY + 42, 15, 12, "ore-copper",   505, 0.35);

        paintOreVein(CX - 54, CY + 24, 14, 13, "ore-lead",     511, 0.35);
        paintOreVein(CX + 46, CY + 30, 15, 12, "ore-lead",     513, 0.35);
        paintOreVein(CX + 22, CY - 40, 13, 11, "ore-lead",     515, 0.36);

        paintOreVein(CX - 64, CY - 8,  14, 12, "ore-coal",     521, 0.35);
        paintOreVein(CX + 18, CY + 62, 15, 12, "ore-coal",     523, 0.35);

        paintOreVein(CX + 62, CY + 38, 13, 11, "ore-titanium", 531, 0.38);
        paintOreVein(CX - 62, CY + 44, 12, 11, "ore-titanium", 533, 0.39);

        paintTarPool(CX + 56, CY - 26, 9, 541);

        // NW Old Thermal Station
        paintOreVein(NW_X - 24, NW_Y + 16, 14, 12, "ore-thorium",  551, 0.34);
        paintOreVein(NW_X + 22, NW_Y + 22, 13, 11, "ore-titanium", 553, 0.36);
        paintOreVein(NW_X - 26, NW_Y - 20, 12, 10, "ore-coal",     555, 0.37);

        // SW Submerged Drydock
        paintOreVein(SW_X - 22, SW_Y + 12, 13, 12, "ore-scrap",    561, 0.33);
        paintOreVein(SW_X + 24, SW_Y + 10, 13, 12, "ore-titanium", 563, 0.35);
        paintOreVein(SW_X + 18, SW_Y - 12, 11, 10, "ore-lead",     565, 0.37);

        // NE Silent Warp Gate
        paintOreVein(NE_X + 22, NE_Y + 12, 14, 12, "ore-thorium",  571, 0.35);
        paintOreVein(NE_X - 22, NE_Y + 18, 12, 11, "ore-titanium", 573, 0.36);
        paintOreVein(NE_X + 20, NE_Y - 18, 12, 10, "ore-copper",   575, 0.37);

        // E Operator Relay
        paintOreVein(E_X + 14, E_Y - 16, 13, 12, "ore-coal",       581, 0.35);
        paintOreVein(E_X - 14, E_Y + 22, 12, 11, "ore-lead",       583, 0.36);
        paintTarPool(E_X + 18, E_Y - 4, 8, 585);

        // SE Broken-Bridge Bastion
        paintOreVein(SE_X + 18, SE_Y + 10, 13, 11, "ore-scrap",    591, 0.34);
        paintOreVein(SE_X - 16, SE_Y - 12, 12, 10, "ore-titanium", 593, 0.37);
        paintOreVein(SE_X + 12, SE_Y - 16, 11, 10, "ore-copper",   595, 0.37);
    }

    void enrichInteriorDecks() {
        Floor m1 = fl("metal-tiles-1"), m2 = fl("metal-tiles-2"), m3 = fl("metal-tiles-3"), m10 = fl("metal-tiles-10");
        Floor mf5 = fl("metal-floor-5"), dmg = fl("metal-floor-damaged");
        Floor dp3 = fl("dark-panel-3"), dp4 = fl("dark-panel-4"), cf = fl("colored-floor");
        Block mw1 = blk("metal-wall-1"), mw2 = blk("metal-wall-2"), dm = blk("dark-metal");

        // 1. Central Concourse: recessed inspection grates in all 4 diagonal quadrants + hazard gate thresholds
        for (int sx : new int[]{-1, 1}) {
            for (int sy : new int[]{-1, 1}) {
                int qx = CX + sx * 13, qy = CY + sy * 13;
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dy = -3; dy <= 3; dy++) {
                        boolean rim = Math.abs(dx) == 3 || Math.abs(dy) == 3;
                        setArchFloor(qx + dx, qy + dy, rim ? m1 : dp3, 0);
                    }
                }
                setArchFloor(qx, qy, m3, 0);
            }
        }
        // Subtle hazard threshold bars flanking cardinal approaches (echoing 《退潮以后》)
        for (int d = -4; d <= 4; d++) {
            if (Math.abs(d) <= 1) continue;
            setArchFloor(CX + d, CY - 19, mf5, 0);
            setArchFloor(CX + d, CY + 19, mf5, 0);
            setArchFloor(CX - 19, CY + d, mf5, 0);
            setArchFloor(CX + 19, CY + d, mf5, 0);
        }

        // 2. Main Island N/W/E Service Aprons: recessed machinery bays + subtle expansion joints
        for (int dx = -6; dx <= 6; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                if (Math.abs(dx) == 6 || Math.abs(dy) == 3) setArchFloor(CX + dx, CY + 42 + dy, m1, 0);
                else if (Math.abs(dx) <= 4 && Math.abs(dy) <= 1) setArchFloor(CX + dx, CY + 42 + dy, dp3, 0);
            }
        }
        for (int sx : new int[]{-1, 1}) {
            int ax = CX + sx * 44;
            for (int dx = -4; dx <= 4; dx++) {
                for (int dy = -5; dy <= 5; dy++) {
                    if (Math.abs(dx) == 4 || Math.abs(dy) == 5) setArchFloor(ax + dx, CY + dy, m1, 0);
                    else if (Math.abs(dx) <= 2 && Math.abs(dy) <= 3) setArchFloor(ax + dx, CY + dy, dp3, 0);
                }
            }
            setArchFloor(ax, CY, cf, sx < 0 ? TINT_PINK : TINT_BLUE);
        }

        // 3. South Breakwater Pier: hazard berth trim + weathered deck plates
        for (int dx = -5; dx <= 5; dx++) {
            setArchFloor(PIER_X + dx, PIER_Y - 6, mf5, 0);
            setArchFloor(PIER_X + dx, PIER_Y + 7, mf5, 0);
        }
        for (int dx : new int[]{-9, -8, 8, 9}) {
            setArchFloor(PIER_X + dx, PIER_Y - 5, m1, 0);
            setArchFloor(PIER_X + dx, PIER_Y + 5, m1, 0);
        }

        // 4. SW Submerged Drydock: crane rail tracks along E/W quays + hazard slipway lip
        for (int dy = -12; dy <= 10; dy++) {
            setArchFloor(SW_X - 14, SW_Y + dy, dp4, 0);
            setArchFloor(SW_X + 14, SW_Y + dy, dp4, 0);
        }
        for (int dx = -8; dx <= 8; dx++) {
            setArchFloor(SW_X + dx, SW_Y + 5, mf5, 0);
        }
        // Sunken rubble slabs off the collapsed eastern jetty tip
        for (int dx = 8; dx <= 12; dx++) {
            for (int dy = -26; dy <= -22; dy++) {
                if ((dx + dy) % 2 == 0) setArchFloor(SW_X + dx, SW_Y + dy, dmg, 0);
            }
        }

        // 5. NE Silent Warp Gate: 4 radial energy bus channels + outer inspection grates
        for (int d = 6; d <= 13; d++) {
            setArchFloor(NE_X + d, NE_Y, m1, 0);
            setArchFloor(NE_X - d, NE_Y, m1, 0);
            setArchFloor(NE_X, NE_Y + d, m1, 0);
            setArchFloor(NE_X, NE_Y - d, m1, 0);
        }

        // 6. E Operator Relay: server-bay hazard border + recessed dark data channel
        for (int dy = -11; dy <= 11; dy += 4) {
            setArchFloor(E_X - 5, E_Y + dy, dp3, 0);
            setArchFloor(E_X - 4, E_Y + dy, m1, 0);
            setArchFloor(E_X + 5, E_Y + dy, dp3, 0);
            setArchFloor(E_X + 4, E_Y + dy, m1, 0);
        }

        // 7. SE Bastion: reinforced inner firing deck + hazard recoil trim
        for (int dx = -5; dx <= 5; dx++) {
            for (int dy = -5; dy <= 5; dy++) {
                if (Math.abs(dx) == 5 || Math.abs(dy) == 5) setArchFloor(SE_X + dx, SE_Y + dy, mf5, 0);
            }
        }
        // Collapsed bridge rubble islets flanking the broken western piers
        for (int[] r : new int[][]{{SE_X - 26, SE_Y - 5}, {SE_X - 27, SE_Y + 4}, {SE_X - 19, SE_Y + 5}}) {
            setArchFloor(r[0], r[1], dmg, 0);
            setArchFloor(r[0] + 1, r[1], m10, 0);
            if (!keepClear[r[0]][r[1]]) world.tile(r[0], r[1]).setBlock((r[0] % 2 == 0) ? mw2 : dm);
        }
        // Subtle decorative corner pilaster on N/S service yards (never blocking gates)
        world.tile(CX - 11, CY + 48).setBlock(mw1);
        world.tile(CX + 11, CY + 48).setBlock(mw1);
    }

    void placeDerelictFacilities() {
        // --- Central Concourse & Main Island Service Yards (abandoned streetlamps + broken logistics stubs) ---
        placeDerelict(CX - 13, CY - 13, "illuminator", 0);
        placeDerelict(CX + 13, CY - 13, "illuminator", 0);
        placeDerelict(CX - 13, CY + 13, "illuminator", 0);
        placeDerelict(CX + 13, CY + 13, "illuminator", 0);

        // North Service Apron: broken conveyor loading bay
        placeDerelict(CX - 7, CY + 42, "container", 0);
        placeDerelict(CX + 7, CY + 42, "power-node", 0);
        placeDerelict(CX - 5, CY + 42, "titanium-conveyor", 0);
        placeDerelict(CX - 4, CY + 42, "titanium-conveyor", 0);
        placeDerelict(CX - 3, CY + 42, "router", 0);
        placeDerelict(CX - 1, CY + 42, "titanium-conveyor", 0);
        placeDerelict(CX + 3, CY + 45, "solar-panel", 0);

        // West & East Service Aprons: derelict logistics & barricades
        placeDerelict(CX - 44, CY + 6, "container", 0);
        placeDerelict(CX - 48, CY - 4, "solar-panel", 0);
        placeDerelict(CX - 40, CY - 6, "power-node", 0);
        placeDerelict(CX + 44, CY + 6, "container", 0);
        placeDerelict(CX + 48, CY - 4, "solar-panel", 0);
        placeDerelict(CX + 40, CY - 6, "power-node", 0);

        // South Breakwater Pier & Grand Amber Causeway: harbor beacons + Watchkeeper dock log plaque
        placeDerelict(PIER_X - 9, PIER_Y - 5, "illuminator", 0);
        placeDerelict(PIER_X + 9, PIER_Y - 5, "illuminator", 0);
        placeDerelict(PIER_X - 9, PIER_Y + 5, "solar-panel", 0);
        placeDerelict(PIER_X + 9, PIER_Y + 5, "power-node", 0);
        for (int y : new int[]{122, 150, 178}) {
            placeDerelict(PIER_X - 6, y + 1, "illuminator", 0);
            placeDerelict(PIER_X + 6, y + 1, "illuminator", 0);
        }
        // Watchkeeper AI dock log plaque (vanilla message block)
        Tile plaqueTile = world.tile(PIER_X - 7, PIER_Y + 2);
        if (plaqueTile.block() == Blocks.air) {
            plaqueTile.setBlock(Blocks.message, Team.derelict, 0);
            if (plaqueTile.build instanceof MessageBuild mb) {
                mb.message = new StringBuilder("[#8abcd1][守望日志 · 南防波堤泊位][]\n居民撤离记录：第 4,192 潮周期。\n能源主轴与潮尺维持最低值守功耗。\n提示：潮间带浅滩与低潮矿洲随潮汐周期性淹没。");
            }
            markClearRect(PIER_X - 8, PIER_Y + 1, PIER_X - 6, PIER_Y + 3);
        }

        // --- NW Old Thermal Station (深炉残站): geothermal generators + broken cooling loop (1-tile gap at (95,324)) ---
        placeDerelict(NW_X, NW_Y, "thermal-generator", 0);
        placeDerelict(NW_X - 6, NW_Y + 6, "battery-large", 0);
        placeDerelict(NW_X + 6, NW_Y + 6, "power-node-large", 0);
        placeDerelict(NW_X - 6, NW_Y - 6, "illuminator", 0);
        placeDerelict(NW_X + 6, NW_Y - 6, "illuminator", 0);
        placeDerelict(NW_X - 24, NW_Y - 6, "liquid-tank", 0);
        placeDerelict(NW_X - 22, NW_Y - 6, "pulse-conduit", 0);
        placeDerelict(NW_X - 21, NW_Y - 6, "pulse-conduit", 0);
        placeDerelict(NW_X - 20, NW_Y - 6, "pulse-conduit", 0);
        placeDerelict(NW_X - 19, NW_Y - 6, "pulse-conduit", 0);
        placeDerelict(NW_X - 18, NW_Y - 6, "pulse-conduit", 0);
        // Intentional 1-tile gap at (NW_X - 17, NW_Y - 6) = (95, 324) facing east!
        placeDerelict(NW_X - 16, NW_Y - 6, "liquid-router", 0);
        placeDerelict(NW_X - 24, NW_Y - 1, "power-node", 0);

        // --- SW Submerged Drydock (向光旧坞): repair bay + gantry tracks + harbor lights ---
        placeDerelict(SW_X - 13, SW_Y + 10, "repair-turret", 0);
        placeDerelict(SW_X + 13, SW_Y + 10, "power-node-large", 0);
        placeDerelict(SW_X, SW_Y + 11, "vault", 0);
        placeDerelict(SW_X - 14, SW_Y - 2, "illuminator", 0);
        placeDerelict(SW_X + 14, SW_Y - 2, "illuminator", 0);
        placeDerelict(SW_X - 14, SW_Y - 10, "repair-point", 0);
        placeDerelict(SW_X + 14, SW_Y - 10, "container", 0);
        placeDerelict(SW_X - 6, SW_Y + 11, "titanium-conveyor", 0);
        placeDerelict(SW_X - 5, SW_Y + 11, "titanium-conveyor", 0);
        placeDerelict(SW_X + 5, SW_Y + 11, "titanium-conveyor", 2);

        // --- NE Silent Warp Gate (天穹环台): clean 11x11 inner plinth + flanking capacitor/shield relics ---
        placeDerelict(NE_X - 9, NE_Y - 9, "battery-large", 0);
        placeDerelict(NE_X + 9, NE_Y + 9, "power-node-large", 0);
        placeDerelict(NE_X - 9, NE_Y + 9, "illuminator", 0);
        placeDerelict(NE_X + 9, NE_Y - 9, "illuminator", 0);
        placeDerelict(NE_X - 13, NE_Y + 4, "plastanium-wall-large", 0);
        placeDerelict(NE_X + 13, NE_Y - 4, "plastanium-wall-large", 0);

        // --- E Operator Relay (万机旧廊): derelict Atlantean automation server racks ---
        placeDerelict(E_X + 12, E_Y + 10, "solar-panel-large", 0);
        placeDerelict(E_X - 10, E_Y - 12, "battery-large", 0);
        placeDerelict(E_X + 6, E_Y - 6, "power-node-large", 0);
        placeDerelict(E_X - 5, E_Y + 8, "micro-processor", 0);
        placeDerelict(E_X - 5, E_Y + 4, "memory-cell", 0);
        placeDerelict(E_X - 5, E_Y - 4, "switch", 0);
        placeDerelict(E_X + 5, E_Y + 8, "illuminator", 0);
        placeDerelict(E_X + 5, E_Y - 10, "illuminator", 0);

        // --- SE Broken-Bridge Bastion (守望礁垒): artillery + broken ammo feed (1-tile gap at (331,112) south into ripple) ---
        placeDerelict(SE_X, SE_Y, "ripple", 0);
        placeDerelict(SE_X - 5, SE_Y + 5, "vault", 0);
        placeDerelict(SE_X + 5, SE_Y + 5, "power-node-large", 0);
        placeDerelict(SE_X - 3, SE_Y + 4, "titanium-conveyor", 0);
        placeDerelict(SE_X - 2, SE_Y + 4, "titanium-conveyor", 0);
        placeDerelict(SE_X - 1, SE_Y + 4, "titanium-conveyor", 3);
        placeDerelict(SE_X - 1, SE_Y + 3, "titanium-conveyor", 3);
        // Intentional 1-tile gap at (SE_X - 1, SE_Y + 2) = (331, 112) facing south into ripple (331, 111)!
        placeDerelict(SE_X - 8, SE_Y - 3, "salvo", 0);
        placeDerelict(SE_X + 8, SE_Y - 3, "salvo", 0);
        placeDerelict(SE_X - 6, SE_Y - 9, "thorium-wall-large", 0);
        placeDerelict(SE_X + 6, SE_Y - 9, "thorium-wall-large", 0);
        placeDerelict(SE_X, SE_Y - 10, "illuminator", 0);
    }

    void placeOffshoreRuinsAndBuoys() {
        Floor dmg = fl("metal-floor-damaged"), m1 = fl("metal-tiles-1"), m10 = fl("metal-tiles-10");
        Floor sandW = fl("sand-water"), cf = fl("colored-floor");
        Block mw1 = blk("metal-wall-1"), mw2 = blk("metal-wall-2"), dm = blk("dark-metal");

        // 1. 4 Tidal Sandbar Warning Buoys (dry 3x3 beacon plinths beside each mineral sandbar)
        int[][] buoyPos = {
            {SANDBARS[0][0] + 10, SANDBARS[0][1] - 7},
            {SANDBARS[1][0] - 9,  SANDBARS[1][1] + 8},
            {SANDBARS[2][0] - 10, SANDBARS[2][1] + 7},
            {SANDBARS[3][0] + 9,  SANDBARS[3][1] + 7}
        };
        for (int[] bp : buoyPos) {
            int bx = bp[0], by = bp[1];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    setArchFloor(bx + dx, by + dy, (dx == 0 && dy == 0) ? cf : m10, (dx == 0 && dy == 0) ? TINT_AMBER : 0);
                    tideKind[bx + dx][by + dy] = 0; // Permanent dry warning beacon
                }
            }
            placeDerelict(bx, by, "illuminator", 0);
        }

        // 2. 6 Half-Submerged Offshore Drowned-City Seawall / Pier Relics ("第二次熄灯" atmosphere)
        int[][] wrecks = {
            {154, 158, 7, 4}, // SW inner bay drowned seawall
            {274, 108, 6, 4}, // South bay sunken breakwater stub
            {168, 366, 8, 4}, // North-west outer drowned pier
            {286, 368, 7, 4}, // North-east outer drowned pier
            {296, 294, 6, 5}, // NE inner bay sunken relay pad
            {142, 266, 6, 4}  // West bay collapsed crane footing
        };
        for (int i = 0; i < wrecks.length; i++) {
            int wx = wrecks[i][0], wy = wrecks[i][1], rw = wrecks[i][2], rh = wrecks[i][3];
            for (int dx = -rw / 2 - 1; dx <= rw / 2 + 1; dx++) {
                for (int dy = -rh / 2 - 1; dy <= rh / 2 + 1; dy++) {
                    int x = wx + dx, y = wy + dy;
                    if (archMask[x][y] || keepClear[x][y]) continue;
                    boolean core = Math.abs(dx) <= rw / 2 && Math.abs(dy) <= rh / 2;
                    if (core) {
                        if ((dx * 7 + dy * 13 + i) % 5 == 0) continue; // asymmetric missing deck tiles
                        setArchFloor(x, y, ((dx + dy) % 2 == 0) ? dmg : m1, 0);
                        tideKind[x][y] = 0;
                        if (Math.abs(dx) == rw / 2 && dy == -rh / 2) {
                            world.tile(x, y).setBlock((i % 2 == 0) ? mw2 : dm);
                        }
                    } else if (world.tile(x, y).floor() == fl("deep-water")) {
                        world.tile(x, y).setFloor(sandW);
                    }
                }
            }
            if (i % 2 == 0) placeDerelict(wx, wy, "illuminator", 0);
        }
    }

    void placeGameplayMarkers() {
        world.tile(PIER_X, PIER_Y).setBlock(Blocks.coreShard, Team.sharded, 0);
        for (int[] sp : SPAWNS) {
            Tile t = world.tile(sp[0], sp[1]);
            if (t.floor().isLiquid) t.setFloor(fl("shale"));
            t.setBlock(Blocks.air);
            t.setOverlay(Blocks.spawn);
        }
        for (int[] sp : SEA_SPAWNS) {
            Tile t = world.tile(sp[0], sp[1]);
            t.setBlock(Blocks.air);
            t.setOverlay(Blocks.spawn);
        }
    }

    void buildTidalSandbarsAndZones() {
        Floor fSand = fl("sand-floor"), fSandW = fl("sand-water"), fDarkW = fl("darksand-water");
        String[] barOresA = {"ore-titanium", "ore-thorium", "ore-titanium", "ore-thorium"};
        String[] barOresB = {"ore-scrap",    "ore-titanium", "ore-coal",    "ore-scrap"};

        // 1. Sculpt 4 low-tide rich mineral sandbars (exposed sand-floor at LOW_TIDE, shallow-water at HIGH_TIDE)
        for (int i = 0; i < SANDBARS.length; i++) {
            int cx = SANDBARS[i][0], cy = SANDBARS[i][1], rx = SANDBARS[i][2], ry = SANDBARS[i][3];
            Block oreA = blk(barOresA[i]);
            Block oreB = blk(barOresB[i]);
            for (int x = cx - rx - 3; x <= cx + rx + 3; x++) {
                for (int y = cy - ry - 3; y <= cy + ry + 3; y++) {
                    if (x < 10 || y < 10 || x >= W - 10 || y >= H - 10) continue;
                    if (archMask[x][y]) continue;
                    Tile t = world.tile(x, y);
                    if (t.block() != Blocks.air) continue;
                    float dx = (x - cx) / (float)rx;
                    float dy = (y - cy) / (float)ry;
                    double n = fbm(x, y, 3, 12.0, 701 + i * 17);
                    float d = (float)Math.sqrt(dx * dx + dy * dy) + (float)(n - 0.5) * 0.45f;
                    if (d < 0.72f) {
                        t.setFloor(fSand);
                        t.setOverlay(Blocks.air);
                        tideKind[x][y] = 2; // sandbar
                        if (d < 0.54f && fbm(x, y, 2, 6.5, 811 + i * 13) > 0.46) {
                            t.setOverlay(d < 0.34f ? oreA : oreB);
                            if (i == 0 && sampleBarX < 0) { sampleBarX = x; sampleBarY = y; }
                        }
                    } else if (d < 0.96f && t.floor().isLiquid) {
                        t.setFloor(fSandW);
                        tideKind[x][y] = 1; // outer tidal apron
                    }
                }
            }
        }

        // 2. Mark strategic outer reef ford necks (along spawn->island ford lines) as tidal channels
        int[][] fordSegs = {
            {REEF_CENTERS[0][0], REEF_CENTERS[0][1], CX, CY + 80},
            {SPAWNS[1][0], SPAWNS[1][1], NW_X - 16, NW_Y + 14},
            {SPAWNS[2][0], SPAWNS[2][1], NE_X + 16, NE_Y + 14},
            {SPAWNS[3][0], SPAWNS[3][1], SW_X - 10, SW_Y + 26},
            {SPAWNS[3][0], SPAWNS[3][1], NW_X - 22, NW_Y - 26},
            {SPAWNS[4][0], SPAWNS[4][1], SE_X + 18, SE_Y + 14},
            {SPAWNS[4][0], SPAWNS[4][1], E_X + 14, E_Y - 22}
        };
        for (int x = 32; x < W - 32; x++) {
            for (int y = 32; y < H - 32; y++) {
                if (tideKind[x][y] != 0 || archMask[x][y]) continue;
                Tile t = world.tile(x, y);
                if (t.block() != Blocks.air || t.overlay() == Blocks.spawn) continue;
                if (t.floor() != fSandW && t.floor() != fDarkW) continue;
                boolean nearFord = false;
                for (int[] seg : fordSegs) {
                    if (segDist(x, y, seg[0], seg[1], seg[2], seg[3]) <= 11f) { nearFord = true; break; }
                }
                if (nearFord) {
                    tideKind[x][y] = 1;
                    if (sampleFordX < 0) { sampleFordX = x; sampleFordY = y; }
                }
            }
        }
    }

    void installTideController() {
        // Compress tideKind[][] into horizontal RLE runs
        List<Long> runs = new ArrayList<>();
        totalTidalTiles = 0;
        for (int y = 0; y < H; y++) {
            int x = 0;
            while (x < W) {
                byte k = tideKind[x][y];
                if (k == 0) { x++; continue; }
                int x0 = x;
                while (x < W && tideKind[x][y] == k && (x - x0) < 511) x++;
                int len = x - x0;
                int kindBit = (k == 2) ? 1 : 0;
                long packed = kindBit | ((long)len << 1) | ((long)x0 << 10) | ((long)y << 19);
                runs.add(packed);
                totalTidalTiles += len;
            }
        }
        check(runs.size() > 0 && runs.size() <= 2048, "Tidal RLE run count out of 4-cell bounds: " + runs.size());

        // Place control cell (cell1) + 4 data cells (cell2..cell5) + world-processor in deep ocean corner
        Tile wpTile = world.tile(WP_X, WP_Y);
        wpTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild wp = (LogicBuild)wpTile.build;
        wp.ipt = 40;

        MemoryBuild[] cells = new MemoryBuild[5];
        for (int i = 0; i < 5; i++) {
            Tile ct = world.tile(WP_X + i, CELL_Y);
            ct.setBlock(Blocks.worldCell, Team.sharded, 0);
            cells[i] = (MemoryBuild)ct.build;
            wp.links.add(new LogicLink(ct.x, ct.y, "cell" + (i + 1), true));
        }

        // Write RLE runs into cell2..cell5 and metadata into cell1
        memSet(cells[0], 0, runs.size());
        memSet(cells[0], 1, 0);  // LOW_TIDE
        memSet(cells[0], 2, -1); // reserved, ignored by wave-driven tides
        for (int i = 0; i < runs.size(); i++) {
            int cellIdx = 1 + (i / 512);
            int slot = i % 512;
            memSet(cells[cellIdx], slot, (double)runs.get(i));
        }

        Fi script = new Fi("scripts/everlasting-tide-wp.mlog");
        check(script.exists(), "Missing tide script: " + script.absolutePath());
        wp.updateCode(script.readString("UTF-8"), false, null);
        check(wp.executor.initialized(), "Failed to compile everlasting-tide-wp.mlog");
        for (var ins : wp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-tide-wp.mlog");
        }
        System.out.println("TIDE WP INSTALLED: runs=" + runs.size() + ", tidalTiles=" + totalTidalTiles +
            ", instructions=" + wp.executor.instructions.length +
            ", sampleFord=(" + sampleFordX + "," + sampleFordY + ")" +
            ", sampleBar=(" + sampleBarX + "," + sampleBarY + ")");

        // Install Opening Title Card WP at (5,5) (local-only, no links)
        Tile titleTile = world.tile(WP_X + 1, WP_Y);
        titleTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild titleWp = (LogicBuild)titleTile.build;
        Fi titleScript = new Fi("scripts/everlasting-title-wp.mlog");
        check(titleScript.exists(), "Missing title script: " + titleScript.absolutePath());
        titleWp.updateCode(titleScript.readString("UTF-8"), false, null);
        check(titleWp.executor.initialized(), "Failed to compile everlasting-title-wp.mlog");
        for (var ins : titleWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-title-wp.mlog");
        }

        // Place shared broadcast world-message (9,4) + EMA memory world-cell (10,4)
        Tile bMsgTile = world.tile(WP_X + 5, CELL_Y);
        bMsgTile.setBlock(Blocks.worldMessage, Team.sharded, 0);
        Tile bCellTile = world.tile(WP_X + 6, CELL_Y);
        bCellTile.setBlock(Blocks.worldCell, Team.sharded, 0);

        // Install Pure-Client Adjutant HUD + Building Ghost WP at (6,5) linked to cell1 (4,4) + message1 (9,4)
        Tile storyTile = world.tile(WP_X + 2, WP_Y);
        storyTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild storyWp = (LogicBuild)storyTile.build;
        storyWp.links.add(new LogicLink(WP_X, CELL_Y, "cell1", true));
        storyWp.links.add(new LogicLink(WP_X + 5, CELL_Y, "message1", true));
        Fi storyScript = new Fi("scripts/everlasting-story-wp.mlog");
        check(storyScript.exists(), "Missing story script: " + storyScript.absolutePath());
        storyWp.updateCode(storyScript.readString("UTF-8"), false, null);
        check(storyWp.executor.initialized(), "Failed to compile everlasting-story-wp.mlog");
        for (var ins : storyWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-story-wp.mlog");
        }

        // Install Dedicated Host Controller + Progressive mapArea + Watchkeeper-04 Announce WP at (9,5) linked to cell1 (4,4)
        Tile hostTile = world.tile(WP_X + 5, WP_Y);
        hostTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild hostWp = (LogicBuild)hostTile.build;
        hostWp.links.add(new LogicLink(WP_X, CELL_Y, "cell1", true));
        Fi hostScript = new Fi("scripts/everlasting-host-wp.mlog");
        check(hostScript.exists(), "Missing host script: " + hostScript.absolutePath());
        hostWp.updateCode(hostScript.readString("UTF-8"), false, null);
        check(hostWp.executor.initialized(), "Failed to compile everlasting-host-wp.mlog");
        for (var ins : hostWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-host-wp.mlog");
        }

        // Install Separate Eclipse-Shoals-Style Tactical Adjutant Broadcast WP at (10,5)
        Tile bcastTile = world.tile(WP_X + 6, WP_Y);
        bcastTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild bcastWp = (LogicBuild)bcastTile.build;
        bcastWp.links.add(new LogicLink(WP_X + 2, WP_Y, "processor1", true));
        bcastWp.links.add(new LogicLink(WP_X + 5, CELL_Y, "message1", true));
        bcastWp.links.add(new LogicLink(WP_X, CELL_Y, "cell1", true));
        bcastWp.links.add(new LogicLink(WP_X + 6, CELL_Y, "cell2", true));
        Fi bcastScript = new Fi("scripts/everlasting-broadcast-wp.mlog");
        check(bcastScript.exists(), "Missing broadcast script: " + bcastScript.absolutePath());
        bcastWp.updateCode(bcastScript.readString("UTF-8"), false, null);
        check(bcastWp.executor.initialized(), "Failed to compile everlasting-broadcast-wp.mlog");
        for (var ins : bcastWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-broadcast-wp.mlog");
        }
        System.out.println("OPENING WPs INSTALLED: titleOps=" + titleWp.executor.instructions.length +
            ", storyOps=" + storyWp.executor.instructions.length +
            ", hostOps=" + hostWp.executor.instructions.length +
            ", bcastOps=" + bcastWp.executor.instructions.length);

        // Install 5-Ruin Repair Detection + Ambient Lighting WP at (7,5) linked to shared cell1 (4,4)
        Tile ruinsTile = world.tile(WP_X + 3, WP_Y);
        ruinsTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild ruinsWp = (LogicBuild)ruinsTile.build;
        ruinsWp.links.add(new LogicLink(WP_X, CELL_Y, "cell1", true));
        Fi ruinsScript = new Fi("scripts/everlasting-ruins-wp.mlog");
        check(ruinsScript.exists(), "Missing ruins script: " + ruinsScript.absolutePath());
        ruinsWp.updateCode(ruinsScript.readString("UTF-8"), false, null);
        check(ruinsWp.executor.initialized(), "Failed to compile everlasting-ruins-wp.mlog");
        for (var ins : ruinsWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-ruins-wp.mlog");
        }
        System.out.println("RUINS+LIGHTING WP INSTALLED: ruinsOps=" + ruinsWp.executor.instructions.length);

        // Install Tide-Synced Waves + DP Injection + Wave-90 Victory WP at (8,5) linked to cell1 (4,4)
        Tile wavesTile = world.tile(WP_X + 4, WP_Y);
        wavesTile.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild wavesWp = (LogicBuild)wavesTile.build;
        wavesWp.links.add(new LogicLink(WP_X, CELL_Y, "cell1", true));
        Fi wavesScript = new Fi("scripts/everlasting-waves-wp.mlog");
        check(wavesScript.exists(), "Missing waves script: " + wavesScript.absolutePath());
        wavesWp.updateCode(wavesScript.readString("UTF-8"), false, null);
        check(wavesWp.executor.initialized(), "Failed to compile everlasting-waves-wp.mlog");
        for (var ins : wavesWp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in everlasting-waves-wp.mlog");
        }
        System.out.println("WAVES+DP+VICTORY WP INSTALLED: wavesOps=" + wavesWp.executor.instructions.length);

        // Install all 6 standard Atomic States WPs at (0..5, 0..2) per scripts/README.md
        installStandardAtomicStatesWps();
    }

    LogicBuild installWpAt(int x, int y, String scriptPath, boolean allowLastCorePack, int... cellPairs) {
        Tile t = world.tile(x, y);
        check(t.block() == Blocks.air, "Standard WP slot occupied at " + x + "," + y);
        t.setBlock(Blocks.worldProcessor, Team.sharded, 0);
        LogicBuild wp = (LogicBuild)t.build;
        for (int i = 0; i < cellPairs.length; i += 2) {
            int cx = cellPairs[i], cy = cellPairs[i + 1];
            Tile ct = world.tile(cx, cy);
            check(ct.block() == Blocks.air, "Standard cell slot occupied at " + cx + "," + cy);
            ct.setBlock(Blocks.worldCell, Team.sharded, 0);
            wp.links.add(new LogicLink(cx, cy, "cell" + (i / 2 + 1), true));
        }
        Fi fi = new Fi(scriptPath);
        check(fi.exists(), "Missing standard script: " + fi.absolutePath());
        String src = fi.readString("UTF-8").replace("\r", "");
        if (allowLastCorePack) {
            check(src.contains("set keep.last 1"), "Expected keep.last=1 in mcv-core-wp.mlog");
            src = src.replace("set keep.last 1", "set keep.last 0");
        }
        wp.updateCode(src, false, null);
        check(wp.executor.initialized(), "Failed to compile " + scriptPath);
        for (var ins : wp.executor.instructions) {
            check(!(ins instanceof LExecutor.NoopI), "Unrecognized mlog instruction in " + scriptPath);
        }
        return wp;
    }

    void installStandardAtomicStatesWps() {
        String base = "scripts/";
        // (0,0) MCV mobile core (keep.last=0 so starter pier core can be packed), cell1=(1,0), (2,0) kept EMPTY!
        var mcv = installWpAt(0, 0, base + "mcv-core-wp.mlog", true, 1, 0);
        check(world.tile(2, 0).block() == Blocks.air, "MCV staging tile (2,0) must remain empty!");
        // (0,1) Entangle Logistics (Team 1), cell1=(3,1), cell2=(4,1)
        var ent = installWpAt(0, 1, base + "entangle-logistics-wp.mlog", false, 3, 1, 4, 1);
        // (1,1) Scathe Anti-Missile (no links)
        var sca = installWpAt(1, 1, base + "scathe-antimissile-wp.mlog", false);
        // (2,1) Doralia Ecology (no links)
        var eco = installWpAt(2, 1, base + "doralia-ecology-wp.mlog", false);
        // (5,1) Entangle Operator (Team 1, no links)
        var opr = installWpAt(5, 1, base + "entangle-operator-wp.mlog", false);
        // (0,2) Doralia Mining (no links)
        var min = installWpAt(0, 2, base + "doralia-mining-wp.mlog", false);
        System.out.println("STANDARD ATOMIC STATES SUITE INSTALLED: mcv=" + mcv.executor.instructions.length +
            ", entangle=" + ent.executor.instructions.length +
            ", scathe=" + sca.executor.instructions.length +
            ", ecology=" + eco.executor.instructions.length +
            ", operator=" + opr.executor.instructions.length +
            ", mining=" + min.executor.instructions.length);
    }

    static SpawnGroup sg(mindustry.type.UnitType type, int spawnPos, int begin, int end, int spacing, int amount,
                         float scaling, float shields, float shieldScaling, mindustry.type.StatusEffect eff) {
        var g = new SpawnGroup(type);
        // Bind explicitly to one spawn tile (Point2.pack(x, y)) so WaveSpawner never multiplies counts across all 8 spawns!
        g.spawn = spawnPos;
        // Mindustry SpawnGroup.begin/end are 0-indexed (wave 1 = 0)
        g.begin = begin - 1;
        g.end = end - 1;
        g.spacing = spacing;
        g.unitAmount = amount;
        g.unitScaling = scaling;
        g.shields = shields;
        g.shieldScaling = shieldScaling;
        if (eff != null) g.effect = eff;
        return g;
    }

    static Rules buildSurvivalRules() {
        final int SP_N     = Point2.pack(SPAWNS[0][0], SPAWNS[0][1]);     // (223, 398) North reef
        final int SP_NW    = Point2.pack(SPAWNS[1][0], SPAWNS[1][1]);     // (56,  372) NW shoal
        final int SP_NE    = Point2.pack(SPAWNS[2][0], SPAWNS[2][1]);     // (392, 376) NE shoal
        final int SP_W     = Point2.pack(SPAWNS[3][0], SPAWNS[3][1]);     // (50,  232) West reef
        final int SP_SE    = Point2.pack(SPAWNS[4][0], SPAWNS[4][1]);     // (396, 152) SE shoal
        final int SP_SEA_N = Point2.pack(SEA_SPAWNS[0][0], SEA_SPAWNS[0][1]); // (224, 424) North deep sea
        final int SP_SEA_W = Point2.pack(SEA_SPAWNS[1][0], SEA_SPAWNS[1][1]); // (26,  224) West deep sea
        final int SP_SEA_E = Point2.pack(SEA_SPAWNS[2][0], SEA_SPAWNS[2][1]); // (422, 224) East deep sea

        var r = new Rules();
        r.waves = false; // Held until core is placed and full map reveals
        r.winWave = 91; // v160.8 increments state.wave immediately after spawning W90.
        r.waveSpacing = 120f * 60f; // First timer 240 s, then 120 s between waves.
        r.lighting = true;
        r.ambientLight = new Color(0.06f, 0.10f, 0.17f, 0.78f);
        r.dropZoneRadius = 260f;
        // Split recurring groups at W54, W74 and W76 so local cuts never shift the next wave’s count or shield.
        r.spawns = Seq.with(
            // === ACT 1 (W01-W10): Opening probes, W04 AA wake-up at 10 minutes, W10 first flood ===
            sg(UnitTypes.flare,    SP_N,      1,  12, 1, 3, 2.5f,   20,  20, null),
            sg(UnitTypes.dagger,   SP_NW,     2,  14, 2, 3, 2.0f,   30,  20, null),
            sg(UnitTypes.risso,    SP_SEA_N,  3,  18, 1, 4, 2.5f,   60,  25, null),
            sg(UnitTypes.zenith,   SP_NE,     4,   4, 1, 1, 999f,  250,   0, null), // Early AA wake-up (homage to Weathered Channels)
            sg(UnitTypes.horizon,  SP_W,      5,  24, 1, 3, 3.0f,   40,  25, null),
            sg(UnitTypes.minke,    SP_SEA_W,  5,  26, 2, 2, 2.5f,  120,  30, null),
            sg(UnitTypes.retusa,   SP_SEA_E,  6,  24, 2, 2, 2.5f,  100,  25, null),
            sg(UnitTypes.mace,     SP_SE,     6,  24, 2, 3, 2.5f,  100,  25, null),
            sg(UnitTypes.crawler,  SP_NE,     7,  22, 3, 5, 2.0f,   40,  15, null),
            sg(UnitTypes.atrax,    SP_W,      9,  28, 2, 3, 2.5f,  160,  35, null),
            sg(UnitTypes.risso,    SP_SEA_N, 10,  10, 1, 3, 999f,  240,   0, StatusEffects.overclock), // W10 Exam burst

            // === ACT 2 (W11-W30): Ruin expansion, W20 Spring Tide Exam, W21-22 breather, W30 Support Fleet ===
            sg(UnitTypes.nova,     SP_N,     12,  26, 2, 4, 2.0f,  180,  30, null),
            sg(UnitTypes.oxynoe,   SP_SEA_W, 13,  36, 2, 2, 3.0f,  180,  40, null),
            sg(UnitTypes.pulsar,   SP_NE,    14,  34, 2, 4, 2.5f,  200,  40, null),
            sg(UnitTypes.zenith,   SP_SE,    16,  42, 2, 2, 3.5f,  350,  50, null),
            sg(UnitTypes.bryde,    SP_SEA_E, 18,  46, 2, 2, 4.0f,  400,  60, null),
            sg(UnitTypes.fortress, SP_NW,    18,  44, 2, 2, 3.5f,  300,  50, null),
            // W20 fleet
            sg(UnitTypes.bryde,    SP_SEA_N, 20,  20, 1, 4, 999f,  600,   0, StatusEffects.overdrive),
            sg(UnitTypes.minke,    SP_SEA_W, 20,  20, 1, 2, 999f,  300,   0, null),
            sg(UnitTypes.minke,    SP_SEA_E, 20,  20, 1, 2, 999f,  300,   0, null),
            sg(UnitTypes.zenith,   SP_NE,    20,  20, 1, 4, 999f,  500,   0, null),
            sg(UnitTypes.fortress, SP_NW,    20,  20, 1, 3, 999f,  400,   0, null),
            // W23+ resumes after W21-22 breather
            sg(UnitTypes.quasar,   SP_SE,    23,  52, 2, 3, 3.5f,  350,  60, null),
            sg(UnitTypes.spiroct,  SP_W,     24,  52, 2, 3, 3.5f,  350,  60, null),
            sg(UnitTypes.spiroct,  SP_W,     54,  54, 1, 5, 999f, 2150,   0, null),
            sg(UnitTypes.mega,     SP_N,     26,  56, 3, 3, 4.0f,  500,  60, null),
            sg(UnitTypes.cyerce,   SP_SEA_N, 26,  52, 2, 2, 4.0f,  600,  80, null),
            sg(UnitTypes.cyerce,   SP_SEA_N, 54,  54, 1, 3, 999f, 2840,   0, null),
            sg(UnitTypes.cyerce,   SP_SEA_N, 56,  56, 1, 5, 999f, 3000,   0, null),
            sg(UnitTypes.cyerce,   SP_SEA_N, 58,  58, 1, 6, 999f, 3160,   0, null),
            // W30 Repair-Support Armada Theme Wave
            sg(UnitTypes.cyerce,   SP_SEA_E, 30,  30, 1, 3, 999f,  900,   0, null),
            sg(UnitTypes.mega,     SP_NW,    30,  30, 1, 4, 999f,  800,   0, null),
            sg(UnitTypes.bryde,    SP_SEA_W, 30,  30, 1, 3, 999f,  900,   0, StatusEffects.overclock),
            sg(UnitTypes.quasar,   SP_SE,    30,  30, 1, 4, 999f,  700,   0, null),

            // === ACT 3 (W31-W60): Air escalation, T4 elites, W40 & W60 Spring Tide Exams ===
            sg(UnitTypes.sei,      SP_SEA_N, 34,  68, 3, 1, 5.0f, 1200, 120, null),
            sg(UnitTypes.antumbra, SP_NE,    36,  51, 3, 1, 5.0f, 1200, 120, null),
            sg(UnitTypes.antumbra, SP_NE,    54,  54, 1, 1, 999f, 3360,   0, null),
            sg(UnitTypes.antumbra, SP_NE,    57,  63, 3, 2, 999f, 3720, 120, null),
            sg(UnitTypes.antumbra, SP_NE,    66,  72, 3, 3, 999f, 4800, 120, null),
            sg(UnitTypes.scepter,  SP_N,     38,  71, 3, 2, 5.0f, 1400, 120, null),
            sg(UnitTypes.scepter,  SP_N,     74,  74, 1, 3, 999f, 5720,   0, null),
            sg(UnitTypes.arkyid,   SP_W,     42,  76, 3, 2, 5.0f, 1400, 120, null),
            // W40 Air Escalation Spring Tide Exam
            sg(UnitTypes.antumbra, SP_NE,    40,  40, 1, 1, 999f, 2200,   0, StatusEffects.boss),
            sg(UnitTypes.antumbra, SP_NW,    40,  40, 1, 1, 999f, 2200,   0, StatusEffects.boss),
            sg(UnitTypes.sei,      SP_SEA_W, 40,  40, 1, 1, 999f, 2200,   0, StatusEffects.boss),
            sg(UnitTypes.sei,      SP_SEA_E, 40,  40, 1, 1, 999f, 2200,   0, StatusEffects.boss),
            sg(UnitTypes.zenith,   SP_N,     40,  40, 1, 6, 999f, 1000,   0, StatusEffects.overdrive),
            sg(UnitTypes.cyerce,   SP_SEA_N, 40,  40, 1, 3, 999f, 1200,   0, null),
            // W46+ heavy T4 + shield ships
            sg(UnitTypes.vela,     SP_SE,    46,  70, 4, 2, 5.5f, 1600, 140, null),
            sg(UnitTypes.vela,     SP_SE,    74,  74, 1, 2, 999f, 5520,   0, null),
            sg(UnitTypes.vela,     SP_SE,    78,  78, 1, 3, 999f, 6080,   0, null),
            sg(UnitTypes.aegires,  SP_SEA_E, 48,  84, 3, 1, 6.0f, 2000, 160, null),
            sg(UnitTypes.sei,      SP_SEA_W, 50,  72, 2, 2, 6.0f, 1800, 150, null),
            sg(UnitTypes.sei,      SP_SEA_W, 74,  76, 2, 3, 999f, 5400, 150, null),
            sg(UnitTypes.sei,      SP_SEA_W, 78,  82, 2, 4, 999f, 6000, 150, null),
            sg(UnitTypes.antumbra, SP_NW,    52,  52, 1, 2, 999f, 1800,   0, null),
            sg(UnitTypes.antumbra, SP_NW,    54,  54, 1, 1, 999f, 2100,   0, null),
            sg(UnitTypes.antumbra, SP_NW,    56,  62, 2, 2, 999f, 2400, 150, null),
            sg(UnitTypes.antumbra, SP_NW,    64,  72, 2, 3, 999f, 3600, 150, null),
            sg(UnitTypes.antumbra, SP_NW,    74,  74, 1, 2, 999f, 5100,   0, null),
            sg(UnitTypes.antumbra, SP_NW,    76,  76, 1, 3, 999f, 5400,   0, null),
            sg(UnitTypes.antumbra, SP_NW,    78,  84, 2, 4, 999f, 5700, 150, null),
            // W60 Archive Spring Tide Exam — First T5 Vanguards
            sg(UnitTypes.corvus,   SP_N,     60,  60, 1, 1, 999f, 3500,   0, StatusEffects.boss),
            sg(UnitTypes.corvus,   SP_SE,    60,  60, 1, 1, 999f, 3500,   0, StatusEffects.boss),
            sg(UnitTypes.omura,    SP_SEA_N, 60,  60, 1, 1, 999f, 3500,   0, StatusEffects.boss),
            sg(UnitTypes.omura,    SP_SEA_W, 60,  60, 1, 1, 999f, 3500,   0, StatusEffects.boss),
            sg(UnitTypes.aegires,  SP_SEA_E, 60,  60, 1, 2, 999f, 3000,   0, null),
            sg(UnitTypes.antumbra, SP_NE,    60,  60, 1, 2, 999f, 2800,   0, StatusEffects.overdrive),
            sg(UnitTypes.scepter,  SP_NW,    60,  60, 1, 2, 999f, 2600,   0, null),

            // === ACT 4 (W61-W89): Atomic States end-game siege, W75 Blackout Warning, W86-88 breather ===
            sg(UnitTypes.eclipse,  SP_NE,    64,  85, 3, 1, 6.0f, 3200, 220, null),
            sg(UnitTypes.omura,    SP_SEA_N, 65,  85, 3, 1, 6.0f, 3200, 220, null),
            sg(UnitTypes.reign,    SP_N,     66,  85, 3, 1, 6.0f, 3400, 220, null),
            sg(UnitTypes.toxopid,  SP_NW,    68,  85, 4, 1, 6.0f, 3400, 220, null),
            sg(UnitTypes.navanax,  SP_SEA_W, 70,  85, 4, 1, 6.0f, 3200, 220, null),
            sg(UnitTypes.corvus,   SP_SE,    72,  85, 4, 1, 6.0f, 3000, 200, null),
            // W75 Blackout Escalation Exam
            sg(UnitTypes.reign,    SP_N,     75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.reign,    SP_W,     75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.eclipse,  SP_NE,    75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.eclipse,  SP_NW,    75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.omura,    SP_SEA_N, 75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.omura,    SP_SEA_E, 75,  75, 1, 1, 999f, 5000,   0, StatusEffects.boss),
            sg(UnitTypes.toxopid,  SP_SE,    75,  75, 1, 2, 999f, 4500,   0, StatusEffects.overdrive),
            sg(UnitTypes.aegires,  SP_SEA_W, 75,  75, 1, 3, 999f, 4000,   0, null),
            // W86-W88 Pre-Boss Breather (light T4 harassment for rearming)
            sg(UnitTypes.antumbra, SP_NW,    86,  88, 1, 3, 4.0f, 3000, 100, null),
            sg(UnitTypes.sei,      SP_SEA_E, 86,  88, 1, 3, 4.0f, 3000, 100, null),
            sg(UnitTypes.aegires,  SP_SEA_N, 86,  88, 1, 2, 4.0f, 3000, 100, null),

            // === WAVE 90 FINAL BOSS: Spring Tide Reclamation Flagship Armada ===
            sg(UnitTypes.omura,    SP_SEA_N, 90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.omura,    SP_SEA_W, 90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.navanax,  SP_SEA_E, 90,  90, 1, 2, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.eclipse,  SP_NE,    90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.eclipse,  SP_NW,    90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.corvus,   SP_SE,    90,  90, 1, 2, 999f, 7000,   0, StatusEffects.boss),
            sg(UnitTypes.reign,    SP_N,     90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.reign,    SP_W,     90,  90, 1, 1, 999f, 8000,   0, StatusEffects.boss),
            sg(UnitTypes.toxopid,  SP_NW,    90,  90, 1, 1, 999f, 7500,   0, StatusEffects.boss),
            sg(UnitTypes.toxopid,  SP_NE,    90,  90, 1, 1, 999f, 7500,   0, StatusEffects.boss),
            sg(UnitTypes.aegires,  SP_SEA_N, 90,  90, 1, 2, 999f, 6000,   0, StatusEffects.overdrive),
            sg(UnitTypes.aegires,  SP_SEA_E, 90,  90, 1, 2, 999f, 6000,   0, StatusEffects.overdrive)
        );
        return r;
    }

    static void verifyBoundWaveSpawns(Rules r) {
        int totalSpawns = spawner.countSpawns();
        check(totalSpawns == SPAWNS.length + SEA_SPAWNS.length,
            "Expected " + (SPAWNS.length + SEA_SPAWNS.length) + " total spawns, got " + totalSpawns);
        for (SpawnGroup g : r.spawns) {
            check(!g.type.name.startsWith("dp-"), "DP unit in static spawns: " + g.type.name);
            check(g.spawn != -1, "Unbound SpawnGroup (would multiply across all " + totalSpawns + " spawns!): " + g.type.name);
            Tile st = world.tile(Point2.x(g.spawn), Point2.y(g.spawn));
            check(st != null && st.overlay() == Blocks.spawn,
                "SpawnGroup " + g.type.name + " bound to non-spawn tile (" + Point2.x(g.spawn) + "," + Point2.y(g.spawn) + ")");
            if (g.type.naval) {
                check(st.floor().isDeep(),
                    "Naval SpawnGroup " + g.type.name + " bound to non-deep tile (" + st.x + "," + st.y + ") floor=" + st.floor().name);
            } else if (!g.type.flying) {
                check(!st.floor().isDeep(),
                    "Ground SpawnGroup " + g.type.name + " bound to deep-water tile (" + st.x + "," + st.y + ")");
            }
        }
        // Audit real WaveSpawner-multiplied counts on key waves
        int[] checkW = {1, 4, 5, 10, 15, 20, 30, 40, 60, 75, 90};
        System.out.println("REAL BOUND WAVE AUDIT (" + r.spawns.size + " bound groups, 0 unbound):");
        for (int w : checkW) {
            int cnt = 0; double ehp = 0;
            for (SpawnGroup g : r.spawns) {
                int n = g.getSpawned(w - 1);
                if (n <= 0) continue;
                int mult = (g.spawn == -1) ? totalSpawns : 1;
                cnt += n * mult;
                ehp += n * mult * (g.type.health + g.getShield(w - 1));
            }
            System.out.printf("  REAL W%02d: units=%-3d ehp=%-9.0f%n", w, cnt, ehp);
            if (w == 1)  check(cnt == 3, "Expected W01 exactly 3 units, got " + cnt);
            if (w == 4)  check(cnt <= 16, "Expected W04 <= 16 units, got " + cnt);
            if (w == 5)  check(cnt <= 18, "Expected W05 <= 18 units, got " + cnt);
            if (w == 20) check(cnt <= 70, "Expected W20 <= 70 units, got " + cnt);
            if (w == 90) check(cnt <= 40, "Expected W90 <= 40 units, got " + cnt);
        }
    }

    // v160.8 offsets non-flying wave units by two tiles. The entire spawn ring and
    // the terrain collision box fit in the surrounding 5x5. Check after the terrain
    // processor finishes, since the editor's placeholder trees can differ in solidity.
    static void verifySpawnClearance(String tide) {
        for (SpawnGroup g : state.rules.spawns) {
            if (g.type.flying) continue;
            int x = Point2.x(g.spawn), y = Point2.y(g.spawn);
            var unit = g.type.create(state.rules.waveTeam);
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 2; dy++) {
                    Tile t = world.tile(x + dx, y + dy);
                    // Rounding points on the circle gives 16 possible center tiles.
                    // Corners can touch a hull without putting its center in deep water.
                    int d2 = dx * dx + dy * dy;
                    boolean landing = d2 == 2 || d2 == 4 || d2 == 5;
                    check(t != null && unit.canPass(t.x, t.y) &&
                          (!landing || (g.type.naval ? t.floor().isDeep() : !unit.canDrown() || !t.floor().isDeep())),
                        tide + " unsafe " + g.type.name + " spawn (" + x + "," + y + ") near " + t);
                }
            }
        }
        var waves = (LogicBuild)world.build(WP_X + 4, WP_Y);
        for (var ins : waves.executor.instructions) {
            if (!(ins instanceof LExecutor.SpawnUnitI spawn)) continue;
            // Reinforcements spawn at fixed coordinates. Air units may fly over trees.
            if (spawn.type.obj() instanceof mindustry.type.UnitType type) {
                check(!type.name.equals("dp-plantago"), "Enemy mining drones idle at the reef and prevent victory");
                if (type.flying) continue;
            }
            // Variable spawn coordinates have no useful value before their first wave or delivery.
            int[][] naval = switch (spawn.x.name) {
                case "dockX" -> new int[][]{{102, 120}, {98, 110}, {106, 110}};
                case "extraX" -> new int[][]{{40, 120}, {408, 120}};
                case "westX" -> new int[][]{{40, 120}, {32, 120}};
                default -> null;
            };
            if (naval != null) {
                for (var pos : naval) {
                    Tile water = world.tile(pos[0], pos[1]);
                    check(water != null && !water.solid() && water.floor().isDeep(),
                        tide + " unsafe naval spawn at " + water);
                }
                continue;
            }
            Tile t = world.tile((int)spawn.x.num(), (int)spawn.y.num());
            check(t != null && !t.solid(), tide + " blocked reinforcement spawn at " + t);
        }
        System.out.println("SPAWN CLEARANCE PASS: " + tide);
    }

    void verifyConnectivityAndCompliance() {
        int oreCount = 0, derelictCount = 0, spawnCount = 0, dpFloors = 0, dpProps = 0;
        var ores = new TreeMap<String, Integer>();
        for (Tile t : world.tiles) {
            if (t.floor().name.startsWith("dp-")) dpFloors++;
            if (t.block().name.startsWith("dp-")) dpProps++;
            check(!t.overlay().name.startsWith("dp-"), "DP overlay found: " + t.overlay().name);
            if (t.overlay().name.startsWith("ore-")) {
                oreCount++;
                ores.merge(t.overlay().name, 1, Integer::sum);
            }
            if (t.overlay() == Blocks.spawn) spawnCount++;
            if (t.build != null && t.build.team == Team.derelict && t.isCenter()) derelictCount++;
        }
        boolean directMap = verifyOnly && world.tile(11, 5).block() != Blocks.worldProcessor;
        check(directMap ? dpFloors == 13500 && dpProps == 1074 : dpFloors == 0 && dpProps == 0,
            "Unexpected terrain counts: " + dpFloors + " DP floors, " + dpProps + " DP blocks");
        check(spawnCount == SPAWNS.length + SEA_SPAWNS.length,
            "Expected " + (SPAWNS.length + SEA_SPAWNS.length) + " spawns, got " + spawnCount);
        for (int[] sp : SEA_SPAWNS) {
            Tile st = world.tile(sp[0], sp[1]);
            check(st.overlay() == Blocks.spawn && st.floor().isDeep(),
                "Deep-water naval spawn invalid at (" + sp[0] + "," + sp[1] + ")");
        }
        for (String req : new String[]{"ore-copper", "ore-lead", "ore-coal", "ore-titanium", "ore-thorium", "ore-scrap"}) {
            check(ores.getOrDefault(req, 0) >= 30, "Insufficient ore " + req + ": " + ores.getOrDefault(req, 0));
        }

        boolean[][] visited = new boolean[W][H];
        IntQueue q = new IntQueue();
        visited[CX][CY] = true;
        q.addLast(CX + CY * W);
        int[] dx4 = {1, -1, 0, 0};
        int[] dy4 = {0, 0, 1, -1};
        while (!q.isEmpty()) {
            int p = q.removeFirst();
            int x = p % W, y = p / W;
            for (int d = 0; d < 4; d++) {
                int nx = x + dx4[d], ny = y + dy4[d];
                if (nx < 0 || ny < 0 || nx >= W || ny >= H || visited[nx][ny]) continue;
                Tile nt = world.tile(nx, ny);
                boolean walkable = !nt.floor().isDeep() && (nt.block() == Blocks.air || nt.block() == Blocks.coreShard);
                if (walkable) {
                    visited[nx][ny] = true;
                    q.addLast(nx + ny * W);
                }
            }
        }
        check(visited[PIER_X][PIER_Y + 3], "South Pier not reachable from Central Concourse!");
        check(visited[NW_X + 4][NW_Y], "NW Thermal Station not reachable!");
        check(visited[SW_X][SW_Y + 7], "SW Drydock quay not reachable!");
        check(visited[NE_X][NE_Y], "NE Warp Gate not reachable!");
        check(visited[E_X][E_Y], "E Operator Relay not reachable!");
        check(visited[SE_X][SE_Y + 4], "SE Bastion not reachable!");
        for (int i = 0; i < SPAWNS.length; i++) {
            check(visited[SPAWNS[i][0]][SPAWNS[i][1]], "Spawn #" + i + " (" + SPAWNS[i][0] + "," + SPAWNS[i][1] + ") not reachable!");
        }

        int minDeepMargin = 999;
        for (int i = 0; i < W; i++) {
            for (int m = 0; m < 40; m++) {
                if (world.tile(i, m).floor() != fl("deep-water")) { minDeepMargin = Math.min(minDeepMargin, m); break; }
            }
            for (int m = 0; m < 40; m++) {
                if (world.tile(i, H - 1 - m).floor() != fl("deep-water")) { minDeepMargin = Math.min(minDeepMargin, m); break; }
            }
        }
        for (int j = 0; j < H; j++) {
            for (int m = 0; m < 40; m++) {
                if (world.tile(m, j).floor() != fl("deep-water")) { minDeepMargin = Math.min(minDeepMargin, m); break; }
            }
            for (int m = 0; m < 40; m++) {
                if (world.tile(W - 1 - m, j).floor() != fl("deep-water")) { minDeepMargin = Math.min(minDeepMargin, m); break; }
            }
        }
        check(minDeepMargin >= 20, "Deep water border too narrow: " + minDeepMargin);

        // Verify central 3x3 deploy berth + all 5 exact ruin ghost footprints are clear dry tiles!
        int[][] ghostChecks = {
            {CX - 1, CY - 1}, {CX, CY}, {CX + 1, CY + 1},
            {95, 324},
            {103, 143}, {104, 143}, {103, 144}, {104, 144},
            {338, 344}, {339, 344}, {338, 345}, {339, 345},
            {358, 224},
            {331, 112}
        };
        for (int[] gc : ghostChecks) {
            Tile gt = world.tile(gc[0], gc[1]);
            check(gt != null && gt.block() == Blocks.air && !gt.floor().isLiquid,
                "Ghost footprint blocked or wet at (" + gc[0] + "," + gc[1] + "): block=" +
                (gt == null ? "null" : gt.block().name) + " floor=" + (gt == null ? "null" : gt.floor().name));
        }

        System.out.println("VERIFY PASS: 448x448 terrain verified, spawns=" + spawnCount +
            ", derelicts=" + derelictCount + ", totalOreTiles=" + oreCount +
            ", ores=" + ores + ", minDeepMargin=" + minDeepMargin);
    }

    void loadExistingAndVerify() throws Exception {
        logic.reset();
        var reloaded = MapIO.createMap(mapOut, true);
        check(reloaded.width == W && reloaded.height == H, "Reload dimensions mismatch");
        world.loadMap(reloaded, reloaded.rules());
        state.rules = reloaded.rules();
        state.rules.waves = false;
        check(!world.isInvalidMap(), "Invalid DP-embedded map");
        check(state.data.getAllAssets().size > 700 && state.data.getMissingAssets().isEmpty(),
            "DP assets check failed: size=" + state.data.getAllAssets().size + " missing=" + state.data.getMissingAssets().size);
        check(content.block("dp-Yumu") != null && content.block("dp-warp-gate") != null && content.unit("dp-aleph") != null,
            "Expected DP content loaded from embedded pack");
        // Verify static tiles & spawns STILL have zero DP blocks/ores/units and 100% bound spawns!
        verifyConnectivityAndCompliance();
        verifyBoundWaveSpawns(reloaded.rules());
        // Populate sampleFord/sampleBar/totalTidalTiles for live tide assertions
        MemoryBuild ctrl = (MemoryBuild)world.build(WP_X, CELL_Y);
        int runCount = (int)memGet(ctrl, 0);
        totalTidalTiles = 0;
        for (int i = 0; i < runCount; i++) {
            MemoryBuild dc = (MemoryBuild)world.build(WP_X + 1 + (i / 512), CELL_Y);
            long packed = (long)memGet(dc, i % 512);
            int kind = (int)(packed & 1L);
            int len = (int)((packed >> 1) & 511L);
            int x0 = (int)((packed >> 10) & 511L);
            int y0 = (int)(packed >> 19);
            totalTidalTiles += len;
            if (kind == 0 && sampleFordX < 0) { sampleFordX = x0; sampleFordY = y0; }
            if (kind == 1 && sampleBarX < 0) {
                for (int dx = 0; dx < len; dx++) {
                    if (world.tile(x0 + dx, y0).overlay() != Blocks.air) { sampleBarX = x0 + dx; sampleBarY = y0; break; }
                }
            }
        }
        System.out.println("DP-EMBEDDED LOAD PASS: assets=" + state.data.getAllAssets().size +
            ", missing=0, staticDP=per variant, tidalTiles=" + totalTidalTiles);
    }

    void exportAndVerify() throws Exception {
        logic.reset();
        editor.beginEdit(W, H);
        editor.tags.put("name", "恒存城 · 地形初稿");
        editor.tags.put("author", "IliaryLS");
        editor.tags.put("description",
            "衰败文明遗迹环海生存地图《恒存城》地形初稿（448×448）。\n" +
            "南防波堤登岛、中心灯火主岛、五座半淹没旧文明遗迹岛礁与残破堤道。\n" +
            "纯原版静态地块（零 DP 建筑/矿物/单位），兼容地图站预览。");
        editor.tags.put("genfilters", "[]");

        editor.load(() -> buildTerrain());
        var survivalRules = buildSurvivalRules();
        state.rules = survivalRules;
        editor.tags.put("rules", JsonIO.write(survivalRules));
        verifyConnectivityAndCompliance();

        var created = editor.createMap(mapOut);
        created.tags.put("rules", JsonIO.write(survivalRules));
        MapIO.writeMap(mapOut, created, true);

        Pixmap preview = MapIO.generatePreview(world.tiles);
        Pixmap scaled = new Pixmap(W * 2, H * 2);
        scaled.draw(preview, 0, 0, W, H, 0, 0, W * 2, H * 2, false);
        PixmapIO.writePng(outDir.child("overview-minimap.png"), scaled);
        preview.dispose();
        scaled.dispose();

        logic.reset();
        var reloaded = MapIO.createMap(mapOut, true);
        check(reloaded.width == W && reloaded.height == H, "Reload dimensions mismatch");
        check(reloaded.filters().size == 0, "Expected 0 genfilters");
        world.loadMap(reloaded, reloaded.rules());
        state.rules = reloaded.rules();
        state.rules.waves = false;
        check(!world.isInvalidMap(), "Invalid map after round-trip");
        verifyConnectivityAndCompliance();
        verifyBoundWaveSpawns(reloaded.rules());
        check(reloaded.rules().winWave == 91 && reloaded.rules().spawns.size == 98 && reloaded.rules().lighting,
            "Unexpected survival rules/spawns: winWave=" + reloaded.rules().winWave + " lighting=" + reloaded.rules().lighting + " spawns=" + reloaded.rules().spawns.size);
        System.out.println("ROUND-TRIP PASS: " + mapOut.absolutePath() + " (90 calibrated vanilla waves, 98 bound spawn groups)");
    }

    void startPreview() {
        state.set(GameState.State.playing);
        var unit = UnitTypes.alpha.spawn(Team.sharded, CX * 8, CY * 8);
        player.team(Team.sharded);
        player.unit(unit);
        player.set(unit);
        player.locale = "zh_CN";
        player.add();
        Time.setDeltaProvider(() -> 1f);
        Core.settings.put("bloom", false);
        Core.settings.put("animatedwater", false);
        Core.settings.put("fog", false);
        Core.settings.put("pauseonminimize", false);
        state.rules.fog = false;
        state.rules.lighting = false;
    }

    void captureStep() throws Exception {
        View[] active = inHighTideCapture ? highTideViews : views;
        View v = active[shot];
        int elapsed = frame - shotStart;
        if (elapsed == 0) {
            player.unit().set(v.x * 8, v.y * 8);
            player.unit().snapInterpolation();
            player.set(player.unit());
        }
        float z = v.zoom;
        renderer.setScale(z);
        renderer.camerascale = z;
        Core.camera.position.set(v.x * 8, v.y * 8);
        Core.camera.resize(Core.graphics.getWidth() / z, Core.graphics.getHeight() / z);
        Core.camera.update();
        Time.delta = 1f;
        Core.assets.update();
        state.tick = frame++;
        logic.update();
        // Keep static terrain overview photographs unmasked and evenly lit
        if (state.rules.limitMapArea) {
            LExecutor.setMapArea(0, 0, W, H);
        }
        state.rules.lighting = false;
        renderer.draw();
        Draw.flush();
        if (elapsed >= 6) {
            View cur = v;
            if (cur.squareCrop) {
                int h = Core.graphics.getHeight();
                int xOff = (Core.graphics.getWidth() - h) / 2;
                Pixmap raw = ScreenUtils.getFrameBufferPixmap(xOff, 0, h, h);
                Pixmap flipped = raw.flipY();
                PixmapIO.writePng(outDir.child(cur.name + ".png"), flipped);
                raw.dispose();
                flipped.dispose();
            } else {
                ScreenUtils.saveScreenshot(outDir.child(cur.name + ".png"));
            }
            System.out.println("CAPTURE " + cur.name + ".png");
            shot++;
            shotStart = frame;
            if (shot >= active.length) {
                if (!inHighTideCapture) {
                    runLiveTideTransitionToHigh();
                    inHighTideCapture = true;
                    shot = 0;
                    shotStart = frame;
                } else {
                    verifyReturnToLowTide();
                    verifyStage = 1;
                }
            }
        }
    }

    void runLiveTideTransitionToHigh() {
        MemoryBuild ctrl = (MemoryBuild)world.build(WP_X, CELL_Y);
        check(ctrl != null, "Missing tide control world-cell");
        check(world.tile(sampleFordX, sampleFordY).floor() == fl("sand-water"), "Expected sand-water at low tide ford");
        check(world.tile(sampleBarX, sampleBarY).floor() == fl("sand-floor"), "Expected sand-floor at low tide sandbar");
        Block origBarOre = world.tile(sampleBarX, sampleBarY).overlay();
        check(origBarOre != Blocks.air, "Expected ore on sample sandbar tile");

        // Place a test sharded drill on the sandbar to verify high-tide submersion hazard
        Tile drillTile = world.tile(SANDBARS[0][0], SANDBARS[0][1]);
        drillTile.setBlock(Blocks.mechanicalDrill, Team.sharded, 0);
        float initialHp = drillTile.build.health;

        // The real tide processor follows the last wave spawned, even during preview without deployment.
        state.wave = 11; // W10
        int riseTicks = 0;
        for (int i = 0; i < 4000; i++) {
            Time.delta = 1f;
            state.tick = frame++;
            logic.update();
            riseTicks = i + 1;
            if (memGet(ctrl, 1) == 3) break;
        }
        LogicBuild dbgTideWp = (LogicBuild)world.build(WP_X, WP_Y);
        int dbgPc = dbgTideWp == null ? -1 : (int)dbgTideWp.executor.counter.num();
        check(memGet(ctrl, 1) == 3, "Tide WP did not reach HIGH_TIDE, state=" + memGet(ctrl, 1) +
            " wpCounter=" + dbgPc +
            " ins=" + (dbgTideWp != null && dbgPc >= 0 && dbgPc < dbgTideWp.executor.instructions.length ? dbgTideWp.executor.instructions[dbgPc].getClass().getSimpleName() : "?") +
            " added=" + (dbgTideWp != null && dbgTideWp.isAdded()) +
            " enabled=" + (dbgTideWp != null && dbgTideWp.enabled) +
            " eff=" + (dbgTideWp == null ? -1 : dbgTideWp.efficiency) +
            " acc=" + (dbgTideWp == null ? -1 : dbgTideWp.accumulator) +
            " ipt=" + (dbgTideWp == null ? -1 : dbgTideWp.ipt) +
            " allowUpd=" + (dbgTideWp != null && dbgTideWp.allowUpdate()) +
            " wave=" + (state.wave - 1) +
            " nextTideWave=" + memGet(ctrl, 3) +
            " frame=" + frame);
        check(riseTicks <= 2500, "Rising tide took too long: riseTicks=" + riseTicks);
        verifySpawnClearance("high");
        check((int)memGet(ctrl, 4) == totalTidalTiles, "Expected " + totalTidalTiles + " updated, got " + memGet(ctrl, 4));
        check(world.tile(sampleFordX, sampleFordY).floor() == fl("deep-water"), "Ford did not flood to deep-water");
        check(world.tile(sampleBarX, sampleBarY).floor() == fl("shallow-water"), "Sandbar did not flood to shallow-water");
        check(world.tile(sampleBarX, sampleBarY).overlay() == origBarOre, "Ore overlay lost during rising tide!");

        // Step extra ticks so submersion hazard scans through and hits the test drill
        for (int i = 0; i < 2000; i++) {
            Time.delta = 1f;
            state.tick = frame++;
            logic.update();
            if (memGet(ctrl, 5) >= 1) break;
        }
        check(memGet(ctrl, 5) >= 1, "Submersion hazard did not fire during HIGH_TIDE");
        check(drillTile.build == null || drillTile.build.health < initialHp, "Flooded drill did not take submersion damage");
        System.out.println("LIVE HIGH_TIDE PASS: tilesUpdated=" + (int)memGet(ctrl, 4) +
            ", riseTicks=" + riseTicks +
            ", hazardHits=" + (int)memGet(ctrl, 5) +
            ", drillHp=" + (drillTile.build == null ? 0 : drillTile.build.health) + "/" + initialHp);
        // Remove test drill before clean high-tide screenshot
        if (drillTile.build != null) drillTile.setBlock(Blocks.air);
    }

    void verifyReturnToLowTide() {
        MemoryBuild ctrl = (MemoryBuild)world.build(WP_X, CELL_Y);
        Block origBarOre = world.tile(sampleBarX, sampleBarY).overlay();
        // If DP is loaded, place two @dp-current-generator blocks on flooded high-tide tiles (ford deep-water + sandbar shallow-water)
        // and verify they survive high-tide submersion hazard (no damage underwater) AND are destroyed on ebb tide!
        Block curGen = content.block("dp-current-generator");
        Tile cgFordTile = world.tile(sampleFordX, sampleFordY);
        Tile cgBarTile = world.tile(sampleBarX, sampleBarY);
        if (curGen != null) {
            cgFordTile.setBlock(curGen, Team.sharded, 0);
            cgBarTile.setBlock(curGen, Team.sharded, 0);
            float fordHp0 = cgFordTile.build.health;
            float barHp0 = cgBarTile.build.health;
            // Let the high-tide hazard scan past both submerged current-generators.
            for (int i = 0; i < 1300; i++) {
                Time.delta = 1f;
                state.tick = frame++;
                logic.update();
            }
            check(cgFordTile.build != null && cgFordTile.build.health == fordHp0,
                "Underwater current-generator on ford took high-tide hazard damage!");
            check(cgBarTile.build != null && cgBarTile.build.health == barHp0,
                "Underwater current-generator on sandbar took high-tide hazard damage!");
        }
        state.wave = 15; // W14
        int fallTicks = 0;
        for (int i = 0; i < 4000; i++) {
            Time.delta = 1f;
            state.tick = frame++;
            logic.update();
            fallTicks = i + 1;
            if (memGet(ctrl, 1) == 0) break;
        }
        // Step 5 extra ticks so Building.update() finishes killing any zero-HP current-generators
        for (int i = 0; i < 5; i++) {
            Time.delta = 1f;
            state.tick = frame++;
            logic.update();
        }
        check(memGet(ctrl, 1) == 0, "Tide WP did not return to LOW_TIDE, state=" + memGet(ctrl, 1));
        check(fallTicks <= 2800, "Falling tide took too long: fallTicks=" + fallTicks);
        verifySpawnClearance("low");
        check(world.tile(sampleFordX, sampleFordY).floor() == fl("sand-water"), "Ford did not recede to sand-water");
        check(world.tile(sampleBarX, sampleBarY).floor() == fl("sand-floor"), "Sandbar did not recede to sand-floor");
        check(world.tile(sampleBarX, sampleBarY).overlay() == origBarOre, "Ore overlay lost during falling tide!");
        if (curGen != null) {
            check(cgFordTile.block() == Blocks.air && cgFordTile.build == null,
                "Exposed current-generator on receded ford was NOT destroyed! block=" + cgFordTile.block().name);
            check(cgBarTile.block() == Blocks.air && cgBarTile.build == null,
                "Exposed current-generator on receded sandbar was NOT destroyed! block=" + cgBarTile.block().name);
            check((int)memGet(ctrl, 6) >= 2, "Expected ebbDestroyed >= 2, got " + memGet(ctrl, 6));
            System.out.println("LIVE EBB CURRENT-GENERATOR DESTROY PASS: ebbDestroyed=" + (int)memGet(ctrl, 6));
        }
        System.out.println("LIVE LOW_TIDE RETURN PASS: tilesUpdated=" + (int)memGet(ctrl, 4) + ", fallTicks=" + fallTicks);
    }

    static void wirePower(Tile a, Tile b) {
        a.build.power.links.add(b.build.pos());
        b.build.power.links.add(a.build.pos());
        if (a.build.power.graph != b.build.power.graph) {
            a.build.power.graph.addGraph(b.build.power.graph);
        }
    }

    // Logic.update adds the SDL frame duration even with Time.delta fixed at 1.
    // Account for that addition so a slow screenshot cannot advance @tick by
    // hundreds of frames and make the next batch of simulated ticks go backwards.
    void stepTicks(int ticks, boolean drawEach) {
        for (int i = 0; i < ticks; i++) {
            Time.delta = 1f;
            Core.assets.update();
            float elapsed = Core.graphics.getDeltaTime() * 60f;
            state.tick = frame++ - (Float.isFinite(elapsed) ? (double)elapsed : 0d);
            logic.update();
            if (drawEach) {
                renderer.draw();
                Draw.flush();
            }
        }
    }

    // Instrument only the restore processor, leaving the engine's real instruction scheduler in charge.
    void verifyTerrainRate() {
        if (!(world.build(11, 5) instanceof LogicBuild terrain)) return;
        var program = terrain.executor.instructions;
        var original = program.clone();
        int[] writes = {0};
        for (int i = 0; i < program.length; i++) {
            if (program[i] instanceof LExecutor.SetBlockI write) {
                program[i] = exec -> {
                    writes[0]++;
                    write.run(exec);
                };
            }
        }
        int peak = 0, total = 0, ticks = 0;
        try {
            while (ticks < 1500 && terrain.executor.counter.num() != program.length - 1) {
                writes[0] = 0;
                stepTicks(1, false);
                peak = Math.max(peak, writes[0]);
                total += writes[0];
                ticks++;
            }
        } finally {
            System.arraycopy(original, 0, program, 0, program.length);
        }
        check(terrain.ipt == 256 && peak <= 24 && total == 14574 && ticks < 1500,
            "Unexpected terrain restore: ipt=" + terrain.ipt + " peak=" + peak + " total=" + total + " ticks=" + ticks);
        System.out.println("TERRAIN RATE PASS: peak=" + peak + " writes=" + total + " ticks=" + ticks);
    }

    void verifyDock(boolean delivered) {
        if (dockIds == null) return;
        check(state.rules.objectiveFlags.contains("ec_ocean_moored") &&
              state.rules.objectiveFlags.contains("ec_rsw") == delivered &&
              state.rules.objectiveFlags.contains("ec_ocean_fleet") == delivered, "Incorrect dock activation");
        var ships = Groups.unit.copy().select(u -> u.type == content.unit("dp-apex") || u.type == content.unit("dp-momentum"));
        check(ships.size == 3, "Wrong dock fleet size: " + ships.size);
        for (int i = 0; i < dockIds.length; i++) {
            int flag = 17941 + i, id = dockIds[i];
            var ship = ships.find(u -> delivered ? u.id == id : u.flag() == flag);
            check(ship != null && ship.type == content.unit(i == 0 ? "dp-apex" : "dp-momentum") &&
                  ship.team == (delivered ? Team.sharded : Team.derelict) &&
                  ship.hasEffect(StatusEffects.invincible) == !delivered &&
                  ship.hasEffect(StatusEffects.disarmed) == !delivered &&
                  ship.hasEffect(StatusEffects.unmoving) == !delivered, "Incorrect state at berth " + i);
            if (delivered) {
                check(ship.isCommandable() && ship.flag() == 0, "Ship still locked after power-up: " + id);
            } else {
                check(ship.tileX() == (i == 0 ? 102 : i == 1 ? 98 : 106) && ship.tileY() == (i == 0 ? 120 : 110),
                    "Ship moved before power-up: " + ship.id);
                dockIds[i] = ship.id;
            }
        }
        System.out.println("DOCK PASS: delivered=" + delivered);
    }

    // Only the first reinforcement on the selected side changes. The paired ship and
    // any second pair must still be vanilla, and the bonus counter counts all slots.
    void verifyTideShip(int wave, String name, mindustry.type.UnitType original, int pairs, boolean east) {
        state.wave = wave;
        state.wavetime = 30f;
        stepTicks(10, false);
        Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
        int before = (int)memGet(verifyCtrl, 18);
        state.wavetime = 1f;
        stepTicks(10, false);
        var ship = content.unit(name);
        check(state.wave == wave + 1 && memGet(verifyCtrl, 17) == wave &&
              memGet(verifyCtrl, 18) == before + 2 * pairs, "Wrong naval bonus count on W" + wave);
        boolean replaced = ship != original;
        check(ship != null && ship.naval && ship.isEnemy &&
              (!replaced || Groups.unit.count(u -> u.team == Team.crux && u.type == ship) == 1 &&
              Groups.unit.count(u -> u.team == Team.crux && u.type == ship && u.tileY() < 140 &&
                  (east ? u.tileX() > 388 && u.flag() == 17921 : u.tileX() < 60 && u.flag() == 17901)) == 1),
            "Missing or misrouted " + name + " on W" + wave);
        check(Groups.unit.count(u -> u.team == Team.crux && u.type == original && u.tileY() < 140 &&
                  (u.tileX() < 60 || u.tileX() > 388)) == 2 * pairs - (replaced ? 1 : 0),
            "Unexpected vanilla reinforcements on W" + wave);
        stepTicks(60, false);
        var fleet = Groups.unit.copy().select(u -> u.team == Team.crux && u.type.naval && u.type.isEnemy);
        float cruise = Float.MAX_VALUE;
        for (var u : fleet) cruise = Math.min(cruise, u.type.speed);
        for (var u : fleet) {
            check(Math.abs(u.speed() - cruise) < 0.0001f,
                "Mismatched deep-water speed on W" + wave + " for " + u.type.name + ": " + u.speed() + " vs " + cruise);
        }
        System.out.println("FLEET SPEED PASS W" + wave + ": " + fleet.size + " ships, " + cruise * 7.5f + " tiles/s");
        Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
    }

    static final String[] tideFlags = {"ec_tlow", "ec_trwarn", "ec_trise", "ec_thigh", "ec_tfwar", "ec_tfall"};
    static final String missionProbe = "Keep the current objective";

    void verifyClientTide(int phase) {
        // The connected client must be able to render from flags alone, even with stale world cells.
        for (int i = 0; i < tideFlags.length; i++) LExecutor.setFlag(tideFlags[i], i == phase);
        for (int i = 0; i < 45; i++) {
            stepTicks(1, false);
            check(missionProbe.equals(state.rules.mission), "Tide changed the mission during " + tideFlags[phase]);
        }
        checkTideMarkers(phase);
    }

    static void checkTideMarkers(int phase) {
        for (int i = 0; i < 15; i++) {
            var label = state.markers.get(5_700_000 + i);
            var arrow = state.markers.get(5_700_020 + i);
            var disc = state.markers.get(5_700_040 + i);
            var rim = state.markers.get(5_700_060 + i);
            String detail = tideFlags[phase] + " at site " + i;
            if (phase == 0 || phase == 3) {
                check(label == null && arrow == null && disc == null && rim == null, "Stale tide marker during " + detail);
                continue;
            }
            check(disc instanceof mindustry.game.MapObjectives.ShapeMarker base &&
                  rim instanceof mindustry.game.MapObjectives.ShapeMarker ring &&
                  base.radius > 0 && ring.radius > base.radius && base.minimap < 0 && ring.minimap < 0,
                "Missing or misplaced tide marker backing for " + detail);
            check(label instanceof mindustry.game.MapObjectives.TextMarker text &&
                  text.text != null && !text.text.isBlank() && text.fontSize > 0f && text.world >= 0,
                "Missing world label for " + detail);
            check(arrow instanceof mindustry.game.MapObjectives.ShapeMarker shape &&
                  shape.sides == 3 && shape.rotation == (phase < 3 ? 90f : 270f) && shape.world >= 0 && shape.minimap >= 0,
                "Missing or misdirected tide arrow for " + detail);
        }
    }

    void runVerifyStage() throws Exception {
        final float zLight = 1.75f;
        if (verifyStage == 1) {
            // Reload a 100% pristine map state so we test the REAL tick-0 opening experience
            logic.reset();
            var pristine = MapIO.createMap(mapOut, true);
            if (pristine.name().equals("恒存城 · 远海试验")) dockIds = new int[3];
            world.loadMap(pristine, pristine.rules());
            state.rules = pristine.rules();
            state.set(GameState.State.playing);
            var unit = UnitTypes.alpha.spawn(Team.sharded, PIER_X * 8f, PIER_Y * 8f);
            player.team(Team.sharded);
            player.unit(unit);
            player.set(unit);
            player.locale = "zh_CN";
            player.add();
            Time.setDeltaProvider(() -> 1f);
            Core.settings.put("bloom", false);
            Core.settings.put("animatedwater", false);
            Core.settings.put("fog", false);
            Core.settings.put("enablelight", true);
            state.rules.fog = false;
            state.rules.lighting = true;
            frame = 1;

            verifyCtrl = (MemoryBuild)world.build(WP_X, CELL_Y);
            check(verifyCtrl != null, "Missing control world-cell after pristine reload");

            // 1. Initial South Pier state: restricted mapArea (164,60,120,80), waves paused, dark ambient light
            renderer.setScale(1.65f);
            renderer.camerascale = 1.65f;
            Core.camera.position.set(PIER_X * 8f, PIER_Y * 8f);
            Core.camera.resize(Core.graphics.getWidth() / 1.65f, Core.graphics.getHeight() / 1.65f);
            Core.camera.update();
            stepTicks(12, true);
            check(Groups.unit.count(u -> u.type == content.unit("dp-apex") || u.type == content.unit("dp-momentum")) == 0,
                "Dock ships spawned inside the restricted opening");
            check(memGet(verifyCtrl, 10) == 0, "Expected openingPhase=0 at South Pier, got " + memGet(verifyCtrl, 10));
            check(!state.rules.waves, "Expected waves=false before plaza deploy");
            check(state.rules.limitMapArea && state.rules.limitX == 164 && state.rules.limitY == 60 &&
                  state.rules.limitWidth == 120 && state.rules.limitHeight == 80,
                  "Expected initial South Pier mapArea (164,60,120,80), got limit=" + state.rules.limitMapArea +
                  " (" + state.rules.limitX + "," + state.rules.limitY + "," + state.rules.limitWidth + "," + state.rules.limitHeight + ")");
            verifyDarkAlpha = state.rules.ambientLight.a;
            check(verifyDarkAlpha >= 0.70f, "Expected dark opening ambientLight.a >= 0.70, got " + verifyDarkAlpha);
            System.out.println("OPENING MAPAREA INIT PASS: limit=(" + state.rules.limitX + "," + state.rules.limitY + "," +
                state.rules.limitWidth + "," + state.rules.limitHeight + "), darkAlpha=" + verifyDarkAlpha);

            // Capture opening South Pier restricted mapArea bird's-eye preview
            renderer.setScale(0.251f);
            renderer.camerascale = 0.251f;
            Core.camera.position.set(CX * 8f, CY * 8f);
            Core.camera.resize(Core.graphics.getWidth() / 0.251f, Core.graphics.getHeight() / 0.251f);
            Core.camera.update();
            stepTicks(2, true);
            int hh = Core.graphics.getHeight();
            int xOff = (Core.graphics.getWidth() - hh) / 2;
            Pixmap rawArea = ScreenUtils.getFrameBufferPixmap(xOff, 0, hh, hh);
            Pixmap flipArea = rawArea.flipY();
            PixmapIO.writePng(outDir.child("opening-maparea.png"), flipArea);
            rawArea.dispose();
            flipArea.dispose();
            System.out.println("CAPTURE opening-maparea.png");
            renderer.setScale(1.65f);
            renderer.camerascale = 1.65f;
            Core.camera.position.set(PIER_X * 8f, PIER_Y * 8f);
            Core.camera.resize(Core.graphics.getWidth() / 1.65f, Core.graphics.getHeight() / 1.65f);
            Core.camera.update();

            // Wait 310 simulated ticks (5.17s of @time) so the 5-second incoming-call animation completes cleanly!
            stepTicks(300, false);
            stepTicks(10, true);

            // 2. Test Bridge Crossing: smooth mapArea expansion toward Main Island + trigger Bridge Title Card
            float zBridge = 1.65f;
            renderer.setScale(zBridge);
            renderer.camerascale = zBridge;
            Core.camera.resize(Core.graphics.getWidth() / zBridge, Core.graphics.getHeight() / zBridge);
            for (int i = 0; i < 42; i++) {
                float py = 122f + i * 0.9f;
                unit.set(PIER_X * 8f, py * 8f);
                unit.vel.set(0f, 1.2f);
                unit.snapInterpolation();
                player.set(unit);
                Core.camera.position.set(PIER_X * 8f, (py + 8f) * 8f);
                Core.camera.update();
                stepTicks(1, true);
            }
            check(state.rules.limitWidth > 120 && state.rules.limitWidth < 448,
                "Expected mapArea smoothly expanding on bridge, got limitWidth=" + state.rules.limitWidth);
            check(state.markers.size() >= 6, "Expected live title + adjutant markers on screen, got " + state.markers.size());
            // Return to SDL loop so FreeType incremental font texture updates upload before capturing screenshot!
            verifyStage = 2;
            return;
        }

        if (verifyStage == 2) {
            stepTicks(2, true);
            ScreenUtils.saveScreenshot(outDir.child("opening-title.png"));
            System.out.println("CAPTURE opening-title.png limit=(" + state.rules.limitX + "," + state.rules.limitY + "," +
                state.rules.limitWidth + "," + state.rules.limitHeight + ") markers=" + state.markers.size());

            // 3. Fly smoothly into Central Concourse BEFORE deploy: verify Main Island mapArea + dark ambient + @core-shard ghost + Adjutant HUD
            var unit = player.unit();
            for (int s = 1; s <= 24; s++) {
                float py = 160f + s * 2.5f;
                unit.set((CX - 6f) * 8f, py * 8f);
                unit.vel.set(0f, 1.0f);
                unit.snapInterpolation();
                player.set(unit);
                stepTicks(2, false);
            }
            unit.set((CX - 6f) * 8f, (CY - 6f) * 8f);
            unit.vel.set(0f, 0f);
            unit.snapInterpolation();
            player.set(unit);
            renderer.setScale(zLight);
            renderer.camerascale = zLight;
            Core.camera.position.set(CX * 8f, CY * 8f);
            Core.camera.resize(Core.graphics.getWidth() / zLight, Core.graphics.getHeight() / zLight);
            Core.camera.update();
            // Step 150 simulated ticks (2.5s of @time) so mapArea finishes expanding to Main Island AND Scene 3 typewriter completes!
            stepTicks(140, false);
            stepTicks(10, true);
            check(state.rules.limitWidth >= 220 && state.rules.limitWidth < 448,
                "Expected Main Island mapArea before deploy, got limitWidth=" + state.rules.limitWidth);
            verifyDarkAlpha = state.rules.ambientLight.a;
            check(verifyDarkAlpha >= 0.70f, "Expected ambientLight still dark >= 0.70 before deploy, got " + verifyDarkAlpha);
            verifyStage = 3;
            return;
        }

        if (verifyStage == 3) {
            stepTicks(2, true);
            ScreenUtils.saveScreenshot(outDir.child("lighting-dark.png"));
            ScreenUtils.saveScreenshot(outDir.child("guidance-deploy.png"));
            System.out.println("CAPTURE lighting-dark.png + guidance-deploy.png alpha=" + verifyDarkAlpha +
                " limit=(" + state.rules.limitX + "," + state.rules.limitY + "," + state.rules.limitWidth + "," + state.rules.limitHeight +
                ") markers=" + state.markers.size());

            // 4. Keep the original core alive through the wave timer test. Test forced removal in its own round.
            // 5. Central Concourse Deploy: MUST FIRST smoothly expand mapArea to 448x448 while STAYING DARK, THEN brighten + enable waves!
            world.tile(CX, CY).setBlock(Blocks.coreShard, Team.sharded, 0);
            stepTicks(12, true);
            check(memGet(verifyCtrl, 10) == 1, "Expected openingPhase=1 (EXPANDING_MAP) right after deploy, got " + memGet(verifyCtrl, 10));
            check(state.rules.limitMapArea && state.rules.limitWidth < 448,
                "Expected mapArea still smoothly expanding (width<448), got limit=" + state.rules.limitMapArea + " w=" + state.rules.limitWidth);
            check(!state.rules.waves, "Expected waves=false while mapArea is still expanding");
            check(memGet(verifyCtrl, 15) == 0 && state.rules.ambientLight.a >= 0.70f,
                "Expected ambient light to STAY DARK during mapArea expansion! litLevel=" + memGet(verifyCtrl, 15) + " alpha=" + state.rules.ambientLight.a);

            // Step until mapArea finishes smoothly expanding to full 448x448 -> Mindustry automatically sets limitMapArea=false -> openingPhase=2 -> WHITE FLASH + brighten + waves=true!
            for (int i = 0; i < 200; i++) {
                stepTicks(1, false);
                if (memGet(verifyCtrl, 10) == 2) break;
            }
            check(memGet(verifyCtrl, 10) == 2, "Host WP did not complete full-map reveal (openingPhase=2), got " + memGet(verifyCtrl, 10));
            check(!state.rules.limitMapArea,
                "Expected limitMapArea=false (full 448x448 unlocked) at openingPhase=2, got limit=" + state.rules.limitMapArea +
                " (" + state.rules.limitX + "," + state.rules.limitY + "," + state.rules.limitWidth + "," + state.rules.limitHeight + ")");
            check((int)memGet(verifyCtrl, 19) == 100, "Expected mapRevealPct=100, got " + memGet(verifyCtrl, 19));
            check(state.rules.waves, "Waves were not enabled after full-map reveal!");

            // Verify immediate bright ambient surge (alpha -> 0, ZERO light black-ring artifact!) + full-viewport cold-white flash quad!
            stepTicks(2, true);
            Color flashCol = state.rules.ambientLight.cpy();
            check((int)memGet(verifyCtrl, 20) == 1 && flashCol.a <= 0.12f,
                "Expected ambient bright surge (a<=0.12) + flashSeq=1 on town illumination, got seq=" +
                memGet(verifyCtrl, 20) + " amb=" + flashCol);
            ScreenUtils.saveScreenshot(outDir.child("lighting-flash.png"));
            System.out.println("CAPTURE lighting-flash.png flashSeq=" + (int)memGet(verifyCtrl, 20) + " surgeAmb=" + flashCol);

            // Step 70 ticks (~1.16s) so white flash dissolves and ambientLight smoothly settles to litLevel=1 (alpha ~ 0.56)
            stepTicks(70, false);
            stepTicks(2, true);
            check((int)memGet(verifyCtrl, 15) == 1, "Expected litLevel=1 after full-map reveal, got " + memGet(verifyCtrl, 15));
            check(state.rules.ambientLight.r < 0.25f && state.rules.ambientLight.a >= 0.48f && state.rules.ambientLight.a < verifyDarkAlpha - 0.12f,
                "Ambient light did not settle cleanly to litLevel=1 after white flash: " + state.rules.ambientLight);
            System.out.println("SMOOTH MAP REVEAL -> WHITE FLASH -> LIGHTING PASS: openPhase 0->1->2, litLevel=1, settledAmb=" +
                state.rules.ambientLight);

            // 6. Fly player to unrepaired NW Thermal Station to capture exact-gap @pulse-conduit holographic ghost + Adjutant HUD!
            var unit = player.unit();
            unit.set(103f * 8f, 326f * 8f);
            unit.vel.set(0f, 0f);
            unit.snapInterpolation();
            player.set(unit);
            float zRuin = 1.95f;
            renderer.setScale(zRuin);
            renderer.camerascale = zRuin;
            Core.camera.position.set(99f * 8f, 321f * 8f);
            Core.camera.resize(Core.graphics.getWidth() / zRuin, Core.graphics.getHeight() / zRuin);
            Core.camera.update();
            // Step 170 simulated ticks (2.83s of @time): 12 ticks debounce + 115 ticks typewriter -> full Chinese line displayed!
            stepTicks(160, false);
            stepTicks(10, true);
            verifyStage = 4;
            return;
        }

        if (verifyStage == 4) {
            stepTicks(2, true);
            ScreenUtils.saveScreenshot(outDir.child("guidance-nw-ruin.png"));
            System.out.println("CAPTURE guidance-nw-ruin.png markers=" + state.markers.size());

            // 7. Test ALL 5 Outer Ruin Islands via EXACT GAP-FILL REPAIRS + Progressive Ambient Illumination (litLevel 1 -> 6)
            world.tile(95, 324).setBlock(Blocks.pulseConduit, Team.sharded, 0);
            Tile swGap = world.tile(103, 143);
            swGap.setBlock(Blocks.powerNodeLarge, Team.sharded, 0);
            verifyDock(false);
            Tile swPs = world.tile(103, 145);
            swPs.setBlock(Blocks.powerSource, Team.sharded, 0);
            wirePower(swPs, swGap);
            Tile neGap = world.tile(338, 344);
            neGap.setBlock(Blocks.powerNodeLarge, Team.sharded, 0);
            Tile nePs = world.tile(338, 347);
            nePs.setBlock(Blocks.powerSource, Team.sharded, 0);
            wirePower(nePs, neGap);
            Tile eGap = world.tile(358, 224);
            eGap.setBlock(Blocks.powerNode, Team.sharded, 0);
            Tile ePs = world.tile(358, 226);
            ePs.setBlock(Blocks.powerSource, Team.sharded, 0);
            wirePower(ePs, eGap);
            world.tile(331, 112).setBlock(Blocks.titaniumConveyor, Team.sharded, 3);

            // Also power the Central Concourse illuminators for the illuminated screenshot
            Tile concoursePs = world.tile(CX - 11, CY - 13);
            concoursePs.setBlock(Blocks.powerSource, Team.sharded, 0);
            for (int[] lp : new int[][]{{CX - 13, CY - 13}, {CX + 13, CY - 13}, {CX - 13, CY + 13}, {CX + 13, CY + 13}}) {
                Tile lt = world.tile(lp[0], lp[1]);
                if (lt.build != null) {
                    lt.build.changeTeam(Team.sharded);
                    wirePower(concoursePs, lt);
                }
            }
            renderer.setScale(zLight);
            renderer.camerascale = zLight;
            Core.camera.position.set(CX * 8f, CY * 8f);
            Core.camera.resize(Core.graphics.getWidth() / zLight, Core.graphics.getHeight() / zLight);
            Core.camera.update();
            // Step up to 10 ticks so all 5 ruins finish activating and trigger the second white flash surge (seq=2)!
            for (int i = 0; i < 10; i++) {
                stepTicks(1, false);
                if ((int)memGet(verifyCtrl, 20) == 2) break;
            }
            Color fullFlash = state.rules.ambientLight.cpy();
            check((int)memGet(verifyCtrl, 20) == 2 && fullFlash.a <= 0.12f,
                "Expected full-city white flash surge (seq=2, a<=0.12), got seq=" + memGet(verifyCtrl, 20) + " amb=" + fullFlash);
            System.out.println("FULL-CITY WHITE FLASH SURGE PASS: seq=2 amb=" + fullFlash);
            // Step 110 ticks so white flash decays completely to crisp bright litLevel=6 (alpha ~ 0.11)
            stepTicks(110, false);
            stepTicks(10, true);
            verifyStage = 5;
            return;
        }

        if (verifyStage == 5) {
            stepTicks(2, true);
            verifyDock(true);
            check((int)memGet(verifyCtrl, 14) == 31, "Expected all 5 ruins repaired via exact gaps (mask=31), got " + (int)memGet(verifyCtrl, 14));
            check((int)memGet(verifyCtrl, 15) == 6, "Expected litLevel=6, got " + (int)memGet(verifyCtrl, 15));
            boolean dpLoaded = content.block("dp-warp-gate") != null;
            if (dpLoaded) {
                check((int)memGet(verifyCtrl, 16) == 1, "Expected dpActive=1 when DP pack is embedded");
                check(world.tile(NE_X, NE_Y).block() == content.block("dp-warp-gate"),
                    "Expected NE plinth upgraded to dp-warp-gate, got " + world.tile(NE_X, NE_Y).block().name);
                check(world.tile(E_X, E_Y).block() == content.block("dp-entangle-anchor"),
                    "Expected E relay upgraded to dp-entangle-anchor, got " + world.tile(E_X, E_Y).block().name);
                check(world.tile(320, 348).overlay() == content.block("dp-ore-doralia"),
                    "Expected dp-ore-doralia dynamically injected at (320,348)");
                System.out.println("LIVE DP INJECTION PASS: dp-ore-doralia + dp-warp-gate + dp-entangle-anchor + dp-Yumu verified!");
            } else {
                check(world.tile(NE_X, NE_Y).block() == Blocks.overdriveProjector, "NE Warp Gate vanilla fallback block not injected!");
            }
            float litAlpha = state.rules.ambientLight.a;
            check(litAlpha <= 0.16f && state.rules.ambientLight.r < 0.30f,
                "Expected settled bright ambientLight after full illumination, got " + state.rules.ambientLight);
            ScreenUtils.saveScreenshot(outDir.child("lighting-lit.png"));
            System.out.println("LIVE OPENING+RUINS+LIGHTING PASS: mask=31 (all 5 exact gaps), litLevel=6, alpha " + verifyDarkAlpha + " -> " + litAlpha);

            // 7b. Test Separate Eclipse-Shoals-Style Tactical Adjutant Broadcast WP (everlasting-broadcast-wp at (10,5))!
            // Move player back to Central Concourse and let any ruin-relit reaction finish so HUD is idle
            var unit = player.unit();
            unit.set((CX - 8f) * 8f, (CY - 6f) * 8f);
            unit.vel.set(0f, 0f);
            unit.snapInterpolation();
            player.set(unit);
            stepTicks(600, false); // Wait ~10s of @time so HUD closes cleanly to idle (visible == 0)
            // Keep the probe in range while the independent broadcast processor polls.
            var scout = UnitTypes.flare.spawn(Team.crux, (CX + 10f) * 8f, (CY + 8f) * 8f);
            scout.vel.set(0f, 0f);
            scout.apply(StatusEffects.unmoving, 600f);
            scout.apply(StatusEffects.invincible, 600f);
            scout.apply(StatusEffects.disarmed, 600f);
            LogicBuild storyWp = (LogicBuild)world.build(WP_X + 2, WP_Y);
            LogicBuild broadcast = (LogicBuild)world.build(WP_X + 6, WP_Y);
            for (int i = 0; i < 360; i++) {
                stepTicks(1, false);
                if (broadcast.executor.optionalVar("trackTarget").obj() == scout &&
                    storyWp.executor.optionalVar("extMode").num() == 1) break;
            }
            check(broadcast.executor.optionalVar("trackTarget").obj() == scout, "Broadcast missed the near-core probe");
            stepTicks(90, false);
            stepTicks(4, true);
            check(storyWp != null && storyWp.executor.optionalVar("extMode").num() == 1 && storyWp.executor.optionalVar("visible").num() == 1,
                "Expected external broadcast active on Adjutant HUD! extMode=" +
                (storyWp == null ? -1 : storyWp.executor.optionalVar("extMode").num()) +
                " visible=" + (storyWp == null ? -1 : storyWp.executor.optionalVar("visible").num()));
            verifyStage = 6;
            return;
        }

        if (verifyStage == 6) {
            stepTicks(2, true);
            ScreenUtils.saveScreenshot(outDir.child("guidance-broadcast.png"));
            System.out.println("LIVE ECLIPSE-SHOALS BROADCAST PASS + CAPTURE guidance-broadcast.png");

            // 8. Let the engine spawn each test wave and increment @waveNumber. W89 must not trigger victory.
            check(state.rules.winWave == 91, "The engine must finish after W90, at wave counter 91");
            check(!state.gameOver && state.rules.waves && state.rules.waveTimer, "The wave timer must be live before W20");
            if (verifyOnly) {
                // W10 mixes overclocked and ordinary risso.
                verifyTideShip(10, "risso", UnitTypes.risso, 1, false);
                verifyTideShip(12, "dp-wake", UnitTypes.risso, 1, false);
            }
            state.wave = 20;
            // Settle the simulated W19 first. Logic variables update before the engine advances the wave timer.
            state.wavetime = 30f;
            stepTicks(10, false);
            check(memGet(verifyCtrl, 17) == 19 && !state.rules.objectiveFlags.contains("ec_w20"),
                "The W20 milestone fired before the fleet arrived");
            Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            int before20 = (int)memGet(verifyCtrl, 18);
            state.wavetime = 1f;
            stepTicks(10, false);
            check(state.wave == 21 && (int)memGet(verifyCtrl, 17) == 20 && state.rules.objectiveFlags.contains("ec_w20"),
                "Wave 20 must drive both the wave processor and the host milestone");
            int wave20Bonus = (int)memGet(verifyCtrl, 18) - before20;
            check(wave20Bonus == 2, "Expected two additional ships on W20, got " + wave20Bonus);
            // Check assignments before the two southern reinforcements leave their spawn areas.
            int west = Groups.unit.count(u -> u.team == Team.crux && u.type.naval &&
                u.tileX() < 60 && u.flag() == 17901);
            int east = Groups.unit.count(u -> u.team == Team.crux && u.type.naval &&
                u.tileX() > 388 && u.flag() == (u.tileY() < 170 ? 17921 : 17922));
            int north = Groups.unit.count(u -> u.team == Team.crux && u.type.naval &&
                u.tileY() > 400 && u.flag() == 0);
            check(west == 3 && east == 9 && north == 4,
                "W20 naval routes (W/E/N): " + west + "/" + east + "/" + north);
            check(Groups.unit.count(u -> u.team == Team.crux && u.flag() >= 17901 && u.flag() <= 17935) == 12,
                "Only flank ships should have route flags");
            Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            // The optional offshore legs start after leaving the spawn areas. Check the live
            // wave processor switches wings without delaying either spawns or wave milestones.
            var fleet = ((LogicBuild)world.build(WP_X + 4, WP_Y)).executor;
            if (verifyOnly) verifyTideShip(21, "dp-flux", UnitTypes.minke, 1, true);
            for (int wave : new int[]{40, 74, 75, 76}) {
                if (verifyOnly && wave == 74) {
                    // W41 has no rule-spawned ships.
                    verifyTideShip(41, "bryde", UnitTypes.bryde, 2, false);
                    verifyTideShip(51, "dp-momentum", UnitTypes.bryde, 2, false);
                    verifyTideShip(71, "dp-apex", UnitTypes.sei, 2, false);
                    System.out.println("LIVE FOUR DP SHIPS PASS: W12/21/51/71");
                }
                state.wave = wave;
                state.wavetime = 1f;
                stepTicks(10, false);
                boolean eastWide = wave == 75;
                check(memGet(verifyCtrl, 17) == wave &&
                      fleet.optionalVar("westNext").num() == (eastWide ? 17902 : 17913) &&
                      fleet.optionalVar("eastNext").num() == (eastWide ? 17934 : 17923),
                    "Unexpected offshore routing for W" + wave);
                Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            }
            // Reproduce two positions observed under different spawn offsets. A ship that
            // slipped south of the west turn must keep going. North traffic passes the east pad.
            var throughReef = UnitTypes.sei.spawn(Team.crux, 67.29f * 8f, 260.02f * 8f);
            throughReef.flag(17915);
            var passingEast = UnitTypes.cyerce.spawn(Team.crux, 413.51f * 8f, 224.33f * 8f);
            stepTicks(6, false);
            check(throughReef.isAdded() && throughReef.flag() == 17903,
                "A ship already in the western channel turned back toward the queue");
            check(passingEast.isAdded() && passingEast.flag() == 0,
                "A passing northern ship was mistaken for an eastern spawn");
            throughReef.remove();
            passingEast.remove();
            state.wave = 89;
            state.wavetime = 30f;
            stepTicks(10, false);
            Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            state.wavetime = 1f;
            stepTicks(10, false);
            Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            stepTicks(125, false); // Also outlast the WaveSpawner spawning guard.
            check(state.wave == 90 && (int)memGet(verifyCtrl, 17) == 89 && !state.rules.objectiveFlags.contains("ec_w90"),
                "W89 must not announce or process W90");
            check(state.rules.waves && !state.gameOver && memGet(verifyCtrl, 13) == 0 && !state.rules.objectiveFlags.contains("ec_win"),
                "The map ended before the final fleet spawned");
            state.wavetime = 1f;
            stepTicks(10, false);
            check(state.wave == 91 && memGet(verifyCtrl, 17) == 90 && state.rules.objectiveFlags.contains("ec_w90"),
                "Missing W90 wave event or milestone");
            check(fleet.optionalVar("westNext").num() == 17902 && fleet.optionalVar("eastNext").num() == 17934 &&
                  Groups.unit.count(u -> u.team == Team.crux && u.flag() == 17922) == 4,
                "W90 should send the four eastern ships on the offshore route");
            int bosses = Groups.unit.count(u -> u.team == Team.crux && u.isBoss());
            check(bosses == 12 && Groups.unit.count(u -> u.team == Team.crux) == 16 &&
                  memGet(verifyCtrl, 13) == 0 && !state.gameOver && !state.rules.objectiveFlags.contains("ec_win"),
                "W90 must spawn bosses and withhold victory until they are gone");
            Groups.unit.each(u -> { if (u.team == Team.crux) u.remove(); });
            // An instant clear must wait for WaveSpawner. Add the short-lived echo near the end of the guard.
            stepTicks(100, false);
            check(spawner.isSpawning() && !state.gameOver && memGet(verifyCtrl, 13) == 0 &&
                  !state.rules.objectiveFlags.contains("ec_win"), "Victory during W90 spawn protection");
            for (String name : List.of("mega", "dp-glint", "dp-skim", "dp-skim-echo",
                    "dp-wake-sinking", "dp-flux-sinking", "dp-momentum-sinking", "dp-apex-sinking")) {
                if (!verifyOnly && name.endsWith("-sinking")) continue;
                var type = content.unit(name);
                check(type != null && !type.isEnemy, "Review the W90 enemy count filter for " + name);
                var leftover = type.spawn(Team.crux, 220f * 8f, 420f * 8f);
                leftover.apply(StatusEffects.disarmed, 60f);
                leftover.apply(StatusEffects.unmoving, 60f);
            }
            for (int i = 0; i < 25 && !state.gameOver; i++) {
                stepTicks(1, false);
                check((memGet(verifyCtrl, 13) == 1) == state.gameOver &&
                      state.rules.objectiveFlags.contains("ec_win") == state.gameOver,
                    "The W90 celebration and vanilla victory differed at tick " + state.tick);
            }
            check(state.rules.waves && state.gameOver && state.enemies == 0 && Team.sharded.core() != null &&
                  Groups.unit.count(u -> u.team == Team.crux && !u.isEnemy()) == (verifyOnly ? 8 : 4),
                "W90 must settle while all non-enemy units and sinking effects remain");
            System.out.println("LIVE WAVES+VICTORY PASS: wave20Bonus=" + wave20Bonus + ", W90 bosses=" + bosses + ", gameOver=true");

            // Forced deletion bypasses MCV preflight. The host can rebuild a missing core, but that does not
            // undo an engine defeat, so this checks only the repair and opening phase in an isolated round.
            logic.reset();
            var recoveryMap = MapIO.createMap(mapOut, true);
            world.loadMap(recoveryMap, recoveryMap.rules());
            state.rules = recoveryMap.rules();
            state.set(GameState.State.playing);
            var recoveryCtrl = (MemoryBuild)world.build(WP_X, CELL_Y);
            stepTicks(10, false);
            world.tile(PIER_X, PIER_Y).setBlock(Blocks.air);
            for (int i = 0; i < 140; i++) {
                stepTicks(1, false);
                if (world.tile(PIER_X, PIER_Y).block() == Blocks.coreShard) break;
            }
            check(world.tile(PIER_X, PIER_Y).block() == Blocks.coreShard, "Core recovery guard did not restore South Pier core!");
            stepTicks(10, false);
            check(memGet(recoveryCtrl, 10) == 0, "Core recovery must not trigger deployment");
            System.out.println("ISOLATED CORE REBUILD: pier core restored after forced deletion, engine gameOver=" + state.gameOver);

            // 9. Verify Off-Center Core Placement triggers full-map reveal + lighting + white flash (even NOT in central concourse!)
            logic.reset();
            var offMap = MapIO.createMap(mapOut, true);
            world.loadMap(offMap, offMap.rules());
            state.set(GameState.State.playing);
            var offCtrl = (MemoryBuild)world.build(WP_X, CELL_Y);
            stepTicks(10, false);
            check(memGet(offCtrl, 10) == 0, "Expected openingPhase=0 before off-center deploy, got " + memGet(offCtrl, 10));
            // Place a core far off-center (west yard 176, 200 — 54 tiles away from central concourse 224,224)
            world.tile(176, 200).setBlock(Blocks.coreShard, Team.sharded, 0);
            stepTicks(12, false);
            check(memGet(offCtrl, 10) == 1, "Off-center core placement did NOT trigger openingPhase=1! got " + memGet(offCtrl, 10));
            for (int i = 0; i < 220; i++) {
                stepTicks(1, false);
                if (memGet(offCtrl, 10) == 2) break;
            }
            check(memGet(offCtrl, 10) == 2, "Off-center core placement did NOT reach openingPhase=2! got " + memGet(offCtrl, 10));
            stepTicks(10, false);
            check((int)memGet(offCtrl, 20) == 1 && (int)memGet(offCtrl, 15) == 1,
                "Off-center core placement did NOT trigger lighting/flash! flashSeq=" + memGet(offCtrl, 20) + " litLevel=" + memGet(offCtrl, 15));
            System.out.println("LIVE OFF-CENTER CORE LIGHTING PASS: core=(176,200), openPhase=2, flashSeq=1, litLevel=1");

            // 10. Verify MCV Pack + Redeploy right back on South Pier (224, 92) ALSO triggers lighting!
            var alephType = content.unit("dp-aleph");
            if (alephType != null) {
                logic.reset();
                var mcvMap = MapIO.createMap(mapOut, true);
                world.loadMap(mcvMap, mcvMap.rules());
                state.set(GameState.State.playing);
                var mcvCtrl = (MemoryBuild)world.build(WP_X, CELL_Y);
                stepTicks(10, false);
                // Simulate packing South Pier core into MCV
                world.tile(PIER_X, PIER_Y).setBlock(Blocks.air);
                var mcvUnit = alephType.spawn(Team.sharded, PIER_X * 8f, PIER_Y * 8f);
                stepTicks(10, false);
                check(memGet(mcvCtrl, 10) == 0, "Packing into MCV must keep openingPhase=0, got " + memGet(mcvCtrl, 10));
                // Now unpack/place the core right back on South Pier (224, 92) (far from center!)
                mcvUnit.kill();
                world.tile(PIER_X, PIER_Y).setBlock(Blocks.coreShard, Team.sharded, 0);
                stepTicks(12, false);
                check(memGet(mcvCtrl, 10) == 1, "MCV redeploy on South Pier did NOT trigger openingPhase=1! got " + memGet(mcvCtrl, 10));
                for (int i = 0; i < 220; i++) {
                    stepTicks(1, false);
                    if (memGet(mcvCtrl, 10) == 2) break;
                }
                check(memGet(mcvCtrl, 10) == 2, "MCV redeploy on South Pier did NOT reach openingPhase=2! got " + memGet(mcvCtrl, 10));
                stepTicks(10, false);
                check((int)memGet(mcvCtrl, 20) == 1 && (int)memGet(mcvCtrl, 15) == 1,
                    "MCV redeploy on South Pier did NOT trigger lighting! flashSeq=" + memGet(mcvCtrl, 20) + " litLevel=" + memGet(mcvCtrl, 15));
                System.out.println("LIVE MCV-REDEPLOY-ANYWHERE LIGHTING PASS: core=(224,92), openPhase=2, flashSeq=1, litLevel=1");
            }

            // 11. Live WaveSpawner test: W01 spawns EXACTLY 3 Flares (zero multi-spawn explosion!), W03 spawns naval Risso ALIVE on deep water!
            logic.reset();
            var wMap = MapIO.createMap(mapOut, true);
            world.loadMap(wMap, wMap.rules());
            state.rules = wMap.rules();
            state.rules.waves = true;
            state.rules.limitMapArea = false;
            state.set(GameState.State.playing);
            Groups.unit.clear();
            state.wave = 1;
            spawner.spawnEnemies();
            int w1Crux = 0;
            for (var u : Groups.unit) if (u.team == Team.crux) w1Crux++;
            check(w1Crux == 3, "LIVE WaveSpawner W01 expected exactly 3 Flares (bound spawn), got " + w1Crux);
            Groups.unit.clear();
            state.wave = 3;
            spawner.spawnEnemies();
            int w3RissoInit = 0;
            int w3Total = 0;
            for (var u : Groups.unit) {
                if (u.team == Team.crux) {
                    w3Total++;
                    if (u.type == UnitTypes.risso) w3RissoInit++;
                }
            }
            check(w3RissoInit == 4 && w3Total == 7, "LIVE WaveSpawner W03 expected 4 Risso + 3 Flare = 7 total, got risso=" + w3RissoInit + " total=" + w3Total);
            for (int i = 0; i < 180; i++) {
                state.rules.waves = true;
                state.rules.limitMapArea = false;
                Time.delta = 1f;
                logic.update();
            }
            int w3RissoAlive = 0;
            for (var u : Groups.unit) if (u.team == Team.crux && u.type == UnitTypes.risso && !u.dead()) w3RissoAlive++;
            check(w3RissoAlive == 4, "Naval Risso died on land after spawn! alive=" + w3RissoAlive + "/4");
            System.out.println("LIVE WAVESPAWNER BOUND+NAVAL PASS: W01=" + w1Crux + " flares, W03=" + w3Total + " total (" + w3RissoAlive + "/4 risso alive on deep water)");

            // 12. LIVE MULTIPLAYER CLIENT SYNC TEST (Zero /sync, Stale/Zeroed cell1, Real @client == 1!)
            // 12a. Host-side capture: deploy core off-center on host -> verify host emits reliable TCP objectiveFlags & sync vars
            logic.reset();
            net.reset();
            var mpHostMap = MapIO.createMap(mapOut, true);
            world.loadMap(mpHostMap, mpHostMap.rules());
            state.rules = mpHostMap.rules();
            state.set(GameState.State.playing);
            stepTicks(10, false);
            check(!state.rules.objectiveFlags.contains("ec_open1") && !state.rules.objectiveFlags.contains("ec_open2"),
                "Host must start with ec_open1/ec_open2 unset");
            check(state.rules.objectiveFlags.contains("ec_tlow"), "Host tide WP must set ec_tlow=true at start");
            world.tile(176, 200).setBlock(Blocks.coreShard, Team.sharded, 0);
            for (int i = 0; i < 240; i++) {
                stepTicks(1, false);
                if (state.rules.objectiveFlags.contains("ec_open2") && state.rules.objectiveFlags.contains("ec_flash1")) break;
            }
            check(state.rules.objectiveFlags.contains("ec_open1"), "Host did not emit ec_open1 flag");
            check(state.rules.objectiveFlags.contains("ec_open2"), "Host did not emit ec_open2 flag");
            check(state.rules.objectiveFlags.contains("ec_flash1"), "Host did not emit ec_flash1 flag");
            LogicBuild mpHostWp = (LogicBuild)world.build(9, 5);
            double syncedDeployPos = mpHostWp.executor.optionalVar("deployPos").num();
            check((int)syncedDeployPos == ((176 << 10) | 200),
                "Host deployPos mismatch: expected " + ((176 << 10) | 200) + ", got " + (int)syncedDeployPos);

            // 12b. Connected Multiplayer Client (@client == 1) with STALE/ZEROED cell1 (no /sync!)
            logic.reset();
            var mpClientMap = MapIO.createMap(mapOut, true);
            world.loadMap(mpClientMap, mpClientMap.rules());
            state.rules = mpClientMap.rules();
            state.rules.waves = false;
            state.rules.lighting = true;
            state.set(GameState.State.playing);
            var cliUnit = UnitTypes.alpha.spawn(Team.sharded, (CX - 6f) * 8f, (CY - 6f) * 8f);
            player.team(Team.sharded);
            player.unit(cliUnit);
            player.set(cliUnit);
            player.locale = "zh_CN";
            player.add();
            renderer.setScale(zLight);
            renderer.camerascale = zLight;
            Core.camera.position.set(CX * 8f, CY * 8f);
            Core.camera.resize(Core.graphics.getWidth() / zLight, Core.graphics.getHeight() / zLight);
            Core.camera.update();
            // Switch Vars.net into REAL multiplayer client mode (@client == 1, net.client() == true)!
            net.setClientConnected();
            check(net.client() && !net.server(), "Failed to enter multiplayer client mode");
            MemoryBuild cliCtrl = (MemoryBuild)world.build(WP_X, CELL_Y);
            // Zero out shared state slots in client cell1 to simulate completely unsynced world-cell
            for (int s = 1; s <= 20; s++) memSet(cliCtrl, s, 0);
            LogicBuild cliStoryWp = (LogicBuild)world.build(6, 5);
            LogicBuild cliHostWp = (LogicBuild)world.build(9, 5);
            state.rules.mission = missionProbe;
            // Wait for 5s incoming-call intro on client (320 ticks)
            stepTicks(320, false);
            check(!state.rules.waves, "Client waves must stay false before ec_open2");
            check(state.rules.ambientLight.a >= 0.70f, "Client ambientLight must stay dark before ec_open2, got " + state.rules.ambientLight.a);
            check(world.tile(211, 211).build.team == Team.derelict, "Client plaza illuminator should start derelict");
            check(cliStoryWp.executor.optionalVar("connected").num() == 1, "Client Adjutant HUD did not finish connecting");

            // Deliver ONLY real server->client packets (SetFlag + SyncVariable) — NEVER touching cell1!
            LExecutor.syncVariable(cliHostWp, cliHostWp.executor.optionalVar("deployPos").id, syncedDeployPos);
            LExecutor.setFlag("ec_open1", true);
            stepTicks(10, false);
            check(memGet(cliCtrl, 10) == 0, "Sanity: client cell1[10] must remain stale 0");
            LExecutor.setFlag("ec_open2", true);
            LExecutor.setFlag("ec_flash1", true);
            stepTicks(3, false);
            // Immediate verification: waves=true, ambient flash surge <= 0.12, plaza illuminators -> sharded, story flash triggered!
            check(state.rules.waves, "Client did NOT enable waves on ec_open2 without /sync!");
            check(state.rules.ambientLight.a <= 0.15f, "Client did NOT trigger bright ambient flash on ec_open2! a=" + state.rules.ambientLight.a);
            check(world.tile(211, 211).build.team == Team.sharded && world.tile(237, 237).build.team == Team.sharded,
                "Client plaza illuminators did NOT flip to @sharded without /sync!");
            // Step 70 ticks so ambient settles to litLevel=1 (~0.56) and story-wp debounces into Scene 20
            stepTicks(70, false);
            check(state.rules.ambientLight.a >= 0.48f && state.rules.ambientLight.a <= 0.62f,
                "Client ambientLight did not settle to litLevel=1 (~0.56), got " + state.rules.ambientLight.a);
            check((int)cliStoryWp.executor.optionalVar("lastFlashSeq").num() == 1,
                "Client story-wp did NOT trigger white flash quad! lastFlashSeq=" + cliStoryWp.executor.optionalVar("lastFlashSeq").num());
            check((int)cliStoryWp.executor.optionalVar("scene").num() == 20,
                "Client story-wp did NOT trigger Scene 20 (grid lit) without /sync! scene=" + cliStoryWp.executor.optionalVar("scene").num());
            check(memGet(cliCtrl, 10) == 0 && memGet(cliCtrl, 20) == 0, "Sanity: client cell1 stayed 0 throughout!");

            // Deliver NW ruin repair flag ec_rnw -> client flips NW ruin buildings to @sharded, brightens ambient, triggers Scene 10!
            check(world.tile(NW_X, NW_Y).build.team == Team.derelict, "Client NW thermal-generator should start derelict");
            LExecutor.setFlag("ec_rnw", true);
            stepTicks(30, false);
            check(world.tile(NW_X, NW_Y).build.team == Team.sharded, "Client NW ruin did NOT flip to @sharded without /sync!");
            check(state.rules.ambientLight.a < 0.50f, "Client ambientLight did not brighten for litLevel=2, got " + state.rules.ambientLight.a);
            check((int)cliStoryWp.executor.optionalVar("scene").num() == 10,
                "Client story-wp did NOT trigger Scene 10 (NW ruin relit) without /sync! scene=" + cliStoryWp.executor.optionalVar("scene").num());

            // Stable W8, W9 warning, W10 rise, W10..12 high, W13 warning, W14 fall, then stable low.
            for (int phase : new int[]{0, 1, 2, 3, 4, 5, 0}) verifyClientTide(phase);
            check(memGet(cliCtrl, 1) == 0 && memGet(cliCtrl, 10) == 0, "Client wrote to shared tide or opening state");

            // Verify broadcast-wp activates on client without /sync when an enemy approaches a core!
            world.tile(CX, CY).setBlock(Blocks.coreShard, Team.sharded, 0);
            stepTicks(500, false); // Let Scene 10 close to idle
            var cliEnemy = UnitTypes.flare.spawn(Team.crux, (CX + 8f) * 8f, (CY + 8f) * 8f);
            cliEnemy.vel.set(0f, 0f);
            stepTicks(60, false);
            check((int)cliStoryWp.executor.optionalVar("extMode").num() == 1,
                "Client broadcast-wp did NOT fire without /sync! extMode=" + cliStoryWp.executor.optionalVar("extMode").num());

            // Victory triggers the local celebration but leaves engine settlement enabled.
            LExecutor.setFlag("ec_win", true);
            stepTicks(30, false);
            check(state.rules.waves, "Client disabled waves on ec_win");
            check((int)cliStoryWp.executor.optionalVar("scene").num() == 19,
                "Client story-wp did NOT trigger Scene 19 (victory)! scene=" + cliStoryWp.executor.optionalVar("scene").num());
            System.out.println("LIVE MULTIPLAYER CLIENT SYNC PASS: open, flash, repair, 15 tide markers, mission preserved, broadcast, victory scene");

            // 12c. Join during a later rising warning. Show the current markers without replaying old scenes.
            net.reset();
            logic.reset();
            var lateMap = MapIO.createMap(mapOut, true);
            world.loadMap(lateMap, lateMap.rules());
            state.rules = lateMap.rules();
            state.rules.waves = false;
            state.rules.lighting = true;
            state.rules.objectiveFlags.add("ec_open1");
            state.rules.objectiveFlags.add("ec_open2");
            state.rules.objectiveFlags.add("ec_flash1");
            state.rules.objectiveFlags.add("ec_rnw");
            state.rules.objectiveFlags.add("ec_trwarn");
            state.rules.objectiveFlags.add("ec_w40");
            state.rules.mission = missionProbe;
            state.set(GameState.State.playing);
            var lateUnit = UnitTypes.alpha.spawn(Team.sharded, (CX - 6f) * 8f, (CY - 6f) * 8f);
            player.team(Team.sharded);
            player.unit(lateUnit);
            player.set(lateUnit);
            player.locale = "zh_CN";
            player.add();
            net.setClientConnected();
            LogicBuild lateStoryWp = (LogicBuild)world.build(6, 5);
            stepTicks(45, false);
            checkTideMarkers(1);
            check(missionProbe.equals(state.rules.mission), "Late join tide markers replaced the mission");
            check(state.rules.waves, "Late joiner did not sync waves=true");
            check(state.rules.ambientLight.a >= 0.42f && state.rules.ambientLight.a <= 0.52f,
                "Late joiner ambientLight should start directly at litLevel=2 (~0.47) without dark flash, got " + state.rules.ambientLight.a);
            check((int)lateStoryWp.executor.optionalVar("connected").num() == 1, "Late joiner should skip incoming call");
            check((int)lateStoryWp.executor.optionalVar("visible").num() == 0,
                "Late joiner should NOT replay stale scenes! scene=" + lateStoryWp.executor.optionalVar("scene").num());
            check((int)lateStoryWp.executor.optionalVar("lastFlashSeq").num() == 1, "Late joiner should NOT replay old white flash");
            net.reset();
            System.out.println("LIVE MULTIPLAYER LATE-JOINER PASS: waves=true, settled litLevel=2 alpha=" + state.rules.ambientLight.a + ", zero stale scene/flash replay!");
            System.exit(0);
        }
    }

    @Override
    public void update() {
        if (!clientLoaded) {
            super.update();
            return;
        }
        try {
            if (frame == 0) {
                if (verifyOnly) {
                    loadExistingAndVerify();
                } else {
                    exportAndVerify();
                }
                if (!renderPreview) System.exit(0);
                startPreview();
                frame = 1;
                if (verifyOnly) verifyTerrainRate();
                shotStart = frame;
                return;
            }
            if (verifyStage > 0) {
                runVerifyStage();
                return;
            }
            captureStep();
        } catch (Throwable err) {
            err.printStackTrace();
            System.exit(1);
        }
    }
}

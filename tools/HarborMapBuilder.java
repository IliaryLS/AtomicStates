import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.SwitchBlock.SwitchBuild;
import mindustry.world.blocks.power.LightBlock.LightBuild;
import mindustry.world.blocks.environment.Floor;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

import static mindustry.Vars.*;

/**
 * Generates AtomicStates Harbor v2.0 (448x448 multiplayer blueprint research, PvP & archive map):
 *   1. Direct DP map:  C-原子物态-避风港.raw.msav
 *   2. WP-replace map: C-避风港-世处替换版.raw.msav (0 static dp-* tiles; UTF-16 string RLE decoder!)
 *
 * v2.0 Architecture:
 *   - ZERO world-message blocks & ZERO large-logic-display blocks (pure Marker HUD & holographic UI!)
 *   - NW P1..P4: 4-Team PvP Arena (Teams 2/3/5/6), mirror-symmetric 72x72 bays with NE
 *   - NE C1..C4: 4-Bay Private Isolated Blueprint Core Area (Teams 10/11/12/13),
 *                indestructible cores, 1-player exclusive lock, floor-tint illuminators, Marker UI
 *   - SW B1..B4: 4 General Research Bays (Team 1) + native vanilla remove-wall/remove-ore sandbox palette
 *   - W/E:       256-tile Cross-Map Harbor (40x40 deep-water basin) & Long-Range Pad
 *   - N:         Inland dp-hot-spring lagoon, ONE 12x12 Doralia growth observation plot,
 *                and deepwater-moated dp-activated-doralia containment bay (HUB ecology gate default OFF)
 *   - S:         8 blank numbered archive gallery plinths (#01..#08)
 *   - SE:        4-Lane DP Weapon Firing Range with pure Marker Live DPS HUD & clickable UI buttons
 *   - HUB:       Grand sanctuary dais, holographic Marker parameter console (11 Archive rules),
 *                and illuminator-driven ambient lighting controller
 */
public class HarborMapBuilder extends ClientLauncher {
    static final int W = 448, H = 448;
    static final int BIAS = 0x0100; // BMP safe offset: avoids 0x0000, \n, \r, ", \, surrogates

    static Fi seedMap, scriptsDir, outDirect, outWp;
    boolean ran = false;

    public static void main(String[] args) {
        seedMap    = new Fi(args[0]);
        scriptsDir = new Fi(args[1]);
        outDirect  = new Fi(args[2]);
        outWp      = new Fi(args[3]);
        var cfg = new SdlConfig();
        cfg.width = 320; cfg.height = 240;
        cfg.disableAudio = true; cfg.initialVisible = false;
        new SdlApplication(new HarborMapBuilder(), cfg);
    }

    static double hash2(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >> 13)) * 1274126177;
        return ((h ^ (h >> 16)) & 0x7fffffff) / (double) 0x7fffffff;
    }

    static double smoothNoise(double x, double y, int seed) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        double fx = x - x0, fy = y - y0;
        double u = fx * fx * (3 - 2 * fx), v = fy * fy * (3 - 2 * fy);
        double a = hash2(x0, y0, seed), b = hash2(x0 + 1, y0, seed);
        double c = hash2(x0, y0 + 1, seed), d = hash2(x0 + 1, y0 + 1, seed);
        return a + (b - a) * u + (c - a) * v + (a - b - c + d) * u * v;
    }

    static Floor fl(String name) {
        Block b = content.block(name);
        if (!(b instanceof Floor f)) throw new RuntimeException("Missing floor: " + name);
        return f;
    }

    static Block blk(String name) {
        Block b = content.block(name);
        if (b == null) throw new RuntimeException("Missing block: " + name);
        return b;
    }

    static void setFloorRect(int x0, int y0, int x1, int y1, Floor f) {
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                Tile t = world.tile(x, y);
                if (t != null) t.setFloor(f);
            }
        }
    }

    static void setBayFloorWithGrid(int x0, int y0, int x1, int y1, Floor base, Floor grid) {
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                Tile t = world.tile(x, y);
                if (t != null) t.setFloor((x % 8 == 0 && y % 8 == 0) ? grid : base);
            }
        }
    }

    static void setRim(int x0, int y0, int x1, int y1, Floor rim) {
        for (int x = x0 - 1; x <= x1 + 1; x++) {
            world.tile(x, y0 - 1).setFloor(rim);
            world.tile(x, y1 + 1).setFloor(rim);
        }
        for (int y = y0 - 1; y <= y1 + 1; y++) {
            world.tile(x0 - 1, y).setFloor(rim);
            world.tile(x1 + 1, y).setFloor(rim);
        }
    }

    static LogicLink link(String name, Tile target) {
        return new LogicLink(target.x, target.y, name, true);
    }

    static void placeWp(int x, int y, Team team, String code, List<LogicLink> links) {
        Tile t = world.tile(x, y);
        t.setBlock(Blocks.worldProcessor, team, 0);
        if (t.build instanceof LogicBuild lb) {
            Seq<LogicLink> seq = new Seq<>();
            for (LogicLink l : links) {
                seq.add(new LogicLink(l.x, l.y, l.name, true));
            }
            lb.updateCode(code, false, null);
            lb.links = seq;
            lb.updateCode(code, false, null);
            if (lb.executor.instructions.length == 0 && !code.isBlank()) {
                try {
                    mindustry.logic.LAssembler.assemble(code, true);
                } catch (Throwable ex) {
                    System.err.println("ASSEMBLE ERROR at (" + x + "," + y + "): " + ex.getMessage());
                }
                throw new RuntimeException("WP failed to compile at (" + x + "," + y + ")!\nFirst line: " + code.split("\n")[0]);
            }
        }
    }

    static SwitchBuild placeSwitch(int x, int y, Team team, boolean initial) {
        Tile t = world.tile(x, y);
        t.setBlock(Blocks.worldSwitch, team, 0);
        SwitchBuild sb = (SwitchBuild) t.build;
        sb.enabled = initial;
        return sb;
    }

    static LightBuild placeIlluminator(int x, int y, Team team, int rgba) {
        Tile t = world.tile(x, y);
        t.setBlock(Blocks.illuminator, team, 0);
        LightBuild lb = (LightBuild) t.build;
        lb.color = rgba;
        return lb;
    }

    static String readScript(String name) {
        return scriptsDir.child(name).readString("UTF-8");
    }

    static String patchTeamRange(String code, int minT, int maxT, boolean patchMcvOffset) {
        String out = code
            .replaceAll("(?m)^set min\\.team \\d+\\s*$", "set min.team " + minT)
            .replaceAll("(?m)^set max\\.team \\d+\\s*$", "set max.team " + maxT)
            .replaceAll("(?m)^set minTeam \\d+\\s*$", "set minTeam " + minT)
            .replaceAll("(?m)^set maxTeam \\d+\\s*$", "set maxTeam " + maxT);
        if (patchMcvOffset) {
            out = out.replace("op sub team.offset i.team 1", "op sub team.offset i.team min.team");
        }
        return out;
    }

    static String wrapEcologyWithGate(String ecoCode) {
        String patched = patchTeamRange(ecoCode, 1, 13, false);
        String marker = "L_43:\n";
        if (!patched.contains(marker)) throw new RuntimeException("Cannot find L_43: in doralia-ecology-wp.mlog");
        String gate =
            "L_43:\n" +
            "jump L_eco_gate_wait strictEqual cell1 null\n" +
            "read eco.on cell1 0\n" +
            "jump L_eco_gate_wait notEqual eco.on 1\n" +
            "jump L_eco_gate_go always 0 0\n" +
            "L_eco_gate_wait:\n" +
            "wait 0.3\n" +
            "jump L_43 always 0 0\n" +
            "L_eco_gate_go:\n";
        return patched.replace(marker, gate);
    }

    static Rules makeHarborRules() {
        Rules r = new Rules();
        r.infiniteResources = true;
        r.waves = false;
        r.pvp = false;
        r.attackMode = false;
        r.editor = false;
        r.enemyCoreBuildRadius = 1f;
        r.lighting = false;
        r.fog = false;
        r.coreIncinerates = true;
        r.canGameOver = false;
        r.buildSpeedMultiplier = 5f;
        r.damageExplosions = true;
        r.fire = true;
        r.logicUnitBuild = true;
        r.unitCap = 64;
        return r;
    }

    static StringMap makeTags(boolean isWp) {
        StringMap tags = new StringMap();
        tags.put("genfilters", "[]");
        tags.put("name", isWp ? "[#8abcd1]原子[#ffb6c1]物态[white]——[#c0ceff]避风港(世处版)" : "[#8abcd1]原子[#ffb6c1]物态[white]——[#c0ceff]避风港");
        tags.put("author", "Iliary & AtomicStates");
        tags.put("description",
            "[#8abcd1]原子物态 · 避风港 v2.0（448×448 多人研究/PvP/蓝图档案馆）[]\n" +
            "· 西北 P1~P4：4 队 PvP 区（红2/紫3/蓝5/瘤6，进区自动切队，出区自动回黄1）\n" +
            "· 东北 C1~C4：4 座单人独占隔离蓝图区（10~13 队，不可摧毁核心，独占防挤，底色照明灯）\n" +
            "· 西南 B1~B4：通用研究舱（内置沙盒地块/矿脉/原版擦墙擦矿工具）\n" +
            "· 中央广场：全息 Marker 规则控制台（11 项系数 + 照明灯调环境光）\n" +
            "· 北区：温泉热源池 + 单块多诺自然生长观察区 + 活化多诺隔离舱\n" +
            "· 南区：8 座空白归档展台（#01~#08） | 东南：4 道武器靶场（纯 Marker DPS 遥测屏）" +
            (isWp ? "\n[accent]世处替换版：0 静态 DP 地块，UTF-16 字符串 RLE 开局无损还原[]" : ""));
        return tags;
    }

    // ---- UTF-16 RLE Encoder ----
    record Run(int kind, int x0, int y, int len) {}

    static final java.util.Map<String, Integer> FLOOR_KINDS = java.util.Map.of(
        "dp-hot-spring", 0,
        "dp-weathered-paving", 1,
        "dp-overgrown-plaza", 2,
        "dp-submerged-tile", 3,
        "dp-weathered-deck", 4
    );
    static final java.util.Map<String, Integer> ORE_KINDS = java.util.Map.of(
        "dp-ore-doralia", 5,
        "dp-ore-doralia-normal", 6,
        "dp-ore-doralia-poor", 7,
        "dp-ore-doralia-trace", 8
    );
    static final java.util.Map<String, Integer> BLOCK_KINDS = java.util.Map.ofEntries(
        java.util.Map.entry("dp-ruined-parapet", 9),
        java.util.Map.entry("dp-coastal-tree", 10),
        java.util.Map.entry("dp-blossom-tree", 11),
        java.util.Map.entry("dp-ruin-flowers", 12),
        java.util.Map.entry("dp-wild-tuft", 13),
        java.util.Map.entry("dp-activated-doralia", 14),
        java.util.Map.entry("dp-AtomicStates", 15),
        java.util.Map.entry("dp-Yumu", 16),
        java.util.Map.entry("dp-Yumu-working", 17),
        java.util.Map.entry("dp-Yumu-blinking", 18),
        java.util.Map.entry("dp-Yumu-gracias", 19),
        java.util.Map.entry("dp-core-marine", 20),
        java.util.Map.entry("dp-crystal-thorium-wall", 21)
    );

    static void addRunList(List<Run> runs, int kind, int x0, int y, int totalLen) {
        int cur = x0, rem = totalLen;
        while (rem > 0) {
            int chunk = Math.min(rem, 63);
            runs.add(new Run(kind, cur, y, chunk));
            cur += chunk;
            rem -= chunk;
        }
    }

    static String buildUtf16DecoderChunk(List<Run> runs, int chunkId, int maxCharsPerStr) {
        StringBuilder sb = new StringBuilder();
        sb.append("setrate 1000\n");
        sb.append("jump L_done equal @client 1\n");
        sb.append("jump L_done strictEqual @dp-hot-spring null\n");

        int strIdx = 0;
        int pos = 0;
        while (pos < runs.size()) {
            int end = Math.min(pos + (maxCharsPerStr / 2), runs.size());
            StringBuilder lit = new StringBuilder();
            for (int i = pos; i < end; i++) {
                Run r = runs.get(i);
                int v0 = (r.x0 & 511) | ((r.kind & 63) << 9);
                int v1 = (r.y & 511) | ((r.len & 63) << 9);
                char c0 = (char) (BIAS + v0);
                char c1 = (char) (BIAS + v1);
                if (c0 == '\n' || c0 == '\r' || c0 == '"' || c0 == '\\' || Character.isSurrogate(c0))
                    throw new RuntimeException("Unsafe char c0: " + (int) c0);
                if (c1 == '\n' || c1 == '\r' || c1 == '"' || c1 == '\\' || Character.isSurrogate(c1))
                    throw new RuntimeException("Unsafe char c1: " + (int) c1);
                lit.append(c0).append(c1);
            }
            int charLen = lit.length();
            String lbl = "L_s" + chunkId + "_" + strIdx;
            String var = "d" + strIdx;
            sb.append("set ").append(var).append(" \"").append(lit).append("\"\n");
            sb.append("set n ").append(charLen).append("\n");
            sb.append("set i 0\n");
            sb.append(lbl).append(":\n");
            sb.append("jump ").append(lbl).append("_e greaterThanEq i n\n");
            sb.append("read a ").append(var).append(" i\n");
            sb.append("op add i i 1\n");
            sb.append("read b ").append(var).append(" i\n");
            sb.append("op add i i 1\n");
            sb.append("op sub a a 256\n");
            sb.append("op sub b b 256\n");
            sb.append("op and x0 a 511\n");
            sb.append("op shr k a 9\n");
            sb.append("op and y b 511\n");
            sb.append("op shr ln b 9\n");
            sb.append("op add x1 x0 ln\n");
            sb.append("set x x0\n");
            sb.append("set tm @derelict\n");
            sb.append("jump ").append(lbl).append("_f0 equal k 0\n");
            sb.append("jump ").append(lbl).append("_f1 equal k 1\n");
            sb.append("jump ").append(lbl).append("_f2 equal k 2\n");
            sb.append("jump ").append(lbl).append("_f3 equal k 3\n");
            sb.append("jump ").append(lbl).append("_f4 equal k 4\n");
            sb.append("jump ").append(lbl).append("_o5 equal k 5\n");
            sb.append("jump ").append(lbl).append("_o6 equal k 6\n");
            sb.append("jump ").append(lbl).append("_o7 equal k 7\n");
            sb.append("jump ").append(lbl).append("_o8 equal k 8\n");
            sb.append("jump ").append(lbl).append("_b9 equal k 9\n");
            sb.append("jump ").append(lbl).append("_b10 equal k 10\n");
            sb.append("jump ").append(lbl).append("_b11 equal k 11\n");
            sb.append("jump ").append(lbl).append("_b12 equal k 12\n");
            sb.append("jump ").append(lbl).append("_b13 equal k 13\n");
            sb.append("jump ").append(lbl).append("_b14 equal k 14\n");
            sb.append("jump ").append(lbl).append("_b15 equal k 15\n");
            sb.append("jump ").append(lbl).append("_b16 equal k 16\n");
            sb.append("jump ").append(lbl).append("_b17 equal k 17\n");
            sb.append("jump ").append(lbl).append("_b18 equal k 18\n");
            sb.append("jump ").append(lbl).append("_b19 equal k 19\n");
            sb.append("jump ").append(lbl).append("_b20 equal k 20\n");
            sb.append("set tgt @dp-crystal-thorium-wall\n");
            sb.append("set tm @crux\n");
            sb.append("jump ").append(lbl).append("_wb always 0 0\n");
            sb.append(lbl).append("_b20:\n");
            sb.append("set tgt @dp-core-marine\n");
            sb.append("set tm 13\n");
            sb.append("jump ").append(lbl).append("_wb always 0 0\n");
            String[][] fTbl = {
                {"0","@dp-hot-spring"}, {"1","@dp-weathered-paving"}, {"2","@dp-overgrown-plaza"},
                {"3","@dp-submerged-tile"}, {"4","@dp-weathered-deck"}
            };
            for (String[] p : fTbl) {
                sb.append(lbl).append("_f").append(p[0]).append(":\nset tgt ").append(p[1]).append("\njump ").append(lbl).append("_wf always 0 0\n");
            }
            sb.append(lbl).append("_wf:\nsetblock floor tgt x y @derelict 0\nop add x x 1\njump ").append(lbl).append("_wf lessThan x x1\njump ").append(lbl).append(" always 0 0\n");

            String[][] oTbl = {
                {"5","@dp-ore-doralia"}, {"6","@dp-ore-doralia-normal"},
                {"7","@dp-ore-doralia-poor"}, {"8","@dp-ore-doralia-trace"}
            };
            for (String[] p : oTbl) {
                sb.append(lbl).append("_o").append(p[0]).append(":\nset tgt ").append(p[1]).append("\njump ").append(lbl).append("_wo always 0 0\n");
            }
            sb.append(lbl).append("_wo:\nsetblock ore tgt x y @derelict 0\nop add x x 1\njump ").append(lbl).append("_wo lessThan x x1\njump ").append(lbl).append(" always 0 0\n");

            String[][] bTbl = {
                {"9","@dp-ruined-parapet","@derelict"},
                {"10","@dp-coastal-tree","@derelict"},
                {"11","@dp-blossom-tree","@derelict"},
                {"12","@dp-ruin-flowers","@derelict"},
                {"13","@dp-wild-tuft","@derelict"},
                {"14","@dp-activated-doralia","@green"},
                {"15","@dp-AtomicStates","@sharded"},
                {"16","@dp-Yumu","@sharded"},
                {"17","@dp-Yumu-working","@sharded"},
                {"18","@dp-Yumu-blinking","@sharded"},
                {"19","@dp-Yumu-gracias","@sharded"}
            };
            for (String[] p : bTbl) {
                sb.append(lbl).append("_b").append(p[0]).append(":\nset tgt ").append(p[1]).append("\nset tm ").append(p[2]).append("\njump ").append(lbl).append("_wb always 0 0\n");
            }
            sb.append(lbl).append("_wb:\nsetblock block tgt x y tm 0\nop add x x 1\njump ").append(lbl).append("_wb lessThan x x1\njump ").append(lbl).append(" always 0 0\n");
            sb.append(lbl).append("_e:\n");

            pos = end;
            strIdx++;
        }
        sb.append("L_done:\nstop\n");
        return sb.toString();
    }

    static int compressedSize(String code) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(new DeflaterOutputStream(baos))) {
            byte[] b = code.getBytes(StandardCharsets.UTF_8);
            dos.write(1);
            dos.writeInt(b.length);
            dos.write(b);
            dos.writeInt(0);
        }
        return baos.size();
    }

    void buildWorld() {
        world.resize(W, H);
        Floor deepWater     = fl("deep-water");
        Floor water         = fl("shallow-water");
        Floor sandWater     = fl("sand-water");
        Floor darksandWater = fl("darksand-water");
        Floor sand          = fl("sand-floor");
        Floor darksand      = fl("darksand");
        Floor basalt        = fl("basalt");
        Floor stone         = fl("stone");
        Floor shale         = fl("shale");
        Floor dacite        = fl("dacite");
        Floor carbonStone   = fl("carbon-stone");
        Floor moss          = fl("moss");
        Floor grass         = fl("grass");
        Floor darkPanel1    = fl("dark-panel-1");
        Floor darkPanel2    = fl("dark-panel-2");
        Floor darkPanel3    = fl("dark-panel-3");
        Floor metalFloor    = fl("metal-floor");
        Floor metalFloor2   = fl("metal-floor-2");
        Floor metalFloor4   = fl("metal-floor-4");
        Floor metalFloor5   = fl("metal-floor-5");
        Floor metal1        = fl("metal-tiles-1");
        Floor metal4        = fl("metal-tiles-4");
        Floor metal7        = fl("metal-tiles-7");
        Floor metal8        = fl("metal-tiles-8");
        Floor metal9        = fl("metal-tiles-9");
        Floor metal12       = fl("metal-tiles-12");
        Floor metal13       = fl("metal-tiles-13");
        Floor tar           = fl("tar");
        Floor paving        = fl("dp-weathered-paving");
        Floor plaza         = fl("dp-overgrown-plaza");
        Floor submerged     = fl("dp-submerged-tile");
        Floor deck          = fl("dp-weathered-deck");
        Floor hotSpring     = fl("dp-hot-spring");

        Block parapet    = blk("dp-ruined-parapet");
        Block coastTree  = blk("dp-coastal-tree");
        Block blossTree  = blk("dp-blossom-tree");
        Block whiteTree  = blk("white-tree");
        Block flowers    = blk("dp-ruin-flowers");
        Block tuft       = blk("dp-wild-tuft");
        Block boulder    = blk("boulder");
        Block basBoulder = blk("basalt-boulder");
        Block actDor     = blk("dp-activated-doralia");
        Block oreRich    = blk("dp-ore-doralia");
        Block oreNorm    = blk("dp-ore-doralia-normal");
        Block orePoor    = blk("dp-ore-doralia-poor");
        Block oreTrace   = blk("dp-ore-doralia-trace");
        Block signAS     = blk("dp-AtomicStates");
        Block yumu0      = blk("dp-Yumu");
        Block yumuW      = blk("dp-Yumu-working");
        Block yumuB      = blk("dp-Yumu-blinking");
        Block yumuG      = blk("dp-Yumu-gracias");
        Block coreMarine = blk("dp-core-marine");

        // 1. Wipe entire 448x448 world (world.resize does NOT clear tiles when seedMap is already 448x448!)
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                Tile t = world.tile(x, y);
                t.setBlock(Blocks.air);
                t.setOverlay(Blocks.air);
                t.setFloor(deepWater);
            }
        }

        // 2. Refined Multi-Tier Coastal Architecture (vanilla + DP heritage)
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double dx = Math.max(0, Math.max(16 - x, x - 431));
                double dy = Math.max(0, Math.max(16 - y, y - 431));
                double distOut = Math.hypot(dx, dy);
                double n1 = smoothNoise(x * 0.10, y * 0.10, 11);
                double n2 = smoothNoise(x * 0.22, y * 0.22, 29);
                double n3 = smoothNoise(x * 0.06, y * 0.06, 53);
                double warp = distOut + (n1 - 0.5) * 6.5;
                Tile t = world.tile(x, y);

                if (distOut == 0) {
                    // Grand inner walkways: weathered paving + organic overgrown/moss clusters
                    double m = n1 * 0.6 + n2 * 0.4;
                    if (m > 0.72 && n3 > 0.55) t.setFloor(grass);
                    else if (m > 0.57) t.setFloor(plaza);
                    else t.setFloor(paving);
                } else if (warp < 3.5) {
                    // Rocky heritage quay rim
                    if (n3 > 0.66) t.setFloor(dacite);
                    else if (n1 > 0.58) t.setFloor(stone);
                    else if (n2 > 0.54) t.setFloor(plaza);
                    else t.setFloor(paving);
                } else if (warp < 5.8) {
                    // Coastal sand, basalt outcrops & wooden decks
                    if (n3 < 0.34) t.setFloor(basalt);
                    else if (n1 > 0.55) t.setFloor(deck);
                    else if (n2 > 0.45) t.setFloor(sand);
                    else t.setFloor(darksand);
                } else if (warp < 8.0) {
                    // Submerged steps & shoals
                    if (n1 > 0.56) t.setFloor(submerged);
                    else if (n2 > 0.48) t.setFloor(sandWater);
                    else t.setFloor(darksandWater);
                } else if (warp < 11.2) {
                    t.setFloor(water);
                } else {
                    t.setFloor(deepWater);
                }
            }
        }

        // Outer-ring flora, boulders, and ruined parapet accents (avoid hidden vaults)
        for (int y = 4; y < H - 4; y++) {
            for (int x = 4; x < W - 4; x++) {
                boolean onRing = (x < 17 || x >= 431 || y < 17 || y >= 431);
                if (!onRing) continue;
                if (y <= 16 && (x <= 16 || x >= 432)) continue;
                Tile t = world.tile(x, y);
                Floor f = t.floor();
                if (f == deepWater || f == water || f == sandWater || f == darksandWater || f == submerged) continue;
                double r = hash2(x, y, 77);
                if ((f == basalt || f == stone || f == dacite) && r < 0.045) {
                    t.setBlock(f == basalt ? basBoulder : boulder, Team.derelict, 0);
                } else if (f == paving || f == plaza || f == grass || f == moss) {
                    if (r > 0.966 && x >= 6 && x <= 441 && y >= 6 && y <= 441) {
                        t.setBlock(r > 0.986 ? blossTree : (r > 0.976 ? whiteTree : coastTree), Team.derelict, 0);
                    } else if (r > 0.928) {
                        t.setBlock(r > 0.948 ? flowers : tuft, Team.derelict, 0);
                    } else if (r < 0.018 && (x < 15 || x > 432 || y < 15 || y > 432)) {
                        t.setBlock(parapet, Team.derelict, 0);
                    }
                }
            }
        }

        // Architectural promenade spines along N-S and E-W avenues
        setFloorRect(222, 17, 226, 430, metalFloor2);
        setFloorRect(17, 222, 430, 226, metalFloor2);
        for (int x = 18; x <= 429; x++) {
            world.tile(x, 221).setFloor(metal1);
            world.tile(x, 227).setFloor(metal1);
        }
        for (int y = 18; y <= 429; y++) {
            world.tile(221, y).setFloor(metal1);
            world.tile(227, y).setFloor(metal1);
        }

        // 3. SW 4x 72x72 General Research Bays (B1..B4, Team 1)
        int[][] swBays = {
            {20, 100, 91, 171}, {100, 100, 171, 171},
            {20, 20, 91, 91},   {100, 20, 171, 91}
        };
        List<LogicLink> clearLinks = new ArrayList<>();
        for (int[] b : swBays) {
            setRim(b[0], b[1], b[2], b[3], metal1);
            setBayFloorWithGrid(b[0], b[1], b[2], b[3], darkPanel3, darkPanel2);
            int sx = b[2] + 2;
            int sy = (b[1] + b[3]) / 2;
            placeSwitch(sx, sy, Team.sharded, false);
            clearLinks.add(link("switch" + (clearLinks.size() + 1), world.tile(sx, sy)));
        }

        // 4. NW 4-Team PvP Arena (P1..P4 = Teams 2, 3, 5, 6 — mirror-symmetric with NE!)
        int[][] pvpBays = {
            {20, 356, 91, 427, 2},   // P1 crux
            {100, 356, 171, 427, 3}, // P2 malis
            {20, 276, 91, 347, 5},   // P3 blue
            {100, 276, 171, 347, 6}, // P4 neoplastic
        };
        for (int[] pb : pvpBays) {
            int x0 = pb[0], y0 = pb[1], x1 = pb[2], y1 = pb[3], tid = pb[4];
            int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
            setRim(x0, y0, x1, y1, metal4);
            setBayFloorWithGrid(x0, y0, x1, y1, darkPanel3, darkPanel2);
            world.tile(cx, cy).setBlock(Blocks.coreFoundation, Team.get(tid), 0);
        }
        placeSwitch(173, 351, Team.sharded, false);
        placeWp(6, 2, Team.sharded, readScript("harbor-pvp-wp.mlog"), List.of(
            link("switch1", world.tile(173, 351))
        ));

        // 5. NE 4-Bay Private Isolated Blueprint Core Area (C1..C4 = Teams 10, 11, 12, 13)
        int[][] coreBays = {
            {276, 356, 347, 427, 10, 0}, // C1 Indigo (shard)
            {356, 356, 427, 427, 11, 1}, // C2 Amber (foundation)
            {276, 276, 347, 347, 12, 2}, // C3 Violet (nucleus)
            {356, 276, 427, 347, 13, 3}, // C4 Emerald (dp-core-marine on 4x4 water)
        };
        String[] coreCols = {"%6063d9", "%bf5c09", "%6818a3", "%3ab651"};
        String coreTpl = readScript("harbor-core-bay-wp.mlog");
        for (int i = 0; i < coreBays.length; i++) {
            int[] cb = coreBays[i];
            int x0 = cb[0], y0 = cb[1], x1 = cb[2], y1 = cb[3];
            int tid = cb[4], initTier = cb[5];
            Team team = Team.get(tid);
            int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;

            setRim(x0, y0, x1, y1, metal8);
            setBayFloorWithGrid(x0, y0, x1, y1, darkPanel3, darkPanel2);
            world.tile(x0 - 2, y0 - 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x1 + 2, y0 - 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x0 - 2, y1 + 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x1 + 2, y1 + 2).setBlock(parapet, Team.derelict, 0);

            if (initTier == 0) world.tile(cx, cy).setBlock(Blocks.coreShard, team, 0);
            else if (initTier == 1) world.tile(cx, cy).setBlock(Blocks.coreFoundation, team, 0);
            else if (initTier == 2) world.tile(cx, cy).setBlock(Blocks.coreNucleus, team, 0);
            else {
                setFloorRect(cx - 1, cy - 1, cx + 2, cy + 2, water);
                world.tile(cx, cy).setBlock(coreMarine, team, 0);
            }

            // Personal floor-tint illuminator (starts transparent alpha=00)
            LightBuild tintLight = placeIlluminator(cx, y1 + 2, team, 0x00000000);
            // Single edge-triggered anti-accident clear switch
            SwitchBuild clrSw = placeSwitch(x0 + 6, y0 - 2, Team.sharded, false);

            String bayCode = coreTpl
                .replace("__BAY_IDX__", String.valueOf(i))
                .replace("__BAY_TEAM__", String.valueOf(tid))
                .replace("__BAY_COLOR__", coreCols[i])
                .replace("__BAY_X0__", String.valueOf(x0))
                .replace("__BAY_Y0__", String.valueOf(y0))
                .replace("__BAY_X1__", String.valueOf(x1))
                .replace("__BAY_Y1__", String.valueOf(y1))
                .replace("__BAY_CX__", String.valueOf(cx))
                .replace("__BAY_CY__", String.valueOf(cy))
                .replace("__BAY_INIT_TIER__", String.valueOf(initTier));
            placeWp(x0 + 4, y0 - 2, team, bayCode, List.of(
                link("illuminator1", tintLight.tile),
                link("switch1", clrSw.tile)
            ));
        }

        // 6. W Cross-Map Harbor (20..171, 180..267) & E Long-Range Pad (276..427, 180..267)
        setRim(20, 180, 171, 267, metal4);
        setBayFloorWithGrid(20, 180, 171, 267, darkPanel3, darkPanel2);
        setFloorRect(24, 204, 63, 243, deepWater);
        for (int x = 23; x <= 64; x++) {
            world.tile(x, 203).setFloor(deck);
            world.tile(x, 244).setFloor(deck);
        }
        for (int y = 203; y <= 244; y++) {
            world.tile(23, y).setFloor(deck);
            world.tile(64, y).setFloor(deck);
        }
        placeSwitch(173, 224, Team.sharded, false);
        clearLinks.add(link("switch5", world.tile(173, 224)));

        setRim(276, 180, 427, 267, metal4);
        setBayFloorWithGrid(276, 180, 427, 267, darkPanel3, darkPanel2);
        // Subtle landing crosshairs in E pad
        for (int x = 336; x <= 368; x++) world.tile(x, 224).setFloor(metalFloor4);
        for (int y = 208; y <= 240; y++) world.tile(352, y).setFloor(metalFloor4);
        placeSwitch(274, 224, Team.sharded, false);
        clearLinks.add(link("switch6", world.tile(274, 224)));

        // 7. North Thermal & SINGLE Doralia Growth Observation Wing (176..271, 272..431)
        setRim(182, 276, 265, 347, metal1);
        for (int y = 276; y <= 347; y++) {
            for (int x = 182; x <= 265; x++) {
                double n = smoothNoise(x * 0.14, y * 0.14, 91);
                if (n > 0.68) world.tile(x, y).setFloor(stone);
                else if (n > 0.50) world.tile(x, y).setFloor(basalt);
                else world.tile(x, y).setFloor(dacite);
            }
        }
        // Organic inland dp-hot-spring lagoon strictly >= 15 tiles from any seawater
        for (int y = 312; y <= 338; y++) {
            for (int x = 190; x <= 216; x++) {
                double d = Math.hypot((x - 203) / 9.8, (y - 325) / 8.8);
                double n = smoothNoise(x * 0.25, y * 0.25, 41);
                if (d + (n - 0.5) * 0.35 < 0.92) {
                    world.tile(x, y).setFloor(hotSpring);
                } else if (d + (n - 0.5) * 0.35 < 1.24) {
                    world.tile(x, y).setFloor(grass);
                    if (hash2(x, y, 61) > 0.92) world.tile(x, y).setBlock(flowers, Team.derelict, 0);
                }
            }
        }
        // Subtle coastal garden accents near spa
        world.tile(186, 338).setBlock(blossTree, Team.derelict, 0);
        world.tile(186, 314).setBlock(whiteTree, Team.derelict, 0);

        // ONE single 12x12 Doralia Growth Observation Plot (x=232..243, y=296..307)
        setRim(232, 296, 243, 307, metal1);
        for (int y = 296; y <= 307; y++) {
            for (int x = 232; x <= 243; x++) {
                world.tile(x, y).setFloor(carbonStone);
                double dist = Math.max(Math.abs(x - 237.5), Math.abs(y - 301.5));
                Block oreT = dist > 3.6 ? oreTrace : (dist > 2.1 ? orePoor : (dist > 0.8 ? oreNorm : oreRich));
                world.tile(x, y).setOverlay(oreT);
            }
        }
        placeSwitch(237, 293, Team.sharded, false);
        clearLinks.add(link("switch7", world.tile(237, 293)));

        // North half: Deepwater-moated Activated Doralia containment bay
        setFloorRect(184, 364, 263, 419, deepWater);
        setFloorRect(188, 368, 259, 415, darkPanel3);
        for (int x = 188; x <= 259; x++) {
            if (Math.abs(x - 224) > 3) {
                world.tile(x, 368).setBlock(parapet, Team.derelict, 0);
                world.tile(x, 415).setBlock(parapet, Team.derelict, 0);
            }
        }
        world.tile(224, 392).setOverlay(oreRich);
        world.tile(223, 392).setOverlay(oreRich);
        world.tile(225, 392).setOverlay(oreRich);
        world.tile(224, 391).setOverlay(oreRich);
        world.tile(224, 393).setOverlay(oreRich);
        world.tile(224, 392).setBlock(actDor, Team.green, 0);
        world.tile(212, 392).setOverlay(oreNorm);
        world.tile(236, 392).setOverlay(orePoor);
        setFloorRect(222, 363, 226, 368, deck);
        placeSwitch(220, 358, Team.sharded, false);
        clearLinks.add(link("switch8", world.tile(220, 358)));

        // 8. HUB Grand Sanctuary Dais & Holographic Console Deck (176..271, 176..271)
        setFloorRect(206, 206, 242, 242, paving);
        setRim(207, 207, 241, 241, metal1);
        setFloorRect(216, 216, 232, 232, metal9);
        setFloorRect(220, 220, 228, 228, metal13);
        int[][] daisLights = {{216,216},{232,216},{216,232},{232,232},{208,208},{240,208},{208,240},{240,240}};
        for (int[] c : daisLights) world.tile(c[0], c[1]).setFloor(metal12);
        // 4 courtyard moss/grass gardens with blossom & white trees
        int[][] hg = {{210,210},{238,210},{210,238},{238,238}};
        for (int[] c : hg) {
            setFloorRect(c[0] - 1, c[1] - 1, c[0] + 1, c[1] + 1, grass);
            world.tile(c[0], c[1]).setFloor(grass);
            world.tile(c[0], c[1]).setBlock((c[0] + c[1]) % 4 == 0 ? blossTree : whiteTree, Team.derelict, 0);
            world.tile(c[0] + (c[0] < 224 ? 1 : -1), c[1]).setBlock(flowers, Team.derelict, 0);
        }
        world.tile(224, 224).setBlock(Blocks.coreNucleus, Team.sharded, 0);
        world.tile(224, 232).setBlock(signAS, Team.sharded, 0);
        world.tile(218, 228).setBlock(yumu0, Team.sharded, 0);
        world.tile(230, 228).setBlock(yumuW, Team.sharded, 0);
        world.tile(218, 220).setBlock(yumuB, Team.sharded, 0);
        world.tile(230, 220).setBlock(yumuG, Team.sharded, 0);

        // Open Glass Console Deck (zero obstructing walls/messages!)
        setRim(194, 246, 254, 270, metal7);
        setFloorRect(194, 246, 254, 270, darkPanel1);
        LightBuild hubAmbLight = placeIlluminator(198, 258, Team.sharded, 0xFFFFFFFF);
        SwitchBuild swEcoBack  = placeSwitch(198, 254, Team.sharded, false);
        SwitchBuild swRestBack = placeSwitch(198, 250, Team.sharded, false);

        // 9. South Official Blueprint Archive Gallery (176..271, 16..175)
        setFloorRect(220, 22, 227, 170, metal7);
        int num = 0;
        for (int col = 0; col < 2; col++) {
            int gx0 = col == 0 ? 182 : 228;
            int gx1 = gx0 + 37;
            for (int row = 0; row < 4; row++) {
                int gy0 = 24 + row * 38;
                int gy1 = gy0 + 31;
                setFloorRect(gx0, gy0, gx1, gy1, paving);
                setFloorRect(gx0 + 1, gy0 + 1, gx1 - 1, gy1 - 1, darkPanel3);
                world.tile(gx0, gy0).setFloor(metal12);
                world.tile(gx1, gy0).setFloor(metal12);
                world.tile(gx0, gy1).setFloor(metal12);
                world.tile(gx1, gy1).setFloor(metal12);
                placeIlluminator(gx0 + 1, gy1 - 1, Team.sharded, 0xC0CEFF88);
                placeIlluminator(gx1 - 1, gy1 - 1, Team.sharded, 0xC0CEFF88);
                num++;
            }
        }

        // 10. SE 4-Lane DP Weapon Firing Range (276..427, 20..169) — ZERO large-logic-display!
        setRim(276, 20, 427, 169, metal1);
        setBayFloorWithGrid(276, 20, 427, 169, darkPanel3, darkPanel2);
        // Firing line apron & stone backstop
        setFloorRect(284, 20, 310, 169, metalFloor2);
        setFloorRect(422, 20, 427, 169, basalt);
        for (int y = 20; y <= 169; y++) {
            if (hash2(422, y, 17) > 0.5) world.tile(422, y).setFloor(carbonStone);
        }
        int[] dividers = {55, 93, 131};
        for (int dy : dividers) {
            setFloorRect(276, dy, 427, dy + 1, metal1);
        }
        for (int rx = 310; rx <= 420; rx += 5) {
            for (int y = 20; y <= 168; y++) {
                if (y == 55 || y == 56 || y == 93 || y == 94 || y == 131 || y == 132) continue;
                if (y % 8 == 0) world.tile(rx, y).setFloor((rx - 310) % 20 == 0 ? metalFloor5 : metalFloor);
            }
        }
        // Pre-seed Lane 2 dual-layer wall array
        for (int wy = 102; wy <= 122; wy += 2) {
            world.tile(344, wy).setBlock(Blocks.plastaniumWallLarge, Team.crux, 0);
            world.tile(348, wy).setBlock(Blocks.plastaniumWallLarge, Team.crux, 0);
            world.tile(354, wy).setBlock(Blocks.surgeWallLarge, Team.crux, 0);
        }
        for (int wy = 104; wy <= 120; wy++) {
            world.tile(360, wy).setBlock(blk("dp-crystal-thorium-wall"), Team.crux, 0);
        }
        world.tile(364, 112).setBlock(Blocks.thoriumReactor, Team.crux, 0);
        // Pre-lay Lane 3 7x7 tar patch
        setFloorRect(356, 71, 362, 77, tar);

        // Backup edge-triggered switches (NO world-message blocks, NO large-logic-display!)
        SwitchBuild rsw1 = placeSwitch(282, 150, Team.sharded, false);
        SwitchBuild rsw2 = placeSwitch(282, 112, Team.sharded, false);
        SwitchBuild rsw3 = placeSwitch(282, 74, Team.sharded, false);
        SwitchBuild rsw4 = placeSwitch(282, 36, Team.sharded, false);
        SwitchBuild rsw5 = placeSwitch(286, 94, Team.sharded, false);

        // 11. SW Hidden Mechanism WP Vault (x=1..14, y=1..14)
        setFloorRect(1, 1, 14, 14, darkPanel3);
        placeWp(2, 2, Team.sharded, readScript("harbor-bay-clear-wp.mlog"), clearLinks);
        world.tile(3, 2).setBlock(Blocks.worldCell, Team.sharded, 0); // Ecology gate cell
        placeWp(4, 2, Team.sharded, readScript("harbor-ui-hub-wp.mlog"), List.of(
            link("illuminator1", hubAmbLight.tile),
            link("cell1", world.tile(3, 2)),
            link("switch1", swEcoBack.tile),
            link("switch2", swRestBack.tile)
        ));
        placeWp(5, 2, Team.sharded, readScript("harbor-markers-wp.mlog"), List.of());
        placeWp(7, 2, Team.sharded, readScript("harbor-range-wp.mlog"), List.of(
            link("switch1", rsw1.tile),
            link("switch2", rsw2.tile),
            link("switch3", rsw3.tile),
            link("switch4", rsw4.tile),
            link("switch5", rsw5.tile)
        ));

        // 9x Entangle logistics + operator pairs for all active player teams: 1,2,3,5,6,10,11,12,13
        String entLog = readScript("entangle-logistics-wp.mlog");
        String entOp  = readScript("entangle-operator-wp.mlog");
        int[][] entTeams = {
            {1, 1, 4},  {2, 6, 4},  {3, 11, 4},
            {5, 1, 6},  {6, 6, 6},  {10, 11, 6},
            {11, 1, 8}, {12, 6, 8}, {13, 11, 8}
        };
        for (int[] et : entTeams) {
            Team tm = Team.get(et[0]);
            int bx = et[1], by = et[2];
            world.tile(bx + 1, by).setBlock(Blocks.worldCell, tm, 0);
            world.tile(bx + 2, by).setBlock(Blocks.worldCell, tm, 0);
            placeWp(bx, by, tm, entLog, List.of(
                link("cell1", world.tile(bx + 1, by)),
                link("cell2", world.tile(bx + 2, by))
            ));
            placeWp(bx + 3, by, tm, entOp, List.of());
        }

        // Doralia mining & gated ecology (max.team = 13)
        placeWp(1, 10, Team.sharded, patchTeamRange(readScript("doralia-mining-wp.mlog"), 1, 13, false), List.of());
        placeWp(2, 10, Team.green, wrapEcologyWithGate(readScript("doralia-ecology-wp.mlog")), List.of(
            link("cell1", world.tile(3, 2))
        ));

        // TWO Scathe anti-missile WPs (1..6 and 10..13 — avoids 53-bit mask overflow!)
        String scatheSrc = readScript("scathe-antimissile-wp.mlog");
        placeWp(4, 10, Team.sharded, patchTeamRange(scatheSrc, 1, 6, false), List.of());
        placeWp(5, 10, Team.sharded, patchTeamRange(scatheSrc, 10, 13, false), List.of());

        // TWO MCV WPs (1..6 and 10..13 — avoids 6-team cell1 slot overflow!)
        String mcvSrc = readScript("mcv-core-wp.mlog");
        world.tile(2, 12).setBlock(Blocks.worldCell, Team.sharded, 0);
        placeWp(1, 12, Team.sharded, patchTeamRange(mcvSrc, 1, 6, false), List.of(
            link("cell1", world.tile(2, 12))
        ));
        world.tile(7, 12).setBlock(Blocks.worldCell, Team.sharded, 0);
        placeWp(6, 12, Team.sharded, patchTeamRange(mcvSrc, 10, 13, true), List.of(
            link("cell1", world.tile(7, 12))
        ));
    }

    void saveCurrentMap(Fi target, boolean isWp) throws IOException {
        Rules r = makeHarborRules();
        StringMap tags = makeTags(isWp);
        state.rules = r;
        Map map = new Map(tags);
        MapIO.writeMap(target, map);
        System.out.println("WROTE " + target.absolutePath() + " (" + target.length() + " B)");
    }

    void buildWpReplacementFromCurrent() throws IOException {
        List<Run> runs = new ArrayList<>();
        for (int y = 0; y < H; y++) {
            int x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                Integer k = FLOOR_KINDS.get(t.floor().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                while (x < W && Objects.equals(FLOOR_KINDS.get(world.tile(x, y).floor().name), k)) x++;
                addRunList(runs, k, x0, y, x - x0);
                Floor fallback = (k == 0 || k == 3) ? fl("shallow-water") : fl("dark-panel-3");
                for (int rx = x0; rx < x; rx++) world.tile(rx, y).setFloor(fallback);
            }
            x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                Integer k = ORE_KINDS.get(t.overlay().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                while (x < W && Objects.equals(ORE_KINDS.get(world.tile(x, y).overlay().name), k)) x++;
                addRunList(runs, k, x0, y, x - x0);
                for (int rx = x0; rx < x; rx++) world.tile(rx, y).setOverlay(Blocks.air);
            }
            x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                if (!t.isCenter()) { x++; continue; }
                Integer k = BLOCK_KINDS.get(t.block().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                if (t.block().size == 1) {
                    while (x < W && world.tile(x, y).isCenter() && Objects.equals(BLOCK_KINDS.get(world.tile(x, y).block().name), k)) x++;
                } else {
                    x++;
                }
                addRunList(runs, k, x0, y, x - x0);
                for (int rx = x0; rx < x; rx++) {
                    Tile bt = world.tile(rx, y);
                    if (k == 20) bt.setBlock(Blocks.coreShard, Team.get(13), 0);
                    else bt.setBlock(Blocks.air);
                }
            }
        }
        System.out.println("WP RLE runs encoded: " + runs.size() + " (0 world-cells needed!)");

        int staticDp = 0;
        for (Tile t : world.tiles) {
            if (t.floor().name.startsWith("dp-") || t.overlay().name.startsWith("dp-") || t.block().name.startsWith("dp-")) {
                staticDp++;
            }
        }
        if (staticDp != 0) throw new RuntimeException("staticDp != 0 after stripping: " + staticDp);

        setFloorRect(433, 1, 446, 14, fl("dark-panel-3"));
        int wpIdx = 0;
        int pos = 0;
        int maxRunsPerWp = 4500;
        while (pos < runs.size()) {
            int take = Math.min(maxRunsPerWp, runs.size() - pos);
            String code;
            while (true) {
                code = buildUtf16DecoderChunk(runs.subList(pos, pos + take), wpIdx, take * 2);
                if (code.getBytes(StandardCharsets.UTF_8).length <= 60000 && compressedSize(code) <= 14500) break;
                take = Math.max(1, take * 3 / 4);
            }
            int wx = 434 + (wpIdx % 12);
            int wy = 2 + (wpIdx / 12);
            placeWp(wx, wy, Team.sharded, code, List.of());
            System.out.printf("  Placed UTF-16 terrain WP#%d at (%d,%d): %d runs, %d B raw, %d B zlib%n",
                wpIdx, wx, wy, take, code.getBytes(StandardCharsets.UTF_8).length, compressedSize(code));
            pos += take;
            wpIdx++;
        }
        saveCurrentMap(outWp, true);
    }

    @Override
    public void update() {
        if (!clientLoaded) { super.update(); return; }
        if (ran) return;
        ran = true;
        try {
            logic.reset();
            Map sMap = MapIO.createMap(seedMap, true);
            world.loadMap(sMap, sMap.rules());
            if (!state.data.getMissingAssets().isEmpty()) {
                throw new RuntimeException("Seed missing assets: " + state.data.getMissingAssets());
            }

            buildWorld();
            saveCurrentMap(outDirect, false);
            buildWpReplacementFromCurrent();
            System.out.println("HARBOR v2.0 MAP BUILD COMPLETE!");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

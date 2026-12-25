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
import mindustry.world.Tiles;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.world.blocks.logic.SwitchBlock.SwitchBuild;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

import static mindustry.Vars.*;

/**
 * Generates the 448x448 AtomicStates multiplayer Blueprint Research & Archive map:
 *   1. Direct DP map:     C-原子物态-避风港.raw.msav
 *   2. WP-replace map:    C-避风港-世处替换版.raw.msav (0 static dp-* tiles; UTF-16 string RLE decoder!)
 *
 * Requires loading an existing AtomicStates compact map first so all dp-* content IDs are registered.
 * scripts/harbor_pack_maps.py subsequently packs full compact DP + map-local sandbox palette patch into both.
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

    static void clearRect(int x0, int y0, int x1, int y1) {
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                Tile t = world.tile(x, y);
                if (t != null) {
                    t.setBlock(Blocks.air);
                    t.setOverlay(Blocks.air);
                }
            }
        }
    }

    static void placeMsg(int x, int y, Team team, String text) {
        Tile t = world.tile(x, y);
        t.setBlock(Blocks.worldMessage, team, 0);
        if (t.build instanceof MessageBuild mb) {
            mb.message = new StringBuilder(text);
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

    static String readScript(String name) {
        return scriptsDir.child(name).readString("UTF-8");
    }

    static String patchMaxTeam(String code, int newMax) {
        return code
            .replaceAll("(?m)^set max\\.team \\d+\\s*$", "set max.team " + newMax)
            .replaceAll("(?m)^set maxTeam \\d+\\s*$", "set maxTeam " + newMax);
    }

    static String wrapEcologyWithGate(String ecoCode) {
        String patched = patchMaxTeam(ecoCode, 7);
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
            "[#8abcd1]原子物态 · 遗迹蓝图档案馆（448×448 多人公共研究图）[]\n" +
            "· 8 个 72×72 通用研究舱（一键清舱）+ 内置沙盒手摆地块/矿脉调色盘\n" +
            "· 4 个独立队伍核心隔离区（3/5/6/7 队，一键切队/切4种核心/满仓清库/独立纠缠物流）\n" +
            "· 北区温泉与活化多诺生态隔离舱（总控开关默认关闭）\n" +
            "· 南区 8 座空白官方蓝图归档展台（#01~#08）\n" +
            "· 东南 4 道武器综合靶场（横移靶/双层塑钢靶/7×7烈火靶/T1~T5推力&DPS屏）" +
            (isWp ? "\n[accent]世处替换版：0 静态 DP 地块，UTF-16 字符串 RLE 开局无损还原[]" : ""));
        return tags;
    }

    // ---- UTF-16 RLE Encoder ----
    record Run(int kind, int x0, int y, int len) {}

    // kind table (0..22, fits in 6 bits 0..63):
    //   0:  floor dp-hot-spring
    //   1:  floor dp-weathered-paving
    //   2:  floor dp-overgrown-plaza
    //   3:  floor dp-submerged-tile
    //   4:  floor dp-weathered-deck
    //   5:  ore   dp-ore-doralia
    //   6:  ore   dp-ore-doralia-normal
    //   7:  ore   dp-ore-doralia-poor
    //   8:  ore   dp-ore-doralia-trace
    //   9:  block dp-ruined-parapet      (@derelict)
    //   10: block dp-coastal-tree        (@derelict)
    //   11: block dp-blossom-tree        (@derelict)
    //   12: block dp-ruin-flowers        (@derelict)
    //   13: block dp-wild-tuft           (@derelict)
    //   14: block dp-activated-doralia   (@green)
    //   15: block dp-AtomicStates        (@sharded)
    //   16: block dp-Yumu                (@sharded)
    //   17: block dp-Yumu-working        (@sharded)
    //   18: block dp-Yumu-blinking       (@sharded)
    //   19: block dp-Yumu-gracias        (@sharded)
    //   20: block dp-core-marine         (team#7)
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

        // Split runs into safe UTF-16 string literals (each <= maxCharsPerStr chars)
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
            sb.append("set tm 7\n");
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
        Floor deepWater = fl("deep-water");
        Floor water     = fl("shallow-water");
        Floor darkPanel = fl("dark-panel-3");
        Floor metal1    = fl("metal-tiles-1");
        Floor tar       = fl("tar");
        Floor paving    = fl("dp-weathered-paving");
        Floor plaza     = fl("dp-overgrown-plaza");
        Floor submerged = fl("dp-submerged-tile");
        Floor deck      = fl("dp-weathered-deck");
        Floor hotSpring = fl("dp-hot-spring");

        Block parapet    = blk("dp-ruined-parapet");
        Block coastTree  = blk("dp-coastal-tree");
        Block blossTree  = blk("dp-blossom-tree");
        Block flowers    = blk("dp-ruin-flowers");
        Block tuft       = blk("dp-wild-tuft");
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

        // 2. Organic stepped coastline & heritage outer border (16-tile ring around 16..431)
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                double dx = Math.max(0, Math.max(16 - x, x - 431));
                double dy = Math.max(0, Math.max(16 - y, y - 431));
                double distOut = Math.hypot(dx, dy);
                double n1 = smoothNoise(x * 0.11, y * 0.11, 11);
                double n2 = smoothNoise(x * 0.24, y * 0.24, 29);
                double warp = distOut + (n1 - 0.5) * 6.0;
                Tile t = world.tile(x, y);
                if (distOut == 0) {
                    // Inner walkways base: weathered paving with organic overgrown plaza stippling
                    t.setFloor(n1 * 0.65 + n2 * 0.35 > 0.56 ? plaza : paving);
                } else if (warp < 4.5) {
                    t.setFloor(n2 > 0.52 ? plaza : paving);
                } else if (warp < 7.2) {
                    t.setFloor(n1 > 0.48 ? deck : submerged);
                } else if (warp < 10.5) {
                    t.setFloor(water);
                } else {
                    t.setFloor(deepWater);
                }
            }
        }

        // Add subtle organic coastal piers & heritage flora along outer ring (strictly outside inner bay bounds!)
        for (int y = 4; y < H - 4; y++) {
            for (int x = 4; x < W - 4; x++) {
                boolean onRing = (x < 18 || x >= 430 || y < 18 || y >= 430);
                if (!onRing) continue;
                // Keep hidden WP vault corners clear (SW: 0..16, 0..16; SE: 432..447, 0..16)
                if (y <= 16 && (x <= 16 || x >= 432)) continue;
                Tile t = world.tile(x, y);
                if (t.floor() != paving && t.floor() != plaza) continue;
                double r = hash2(x, y, 77);
                if (r > 0.968 && x >= 6 && x <= 441 && y >= 6 && y <= 441) {
                    t.setBlock(r > 0.985 ? blossTree : coastTree, Team.derelict, 0);
                } else if (r > 0.935) {
                    t.setBlock(r > 0.952 ? flowers : tuft, Team.derelict, 0);
                } else if (r < 0.015 && (x < 14 || x > 433 || y < 14 || y > 433)) {
                    t.setBlock(parapet, Team.derelict, 0);
                }
            }
        }

        // 3. Helper for crisp dark-panel-3 bays with 1-tile metal-tiles-1 rim
        // NW (A1..A4) & SW (B1..B4): 8x 72x72 general research bays
        int[][] genBays = {
            {20, 356, 91, 427}, {100, 356, 171, 427}, {20, 276, 91, 347}, {100, 276, 171, 347}, // A1..A4
            {20, 100, 91, 171}, {100, 100, 171, 171}, {20, 20, 91, 91},   {100, 20, 171, 91}    // B1..B4
        };
        String[] genNames = {
            "A1 通用研究舱", "A2 通用研究舱", "A3 通用研究舱", "A4 通用研究舱",
            "B1 通用研究舱", "B2 通用研究舱", "B3 通用研究舱", "B4 通用研究舱"
        };
        List<LogicLink> clearLinks = new ArrayList<>();
        for (int i = 0; i < genBays.length; i++) {
            int[] b = genBays[i];
            setFloorRect(b[0] - 1, b[1] - 1, b[2] + 1, b[3] + 1, metal1);
            setFloorRect(b[0], b[1], b[2], b[3], darkPanel);
            // Entrance switch + nameplate on the walkway facing East/Center
            int sx = b[2] + 2;
            int sy = (b[1] + b[3]) / 2;
            placeSwitch(sx, sy, Team.sharded, false);
            placeMsg(sx, sy + 2, Team.sharded, "[#8abcd1]" + genNames[i] + "[]\n打开开关：一键清舱\n(清建筑/矿脉/重铺深灰地板)\n可从沙盒建造栏直接刷地板与矿");
            clearLinks.add(link("switch" + (i + 1), world.tile(sx, sy)));
        }

        // 4. W Cross-Map Harbor (16..175, 176..271) & E Long-Range Pad (272..431, 176..271)
        setFloorRect(19, 179, 172, 268, metal1);
        setFloorRect(20, 180, 171, 267, darkPanel);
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
        placeMsg(173, 226, Team.sharded, "[#8abcd1]W 跨区联调港(发射端/水陆测试)[]\n含 40×40 深水港池\n与东区相距 256 格，适合纠缠/MCV/海军测试\n开关：一键清区(保留深水池)");
        clearLinks.add(link("switch9", world.tile(173, 224)));

        setFloorRect(275, 179, 428, 268, metal1);
        setFloorRect(276, 180, 427, 267, darkPanel);
        placeSwitch(274, 224, Team.sharded, false);
        placeMsg(274, 226, Team.sharded, "[#8abcd1]E 跨区联调场(接收端/巡弋测试)[]\n与西区相距 256 格，适合远距导弹与反导测试\n开关：一键清区");
        clearLinks.add(link("switch10", world.tile(274, 224)));

        // 5. N Thermal & Doralia Wing (176..271, 272..431)
        // South half: inland dp-hot-spring thermal pool + 4-tier Doralia ore showcase
        setFloorRect(181, 275, 266, 348, metal1);
        setFloorRect(182, 276, 265, 347, darkPanel);
        // Organic inland hot spring pool strictly >= 4 tiles from any seawater!
        for (int y = 314; y <= 336; y++) {
            for (int x = 192; x <= 214; x++) {
                double d = Math.hypot((x - 203) / 9.5, (y - 325) / 8.5);
                double n = smoothNoise(x * 0.25, y * 0.25, 41);
                if (d + (n - 0.5) * 0.35 < 0.95) {
                    world.tile(x, y).setFloor(hotSpring);
                } else if (d + (n - 0.5) * 0.35 < 1.25) {
                    world.tile(x, y).setFloor(plaza);
                }
            }
        }
        // 4 neatly separated Doralia ore showcase patches
        for (int y = 288; y <= 298; y++) {
            for (int x = 192; x <= 202; x++) world.tile(x, y).setOverlay(oreRich);
            for (int x = 208; x <= 218; x++) world.tile(x, y).setOverlay(oreNorm);
            for (int x = 224; x <= 234; x++) world.tile(x, y).setOverlay(orePoor);
            for (int x = 240; x <= 250; x++) world.tile(x, y).setOverlay(oreTrace);
        }
        placeMsg(197, 300, Team.sharded, "[#7dff6e]簇生多诺矿(富)[]");
        placeMsg(213, 300, Team.sharded, "[#64db58]常规多诺矿[]");
        placeMsg(229, 300, Team.sharded, "[#4cb842]贫瘠多诺矿[]");
        placeMsg(245, 300, Team.sharded, "[#3a9432]痕量多诺矿[]");
        placeMsg(203, 339, Team.sharded, "[#80e8ff]温泉热源池(dp-hot-spring)[]\nheat=0.5，支持地热发电机与热能产线测试");

        // North half: Activated Doralia containment bay ringed by 4-tile deepwater moat + ruined parapet corners
        setFloorRect(184, 364, 263, 419, deepWater);
        setFloorRect(188, 368, 259, 415, darkPanel);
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
        // Stone bridge south into containment bay
        setFloorRect(222, 363, 226, 368, deck);
        placeSwitch(220, 358, Team.sharded, false);
        placeMsg(220, 360, Team.sharded, "[#ff9a52]活化多诺生态隔离舱[]\n开关：一键净化/重置生态舱\n(生态扩散由中央广场总控开关控制，默认关闭)");
        clearLinks.add(link("switch11", world.tile(220, 358)));

        // Place centralized Bay Clear WP in hidden vault SW
        setFloorRect(1, 1, 14, 14, darkPanel);
        placeWp(2, 2, Team.sharded, readScript("harbor-bay-clear-wp.mlog"), clearLinks);

        // 6. Central HUB Plaza (176..271, 176..271)
        setFloorRect(212, 212, 236, 236, paving);
        for (int y = 212; y <= 236; y++) {
            for (int x = 212; x <= 236; x++) {
                if ((x == 212 || x == 236 || y == 212 || y == 236) && (x + y) % 2 == 0) {
                    world.tile(x, y).setFloor(plaza);
                }
            }
        }
        // Subtle 4 corner garden beds around HUB core
        int[][] hg = {{214,214},{234,214},{214,234},{234,234}};
        for (int[] c : hg) {
            world.tile(c[0], c[1]).setBlock(blossTree, Team.derelict, 0);
            world.tile(c[0] + (c[0] < 224 ? 1 : -1), c[1]).setBlock(flowers, Team.derelict, 0);
        }
        world.tile(224, 224).setBlock(Blocks.coreNucleus, Team.sharded, 0);
        world.tile(224, 233).setBlock(signAS, Team.sharded, 0);
        world.tile(217, 228).setBlock(yumu0, Team.sharded, 0);
        world.tile(231, 228).setBlock(yumuW, Team.sharded, 0);
        world.tile(217, 220).setBlock(yumuB, Team.sharded, 0);
        world.tile(231, 220).setBlock(yumuG, Team.sharded, 0);
        // Subtle illuminators around HUB corners
        int[][] il = {{213,224},{235,224},{224,213},{224,235}};
        for (int[] c : il) world.tile(c[0], c[1]).setBlock(Blocks.illuminator, Team.sharded, 0);

        // North Control Kiosk (y=260..266)
        setFloorRect(210, 258, 238, 266, metal1);
        SwitchBuild swLight = placeSwitch(216, 262, Team.sharded, false);
        SwitchBuild swEco   = placeSwitch(224, 262, Team.sharded, false);
        SwitchBuild swRest  = placeSwitch(232, 262, Team.sharded, false);
        placeMsg(216, 264, Team.sharded, "[accent]昼夜光照切换[]\n开 = 启用暗影与灯效\n关 = 常亮编辑视角");
        placeMsg(224, 264, Team.sharded, "[#7dff6e]多诺生态总控开关[]\n默认关闭，防止活化多诺扩散波及其他研究舱");
        placeMsg(232, 264, Team.sharded, "[#ffb6c1]一键还原公共展区[]\n恢复中央广场/看板/南区 8 座展台装饰框");
        placeMsg(224, 254, Team.sharded,
            "[#8abcd1]原子物态 · 避风港（蓝图档案馆）[]\n" +
            "西北/西南：A1~A4, B1~B4 通用研究舱 (支持沙盒手摆地块)\n" +
            "东北：C1~C4 独立队伍核心隔离区 (3/5/6/7 队)\n" +
            "北：温泉热源与多诺生态舱 | 南：8 座空白归档展台\n" +
            "西/东：跨 256 格联调港 | 东南：4 道 DP 武器靶场");

        world.tile(3, 2).setBlock(Blocks.worldCell, Team.sharded, 0); // Hub <-> Ecology gate cell
        placeWp(4, 2, Team.sharded, readScript("harbor-hub-wp.mlog"), List.of(
            link("switch1", world.tile(216, 262)),
            link("switch2", world.tile(224, 262)),
            link("switch3", world.tile(232, 262)),
            link("cell1", world.tile(3, 2))
        ));

        // 7. South Official Blueprint Archive Gallery (176..271, 16..175): 8 blank numbered plinths
        int num = 1;
        for (int col = 0; col < 2; col++) {
            int gx0 = col == 0 ? 182 : 228;
            int gx1 = gx0 + 37;
            for (int row = 0; row < 4; row++) {
                int gy0 = 24 + row * 38;
                int gy1 = gy0 + 31;
                setFloorRect(gx0, gy0, gx1, gy1, paving);
                setFloorRect(gx0 + 1, gy0 + 1, gx1 - 1, gy1 - 1, darkPanel);
                world.tile(gx0 + 1, gy1 - 1).setBlock(Blocks.illuminator, Team.sharded, 0);
                world.tile(gx1 - 1, gy1 - 1).setBlock(Blocks.illuminator, Team.sharded, 0);
                placeMsg(gx0 + 18, gy1, Team.sharded,
                    String.format("[#c0ceff]归档展台 #%02d[]\n(36×30 空白展台，供粘贴精选官方/玩家蓝图)", num++));
            }
        }

        // 8. NE Isolated Team Core Bays (C1=Team 3, C2=Team 5, C3=Team 6, C4=Team 7)
        int[][] coreBays = {
            {276, 356, 347, 427, 3, 0}, // C1 malis (shard)
            {356, 356, 427, 427, 5, 1}, // C2 blue (foundation)
            {276, 276, 347, 347, 6, 2}, // C3 neoplastic (nucleus)
            {356, 276, 427, 347, 7, 3}, // C4 team#7 (dp-core-marine on 4x4 water)
        };
        String[] coreNames = {
            "C1 隔离核心(紫队·3)", "C2 隔离核心(蓝队·5)", "C3 隔离核心(瘤队·6)", "C4 隔离核心(7队·海上核心)"
        };
        String coreTpl = readScript("harbor-core-bay-wp.mlog");
        for (int i = 0; i < coreBays.length; i++) {
            int[] cb = coreBays[i];
            int x0 = cb[0], y0 = cb[1], x1 = cb[2], y1 = cb[3];
            int tid = cb[4], initTier = cb[5];
            Team team = Team.get(tid);
            int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;

            setFloorRect(x0 - 1, y0 - 1, x1 + 1, y1 + 1, metal1);
            setFloorRect(x0, y0, x1, y1, darkPanel);
            // Subtle decorative corner parapets outside the 72x72 bay
            world.tile(x0 - 2, y0 - 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x1 + 2, y0 - 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x0 - 2, y1 + 2).setBlock(parapet, Team.derelict, 0);
            world.tile(x1 + 2, y1 + 2).setBlock(parapet, Team.derelict, 0);

            if (initTier == 0) {
                world.tile(cx, cy).setBlock(Blocks.coreShard, team, 0);
            } else if (initTier == 1) {
                world.tile(cx, cy).setBlock(Blocks.coreFoundation, team, 0);
            } else if (initTier == 2) {
                world.tile(cx, cy).setBlock(Blocks.coreNucleus, team, 0);
            } else {
                setFloorRect(cx - 1, cy - 1, cx + 2, cy + 2, water);
                world.tile(cx, cy).setBlock(coreMarine, team, 0);
            }

            // 5 entrance switches on the south walkway edge (facing HUB/center)
            int swY = y0 - 2;
            int swBase = x0 + 6;
            for (int k = 0; k < 5; k++) {
                placeSwitch(swBase + k * 3, swY, Team.sharded, false);
            }
            placeMsg(swBase - 2, swY, Team.sharded,
                "[#8abcd1]" + coreNames[i] + "[]\n从左到右5个开关：\n1.进入本队  2.返回黄队\n3.切换核心(碎片/基地/要塞/海上)\n4.满仓/清库  5.一键清舱(保核)");

            String bayCode = coreTpl
                .replace("__BAY_TEAM__", String.valueOf(tid))
                .replace("__BAY_X0__", String.valueOf(x0))
                .replace("__BAY_Y0__", String.valueOf(y0))
                .replace("__BAY_X1__", String.valueOf(x1))
                .replace("__BAY_Y1__", String.valueOf(y1))
                .replace("__BAY_CX__", String.valueOf(cx))
                .replace("__BAY_CY__", String.valueOf(cy))
                .replace("__BAY_INIT_TIER__", String.valueOf(initTier));
            placeWp(swBase + 15, swY, team, bayCode, List.of(
                link("switch1", world.tile(swBase, swY)),
                link("switch2", world.tile(swBase + 3, swY)),
                link("switch3", world.tile(swBase + 6, swY)),
                link("switch4", world.tile(swBase + 9, swY)),
                link("switch5", world.tile(swBase + 12, swY))
            ));
        }

        // 9. SE 4-Lane DP Weapon Firing Range (272..431, 16..175)
        setFloorRect(275, 19, 428, 170, metal1);
        setFloorRect(276, 20, 427, 169, darkPanel);
        // Divider strips between 4 lanes + 5-tile range ruler ticks
        int[] dividers = {55, 93, 131};
        for (int dy : dividers) {
            setFloorRect(276, dy, 427, dy + 1, metal1);
        }
        for (int rx = 320; rx <= 425; rx += 5) {
            for (int y = 20; y <= 168; y++) {
                if (y == 55 || y == 56 || y == 93 || y == 94 || y == 131 || y == 132) continue;
                if (y % 8 == 0) world.tile(rx, y).setFloor(metal1);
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

        // Firing range controls on west entry edge
        placeSwitch(282, 150, Team.sharded, false);
        placeMsg(280, 150, Team.sharded, "[accent]靶道1：匀速横移靶[]\n开关生成/切换(堡垒/尖刀/天顶)\n用于测试蓝瑟新火控预判");
        placeSwitch(282, 112, Team.sharded, false);
        placeMsg(280, 112, Team.sharded, "[accent]靶道2：双层塑钢+高甲墙靶[]\n开关一键重建双层塑钢/巨浪/晶钍/钍堆");
        placeSwitch(282, 74, Team.sharded, false);
        placeMsg(280, 74, Team.sharded, "[accent]靶道3：7×7 烈火试验场[]\n开关铺设沥青并引燃 49 格大火\n用于测试切流高压水刀灭火");
        placeSwitch(282, 36, Team.sharded, false);
        placeMsg(280, 36, Team.sharded, "[accent]靶道4：T1~T5 推力与同化靶[]\n开关循环生成 T1~T5，右侧屏实时显示 DPS");
        placeSwitch(286, 94, Team.sharded, false);
        placeMsg(284, 94, Team.sharded, "[scarlet]清空靶场所有敌方靶标[]");
        // Large DPS display (6x6 at 292, 36)
        world.tile(292, 36).setBlock(Blocks.largeLogicDisplay, Team.sharded, 0);

        placeWp(286, 90, Team.sharded, readScript("harbor-range-wp.mlog"), List.of(
            link("switch1", world.tile(282, 150)),
            link("switch2", world.tile(282, 112)),
            link("switch3", world.tile(282, 74)),
            link("switch4", world.tile(282, 36)),
            link("switch5", world.tile(286, 94)),
            link("display1", world.tile(292, 36))
        ));

        // 10. Hidden Mechanism WP Vault (SW sea corner x=1..14, y=1..14)
        // Team 1: entangle-logistics + 2 cells, entangle-operator, doralia-mining (max.team=7), mcv (max.team=7), scathe-antimissile (maxTeam=7)
        String entLog = readScript("entangle-logistics-wp.mlog");
        String entOp  = readScript("entangle-operator-wp.mlog");
        int[][] entTeams = {
            {1, 5, 2}, {3, 5, 5}, {5, 5, 8}, {6, 5, 11}, {7, 9, 2}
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
        placeWp(9, 5, Team.sharded, patchMaxTeam(readScript("doralia-mining-wp.mlog"), 7), List.of());
        placeWp(10, 5, Team.sharded, patchMaxTeam(readScript("scathe-antimissile-wp.mlog"), 7), List.of());
        // MCV needs 1 private cell + staging empty tile (x+2, y)
        world.tile(10, 8).setBlock(Blocks.worldCell, Team.sharded, 0);
        placeWp(9, 8, Team.sharded, patchMaxTeam(readScript("mcv-core-wp.mlog"), 7), List.of(
            link("cell1", world.tile(10, 8))
        ));
        // Team 4 ecology WP gated by HUB cell1 (3, 2)
        placeWp(9, 11, Team.green, wrapEcologyWithGate(readScript("doralia-ecology-wp.mlog")), List.of(
            link("cell1", world.tile(3, 2))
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
        // Scan all tiles for dp-* floors, ores, and blocks -> build RLE runs & swap to vanilla stand-ins
        List<Run> runs = new ArrayList<>();
        for (int y = 0; y < H; y++) {
            // Floors
            int x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                Integer k = FLOOR_KINDS.get(t.floor().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                while (x < W && Objects.equals(FLOOR_KINDS.get(world.tile(x, y).floor().name), k)) x++;
                addRunList(runs, k, x0, y, x - x0);
                // Replace floor with vanilla stand-in on disk
                Floor fallback = (k == 0 || k == 3) ? fl("shallow-water") : fl("dark-panel-3");
                for (int rx = x0; rx < x; rx++) world.tile(rx, y).setFloor(fallback);
            }
            // Ores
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
            // Center blocks
            x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                if (!t.isCenter()) { x++; continue; }
                Integer k = BLOCK_KINDS.get(t.block().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                // Only merge 1x1 identical blocks (multi-tile blocks like dp-AtomicStates / dp-core-marine stay len=1)
                if (t.block().size == 1) {
                    while (x < W && world.tile(x, y).isCenter() && Objects.equals(BLOCK_KINDS.get(world.tile(x, y).block().name), k)) x++;
                } else {
                    x++;
                }
                addRunList(runs, k, x0, y, x - x0);
                for (int rx = x0; rx < x; rx++) {
                    Tile bt = world.tile(rx, y);
                    if (k == 20) {
                        bt.setBlock(Blocks.coreShard, Team.get(7), 0);
                    } else {
                        bt.setBlock(Blocks.air);
                    }
                }
            }
        }
        System.out.println("WP RLE runs encoded: " + runs.size() + " (0 world-cells needed!)");

        // Verify zero static dp-* tiles remain on disk!
        int staticDp = 0;
        for (Tile t : world.tiles) {
            if (t.floor().name.startsWith("dp-") || t.overlay().name.startsWith("dp-") || t.block().name.startsWith("dp-")) {
                staticDp++;
            }
        }
        if (staticDp != 0) throw new RuntimeException("staticDp != 0 after stripping: " + staticDp);

        // Split runs into UTF-16 terrain WPs (1 single compact string literal + 1 decode loop per WP!)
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
            System.out.println("HARBOR MAP BUILD COMPLETE!");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

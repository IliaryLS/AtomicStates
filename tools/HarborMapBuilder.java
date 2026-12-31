import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.struct.Seq;
import arc.struct.StringMap;
import mindustry.ClientLauncher;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.io.MapIO;
import mindustry.maps.Map;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.Floor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.SwitchBlock.SwitchBuild;
import mindustry.world.blocks.payloads.PayloadRouter.PayloadRouterBuild;
import mindustry.world.blocks.power.LightBlock.LightBuild;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.DeflaterOutputStream;

import static mindustry.Vars.*;

/**
 * Generates AtomicStates Harbor (448x448 multiplayer blueprint research, PvP & archive map):
 *   1. Direct DP map:  C-原子物态-避风港.raw.msav
 *   2. WP-replace map: C-避风港-世处替换版.raw.msav (0 static dp-* tiles; UTF-16 string RLE boot + erase-restore!)
 *
 * v3.1 Highlights:
 *   - Client-side visual switch bounceback on ALL control WPs (switches never stay stuck ON)
 *   - HUB console [清多诺矿] button backed by 4 parallel purge band WPs (all 4 ore tiers + activated Doralia + seeds)
 *   - SE Range split equally into 2 halves: Top Unit Target (fixed/moving, 32-unit Marker UI picker, @payload-router DP unit detection via @flying, Golden-Angle swarm, DPS HUD) & Bottom Custom Target (left=Team 1, right=Team 14 auto-switch for players & completed blocks, default walls + shoot-tar-to-ignite)
 *   - Map-local powerless illuminators (glow at full brightness without power)
 */
public class HarborMapBuilder extends ClientLauncher {
    static final int W = 448, H = 448;
    static final String GUARD_URL = "https://github.com/IliaryLS/AtomicStates/releases/tag/dpsg-v1.3.0";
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

    static String stripComments(String code) {
        StringBuilder out = new StringBuilder(code.length());
        for (String line : code.split("\r?\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            out.append(line).append('\n');
        }
        return out.toString();
    }

    // Keep readable labels in the sources. Only the Harbor programs use the
    // game's compact numeric jumps here. Imported DP programs and RLE data
    // retain their original encoding for subsequent map updates.
    static void placeHarborWp(int x, int y, Team team, String code, List<LogicLink> links) {
        code = stripComments(code);
        // The parser can silently truncate an oversized processor before a jump target.
        long lines = code.lines().filter(line -> !line.endsWith(":")).count();
        if (lines > 1000) throw new IllegalArgumentException("WP at " + x + "," + y + " has " + lines + " instructions");
        var statements = mindustry.logic.LAssembler.read(code, true);
        if (statements.size != lines) throw new IllegalArgumentException("Unexpected WP length at " + x + "," + y
            + ": " + lines + " lines, " + statements.size + " parsed");
        String packed = mindustry.logic.LAssembler.write(statements);
        placeWp(x, y, team, packed, links);
    }

    static void placeWp(int x, int y, Team team, String code, List<LogicLink> links) {
        code = stripComments(code);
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

    static LightBuild addSceneLight(List<LogicLink> links, int x, int y) {
        LightBuild lb = placeIlluminator(x, y, Team.sharded, 0xFFE0B280);
        links.add(link("illuminator" + (links.size() + 1), lb.tile));
        return lb;
    }

    static String readScript(String name) {
        return scriptsDir.child(name).readString("UTF-8");
    }

    static String withCleanup(String name, String cell) {
        String source = readScript(name);
        if (source.contains("__CLEAR_FLOOR__")) {
            source = source.replace("__CLEAR_FLOOR__", readScript("harbor-clear-floor.mlog"));
        }
        return source.replace("__QUEUE__", readScript("harbor-queue.mlog").replace("__CELL__", cell));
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
            // Publish the in-flight flag before sampling the gate, even across an IPT boundary.
            "write 1 cell1 6\n" +
            "read eco.on cell1 0\n" +
            "jump L_eco_gate_go equal eco.on 1\n" +
            "write 0 cell1 6\n" +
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
        // Public workshop and the four private blueprint teams start at MAX, including before the hub boots.
        for (int id : new int[]{Team.sharded.id, 10, 11, 12, 13}) {
            r.teams.get(Team.get(id)).blockHealthMultiplier = 1_000_000_000f;
        }
        return r;
    }

    static StringMap makeTags(boolean isWp) {
        StringMap tags = new StringMap();
        tags.put("genfilters", "[]");
        tags.put("name", isWp ? "[#8abcd1]原子[#ffb6c1]物态[white]——[#c0ceff]避风港(世处版)" : "[#8abcd1]原子[#ffb6c1]物态[white]——[#c0ceff]避风港");
        tags.put("author", "Iliary & AtomicStates");
        tags.put("description",
            "[#8abcd1]原子物态 · 避风港[]\n" +
            "多人蓝图研究与对抗演练。核心南侧为 DP 建筑展廊。\n" +
            "[gray]准星点击操作，点数值打开键盘。[]\n" +
            "[#8abcd1]DP 蓝图保护（可选）[]  中控「关于」页可扫码下载\n" + GUARD_URL +
            (isWp ? "\n[accent]世处替换版[]" : ""));
        return tags;
    }

    // ---- Unified UTF-16 RLE Encoder (ALL DP + Vanilla Floors/Ores/Natural Props) ----
    record Run(int kind, int x0, int y, int len) {}

    // Kind table (0..63 fits cleanly in 6 bits!)
    static final String[] FLOOR_LIST = {
        // 0..4: DP floors
        "dp-hot-spring", "dp-weathered-paving", "dp-overgrown-plaza", "dp-submerged-tile", "dp-weathered-deck",
        // 5..35: Vanilla floors (dark-panel-3 is base default skipped in WP boot)
        "deep-water", "shallow-water", "sand-water", "darksand-water", "sand-floor",
        "darksand", "basalt", "stone", "shale", "dacite",
        "carbon-stone", "moss", "grass", "dark-panel-1", "dark-panel-2",
        "dark-panel-3", "metal-floor", "metal-floor-2", "metal-floor-4", "metal-floor-5",
        "metal-tiles-1", "metal-tiles-4", "metal-tiles-7", "metal-tiles-8", "metal-tiles-9",
        "metal-tiles-12", "metal-tiles-13", "tar", "char", "hotrock", "magmarock"
    };
    static final String[] ORE_LIST = {
        // 36..39: DP ores
        "dp-ore-doralia", "dp-ore-doralia-normal", "dp-ore-doralia-poor", "dp-ore-doralia-trace"
    };
    // 40..55: DP + natural decor blocks (name, teamExpr)
    static final String[][] BLOCK_LIST = {
        {"dp-ruined-parapet", "@derelict"},
        {"dp-coastal-tree", "@derelict"},
        {"dp-blossom-tree", "@derelict"},
        {"dp-ruin-flowers", "@derelict"},
        {"dp-wild-tuft", "@derelict"},
        {"dp-activated-doralia", "@green"},
        {"dp-AtomicStates", "@sharded"},
        {"dp-Yumu", "@sharded"},
        {"dp-Yumu-working", "@sharded"},
        {"dp-Yumu-blinking", "@sharded"},
        {"dp-Yumu-gracias", "@sharded"},
        {"dp-core-marine", "13"},
        {"dp-crystal-thorium-wall", "14"},
        {"white-tree", "@derelict"},
        {"boulder", "@derelict"},
        {"basalt-boulder", "@derelict"}
    };

    static final int DP_FLOOR_MAX = 4;
    static final int ORE_BASE = FLOOR_LIST.length; // 36
    static final int ORE_MAX = ORE_BASE + ORE_LIST.length - 1; // 39
    static final int BLOCK_BASE = ORE_BASE + ORE_LIST.length; // 40
    static final int BLOCK_MAX = BLOCK_BASE + BLOCK_LIST.length - 1; // 55
    static final int DP_BLOCK_MAX = BLOCK_BASE + 12; // 52 (dp-crystal-thorium-wall)

    static final java.util.Map<String, Integer> FLOOR_KINDS = new HashMap<>();
    static final java.util.Map<String, Integer> ORE_KINDS = new HashMap<>();
    static final java.util.Map<String, Integer> BLOCK_KINDS = new HashMap<>();
    static {
        if (BLOCK_MAX > 63) throw new RuntimeException("Kind table overflow: " + BLOCK_MAX);
        for (int i = 0; i < FLOOR_LIST.length; i++) FLOOR_KINDS.put(FLOOR_LIST[i], i);
        for (int i = 0; i < ORE_LIST.length; i++) ORE_KINDS.put(ORE_LIST[i], ORE_BASE + i);
        for (int i = 0; i < BLOCK_LIST.length; i++) BLOCK_KINDS.put(BLOCK_LIST[i][0], BLOCK_BASE + i);
    }

    static boolean isDpKind(int k) {
        return (k >= 0 && k <= DP_FLOOR_MAX)
            || (k >= ORE_BASE && k <= ORE_MAX)
            || (k >= BLOCK_BASE && k <= DP_BLOCK_MAX);
    }

    static void addRunList(List<Run> runs, int kind, int x0, int y, int totalLen) {
        int cur = x0, rem = totalLen;
        while (rem > 0) {
            int chunk = Math.min(rem, 63);
            runs.add(new Run(kind, cur, y, chunk));
            cur += chunk;
            rem -= chunk;
        }
    }

    static void emitKindDispatch(StringBuilder sb, String pfx) {
        // Set tgt (and tm for blocks), jump to _wf / _wo / _wb
        for (int k = 0; k < FLOOR_LIST.length; k++) {
            sb.append("jump ").append(pfx).append("_f").append(k).append(" equal k ").append(k).append("\n");
        }
        for (int k = ORE_BASE; k <= ORE_MAX; k++) {
            sb.append("jump ").append(pfx).append("_o").append(k).append(" equal k ").append(k).append("\n");
        }
        for (int k = BLOCK_BASE; k <= BLOCK_MAX; k++) {
            sb.append("jump ").append(pfx).append("_b").append(k).append(" equal k ").append(k).append("\n");
        }
        sb.append("jump ").append(pfx).append("_nxt always 0 0\n");
        for (int k = 0; k < FLOOR_LIST.length; k++) {
            String tok = (k <= DP_FLOOR_MAX) ? "@dp-" + FLOOR_LIST[k].substring(3) : "@" + FLOOR_LIST[k];
            sb.append(pfx).append("_f").append(k).append(":\nset tgt ").append(tok).append("\njump ").append(pfx).append("_wf always 0 0\n");
        }
        for (int k = ORE_BASE; k <= ORE_MAX; k++) {
            String name = ORE_LIST[k - ORE_BASE];
            sb.append(pfx).append("_o").append(k).append(":\nset tgt @").append(name).append("\njump ").append(pfx).append("_wo always 0 0\n");
        }
        for (int k = BLOCK_BASE; k <= BLOCK_MAX; k++) {
            String[] e = BLOCK_LIST[k - BLOCK_BASE];
            sb.append(pfx).append("_b").append(k).append(":\nset tgt @").append(e[0]).append("\nset tm ").append(e[1]).append("\njump ").append(pfx).append("_wb always 0 0\n");
        }
    }

    // A fixed-width, column-major run table. Adjacent runs often have the same y
    // and repeat the same lengths and kinds on the next row. Storing the three
    // columns separately keeps those repeats visible to the game's compressor.
    // BIAS covers all values in U+0100..U+10FF, outside escapes and surrogates.
    static String encodeRuns(List<Run> runs) {
        StringBuilder lit = new StringBuilder(runs.size() * 3);
        for (Run r : runs) lit.append((char)(BIAS + r.x0));
        for (Run r : runs) lit.append((char)(BIAS + r.y));
        for (Run r : runs) lit.append((char)(BIAS + (r.len << 6) + r.kind));
        return lit.toString();
    }

    // curS[0..n) = x, [n..2n) = y, [2n..3n) = length and kind.
    static void readRun(StringBuilder sb, String index) {
        sb.append("read x0 curS ").append(index).append("\nop sub x0 x0 ").append(BIAS).append("\n")
          .append("op add off ").append(index).append(" n\nread y curS off\nop sub y y ").append(BIAS).append("\n")
          .append("op add off off n\nread pair curS off\nop sub pair pair ").append(BIAS).append("\n")
          .append("op and k pair 63\nop shr ln pair 6\n");
    }

    // Bound actual tile mutations, not RLE runs (one run can span 63 tiles).
    // All three layers share a counter. Do not yield in the middle of a write.
    static void terrainWrite(StringBuilder sb, String label, String layer, String value, int budget) {
        if (!layer.equals("block")) {
            sb.append("getblock ").append(layer).append(" oldTile x y\n")
              .append("jump ").append(label).append(" equal oldTile ").append(value).append("\n");
        }
        sb.append("setblock ").append(layer).append(" ").append(value)
          .append(layer.equals("block") ? " x y tm 0\n" : " x y @derelict 0\n");
        terrainBudget(sb, label, budget);
    }

    static void terrainBudget(StringBuilder sb, String label, int budget) {
        sb.append("op add mutations mutations 1\n")
          .append("jump ").append(label).append(" lessThan mutations ").append(budget).append("\n")
          .append("set mutations 0\nwait 0\n").append(label).append(":\n");
    }

    /**
     * Generates a band WP that:
     *   1. (If bootDp == true) runs a 1-time DP boot decode pass over its DP-only runs.
     *   2. Loops forever waiting on cell1 slot 0 (reqSeq), binary-searching its sorted full-terrain
     *      runs by y in O(log N) to restore the current part of a 64x64 drag.
     * Note: dark-panel-2 grid dots inside bays are emitted procedurally on restore to save ~4 KB.
     */
    static String buildRestoreBandWp(List<Run> allRunsSorted, int bandId, int minY, int maxY, boolean bootDp) {
        StringBuilder sb = new StringBuilder();
        sb.append("setrate 1000\n");
        sb.append("jump L_done equal @client 1\n");

        // Each literal has at most 3,600 code points, 8.4 KB in UTF-8.
        List<List<Run>> chunks = new ArrayList<>();
        int maxRunsPerStr = 1200;
        for (int i = 0; i < allRunsSorted.size(); i += maxRunsPerStr) {
            chunks.add(allRunsSorted.subList(i, Math.min(i + maxRunsPerStr, allRunsSorted.size())));
        }

        // Optional 1-time DP boot restore pass (WP-replacement variant ONLY!)
        if (bootDp) {
            sb.append("jump L_wait_init strictEqual @dp-hot-spring null\n");
            // Encode dpRuns inline in a single compact pass by iterating full chunks & filtering isDpKind!
            // That reuses the exact same string literals instead of duplicating DP runs in the WP!
            for (int ci = 0; ci < chunks.size(); ci++) {
                String lit = encodeRuns(chunks.get(ci));
                sb.append("set d").append(ci).append(" \"").append(lit).append("\"\n");
            }
            sb.append("set ci 0\n");
            sb.append("L_bt_c:\n");
            sb.append("jump L_wait_init greaterThanEq ci ").append(chunks.size()).append("\n");
            for (int ci = 0; ci < chunks.size(); ci++) {
                sb.append("jump L_btc_").append(ci).append(" equal ci ").append(ci).append("\n");
            }
            for (int ci = 0; ci < chunks.size(); ci++) {
                sb.append("L_btc_").append(ci).append(":\nset curS d").append(ci).append("\nset n ").append(chunks.get(ci).size()).append("\njump L_bt_go always 0 0\n");
            }
            sb.append("L_bt_go:\n");
            sb.append("set i 0\n");
            sb.append("L_bt_l:\n");
            sb.append("jump L_bt_cn greaterThanEq i n\n");
            readRun(sb, "i");
            sb.append("op add i i 1\n");
            // Filter: ONLY DP kinds (0..4, 36..39, 40..52)
            sb.append("jump L_bt_dp lessThanEq k ").append(DP_FLOOR_MAX).append("\n");
            sb.append("jump L_bt_l lessThan k ").append(ORE_BASE).append("\n");
            sb.append("jump L_bt_l greaterThan k ").append(DP_BLOCK_MAX).append("\n");
            sb.append("L_bt_dp:\nop add x1 x0 ln\nset x x0\nset tm @derelict\n");
            emitKindDispatch(sb, "LB");
            // Only the compatibility map has a one-time DP terrain replay.
            sb.append("LB_wf:\n");
            terrainWrite(sb, "LB_next_floor", "floor", "tgt", 32);
            sb.append("op add x x 1\njump LB_wf lessThan x x1\njump L_bt_l always 0 0\nLB_wo:\n");
            terrainWrite(sb, "LB_next_ore", "ore", "tgt", 32);
            sb.append("op add x x 1\njump LB_wo lessThan x x1\njump L_bt_l always 0 0\nLB_wb:\n");
            terrainWrite(sb, "LB_next_block", "block", "tgt", 32);
            sb.append("op add x x 1\njump LB_wb lessThan x x1\njump L_bt_l always 0 0\n");
            sb.append("LB_nxt:\njump L_bt_l always 0 0\n");
            sb.append("L_bt_cn:\nop add ci ci 1\njump L_bt_c always 0 0\n");
        } else {
            for (int ci = 0; ci < chunks.size(); ci++) {
                String lit = encodeRuns(chunks.get(ci));
                sb.append("set d").append(ci).append(" \"").append(lit).append("\"\n");
            }
        }

        // Wait & binary-search erase-restore loop
        sb.append("L_wait_init:\n");
        sb.append("set lastSeq 0\nset lastRestore 0\n");
        if (minY <= 445 && maxY >= 423) sb.append("set lastNorth 0\n");
        sb.append("L_wait:\nset erasing 0\njump L_wait_slp strictEqual cell1 null\n");
        // The public restore pulse is independent of simultaneous eraser requests.
        if (minY <= 270 && maxY >= 174) {
            sb.append("read serial cell1 6\njump L_erase equal serial lastRestore\nset lastRestore serial\n");
            sb.append("set rx0 179\nset rx1 269\nset ry0 174\nset ry1 270\njump L_scan always 0 0\nL_erase:\n");
        }
        // The same restore pulse repairs the twin kilns. Keep this rectangle
        // separate so a harbor reset never reaches the lab or the adjacent bays.
        if (minY <= 445 && maxY >= 423) {
            sb.append("read serial cell1 6\njump L_after_kilns equal serial lastNorth\nset lastNorth serial\n");
            sb.append("set rx0 192\nset rx1 256\nset ry0 423\nset ry1 445\njump L_scan always 0 0\nL_after_kilns:\n");
        }
        sb.append("read seq cell1 0\n");
        sb.append("jump L_wait_slp equal seq lastSeq\n");
        sb.append("set lastSeq seq\nset erasing 1\n");
        sb.append("read rx0 cell1 1\nread ry0 cell1 2\nread rx1 cell1 3\nread ry1 cell1 4\n");
        sb.append("jump L_wait_slp greaterThan ry0 ").append(maxY).append("\n");
        sb.append("jump L_wait_slp lessThan ry1 ").append(minY).append("\n");

        sb.append("L_scan:\n");
        // Binary search each overlapping chunk!
        for (int ci = 0; ci < chunks.size(); ci++) {
            List<Run> ch = chunks.get(ci);
            int cMinY = ch.get(0).y;
            int cMaxY = ch.get(ch.size() - 1).y;
            String pfx = "LE" + bandId + "_" + ci;
            sb.append("jump ").append(pfx).append("_skip greaterThan ry0 ").append(cMaxY).append("\n");
            sb.append("jump ").append(pfx).append("_skip lessThan ry1 ").append(cMinY).append("\n");
            sb.append("set curS d").append(ci).append("\n");
            sb.append("set lo 0\nset hi ").append(ch.size()).append("\n");
            sb.append("set n ").append(ch.size()).append("\n");
            sb.append("jump L_bsearch_").append(ci).append(" always 0 0\n");
            sb.append("L_bsearch_").append(ci).append(":\n");
            sb.append("set retC ").append(ci).append("\n");
            sb.append("jump L_bs_go always 0 0\n");
            sb.append(pfx).append("_skip:\n");
        }
        // Publish completion after the entire scan, including non-overlapping bands.
        // Slots 0..6 remain compatible with the public, gallery and eraser controllers.
        sb.append("L_wait_slp:\njump L_nap equal acknowledged lastSeq\n")
          .append("jump L_nap strictEqual cell1 null\nwrite lastSeq cell1 ").append(8 + bandId)
          .append("\nset acknowledged lastSeq\nL_nap:\nwait 0.05\njump L_wait always 0 0\n");

        // Shared binary-search + bounded row-scan restore routine
        sb.append("L_bs_go:\n");
        sb.append("L_bs_loop:\n");
        sb.append("jump L_bs_found greaterThanEq lo hi\n");
        sb.append("op add mid lo hi\nop shr mid mid 1\n");
        sb.append("op add off mid n\nread my curS off\nop sub my my ").append(BIAS).append("\n");
        sb.append("jump L_bs_lo lessThan my ry0\n");
        sb.append("set hi mid\njump L_bs_loop always 0 0\n");
        sb.append("L_bs_lo:\nop add lo mid 1\njump L_bs_loop always 0 0\n");
        sb.append("L_bs_found:\n");
        sb.append("set idx lo\n");
        sb.append("L_er_l:\n");
        sb.append("jump L_bs_ret greaterThanEq idx n\n");
        readRun(sb, "idx");
        sb.append("jump L_bs_ret greaterThan y ry1\n");
        sb.append("op add ex1 x0 ln\nop sub ex1 ex1 1\n");
        sb.append("jump L_er_nxt lessThan ex1 rx0\n");
        sb.append("jump L_er_nxt greaterThan x0 rx1\n");
        sb.append("op max sx x0 rx0\nop min ex ex1 rx1\nop add ex ex 1\n")
          .append("jump L_bounds_ok greaterThan y 15\nop max sx sx 16\nop min ex ex 432\n")
          .append("jump L_er_nxt greaterThanEq sx ex\nL_bounds_ok:\nset x sx\nset tm @derelict\n");
        emitKindDispatch(sb, "LR");
        sb.append("LR_wf:\n")
          .append("set wfT tgt\n")
          .append("jump LR_wf_set notEqual tgt @dark-panel-3\n")
          .append("op mod gx x 8\n")
          .append("jump LR_wf_set notEqual gx 0\n")
          .append("op mod gy y 8\n")
          .append("jump LR_wf_set notEqual gy 0\n")
          .append("jump LR_wf_set lessThan y 20\n")
          .append("jump LR_wf_set greaterThan y 427\n")
          .append("jump LR_wf_dot lessThanEq x 171\n")
          .append("jump LR_wf_set lessThan x 276\n")
          .append("jump LR_wf_set greaterThan x 427\n")
          .append("jump LR_wf_dot always 0 0\n")
          .append("LR_wf_dot:\n")
          .append("jump LR_wf_set lessThan x 20\n")
          .append("set wfT @dark-panel-2\n")
          // A changed floor clears its overlay in the same packet. When the
          // floor already matches, remove ore only for a user erase, never a public refresh.
          .append("LR_wf_set:\ngetblock floor oldTile x y\n")
          .append("jump LR_keep_floor equal oldTile wfT\n")
          .append("setblock floor wfT x y @derelict 0\njump LR_edited always 0 0\n")
          .append("LR_keep_floor:\njump LR_next_floor equal erasing 0\n")
          .append("getblock ore cover x y\njump LR_next_floor equal cover @air\n")
          .append("setblock ore @air x y @derelict 0\nLR_edited:\n");
        terrainBudget(sb, "LR_next_floor", 12);
        sb.append("op add x x 1\n")
          .append("jump LR_wf lessThan x ex\n")
          .append("jump L_er_nxt always 0 0\n");
        sb.append("LR_wo:\n");
        terrainWrite(sb, "LR_next_ore", "ore", "tgt", 12);
        sb.append("op add x x 1\njump LR_wo lessThan x ex\njump L_er_nxt always 0 0\n");
        sb.append("LR_wb:\ngetblock block curBlk x y\njump LR_wbn notEqual curBlk @air\n");
        terrainWrite(sb, "LR_wbn", "block", "tgt", 12);
        sb.append("op add x x 1\njump LR_wb lessThan x ex\njump L_er_nxt always 0 0\n");
        sb.append("LR_nxt:\n");
        sb.append("L_er_nxt:\nop add idx idx 1\njump L_er_l always 0 0\n");
        sb.append("L_bs_ret:\n");
        for (int ci = 0; ci < chunks.size(); ci++) {
            sb.append("jump LE").append(bandId).append("_").append(ci).append("_skip equal retC ").append(ci).append("\n");
        }
        sb.append("jump L_wait_slp always 0 0\n");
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

    // Public rooms are outside all eight 38x32 player plinths. Positive Y points north.
    // Column order follows the approach from the central pier, splitting left and right.
    record Showcase(int x, int y, String color, String subject, String summary, String... samples) {}
    static final Showcase[] SHOWS = {
        new Showcase(210, 196, "e8f3ff", "蒸汽", "地热和阳光产汽，燃烧供热",
            "thermal-steamgenerator 热能蒸汽机 利用地热把水烧成临界蒸汽", "combustion-boiler 燃烧锅炉 消耗易燃物，提供热量", "solar-collector 太阳能集热阵列 用阳光加热水，产生临界蒸汽"),
        new Showcase(190, 196, "8abcd1", "储热", "热量随蒸汽运走，在远端释放",
            "heat-exchanger 热交换器 从相邻热源取热，把水变成蒸汽", "highpress-tank 高压气罐 储存临界蒸汽，缓冲供需波动", "phonon-waveguide 声子波导器 冷凝蒸汽，向前方供热"),
        new Showcase(238, 196, "ffb6c1", "嬗变", "浓缩钍与铅在嬗变室里变成钛和銰",
            "emagnetic-concentrator 电磁离心浓缩机 把钍离心浓缩，同时释放热量", "atomic-transmutator 原子嬗变室 产出钛和銰，副产临界蒸汽", "stirling-generator 斯特林热机 靠热源和冷冻液之间的温差发电"),
        new Showcase(258, 196, "79d86f", "多诺", "辐照巨浪合金墙可取得多诺晶",
            "radioactive-bore 辐照增值仪 照射墙体，复制墙中的材料", "doralian-melter 多诺莉安熔炉 加热多诺晶与銰，熔成多诺莉安", "phase-quench-smelter 淬相冶金炉 淬冷熔融原料，提取万象合金"),
        new Showcase(210, 181, "efbc74", "供热", "蒸汽还原为热量，再分向三路",
            "infinite-heat-exchanger 无穷换热器 汇集四周热量，大量制取蒸汽", "infinite-heat-releaser 无穷释热器 把大流量蒸汽中的热量释放出来", "phonon-router 声子分流器 把热量均分给前方和左右两侧"),
        new Showcase(190, 181, "cb9bff", "纠缠", "接收仓消耗算子，取回节点里的货物",
            "operator-synthesizer 算子发生器 消耗算力和相织布，制造纠缠算子", "entangle-anchor 纠缠发送节点 暂存货物，等待接收仓请求", "entangle-vault 纠缠接收仓 消耗算子，接收装卸器所需的货物"),
        new Showcase(238, 181, "a499ff", "载荷", "两座跃迁门能跨海传送建筑和单位",
            "payload-forward-conveyor 载荷转送带 快速转运小型单位", "payload-forward-router 转送路由器 把载荷分送到不同方向", "warp-gate 跃迁门 在两门之间传送单位和建筑"),
        new Showcase(258, 181, "ff9266", "防线", "射流贯穿、弹簇压制、天基打击",
            "cutstream 切流 用高压射流贯穿一线敌人", "wasteland 荒原 散射弹簇，压制密集的敌群", "sundial 日晷 引导天基打击，优先锁定重甲单位")
    };

    // A broken shelf of rock or silt. The outer two bands follow the old tide line.
    // Clip to the bank so the five playable bridge tiles and the gallery never get wet.
    static void shoal(int cx, int cy, int rx, int ry, int seed, boolean sand) {
        for (int y = Math.max(205, cy - ry); y <= Math.min(243, cy + ry); y++) {
            for (int x = Math.max(180, cx - rx); x <= Math.min(268, cx + rx); x++) {
                if (Math.abs(y - 224) <= 3 || Math.abs(x - 224) <= 17) continue;
                double rough = smoothNoise(x * .33, y * .33, seed);
                double d = Math.hypot((x - cx) / (double)rx, (y - cy) / (double)ry) + .38 * (rough - .44);
                // Join the outer garden to land, even where two lobes overlap.
                int margin = Math.min(Math.min(x - 180, 268 - x), Math.min(y - 205, 243 - y));
                if (margin < 3) d -= (3 - margin) * .12;
                if (d > 1) continue;
                Floor existing = world.tile(x, y).floor();
                if (d > .53 && (existing == Blocks.grass || existing == Blocks.basalt ||
                    existing == Blocks.sand || existing == fl("dp-overgrown-plaza"))) continue;
                String floor = d > .84 ? "shallow-water" : d > .65 ? (sand ? "sand-water" : "darksand-water")
                    : d > .53 ? (sand ? "sand-floor" : "basalt") : d > .36 ? "dp-overgrown-plaza"
                    : rough < .32 ? "dp-weathered-paving" : "grass";
                if (margin == 0 && d > .4) floor = rough < .44 ? "dp-overgrown-plaza" : "dp-weathered-paving";
                world.tile(x, y).setFloor(fl(floor));
            }
        }
    }

    static void scatter(String block, int... xy) {
        Block prop = blk(block);
        for (int i = 0; i < xy.length; i += 2) {
            Tile t = world.tile(xy[i], xy[i + 1]);
            if (t.block() != Blocks.air) throw new IllegalStateException("Occupied scenery tile " + t);
            if (t.floor().isLiquid) t.setFloor(fl("dp-overgrown-plaza"));
            t.setBlock(prop, Team.derelict, 0);
        }
    }

    static void tidalQuays() {
        Floor pier = fl("dp-weathered-deck"), stone = fl("dp-weathered-paving");
        Floor wet = fl("dp-submerged-tile"), step = fl("metal-floor-4");
        Floor growth = fl("dp-overgrown-plaza"), grass = fl("grass");

        // Northwest. Parallel loading strips fade out below the waterline.
        shoal(184, 237, 10, 8, 73, false);
        shoal(190, 241, 8, 5, 74, false);
        shoal(199, 235, 6, 4, 75, false);
        setFloorRect(186, 228, 193, 235, pier);
        setFloorRect(187, 229, 192, 234, stone);
        for (int x : new int[]{187, 191}) {
            setFloorRect(x, 228, x, 234, step);
            setFloorRect(x, 235, x, x == 187 ? 239 : 237, wet);
        }
        setFloorRect(193, 233, 197, 234, wet);
        setFloorRect(193, 233, 194, 234, pier);
        setFloorRect(186, 233, 189, 235, growth);
        setFloorRect(189, 234, 190, 236, grass);
        scatter("dp-coastal-tree", 183,237, 186,241, 188,234, 198,235, 194,242);
        scatter("dp-blossom-tree", 185,238, 190,235);
        scatter("dp-wild-tuft", 184,235, 189,241, 191,240, 193,233, 200,236, 192,230);
        scatter("dp-ruin-flowers", 182,236, 184,239, 188,241, 189,233, 193,241, 199,234);

        // Northeast. Salt water seeps through an old octagonal foundation.
        shoal(264, 238, 8, 8, 82, true);
        shoal(263, 231, 6, 6, 83, false);
        setFloorRect(255, 228, 257, 235, pier);
        setFloorRect(255, 230, 257, 230, step);
        for (int y = -5; y <= 5; y++) for (int x = -6; x <= 6; x++) {
            int d = Math.max(Math.max(Math.abs(x) - 1, Math.abs(y)), Math.abs(x) + Math.abs(y) - 4);
            if (d > 5) continue;
            double n = smoothNoise(x * .32, y * .28, 44);
            Floor f = d == 5 ? wet : d == 4 ? pier : d == 3 ? stone : wet;
            if (x + y > -1 && d < 5) f = n > .65 ? stone : n > .46 ? growth : grass;
            if (x < -2 && y <= 0 && n < .54) f = wet;
            world.tile(257 + x, 236 + y).setFloor(f);
        }
        setFloorRect(249, 231, 253, 231, wet);
        setFloorRect(252, 232, 253, 232, wet);
        scatter("dp-blossom-tree", 265,239, 257,238);
        scatter("dp-coastal-tree", 263,237, 264,231, 259,236, 255,239, 262,230);
        scatter("dp-ruin-flowers", 264,238, 263,240, 262,231, 256,237, 258,239, 260,235);
        scatter("dp-wild-tuft", 265,236, 263,230, 254,238, 258,236, 260,233, 253,233);

        // Southwest. The outer wall has fallen below the reed bed.
        shoal(186, 210, 12, 7, 40, false);
        shoal(184, 216, 7, 6, 41, true);
        shoal(195, 207, 9, 5, 47, true);
        shoal(194, 216, 7, 3, 49, false);
        setFloorRect(190, 213, 192, 220, wet);
        setFloorRect(190, 217, 192, 220, pier);
        setFloorRect(192, 218, 194, 219, growth);
        for (int i = 0; i <= 6; i++) {
            int x = 194 + i, y = 208 + i;
            setFloorRect(x, y, x + 1, y, i == 3 || i >= 5 ? wet : pier);
        }
        scatter("dp-coastal-tree", 184,209, 186,211, 183,217, 196,206, 188,211, 194,216, 194,209);
        scatter("dp-blossom-tree", 184,212, 188,208, 192,217);
        scatter("dp-wild-tuft", 187,210, 185,208, 182,216, 184,218, 194,206, 195,217, 194,208, 197,211);
        scatter("dp-ruin-flowers", 185,210, 185,212, 183,215, 189,207, 193,207, 193,216, 196,215, 196,209);

        // Southeast. Shallow sand partially covers the submerged foundations.
        shoal(262, 209, 10, 7, 154, true);
        shoal(256, 208, 12, 5, 153, true);
        shoal(265, 215, 5, 6, 155, false);
        shoal(249, 212, 7, 5, 152, true);
        for (int x = 249; x < 266; x++) {
            int y = 208 + Math.max(0, x - 257);
            if (x % 6 < 4) setFloorRect(x, y, x, y + 1, wet);
        }
        setFloorRect(255, 217, 257, 220, pier);
        setFloorRect(255, 216, 257, 216, wet);
        setFloorRect(255, 218, 257, 218, step);
        setFloorRect(257, 217, 260, 217, wet);
        scatter("dp-coastal-tree", 264,209, 261,207, 248,212, 265,215, 253,207);
        scatter("dp-blossom-tree", 250,211, 262,211);
        scatter("dp-wild-tuft", 262,208, 258,207, 266,215, 247,211, 250,213, 254,206);
        scatter("dp-ruin-flowers", 263,208, 260,206, 249,212, 255,207, 264,214);
    }

    // Rainwater basins flank the console. A clipped rim and broken cross wall
    // distinguish the surviving intake from the abandoned settling pool.
    static void rainCourts() {
        Floor deck = fl("dp-weathered-deck"), paving = fl("dp-weathered-paving");
        Floor broken = fl("dp-overgrown-plaza"), grass = fl("grass");
        Floor wet = fl("dp-submerged-tile"), shallow = fl("shallow-water"), silt = fl("darksand-water");
        for (int side : new int[]{-1, 1}) {
            int cx = 224 + side * 38;
            for (int x = -6; x <= 6; x++) for (int y = -12; y <= 12; y++) {
                int X = cx + x * side, Y = 258 + y;
                int d = Math.max(Math.max(Math.abs(x), Math.abs(y) - 6), Math.abs(x) + Math.abs(y) - 9);
                if (d > 6) continue;
                double n = smoothNoise(.29 * X, .24 * Y, 33);
                double reach = Math.abs(x + 1.7 * Math.sin(.4 * y + side)) + 3.5 * n;
                Floor floor = d == 6 ? deck : d == 5 ? (n > .48 ? broken : paving) :
                    reach > 5.4 ? broken : reach > 4 || y > 6 ? grass : reach > 3.1 ? silt : shallow;
                if (d <= 5 && (y == 1 || y == 2)) floor = (side < 0 || x < 0) ? deck : wet;
                if (d <= 4 && y <= -8) floor = n > .55 ? wet : shallow;
                if (d <= 4 && y == 6) floor = wet;
                world.tile(X, Y).setFloor(floor);
            }
        }
        scatter("dp-coastal-tree", 182,263, 189,267, 182,254, 190,250, 259,266, 266,261, 266,249, 258,252);
        scatter("dp-blossom-tree", 184,267, 190,255, 264,266, 266,256);
        scatter("dp-ruin-flowers", 181,264, 185,268, 190,266, 181,255, 189,251,
            258,265, 263,267, 259,251, 261,248, 267,259);
        scatter("dp-wild-tuft", 181,253, 189,256, 183,249, 188,268, 257,263, 266,257, 267,251);
        scatter("dp-wild-tuft", 181,260, 183,260, 190,259, 259,260, 265,260);
    }

    // Narrow planting strips between archive rows. Leave all eight 38x32 lots
    // untouched, with a continuous aisle along the centre of each cross street.
    static void archiveGardens() {
        Floor paving = fl("dp-weathered-paving"), deck = fl("dp-weathered-deck");
        Floor grass = fl("grass"), broken = fl("dp-overgrown-plaza");
        for (int side : new int[]{-1, 1}) {
            int a = side < 0 ? 182 : 265;
            for (int row = 0; row <= 3; row++) {
                int top = 55 + row * 38;
                int start = a - side * (3 + ((row + side + 2) % 3) * 4);
                for (int k = 0; k <= 33; k++) {
                    int x = a - k * side;
                    int outer = Math.abs(x - start);
                    for (int i = 1; i <= 5; i++) {
                        boolean planted = outer <= 8 && (i == 1 || i == 5);
                        Floor f = planted ? (hash2(x, top + i, 7) < .42 ? broken : grass) :
                            i == 1 || i == 5 ? deck : paving;
                        world.tile(x, top + i).setFloor(f);
                    }
                }
                int y = (row + side + 1) % 2 == 0 ? top + 1 : top + 5;
                scatter(row % 2 == 0 ? "dp-coastal-tree" : "dp-blossom-tree", start, y);
                scatter("dp-ruin-flowers", start - 2 * side, y, start - 6 * side, top + 6 - (y - top));
                scatter("dp-wild-tuft", start + 2 * side, top + 1);
                scatter("dp-coastal-tree", start - 4 * side, y);
                scatter("dp-ruin-flowers", start - 3 * side, y);
                scatter("dp-wild-tuft", start - 5 * side, y);
            }
        }
    }

    // Remains of the heat station's seawater feed. Keep the hot spring, ore pads,
    // reset switch, isolation moat and all working space inside the lab unchanged.
    // The end of the north pier sits outside all five unit-clear rectangles.
    // Tile floors keep the bowls clear for all hit sizes and for the terrain restorer.
    static void incinerator() {
        Floor deck = fl("dp-weathered-deck"), paving = fl("dp-weathered-paving"), wet = fl("dp-submerged-tile");
        Floor steel = fl("metal-floor-2"), trim = fl("metal-floor"), shield = fl("metal-floor-5");
        Floor grate = fl("metal-tiles-7"), dark = fl("dark-panel-1"), joint = fl("metal-tiles-4");
        Floor charred = fl("char"), hot = fl("hotrock"), lava = fl("magmarock"), basalt = fl("basalt");
        // Clip only the new quays. Leave the old access lamp and the moat to the south intact.
        for (int y = 423; y <= 445; y++) for (int x = 192; x <= 256; x++) {
            int u = Math.abs(x - 224), v = Math.abs(y - 434);
            if (u + v > 37 || (u > 24 && v > 6)) continue;
            Tile t = world.tile(x, y);
            if (t.build != null) throw new IllegalStateException("Occupied furnace tile " + t);
            t.setBlock(Blocks.air);
            t.setOverlay(Blocks.air);
            Floor f = deck;
            if (u == 32 || u + v == 37 || v == 11) f = wet;
            if (u <= 24 && u + v <= 31 && v <= 10) f = paving;
            if (u <= 3) f = u == 3 ? trim : steel;
            if (u <= 3 && y > 430 && y < 440) f = u == 3 ? shield : dark;
            if (u <= 2 && y > 440) f = v == 10 ? joint : grate;
            if (u >= 23 && v <= 5) {
                // Twin exhaust flues, inspection bridges and an open water return.
                f = switch (v) {
                    case 5 -> u <= 30 ? trim : wet;
                    case 4 -> u <= 30 ? shield : wet;
                    case 3 -> u >= 30 ? wet : u == 25 || u == 29 ? joint : grate;
                    case 2 -> u <= 30 ? dark : wet;
                    case 1 -> u == 26 ? trim : wet;
                    default -> u > 26 ? fl("deep-water") : shield;
                };
            }
            t.setFloor(f);
        }
        for (int cx : new int[]{211, 237}) {
            for (int dx = -10; dx <= 10; dx++) for (int dy = -10; dy <= 10; dy++) {
                int a = Math.abs(dx), b = Math.abs(dy), minor = Math.min(a, b);
                int r = Math.max(Math.max(a, b), (2 * (a + b) + 2) / 3);
                if (r > 9 && (r > 10 || minor > 2)) continue;
                Floor f = switch (r) {
                    case 10 -> minor == 2 ? trim : grate;
                    case 9 -> minor <= 1 ? joint : b >= a && dy > 0 ? steel : shield;
                    case 8 -> minor <= 1 ? grate : trim;
                    case 7 -> minor <= 1 ? joint : dark;
                    case 6 -> minor == 0 || a == b ? grate : basalt;
                    case 5 -> minor <= 1 ? charred : hot;
                    case 4 -> minor == 0 ? hot : lava;
                    case 3 -> minor == 0 ? hot : charred;
                    default -> charred;
                };
                world.tile(cx + dx, 434 + dy).setFloor(f);
            }
        }
        scatter("dp-ruined-parapet", 195, 438, 197, 430, 250, 438, 253, 430, 226, 443);
        scatter("dp-wild-tuft", 194, 429, 198, 439, 203, 426, 222, 444, 245, 442, 252, 439);
    }

    static void northAqueduct() {
        Floor wet = fl("dp-submerged-tile"), deck = fl("dp-weathered-deck");
        Floor paving = fl("dp-weathered-paving"), grass = fl("grass"), broken = fl("dp-overgrown-plaza");
        for (int side : new int[]{-1, 1}) {
            for (int n = 7; n <= 40; n++) {
                int x = 224 + side * n;
                for (int y = 350; y <= 362; y++) {
                    int d = Math.abs(y - 356);
                    double v = smoothNoise(x * .18, y * .31, 12);
                    if (d + Math.max(0, Math.abs(n - 23) - 12) > 6) continue;
                    Floor f = d >= 5 ? (v > .6 ? broken : paving) :
                        d == 4 ? deck : d == 3 ? (v < .4 ? broken : grass) :
                        v < .25 ? wet : v < .58 ? fl("shallow-water") : fl("darksand-water");
                    if (n <= 10 || n >= 37) f = v > .5 ? broken : grass;
                    if (n == 13 || n == 14 || n == 29) f = d >= 4 || d <= 1 && n == 29 ? wet : deck;
                    world.tile(x, y).setFloor(f);
                }
            }
        }
        scatter("dp-wild-tuft", 194,360, 198,360, 197,352, 238,352, 252,360, 255,360);
        scatter("dp-coastal-tree", 186,355, 192,353, 206,359, 215,356, 233,357, 249,353, 262,355);
        scatter("dp-blossom-tree", 188,358, 201,353, 214,358, 241,359, 257,353);
        scatter("dp-wild-tuft", 187,353, 203,359, 213,357, 232,354, 250,359, 261,357);
        scatter("dp-ruin-flowers", 187,357, 196,353, 205,359, 216,357, 234,357, 247,353, 260,354);
    }

    // Draw a sheltered basin around an octagonal stone island. The dry spokes stay five tiles wide.
    static void centralBasin(List<LogicLink> lights) {
        Floor sea = fl("deep-water"), wake = fl("shallow-water"), quay = fl("dp-submerged-tile");
        Floor pier = fl("dp-weathered-deck"), stone = fl("dp-weathered-paving"), border = fl("metal-tiles-1");
        Floor road = fl("metal-floor-2"), dark = fl("metal-tiles-9"), inset = fl("metal-tiles-13");
        Floor trim = fl("metal-tiles-7"), grass = fl("grass"), step = fl("metal-floor-4");
        Floor growth = fl("dp-overgrown-plaza");
        for (int dx = -45; dx <= 45; dx++) {
            for (int dy = -20; dy <= 20; dy++) {
                int x = 224 + dx, y = 224 + dy, u = Math.abs(dx), v = Math.abs(dy);
                int a = Math.max(u, v), b = Math.min(u, v);
                int d = Math.max(a, u + v - 9);
                int coast = Math.max(Math.max(u - 42, v - 18), u + v - 52);
                Floor f = coast > 1 ? stone : coast == 1 ? border : coast == 0 ? pier :
                    coast == -1 ? quay : coast >= -3 ? wake : sea;
                if (d <= 16) f = d == 16 ? border : d == 15 ? pier :
                    d >= 13 ? stone : d == 12 ? trim : d == 11 ? step : dark;
                else if (d == 17) f = quay;
                else if (d <= 19) f = wake;
                if (b <= 3 && a >= 10) {
                    f = b == 3 ? border : (a >= 17 && a <= 41) ? pier : road;
                    if (b <= 2 && a > 16 && a % 6 == 0) f = step;
                }
                // Vegetation follows seams and the outer lip. Keep the central five tiles dry.
                double cover = smoothNoise(x * .21, y * .24, 96);
                if (b >= 4 && d >= 12 && d <= 16 && cover > .54) {
                    f = cover > .72 ? grass : growth;
                }
                if (b == 3 && a > 16 && cover > .70) f = growth;
                if (a <= 6 && u + v <= 9) f = (a == 6 || u + v == 9) ? trim : inset;
                if (a == 4 && u + v <= 6) f = road;
                world.tile(x, y).setFloor(f);
            }
        }
        tidalQuays();
        scatter("dp-wild-tuft", 210,230, 217,210, 231,238, 238,218);
        scatter("dp-ruin-flowers", 211,217, 230,211, 217,237, 238,230);
        // Keep the original parapets and all eight lamps on their existing tiles.
        for (int side : new int[]{-1, 1}) {
            for (int end : new int[]{-1, 1}) {
                int bx = 224 + 16 * side, by = 224 + 16 * end;
                for (int i = 0; i < 6; i++) {
                    int x = bx + side * (i + 1), y = by - end * i;
                    world.tile(x, y).setFloor(i < 4 ? pier : quay);
                    world.tile(x, y - end).setFloor(i < 4 ? pier : quay);
                    if (i < 4) world.tile(x, y).setBlock(blk("dp-ruined-parapet"));
                }
                setFloorRect(bx - 1, by - 1, bx + 1, by + 1, trim);
                addSceneLight(lights, bx, by);
                addSceneLight(lights, 224 + side * 32, 224 + end * 4);
                int tx = 224 + side * 10, ty = 224 + end * 10;
                for (int dx = -2; dx <= 3; dx++) for (int dy = -2; dy <= 2; dy++) {
                    if (Math.abs(dx) + Math.abs(dy) > 3 || dx + dy < -2) continue;
                    Floor f = dx + dy >= 3 ? pier : hash2(tx + dx, ty + dy, 93) < .35 ?
                        fl("dp-overgrown-plaza") : grass;
                    world.tile(tx + dx * side, ty + dy * end).setFloor(f);
                }
                scatter(end == side ? "dp-blossom-tree" : "dp-coastal-tree", tx, ty);
                scatter("dp-ruin-flowers", tx - side, ty, tx + 2 * side, ty + end);
                scatter("dp-wild-tuft", tx + side, ty - 2 * end);
                if (side == end) scatter("dp-coastal-tree", tx + 2 * side, ty - end);
            }
        }
    }

    static void caption(StringBuilder s, double x, double y, double size, String text) {
        s.append("op add mid mid 1\nmakemarker text mid ").append(x).append(' ').append(y).append(" true\n")
            .append("setmarker minimap mid 1 0 0\n")
            .append("print \"").append(text).append("\"\nsetmarker flushText mid 0 0 0\n")
            .append("setmarker fontSize mid ").append(size).append(" 0 0\nsetmarker drawLayer mid 87 0 0\n");
    }

    static void buildShowcases(List<LogicLink> lights) {
        Floor trim = fl("metal-tiles-7"), base = fl("dark-panel-3"), plinth = fl("metal-tiles-9");
        Floor frame = fl("metal-tiles-1"), step = fl("metal-floor-4");
        StringBuilder signs = new StringBuilder(), restore = new StringBuilder();
        StringBuilder focus = new StringBuilder(), details = new StringBuilder();
        int room = 0;
        caption(signs, 224, 212.4, 1.05, "[#ffd37f]南 · DP 建筑展廊");
        caption(signs, 224, 241.5, 0.9, "[#8abcd1]北 · 控制台");
        caption(signs, 199, 224, 0.88, "[#8abcd1]西港");
        caption(signs, 249, 224, 0.88, "[#8abcd1]东场");
        caption(signs, 224, 189, 0.92, "[#ffd37f]瞄准看用途");
        caption(signs, 224, 175, 0.95, "[#c0ceff]蓝图展台");
        setFloorRect(220, 171, 228, 203, trim);
        setFloorRect(222, 171, 226, 203, fl("metal-floor-2"));
        for (int y : new int[]{174, 188, 202}) {
            addSceneLight(lights, 221, y);
            addSceneLight(lights, 227, y);
        }
        for (Showcase hall : SHOWS) {
            int x = hall.x, y = hall.y;
            for (int dx = -9; dx <= 9; dx++) {
                for (int dy = -6; dy <= 6; dy++) {
                    int a = Math.abs(dx), b = Math.abs(dy);
                    if (a + b >= 15) continue;
                    Floor f = a == 9 || b == 6 || a + b == 14 ? frame : b == 5 ? trim : base;
                    world.tile(x + dx, y + dy).setFloor(f);
                }
            }
            caption(signs, x, y + 4.1, 1.40, "[#" + hall.color + "]" + hall.subject);
            caption(signs, x, y - 4.84, 1.0, "[#c0ceff]" + hall.summary);
            signs.append("set label").append(room).append(" mid\n");
            // Each placard is local to the player looking at it. Leave the other rooms at rest.
            focus.append("jump L_skip").append(room).append(" lessThan ax ").append(x - 9).append("\n")
                .append("jump L_skip").append(room).append(" greaterThanEq ax ").append(x + 9).append("\n")
                .append("jump L_skip").append(room).append(" lessThan ay ").append(y - 2.5).append("\n")
                .append("jump L_skip").append(room).append(" greaterThan ay ").append(y + 2.5).append("\n")
                .append("op sub hit ax ").append(x - 9).append("\nop div hit hit 6\nop floor hit hit 0\n")
                .append("op add hit hit ").append(room * 3).append("\njump L_focus_done always 0 0\n")
                .append("L_skip").append(room).append(":\n");
            details.append("set line \"[#c0ceff]").append(hall.summary).append("\"\n");
            for (int i = 0; i < hall.samples.length; i++) {
                String[] item = hall.samples[i].split(" ", 3);
                Block block = blk("dp-" + item[0]);
                int cx = x + 6 * (i - 1);
                int lo = -(block.size - 1) / 2, hi = block.size / 2;
                if (block.size > 5) throw new IllegalArgumentException("Oversize sample " + block.name);
                setFloorRect(cx - 2, y - 2, cx + 2, y + 2, plinth);
                setFloorRect(cx + lo, y + lo, cx + hi, y + hi, step);
                world.tile(cx, y).setBlock(block, Team.sharded, 0);
                caption(signs, cx, y - 3.13, 0.98, "[white]" + item[1]);
                details.append("select line equal hit ").append(room * 3 + i).append(" \"[#")
                    .append(hall.color).append("]").append(item[2]).append("\" line\n");
                restore.append("set specimen @").append(block.name).append("\nset cx ").append(cx)
                    .append("\nset cy ").append(y).append("\nset low ").append(lo).append("\nset high ").append(hi)
                    .append("\nop add resume @counter 1\njump L_sample always 0 0\n");
            }
            details.append("print line\nsetmarker flushText label").append(room).append(" 0 0 0\n");
            room++;
        }
        String code = readScript("harbor-gallery-wp.mlog")
            .replace("__FOCUS__", focus).replace("__DETAILS__", details)
            .replace("__CAPTIONS__", signs).replace("__EXHIBITS__", restore);
        placeHarborWp(13, 3, Team.sharded, code, List.of(link("cell1", world.tile(9, 2))));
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
        Block yumu0      = blk("dp-Yumu");
        Block yumuW      = blk("dp-Yumu-working");
        Block yumuB      = blk("dp-Yumu-blinking");
        Block yumuG      = blk("dp-Yumu-gracias");
        Block coreMarine = blk("dp-core-marine");

        // 1. Wipe entire 448x448 world
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                Tile t = world.tile(x, y);
                t.setBlock(Blocks.air);
                t.setOverlay(Blocks.air);
                t.setFloor(deepWater);
            }
        }

        // 2. Refined Multi-Tier Coastal Architecture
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
                    double m = n1 * 0.6 + n2 * 0.4;
                    if (m > 0.72 && n3 > 0.55) t.setFloor(grass);
                    else if (m > 0.57) t.setFloor(plaza);
                    else t.setFloor(paving);
                } else if (warp < 3.5) {
                    if (n3 > 0.66) t.setFloor(dacite);
                    else if (n1 > 0.58) t.setFloor(stone);
                    else if (n2 > 0.54) t.setFloor(plaza);
                    else t.setFloor(paving);
                } else if (warp < 5.8) {
                    if (n3 < 0.34) t.setFloor(basalt);
                    else if (n1 > 0.55) t.setFloor(deck);
                    else if (n2 > 0.45) t.setFloor(sand);
                    else t.setFloor(darksand);
                } else if (warp < 8.0) {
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

        // Outer-ring flora, boulders, and ruined parapet accents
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

        // All clearing processors share two (due tick, unit) pairs, one per kiln.
        world.tile(13, 11).setBlock(Blocks.worldCell, Team.sharded, 0);
        LogicLink cleanup = link("cell1", world.tile(13, 11));
        placeHarborWp(13, 12, Team.sharded, readScript("harbor-cleanup-wp.mlog"), List.of(cleanup));

        // Columns 1..10 in the vault have the same relative links. The code is
        // shared verbatim; @thisx identifies the hub, four PvP rooms, C1..4 or SE.
        for (int slot = 1; slot <= 10; slot++) {
            world.tile(slot, 11).setBlock(Blocks.worldCell, Team.sharded, 0);
        }

        // 4. NW 4-Team PvP Arena (P1..P4 = Teams 2, 3, 5, 6)
        int[][] pvpBays = {
            {20, 356, 91, 427, 2},
            {100, 356, 171, 427, 3},
            {20, 276, 91, 347, 5},
            {100, 276, 171, 347, 6},
        };
        for (int[] pb : pvpBays) {
            int x0 = pb[0], y0 = pb[1], x1 = pb[2], y1 = pb[3], tid = pb[4];
            int cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
            setRim(x0, y0, x1, y1, metal4);
            setBayFloorWithGrid(x0, y0, x1, y1, darkPanel3, darkPanel2);
            world.tile(cx, cy).setBlock(Blocks.coreFoundation, Team.get(tid), 0);
        }
        placeSwitch(173, 351, Team.sharded, false);
        placeHarborWp(6, 2, Team.sharded, withCleanup("harbor-pvp-wp.mlog", "cell1"), List.of(
            link("switch1", world.tile(173, 351)), cleanup,
            link("cell2", world.tile(2, 11)), link("cell3", world.tile(3, 11)),
            link("cell4", world.tile(4, 11)), link("cell5", world.tile(5, 11))
        ));

        // 5. NE 4-Bay Private Isolated Blueprint Core Area (C1..C4 = Teams 10, 11, 12, 13)
        int[][] coreBays = {
            {276, 356, 347, 427, 10, 0},
            {356, 356, 427, 427, 11, 1},
            {276, 276, 347, 347, 12, 2},
            {356, 276, 427, 347, 13, 3},
        };
        String[] coreCols = {"%6063d9", "%bf5c09", "%6818a3", "%3ab651"};
        // Public cell: eraser 0..5, gallery 6.
        world.tile(9, 2).setBlock(Blocks.worldCell, Team.sharded, 0);
        String coreTpl = withCleanup("harbor-core-bay-wp.mlog", "cell2");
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

            LightBuild tintLight = placeIlluminator(cx, y1 + 2, team, 0x00000000);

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
            placeHarborWp(x0 + 4, y0 - 2, team, bayCode, List.of(
                link("cell1", world.tile(6 + i, 11)),
                link("cell2", world.tile(13, 11)),
                link("illuminator1", tintLight.tile)
            ));
        }

        // 6. W Cross-Map Harbor & E Long-Range Pad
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
        for (int x = 336; x <= 368; x++) world.tile(x, 224).setFloor(metalFloor4);
        for (int y = 208; y <= 240; y++) world.tile(352, y).setFloor(metalFloor4);
        placeSwitch(274, 224, Team.sharded, false);
        clearLinks.add(link("switch6", world.tile(274, 224)));

        // 7. North Thermal & SINGLE Doralia Growth Observation Wing
        setRim(182, 276, 265, 347, metal1);
        for (int y = 276; y <= 347; y++) {
            for (int x = 182; x <= 265; x++) {
                double n = smoothNoise(x * 0.14, y * 0.14, 91);
                if (n > 0.68) world.tile(x, y).setFloor(stone);
                else if (n > 0.50) world.tile(x, y).setFloor(basalt);
                else world.tile(x, y).setFloor(dacite);
            }
        }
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
        world.tile(186, 338).setBlock(blossTree, Team.derelict, 0);
        world.tile(186, 314).setBlock(whiteTree, Team.derelict, 0);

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

        // 8. The console sits north of the central harbor.
        List<LogicLink> sceneLightLinks = new ArrayList<>();
        addSceneLight(sceneLightLinks, 198, 266); // Master color must be illuminator1.
        northAqueduct();
        incinerator();
        rainCourts();
        centralBasin(sceneLightLinks);
        world.tile(224, 224).setBlock(Blocks.coreCitadel, Team.sharded, 0);
        world.tile(218, 228).setBlock(yumu0, Team.sharded, 0);
        world.tile(230, 228).setBlock(yumuW, Team.sharded, 0);
        world.tile(218, 220).setBlock(yumuB, Team.sharded, 0);
        world.tile(230, 220).setBlock(yumuG, Team.sharded, 0);

        // Open Glass Console Deck + dual HUB config lamps:
        //   - hubAmbLight  (198,258): global ambient darkness/lighting tint (UNLINKED from sceneLightLinks)
        //   - hubSceneLight(198,266): master color/brightness/toggle for all atmospheric scene lamps
        setRim(194, 246, 254, 270, metal7);
        setFloorRect(194, 246, 254, 270, darkPanel1);
        LightBuild hubAmbLight = placeIlluminator(198, 258, Team.sharded, 0xFFFFFFFF);
        // HUB Console corners (4)
        addSceneLight(sceneLightLinks, 202, 247);
        addSceneLight(sceneLightLinks, 252, 247);
        addSceneLight(sceneLightLinks, 202, 269);
        addSceneLight(sceneLightLinks, 252, 269);
        // North Thermal & Doralia Wing (5)
        addSceneLight(sceneLightLinks, 186, 325);
        addSceneLight(sceneLightLinks, 217, 325);
        addSceneLight(sceneLightLinks, 245, 302);
        addSceneLight(sceneLightLinks, 221, 366);
        addSceneLight(sceneLightLinks, 227, 366);
        // West Harbor & East Pad (6)
        addSceneLight(sceneLightLinks, 64, 203);
        addSceneLight(sceneLightLinks, 64, 244);
        addSceneLight(sceneLightLinks, 173, 228);
        addSceneLight(sceneLightLinks, 274, 220);
        addSceneLight(sceneLightLinks, 274, 228);
        addSceneLight(sceneLightLinks, 430, 224);
        // SW B1..B4 crossroads & coast (3)
        addSceneLight(sceneLightLinks, 95, 95);
        addSceneLight(sceneLightLinks, 18, 173);
        addSceneLight(sceneLightLinks, 95, 18);
        // NW PvP crossroads & toolbar sconces (3)
        addSceneLight(sceneLightLinks, 95, 351);
        addSceneLight(sceneLightLinks, 74, 272);
        addSceneLight(sceneLightLinks, 118, 272);
        // NE C1..C4 crossroads & walkways (3) — bay tint lamps stay UNLINKED!
        addSceneLight(sceneLightLinks, 351, 351);
        addSceneLight(sceneLightLinks, 274, 351);
        addSceneLight(sceneLightLinks, 351, 274);
        // Cardinal N & W coastal lighthouses (2)
        addSceneLight(sceneLightLinks, 224, 430);
        addSceneLight(sceneLightLinks, 18, 224);

        SwitchBuild swEcoBack    = placeSwitch(198, 254, Team.sharded, false);
        SwitchBuild swRestBack   = placeSwitch(198, 250, Team.sharded, false);
        SwitchBuild swEraserBack = placeSwitch(198, 246, Team.sharded, false);

        // 9. South Official Blueprint Archive Gallery (6 atmospheric promenade lamps)
        setFloorRect(220, 22, 227, 170, metal7);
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
            }
        }
        archiveGardens();
        addSceneLight(sceneLightLinks, 220, 38);
        addSceneLight(sceneLightLinks, 227, 76);
        addSceneLight(sceneLightLinks, 220, 114);
        addSceneLight(sceneLightLinks, 227, 152);
        addSceneLight(sceneLightLinks, 220, 18);
        addSceneLight(sceneLightLinks, 227, 18);

        // 10. SE Equal 2-Way DP Weapon Firing Range v3.2 (276..427, 20..169)
        setRim(276, 20, 427, 169, metal1);
        setBayFloorWithGrid(276, 20, 427, 169, darkPanel3, darkPanel2);
        setFloorRect(284, 20, 310, 169, metalFloor2);
        setFloorRect(422, 20, 427, 169, basalt);
        for (int y = 20; y <= 169; y++) {
            if (hash2(422, y, 17) > 0.5) world.tile(422, y).setFloor(carbonStone);
        }
        // Single equal horizontal divider: y=94..95 (Top: Unit Target 96..169 | Bottom: Custom Target 20..93)
        setFloorRect(276, 94, 427, 95, metal1);
        // Bottom vertical divider stripe (x=351..352, y=20..93) separating friendly Left vs Team 14 Right
        setFloorRect(351, 20, 352, 93, metal4);
        for (int rx = 310; rx <= 420; rx += 5) {
            for (int y = 20; y <= 168; y++) {
                if (y == 94 || y == 95) continue;
                if (y % 8 == 0) world.tile(rx, y).setFloor((rx - 310) % 20 == 0 ? metalFloor5 : metalFloor);
            }
        }
        // Payload-router unit selector at (279, 154) — cleanly left of aligned x=282..315 panels!
        Tile prTile = world.tile(279, 154);
        prTile.setBlock(Blocks.payloadRouter, Team.sharded, 0);
        if (prTile.build instanceof PayloadRouterBuild prb) {
            prb.sorted = UnitTypes.fortress;
        }
        // 4 atmospheric SE Range HUD & landmark lights (leaving downrange firing bays moody at night)
        addSceneLight(sceneLightLinks, 280, 98);
        addSceneLight(sceneLightLinks, 315, 137);
        addSceneLight(sceneLightLinks, 351, 94);
        addSceneLight(sceneLightLinks, 379, 24);

        // A real respawn point for custom targets, well off the main firing line.
        Team customTeam = Team.get(14);
        setFloorRect(420, 21, 426, 27, metal4);
        world.tile(423, 24).setBlock(Blocks.coreNucleus, customTeam, 0);

        // Pre-seed Bottom-Right default wall array (y=58..80) + 7x7 tar patch (x=376..382, y=34..40)
        for (int wy = 58; wy <= 78; wy += 2) {
            world.tile(368, wy).setBlock(Blocks.plastaniumWallLarge, customTeam, 0);
            world.tile(372, wy).setBlock(Blocks.plastaniumWallLarge, customTeam, 0);
            world.tile(378, wy).setBlock(Blocks.surgeWallLarge, customTeam, 0);
        }
        for (int wy = 58; wy <= 79; wy++) {
            world.tile(384, wy).setBlock(blk("dp-crystal-thorium-wall"), customTeam, 0);
        }
        world.tile(388, 69).setBlock(Blocks.thoriumReactor, customTeam, 0);
        setFloorRect(376, 34, 382, 40, tar);

        // 4 Backup edge-triggered switches for SE range (mode / swarm / full reset / custom bay reset)
        SwitchBuild rsw1 = placeSwitch(278, 150, Team.sharded, false); // cycle Fixed/Moving
        SwitchBuild rsw2 = placeSwitch(278, 134, Team.sharded, false); // toggle Golden-Angle Swarm
        SwitchBuild rsw3 = placeSwitch(278, 118, Team.sharded, false); // full Range Reset
        SwitchBuild rsw4 = placeSwitch(278, 56, Team.sharded, false);  // custom bay reset

        // 11. SW Hidden Mechanism WP Vault (x=1..14, y=1..14)
        setFloorRect(1, 1, 14, 14, darkPanel3);
        world.tile(3, 2).setBlock(Blocks.worldCell, Team.sharded, 0); // Ecology gate cell
        world.tile(7, 3).setBlock(Blocks.worldCell, Team.sharded, 0); // DPS ring buffer cell

        clearLinks.add(cleanup);
        placeHarborWp(2, 2, Team.sharded, withCleanup("harbor-bay-clear-wp.mlog", "cell1"), clearLinks);
        placeHarborWp(4, 2, Team.sharded, readScript("harbor-public-wp.mlog"), List.of(
            link("cell3", world.tile(1, 11)),
            link("illuminator1", hubAmbLight.tile),
            link("cell1", world.tile(3, 2)),
            link("switch1", swEcoBack.tile),
            link("switch2", swRestBack.tile),
            link("cell2", world.tile(9, 2))
        ));
        placeHarborWp(5, 2, Team.sharded, readScript("harbor-markers-wp.mlog"), List.of());
        placeHarborWp(7, 2, Team.sharded, withCleanup("harbor-range-wp.mlog", "cell3"), List.of(
            link("switch1", rsw1.tile),
            link("switch2", rsw2.tile),
            link("switch3", rsw3.tile),
            link("switch4", rsw4.tile),
            link("router1", prTile),
            link("cell1", world.tile(7, 3)),
            link("cell2", world.tile(10, 11)),
            link("cell3", world.tile(13, 11))
        ));
        placeHarborWp(8, 2, Team.sharded, readScript("harbor-custom-target-wp.mlog"), List.of());
        placeHarborWp(10, 2, Team.sharded, withCleanup("harbor-eraser-wp.mlog", "cell3"), List.of(
            link("cell2", world.tile(1, 11)),
            link("cell1", world.tile(9, 2)),
            link("switch1", swEraserBack.tile),
            link("cell3", world.tile(13, 11))
        ));
        buildShowcases(sceneLightLinks);
        placeHarborWp(11, 3, Team.sharded, readScript("harbor-lighting-wp.mlog"), sceneLightLinks);
        placeHarborWp(12, 3, Team.sharded, readScript("harbor-range-status-wp.mlog"), List.of(
            link("cell2", world.tile(10, 11)),
            link("cell1", world.tile(7, 3))
        ));

        // Keep guards off the station and core loops. Their row-1 x coordinates
        // reuse the station IDs. At x=12..15 each fence scans one lane of all four PvP teams.
        String patrol = readScript("harbor-build-patrol-wp.mlog");
        String fence = readScript("harbor-pvp-fence-wp.mlog");
        for (int slot = 2; slot <= 10; slot++) {
            if (world.build(slot, 1) != null) throw new IllegalStateException("Patrol slot occupied " + slot);
            placeHarborWp(slot, 1, Team.sharded, patrol, List.of());
            if (slot <= 5) {
                if (world.build(slot + 10, 1) != null) throw new IllegalStateException("Fence slot occupied " + slot);
                placeHarborWp(slot + 10, 1, Team.sharded, fence, List.of());
            }
        }

        // One local pointer per client. The feedback processor only reads the displayed controls.
        placeHarborWp(14, 3, Team.sharded, readScript("harbor-feedback-wp.mlog"), List.of());

        // 4x Parallel Doralia Ore & Activated Doralia Purge Band WPs (shared ecoCell at (3,2))
        String purgeTpl = readScript("harbor-doralia-purge-wp.mlog");
        int[][] purgeBands = {
            {11, 16,  119, 2, 1},
            {12, 120, 223, 3, 0},
            {13, 224, 327, 4, 0},
            {14, 328, 431, 5, 0}
        };
        for (int[] pb : purgeBands) {
            String pCode = purgeTpl
                .replace("__Y0__", String.valueOf(pb[1]))
                .replace("__Y1__", String.valueOf(pb[2]))
                .replace("__BUSY_SLOT__", String.valueOf(pb[3]))
                .replace("__KILL_SEEDS__", String.valueOf(pb[4]));
            placeHarborWp(pb[0], 2, Team.sharded, pCode, List.of(
                link("cell1", world.tile(3, 2))
            ));
        }

        // 9x Entangle logistics + operator pairs for teams 1,2,3,5,6,10,11,12,13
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

        // TWO Scathe anti-missile WPs
        String scatheSrc = readScript("scathe-antimissile-wp.mlog");
        placeWp(4, 10, Team.sharded, patchTeamRange(scatheSrc, 1, 6, false), List.of());
        placeWp(5, 10, Team.sharded, patchTeamRange(scatheSrc, 10, 13, false), List.of());

        String config = readScript("harbor-station.mlog");
        String items = readScript("harbor-item.mlog");
        String controller = readScript("harbor-ui-hub-wp.mlog").replace("__STATION__", config).replace("__ITEM__", items);
        String view = readScript("harbor-console-view-wp.mlog").replace("__STATION__", config)
            .replace("__GUARD_URL__", GUARD_URL)
            .replace("__ITEM__", items).replace("__COUNT_ITEM__", items.replace("L_", "L_count_"));
        String keypad = readScript("harbor-keypad-wp.mlog");
        for (int slot = 1; slot <= 10; slot++) {
            var panel = List.of(link("cell1", world.tile(slot, 11)));
            if (slot < 10) {
                placeHarborWp(slot, 9, Team.sharded, view, panel);
                placeHarborWp(slot, 13, Team.sharded, controller, panel);
            }
            placeHarborWp(slot, 14, Team.sharded, keypad, panel);
        }

        // Two independent MCV banks and one local display for both ranges.
        String mcvSrc = readScript("mcv-core-wp.mlog");
        world.tile(2, 12).setBlock(Blocks.worldCell, Team.sharded, 0);
        placeWp(1, 12, Team.sharded, patchTeamRange(mcvSrc, 1, 6, false), List.of(
            link("cell1", world.tile(2, 12))
        ));
        String hud = patchTeamRange(readScript("mcv-display-wp.mlog"), 1, 13, false)
            .replace("set gap.from 0", "set gap.from 7")
            .replace("set gap.to 0", "set gap.to 9");
        placeWp(4, 12, Team.sharded, hud, List.of());
        world.tile(7, 12).setBlock(Blocks.worldCell, Team.sharded, 0);
        placeWp(6, 12, Team.sharded, patchTeamRange(mcvSrc, 10, 13, true), List.of(
            link("cell1", world.tile(7, 12))
        ));
    }

    static boolean isBayGridDot(int x, int y) {
        return (x % 8 == 0 && y % 8 == 0)
            && y >= 20 && y <= 427
            && ((x >= 20 && x <= 171) || (x >= 276 && x <= 427));
    }

    Integer effectiveFloorKind(int x, int y, Set<String> unknownFloors) {
        String fn = world.tile(x, y).floor().name;
        if (fn.equals("dark-panel-2") && isBayGridDot(x, y)) {
            return FLOOR_KINDS.get("dark-panel-3");
        }
        if (fn.equals("dark-panel-3") && isBayGridDot(x, y)) {
            throw new RuntimeException("Unexpected dark-panel-3 at bay grid dot (" + x + "," + y + ")");
        }
        Integer k = FLOOR_KINDS.get(fn);
        if (k == null) unknownFloors.add(fn);
        return k;
    }

    List<Run> collectFullTerrainRuns() {
        List<Run> runs = new ArrayList<>();
        Set<String> unknownFloors = new TreeSet<>();
        for (int y = 0; y < H; y++) {
            int x = 0;
            while (x < W) {
                Integer k = effectiveFloorKind(x, y, unknownFloors);
                if (k == null) { x++; continue; }
                int x0 = x;
                x++;
                while (x < W && Objects.equals(effectiveFloorKind(x, y, unknownFloors), k)) x++;
                addRunList(runs, k, x0, y, x - x0);
            }
            x = 0;
            while (x < W) {
                Tile t = world.tile(x, y);
                Integer k = ORE_KINDS.get(t.overlay().name);
                if (k == null) { x++; continue; }
                int x0 = x;
                while (x < W && Objects.equals(ORE_KINDS.get(world.tile(x, y).overlay().name), k)) x++;
                addRunList(runs, k, x0, y, x - x0);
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
            }
        }
        if (!unknownFloors.isEmpty()) {
            throw new RuntimeException("Unmapped floors in terrain RLE: " + unknownFloors);
        }
        // Strictly sort by y then x0 so binary search works cleanly!
        runs.sort(Comparator.comparingInt((Run r) -> r.y).thenComparingInt(r -> r.x0));
        return runs;
    }

    void placeRestoreBandWps(List<Run> allRuns, boolean bootDp, String label) throws IOException {
        // Partition runs into y-contiguous bands fitting strictly under 58 KB raw & 14.5 KB zlib!
        int wpIdx = 0;
        int pos = 0;
        int totalRuns = allRuns.size();
        while (pos < totalRuns) {
            // Keep six parallel decoders, with a common row owned by just one
            // processor. An overlay must never race another band laying its floor.
            int left = Math.max(1, 6 - wpIdx);
            int take = Math.min(4800, (totalRuns - pos + left - 1) / left);
            String code;
            int minY, maxY;
            while (true) {
                while (take > 0 && pos + take < totalRuns &&
                    allRuns.get(pos + take - 1).y == allRuns.get(pos + take).y) take--;
                if (take == 0) throw new IllegalStateException("Terrain row does not fit a processor");
                List<Run> slice = allRuns.subList(pos, pos + take);
                minY = slice.get(0).y;
                maxY = slice.get(slice.size() - 1).y;
                code = buildRestoreBandWp(slice, wpIdx, minY, maxY, bootDp);
                int rawLen = code.getBytes(StandardCharsets.UTF_8).length;
                int zLen = compressedSize(code);
                if (rawLen <= 62000 && zLen <= 14500) break;
                if (take <= 50) throw new RuntimeException("Band slice too small to fit: raw=" + rawLen + " z=" + zLen);
                take = Math.max(50, take * 3 / 4);
            }
            int wx = 434 + (wpIdx % 12);
            int wy = 2 + (wpIdx / 12);
            placeWp(wx, wy, Team.sharded, code, List.of(
                link("cell1", world.tile(9, 2))
            ));
            System.out.printf("  [%s] Restore WP#%d at (%d,%d): y=%d..%d, %d runs, %d B raw, %d B zlib%n",
                label, wpIdx, wx, wy, minY, maxY, take, code.getBytes(StandardCharsets.UTF_8).length, compressedSize(code));
            pos += take;
            wpIdx++;
        }
        if (wpIdx != 6) throw new IllegalStateException("Update the six eraser acknowledgements for " + wpIdx + " terrain bands");
    }

    void stripStaticDpForWpVariant() {
        // Gallery buildings have their own roster, outside the 6-bit terrain dictionary.
        for (Showcase hall : SHOWS) {
            for (int i = -1; i <= 1; i++) world.tile(hall.x + 6 * i, hall.y).setBlock(Blocks.air);
        }
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                Tile t = world.tile(x, y);
                Integer fk = FLOOR_KINDS.get(t.floor().name);
                if (fk != null && fk <= DP_FLOOR_MAX) {
                    Floor fallback = (fk == 0 || fk == 3) ? fl("shallow-water") : fl("dark-panel-3");
                    t.setFloor(fallback);
                }
                if (ORE_KINDS.containsKey(t.overlay().name)) {
                    t.setOverlay(Blocks.air);
                }
                if (t.isCenter()) {
                    Integer bk = BLOCK_KINDS.get(t.block().name);
                    if (bk != null && bk <= DP_BLOCK_MAX) {
                        if (t.block().name.equals("dp-core-marine")) t.setBlock(Blocks.coreShard, Team.get(13), 0);
                        else t.setBlock(Blocks.air);
                    }
                }
            }
        }
        int staticDp = 0;
        for (Tile t : world.tiles) {
            if (t.floor().name.startsWith("dp-") || t.overlay().name.startsWith("dp-") || t.block().name.startsWith("dp-")) {
                staticDp++;
            }
        }
        if (staticDp != 0) throw new RuntimeException("staticDp != 0 after stripping: " + staticDp);
    }

    void saveCurrentMap(Fi target, boolean isWp) throws IOException {
        Rules r = makeHarborRules();
        StringMap tags = makeTags(isWp);
        state.rules = r;
        Map map = new Map(tags);
        MapIO.writeMap(target, map);
        System.out.println("WROTE " + target.absolutePath() + " (" + target.length() + " B)");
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
            setFloorRect(433, 1, 446, 14, fl("dark-panel-3"));
            List<Run> allRuns = collectFullTerrainRuns();
            System.out.println("Collected " + allRuns.size() + " sorted full-terrain RLE runs (DP + vanilla).");

            // 1. Direct map (static DP intact, erase-restore WPs in SE vault)
            placeRestoreBandWps(allRuns, false, "DIRECT");
            saveCurrentMap(outDirect, false);

            // 2. WP-replace map (strip all static DP, boot DP + erase-restore WPs in SE vault)
            // Clear old vault WPs first
            for (int wy = 2; wy <= 13; wy++) {
                for (int wx = 434; wx <= 445; wx++) world.tile(wx, wy).setBlock(Blocks.air);
            }
            stripStaticDpForWpVariant();
            placeRestoreBandWps(allRuns, true, "WP");
            saveCurrentMap(outWp, true);

            System.out.println("HARBOR MAP BUILD COMPLETE!");
            System.exit(0);
        } catch (Throwable t) {
            t.printStackTrace();
            System.exit(1);
        }
    }
}

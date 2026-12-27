import arc.Core;
import arc.backend.sdl.SdlApplication;
import arc.backend.sdl.SdlConfig;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.struct.StringMap;
import arc.util.ScreenUtils;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.entities.bullet.ArtilleryBulletType;
import mindustry.entities.bullet.EmptyBulletType;
import mindustry.game.Gamemode;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.JsonIO;
import mindustry.io.MapIO;
import mindustry.logic.LAssembler;
import mindustry.maps.Map;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static java.lang.Math.*;
import static mindustry.Vars.*;

/**
 * Desktop map builder for the World of Warships-inspired survival operation:
 * "Defense of Naval Station Newport" (保卫纽波特海军基地 · 远海行动).
 *
 * Usage:
 *   java -cp "$qa;$client" NewportOperation REPO_ROOT OUT.msav QA_DIR DUEL_ASSETS
 *   java -cp "$qa;$client" NewportOperation REPO_ROOT OUT.msav QA_DIR STRAIT_ASSETS --wows
 */
public class NewportOperation extends PlantagoRender {
    static Fi repo, output, shots;
    static boolean wows;
    static final String operationName = "保卫纽波特海军基地 · WOWS 行动";
    static final int repairCap = 100; // HP per ship per 30 ticks, WOWS operation only.
    static final String operationIntro =
        "[accent]须由服务器加载配套行动脚本，选择生存模式。[]开战前点地图选舰，每人一舰。\n" +
        "玩家从五种舰中任选，友军 AI 补足 10 艘。战沉可接管存活的 AI 补位舰，违规瞬转或瞬移仍强制观战。\n" +
        "守住纽波特海军基地，抵御北、西、南三路共十波进攻。雷达站提供共享视野。\n" +
        "绿色修理区可灭火、止水，每半秒回复最大生命的 2.5%，每舰每次最多 " + repairCap + " 点。\n" +
        "五星目标：保住三座雷达站和两座补给栈，第 8 波前守住主防线，击沉「军舰」并护卫「罗密欧」。";
    static final int[][] berths = {
        {356,74},{346,98},{336,78},{334,118},{324,96},
        {318,72},{322,134},{312,116},{308,96},{306,74}
    };
    int frame, warmup;

    record View(String file, float x, float y, float zoom) {}
    final View[] views = {
        new View("overview", 224, 224, 0.35f),
        new View("harbor", 358, 92, 0.85f),
        new View("radar_north", 276, 294, 1.45f)
    };

    public static void main(String[] args) {
        wows = args.length == 5 && args[4].equals("--wows");
        if (args.length != 4 && !wows)
            throw new IllegalArgumentException("NewportOperation REPO OUT.msav QA_DIR ASSETS [--wows]");
        repo = new Fi(args[0]);
        output = new Fi(args[1]);
        shots = new Fi(args[2]);
        source = new Fi(args[3]);
        shots.mkdirs();
        if (wows) {
            Path assets = source.file().toPath().toAbsolutePath().normalize();
            if (!Files.isRegularFile(assets.resolve("content/units/strait-vision.json")))
                throw new IllegalArgumentException("--wows requires tide_duel.py --strait assets");
            Path local = shots.file().toPath().toAbsolutePath().normalize().resolve("operation-assets-"+System.nanoTime());
            if (local.startsWith(assets)) throw new IllegalArgumentException("QA folder must be outside assets");
            source.copyTo(new Fi(local.toFile()));
            source = new Fi(local.resolve(assets.getFileName()).toFile());
            // Keep the source unit files and their sprite cache keys intact. Only scripted
            // handovers may assign a ship, including after the player's previous ship sinks.
            source.child("patches/patch-newport-wows-core.json").writeString("""
                {
                  "name":"纽波特行动 · 禁用核心机重生和自动接管",
                  "block":{"core-nucleus":{"allowSpawn":false,"fogRadius":1}},
                  "unit":{
                    "dp-wake":{"playerControllable":false},
                    "dp-flux":{"playerControllable":false},
                    "dp-momentum":{"playerControllable":false},
                    "dp-apex":{"playerControllable":false},
                    "dp-frontier":{"playerControllable":false}
                  }
                }
                """,false,"UTF-8");
        }
        System.setProperty("mindustry.data.dir", shots.child("client").absolutePath());
        var cfg = new SdlConfig();
        cfg.initialVisible = false;
        cfg.vSyncEnabled = false;
        cfg.disableAudio = true;
        cfg.width = 1400;
        cfg.height = 1400;
        new SdlApplication(new NewportOperation(), cfg);
    }

    static Building place(Block block, int x, int y, int rot) {
        var tile = world.tile(x, y);
        tile.setBlock(block, Team.sharded, rot);
        if (tile.build == null) throw new AssertionError("Failed to place " + block.name + " at " + x + "," + y);
        return tile.build;
    }

    static void fill(Building b, Item item, int amount) {
        if (b != null && b.items != null) b.items.add(item, amount);
    }

    static void fillLiquid(Building b, mindustry.type.Liquid liquid, float amount) {
        if (b != null && b.liquids != null) b.liquids.add(liquid, amount);
    }

    static void linkPower(Building a, Building b) {
        if (a == null || b == null || a.power == null || b.power == null) return;
        a.configure(b.pos());
    }

    // Keep the original wave controller as the sole source of mission logic.
    // Reject changed anchors rather than silently restoring the starter fleet.
    static String replaceOnce(String source, String key, String replacement) {
        int at = source.indexOf(key);
        if (at < 0 || at != source.lastIndexOf(key))
            throw new IllegalArgumentException("Newport controller anchor changed: " + key);
        return source.substring(0,at) + replacement + source.substring(at + key.length());
    }

    static String operationController(String raw) {
        var code = new StringBuilder();
        int ships = 0, prompts = 0;
        for (var line : raw.lines().toList()) {
            String command = line.strip();
            if (command.endsWith(" @sharded uInit")) {
                if (ships >= berths.length) throw new IllegalArgumentException("Unexpected extra starter");
                int[] point = berths[ships++];
                if (!command.matches("spawn @dp-(frontier|apex|momentum|flux) " +
                        point[0]+" "+point[1]+" 135 @sharded uInit"))
                    throw new IllegalArgumentException("Unexpected starter: " + command);
                continue;
            }
            if (command.startsWith("print ") && command.contains("Ctrl+左键")) {
                prompts++;
                line = "print \"[accent]点地图选舰，AI 补足十艘。[]战沉后可接管存活的 AI 补位舰。\"";
            }
            code.append(line).append('\n');
        }
        if (ships != 10 || prompts != 1 || code.indexOf("uInit") >= 0 || code.indexOf("Ctrl+") >= 0)
            throw new IllegalArgumentException("Unexpected startup fleet or announcement");
        String result = replaceOnce(code.toString(),"sensor et eu @type",
            "sensor et eu @type\njump eNext equal et @dp-strait-vision");
        // Keep the original operation's percentage, but limit sustained repairs on large hulls.
        String repair = "op mul heal fmax 0.025";
        result = replaceOnce(result, repair, repair + "\nop min heal heal " + repairCap);
        return replaceOnce(result,"sensor ft fu @type",
            "sensor ft fu @type\njump fNext equal ft @dp-strait-vision");
    }

    static void program(int x, int y, String raw, boolean linkCell) {
        StringBuilder code = new StringBuilder();
        raw.lines().map(String::trim).filter(s -> !s.isEmpty() && !s.startsWith("#"))
            .forEach(s -> code.append(s).append('\n'));
        var parsed = LAssembler.read(code.toString(), true);
        if (parsed.size != code.toString().lines().filter(s -> !s.endsWith(":")).count())
            throw new AssertionError("Truncated MLOG program at " + x + "," + y);
        var tile = world.tile(x, y);
        tile.setBlock(Blocks.worldProcessor, Team.sharded);
        var b = (LogicBuild)tile.build;
        if (linkCell) b.links.add(new LogicLink(430, 16, "cell1", true));
        b.updateCode(LAssembler.write(parsed), false, null);
        if (b.executor.instructions.length != parsed.size) throw new AssertionError("Failed to assemble");
        for (var ins : b.executor.instructions) {
            if (ins.getClass().getSimpleName().equals("NoopI"))
                throw new AssertionError("Invalid MLOG instruction in " + x + "," + y + ": " + b.code);
        }
        System.out.println("PROGRAM " + x + "," + y + " lines=" + parsed.size);
    }

    int serial = 620;
    StringBuilder sign = new StringBuilder("setrate 900\n");

    void label(int id, float x, float y, float size, String text) {
        size *= 2.35f;
        // Use Layer 156 (above fogOfWar=155, outside buildBeam=122 / shields=125 distortion shader)
        sign.append("makemarker text ").append(id).append(' ').append(x).append(' ').append(y).append(" true\n")
            .append("setmarker drawLayer ").append(id).append(" 156 0 0\n")
            .append("setmarker fontSize ").append(id).append(' ').append(size).append(" 0 0\n")
            .append("print \"").append(text).append("\"\n")
            .append("setmarker flushText ").append(id).append(" 0 0 0\n");
    }

    void label(float x, float y, float size, String text) {
        label(++serial, x, y, size, text);
    }

    void line(float x1, float y1, float x2, float y2, String color, float stroke) {
        int id = ++serial;
        sign.append("makemarker line ").append(id).append(" 0 0 true\n")
            .append("setmarker posi ").append(id).append(" 0 ").append(x1).append(' ').append(y1).append('\n')
            .append("setmarker posi ").append(id).append(" 1 ").append(x2).append(' ').append(y2).append('\n')
            .append("setmarker color ").append(id).append(" %").append(color).append(" 0 0\n")
            .append("setmarker stroke ").append(id).append(' ').append(stroke).append(" 0 0\n")
            .append("setmarker outline ").append(id).append(" 0 0 0\n")
            .append("setmarker drawLayer ").append(id).append(" 26 0 0\n");
    }

    void buildSignage() {
        // Harbor & Repair Zone labels
        label(392, 68, 1.45f, "[#ffda86]纽波特海军基地");
        label(392, 46, 0.95f, wows ? "[white]点地图选舰 · 战沉后可接管 AI 补位舰" :
            "[white]Ctrl+左键接管舰船 · 船坞可续建舰队");
        label(344, 92, 1.05f, "[#7affb8]港内修理区");
        label(344, 86, 0.85f, "[lightgray]停泊回血 · 立即熄火止水");

        // Green Repair Circle (18-segment ring around 354, 92, radius 28)
        int segs = 24;
        for (int i = 0; i < segs; i++) {
            double a1 = 2 * PI * i / segs, a2 = 2 * PI * (i + 1) / segs;
            line((float)(NewportTerrain.REPAIR_X + cos(a1) * NewportTerrain.REPAIR_R),
                 (float)(NewportTerrain.REPAIR_Y + sin(a1) * NewportTerrain.REPAIR_R),
                 (float)(NewportTerrain.REPAIR_X + cos(a2) * NewportTerrain.REPAIR_R),
                 (float)(NewportTerrain.REPAIR_Y + sin(a2) * NewportTerrain.REPAIR_R),
                 "56f0a4bb", 2.2f);
        }

        // Golden Main Defense Perimeter Arc (radius 148 around Core 392, 58; angles 82° to 198°)
        int pSegs = 22;
        for (int i = 0; i < pSegs; i += 2) {
            double a1 = toRadians(82 + 116.0 * i / pSegs);
            double a2 = toRadians(82 + 116.0 * (i + 1.15) / pSegs);
            line((float)(NewportTerrain.CORE_X + cos(a1) * NewportTerrain.PERIM_R),
                 (float)(NewportTerrain.CORE_Y + sin(a1) * NewportTerrain.PERIM_R),
                 (float)(NewportTerrain.CORE_X + cos(a2) * NewportTerrain.PERIM_R),
                 (float)(NewportTerrain.CORE_Y + sin(a2) * NewportTerrain.PERIM_R),
                 "ffce65bb", 2.8f);
        }
        label(292, 174, 1.08f, "[#ffda86]主防线边界 (第 8 波前禁入)");

        // Dynamic objective markers (updated by newport-wp.mlog if lost)
        label(611, 276, 303, 1.05f, "[#69faff]北侦察站 ★");
        label(612, 148, 223, 1.05f, "[#69faff]西侦察站 ★");
        label(613, 192, 101, 1.05f, "[#69faff]南侦察站 ★");
        label(614, 370, 132, 0.95f, "[#a9e8ff]北补给栈 ★");
        label(615, 322, 52, 0.95f, "[#a9e8ff]南补给栈 ★");

        // Approach channel labels
        label(210, 412, 1.85f, "[salmon]北 航 道");
        label(42, 232, 1.85f, "[salmon]西 航 道");
        label(116, 44, 1.85f, "[salmon]南 航 道");
        label(398, 250, 1.35f, "[#69faff]东北增援航道");

        // Dynamic moving flagship markers (hidden off-map until Wave 9/10)
        label(690, -40, -40, 1.15f, "");
        label(691, -40, -40, 1.05f, "");

        sign.append("stop\n");
        program(432, 16, sign.toString(), false);
    }

    /**
     * Vanilla-only shell for a Forward Radar Outpost.
     * Leaves (cx, cy) [2x2] and (cx-4, cy) [4x4] empty in the static .msav;
     * newport-wp.mlog injects @dp-station-radar and @dp-wasteland on start.
     * Direct-contact RTG/overdrive/battery guarantees automatic power connection after setblock.
     */
    static void buildRadarOutpost(int cx, int cy) {
        // Direct-contact power cluster touching (cx..cx+1, cy..cy+1)
        var rtg1 = place(Blocks.rtgGenerator, cx, cy - 2, 0);
        fill(rtg1, Items.thorium, 20);
        var rtg2 = place(Blocks.rtgGenerator, cx + 2, cy - 4, 0);
        fill(rtg2, Items.thorium, 20);
        var thBox = place(Blocks.container, cx + 3, cy - 1, 0);
        fill(thBox, Items.thorium, 300);
        var radUnl = place(Blocks.unloader, cx + 2, cy, 0);
        radUnl.configure(Items.thorium);
        var rtgUnl1 = place(Blocks.unloader, cx + 2, cy - 1, 0);
        rtgUnl1.configure(Items.thorium);
        var rtgUnl2 = place(Blocks.unloader, cx + 3, cy - 2, 0);
        rtgUnl2.configure(Items.thorium);

        var od = place(Blocks.overdriveProjector, cx, cy + 2, 0);
        var bat = place(Blocks.batteryLarge, cx + 3, cy + 3, 0);
        var mend = place(Blocks.mendProjector, cx, cy - 4, 0);
        var node = place(Blocks.powerNodeLarge, cx + 5, cy - 2, 0);
        linkPower(node, rtg1);
        linkPower(node, rtg2);
        linkPower(node, od);
        linkPower(node, bat);
        linkPower(node, mend);

        // Pyratite + Slag supply for @dp-wasteland placed at (cx-4, cy) -> [-5..-2, -1..+2]
        var pBox = place(Blocks.container, cx - 8, cy, 0);
        fill(pBox, Items.pyratite, 300);
        var pUnl = place(Blocks.unloader, cx - 6, cy, 0);
        pUnl.configure(Items.pyratite);
        var sRouter = place(Blocks.liquidRouter, cx - 4, cy - 2, 0);
        var sTank = place(Blocks.liquidTank, cx - 4, cy - 4, 0);
        fillLiquid(sTank, Liquids.slag, 1800f);
        fillLiquid(sRouter, Liquids.slag, 20f);

        // Seawall bunkers on the exposed north rim
        for (int dx : new int[]{-7, -3, 1, 5}) {
            place(Blocks.titaniumWallLarge, cx + dx, cy + 5, 0);
        }
    }

    /**
     * Vanilla-only shell for a Coastal Wasteland Fort.
     * Leaves (cx, cy) [4x4: cx-1..cx+2, cy-1..cy+2] empty in the static .msav;
     * newport-wp.mlog injects @dp-wasteland on start.
     */
    static void buildWastelandFort(int cx, int cy) {
        var pBox = place(Blocks.container, cx + 4, cy, 0);
        fill(pBox, Items.pyratite, 300);
        var pUnl = place(Blocks.unloader, cx + 3, cy, 0);
        pUnl.configure(Items.pyratite);

        var sRouter = place(Blocks.liquidRouter, cx, cy - 2, 0);
        var sTank = place(Blocks.liquidTank, cx, cy - 4, 0);
        fillLiquid(sTank, Liquids.slag, 1800f);
        fillLiquid(sRouter, Liquids.slag, 20f);

        var mend = place(Blocks.mendProjector, cx - 3, cy, 0);
        var rtg1 = place(Blocks.rtgGenerator, cx - 3, cy - 2, 0);
        fill(rtg1, Items.thorium, 20);
        var thBox = place(Blocks.container, cx - 6, cy - 2, 0);
        fill(thBox, Items.thorium, 240);
        var thUnl = place(Blocks.unloader, cx - 4, cy - 2, 0);
        thUnl.configure(Items.thorium);

        var bat = place(Blocks.batteryLarge, cx - 3, cy + 3, 0);
        var node = place(Blocks.powerNodeLarge, cx + 3, cy + 3, 0);
        linkPower(node, mend);
        linkPower(node, rtg1);
        linkPower(node, bat);
    }

    /** Harbor Supply Depot (Star #2 objective) with Vault, fuel tanks & mender. */
    static void buildSupplyDepot(int cx, int cy) {
        var v = place(Blocks.vault, cx, cy, 0);
        fill(v, Items.titanium, 400);
        fill(v, Items.thorium, 200);
        place(Blocks.liquidTank, cx - 4, cy, 0);
        place(Blocks.liquidTank, cx + 4, cy, 0);
        var mend = place(Blocks.mendProjector, cx, cy - 4, 0);
        var sol = place(Blocks.largeSolarPanel, cx - 4, cy - 4, 0);
        var bat = place(Blocks.batteryLarge, cx + 4, cy - 4, 0);
        var node = place(Blocks.powerNode, cx + 4, cy + 3, 0);
        linkPower(node, mend);
        linkPower(node, sol);
        linkPower(node, bat);
    }

    void create() throws Exception {
        logic.reset();
        loadAssets();
        Rules r = Gamemode.survival.apply(new Rules());
        r.waves = true;
        r.waveTimer = true;
        r.waveSending = true;
        r.waitEnemies = false;
        // Waves are injected by logic. A native wave threshold could win before wave 10 spawns.
        r.winWave = 0;
        r.waveSpacing = 90 * 60f; // 90 seconds between waves
        r.attackMode = false;
        r.pvp = false;
        r.canGameOver = true;
        r.lighting = false;
        r.fog = true;
        r.staticFog = false;
        r.possessionAllowed = true;
        r.logicUnitControl = true;
        r.unitCap = 36;
        r.unitCapVariable = true;
        r.disableUnitCap = false;
        r.infiniteResources = false;
        r.dropZoneRadius = 24 * tilesize;
        r.fire = false;
        if (wows) {
            r.tags.put("@mapScript","430185");
            r.tags.put("tide-mode","newport-v1");
            r.waveTimer = r.waveSending = false;
            r.initialWaveSpacing = r.waveSpacing;
            r.dynamicColor = Color.clear.cpy();
            r.possessionAllowed = r.coreBuildAndConfig = r.schematicsAllowed = false;
            r.logicUnitBuild = r.logicUnitDeconstruct = r.allowEditWorldProcessors = false;
            r.blockWhitelist = r.hideBannedBlocks = true;
            r.bannedBlocks.clear();
            r.allowEnvironmentDeconstruct = false;
            r.buildSpeedMultiplier = r.deconstructRefundMultiplier = 0;
            for (var team : List.of(Team.sharded,Team.crux)) {
                var t = r.teams.get(team);
                t.aiCoreSpawn = t.buildAi = t.rtsAi = false;
                t.buildSpeedMultiplier = 0;
            }
        }
        // Tune enemy durability (0.75x HP) and firepower (0.5x damage) for Operations pacing
        var enemyRule = r.teams.get(Team.crux);
        enemyRule.unitHealthMultiplier = 0.75f;
        enemyRule.unitDamageMultiplier = 0.5f;
        r.spawns.clear();
        // Keep spawns non-empty so Mindustry never injects default Serpulo dagger waves;
        // actual directional Tide Fleet waves are spawned by newport-wp.mlog.
        var placeholder = new mindustry.game.SpawnGroup(UnitTypes.risso);
        placeholder.begin = 9999;
        placeholder.end = 9999;
        r.spawns.add(placeholder);
        state.rules = r;

        world.beginMapLoad();
        world.resize(NewportTerrain.SIZE, NewportTerrain.SIZE).fill();
        NewportTerrain.build();

        // 3 sea spawn overlays so Gamemode.survival is valid & players see approach corridors
        for (var sp : NewportTerrain.SPAWNS) {
            world.tile(sp[0], sp[1]).setOverlay(Blocks.spawn);
        }

        // Newport Core + starting naval base stockpile
        var core = place(Blocks.coreNucleus, NewportTerrain.CORE_X, NewportTerrain.CORE_Y, 0);
        fill(core, Items.copper, 4000);
        fill(core, Items.lead, 4000);
        fill(core, Items.graphite, 1600);
        fill(core, Items.metaglass, 1200);
        fill(core, Items.silicon, 2200);
        fill(core, Items.titanium, 2600);
        fill(core, Items.plastanium, 900);
        fill(core, Items.thorium, 1400);
        fill(core, Items.surgeAlloy, 450);
        fill(core, Items.phaseFabric, 300);

        // The RTGs are 26 tiles south of the core node. Keep both hops within its 15-tile reach.
        var baseNode = place(Blocks.powerNodeLarge, 384, 72, 0);
        var coreNode = place(Blocks.powerNodeLarge, 398, 72, 0);
        var relay = place(Blocks.powerNodeLarge, 398, 59, 0);
        linkPower(baseNode, coreNode);
        linkPower(coreNode, relay);
        // Two containers at y=43..44 feed four generators at y=46..47 via adjacent unloaders.
        for (int x : new int[]{397, 401}) {
            var fuel = place(Blocks.container, x, 43, 0);
            fill(fuel, Items.thorium, 150);
            for (int side = 0; side < 2; side++) {
                var rtg = place(Blocks.rtgGenerator, x - 1 + side * 2, 46, 0);
                fill(rtg, Items.thorium, 20);
                linkPower(relay, rtg);
                place(Blocks.unloader, x + side, 45, 0).configure(Items.thorium);
            }
        }
        var baseBat = place(Blocks.batteryLarge, 388, 72, 0);
        linkPower(baseNode, baseBat);

        // Its west output at x=373 must touch the slipway or the completed ship stays in the factory.
        if (!wows) {
            var yard = (UnitFactoryBuild)place(Blocks.navalFactory, 375, 82, 2);
            yard.configure(0); // Risso
            linkPower(baseNode, yard);
        }
        // Inner base Wasteland coastal mortar fort at (384, 98) (injected via WP)
        buildWastelandFort(384, 98);
        var baseMend = place(Blocks.mendProjector, 386, 58, 0);
        linkPower(baseNode, baseMend);

        // Twin Breakwater Wasteland Forts (dp-wasteland injected via WP)
        buildWastelandFort(342, 152);
        buildWastelandFort(292, 86);

        // 2 Harbor Supply Depots (Star #2)
        buildSupplyDepot(370, 122);
        buildSupplyDepot(322, 42);

        // 3 Forward Radar Outposts (dp-station-radar + dp-wasteland injected via WP)
        for (var rad : NewportTerrain.RADARS) {
            buildRadarOutpost(rad[0], rad[1]);
        }

        // Persistent Memory Cell for World Processor
        world.tile(430, 16).setBlock(Blocks.worldCell, Team.sharded);

        world.endMapLoad();

        // World signage + perimeter lines + repair ring
        buildSignage();
        // Main Operation Controller World Processor (injects all DP blocks & starter fleet on start!)
        var controller = repo.child("scripts/newport-wp.mlog").readString("UTF-8");
        program(430, 18, wows ? operationController(controller) : controller, true);
        // Dedicated per-tick Enemy Formation Speed Governor (uniform 3.2 tiles/s battleline)
        var formation = repo.child("scripts/newport-formation-wp.mlog").readString("UTF-8");
        if (wows) formation = replaceOnce(formation,"sensor et eu @type",
            "sensor et eu @type\njump next equal et @dp-strait-vision");
        program(434, 16, formation, false);

        // Zero static DP blocks or DP units in the saved .msav! (世处替换版)

        var tags = new StringMap();
        tags.put("name", wows ? "[#8abcd1]原子物态[] · [#ffda86]"+operationName+"[]" :
            "[#8abcd1]原子物态[] · [#ffda86]保卫纽波特海军基地[] · 远海行动");
        tags.put("author", "IliaryLS");
        tags.put("description", wows ? operationIntro :
            "《战舰世界》经典防守行动还原（世处替换零静态DP版）· 请选择[accent]生存模式[]游玩（内嵌远海对决舰队数值，开启[#69faff]战术战争迷雾[]）。\n" +
            "开局世处自动部署[accent]一航二战三巡四驱逐[]、3 座 120 格[#69faff]放射雷达站[]与 6 座[#a89f96]荒原[]海岸炮台；敌舰 0.75× 生命 / 0.5× 攻击、统一航速列队沿[salmon]北、西、南[]三线分 10 波合围（无潜艇）。\n" +
            "[accent]Ctrl+左键[] 接管或编队指挥舰船，驶入[#7affb8]绿色港内修理区[]自动回血并熄灭起火/进水。\n" +
            "次要五星：保住 3 座前沿放射雷达站 · 2 座补给栈零损 · 第 8 波前守住主防线 · 击沉「军舰」 · 护卫「罗密欧」存活。");
        tags.put("genfilters", "[]");
        tags.put("rules", JsonIO.write(r));
        var map = new Map(tags);
        MapIO.writeMap(output, map, true);
        System.out.println("WROTE " + output + " " + output.length());
    }

    void begin() throws Exception {
        create();
        logic.reset();
        var m = MapIO.createMap(output, true);
        MapIO.generatePreview(m).dispose();
        if (!Gamemode.survival.valid(m)) throw new AssertionError("Gamemode.survival unavailable on Newport map, spawns=" + m.spawns);
        var r = m.applyRules(Gamemode.survival);
        world.loadMap(m, r);
        if (content.unit("dp-apex").range <= 100 * tilesize) throw new AssertionError("Expected WOWS duel balance");
        r.retainContentFields(state.rules);
        state.rules = r;
        System.out.println("LOAD " + m.plainName() + " assets=" + state.data.getAllAssets().size + " units=" + Groups.unit.size());
        if (world.isInvalidMap() || !state.data.getMissingAssets().isEmpty() || world.width() != NewportTerrain.SIZE)
            throw new AssertionError("Invalid map or missing assets: " + state.data.getMissingAssets());
        for (var a : state.data.getContent()) if (a.errored) throw new AssertionError("Content error: " + a.name);
        logic.play();
        player.team(Team.sharded);
        if (!wows) {
            var core = UnitTypes.alpha.spawn(Team.sharded, NewportTerrain.CORE_X * tilesize, NewportTerrain.CORE_Y * tilesize);
            player.unit(core);
            player.set(core);
        } else {
            player.clearUnit();
            player.set(Team.sharded.core());
        }
        player.add();
        player.locale = "zh_CN";
        state.set(GameState.State.playing);
        Time.setDeltaProvider(() -> 1);
        Core.settings.put("bloom", false);
        Core.settings.put("animatedwater", false);
        Core.settings.put("pauseonminimize", false);
        renderer.animateShields = false;
        renderer.enableEffects = true;
    }

    static void checkFleet(String phase) {
        for (var patch : state.data.getPatches()) {
            if (patch.error || !patch.warnings.isEmpty())
                throw new AssertionError(phase+" patch error: "+patch.path+" "+patch.warnings);
        }
        int barrels = 0, tubes = 0;
        for (String hull : List.of("wake","flux","momentum","apex","frontier")) {
            var type = content.unit("dp-"+hull);
            if (type==null || !type.region.found() || !type.uiIcon.found() || !type.fullIcon.found())
                throw new AssertionError(phase+" missing ship or sprite: "+hull);
            if (type.playerControllable) throw new AssertionError(phase+" automatic takeover allowed: "+type);
            if (type.buildSpeed>0) throw new AssertionError("Unexpected builder: "+type);
            for (var weapon : type.weapons) {
                if (weapon.bullet.underwater) {
                    var tube = weapon.bullet;
                    if (!(tube instanceof EmptyBulletType) || tube.collides || !tube.collidesGround ||
                        tube.fragBullet == null || !tube.fragBullet.underwater || !tube.fragBullet.collides ||
                        tube.lightningType == null || !tube.lightningType.underwater || tube.lightningType.collides)
                        throw new AssertionError(phase+" missing network torpedo on "+hull);
                    tubes++;
                }
                if (weapon.bullet instanceof EmptyBulletType proxy && proxy.fragBullet instanceof ArtilleryBulletType) {
                    if (!(proxy.lightningType instanceof ArtilleryBulletType flight) || flight.despawnHit ||
                        !flight.hittable || !(flight.fragBullet instanceof EmptyBulletType) || flight.fragBullets != 0)
                        throw new AssertionError(phase+" missing network flight or impact on "+hull);
                    barrels++;
                }
            }
        }
        if (barrels!=20 || tubes!=2 || content.unit("dp-strait-vision")==null)
            throw new AssertionError("Missing network weapons or sight source");
        System.out.println(phase+" FLEET PASS 5 scripted hulls, 20 network guns, 2 triple tubes");
    }

    // Exercise the loaded copy only. The saved map must have no units and an idle wave clock.
    static void checkOperation() throws InterruptedException {
        var r = state.rules;
        if (!r.waves || r.waveTimer || r.waveSending || !r.canGameOver || r.pvp || !r.fog ||
            r.staticFog || r.dynamicColor.a!=0 || r.possessionAllowed || r.buildSpeed(Team.sharded)!=0 ||
            !r.isBanned(Blocks.copperWall) || r.logicUnitDeconstruct || r.allowEnvironmentDeconstruct ||
            Build.validBreak(Team.sharded,NewportTerrain.CORE_X,NewportTerrain.CORE_Y) ||
            !"430185".equals(r.tags.get("@mapScript")) || !"newport-v1".equals(r.tags.get("tide-mode")) ||
            ((CoreBlock)Blocks.coreNucleus).allowSpawn || world.build(375,82)!=null)
            throw new AssertionError("Invalid WOWS lobby or defenses");
        checkFleet("PLAY");
        // Allow the original radar discovery cycle to finish at normal simulation speed.
        for (int t=0; t<6600; t++) logic.update();
        if (!Groups.unit.isEmpty() || state.wave!=1 || state.gameOver || !r.mission.contains("等待开波"))
            throw new AssertionError("Scriptless lobby launched a ship or a wave: "+r.mission);
        for (var pos : NewportTerrain.RADARS) {
            var radar = world.build(pos[0],pos[1]);
            if (radar==null || radar.block!=content.block("dp-station-radar") ||
                radar.power.status<.95f || radar.fogRadius()<119.9f)
                throw new AssertionError("Radar offline at "+pos[0]+","+pos[1]+": "+radar);
            // Pick a bearing away from the other two stations. Wait for the fog worker.
            int x=pos[1]==294 ? pos[0] : pos[0]-120, y=pos[1]==294 ? pos[1]+120 : pos[1];
            long timeout = Time.millis()+3000;
            while (!fogControl.isVisibleTile(Team.sharded,x,y)) {
                if (Time.millis()>timeout) throw new AssertionError("Unlit radar edge "+x+","+y);
                fogControl.update();
                Thread.sleep(5);
            }
            System.out.printf("RADAR PASS %d,%d power=%.2f range=%.2f visible=%d,%d%n",
                pos[0],pos[1],radar.power.status,radar.fogRadius(),x,y);
        }
        // Players can choose any hull in any slot, including all ten carriers.
        var largest = content.unit("dp-frontier");
        int margin = (int)ceil(largest.hitSize/(2*tilesize));
        for (var point : berths) {
            int x=point[0], y=point[1];
            var ship = largest.spawn(Team.sharded,x*tilesize,y*tilesize);
            for (int dx=-margin; dx<=margin; dx++) for (int dy=-margin; dy<=margin; dy++) {
                if (!world.tile(x+dx,y+dy).floor().isLiquid || !ship.canPass(x+dx,y+dy))
                    throw new AssertionError("Blocked carrier berth "+x+","+y+" at "+(x+dx)+","+(y+dy));
            }
        }
        var carrier = Groups.unit.find(u -> u.type==largest);
        player.unit(carrier);
        if (player.unit()!=carrier || !carrier.isPlayer()) throw new AssertionError("Scripted boarding failed");
        player.clearUnit();
        control.input.controlledType = largest;
        control.input.checkUnit();
        if (!player.dead() || Groups.unit.contains(u -> u.isPlayer())) throw new AssertionError("Automatic takeover");
        System.out.println("WOWS PASS idle lobby, 10 carrier berths, scripted boarding only");
    }

    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            if (warmup == 0) begin();
            if (frame >= views.length * 8) {
                if (wows) checkOperation();
                logic.reset();
                editor.beginEdit(MapIO.createMap(output, true));
                if (world.width() != NewportTerrain.SIZE || world.tile(NewportTerrain.CORE_X, NewportTerrain.CORE_Y).block() != Blocks.coreNucleus
                    || !state.data.getMissingAssets().isEmpty())
                    throw new AssertionError("Editor reload failed");
                if (wows) checkFleet("EDITOR");
                System.out.println("EDITOR PASS units=" + Groups.unit.size() + " content=" + state.data.getContent().size);
                System.exit(0);
            }
            var v = views[frame / 8];
            float z = v.zoom;
            renderer.setScale(z);
            renderer.camerascale = z;
            Core.camera.position.set(v.x * tilesize, v.y * tilesize);
            Core.camera.resize(Core.graphics.getWidth() / z, Core.graphics.getHeight() / z);
            Core.camera.update();
            Time.delta = 1;
            Core.assets.update();
            if (state.isPaused()) state.set(GameState.State.playing);
            logic.update();
            renderer.draw();
            Draw.flush();
            warmup++;
            // Wait long enough for WP injection & station-radar warmup preview
            if (frame == 0 && (state.markers.get(611) == null || warmup < 240)) {
                if (warmup >= 400) throw new AssertionError("Signage markers did not initialize");
                return;
            }
            if (frame % 8 == 7) {
                var img = ScreenUtils.getFrameBufferPixmap(0, 0, Core.graphics.getWidth(), Core.graphics.getHeight(), true);
                shots.child(v.file + ".png").writeBytes(arc.graphics.PixmapIO.writePngBytes(img));
                img.dispose();
                System.out.println("SHOT " + v.file + ".png");
            }
            frame++;
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

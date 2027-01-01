import arc.struct.Seq;
import arc.util.noise.Simplex;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;
import mindustry.content.Items;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.gen.Building;
import arc.util.serialization.JsonReader;
import arc.util.serialization.JsonValue;
import java.util.ArrayList;
import java.util.List;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.blocks.defense.turrets.ItemTurret;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.power.PowerNode;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/** Landscape and garrisons for 失环. Coordinates are tiles, with north at positive y. */
public final class RuinMap {
    static final int W = 1008, H = 96;
    static final String name = "[#cdd7b7]失环[]  [#879e93]Lost Ring[]";
    static final String author = "原子物态 · Atomic States";
    static final String description = """
        [#dfdfc9]水淹没了城，环线却还在送电。[]
        从西端旧车场出发，沿断环向东夺取八座敌核。桥头正面遭到封锁时，沿岸找找旧检修道。
        [#ffca72]琥珀色[]的接线台接通地热井，[#92d7dd]浅蓝色[]的检修台能截断敌核送往前线的弹带。断带后当心余弹，断电后也要防着已装填的最后一轮。
        前六站拔核后在原址重建核心，逐站前推建造区。航站会在前哨失守后起飞迎击。摧毁终站南北两核，并肃清沿途余核。
        [lightgray]原子物态 · 进攻 / 1008×96 / 标准单位建造速度 / 无计时波次[]""";

    record Site(int x, int y, int front, int side) {}
    // Increasing distances keep a defeated core pad inside the previous
    // station's build polygon, even if its Shard is one tile off-centre.
    static final Site[] sites = {
        new Site(46, 46, 0, 0), new Site(163, 44, 127, 1),
        new Site(287, 53, 255, -1), new Site(414, 41, 375, 1),
        new Site(544, 48, 510, 0), new Site(677, 51, 641, 0),
        new Site(813, 45, 775, 0), new Site(954, 48, 918, 0)
    };
    static final int ivory = 0xe4dec3ff, basaltRim = 0x454d4fff, gold = 0xf1b858ff, cyan = 0x89cbd1ff;
    static final Random rng = new Random(187);
    static Block paver, deck, mossy, rubble, tuft, tree, flowers, submerged;

    static Block dp(String id) {
        var b = content.block("dp-" + id);
        if (b == null) throw new IllegalStateException(id);
        return b;
    }

    static void build(Path layout) throws Exception {
        paver = dp("weathered-paving");
        deck = dp("weathered-deck");
        mossy = dp("overgrown-plaza");
        rubble = dp("ruined-parapet");
        tuft = dp("wild-tuft");
        flowers = dp("ruin-flowers");
        tree = dp("coastal-tree");
        submerged = dp("submerged-tile");

        Rules r = state.rules = new Rules();
        r.attackMode = r.canGameOver = r.coreDestroyClear = true;
        r.waves = r.waveTimer = r.coreCapture = false;
        r.polygonCoreProtection = true;
        r.enemyCoreBuildRadius = 57 * tilesize;
        r.allowCoreUnloaders = true;
        r.teams.get(Team.crux).cheat = r.teams.get(Team.crux).fillItems = false;
        r.teams.get(Team.crux).unitBuildSpeedMultiplier = 0.42f;
        r.loadout = Seq.with(ItemStack.with(Items.copper, 850, Items.lead, 650, Items.graphite, 120,
            Items.silicon, 160, Items.metaglass, 60));
        r.mission = "失环  0/8  ·  北岸断桥";
        terrain();
        for (int i = 0; i < sites.length; i++) {
            Site s = sites[i];
            if (i == 7) {
                ring(s.x, 65, 19, 7);
                ring(s.x, 31, 19, 8);
                ring(s.x, s.y, 42, 9);
            } else {
                ring(s.x, s.y, new int[]{21, 29, 24, 32, 26, 31, 27}[i], i);
            }
            if (i > 0) passage(i, sites[i - 1], s);
            if (i < 7) deposits(i, s.x, s.y);
        }
        for (int i = 0; i < 7; i++) {
            Site s = sites[i];
            throne(s.x, s.y, i == 0 ? Team.sharded : Team.crux,
                i <= 2 ? coreShard : i <= 4 ? coreFoundation : coreNucleus);
        }
        throne(954, 65, Team.crux, coreNucleus);
        throne(954, 31, Team.crux, coreNucleus);
        landmarks();
        defenses();
        batteries(layout);
        var wp = (LogicBuild)place(6, 1, worldProcessor, Team.sharded, 0);
        wp.updateCode(Files.readString(Path.of("scripts/lost-ring-wp.mlog")).replace("\r", ""), false, null);
    }

    static double noise(int x, int y, double scale) {
        return Simplex.noise2d(187, 3, 0.55, 1.0 / scale, x, y);
    }

    static Tile paint(int x, int y, Block floor) {
        Tile t = world.tile(x, y);
        if (t.build != null) throw new IllegalStateException("Paving over " + t.build);
        if (t.block() != air) t.setBlock(air);
        t.setFloor(floor.asFloor());
        t.extraData = 0;
        return t;
    }

    static void inlay(int x, int y, int color) {
        paint(x, y, coloredFloor).extraData = color;
    }

    static void garden(int x, int y, double n) {
        Tile t = paint(x, y, n > .42 ? grass : n > .27 ? mossy : dacite);
        double a = rng.nextDouble();
        if (a < .037) t.setBlock(tree);
        else if (a < .085) t.setBlock(tuft);
        else if (a < .10) t.setBlock(flowers);
    }

    static void terrain() {
        for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) {
            double n = noise(x, y, 27), m = noise(x + 479, y, 13);
            double rim = Math.min(Math.min(y, H - 1 - y), Math.min(x, W - 1 - x)) - n * 10;
            double d = -100;
            for (Site s : sites) {
                double dx = x - s.x, dy = y - s.y;
                d = Math.max(d, (s.front == 0 ? 39 : 31) - Math.hypot(dx * (dx < 0 ? 1.18 : .69), dy));
            }
            d += (n - .5) * 31 + (m - .5) * 9;
            if (rim < 1) {
                Tile t = paint(x, y, n > .45 ? grass : stone);
                t.setBlock(m > .57 ? daciteWall : m > .32 ? stoneWall : dirtWall);
            } else if (d > 0 || rim < 6) {
                if (d < 9 || rim < 10) garden(x, y, m);
                else paint(x, y, n > .6 ? mossy : n < .4 ? stone : dacite);
            } else {
                paint(x, y, d > -2 ? submerged : d > -7 || rim < 12 ? water : deepwater);
            }
        }
        // Roofless workshops, thresholds, small courtyards and collapsed parapets.
        for (int i = 0; i < sites.length - 1; i++) for (int sign : new int[]{-1, 1}) {
            int x = sites[i].x, y = sign == 1 ? 78 : 17;
            for (int k = 0; k < 4; k++) {
                int w = rng.nextInt(5, 10), h = rng.nextInt(4, 9);
                courtyard(x + 11 + 17 * k, y + rng.nextInt(-4, 5), w, h);
            }
        }
    }

    static void courtyard(int x, int y, int w, int h) {
        for (int a = -w; a <= w; a++) for (int b = -h; b <= h; b++) {
            int u = x + a, v = y + b;
            double n = noise(u, v, 12);
            if (n < .33) continue;
            if (Math.abs(a) == w || Math.abs(b) == h) {
                if (n > .42 && !(Math.abs(a) < 2 && b == -h))
                    paint(u, v, paver).setBlock(rng.nextDouble() > .1 ? rubble : metalWall1);
            } else if (n < .51) garden(u, v, n);
            else if (n > .7) paint(u, v, submerged);
            else paint(u, v, (a == w - 1 || b == -h + 1) ? deck : paver);
        }
    }

    // Broken outer arcs, inset sleepers and a second, offset inner ring.
    static void ring(int x, int y, int radius, int index) {
        for (int a = -radius - 2; a <= radius + 2; a++) for (int b = -radius - 2; b <= radius + 2; b++) {
            int u = x + a, v = y + b;
            if (v < 5 || v >= H - 5) continue;
            double d = Math.hypot(a, b), phase = Math.atan2(b, a);
            double n = noise(u, v, 10);
            double gap = Math.sin(phase * 3 + 1.7 * index) + .5 * Math.cos(phase * 7 + index);
            double off = radius - d;
            if (off < -1) continue;
            if (off < 4.5 && gap > -1.18 && n > .18) {
                if (off < .65 || off > 3.25) inlay(u, v, n < .35 ? basaltRim : ivory);
                else if (off > 1.3 && off < 2.5) paint(u, v, darkPanel3);
                else paint(u, v, n > .4 ? paver : mossy);
                if (off < .1 && n > .6 && Math.abs(a) > 5 && Math.abs(b) > 8)
                    world.tile(u, v).setBlock(rubble);
            } else if (off > 7 && off < 9.5 && gap < 1.08) {
                if (off < 8.4) inlay(u, v, ivory);
                else paint(u, v, deck);
            } else if (off > 4 && off < 7 && Math.cos(phase * 16) > .82) {
                paint(u, v, darkPanel4);
            } else if (index != 9 && off > 1 && d > 11 && Math.abs(a) > 3 && Math.abs(b) > 6) {
                if (n < .35 || (index == 1 && off > 9)) paint(u, v, n < .49 ? deepwater : water);
                else if (n < .42) garden(u, v, n + .18);
            }
        }
    }

    static void pad(int x, int y, int w, int h, Block inner) {
        for (int a = -w; a <= w; a++) for (int b = -h; b <= h; b++) {
            int bevel = Math.abs(a) + Math.abs(b) - w - h;
            if (bevel > -2) continue;
            if (Math.abs(a) == w || Math.abs(b) == h || bevel == -2) paint(x+a, y+b, deck);
            else paint(x+a, y+b, inner);
        }
    }

    static void throne(int x, int y, Team team, Block core) {
        pad(x, y, 10, 10, paver);
        for (int a = -7; a <= 7; a++) for (int b = -7; b <= 7; b++) {
            int d = Math.max(Math.abs(a), Math.abs(b));
            if (d <= 2) paint(x+a, y+b, coreZone);
            if (d == 4 || d == 5 && Math.min(Math.abs(a), Math.abs(b)) < 2)
                inlay(x+a, y+b, d == 4 ? basaltRim : gold);
            if (d == 7 && Math.abs(a) + Math.abs(b) >= 11) inlay(x+a, y+b, ivory);
        }
        place(x, y, core, team, 0);
    }

    // A continuous centre road and short maintenance branches. Deep cuts behind
    // the substations prevent following a single bank all the way to the east.
    static void passage(int index, Site prev, Site s) {
        int f = s.front, y = s.y;
        for (int v = 0; v < H; v++) {
            if (Math.abs(v - y) < (index == 7 ? 21 : 8)) continue;
            int bank = canal(s, v);
            for (int x = bank; x <= bank + 4; x++)
                paint(x, v, deepwater).setBlock(v < 10 || v >= H - 10 ? stoneWall : air);
        }
        int fork = prev.x + 38;
        road(prev.x, prev.y, fork, y, 6, false);
        road(fork, y, s.x, y, 6, false);
        for (int sign : new int[]{-1, 1}) {
            int bank = sign > 0 ? 80 : 15;
            int bend = fork + 16 + 3 * sign;
            if (s.side == 0 || s.side == sign) {
                road(fork, y, bend, y + sign * 18, 3, true);
                road(bend, y + sign * 18, bend + 6, bank - sign * 3, 3, true);
                road(bend + 6, bank - sign * 3, f - 8, bank, 3, true);
                road(f - 8, bank, f + 9, bank, 3, true);
            } else {
                // The far aqueduct has fallen. Only its fluted piers remain.
                for (int x = fork + 12; x < f + 13; x += 10) {
                    int v = bank - 3 * sign;
                    pad(x, v, 2, 3, paver);
                    if ((x / 10) % 3 != 0) road(x, v, x + 8, v, 2, true);
                    paint(x, v, deck).setBlock(rubble);
                }
            }
            for (int x = fork + 18; x < f - 8; x += 12) {
                int v = y + sign * 7;
                for (int dx = -2; dx <= 2; dx++) {
                    inlay(x + dx, v, basaltRim);
                    if (Math.abs(dx) < 2) paint(x + dx, v + sign, paver).setBlock(rubble);
                }
                inlay(x, v, gold);
            }
            if (index == 7) {
                road(f - 28, y, f - 6, y + 17 * sign, 5, false);
                road(f - 6, y + 17 * sign, s.x, y + 17 * sign, 5, false);
                road(s.x, y, s.x, y + 17 * sign, 5, false);
            }
        }
        if (index != 7) pad(f + 2, y, 11, 13, deck);
        else pad(f + 1, y, 11, 26, deck);
    }

    static void road(int x, int y, int tx, int ty, int radius, boolean branch) {
        double length = Math.hypot(tx - x, ty - y);
        for (int u = Math.min(x, tx) - radius; u <= Math.max(x, tx) + radius; u++) {
            for (int v = Math.min(y, ty) - radius; v <= Math.max(y, ty) + radius; v++) {
                double step = ((u - x) * (tx - x) + (v - y) * (ty - y)) / (length * length);
                step = Math.max(0, Math.min(1, step));
                double d = Math.hypot(x + (tx - x) * step - u, y + (ty - y) * step - v);
                if (d > radius + .3) continue;
                double n = noise(u + 24, v, 9);
                if (d > radius - .8 && n > .34) inlay(u, v, branch ? 0xadb797ff : ivory);
                else if (!branch && d > radius - 2 && n > .35) paint(u, v, deck);
                else if (n < .35) paint(u, v, branch && n < .27 ? submerged : mossy);
                else if (!branch && d < .6 && u % 12 < 5) inlay(u, v, 0xb4ac89ff);
                else paint(u, v, n > .69 ? metalFloorDamaged : paver);
            }
        }
    }

    static void patch(int x, int y, int w, int h, Block floor, Block ore) {
        for (int dx = -w; dx <= w; dx++) for (int dy = -h; dy <= h; dy++) {
            double d = Math.hypot(dx / (double)w, dy / (double)h);
            if (d < .67 + .75 * noise(x + dx, y + dy, 8))
                paint(x + dx, y + dy, floor).setOverlay(ore);
        }
    }

    static void deposits(int i, int x, int y) {
        if (i == 0) {
            pad(44, 46, 34, 28, dacite);
            ring(x, y, 23, 0);
            road(x - 30, y, x + 35, y, 5, false);
            patch(21, 35, 8, 6, stone, oreCopper);
            patch(36, 29, 7, 6, stone, oreLead);
            patch(23, 60, 8, 6, darksand, oreCoal);
            patch(47, 68, 12, 7, sand, air);
            patch(67, 32, 7, 4, water, air);
            patch(70, 62, 6, 5, stone, oreCopper);
            return;
        }
        int sign = i % 2 == 0 ? -1 : 1;
        patch(x + 33, y + sign * 13, 7, 6, dacite, oreTitanium);
        patch(x + 17, y - sign * 24, 6, 5, darksand, i == 2 || i == 5 ? oreThorium : oreCoal);
        patch(x + 39, y - sign * 13, 8, 7, sand, air);
        patch(x + 28, y - sign * 21, 5, 4, stone, i % 2 == 1 ? oreLead : oreCopper);
        if (i == 2 || i == 4) patch(x + 11, y + sign * 30, 5, 4, tar, air);
        if (i == 3 || i >= 5) patch(x + 26, y + sign * 23, 6, 4, shale, oreThorium);
        if (i >= 3) patch(x - 11, y + sign * 16, 4, 3, stone, dp("ore-doralia-normal"));
        if (i == 1 || i == 4) patch(x + 7, y - sign * 31, 5, 4, hotrock, air);
    }

    // Give each approach its own industrial silhouette. Landmarks stay off the core pads.
    static void landmarks() {
        // Broken slipways. The water inside the flooded buildings meets the open lake.
        for (int i = 1; i <= 6; i++) {
            int x = sites[i].front, y = sites[i].y;
            for (int sign : new int[]{-1, 1}) {
                for (int j = 0; j < 4; j++) {
                    int u = x - 14 - j * 9, v = y + sign * (13 + (i + 2*j) % 7);
                    if (world.tile(u,v).floor() != deepwater) continue;
                    for (int a = -5; a <= 5; a++) for (int b = -4; b <= 4; b++) {
                        if (world.tile(u+a,v+b).floor() != deepwater) continue;
                        double d = Math.hypot(a, b) + noise(u+a,v+b,6) * 4;
                        if (d < 3.1) garden(u+a, v+b, .8);
                        else if (d < 4) paint(u+a,v+b,submerged);
                        else if (d < 5.8) paint(u+a,v+b,water);
                    }
                }
                // Broken flights of steps beneath the parapet.
                for (int a = -9; a <= 6; a++) {
                    if (a > -6 && a < 2 && Math.floorMod(i + sign + a, 5) < 2) continue;
                    inlay(x + a, y + 12 * sign, ivory);
                    inlay(x + a, y + 11 * sign, basaltRim);
                }
            }
        }
        // The arsenal has paired loading sidings. The hangar keeps its runway and approach lights.
        for (int i = 0; i < 2; i++) for (int a = 0; a < 25; a++) {
            int y = 64 + i * 5;
            paint(223 + a, y, a % 4 == 0 ? metalFloorDamaged : darkPanel3);
            if (a % 4 == 0) inlay(223 + a, y - 1, ivory);
        }
        for (int i : new int[]{3,5,6}) {
            Site s = sites[i];
            int sign = i == 5 ? -1 : 1;
            int y = s.y + sign * 14;
            for (int a = -13; a <= 19; a++) for (int b = -3; b <= 3; b++) {
                if ((Math.abs(b) == 3 && a % 3 == 0) || (b == 0 && (a+15)%6 < 3))
                    inlay(s.x + a, y + b, b == 0 ? ivory : cyan);
                else paint(s.x + a, y + b, darkPanel4);
            }
        }
        // Dual lock: the middle of the highway is gone, a service bridge flanks each gate.
        for (int x = 472; x <= 500; x++) for (int d = -9; d <= 9; d++) {
            int v = Math.abs(d);
            if (v <= 2) paint(x,48+d,deepwater);
            else if (v == 3 || v == 9) inlay(x,48+d,ivory);
            else paint(x,48+d,v == 6 && x % 5 < 3 ? deck : paver);
        }
        // Weaving hall: a shattered wheel in the canal. A slag-filled crucible at the foundry.
        ring(615, 31, 10, 3);
        for (int sign : new int[]{-1,1}) {
            int v = 45 + 19 * sign;
            for (int a = -8; a <= 8; a++) for (int b = -6; b <= 6; b++) {
                double d = Math.hypot(a * .8, b);
                if (d <= 3) paint(752+a,v+b, d < 1.5 ? slag : magmarock);
                else if (d < 5) paint(752+a,v+b, basalt);
                else if (d < 6) inlay(752+a,v+b,basaltRim);
            }
        }
        // The terminal splits into two parallel lock bridges.
        for (int x = 891; x <= 945; x++) {
            int radius = Math.min(9, Math.min(x-889, 947-x));
            for (int dy = -radius; dy <= radius; dy++) {
                int y = 48 + dy;
                if (Math.abs(dy) == radius) inlay(x,y,ivory);
                else paint(x,y,Math.abs(dy) < radius-2 ? deepwater : water);
            }
        }
        // Projecting gun decks support the two batteries over the lock.
        for (int sign : new int[]{-1,1}) {
            pad(923, 48 + sign * 8, 8, 4, deck);
            for (int x = 918; x <= 928; x++) inlay(x, 48 + sign * 4, ivory);
        }
        // Reclaim the ruins with clumps of old-growth forest, leaving the roads clear.
        for (int x = 5; x < W-5; x++) for (int y = 5; y < H-5; y++) {
            Tile t = world.tile(x,y);
            if (t.block() != air || t.overlay() != air || (t.floor() != mossy && t.floor() != dacite)) continue;
            if (noise(x + 87, y, 14) < .52 || (y >= 28 && y <= 68)) continue;
            boolean nearPath = false;
            for (Site s : sites) {
                if (x > s.front - 76 && x < s.front + 13 && (y > 68 || y < 28)) nearPath = true;
            }
            if (!nearPath) garden(x, y, .7);
        }
    }

    static Building place(int x, int y, Block block, Team team, int rotation) {
        int low = -(block.size - 1) / 2, high = block.size / 2;
        for (int a = low; a <= high; a++) for (int b = low; b <= high; b++) {
            Tile t = world.tile(x + a, y + b);
            if (t.build != null) throw new IllegalStateException(block + " overlaps " + t.build + " at " + x + "," + y);
            if (t.floor().isLiquid || t.block() != air) paint(x + a, y + b, deck);
        }
        Tile t = world.tile(x, y);
        t.setBlock(block, team, rotation);
        return t.build;
    }

    static Building enemy(int x, int y, Block block) {
        return place(x, y, block, Team.crux, 2);
    }

    static void wire(Building node, Building target) {
        if (!((PowerNode)node.block).linkValid(node, target))
            throw new IllegalStateException("Out of range: " + node + " -> " + target);
        node.power.links.add(target.pos());
        target.power.links.add(node.pos());
        if (node.power.graph != target.power.graph) node.power.graph.addGraph(target.power.graph);
    }

    static void generators(Building relay, int x, int y, int pairs) {
        for (int a = 0; a < pairs; a++) for (int b = 0; b < 2; b++) {
            int gx = x + a * 2, gy = y + b * 2;
            for (int u = gx; u < gx + 2; u++) for (int v = gy; v < gy + 2; v++) paint(u, v, magmarock);
            wire(relay, enemy(gx, gy, thermalGenerator));
        }
    }

    // No batteries or backup links. All power for this position goes through
    // the relay at the end of the inspection path, including the runway.
    static Building grid(int f, int y, int side, boolean twin) {
        int bank = side > 0 ? 80 : 15;
        int x = twin ? f - 15 : f + 8;
        pad(x + 3, bank, 9, 5, darkPanel4);
        for (int dx = -3; dx <= 3; dx++) for (int dy = -3; dy <= 3; dy++)
            if (Math.max(Math.abs(dx), Math.abs(dy)) == 3) inlay(x + dx, bank + dy, gold);
        Building relay = enemy(x, bank, powerNodeLarge);
        generators(relay, x + 4, bank - 1, 4);
        if (twin) {
            Building corner = enemy(f - 2, bank, powerNodeLarge);
            wire(relay, corner);
            relay = corner;
        }
        int targetX = f + 8;
        int steps = (int)Math.ceil(Math.hypot(targetX - relay.tile.x, bank - y) / 13);
        int start = relay.tile.x;
        for (int k = 1; k <= steps; k++) {
            int u = start + (targetX - start) * k / steps;
            int v = bank + (y - bank) * k / steps;
            if (Math.abs(v - y) > 12) pad(u, v, 2, 2, deck);
            Building next = enemy(u, v, powerNodeLarge);
            wire(relay, next);
            relay = next;
        }
        return relay;
    }

    static void runway(Building relay, int x, int y, int side) {
        int u = relay.tile.x, v = relay.tile.y;
        for (int k = 1; k <= 3; k++) {
            Building next = enemy(u + 12 * k, v + side * (k == 1 ? 5 : 11), powerNodeLarge);
            wire(relay, next);
            relay = next;
        }
        var factory = (UnitFactoryBuild)enemy(x, y, airFactory);
        factory.currentPlan = 0;
        factory.enabled = false;
        wire(relay, factory);
    }

    static int canal(Site s, int v) {
        return s.front + 19 + (int)(4 * Math.sin(v * .13));
    }

    // Leave the canal open. The pathfinder must find a legal crossing itself.
    static void supplyPier(Site s, int side) {
        int x = s.front + 4, y = s.y, bank = side > 0 ? 80 : 15;
        int bend = s.x - 1;
        for (int v = bank; Math.abs(v - y) > 10; v -= side) {
            for (int u = bend - 1; u <= bend + 1; u++) paint(u, v, u == bend ? darkPanel3 : deck);
        }
        for (int u = x + 6; u <= bend; u++) {
            if (Math.abs(u - canal(s, bank) - 2) <= 1) {
                for (int dy = -1; dy <= 1; dy++) paint(u, bank + dy, deepwater);
                continue;
            }
            paint(u, bank, darkPanel3);
            for (int dy : new int[]{-1, 1}) paint(u, bank + dy, deck);
        }
        pad(x, bank, 6, 6, darkPanel3);
        for (int dx : new int[]{-3, 3}) for (int dy = -3; dy <= 3; dy++)
            inlay(x + dx, bank + dy, cyan);
        for (int v = bank - side; Math.abs(v - y) > 12; v -= side)
            for (int dx = -1; dx <= 1; dx++) paint(x + dx, v, dx == 0 ? darkPanel3 : deck);
    }

    static Building configured(JsonValue entry, Class<? extends Block> type) {
        Block block = content.block(entry.getString(0));
        if (entry.size != 3 || !type.isInstance(block))
            throw new IllegalArgumentException("Expected " + type.getSimpleName() + " at " + entry);
        return enemy(entry.getInt(1), entry.getInt(2), block);
    }

    static void batteries(Path layout) throws Exception {
        var config = new JsonReader().parse(Files.readString(layout));
        if (!config.isArray() || config.size == 0) throw new IllegalArgumentException("Empty battery list " + layout);
        // Place every obstacle first, including later batteries and their power nodes.
        record Battery(String name, Building store, mindustry.type.Item item, List<Building> guns, Tile[] via) {}
        var groups = new ArrayList<Battery>();
        for (var entry : config) {
            String label = entry.getString("name");
            var source = entry.require("core");
            var store = world.build(source.getInt(0), source.getInt(1));
            if (!(store instanceof CoreBuild) || store.team != Team.crux)
                throw new IllegalArgumentException(label + " missing enemy core");
            var item = content.item(entry.getString("ammo"));
            var guns = new ArrayList<Building>();
            for (var pos : entry.require("guns")) {
                var gun = configured(pos, ItemTurret.class);
                if (gun.block.hasPower && gun.block.consumesPower) {
                    var power = entry.require("power");
                    var node = world.build(power.getInt(0), power.getInt(1));
                    if (node == null || !(node.block instanceof PowerNode))
                        throw new IllegalArgumentException(label + " missing relay");
                    wire(node, gun);
                }
                guns.add(gun);
            }
            var stops = entry.get("via");
            Tile[] via = new Tile[stops == null ? 0 : stops.size];
            for (int i = 0; i < via.length; i++) {
                var point = stops.get(i);
                via[i] = world.tile(point.getInt(0), point.getInt(1));
                if (via[i] == null) throw new IllegalArgumentException(label + " checkpoint off map");
            }
            groups.add(new Battery(label, store, item, guns, via));
        }
        for (var group : groups) {
            var line = AmmoRouter.route(group.store, group.item, group.guns, null, group.via);
            System.out.printf("%s: %s x%d from (%d,%d), belts=%d splits=%d bridges=%d%n", group.name, group.item.name,
                group.guns.size(), line.outlet().x, line.outlet().y, line.belts().size(), line.splits().size(), line.bridges().size());
        }
        for (int[] p : new int[][]{{3,426,54},{5,690,38},{6,826,58}}) {
            Site s = sites[p[0]];
            AmmoRouter.route(world.build(s.x, s.y), Items.silicon, List.of(world.build(p[1], p[2])));
        }
    }

    static void barricade(int x, int y, int span, Block wall) {
        for (int dy = -span; dy < span; dy += 2) {
            int lip = Math.abs(dy + 1) > span - 3 ? 2 : 0;
            enemy(x + lip, y + dy, wall);
        }
    }

    static void defenses() {
        for (int i = 1; i < 7; i++) {
            int f = sites[i].front, y = sites[i].y;
            Building hub;
            if (i == 2) {
                hub = enemy(f + 8, y, powerNodeLarge);
                generators(hub, f + 7, y + 8, 2);
            } else hub = grid(f, y, i == 5 ? -1 : 1, false);
            barricade(f - 5, y, 10, i == 1 ? copperWallLarge : i <= 3 ? titaniumWallLarge : thoriumWallLarge);
            if (i == 1 || i == 3) {
                for (int dy : new int[]{-8, -3, 2, 7}) wire(hub, enemy(f, y + dy, lancer));
            } else supplyPier(sites[i], i == 5 ? 1 : -1);
            if (i >= 2) wire(hub, enemy(f + 1, y, forceProjector));
            wire(hub, enemy(f + 6, y - 8, parallax));
            if (i >= 3) {
                wire(hub, enemy(f + 10, y + 7, mendProjector));
                wire(hub, enemy(f + 10, y - 6, segment));
                barricade(sites[i].x - 7, y, 6, i == 3 ? titaniumWallLarge : plastaniumWallLarge);
            }
            if (i == 3) runway(hub, 426, 54, 1);
            if (i == 4) for (int dy : new int[]{-9, 8}) wire(hub, enemy(f, y + dy, lancer));
            if (i == 5) runway(hub, 690, 38, -1);
            if (i == 6) runway(hub, 826, 58, 1);
        }
        for (int side : new int[]{1, -1}) {
            int y = 48 + 17 * side, f = 918;
            var hub = grid(f, y, side, true);
            barricade(f - 5, y, 8, surgeWallLarge);
            barricade(947, y, 6, surgeWallLarge);
            wire(hub, enemy(f + 1, y, forceProjector));
            wire(hub, enemy(f + 8, y - side * 6, parallax));
            wire(hub, enemy(f + 10, y - side * 9, segment));
            wire(hub, enemy(f + 7, y - side * 10, mendProjector));
            for (int dy : new int[]{-6, 5}) wire(hub, enemy(f, y + dy, lancer));
        }
    }
}

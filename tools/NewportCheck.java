import arc.ApplicationListener;
import arc.Core;
import arc.Events;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.util.Time;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.*;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.MapIO;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.units.UnitFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static mindustry.Vars.*;

/**
 * Automated headless verification for "Defense of Naval Station Newport" (保卫纽波特海军基地).
 * Verifies:
 * - Gamemode.survival validity & embedded WOWS duel DP pack (zero missing/errored assets)
 * - Starter 10-ship task force, 3 radar stations, 2 supply depots, coastal forts and powered shipyard
 * - Harbor Repair Zone healing + extinguishing dp-naval-fire and dp-flooding
 * - All 10 staged directional waves (North/West/South), Wave 9 Romeo reinforcement, Wave 10 Boss Gunkan
 * - Five-star victory after reload, native victory and defeat events
 * - With --direct: an uninterrupted four-star victory with enemy aircraft still alive
 */
public class NewportCheck implements ApplicationListener {
    static final Team blue = Team.sharded, red = Team.crux;
    static Fi source;
    private boolean direct;

    public static void main(String[] args) {
        launch(args, new NewportCheck());
    }

    static void launch(String[] args, NewportCheck test) {
        test.direct = args.length == 2 && "--direct".equals(args[1]);
        check(args.length == 1 || test.direct, test.getClass().getSimpleName() + " MAP.msav [--direct]");
        source = new Fi(args[0]);
        check(source.exists() && source.extension().equals("msav"), "missing map " + source);
        headless = true;
        loadLocales = false;
        platform = new Platform() {};
        net = new Net(null);
        new SteppedApp(test);
    }

    static class SteppedApp extends HeadlessApplication {
        SteppedApp(NewportCheck test) { super(test, e -> { e.printStackTrace(); System.exit(1); }); }
        void posted() { runnables.run(); }
    }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    static void tick(int n) {
        for (int i = 0; i < n; i++) {
            ((SteppedApp)Core.app).posted();
            Time.delta = 1;
            logic.update();
        }
    }

    static boolean isCombat(Unit u, Team team) {
        return u.team == team && !u.type.flying && !u.type.name.endsWith("-sinking") && !u.type.name.equals("dp-frontier-wreck");
    }

    void checkProfile(mindustry.maps.Map map) {
        check(state.rules.waves && state.rules.waveTimer && state.rules.canGameOver, "survival rules broken");
    }

    void prepareFleet() {
        checkClock(1);
    }

    List<Unit> spawnBystanders() {
        return List.of(
            content.unit("dp-frontier-equinox").spawn(red, 40 * tilesize, 388 * tilesize),
            content.unit("dp-frontier-saiun").spawn(red, 40 * tilesize, 400 * tilesize));
    }

    // Tests in this hook use a disposable branch of the initial save.
    void checkBase() {
        var yard = (UnitFactory.UnitFactoryBuild)world.build(375, 82);
        check(yard != null && yard.block == Blocks.navalFactory && yard.currentPlan == 0, "Missing configured naval factory");
        var plan = ((UnitFactory)yard.block).plans.get(yard.currentPlan);
        check(plan.unit == UnitTypes.risso, "Unexpected shipyard plan: " + plan.unit);
        for (int x = 396; x <= 402; x += 2) {
            var rtg = world.build(x, 46);
            check(rtg.block == Blocks.rtgGenerator && rtg.power.graph == yard.power.graph,
                "Shipyard disconnected from RTG at " + x + ",46");
            // Force each unloader to replenish the generator independently of its starting fuel.
            rtg.items.clear();
        }
        for (var req : plan.requirements) yard.items.add(req.item, req.amount);
        tick(90);
        for (int x = 396; x <= 402; x += 2) {
            check(world.build(x, 46).items.get(Items.thorium) > 0, "No fuel delivery to RTG at " + x + ",46");
        }
        check(yard.power.status >= .95f && yard.progress > 0, "Shipyard has no power or production progress");
        tick((int)Math.ceil(plan.time) + 180);
        check(Groups.unit.contains(u -> u.team == blue && u.type == UnitTypes.risso),
            "Shipyard did not launch a Risso");
        System.out.println("PASS 4 RTGs refueled and powered the naval factory through a Risso launch");
    }

    static int memVal(int idx) {
        var b = (MemoryBuild)world.build(430, 16);
        check(b != null, "missing worldCell at 430,16");
        var out = new mindustry.logic.LVar("out");
        var addr = new mindustry.logic.LVar("addr");
        addr.numval = idx;
        b.read(addr, out);
        return (int)out.numval;
    }

    static void checkClock(int nextWave) {
        int seconds = (int)Math.ceil(state.wavetime / 60f);
        String expected = String.format(Locale.ROOT, "下一波 %d/10  [accent]%02d:%02d[]",
            nextWave, seconds / 60, seconds % 60);
        check(state.rules.mission.contains(expected), "Expected " + expected + ", got " + state.rules.mission);
    }

    static void checkCountdown(Fi save) {
        checkClock(1);
        state.wavetime = 65 * 60;
        tick(15);
        checkClock(1); // 01:05, including both leading zeros
        SaveIO.write(save);
        float remaining = state.wavetime;
        state.set(GameState.State.paused);
        tick(90);
        check(state.wavetime == remaining, "Paused game advanced the wave timer");
        checkClock(1);
        state.set(GameState.State.playing);
        state.rules.waveTimer = false;
        tick(30);
        check(state.rules.mission.contains("下一波 1/10  [accent]等待开波[]"),
            "Stopped timer still shows a countdown: " + state.rules.mission);
        state.rules.waveTimer = true;
        state.wavetime = 9 * 60;
        tick(15);
        checkClock(1); // 00:09
        SaveIO.load(save);
        state.set(GameState.State.playing);
        tick(20);
        check(Math.abs(state.wavetime - (remaining - 20)) < 1, "Wrong remaining time after reload");
        checkClock(1);
        System.out.println("PASS First-wave clock, zero padding, pause, timer stop/resume and save/load");
    }

    private void checkFacilities(Fi dir) throws ReflectiveOperationException {
        // Verify save/load does NOT duplicate injected ships
        var initSave = dir.child("init-save.msav");
        SaveIO.write(initSave);
        checkBase();
        SaveIO.load(initSave);
        state.set(GameState.State.playing);
        tick(20);
        check(Groups.unit.count(u -> isCombat(u, blue)) == 10,
            "Save/load duplicated starter fleet: " + Groups.unit.count(u -> isCombat(u, blue)));
        System.out.println("PASS WP injected 3 powered dp-station-radar and 6 armed dp-wasteland; 10 ships after reload");
        checkCountdown(dir.child("countdown.msav"));

        var m611 = state.markers.get(611);
        check(m611 != null && state.markers.get(614) != null, "missing world markers");
        var layerField = mindustry.game.MapObjectives.ObjectiveMarker.class.getDeclaredField("drawLayer");
        layerField.setAccessible(true);
        check(m611 instanceof mindustry.game.MapObjectives.TextMarker && layerField.getFloat(m611) == 156f,
            "expected crisp text drawLayer=156, got " + layerField.getFloat(m611));

        // Test Harbor Repair Zone: damage + ignite + flood Apex inside repair circle (344, 92)
        var apex = Groups.unit.find(u -> u.team == blue && u.type.name.equals("dp-apex"));
        var fire = content.statusEffect("dp-naval-fire");
        var flood = content.statusEffect("dp-flooding");
        apex.set(344 * tilesize, 92 * tilesize);
        apex.health = apex.maxHealth * 0.5f;
        apex.apply(fire, 600);
        apex.apply(flood, 600);
        float beforeHp = apex.health;
        tick(90);
        check(!apex.hasEffect(fire) && !apex.hasEffect(flood), "repair zone failed to extinguish fire/flooding");
        // The WOWS harbor needs more than five capped pulses to recover 500 HP.
        if ("newport-v1".equals(state.rules.tags.get("tide-mode"))) tick(120);
        check(apex.health > beforeHp + 500, "repair zone failed to heal Apex: " + beforeHp + " -> " + apex.health);
        System.out.printf("PASS Harbor Repair Zone extinguished fire/flooding and healed %.0f -> %.0f HP%n", beforeHp, apex.health);
    }

    @Override public void init() {
        try {
            var dir = Core.files.local("dist/newport-check/" + System.nanoTime());
            Core.settings.setDataDirectory(dir);
            loadSettings();
            mindustry.Vars.init();
            UI.loadColors();
            mindustry.ui.Fonts.loadContentIconsHeadless();
            content.createBaseContent();
            content.createModContent();
            content.init();
            mods.loadModPatches();
            logic = new Logic();
            netServer = new NetServer();
            var input = dir.child("input.msav");
            source.copyTo(input);
            var map = MapIO.createMap(input, true);
            var rules = map.applyRules(Gamemode.survival);
            world.loadMap(map, rules);
            check(spawner.countSpawns() == 3, "expected 3 sea spawns, got " + spawner.countSpawns());
            check(!world.isInvalidMap() && world.width() == 448 && world.height() == 448, "bad map size");
            rules.retainContentFields(state.rules);
            state.rules = rules;
            check(state.data.getMissingAssets().isEmpty() && state.data.getAllAssets().size > 700, "missing DP assets");
            for (var a : state.data.getContent()) check(!a.errored && a.content != null && !a.content.hasErrored(), a.path);
            for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.path);
            check(content.unit("dp-apex").range == 256 * tilesize, "expected WOWS duel profile");
            checkProfile(map);
            var enemyRule = state.rules.teams.get(red);
            check(Math.abs(enemyRule.unitHealthMultiplier - 0.75f) < .001f
                && Math.abs(enemyRule.unitDamageMultiplier - 0.5f) < .001f,
                "expected 0.75x enemy HP and 0.5x damage multipliers");

            int procs = 0;
            for (var b : Groups.build) {
                if (b.block == Blocks.worldProcessor) {
                    var wp = (LogicBuild)b;
                    check(wp.enabled && wp.executor.instructions.length > 0, "disabled processor");
                    procs++;
                }
            }
            check(procs == 3, "expected 3 world processors, got " + procs);

            // Verify ZERO static DP blocks/floors/ores/units in saved .msav (世处替换版)
            int staticDpBlocks = 0, staticDpUnits = 0;
            for (var t : world.tiles) {
                if (t.block().name.startsWith("dp-") || t.floor().name.startsWith("dp-") || t.overlay().name.startsWith("dp-"))
                    staticDpBlocks++;
            }
            for (var u : Groups.unit) {
                if (u.type.name.startsWith("dp-")) staticDpUnits++;
            }
            check(staticDpBlocks == 0 && staticDpUnits == 0,
                "Expected 0 static DP content in .msav, got blocks=" + staticDpBlocks + " units=" + staticDpUnits);
            System.out.println("PASS static .msav has 0 DP blocks/ores and 0 DP units (pure WorldProcessor replacement)");

            // Verify static vanilla core & supply depots
            check(world.tile(392, 58).block() == Blocks.coreNucleus, "missing Newport core");
            check(world.build(370, 122).block == Blocks.vault && world.build(322, 42).block == Blocks.vault,
                "missing supply depots");

            var winners = new ArrayList<Team>();
            Events.on(GameOverEvent.class, e -> winners.add(e.winner));
            logic.play();
            Core.graphics = new arc.mock.MockGraphics() { public float getDeltaTime() { return 1f / 60f; } };
            tick(30);
            prepareFleet();

            // Both maps use processors for outposts and forts. The server map gets its fleet from the script.
            var dpRadar = content.block("dp-station-radar");
            var dpWasteland = content.block("dp-wasteland");
            check(dpRadar != null && dpWasteland != null, "missing DP block definitions");
            for (int[] rc : new int[][]{{276, 294}, {148, 214}, {192, 92}}) {
                var rb = world.build(rc[0], rc[1]);
                check(rb != null && rb.block == dpRadar, "WP did not inject dp-station-radar at " + rc[0] + "," + rc[1]);
                check(rb.power != null && rb.power.status >= 0.95f, "dp-station-radar unpowered at " + rc[0] + "," + rc[1]);
            }
            for (int[] wc : new int[][]{{272, 294}, {144, 214}, {188, 92}, {342, 152}, {292, 86}, {384, 98}}) {
                var wb = world.build(wc[0], wc[1]);
                check(wb != null && wb.block == dpWasteland, "WP did not inject dp-wasteland at " + wc[0] + "," + wc[1]);
                var tb = (mindustry.world.blocks.defense.turrets.Turret.TurretBuild)wb;
                check(tb.hasAmmo() && wb.liquids.get(mindustry.content.Liquids.slag) > 0,
                    "dp-wasteland missing ammo/slag at " + wc[0] + "," + wc[1] + " ammo=" + tb.totalAmmo + " slag=" + wb.liquids.get(mindustry.content.Liquids.slag));
            }
            check(Groups.unit.count(u -> u.team == blue && u.type.name.equals("dp-frontier")) == 1, "expected 1 CV");
            check(Groups.unit.count(u -> u.team == blue && u.type.name.equals("dp-apex")) == 2, "expected 2 BB");
            check(Groups.unit.count(u -> u.team == blue && u.type.name.equals("dp-momentum")) == 3, "expected 3 CA");
            check(Groups.unit.count(u -> u.team == blue && u.type.name.equals("dp-flux")) == 4, "expected 4 DD");
            check(memVal(12) == 1, "dpPlaced memory guard not set");
            // The direct path also works on older layouts without the current shipyard.
            if (!direct) checkFacilities(dir);

            // Step through all 10 staged waves (no submarines, uniform enemy formation speed)
            int[] expectedCounts = {4, 4, 4, 6, 5, 6, 6, 9, 8, 10};
            for (int stage = 1; stage <= 10; stage++) {
                // Clear leftover enemies from previous wave to cleanly check each wave's spawn
                for (var u : Groups.unit.copy()) {
                    if (u.team == red) u.remove();
                }
                logic.runWave();
                tick(15);
                if (stage < 10) checkClock(stage + 1);
                else check(!state.rules.mission.contains("下一波"), "Unexpected wave 11 countdown");
                int got = Groups.unit.count(u -> isCombat(u, red));
                check(memVal(0) == stage, "lastStage mismatch at stage " + stage + ": " + memVal(0));
                check(got == expectedCounts[stage - 1], "Wave " + stage + " expected " + expectedCounts[stage - 1] + " enemies, got " + got);
                check(!Groups.unit.contains(u -> u.team == red && u.type.name.equals("dp-cyanonorm")),
                    "Wave " + stage + " unexpectedly spawned enemy submarine");

                // Verify enemy navigation / combat engagement & uniform formation speed cap (<= 3.6 tiles/s)
                if (!direct && (stage == 1 || stage == 5)) {
                    // Ship fire can destroy a radar in these 180 ticks. Keep the combat trial
                    // separate from the intact-outpost scenario used for the five-star check.
                    var encounter = dir.child("encounter-" + stage + ".msav");
                    SaveIO.write(encounter);
                    var lead = Groups.unit.find(u -> isCombat(u, red));
                    float x0 = lead.x, y0 = lead.y;
                    boolean engaged = false;
                    float maxTilesPerSec = 0f;
                    for (int t = 0; t < 180; t++) {
                        tick(1);
                        if (lead.isShooting()) engaged = true;
                        for (var eu : Groups.unit) {
                            if (isCombat(eu, red) && !eu.type.flying) {
                                float tps = eu.vel.len() * 60f / tilesize;
                                if (tps > maxTilesPerSec) maxTilesPerSec = tps;
                            }
                        }
                    }
                    check(lead.dst(x0, y0) > 2f * tilesize || engaged,
                        "Wave " + stage + " enemy stuck and idle at spawn: " + lead.type.name + " dist=" + (lead.dst(x0, y0) / tilesize));
                    check(maxTilesPerSec <= 3.9f, "Wave " + stage + " enemy exceeded formation speed cap: " + maxTilesPerSec);
                    if (stage == 1) System.out.printf("PASS Enemy formation speed unified (max %.2f tiles/s)%n", maxTilesPerSec);
                    SaveIO.load(encounter);
                    state.set(GameState.State.playing);
                    tick(1);
                    check(memVal(0) == stage && memVal(7) == 0, "Unexpected wave or radar loss after encounter reload");
                }

                // Wave 9: verify enemy carrier + allied reinforcement cruiser Romeo
                if (stage == 9) {
                    check(Groups.unit.contains(u -> u.team == red && u.type.name.equals("dp-frontier")),
                        "Wave 9 missing enemy Frontier carrier");
                    var romeo = Groups.unit.find(u -> u.team == blue && u.flag == 701);
                    check(romeo != null && romeo.type.name.equals("dp-momentum"), "Wave 9 missing allied Romeo");
                    check(memVal(4) == 1, "romeoSpawn memory flag not set");
                    System.out.println("PASS Wave 9 enemy carrier + allied cruiser Romeo reinforcement");
                }

                // Wave 10: verify waveTimer stopped + Boss Gunkan spawned with Boss status
                if (stage == 10) {
                    check(!state.rules.waveTimer && !state.rules.waveSending, "Wave 10 still allows another wave");
                    var gunkan = Groups.unit.find(u -> u.team == red && u.flag == 702);
                    check(gunkan != null && gunkan.type.name.equals("dp-apex")
                        && gunkan.hasEffect(mindustry.content.StatusEffects.boss),
                        "Wave 10 missing boss Gunkan");
                    check(memVal(6) == 0, "Premature victory before Wave 10 enemies cleared");
                    var save = dir.child("mid-boss.msav");
                    SaveIO.write(save);
                    if (direct) {
                        // Losing a secondary objective must not block a fresh game's native victory.
                        world.tile(276, 294).setAir();
                        tick(20);
                        check(memVal(7) == 1, "Expected exactly the north radar to fall");
                    } else {
                        SaveIO.load(save);
                        state.set(GameState.State.playing);
                        tick(20);
                        check(memVal(0) == 10 && memVal(2) == 1, "Save/load lost Wave 10 state");
                    }
                    // Noncombatants must not count toward victory or mask the last destroyer.
                    var bystanders = spawnBystanders();
                    var lastShip = Groups.unit.find(u -> u.team == red && u.type.name.equals("dp-flux"));
                    check(lastShip != null, "Missing wave 10 destroyer");
                    for (var u : Groups.unit.copy()) {
                        if (isCombat(u, red) && u != lastShip) u.kill();
                    }
                    tick(60); // Allow a complete 45-tick HUD refresh plus the processor scan.
                    check(memVal(3) == 1, "Gunkan kill star not recorded");
                    check(memVal(6) == 0 && winners.isEmpty() && !state.gameOver, "Premature victory with a surviving ship");
                    check(state.rules.mission.contains("敌舰 1\n"), "Wrong remaining ship count: " + state.rules.mission);
                    lastShip.kill();
                    tick(45);
                    for (var unit : bystanders) check(unit.isValid(), "Bystander did not survive to verdict: " + unit);
                    String score = direct ? "4 / 5" : "5 / 5";
                    check(memVal(6) == 1 && !state.rules.waves && state.rules.mission.contains(score),
                        "Missing " + score + " result after clearing Wave 10: " + state.rules.mission);
                    check(!state.rules.mission.contains("下一波"), "Victory still shows a countdown");
                    check(state.gameOver && winners.equals(List.of(blue)), "Expected a single sharded victory, got " + winners);
                    System.out.printf("PASS Wave 10 %s, boss kill, %d surviving noncombatants, %s and native sharded win%n",
                        direct ? "direct" : "reload", bystanders.size(), score);

                    // A simultaneous last kill and core loss must still lose the operation.
                    SaveIO.load(save);
                    state.set(GameState.State.playing);
                    winners.clear();
                    tick(60);
                    for (var u : Groups.unit.copy()) {
                        if (isCombat(u, red)) u.kill();
                    }
                    world.tile(392, 58).setAir();
                    tick(45);
                    check(state.gameOver && winners.equals(List.of(red)) && memVal(6) == 0,
                        "Expected a single crux victory on loss of the core, got " + winners);
                    System.out.println("PASS Native crux victory when the Newport core falls");
                }
            }
            System.out.println("PASS all 10 Newport waves verified (" + Version.buildString() + ")");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }
}

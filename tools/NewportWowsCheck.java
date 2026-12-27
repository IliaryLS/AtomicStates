import mindustry.ai.types.LogicAI;
import mindustry.ai.types.NoAI;
import mindustry.content.Blocks;
import mindustry.game.Rules;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.logic.LUnitControl;
import mindustry.maps.Map;
import mindustry.world.blocks.storage.CoreBlock;

import java.util.ArrayList;
import java.util.List;

import static mindustry.Vars.*;

/**
 * Compile alongside NewportCheck.java. Run NewportWowsCheck MAP.msav in a fresh JVM.
 * Emulates the server's fleet handoff, then exercises the actual embedded processors.
 * Player selection, spotting calculations and networked shells belong to the script tests.
 */
public class NewportWowsCheck extends NewportCheck {
    static final int fleetFlag = 430185; // NewportWatch.FLEET_FLAG

    public static void main(String[] args) {
        launch(args, new NewportWowsCheck());
    }

    static void checkLobbyRules(Rules r) {
        check("430185".equals(r.tags.get("@mapScript")) && "newport-v1".equals(r.tags.get("tide-mode")),
            "missing Newport server binding");
        check(!r.pvp && r.waves && !r.waveTimer && !r.waveSending && r.canGameOver && r.winWave == 0,
            "the lobby must wait for the server without a native wave limit");
        check(r.tags.get("newport-fleet") == null, "map already marked as launched");
        check(r.blockWhitelist && r.bannedBlocks.isEmpty() && r.isBanned(Blocks.navalFactory)
            && r.buildSpeed(blue) == 0 && !r.logicUnitBuild && !r.logicUnitDeconstruct && !r.coreBuildAndConfig,
            "building, factory or processor construction still enabled");
    }

    @Override void checkProfile(Map map) {
        checkLobbyRules(map.rules());
        checkLobbyRules(state.rules);
        check(!((CoreBlock)Blocks.coreNucleus).allowSpawn && Blocks.coreNucleus.fogRadius == 1,
            "Newport core still grants a respawn or excess vision");
        check(!Groups.build.contains(b -> b.block == Blocks.navalFactory), "legacy shipyard remains");
        // Stock clients try to reclaim the nearest same-type ship after death.
        // Only the scripted handoff may give a captain control. Keep this probe outside Groups.
        var captain = Player.create();
        captain.team(blue);
        for (var hull : List.of("wake", "flux", "momentum", "apex", "frontier")) {
            var type = content.unit("dp-" + hull);
            check(type != null && !type.playerControllable, "automatic possession allowed for " + hull);
            var ship = type.create(blue);
            captain.unit(ship);
            check(captain.unit() == ship && ship.controller() == captain, "scripted handoff rejected for " + hull);
            captain.clearUnit();
        }
        System.out.println("PASS all five hulls block automatic possession and accept direct player assignment");
        var vision = content.unit("dp-strait-vision");
        check(state.rules.fog && vision != null && vision.flying && !vision.isEnemy && !vision.targetable
            && !vision.hittable && !vision.useUnitCap && !vision.drawBody && !vision.drawMinimap,
            "missing or interactive vision unit");
        System.out.println("PASS survival binding, locked construction, no shipyard or core respawn");
    }

    @Override void prepareFleet() {
        float before = state.wavetime;
        tick(1800);
        check(state.wave == 1 && state.wavetime == before && memVal(0) == 0 && memVal(12) == 1
            && !state.gameOver && Groups.unit.isEmpty(), "lobby auto-launched a ship, a core unit or a wave");
        check(state.rules.mission.contains("等待开波"), "lobby HUD displays a running clock");

        // Stand in for one human and nine AI seats. No script is evaluated in this JVM.
        String[] hulls = {"frontier", "apex", "apex", "momentum", "momentum", "momentum", "flux", "flux", "flux", "flux"};
        int[][] berths = {{356,74},{346,98},{336,78},{334,118},{324,96},{318,72},{322,134},{312,116},{308,96},{306,74}};
        for (int i = 0; i < hulls.length; i++) {
            var ship = content.unit("dp-" + hulls[i]).spawn(blue, berths[i][0] * tilesize, berths[i][1] * tilesize);
            ship.rotation = 135;
            ship.flag = fleetFlag + (i == 0 ? 1 : 0); // seat 1 for the captain, 0 for AI reserves
            if (i == 0) ship.controller(new NoAI());
            check(ship.floorOn().isLiquid, "blocked launch berth " + i);
        }
        state.rules.tags.put("newport-fleet", "launched");
        state.wavetime = state.rules.waveSpacing;
        state.rules.waveTimer = true;
        tick(30);
        checkClock(1);
        System.out.println("PASS empty 30s lobby, simulated ten-ship departure and server timer release");
    }

    static List<Unit> spotters() {
        var eyes = new ArrayList<Unit>();
        for (var team : List.of(red, blue)) {
            // Inside both the perimeter and the repair zone, even with no real target in sight.
            var eye = content.unit("dp-strait-vision").spawn(team, 344 * tilesize, 92 * tilesize);
            eye.controller(new NoAI());
            eyes.add(eye);
        }
        return eyes;
    }

    @Override void checkBase() {
        // Isolate harbor repairs from the carrier's independent repair beams.
        Groups.unit.find(u -> u.team == blue && u.type.name.equals("dp-frontier")).remove();
        var eyes = spotters();
        var blueEye = eyes.get(1);
        float damaged = blueEye.maxHealth / 2;
        blueEye.health = damaged;
        tick(90);
        check(eyes.stream().allMatch(Unit::isValid) && memVal(1) == 0 && memVal(7) == 0 && memVal(8) == 0,
            "vision contacts caused a false perimeter or outpost failure");
        check(blueEye.health == damaged, "vision health changed from " + damaged + " to " + blueEye.health);
        // Exercise the native countdown before manually staging the ten waves on the clean branch.
        state.wavetime = 1;
        tick(60);
        check(state.wave == 2 && memVal(0) == 1 && memVal(1) == 0 && state.rules.mission.contains("敌舰 4\n"),
            "timer did not launch exactly four ships, or the HUD counted a vision contact: " + state.rules.mission);
        // Positive controls on this disposable save: the perimeter must recognize a real ship,
        // and all three radar losses must be recorded before we restore the clean branch.
        content.unit("dp-flux").spawn(red, 344 * tilesize, 92 * tilesize).controller(new NoAI());
        tick(15);
        check(memVal(1) == 1, "real destroyer did not breach the perimeter");
        int[][] radars = {{276,294},{148,214},{192,92}};
        for (int i = 0; i < radars.length; i++) {
            world.tile(radars[i][0], radars[i][1]).setAir();
            tick(15);
            check(memVal(7) == (1 << (i + 1)) - 1, "radar loss bit " + i);
        }
        world.tile(370, 122).setAir();
        tick(15);
        check(memVal(8) == 1, "north depot loss");
        world.tile(322, 42).setAir();
        tick(15);
        check(memVal(8) == 3, "south depot loss");
        System.out.println("PASS both vision contacts ignored, destroyer detected, three radar and two depot losses tracked");
    }

    @Override List<Unit> spawnBystanders() {
        // The staged waves reach this save during Romeo's 14-second approach order.
        var romeo = Groups.unit.find(u -> u.team == blue && u.flag == 701);
        check(romeo != null && romeo.controller() instanceof LogicAI ai && ai.control == LUnitControl.approach
            && ai.moveX == 314 * tilesize && ai.moveY == 176 * tilesize && memVal(5) == 0,
            "Romeo lost its world processor order after reload");
        System.out.println("PASS Romeo still follows the world processor approach order after reload");
        check("launched".equals(state.rules.tags.get("newport-fleet"))
            && Groups.unit.count(u -> isCombat(u, blue) && u.flag == fleetFlag) == 9
            && Groups.unit.count(u -> isCombat(u, blue) && u.flag == fleetFlag + 1) == 1,
            "wave 10 reload lost the deployed fleet marker or ship flags");
        var survivors = new ArrayList<>(super.spawnBystanders());
        survivors.addAll(spotters());
        return survivors;
    }
}

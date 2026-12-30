import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import arc.files.Fi;
import arc.struct.Seq;
import arc.util.Time;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.mod.data.*;
import mindustry.type.UnitType;
import mindustry.world.blocks.payloads.*;
import mindustry.world.blocks.payloads.PayloadMassDriver.PayloadDriverBuild;
import static mindustry.Vars.*;

/**
 * JDK 17 + Mindustry v160.8, no world processors.
 * java -Dfile.encoding=UTF-8 -cp server-release.jar tools/WarpGateCheck.java [path/to/assets]
 * The test drives only the two real gate buildings, supplying each power graph's satisfaction directly.
 */
public class WarpGateCheck implements ApplicationListener {
    static Fi assets;
    static PayloadMassDriver gate;
    static final Team team = Team.sharded;
    static PayloadDriverBuild source, exit;

    public static void main(String[] args) {
        assets = new Fi(args.length == 0 ? "assets" : args[0]);
        platform = new Platform(){};
        net = new mindustry.net.Net(null);
        new HeadlessApplication(new WarpGateCheck(), error -> {
            error.printStackTrace();
            System.exit(1);
        });
    }

    static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    @Override public void init() {
        Core.settings.setDataDirectory(Core.files.local("dist/warp-test-" + System.nanoTime()));
        loadLocales = false;
        headless = true;
        loadSettings();
        mindustry.Vars.init();
        UI.loadColors();
        mindustry.ui.Fonts.loadContentIconsHeadless();
        content.createBaseContent();
        content.createModContent();
        content.init();
        logic = new Logic();
        loadDP();
        world.beginMapLoad();
        world.resize(990, 810).fill();
        for (var tile : world.tiles) tile.setFloor(Blocks.stone.asFloor());
        world.endMapLoad();
        Time.delta = 1;
        state.rules.unitCap = 250;
        state.rules.canGameOver = false;
        world.tile(30, 30).setBlock(Blocks.coreShard, team);

        check(gate.size == 5 && gate.maxPayloadSize == 5 && !gate.canOverdrive, "gate size or overdrive");
        check(gate.consPower != null && gate.consPower.usage == 80f, "expected 80 power/tick");
        check(gate.range >= Math.hypot(800, 800) * tilesize, "vanilla editor diagonal");
        System.out.printf("Mindustry %s, range=%.1f tiles, max size=%.1f%n",
            Version.buildString(), gate.range / tilesize, gate.maxPayloadSize);

        boundaries();
        blockedUnit();
        transferBuilding();
        rejectedLink(gate, gate, Team.crux, 80);
        interruptPower(gate, UnitTypes.dagger, 100);
        timing(gate, 120);
        exitPower();
        mobileCores();
        heavyGate();
        System.out.println("PASS warp gate");
        System.exit(0);
    }

    static void loadDP() {
        var defs = new Seq<DataAsset>();
        for (var type : ContentAsset.loadableContent) {
            String folder = switch (type) {
                case status -> "statuses";
                case weather -> "weather";
                default -> type.name() + "s";
            };
            for (var f : assets.child("content").child(folder).list(".json")) {
                defs.add(new ContentAsset(f.name(), type, f.readString("UTF-8")));
            }
        }
        for (var f : assets.child("patches").list(".json")) {
            var patch = new PatchAsset(f.readString("UTF-8"));
            patch.setPath(f.name());
            defs.add(patch);
        }
        state.data.load(defs);
        for (var a : state.data.getContent()) check(!a.errored && a.warnings.isEmpty(), a.name + " " + a.warnings);
        for (var p : state.data.getPatches()) check(!p.error && p.warnings.isEmpty(), p.name + " " + p.warnings);
        gate = (PayloadMassDriver)content.block("dp-warp-gate");
        check(gate != null, "missing dp-warp-gate");
    }

    static PayloadDriverBuild place(PayloadMassDriver type, int x, int y, Team owner) {
        world.tile(x, y).setBlock(type, owner, 0);
        return (PayloadDriverBuild)world.build(x, y);
    }

    static void pair(int x, int y, int destX, int destY, Team owner) {
        pair(gate, gate, x, y, destX, destY, owner);
    }

    static void pair(PayloadMassDriver from, PayloadMassDriver to, int x, int y, int destX, int destY, Team owner) {
        source = place(from, x, y, team);
        exit = place(to, destX, destY, owner);
        source.configured(null, exit.pos());
        check(source.link == exit.pos(), "link not configured");
        source.power.status = exit.power.status = 1f;
    }

    static void ticks(int count) {
        var gates = new PayloadDriverBuild[]{source, exit};
        for (int i = 0; i < count; i++) {
            source.update();
            exit.update();
            for (var g : gates) {
                check(Float.isFinite(g.turretRotation + g.charge + g.reloadCounter + g.curSize
                    + g.payLength + g.payVector.x + g.payVector.y + g.payRotation), "nonfinite gate state");
            }
        }
    }

    static Unit put(UnitType type) {
        var unit = type.create(team);
        unit.set(source);
        unit.health = 81;
        unit.apply(StatusEffects.overdrive, 600);
        unit.add();
        check(unit.isAdded() && !unit.dead && source.canControlSelect(unit), type + " cannot enter");
        source.onControlSelect(unit);
        check(!unit.isAdded() && source.payload instanceof UnitPayload p && p.unit == unit, "unit entry");
        return unit;
    }

    static void received(Unit unit) {
        check(source.payload == null && exit.payload == null && unit.isAdded() && !unit.dead, "unit exit");
        check(unit.x > exit.x && unit.within(exit, (exit.block.size / 2 + 2) * tilesize), "unit output position");
        check(unit.team == team && unit.health == 81 && unit.hasEffect(StatusEffects.overdrive), "unit state");
        unit.remove();
    }

    static void boundaries() {
        pair(10, 10, 975, 793, team);
        var small = UnitTypes.dagger.create(team);
        small.set(source);
        small.spawnedByCore = true;
        check(!source.canControlSelect(small), "core-spawned unit can enter");
        check(source.acceptPayload(source, new BuildPayload(gate, team)), "size 5 rejected");
        check(!source.acceptPayload(source, new BuildPayload(Blocks.tetrativeReconstructor, team)), "size 9 accepted");
        var large = UnitTypes.eclipse.create(team);
        check(large.hitSize > 5 * tilesize && !source.acceptUnitPayload(large)
            && !source.acceptPayload(source, new UnitPayload(large)), "oversized unit accepted");
        System.out.println("PASS native size limits and core-spawned exclusion");
    }

    static void blockedUnit() {
        var wall = world.tile(exit.tileX() + exit.block.size / 2 + 1, exit.tileY());
        wall.setBlock(Blocks.copperWall, team);
        var unit = put(UnitTypes.dagger);
        ticks(400);
        check(!unit.isAdded() && source.payload == null && exit.payload instanceof UnitPayload p && p.unit == unit,
            "blocked exit failed to retain payload");
        check(!exit.acceptPayload(source, new UnitPayload(UnitTypes.dagger.create(team))), "occupied exit accepts second payload");
        wall.setAir();
        ticks(100);
        received(unit);
        System.out.printf("PASS %.1f tile diagonal, blocked/unblocked exit, unit identity, health and status%n",
            source.dst(exit) / tilesize);
    }

    static void transferBuilding() {
        pair(10, 60, 975, 60, team);
        var vault = new BuildPayload(Blocks.vault, team);
        vault.build.health = 199;
        vault.build.items.add(Items.copper, 33);
        check(source.acceptPayload(source, vault), "vault rejected");
        source.handlePayload(source, vault);
        ticks(400);
        check(source.payload == null && exit.payload == vault, "building not held at exit");
        var tile = world.tile(exit.tileX() + 4, exit.tileY());
        tile.setBlock(Blocks.payloadConveyor, team, 0);
        ticks(90);
        check(source.payload == null && exit.payload == null && tile.build.getPayload() == vault, "building not forwarded");
        check(vault.build.health == 199 && vault.build.items.get(Items.copper) == 33 && vault.build.team == team,
            "building state not preserved");
        System.out.println("PASS straight shot with vault, contents intact on receiving payload conveyor");
    }

    static void rejectedLink(PayloadMassDriver from, PayloadMassDriver to, Team owner, int y) {
        pair(from, to, 10, y, 975, y, owner);
        var unit = put(UnitTypes.dagger);
        ticks(400);
        check(exit.payload == null && unit.x < world.unitWidth() / 2, "invalid endpoint received unit");
        System.out.printf("PASS rejected %s to %s (%s)%n", from, to, owner);
    }

    static void interruptPower(PayloadMassDriver type, UnitType payload, int y) {
        pair(type, type, 10, y, 975, y, team);
        var unit = put(payload);
        for (int i = 0; i < 200 && source.charge < type.chargeTime / 2; i++) ticks(1);
        check(source.charge > 0 && source.charge < type.chargeTime, "initial charge");
        source.power.status = 0;
        ticks(300);
        check(source.payload instanceof UnitPayload p && p.unit == unit && exit.payload == null && !unit.isAdded(),
            "unpowered sender lost or sent unit");
        source.power.status = 1;
        ticks(400);
        received(unit);
        System.out.printf("PASS %s power loss during charge, resumed %s once after restoration%n", type, payload);
    }

    static void timing(PayloadMassDriver type, int y) {
        check(type.rotateSpeed == 180f && type.chargeTime == 4f && type.payloadSpeed == 40f
            && type.transferEffect.lifetime == 1f && type.reload == 120f, type + " timing");
        pair(type, type, 10, y, 100, y, team);
        // Both turrets start north and turn 90 degrees to face each other.
        source.turretRotation = exit.turretRotation = 90f;
        var unit = put(UnitTypes.dagger);
        int senderTurns = 0, receiverTurns = 0, firstCharge = 0, sent = 0;
        for (int tick = 1; tick <= 6; tick++) {
            float from = source.turretRotation, to = exit.turretRotation;
            ticks(1);
            if (source.turretRotation != from) senderTurns++;
            if (exit.turretRotation != to) receiverTurns++;
            if (firstCharge == 0 && source.charge > 0) firstCharge = tick;
            if (source.payload == null && sent == 0) sent = tick;
        }
        check(senderTurns == 1 && receiverTurns == 1, type + " quarter turn");
        check(firstCharge == 3 && sent == 6 && exit.payload instanceof UnitPayload p && p.unit == unit,
            type + " handoff");
        ticks(1);
        check(!unit.isAdded(), type + " early release");
        ticks(1);
        received(unit);

        // The next payload may wait inside the gate, but cannot skip the reload.
        var next = put(UnitTypes.dagger);
        int elapsed = 2; // ticks since the first handoff
        while (source.payload != null && elapsed < 140) {
            ticks(1);
            elapsed++;
        }
        check(elapsed >= type.reload && elapsed <= type.reload + type.chargeTime + 1
            && exit.payload instanceof UnitPayload p && p.unit == next, type + " consecutive transfers");
        ticks(2);
        received(next);
        System.out.printf("PASS %s handoff at tick %d, released at tick 8, reload %.0f, handoff interval %d%n",
            type, sent, type.reload, elapsed);
    }

    static void heavyGate() {
        var heavy = (PayloadMassDriver)content.block("dp-heavy-warp-gate");
        check(heavy != null && heavy.size == 9 && heavy.maxPayloadSize == 9, "heavy gate size");
        check(!heavy.canOverdrive && heavy.consPower != null && heavy.consPower.usage == 240f, "heavy gate power");
        check(heavy.range == gate.range && heavy.reload == gate.reload && heavy.chargeTime == gate.chargeTime,
            "heavy gate range and timing");
        pair(heavy, heavy, 10, 280, 975, 760, team);
        blockedUnit();
        interruptPower(heavy, UnitTypes.eclipse, 300);
        timing(heavy, 380);
        rejectedLink(gate, heavy, team, 320);
        rejectedLink(heavy, gate, team, 340);

        pair(heavy, heavy, 10, 360, 975, 360, team);
        var oversize = new BuildPayload(content.block("dp-unlimited-assembler"), team);
        check(oversize.size() > 9 * tilesize && !source.acceptPayload(source, oversize), "oversize building accepted");
        var load = new BuildPayload(Blocks.tetrativeReconstructor, team);
        check(load.size() == 9 * tilesize && source.acceptPayload(source, load), "9-tile payload rejected");
        source.handlePayload(source, load);
        ticks(400);
        check(source.payload == null && exit.payload == load, "heavy building not held at exit");
        var next = place(heavy, exit.tileX() + heavy.size, exit.tileY(), team);
        ticks(90);
        check(exit.payload == null && next.payload == load, "heavy building not forwarded");
        System.out.println("PASS 9-tile building handoff and forwarding, oversized building rejected");
    }

    // While carried, an MCV is absent from the same per-type cache used by mlog fetch unitCount.
    static void mobileCores() {
        int y = 180;
        for (String name : new String[]{"dp-aleph", "dp-bet", "dp-gimel"}) {
            pair(10, y, 975, y, team);
            var type = content.unit(name);
            var unit = put(type);
            state.teams.updateTeamStats();
            var cache = team.data().unitCache(type);
            check(cache == null || !cache.contains(unit), "loaded MCV unexpected presence");
            ticks(400);
            state.teams.updateTeamStats();
            check(team.data().unitCache(type).contains(unit), "released MCV not found");
            received(unit);
            System.out.printf("PASS %s absent from unitCache during transport and restored on release%n", name);
            y += 10;
        }
    }

    static void exitPower() {
        pair(10, 220, 975, 220, team);
        exit.power.status = 0;
        var unit = put(UnitTypes.dagger);
        ticks(300);
        check(source.payload != null && exit.payload == null && !unit.isAdded(), "unaligned exit moved while unpowered");
        exit.power.status = 1;
        ticks(400);
        received(unit);
        System.out.println("PASS unpowered unaligned receiver blocked until power restored");
        pair(10, 240, 975, 240, team);
        exit.turretRotation = 180;
        exit.power.status = 0;
        unit = put(UnitTypes.dagger);
        ticks(400);
        // In v160.8 an aligned receiver accepts the handoff before its efficiency check.
        check(exit.efficiency == 0 && source.efficiency == 1, "test requires unpowered exit");
        received(unit);
        System.out.println("PASS native pre-aligned receiver releases even without power");
    }
}

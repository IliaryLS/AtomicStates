import arc.ApplicationListener;
import arc.Core;
import arc.backend.headless.HeadlessApplication;
import java.util.HashSet;
import java.util.Set;
import mindustry.ai.types.AssemblerAI;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.gen.*;
import mindustry.io.SaveIO;
import mindustry.type.UnitType;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.units.UnitAssembler;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;

import static mindustry.Vars.*;

/** Compile with GlintGameplay.java and the v160.8 server JAR. Run from the repository root. */
public class AssemblyDroneCheck extends GlintGameplay {
    public static void main(String[] args) {
        platform = new Platform(){};
        net = new mindustry.net.Net(platform.getNet());
        new HeadlessApplication(new ApplicationListener() {
            @Override public void init() {
                Core.settings.setDataDirectory(Core.files.local("dist/drone-test/" + System.nanoTime()));
                loadLocales = false;
                headless = true;
                loadSettings();
                mindustry.Vars.init();
                UI.loadColors();
                mindustry.ui.Fonts.loadContentIconsHeadless();
                content.createBaseContent();
                content.createModContent();
                content.init();
                mods.loadModPatches();
                var test = new AssemblyDroneCheck();
                logic = test;
                netServer = new NetServer();
                test.runChecks();
                System.exit(0);
            }
        }, e -> { e.printStackTrace(); System.exit(1); });
    }

    static void engines() {
        for (var name : new String[]{"lilium", "nelumbo"}) {
            var jets = type(name).engines;
            check(jets.size == 1 && jets.first().x == 0 && jets.first().y < 0 && jets.first().radius > 0,
                name + " expected one centered exhaust, got " + jets.size);
        }
        var jets = type("lycoris").engines;
        check(jets.size == 2 && jets.first().x != 0 && jets.first().x == -jets.peek().x &&
            jets.first().y == jets.peek().y && jets.first().radius > 0 && jets.first().radius == jets.peek().radius,
            "lycoris twin exhausts");
        System.out.println("PASS lilium/nelumbo centered, lycoris twin engines");
    }

    void ticks(int n) {
        for (int i = 0; i < n; i++) tick();
    }

    static UnitAssemblerBuild place(UnitAssembler block, int x, int y) {
        world.tile(x, y).setBlock(block, blue, 0);
        world.tile(x - (block.size + 1) / 2, y).setBlock(Blocks.powerSource, blue);
        return (UnitAssemblerBuild)world.build(x, y);
    }

    static Set<Integer> crew(UnitAssemblerBuild b, UnitType expected) {
        check(b.units.size == 4, b.block + " drones=" + b.units.size + " power=" + b.power.status);
        var ids = new HashSet<Integer>();
        for (var u : b.units) {
            check(u.type == expected && u.team == b.team && u.isAdded() && u instanceof BuildingTetherc t &&
                t.building() == b && u.controller() instanceof AssemblerAI ai && ai.inPosition(),
                "incorrect drone, tether or position at " + b.tile + ": " + u + " " + u.controller());
            check(ids.add(u.id), "duplicate drone " + u.id);
        }
        return ids;
    }

    // Use the assembler's input paths. Leave progress, efficiency, drone movement and spawning to the game.
    void supply(UnitAssemblerBuild b) {
        var plan = b.plan();
        check(plan.unit == type("frontier") && plan.time == 24000, "unexpected assembly plan");
        for (var req : plan.requirements) {
            for (int i = 0; i < req.amount; i++) {
                var cargo = new UnitPayload(((UnitType)req.item).create(blue));
                cargo.unit.set(b);
                check(b.acceptPayload(b, cargo), "rejected payload " + req.item);
                b.handlePayload(b, cargo);
                tick();
            }
        }
        check(b.getPayloads().contains(plan.requirements), "payloads missing");
        for (var req : plan.itemReq) {
            check(b.acceptStack(req.item, req.amount, null) == req.amount, "rejected item " + req.item);
            b.handleStack(req.item, req.amount, null);
        }
        ticks(8);
        check(b.progress == 0, "advanced without liquid");
    }

    void assemble(UnitAssemblerBuild b, int n) {
        for (int i = 0; i < n; i++) {
            for (var req : b.plan().liquidReq) {
                check(b.acceptLiquid(b, req.liquid), "rejected " + req.liquid);
                b.handleLiquid(b, req.liquid, req.amount);
            }
            tick();
        }
    }

    void runChecks() {
        var vanilla = new UnitAssembler[]{(UnitAssembler)Blocks.tankAssembler, (UnitAssembler)Blocks.shipAssembler,
            (UnitAssembler)Blocks.mechAssembler};
        loadDefinitions();
        engines();
        var block = (UnitAssembler)content.block("dp-unlimited-assembler");
        var drone = type("unlimited-drone");
        check(block.droneType == drone && block.dronesCreated == 4 &&
            content.blocks().count(b -> b instanceof UnitAssembler a && a.droneType == drone) == 1,
            "custom drone must be exclusive to the unlimited assembler");
        arena();
        world.tile(12, 12).setBlock(Blocks.coreShard, blue);
        // Frontier is a naval unit. Give both launch bays open water.
        for (int y : new int[]{45, 120})
            for (int x = 36; x <= 55; x++)
                for (int dy = -9; dy <= 10; dy++) world.tile(x, y + dy).setFloor(Blocks.deepwater.asFloor());
        for (int i = 0; i < vanilla.length; i++) {
            var a = vanilla[i];
            check(a.droneType == UnitTypes.assemblyDrone && a.dronesCreated == 4 && a.droneConstructTime == 240,
                "changed vanilla drone settings " + a);
            place(a, 100, 30 + i * 45);
        }

        // Reproduce a pre-change crew by using the old drone type for one build cycle only.
        var old = place(block, 30, 120);
        block.droneType = UnitTypes.assemblyDrone;
        ticks(1400);
        block.droneType = drone;
        var oldIds = crew(old, UnitTypes.assemblyDrone);
        for (int i = 0; i < vanilla.length; i++)
            crew((UnitAssemblerBuild)world.build(100, 30 + i * 45), UnitTypes.assemblyDrone);
        System.out.println("PASS all three vanilla assemblers deployed four vanilla drones each");

        var current = place(block, 30, 45);
        ticks(1400);
        var ids = crew(current, drone);
        supply(current);
        assemble(current, 120);
        float progress = current.progress;
        check(Math.abs(progress - 120f / current.plan().time) < 0.00001f, "full crew progress " + progress);
        System.out.println("PASS four tethered AssemblerAI drones in position, 120 ticks progress=" + progress);

        var save = Core.settings.getDataDirectory().child("crews.msav");
        SaveIO.write(save);
        SaveIO.load(save);
        current = (UnitAssemblerBuild)world.build(30, 45);
        old = (UnitAssemblerBuild)world.build(30, 120);
        ticks(20);
        var reloaded = type("unlimited-drone");
        check(crew(old, UnitTypes.assemblyDrone).equals(oldIds) && crew(current, reloaded).equals(ids) &&
            current.progress == progress, "lost crew IDs or in-progress assembly on reload");
        old.units.first().kill();
        ticks(600);
        check(old.units.size == 4 && old.units.count(u -> u.type == UnitTypes.assemblyDrone && oldIds.contains(u.id)) == 3 &&
            old.units.count(u -> u.type == reloaded && u instanceof BuildingTetherc t &&
                t.building() == world.build(30, 120) && u.controller() instanceof AssemblerAI ai && ai.inPosition()) == 1,
            "replacement for legacy drone");
        System.out.println("PASS SaveIO retained both crews and progress, one legacy loss got one new drone");

        var ship = type("frontier");
        check(current.plan().unit == ship, "post-load output " + current.plan().unit);
        var launched = new HashSet<Integer>();
        arc.Events.on(mindustry.game.EventType.UnitCreateEvent.class, e -> {
            if (e.spawner == world.build(30, 45) && e.unit.type == ship && e.unit.team == blue) launched.add(e.unit.id);
        });
        assemble(current, (int)current.plan().time - 120 + 12);
        check(launched.size() == 1 && current.progress == 0, "assembly progress=" + current.progress +
            " spawned=" + launched + " supplies=" + current.getPayloads().contains(current.plan().requirements));
        check(Groups.unit.count(u -> u.type == ship && launched.contains(u.id) && !u.dead && u.floorOn().isLiquid) == 1,
            "lost carrier " + launched);
        check(crew(current, reloaded).equals(ids), "crew replaced " + crew(current, reloaded) + " vs " + ids);
        world.tile(30, 45).setBlock(Blocks.air);
        ticks(5);
        check(!Groups.unit.contains(u -> ids.contains(u.id)), "drones outlived their assembler");
        System.out.println("PASS Frontier completed with real inputs, detached drones despawned");
    }
}

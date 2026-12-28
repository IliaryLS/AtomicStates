import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.payloads.PayloadSource.PayloadSourceBuild;
import mindustry.world.blocks.payloads.UnitPayload;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import mindustry.world.blocks.storage.Unloader.UnloaderBuild;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.units.UnitAssembler.UnitAssemblerBuild;

import static mindustry.Vars.*;

/** The two southern workshops. The logistics controller owns its own world cell. */
class LogisticsDock extends District {
    static final int[] bays = {112, 119, 126, 135, 142, 149};
    static final String[] inputs = {"crawler", "flare", "retusa", "risso", "mono", "nova"};
    static final String[] outputs = {"mygalix", "glint", "cyanonorm", "wake", "plantago", "prelude"};
    static final String[] captions = {
        "爬虫 → 赤蝻", "星辉 → 浮光", "潜螺 → 黑藻", "梭鱼 → 潮痕", "独影 → 车前草", "新星 → 序幕"
    };

    static void build() {
        logistics();
        hangar();
        dock();
    }

    static void logistics() {
        // Only the player starts the cargo lanes. No operators are fed to the core.
        put(298, 131, "dp-entangle-anchor");
        for (int sign : new int[]{-1, 1}) {
            int x = 298 + sign * 3;
            put(x, 123, "item-source");
            for (int y = 124; y <= 130; y++) put(x, y, "titanium-conveyor", 1);
            for (int i = 3; i > 0; i--) put(298 + i * sign, 131, "titanium-conveyor", sign < 0 ? 0 : 2);
            put(x, 122, "surge-wall");
            put(x + sign, 123, "titanium-wall");
            put(x + sign, 131, "titanium-wall");
            put(x, 132, "thorium-wall");
            put(298 + sign, 130, "battery");
            put(298 + sign, 129, "solar-panel");
        }
        plaque(298, 123, "[#ffad73]B1   双路发货[]\n左侧物品源选铜，右侧选铅。\n同一种货攒到 31 件才发，最多暂存 60 件。\n看上方的发送节点，哪一路先发走了？");
        put(304, 118, "world-cell");
        processor(303, 118, "scripts/entangle-logistics-wp.mlog", 304, 118);

        put(315, 131, "dp-operator-synthesizer");
        put(314, 128, "logic-processor");
        source(315, 136, "phase-fabric");
        for (int y = 135; y >= 133; y--) put(315, y, "titanium-conveyor", 3);
        put(317, 131, "dp-entangle-vault");
        ((UnloaderBuild)put(319, 131, "unloader")).sortItem = Items.copper;
        put(314, 136, "titanium-wall");
        put(316, 136, "titanium-wall");
        put(313, 132, "thorium-wall");
        put(313, 130, "thorium-wall");
        put(317, 129, "battery");
        put(318, 129, "solar-panel");
        plaque(315, 126, "[#cb9aff]B2   算子发生器[]\n上方送来相织布。紧贴发生器的处理器提供算力。\n接收仓每收 1 件货就花 1 个算子。\n这里用本地算子，核心不参与演示。");
        plaque(320, 129, "[#cb9aff]B3   申请收货[]\n点接收仓右边的装卸器，取消铜的选择。\n空选会镜像全部货物，看看铅是否也送到了。\n单种库存低于 100 时才补，最多补到 200。");
    }

    static void feedUnit(int x, int y, int rotation, String name) {
        var b = (PayloadSourceBuild)put(x, y, "payload-source", rotation);
        b.unit = content.unit(name);
        check(b.unit != null, "Missing airframe " + name);
    }

    static void hangar() {
        // Each real reconstruction ends against a stop so naval samples stay on
        // their carriers and no open input can flood the team with units.
        for (int i = 0; i < bays.length; i++) {
            int x = bays[i];
            feedUnit(x, 139, 3, inputs[i]);
            put(x, 135, "dp-spcific-reconstructor", 3);
            liquid(x - 1, 135, "dp-steam-water");
            put(x + 2, 135, "item-source");
            put(x, 133, "payload-conveyor", 3);
            put(x, 131, "titanium-wall");
            put(x - 1, 131, "thorium-wall");
            put(x + 1, 131, "thorium-wall");
            plaque(x + 2, 133, "[#8abcd1]E" + (i + 1) + "   " + captions[i]
                + "[]\n右侧物品源选钛。每次改装消耗 15 钛和临界蒸汽。\n成品留在挡墙前的载荷传送带上。");
        }

        // Follow one branch through the vanilla upgrade chain patched by DP.
        feedUnit(136, 124, 0, "dp-glint");
        put(140, 124, "additive-reconstructor");
        put(144, 124, "multiplicative-reconstructor");
        put(148, 124, "payload-conveyor");
        for (int y = 123; y <= 125; y++) put(150, y, y == 124 ? "surge-wall" : "titanium-wall");
        put(140, 126, "item-source");
        source(140, 122, "graphite");
        source(143, 127, "metaglass");
        source(144, 127, "silicon");
        source(145, 127, "titanium");
        power(141, 121, 140, 124, 144, 124);
        plaque(139, 127, "[#8abcd1]飞行试验   浮光 → 掠影 → 天衡[]\n左侧重构厂上方的物品源选硅。\n浮光在数增级改为掠影，再进倍乘级改为天衡。\n西南船厂需要的正是这种天衡。");
    }

    static void dock() {
        put(120, 119, "dp-unlimited-assembler", 3);
        power(114, 120, 120, 119);
        for (int x : new int[]{114, 127}) {
            put(x, 116, "surge-wall");
            put(x, 117, "titanium-wall");
            put(x, 123, "titanium-wall");
            put(x, 124, "surge-wall");
        }
        plaque(114, 122, "[#8abcd1]未央单位组装厂   潮界[]\n装配需要 24 架天衡、1 艘海神、浓缩钍、石墨与多诺莉安。\n舰载天衡无法替代普通天衡。这里保留向南的下水区。");
        put(128, 120, "switch").enabled = false;
        processor(128, 119, "scripts/tutorial-harbor-wp.mlog");
        plaque(129, 121, "[#8abcd1]潮痕   试航[]\n按左下开关，在装配区正南的深水航道 (120,89) 放下一艘潮痕。\n按住 Ctrl 点击舰体或在移动端双击接管，沿航道向南出海。\n全队共用一艘，舰体损失后可再申请。");
    }

    static int ships() {
        return Groups.unit.count(u -> u.team == Team.sharded && u.type == content.unit("dp-wake"));
    }

    static void label(int offset, String expected) {
        var marker = (TextMarker)state.markers.get(12300000 + offset);
        check(marker != null && marker.text.contains(expected), "B/E label " + offset + " missing " + expected
            + " actual " + (marker == null ? "absent" : marker.text));
    }

    static void verify() {
        var controller = (LogicBuild)world.build(303, 118);
        var cell = world.build(304, 118);
        check(cell.block == Blocks.worldCell && cell.team == Team.sharded && cell.team == controller.team
            && controller.links.size == 1 && controller.links.first().x == 304 && controller.links.first().y == 118,
            "logistics cell must be private");
        var anchor = world.build(298, 131).items;
        var vault = world.build(317, 131).items;
        var unloader = (UnloaderBuild)world.build(319, 131);
        var op = content.item("dp-entangle-operator");
        var core = Team.sharded.core().items;
        var button = world.build(128, 120);
        check(core.get(op) == 0 && !button.enabled, "unsafe initial stock / trial already active");
        var dock = (UnitAssemblerBuild)world.build(120, 119);
        check(dock.rotation == 3 && dock.block.size == 10 && dock.plan().unit == content.unit("dp-frontier"), "wrong shipyard plan");
        for (int x = 109; x <= 132; x++) {
            for (int y = 0; y <= 114; y++) {
                var t = world.tile(x, y);
                check(t.floor() == Blocks.deepwater && t.block() == Blocks.air, "obstructed dock " + t);
            }
        }
        ticks(650);
        System.out.println("B cold anchor " + anchor + " vault " + vault + " markers " + state.markers.size());
        check(ships() == 0 && anchor.total() == 0 && vault.get(op) >= 62 && vault.get(op) == vault.total()
            && core.get(op) == 0 && unloader.sortItem == Items.copper, "B cold start");
        var observer = UnitTypes.alpha.create(Team.sharded);
        observer.set(310 * tilesize, 127 * tilesize);
        observer.add();
        logicVars.get("@clientUnit", true).setconst(observer);
        // Stop the generator during the two measured batches to isolate the cost.
        var generator = world.build(315, 131);
        generator.enabled = false;
        anchor.set(Items.copper, 30);
        anchor.set(Items.lead, 31);
        ticks(45);
        label(1, "铜 30");
        int fuel = vault.get(op);
        check(anchor.total() == 61 && vault.get(Items.lead) == 0, "B premature dispatch");
        anchor.add(Items.copper, 1);
        ticks(45);
        check(vault.get(Items.copper) == 31 && anchor.get(Items.lead) == 31, "B selected cargo");
        unloader.sortItem = null;
        ticks(45);
        check(vault.get(Items.lead) == 31 && anchor.total() == 0, "B mirror");
        label(2, "铅 31");
        check(vault.get(op) == fuel - 62, "B operator cost");
        generator.enabled = true;
        ((ItemSourceBuild)world.build(295, 123)).outputItem = Items.copper;
        ((ItemSourceBuild)world.build(301, 123)).outputItem = Items.lead;

        observer.set(128 * tilesize, 120 * tilesize);
        button.enabled = true;
        ticks(40);
        check(!button.enabled && ships() == 1, "E trial launch");
        var trial = Groups.unit.find(u -> u.team == Team.sharded && u.type == content.unit("dp-wake"));
        check(trial.y + trial.hitSize / 2 < 94 * tilesize, "trial ship blocks the assembler");
        label(0, "潮痕在航");
        check(!state.markers.has(12300001) && !state.markers.has(12300002), "B labels left behind");
        logicVars.get("@clientUnit", true).setconst(null);
        observer.remove();
        button.enabled = true;
        ticks(40);
        check(!button.enabled && ships() == 1, "E duplicate trial");
        check(!state.markers.has(12300000), "E label left behind");
        for (int i = 0; i < bays.length; i++) {
            int x = bays[i];
            var work = (ReconstructorBuild)world.build(x, 135);
            check(work.payload != null && work.payload.unit.type == content.unit(inputs[i]) && work.progress == 0, "E feed " + i);
            ((ItemSourceBuild)world.build(x + 2, 135)).outputItem = Items.titanium;
        }
        ((ItemSourceBuild)world.build(140, 126)).outputItem = Items.silicon;
        ticks(1000);
        check(vault.get(Items.lead) > 31 && vault.get(Items.copper) > 31 && core.get(op) == 0, "B belts");
        for (int i = 0; i < bays.length; i++) {
            var p = world.build(bays[i], 133).getPayload();
            check(p instanceof UnitPayload sample && sample.unit.type == content.unit("dp-" + outputs[i]), "E sample " + i);
        }
        ticks(3250);
        var air = world.build(148, 124).getPayload();
        check(air instanceof UnitPayload sample && sample.unit.type == content.unit("dp-equinox"), "E upgrade line");
        check(ships() == 1, "E naval sample leaked");
        var pilot = mindustry.gen.Player.create();
        pilot.team(Team.sharded);
        pilot.unit(UnitTypes.alpha.spawn(Team.sharded, trial.x, trial.y));
        pilot.set(pilot.unit());
        pilot.add();
        mindustry.input.InputHandler.unitControl(pilot, trial);
        check(pilot.unit() == trial && trial.playerControllable(), "E trial takeover");
        trial.rotation = 270;
        int voyage = 0;
        while (trial.y > 5 * tilesize && voyage++ < 1800) {
            trial.vel.set(0, -trial.speed());
            trial.move(0, trial.vel.y);
            pilot.set(trial);
            trial.snapInterpolation();
            ticks(1);
        }
        check(pilot.unit() == trial && trial.y <= 5 * tilesize && trial.isAdded(), "E south channel obstructed");
        System.out.println("E trial controlled down to y=" + trial.y / tilesize + " over " + voyage + " simulated ticks");
        System.out.println("B mirror " + vault + " E six upgrade bays, flight and trial launch checked");
    }
}

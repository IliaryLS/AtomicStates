import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.game.MapObjectives.TextMarker;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.logic.LAccess;
import mindustry.world.blocks.defense.BaseShield.BaseShieldBuild;
import mindustry.world.blocks.distribution.Sorter.SorterBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild;
import mindustry.world.blocks.units.UnitCargoLoader.UnitTransportSourceBuild;

import static mindustry.Vars.*;

/** A and C share a small gauge controller. Each test has its own supply. */
class HeatMaterials extends District {
    static final String steam = "dp-steam-water";

    // The first sorter rejects a wrong choice at the tap, before it can jam a belt.
    static void feed(int x, int y, String item) {
        put(x, y, "item-source");
        ((SorterBuild)put(x + 1, y, "sorter")).sortItem = content.item(item);
        put(x + 2, y, "titanium-conveyor");
    }

    static void concentrator(int y) {
        feed(108, y, "thorium");
        put(112, y, "dp-emagnetic-concentrator");
        power(110, y + 2, 112, y);
        liquid(112, y + 2, "water");
        put(112, y - 2, "titanium-conveyor", 3);
        put(112, y - 4, "container");
        put(109, y + 2, "battery");
        put(108, y + 1, "thorium-wall");
        put(108, y - 1, "thorium-wall");
        put(111, y - 3, "titanium-wall");
        put(114, y - 3, "titanium-wall");
        // The 3x3 producer distributes five units per tile of a contacting face.
        // Turn the outside two lanes into the middle one before comparison.
        for (int i = -1; i <= 1; i++) {
            put(114, y + i, "dp-phonon-transmitter");
            put(115, y + i, "dp-phonon-transmitter", (4 - i) % 4);
        }
    }

    static void heat() {
        // Matched loads. 15 on the straight run above, 5 on each branch below.
        concentrator(189);
        put(116, 189, "dp-heat-exchanger");
        liquid(117, 191, "water");
        put(118, 189, "pulse-conduit");
        put(119, 189, "dp-highpress-tank");
        put(121, 189, "liquid-void");
        for (int x : new int[]{118, 121}) {
            put(x, 190, "titanium-wall");
            put(x, 191, "surge-wall");
        }
        concentrator(179);
        for (int x = 116; x <= 118; x++) put(x, 179, "dp-phonon-transmitter");
        put(119, 179, "dp-phonon-router");
        put(119, 180, "dp-phonon-transmitter", 1);
        put(119, 178, "dp-phonon-transmitter", 3);
        put(120, 179, "dp-phonon-transmitter");
        for (int y : new int[]{176, 181}) {
            put(118, y, "dp-heat-exchanger");
            liquid(117, y, "water");
            put(120, y, "liquid-void");
            put(117, y + 1, "titanium-wall");
        }
        put(121, 179, "dp-heat-exchanger");
        liquid(122, 178, "water");
        put(122, 181, "liquid-void");
        plaque(108, 185, "[#ffb6c1]A1  余热回收[]\n上、下两个空物品源都选钍。等离心机升温，比较上排直送和下排三条支路的读数。");
        plaque(119, 185, "[#ffb578]A2  分流[]\n分流器从西面收热，向北、东、南各送三分之一。试拆一段支路，另外两路的份额会变吗？\n复位时让白箭头朝向热交换器。");

        // An independent supply charges the steam store even if A1 is idle.
        put(131, 188, "dp-emagnetic-concentrator");
        source(129, 188, "thorium");
        power(129, 190, 131, 188);
        liquid(131, 190, "water");
        put(131, 186, "item-void");
        put(133, 188, "dp-infinite-heat-exchanger");
        liquid(134, 190, "water");
        for (int x : new int[]{135, 136, 139, 140}) put(x, 188, "pulse-conduit");
        put(137, 188, "dp-highpress-tank");
        put(141, 188, "dp-infinite-heat-releaser").enabled = false;
        put(141, 189, "liquid-void");
        put(142, 188, "dp-heat-exchanger");
        liquid(143, 190, "water");
        put(143, 187, "liquid-void");
        put(141, 185, "switch").enabled = false;
        put(140, 185, "surge-wall");
        put(142, 185, "surge-wall");
        for (int x : new int[]{136, 139}) {
            put(x, 189, "titanium-wall");
            put(x, 190, "surge-wall");
        }
        plaque(134, 186, "[#8abcd1]A3  存热[]\n无穷换热器把每点热转成每秒 3 单位临界蒸汽。等气罐攒好蒸汽，打开东侧开关，观察释热器前端的热量。关回去，等气罐再充满。");

        // Three reference slots on the southern maintenance bench.
        for (int x : new int[]{130, 134, 138}) {
            put(x, 177, "titanium-wall");
            put(x + 1, 177, "titanium-wall");
            put(x, 178, "surge-wall");
        }
        put(131, 178, "dp-phonon-transmitter", 1);
        put(135, 178, "dp-phonon-router", 1);
        put(139, 178, "dp-phonon-waveguide", 1);
        plaque(135, 175, "[#eac34f]检修架  从西到东[]\n声子传输机汇热并转向。声子分流器把热分成三份。声子波导器吃临界蒸汽，满负荷供热 10。");
        plaque(139, 237, "[#eac34f]北侧堆场[]\n空地留给你们试装。西侧料箱备有万象合金。向南回热能工程，可对照声子传输机的方向。");
        source(134, 237, "dp-myriad-alloy");
        put(135, 237, "container");
    }

    static void materials() {
        feed(342, 207, "sand");
        feed(342, 204, "dp-doralia");
        put(346, 205, "dp-resonance-transmutation-chamber");
        power(347, 209, 346, 205);
        put(346, 209, "battery");
        put(349, 205, "pulse-conduit");
        put(350, 205, "liquid-container");
        put(342, 208, "titanium-wall");
        put(342, 203, "surge-wall");
        plaque(342, 206, "[#eac34f]C1  谐振转化室[]\n上口选沙，下口选多诺晶。每轮用 7 沙和 4 多诺晶制水。东侧水箱满后可接管引水。");
        put(346, 197, "dp-resonance");
        power(348, 196, 346, 197);
        put(349, 196, "battery");
        put(341, 197, "liquid-source");
        put(342, 197, "dp-highpress-tank");
        put(344, 197, "pulse-conduit");
        // Bleed off a mistaken liquid choice so switching back to steam suffices.
        put(345, 197, "liquid-router");
        put(345, 196, "liquid-void");
        put(341, 198, "surge-wall");
        put(344, 198, "titanium-wall");
        plaque(341, 196, "[#8abcd1]C2  共振晶塔[]\n西侧液体源选临界蒸汽。选错后换回即可，南侧排液口会清空管道中的旧液。持续供汽约 15 秒生成共振晶体，靠近它感受共振。");
        for (int y : new int[]{197, 198}) {
            put(349, y, "dp-crystal-thorium-wall");
            put(350, y, "dp-neat-crystal-thorium-wall");
        }

        feed(360, 207, "thorium");
        put(363, 207, "dp-station-radar");
        power(366, 207, 363, 207);
        put(367, 207, "battery");
        for (int x : new int[]{360, 367}) {
            put(x, 208, "dp-lead-wall");
            put(x, 206, "dp-lead-wall");
        }
        plaque(363, 205, "[#ffb6c1]C3  放射雷达站[]\n西侧物品源选钍。雷达站只需留一枚放射性物品。本图未开迷雾，可观察雷达启动。");
        put(359, 197, "dp-plastanium-wall-huge");
        put(364, 197, "dp-ESalloy-wall-Iliary");
        put(364, 195, "item-source");
        for (int y = 196; y <= 198; y++) {
            put(368, y, "dp-lead-wall");
            put(369, y, "dp-crystal-thorium-wall");
            put(370, y, "dp-neat-crystal-thorium-wall");
        }
        plaque(359, 195, "巨型塑钢墙吸收激光和电弧，也会阻断电力节点自动连接。");
        plaque(363, 195, "[#8abcd1]C4  晶体复合墙[]\n南侧物品源选銰（锿），观察屏障。空墙也能挡激光，装料后还能拦截实弹和敌方空军。");
        plaque(369, 195, "从西到东为铅墙、密晶体墙和整齐密晶体墙。铅墙可挡辐射，允许电力节点自动连接。");
    }

    static void build() {
        heat();
        materials();
        processor(143, 185, "scripts/tutorial-heat-materials.mlog");
    }

    static void supply(int x, int y, String item) {
        ((ItemSourceBuild)world.build(x, y)).outputItem = content.item(item);
    }

    static void heatAt(int x, int y, int heat) {
        double measured = world.build(x, y).sense(LAccess.heat);
        check(Math.abs(measured - heat) < 0.01, "Heat at " + x + "," + y + " was " + measured);
    }

    static void gauge(int offset, String expected) {
        var label = (TextMarker)state.markers.get(12200000 + offset);
        check(label != null && label.text.contains(expected), "Gauge " + offset + " expected " + expected
            + " got " + (label == null ? "missing" : label.text));
    }

    static void sample(Unit observer) {
        // Headless play clears @clientUnit, so exercise just this controller
        // with a local observer for two polling intervals.
        var client = logicVars.get("@clientUnit", true);
        if (observer != null) observer.add();
        client.setconst(observer);
        for (int i = 0; i < 30; i++) world.build(143, 185).updateTile();
        client.setconst(null);
        if (observer != null) observer.remove();
    }

    static void verify() {
        // No operating inputs should be needed elsewhere on the island.
        var observer = UnitTypes.alpha.create(Team.sharded);
        observer.set(126 * 8, 184 * 8);
        supply(108, 189, "copper");
        var intake = (LiquidSourceBuild)world.build(341, 197);
        intake.source = Liquids.water;
        ticks(48);
        heatAt(116, 189, 0);
        sample(observer);
        gauge(0, "钍");
        check(world.build(112, 189).items.total() == 0, "A1 sorter let copper through");
        supply(108, 189, "thorium");
        supply(108, 179, "thorium");
        supply(342, 207, "sand");
        supply(342, 204, "dp-doralia");
        supply(360, 207, "thorium");
        supply(364, 195, "dp-einsteinium");
        check(world.build(342, 197).liquids.get(Liquids.water) > 0, "C2 wrong-fluid test did not fill");
        intake.source = content.liquid(steam);
        ticks(1200);
        heatAt(116, 189, 15);
        heatAt(119, 179, 15);
        heatAt(118, 181, 5);
        heatAt(121, 179, 5);
        heatAt(118, 176, 5);
        sample(observer);
        gauge(0, "15");
        gauge(1, "5");
        gauge(2, "存汽");
        gauge(3, "开关");
        heatAt(133, 188, 10);
        heatAt(142, 188, 0);
        var store = world.build(137, 188).liquids;
        float stored = store.get(content.liquid(steam));
        check(stored > 0, "A3 tank not charging");
        world.build(141, 185).enabled = true;
        ticks(24);
        check(world.build(142, 188).sense(LAccess.heat) > 0, "A3 release switch");
        check(store.get(content.liquid(steam)) < stored, "A3 tank not discharging");
        world.build(141, 185).enabled = false;
        observer.set(356 * 8, 203 * 8);
        ticks(48);
        heatAt(142, 188, 0);
        check(world.build(350, 205).liquids.get(Liquids.water) >= 699, "C1 water supply");
        var crystal = ((UnitTransportSourceBuild)world.build(346, 197)).unit;
        var pipe = world.build(344, 197).liquids;
        check(pipe.get(Liquids.water) < 0.2f && pipe.get(content.liquid(steam)) > 0, "C2 wrong-fluid recovery");
        check(crystal != null && crystal.type.name.equals("dp-resonance-crystal"), "C2 resonance crystal");
        check(world.build(363, 207).efficiency > 0, "C3 radar inactive");
        check(((BaseShieldBuild)world.build(364, 197)).radius() > 0, "C4 shield inactive");
        sample(observer);
        gauge(0, "700");
        gauge(1, "共振晶体");
        gauge(2, "扫描");
        gauge(3, "已装料");
        sample(null);
        for (int i = 0; i < 4; i++) check(!state.markers.has(12200000 + i), "A/C stale gauge " + i);
        System.out.println("A direct 15, branches 5/5/5, stored " + stored + ", release and reset OK"
            + " | C water, crystal, radar, shield and local gauges OK");
    }
}

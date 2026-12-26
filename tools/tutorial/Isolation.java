import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/** F. Two independent sample chambers. The ecology controller excludes the four sample positions. */
public class Isolation extends District {
    static final int WEST = 378, EAST = 414;
    static final String SCRIPT = "scripts/tutorial-isolation-wp.mlog";

    static void build() {
        plaque(395, 132, "[#8abcd1]F   隔离岛  /  观察廊[]\n西舱看同化，东舱看凋零。两舱能同时运行。\n各自入舱，按下开关才会生成晶种。再按一次可随时中止。");
        chamber(WEST, true);
        chamber(EAST, false);
    }

    static void chamber(int cx, boolean west) {
        String color = west ? "[#83d981]" : "[#ffb6c1]";
        String name = west ? "西舱   同化" : "东舱   凋零";
        put(cx, 115, "switch").enabled = false;
        plaque(cx + 1, 115, color + name + "[]\n按左侧开关。两枚多诺晶种各有 100 点生命，只有右侧接受处理。\n读数会保留到第 10 秒。再次按下立即复位。");
        plaque(cx, 101, west ?
            "[#83d981]值班记录  /  第一次误判[]\n右边的读数只少了一点。有人以为可以放行。\n同化会一直留在单位上，三分钟后致命。看见绿色晶斑，尽快找共振晶塔。" :
            "[#ffb6c1]值班记录  /  铅墙之后[]\n我们只让右边的晶种短暂凋零。留意生命降得有多快。\n强辐射会使单位减速并持续受损。处理辐射源时，先用铅墙隔开。");

        // Keep the north entrance and the central observation aisle clear.
        for (int sign : new int[]{-1, 1}) {
            int x = cx + 5 * sign;
            String trim = sign < 0 ? "titanium-wall" : west ? "plastanium-wall" : "thorium-wall";
            String liner = west ? "titanium-wall" : "dp-lead-wall";
            for (int edge : new int[]{-1, 1}) {
                for (int d = -1; d <= 1; d++) {
                    put(x + d, 108 + 4 * edge, d == 0 ? trim : liner);
                    put(x + 4 * edge, 108 + d, d == 0 ? trim : liner);
                }
                for (int side : new int[]{-1, 1}) {
                    put(x + 2 * side, 108 + 3 * edge, trim);
                    put(x + 3 * side, 108 + 2 * edge, liner);
                }
            }
            put(x, 108, "liquid-tank");
            put(x - 1, 115, "liquid-container");
            put(x + 1, 115, trim);
            put(x + 1, 116, liner);
            put(cx + 2 * sign, 101, liner);
            put(cx + 3 * sign, 101, trim);
            put(cx + 4 * sign, 100, liner);
            put(cx + 5 * sign, 100, "battery");
            put(cx + 6 * sign, 100, "solar-panel");
        }
        processor(cx + 9, 100, SCRIPT, cx, 115);
    }

    static LogicBuild controller(int cx) {
        return (LogicBuild)world.build(cx + 9, 100);
    }

    static double read(int cx, String name) {
        return controller(cx).executor.optionalVar(name).num();
    }

    static Unit sample(int cx, String name) {
        return (Unit)controller(cx).executor.optionalVar(name).obj();
    }

    static void verify() {
        var left = world.build(WEST, 115);
        var right = world.build(EAST, 115);
        var assimilation = content.statusEffect("dp-assimtherizing");
        var wither = content.statusEffect("dp-wither");
        var visitor = UnitTypes.alpha.spawn(Team.sharded, (WEST + 5) * tilesize, 108 * tilesize);
        float baseline = visitor.health;
        ticks(12);
        check(!left.enabled && !right.enabled && read(WEST,"phase") == 0 && read(EAST,"phase") == 0, "passive entry");
        var decoy = content.unit("dp-doralia-seed").spawn(Team.sharded, (WEST + 5) * tilesize, 108 * tilesize);
        left.enabled = right.enabled = true;
        ticks(7);
        var blank = sample(WEST, "blank");
        var probe = sample(WEST, "probe");
        var other = sample(EAST, "probe");
        check(blank != null && probe != null && other != null, "paired samples");
        check(!blank.hasEffect(assimilation) && probe.hasEffect(assimilation) && other.hasEffect(wither), "isolated status application");
        left.enabled = false;
        ticks(8);
        check(!blank.isAdded() && !probe.isAdded() && read(WEST, "phase") == 0, "early stop");
        check(decoy.isAdded() && decoy.health == 100 && !decoy.hasEffect(assimilation), "unrelated seed");
        decoy.remove();
        check(other.isAdded() && other.health < 100 && right.enabled, "east unaffected");
        left.enabled = true;
        ticks(80);
        for (int cx : new int[]{WEST, EAST}) {
            double base = read(cx, "baseHp"), result = read(cx, "testHp");
            System.out.println("F " + cx + " control=" + base + " treated=" + result);
            check(base == 100 && result < base && result > 0 && read(cx, "phase") == 2, "measurement");
            check(sample(cx, "blank") == null && sample(cx, "probe") == null, "release");
        }
        check(read(EAST, "testHp") < read(WEST, "testHp"), "distinct results");
        check(visitor.health == baseline && !visitor.hasEffect(assimilation) && !visitor.hasEffect(wither), "visitor safety");
        visitor.remove();
        ticks(560);
        check(!left.enabled && !right.enabled && read(WEST, "phase") == 0 && read(EAST, "phase") == 0, "timeout");
    }
}

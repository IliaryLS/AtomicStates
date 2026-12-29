import arc.files.Fi;
import mindustry.ctype.UnlockableContent;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.logic.LExecutor;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import java.util.*;
import static mindustry.Vars.*;

/** Generate per-room repair tables from the authored map, never from a live game. */
class Maintenance extends District {
    record Station(int x, int y, String title) {}
    static final Station[] stations = {
        new Station(256,178,"01  旧热力站"), new Station(201,195,"03A  辐照台"),
        new Station(304,195,"03B  嬗变室"), new Station(200,238,"05  地幔井"),
        new Station(258,242,"06  淬相车间"), new Station(127,172,"A  热能工程"),
        new Station(310,119,"B  纠缠物流"), new Station(355,195,"C  材料防御"),
        new Station(358,270,"D  试射岬"), new Station(135,118,"E  机库船坞"),
        new Station(378,98,"F1  同化舱"), new Station(414,98,"F2  凋零舱")
    };
    // Runtime setblock does not recreate power-node links. Adjacent power survives
    // rebuilding either end of a link. Keep existing connections and MCV clearances.
    static final int[][] feeds = {
        {115,120},{141,122},{110,180},{129,189},{110,190},{348,197},{292,201},
        {365,207},{347,208},{239,242},{188,244},{346,278},{250,175}
    };
    static final Map<String,String> samples = Map.of(
        "191,204","dp-doralia", "306,204","dp-einsteinium", "306,196","titanium",
        "240,252","dp-myriad-alloy", "249,168","dp-crystal-thorium",
        "112,175","dp-crystal-thorium", "112,185","dp-crystal-thorium"
    );
    static int room(int x, int y) {
        if (x < 166) return y < 157 ? 9 : 5;
        if (x >= 366 && y < 155) return x >= 402 ? 11 : 10;
        if (x >= 327 && y >= 260) return 8;
        if (x >= 330 && y >= 180) return 7;
        if (x >= 280) return y >= 180 ? 2 : 6;
        if (y >= 230) return x < 218 ? 3 : 4;
        return x < 217 ? 1 : 0;
    }

    static int mode(Building b) {
        String name = b.block.name;
        if (b.block.privileged || name.startsWith("core-")) return -1;
        if (b instanceof MessageBuild) return 5;
        if (samples.containsKey(b.tileX() + "," + b.tileY())) return 7;
        return switch (name) {
            case "item-source", "liquid-source", "payload-source", "sorter", "unloader" -> 4;
            case "switch" -> 3;
            case "titanium-conveyor","armored-conveyor","pulse-conduit","payload-conveyor" ->
                b.tileY() >= 161 && b.tileY() <= 163 || b.tileY() <= 100 ? 0 : 2;
            case "dp-atomic-transmutator","dp-radioactive-bore","dp-phase-quench-smelter",
                "dp-mantle-drill","dp-doralian-melter","dp-emagnetic-concentrator",
                "dp-resonance-transmutation-chamber","dp-resonance","dp-station-radar",
                "dp-ESalloy-wall-Iliary","dp-heat-exchanger","dp-infinite-heat-exchanger",
                "dp-infinite-heat-releaser","dp-phonon-router","dp-phonon-waveguide",
                "dp-phonon-transmitter","dp-entangle-anchor","dp-entangle-vault",
                "dp-operator-synthesizer","dp-canticle","dp-spcific-reconstructor",
                "additive-reconstructor","multiplicative-reconstructor",
                "liquid-container","dp-highpress-tank","liquid-router","overflow-gate" -> 1;
            default -> 0;
        };
    }

    // Decimal fields X|YYY|SS|R|M. One record per center, even for multi-blocks.
    static void emit(StringBuilder table, int x, int y, String id, int rot, int mode, String arg) {
        int size = content.block(id).size;
        long spec = x*10000000L + y*10000 + size*100 + rot*10 + mode;
        table.append("set spec ").append(spec);
        if (id.equals("dp-entangle-anchor") || id.equals("dp-entangle-vault")) {
            // A merged port reports the shared capacity. Change mode 1 (reset) to 0 (protect).
            check(mode == 1, "unexpected cargo mode");
            table.append("\ngetblock building port ").append(x).append(" ").append(y)
                .append("\nsensor capacity port @itemCapacity\nop greaterThan shared capacity ")
                .append(content.block(id).itemCapacity).append("\nop sub spec spec shared");
        }
        table.append("\nset expected @").append(id)
            .append("\nset param ").append(arg).append("\nop add resume @counter 1\njump inspect always 0 0\n");
    }

    static String param(Building b, int mode) {
        if (mode == 4 && b.config() instanceof UnlockableContent c) return "@" + c.name;
        if (mode == 5) {
            String msg = ((MessageBuild)b).message.toString();
            check(!msg.contains("\""), "unescaped quote at " + b);
            return "\"" + msg.replace("\r","").replace("\n","\\n") + "\"";
        }
        if (mode == 7) return "@" + samples.get(b.tileX() + "," + b.tileY());
        return "null";
    }

    static void pad(Station s) {
        int x=s.x, y=s.y;
        put(x-2,y,"switch").enabled=false;
        put(x-1,y,"world-cell");
        processor(x,y,"scripts/tutorial-reset-wp.mlog",x-1,y);
        var w=(LogicBuild)put(x+1,y,"world-processor");
        w.links.add(new LogicLink(x-1,y,"cell1",true));
        put(x+2,y,"switch").enabled=false;
        plaque(x+3,y,instructions(s));
    }

    static String instructions(Station s) {
        String gaps = switch (s.title.charAt(0)) {
            case '0' -> "会拆掉补在缺口的零件。";
            case 'B' -> "清掉收发端的铜、铅和算子，混装其他货物的仓除外。";
            default -> "";
        };
        return "[#8abcd1]复位  /  "+s.title+"[]\n先开左边，8 秒内开右边。倒计时 5 秒内关任意一个就能取消。\n"
            +"清空本区实验物料，保留核心库存。"+gaps+"\n[accent]拆除不退料。[]";
    }

    static String install(Fi out) {
        for (var feed : feeds) put(feed[0], feed[1], "power-source");
        for (var station : stations) pad(station);
        return rebuild(out);
    }

    static StringBuilder[] collectTables(StringJoiner guard) {
        var tables = new StringBuilder[stations.length];
        Arrays.setAll(tables, i -> new StringBuilder());
        var list = new ArrayList<Building>();
        for (var t : world.tiles) {
            if (t.build == null || t.build.tile != t || t.team()!=Team.sharded) continue;
            var b = t.build;
            int m = mode(b);
            if (m < 0) continue;
            if (m != 2) guard.add(t.x+","+t.y+","+b.block.name);
            list.add(b);
        }
        // Stop feeds before resetting consumers. Never include shared cores or the MCV.
        list.sort(Comparator.comparingInt(b -> switch (mode(b)) {
            case 3,4 -> 0;
            case 2 -> 1;
            case 1 -> 2;
            default -> 3;
        }));
        for (var b : list) {
            int x=b.tileX(), y=b.tileY(), m=mode(b);
            emit(tables[room(x,y)], x,y,b.block.name,b.rotation,m,param(b,m));
        }
        emit(tables[0],245,173,"dp-heat-exchanger",0,6,"null");
        emit(tables[0],248,176,"dp-phonon-transmitter",1,6,"null");
        emit(tables[1],195,201,"surge-wall",0,6,"null");
        emit(tables[3],190,241,"pulse-conduit",1,6,"null");
        return tables;
    }

    static String rebuild(Fi out) {
        var guard = new StringJoiner("\n");
        var tables = collectTables(guard);
        String protection = guard.toString();
        out.child("protected.csv").writeString(protection);
        String template = new Fi("scripts/tutorial-maintenance.mlog").readString("UTF-8").replace("\r","");
        for (int i=0; i<stations.length; i++) {
            Station s=stations[i];
            var w=(LogicBuild)world.build(s.x+1,s.y);
            String code = template.replace("# GENERATED_TABLE", tables[i].toString());
            out.child("worker-"+i+".mlog").writeString(code);
            w.updateCode(code,false,null);
            check(w.executor.initialized() && w.executor.instructions.length < 1000, "length at " + s);
            int count=0;
            for (var ins : w.executor.instructions) check(!(ins instanceof LExecutor.NoopI), "nop " + s + " at " + count++);
            System.out.println("maintenance " + s.title + " "+count);
        }
        return protection;
    }
}

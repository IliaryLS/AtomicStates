import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/** East is the only scripted azimuth. The painted target never creates a second team. */
class Range extends District {
    static void build() {
        put(350, 276, "dp-canticle");
        power(345, 278, 350, 276);
        source(338, 276, "dp-einsteinium");
        for (int x = 339; x <= 346; x++) put(x, 276, "titanium-conveyor");
        liquid(338, 274, "dp-liquid-doralian");
        for (int x = 339; x <= 346; x++) put(x, 274, "pulse-conduit");
        put(344, 273, "switch").enabled = false;
        processor(344, 272, "scripts/tutorial-range-wp.mlog", 344, 273, 350, 276);
        plaque(345, 273, "[#83dbca]D　/　东靶 52 格[]\n开左侧开关，神曲向东试射一轮锿弹。预热期间再按可以取消。看上排的銰（锿）和下排的多诺莉安，两路缺一不可。\n靶盘用于对准方向，计数器只记弹仓实际消耗的轮数。");
        plaque(341, 279, "[#8abcd1]值班员的铅笔字[]\n海风大。照准东边那圈红漆，别拿海面上的白沫当靶心。\n锿弹先有一道亮线，再看两侧追出去的星光。");
        // Recessed supply manifold and two staggered recoil shoulders.
        for (int y : new int[]{273, 275, 277}) {
            put(337, y, "titanium-wall");
            put(338, y, y == 275 ? "phase-wall" : "thorium-wall");
            put(339, y, "titanium-wall");
        }
        for (int s : new int[]{-1, 1}) {
            int edge = s > 0 ? 280 : 273;
            for (int x = 348; x <= 352; x++) put(x, edge + s, x == 350 ? "phase-wall" : "titanium-wall");
            put(346, edge, "thorium-wall");
            put(355, edge, "thorium-wall");
            put(356, edge, "titanium-wall");
            put(355, 276 + s*2, "surge-wall");
            for (int x : new int[]{359, 365}) {
                put(x, 276 + s*3, "titanium-wall");
                put(x+1, 276 + s*3, "phase-wall");
            }
            for (int y = 0; y < 3; y++) {
                put(401 + y, 276 + s*6, y == 1 ? "surge-wall" : "titanium-wall");
            }
        }
        plaque(360, 271, "[#83dbca]观测席[]\n东面的八边形是标定靶。缩小视野，能同时看到炮口、靶心和后续弹道。");
    }

    static void verify() {
        var turret = (ItemTurretBuild)world.build(350, 276);
        var start = world.build(344, 273);
        var brain = (LogicBuild)world.build(344, 272);
        check(turret != null && turret.block == content.block("dp-canticle") && turret.block.size == 8, "missing 8x8 mount");
        for (int x = 347; x <= 354; x++) {
            for (int y = 273; y <= 280; y++) check(world.build(x, y) == turret, "incomplete mount at " + x + "," + y);
        }
        check(brain.links.size == 2 && turret.team == Team.sharded && !start.enabled, "cold range");
        for (int x=355; x<=423; x++) check(world.tile(x,276).block()==Blocks.air, "blocked east lane " + x);
        ticks(550);
        System.out.println("Ready " + turret.totalAmmo + " charge " + turret.power.status + " liquid " + turret.liquids.currentAmount());
        check(turret.totalAmmo == 12 && turret.power.status > .95f && turret.liquids.currentAmount() > 0, "missing supply");
        check(brain.executor.optionalVar("shots").num()==0, "started on entry");
        start.enabled = true;
        ticks(5);
        start.enabled = false;
        ticks(90);
        check(turret.totalAmmo == 12 && brain.executor.optionalVar("shots").num()==0, "failed abort");
        for (int cycle=1;cycle<=2;cycle++) {
            start.enabled = true;
            int minimum = 12, beams = 0;
            for(int t=0; t<720; t++) {
                ticks(1);
                minimum=Math.min(minimum, turret.totalAmmo);
                var beam=Groups.bullet.find(b->b.owner==turret && b.type instanceof mindustry.entities.bullet.LaserBulletType);
                if(beam!=null) {
                    beams++;
                    check(arc.math.Angles.angleDist(beam.rotation(), turret.angleTo(402 * tilesize, 276 * tilesize))<.4f, "wrong azimuth " + beam.rotation());
                }
            }
            double count = brain.executor.optionalVar("shots").num();
            System.out.println("Trial " + cycle + " min ammo=" + minimum + " beam ticks=" + beams + " counter=" + count);
            check(beams>0 && minimum<=7 && count==cycle && !start.enabled, "one shot and automatic stop");
        }
    }
}

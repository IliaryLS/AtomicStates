import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Groups;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import static mindustry.Vars.*;

/** Exercise a site export from a cold map and again from a mid-game save. */
final class SiteMap extends FirstStrikeCheck {
    static boolean installed(){
        return world.build(374,2) instanceof LogicBuild wp && wp.code.contains("setblock block @dp-peregrine");
    }

    static void checkOpening()throws Exception{
        check(installed() && proc(374,2).links.isEmpty(),"Missing polar bootstrap");
        check("0".equals(state.rules.tags.get("@pvpProtect")),"Server protection tag");
        var crystal=it("dp-crystal-thorium");
        for(int id:Globe.TEAMS)
            check(Team.get(id).items().get(crystal)==65,"Opening stock for "+id+": "+Team.get(id).items().get(crystal));
        for(var tile:world.tiles){
            check(!tile.floor().name.startsWith("dp-") && !tile.overlay().name.startsWith("dp-") &&
                !tile.block().name.startsWith("dp-"),"Static DP tile "+tile);
        }
        check(Groups.build.count(b->b.block==Blocks.unloader && b.config()==crystal)==8,"Unloader filters");
        check(world.build(308,68).config()==crystal,"Training item source");
        step(1);
        check(Groups.build.count(g->g.block==b("dp-peregrine"))==23,"Launchers on first tick");
        for(int id:Globe.TEAMS)ReserveChecks.checkOpening(id,id);
        var poorOre=b("dp-ore-doralia-poor");
        var crystalOre=b("ore-crystal-thorium");
        int poor=0,rich=0;
        for(var t:world.tiles){
            if(t.overlay()==poorOre)poor++;
            if(t.overlay()==crystalOre)rich++;
        }
        check(poor==150 && rich==315,"Ore counts "+poor+"/"+rich);
        verifyPrograms(false);
        world.tile(311,68).setAir();
        world.tile(402,179).setOverlay(Blocks.air);
        step(2);
        ScenarioChecks.roundTrip();
        step(3);
        check(world.build(311,68)==null && world.tile(402,179).overlay()==Blocks.air,"Bootstrap replayed on reload");
    }
}

import arc.files.Fi;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.logic.LExecutor;
import mindustry.world.Build;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MessageBlock.MessageBuild;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;
import static mindustry.Vars.*;

/** Run against the shipped map with DistrictCheck. All changes here are in memory. */
class MaintenanceCheck extends District {
    static final Team team=Team.sharded;

    static void remove(Unit pilot, int x, int y) {
        check(Build.validBreak(team,x,y),"not breakable "+x+","+y);
        Build.beginBreak(pilot,team,x,y);
        if(world.build(x,y) instanceof ConstructBuild frame) frame.deconstruct(pilot,team.core(),1);
        check(world.build(x,y)==null,"unfinished break "+x+","+y);
    }

    static void request(int n, boolean yes) {
        var station=Maintenance.stations[n];
        world.build(station.x()+(yes ? 2 : -2),station.y()).enabled=true;
    }

    static double worker(int n, String variable) {
        var s=Maintenance.stations[n];
        var p=(LogicBuild)world.build(s.x()+1,s.y());
        return p.executor.optionalVar(variable).num();
    }

    static void verify() {
        ticks(40);
        check(state.rules.deconstructRefundMultiplier==0 && state.map.rules().deconstructRefundMultiplier==0,
            "nonzero deconstruction refund");
        var fixed=state.rules.tags.get("asProtected");
        check("1".equals(state.rules.tags.get("asMaintenance")) && fixed.contains("350,276,dp-canticle"),
            "guard manifest");
        var template = new Fi("scripts/tutorial-maintenance.mlog").readString("UTF-8").replace("\r","").split("# GENERATED_TABLE");
        for (var s:Maintenance.stations) {
            var wp=(LogicBuild)world.build(s.x()+1,s.y());
            check(wp.optionalLink("cell1")==world.build(s.x()-1,s.y()), "worker cell " + s.title());
            var src=wp.code.replace("\r","").strip();
            check(src.startsWith(template[0].strip()) && src.endsWith(template[1].strip()), "worker template " + s.title());
            check(wp.executor.initialized() && wp.executor.instructions.length<1000, "program size " + s.title());
            for (var op:wp.executor.instructions) check(!(op instanceof LExecutor.NoopI),"invalid op " + s.title());
        }
        var pilot=UnitTypes.alpha.spawn(team, 138*tilesize, 263*tilesize);
        var bag=team.core().items;
        bag.set(Items.copper,100);
        put(138,263,"copper-wall");
        remove(pilot,138,263);
        check(bag.get(Items.copper)==100,"copper-wall refunded");
        put(138,263,"copper-wall");
        put(324,115,"titanium-wall");
        var text=((MessageBuild)world.build(195,237)).message.toString();
        ticks(160);
        remove(pilot,294,201);
        remove(pilot,291,201);
        remove(pilot,245,161);
        remove(pilot,186,201);
        remove(pilot,119,139);
        remove(pilot,319,131);
        remove(pilot,195,237);
        remove(pilot,344,273);
        remove(pilot,256+2,178);
        remove(pilot,350,276);
        put(352,278,"copper-wall"); // off-center obstruction in a 5x5 footprint
        remove(pilot,190,242);
        remove(pilot,131,188);
        ticks(355);
        check(world.build(294,201).power.status > .9f && world.build(291,201)!=null,"power after loss");
        check(world.build(245,161).config()==Items.graphite,"item source");
        check(world.build(186,201).config()==content.liquid("dp-steam-water"),"liquid source");
        check(world.build(119,139).config()==UnitTypes.flare,"payload source");
        check(world.build(319,131).config()==Items.copper,"unloader");
        check(((MessageBuild)world.build(195,237)).message.toString().equals(text),"message text");
        check(!world.build(344,273).enabled && !world.build(258,178).enabled,"switch default");
        check(world.build(350,276)==null && world.tile(352,278).block()==Blocks.copperWall,"overwrote foreign tile");
        check(world.build(190,242)==null,"manual pipe auto-repaired");
        System.out.println("PASS zero refund, repair, switches, message, feeds, power, occupied corner");
        world.tile(352,278).remove();
        put(195,201,"surge-wall");
        put(190,241,"pulse-conduit",1);
        put(245,173,"dp-heat-exchanger");
        put(248,176,"dp-phonon-transmitter",1);
        ((ItemSourceBuild)world.build(293,196)).outputItem=content.item("dp-crystal-thorium");
        ((ItemSourceBuild)world.build(248,170)).outputItem=Items.thorium;
        world.build(306,204).items.set(Items.copper,37);
        world.build(191,204).items.set(content.item("dp-doralia"),5);
        request(1,false);
        ticks(30);
        request(1,true);
        ticks(560);
        check(world.build(195,201)==null && world.build(191,204).items.total()==0,"west lesson did not reset");
        check(world.build(245,173)!=null && world.build(190,241)!=null && world.build(293,196).config()!=null,
            "reset leaked across rooms");
        check(world.build(350,276).power.status > .9f,"turret not restored after clearance");
        world.build(298,131).items.set(Items.silicon,7);
        world.build(298,131).items.set(Items.lead,3);
        world.build(317,131).items.set(Items.graphite,5);
        for(int i=0;i<Maintenance.stations.length;i++)request(i,false);
        ticks(35);
        for(int i=0;i<Maintenance.stations.length;i++)request(i,true);
        ticks(650);
        for(int i=0;i<Maintenance.stations.length;i++){
            check(worker(i,"req")== (i==1?2:1),"request not processed "+i);
            var s=Maintenance.stations[i];
            var console=new ResetCheck.Console((LogicBuild)world.build(s.x(),s.y()));
            check(console.cell(1)== (i==2 || i==6 ? 3 : 2),"unexpected occupied state "+i+" "+console.cell(1));
        }
        check(world.build(306,204).items.get(Items.copper)==37,"foreign cargo erased");
        check(world.build(298,131).items.get(Items.silicon)==7 && world.build(298,131).items.get(Items.lead)==3
            && world.build(317,131).items.get(Items.graphite)==5,"B mixed cargo erased");
        world.build(298,131).items.remove(Items.silicon,7);
        world.build(317,131).items.remove(Items.graphite,5);
        world.build(317,131).items.set(Items.copper,16);
        request(6,false);
        ticks(35);
        request(6,true);
        ticks(560);
        check(world.build(298,131).items.total()==0 && !world.build(317,131).items.has(Items.copper),
            "B demo cargo not reset");
        check(world.build(245,173)==null && world.build(248,176)==null && world.build(190,241)==null,"missing lesson gap");
        check(world.build(190,242)!=null && world.build(190,242).rotation==1,"pipe not reset");
        check(world.build(248,170).config()==null && world.build(293,196).config()==null,"source not cleared");
        check(world.tile(138,263).block()==Blocks.copperWall && world.tile(324,115).block()==Blocks.titaniumWall,"free zone");
        check(bag.get(Items.copper)==100 && team.cores().size==2,"core state changed");
        System.out.println("PASS per-room reset, all 12 requests, supply defaults, teaching gaps, cargo, core and free yard");
    }
}

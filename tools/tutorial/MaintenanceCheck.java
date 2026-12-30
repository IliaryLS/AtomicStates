import arc.files.Fi;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.gen.Unit;
import mindustry.logic.LExecutor;
import mindustry.type.Item;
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

    static void outlet(int x, int y, Item item) {
        var b=world.build(x,y);
        check(b!=null && b.block==Blocks.unloader && b.config()==item, "outlet "+x+","+y+" "+item);
    }

    static void fixedFeeds() {
        Item[][] dock={{Items.graphite,Items.metaglass,Items.copper},{Items.titanium,Items.surgeAlloy,Items.lead}};
        for (int side=0; side<2; side++) {
            var box=world.build(243+side*10,162);
            check(box!=null && box.block==Blocks.vault, "dock vault "+side);
            for (int i=0; i<3; i++) {
                outlet(245+side*6,161+i,dock[side][i]);
                check(box.items.has(dock[side][i]), "dock stock "+dock[side][i]);
            }
        }
        for (var store:ElectiveSupply.stores) {
            var box=world.build(store.x(),store.y());
            check(box!=null && box.block==content.block(store.block()), "elective supply "+store);
            for (var good:store.goods()) check(box.items.has(content.item(good)), "elective stock "+good);
        }
        outlet(129,188,Items.thorium);
        outlet(315,136,Items.phaseFabric);
        outlet(337,276,content.item("dp-einsteinium"));
        outlet(140,122,Items.graphite);
        outlet(143,127,Items.metaglass);
        outlet(144,127,Items.silicon);
        outlet(145,127,Items.titanium);
        check(world.build(134,237)==null && world.tile(338,276).block()==Blocks.titaniumConveyor
            && world.build(338,276).rotation==0, "yard or range feed");
    }

    static void coldStation(int fuel) {
        var box=world.build(245,168);
        check(box!=null && box.block==Blocks.container && box.items.has(Items.thorium), "empty thorium box");
        outlet(247,168,Items.thorium);
        check(!world.build(247,168).enabled, "premature automatic thorium feed");
        for (int y=168; y<=172; y++) {
            var belt=world.build(248,y);
            check(belt!=null && belt.block==Blocks.titaniumConveyor && belt.rotation==1
                && !belt.items.has(Items.thorium), "thorium belt "+y);
        }
        check(world.build(248,174).items.get(Items.thorium)==fuel, "unexpected station fuel");
    }

    static void verify() {
        ticks(40);
        coldStation(0);
        fixedFeeds();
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
        remove(pilot,247,168);
        remove(pilot,315,136);
        remove(pilot,186,201);
        remove(pilot,119,139);
        remove(pilot,319,131);
        remove(pilot,320,129);
        remove(pilot,195,237);
        remove(pilot,344,273);
        remove(pilot,256+2,178);
        remove(pilot,350,276);
        put(354,280,"copper-wall"); // off-center obstruction at the far corner of the 8x8 footprint
        remove(pilot,190,242);
        remove(pilot,131,188);
        ticks(355);
        check(world.build(294,201).power.status > .9f && world.build(291,201)!=null,"power after loss");
        coldStation(0);
        fixedFeeds();
        check(world.build(186,201).config()==content.liquid("dp-steam-water"),"liquid source");
        check(world.build(119,139).config()==UnitTypes.flare,"payload source");
        check(world.build(319,131).config()==Items.copper,"unloader");
        check(((MessageBuild)world.build(320,129)).message.toString().equals(LogisticsDock.orderPlaque),
            "B3 sample instructions missing after repair");
        check(((MessageBuild)world.build(195,237)).message.toString().equals(text),"message text");
        check(!world.build(344,273).enabled && !world.build(258,178).enabled,"switch default");
        check(world.build(350,276)==null && world.tile(354,280).block()==Blocks.copperWall,"overwrote foreign tile");
        check(world.build(190,242)==null,"manual pipe auto-repaired");
        System.out.println("PASS zero refund, repair, switches, message, feeds, power, occupied corner");
        world.tile(354,280).remove();
        put(195,201,"surge-wall");
        put(190,241,"pulse-conduit",1);
        put(245,173,"dp-heat-exchanger");
        put(248,176,"dp-phonon-transmitter",1);
        ((ItemSourceBuild)world.build(293,196)).outputItem=content.item("dp-crystal-thorium");
        world.build(248,174).items.set(Items.thorium,23);
        ticks(60);
        coldStation(23);
        world.build(248,174).items.add(Items.thorium,1);
        world.build(306,204).items.set(Items.copper,37);
        world.build(191,204).items.set(content.item("dp-doralia"),5);
        request(1,false);
        ticks(30);
        request(1,true);
        ticks(560);
        check(world.build(195,201)==null && world.build(191,204).items.total()==0,"west lesson did not reset");
        check(world.build(245,173)!=null && world.build(190,241)!=null && world.build(293,196).config()!=null,
            "reset leaked across rooms");
        check(world.build(247,168).enabled && world.build(248,174).items.get(Items.thorium)>24,
            "automatic feed did not start after the first batch");
        check(world.build(350,276).power.status > .9f,"turret not restored after clearance");
        world.build(298,131).items.set(Items.silicon,7);
        world.build(298,131).items.set(Items.lead,3);
        world.build(317,131).items.set(Items.graphite,5);
        for(int i=0;i<Maintenance.stations.length;i++)request(i,false);
        ticks(35);
        for(int i=0;i<Maintenance.stations.length;i++)request(i,true);
        ticks(650);
        coldStation(0);
        fixedFeeds();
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
        coldStation(0);
        check(world.build(293,196).config()==null,"source not cleared");
        check(world.tile(138,263).block()==Blocks.copperWall && world.tile(324,115).block()==Blocks.titaniumWall,"free zone");
        check(bag.get(Items.copper)==100 && team.cores().size==2,"core state changed");
        // A merged endpoint can contain only demo items. A reset must still leave it attached.
        var anchor=world.build(298,131);
        var vault=world.build(317,131);
        put(298,133,"core-shard");
        put(317,134,"core-shard");
        ticks(12);
        check(anchor.items==bag && vault.items==bag, "B endpoints did not merge");
        bag.clear();
        bag.set(Items.copper,25);
        request(6,false);
        ticks(35);
        request(6,true);
        ticks(560);
        check(worker(6,"req")==3 && world.build(298,131)==anchor && world.build(317,131)==vault
            && anchor.items==bag && vault.items==bag && bag.get(Items.copper)==25, "B reset detached a shared endpoint");
        System.out.println("PASS per-room reset, all 12 requests, supply defaults, teaching gaps, cargo, core and free yard");
    }
}

import java.util.*;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import static mindustry.Vars.*;

/** Replay the empty-country branch of Wayzer on loaded v160.8 cores.
 * Native kill, capture, scheduled re-broadcast, storage and processors all run.
 * No server scripts are installed by this harness. */
final class ReserveChecks extends FirstStrikeCheck {
    static int clear(Team team){
        int count=0;
        for(var c:team.cores().copy()){
            c.lastDamage=Team.derelict;
            c.kill();
            count++;
        }
        return count;
    }
    static int emptyTeams(){
        int released=0;
        for(int id:Globe.TEAMS){
            var t=Team.get(id);
            if(!Groups.player.contains(p->p.team()==t))released+=clear(t);
        }
        return released;
    }
    static int nations(){
        int n=0;
        for(int id:Globe.TEAMS)if(Team.get(id).core()!=null)n++;
        return n;
    }
    static int repairs(){
        int result=0;
        for(int x=369;x<=372;x++)result+=val(x,2,"repairs");
        return result;
    }
    record Site(int x,int y,Team team,float health,mindustry.world.Block type){
        Site(CoreBuild c){this(c.tileX(),c.tileY(),c.team,c.health,c.block);}
        void verify(){
            var c=world.build(x,y);
            check(c!=null&&c.team==team&&c.block==type&&Math.abs(c.health-health)<.01f,
                "Wrong core "+x+"/"+y+" expected "+team+" hp="+health+" got "+c+
                (c==null?"":" team="+c.team+" hp="+c.health));
        }
    }

    // All 27 item types, including DP items outside @itemCount, a zero, and
    // balances above the capacity of the final core in a multi-region team.
    static void stock(){
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            step(120);
            var regions=new ArrayList<Site>();
            var balances=new int[18][content.items().size];
            for(int t:Globe.TEAMS){
                var c=Team.get(t).core();
                for(var it:content.items()){
                    int qty=(it.id+t)%8==0?0:c.storageCapacity-(17*t+it.id);
                    if(t==5&&it==Items.copper)qty=24731;
                    if(t==5&&it==it("dp-einsteinium"))qty=28000;
                    c.items.set(it,qty);
                    balances[t][it.id]=qty;
                }
                for(var core:Team.get(t).cores()){
                    core.health-=t*23+core.tileX()%13;
                    regions.add(new Site(core));
                }
            }
            step(3);
            for(int loop=1;loop<=3;loop++){
                // Simulate a delivery and a purchase after the last snapshot,
                // beside a stock that is trimmed while the cores disappear.
                balances[5][Items.lead.id]=1200+loop;
                balances[14][Items.titanium.id]=100-loop;
                Team.get(5).items().set(Items.lead,balances[5][Items.lead.id]);
                Team.get(14).items().set(Items.titanium,balances[14][Items.titanium.id]);
                int count=emptyTeams();
                check(count==44&&nations()==0,"Empty server fixture "+count);
                step(1);
                check(nations()==16&&repairs()==44*loop&&!state.gameOver,"First update missed a country "+repairs());
                for(var where:regions)where.verify();
                for(int t:Globe.TEAMS){
                    var c=Team.get(t).core();
                    for(var it:content.items()){
                        int got=c.items.get(it),expect=balances[t][it.id];
                        check(got==expect,"Stock loop "+loop+" team "+t+" "+it.name+" "+got+" / "+expect);
                    }
                    check(num(3,300+t)==0&&well(t).team.id==t,"False elimination for "+t);
                }
                step(20);
                check(repairs()==44*loop,"Repeated refund");
            }
            step(380);
            for(int t:Globe.TEAMS)check(well(t).isValid()&&well(t).team.id==t,"Lost launcher "+t);
            check(repairs()==132&&Team.derelict.core().items.get(Items.scrap)==2000,"Neutral stock or duplicate");
            System.out.printf("RESERVE stock %d items x 16 nations, 44 damaged cores x 3 waves, Cu=%d E=%d%n",
                content.items().size,Team.get(5).items().get(Items.copper),Team.get(5).items().get(it("dp-einsteinium")));
        }finally{net=previous;}
    }

    static void mountAt(int x,int y,int team,boolean armed){
        int port=x+(armed?3:-3),gun=x+(armed?5:-6);
        verifyMount(gun,y,team,b("dp-peregrine"));
        verifyMount(port,y,team,Blocks.unloader);
        verifyMount(gun,y+3,team,Blocks.mechanicalPump);
        verifyMount(gun+1,y+3,team,Blocks.mechanicalPump);
        verifyMount(x,y+3,team,Blocks.switchBlock);
    }
    static void verifyMount(int x,int y,int team,mindustry.world.Block kind){
        var block=world.build(x,y);
        check(block!=null&&block.team.id==team&&block.block==kind,
            "Lost "+kind+" at "+x+"/"+y+" expected team="+team+" got "+block);
    }
    static void checkOpening(int id,int owner){
        var r=globe.capital(id);
        mountAt(r.x(),r.y(),owner,r.armed());
    }
    // Losing a capital is not the same as losing the last district. The
    // protected polar room belongs to team 1 and must survive its defeat.
    static void defeat()throws Exception{
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            human(2);
            human(1);
            step(120);
            var fallen=Team.get(1);
            var r=globe.capital(1);
            var drone=UnitTypes.flare.spawn(fallen,r.x()*8,r.y()*8);
            drone.controller(new mindustry.ai.types.NoAI());
            world.build(r.x(),r.y()).damage(Team.get(2),10000000);
            step(180);
            check(fallen.core()!=null&&drone.isAdded(),"A lost capital prematurely disarmed the country");
            checkOpening(1,1);
            // A shot can destroy a switch in the same update that transfers
            // it. Observe the actual block transitions, including short-lived
            // ruins, without making the fixtures invulnerable or stopping fire.
            int x=r.x(),y=r.y(),gun=x+(r.armed()?5:-6);
            var expected=new HashMap<Integer,mindustry.world.Block>();
            for(var site:List.of(world.build(gun,y),world.build(x+(r.armed()?3:-3),y),
                world.build(gun,y+3),world.build(gun+1,y+3),world.build(x,y+3)))
                expected.put(site.pos(),site.block);
            check(expected.size()==5,"Missing opening equipment");
            arc.func.Cons<mindustry.game.EventType.TileChangeEvent> onRuin=e->{
                if(e.tile.team()==Team.derelict)expected.remove(e.tile.pos(),e.tile.block());
            };
            arc.Events.on(mindustry.game.EventType.TileChangeEvent.class,onRuin);
            try{
                for(var c:fallen.cores().copy())c.damage(Team.get(2),10000000);
                for(int i=0;i<90&&(!expected.isEmpty()||num(3,301)!=2);i++)step(1);
                check(fallen.core()==null&&num(3,301)==2,"Missing defeat transition");
                check(expected.isEmpty(),"No neutral transition for "+expected);
            }finally{
                arc.Events.remove(mindustry.game.EventType.TileChangeEvent.class,onRuin);
            }
            step(180);
            check(!drone.isAdded()&&num(3,301)==2,"Defeated troops remained");
            checkOpening(2,2);
            for(var s:Programs.sources())check(proc(s.x(),s.y()).team.id==1,"Changed room owner "+s.name());
            check(world.build(373,2).team.id==1&&repairs()==0,"Damaged shared inventory store");
            System.out.println("RESERVE defeat: enclaves retained equipment; last loss retired 5 buildings and troops, polar room intact");
        }finally{net=previous;}
    }

    static void large(){
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            var empire=Team.get(5);
            step(60);
            for(var r:globe.regions)if(r.team()!=2)
                world.tile(r.x(),r.y()).setBlock(r.capital()?Blocks.coreNucleus:Blocks.coreShard,empire);
            step(55);
            check(nations()==2&&empire.cores().size==83,"Large-country setup");
            var orders=new ArrayList<Site>();
            for(var c:empire.cores()){
                c.health-=381;
                orders.add(new Site(c));
            }
            empire.items().set(Items.lead,275004);
            step(4);
            clear(empire);
            step(1);
            int first=empire.cores().size;
            check(first>0&&nations()==2&&!state.gameOver,"Lost a country at the scheduled check");
            int delay=1;
            while(delay<12&&(empire.cores().size!=83||empire.items().get(Items.lead)!=275004)){step(1);delay++;}
            for(var r:orders)r.verify();
            check(repairs()==83&&empire.items().get(Items.lead)==275004,"Failed to finish large refund");
            System.out.printf("RESERVE final duel: first update %d/83, complete after %d updates, 275004 lead%n",first,delay);
            step(180);
            check(nations()==2&&!state.gameOver&&num(1,506)==2&&repairs()==83,"Spurious victory");
        }finally{net=previous;}
    }

    static void live(){
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            var pilot=human(2);
            var original=pilot.team().core();
            for(int second:new int[]{90,150,210}){
                step(second*60-(int)state.tick);
                int alive=nations(),before=repairs();
                var protectedSites=new ArrayList<Site>();
                for(int t:Globe.TEAMS)if(t!=2)
                    for(var c:Team.get(t).cores())protectedSites.add(new Site(c));
                int erased=emptyTeams();
                check(erased==protectedSites.size()&&erased>0&&nations()==1,"Expected one human nation");
                step(1);
                check(nations()==alive&&!state.gameOver&&pilot.team().core()!=null,"Posted victory race "+second);
                if(second==90)check(original.isValid()&&erased>40,"Missed a new AI territory or touched the player");
                for(var r:protectedSites)r.verify();
                check(repairs()==before+erased,"Did not restore current territories "+second);
                System.out.printf("RESERVE active second=%d countries=%d restored=%d AI launch=%.1f%n",second,alive,erased,val(371,4,"first")/60);
            }
            step(360);
            check(!state.gameOver&&val(371,4,"first")>0&&nations()>1,"AI failed after three waves");
        }finally{net=previous;}
    }

    static void boundaries()throws Exception{
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            human(2);
            step(220);
            // Exclude a human country even if its cores are removed in the same manner.
            human(9);
            step(45);
            var held=Team.get(9).core();
            var shot=Team.get(13).core();
            var melee=Team.get(14).core();
            var vacant=Team.get(16);
            var ally=Team.get(2);
            clear(Team.get(9));
            shot.health=1;
            CaptureChecks.burst("peregrine-missile-requiem",ally,shot);
            melee.damage(ally,1000000);
            var last=Team.get(12);
            last.core().tile.setAir();
            clear(vacant);
            step(110);
            check(Team.get(9).cores().isEmpty()&&world.build(held.tileX(),held.tileY()).team==Team.derelict,"Recovered a human");
            check(Team.get(13).cores().isEmpty()&&world.build(shot.tileX(),shot.tileY()).team==Team.derelict,"Recovered a missile victim");
            check(Team.get(14).cores().isEmpty()&&world.build(melee.tileX(),melee.tileY()).team==ally,"Reversed a lawful capture");
            check(vacant.cores().size==2&&last.cores().isEmpty()&&repairs()==2,"Wrong restoration scope");
            step(100);
            check(Team.get(13).cores().isEmpty()&&repairs()==2,"Late resurrection");
            System.out.println("RESERVE only two empty-country sites, no players, warheads, conquests or removed tiles");

            // Losing the last real site while a strategic hit temporarily
            // owns another must never turn that pending flag into a new base.
            for(int delay:new int[]{0,3,6,7}){
                logic.reset();
                load();
                human(2);
                step(120);
                var sender=Team.get(13);
                var home=sender.core();
                var target=world.build(296,368);
                target.health=1;
                CaptureChecks.burst("peregrine-missile-requiem",sender,target);
                step(delay);
                home.damage(Team.get(2),1000000);
                step(120);
                check(sender.core()==null&&world.build(296,368).team==Team.derelict
                    &&val(370,5,"strikes")>0&&repairs()==0,"Reclaimed provisional missile flag at "+delay);
            }
            System.out.println("RESERVE last site lost during four strike timings, zero false restorations");
        }finally{net=previous;}
    }

    // An ordinary capture can finish after the snapshot and just before
    // the plugin clears the rest of the team. Losing either list endpoint
    // must not forfeit the remaining cores or supply the former capacity.
    static void simultaneous()throws Exception{
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            for(int index=0;index<=6;index++){
                if(index>0){logic.reset();load();}
                human(2);
                step(120);
                var team=Team.get(5);
                var attacker=Team.get(2);
                var original=team.cores().copy();
                check(original.size==6,"Unexpected starting territories");
                team.items().set(Items.lead,19517);
                team.items().set(Items.copper,team.core().storageCapacity-1);
                step(3);
                var taken=new ArrayList<CoreBuild>();
                if(index<6)taken.add(original.get(index));
                else{taken.add(original.first());taken.add(original.peek());}
                for(var core:taken)core.damage(attacker,10000000);
                int copper=team.items().get(Items.copper);
                check(copper==team.core().storageCapacity,"No legitimate stock reduction");
                int count=clear(team);
                step(1);
                check(count==6-taken.size()&&repairs()==count&&team.cores().size==count,
                    "Missing survivor at list position "+index);
                step(4);
                for(var c:original){
                    var expected=taken.contains(c)?attacker:team;
                    check(world.build(c.tileX(),c.tileY()).team==expected,"Capture rolled back "+index);
                }
                check(team.items().get(Items.lead)==19517&&team.items().get(Items.copper)==copper&&
                    repairs()==count&&!state.gameOver,"Wrong surviving stock "+index);
            }
            System.out.println("RESERVE captures at all six list positions plus both endpoints kept, lead=19517");
        }finally{net=previous;}
    }

    // autoPause suspends the processors, but the plugin's wall clock
    // continues. With no surviving team its assigner falls back to defaultTeam
    // before the first live tick. There is no player unit to spawn yet.
    static void paused()throws Exception{
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            for(int warm:new int[]{0,1,2,180,1800}){
                if(warm!=0){logic.reset();load();}
                boolean mid=warm>180;
                var pilot=mid?human(2):null;
                step(warm);
                if(mid){
                    var defeated=Team.get(14);
                    for(var c:defeated.cores().copy())c.damage(Team.get(2),10000000);
                    Team.get(5).items().set(Items.sand,17321);
                    step(24);
                    check(defeated.core()==null&&num(3,314)!=0,"Defeat setup");
                    pilot.remove();
                }
                var sites=new ArrayList<Site>();
                var sand=new int[18];
                for(int t:Globe.TEAMS){
                    var side=Team.get(t);
                    if(side.core()!=null)sand[t]=side.items().get(Items.sand);
                    for(var c:side.cores())sites.add(new Site(c));
                }
                state.set(mindustry.core.GameState.State.paused);
                double tick=state.tick;
                step(40);
                int count=emptyTeams();
                step(40);
                check(count==sites.size()&&nations()==0&&state.tick==tick&&!state.gameOver,"Premature empty-server end "+warm);
                var first=Player.create();
                first.name="Returning pilot";
                first.team(state.rules.defaultTeam);
                first.add();
                state.set(mindustry.core.GameState.State.playing);
                step(12);
                check(!state.gameOver&&repairs()==count&&nations()==(mid?15:16)&&first.team().core()!=null,
                    "Paused cleanup "+warm+" countries="+nations()+" found="+repairs());
                for(var site:sites)site.verify();
                if(!mid)for(int id:Globe.TEAMS)checkOpening(id,id);
                for(int t:Globe.TEAMS)if(Team.get(t).core()!=null){
                    check(Team.get(t).items().get(Items.sand)==sand[t]&&sand[t]>0,"Paused balance "+warm+"/"+t);
                }
                step(45);
                check(!state.gameOver&&num(1,505)==1&&(!mid||Team.get(14).core()==null),"Wrong returning seat");
                System.out.printf("RESERVE pause start=%d sites=%d nations=%d player=%d sand=%d%n",
                    warm,count,nations(),first.team().id,Team.get(5).items().get(Items.sand));
            }
        }finally{net=previous;}
    }

    static void save(){
        var previous=net;
        try{
            net=CaptureChecks.serverRules();
            step(120);
            Team.get(5).items().set(Items.lead,19517);
            step(5);
            ScenarioChecks.roundTrip();
            step(45);
            var lead=Team.get(5).items().get(Items.lead);
            check(lead==19517,"Damaged saved inventory "+lead);
            clear(Team.get(5));
            step(1);
            check(Team.get(5).cores().size==6&&Team.get(5).items().get(Items.lead)==lead,"Missed cleanup after reload");
            var pilot=human(5);
            step(125);
            var c=Team.get(5).core();
            emptyTeams();
            step(2);
            check(c.isValid()&&nations()==16,"Late join");
            pilot.remove();
            step(35);
            int old=Team.get(5).items().get(Items.lead);
            clear(Team.get(5));
            step(1);
            check(!c.isValid()&&nations()==16&&Team.get(5).items().get(Items.lead)==old,"Disconnected player inventory");
            System.out.printf("RESERVE reload balance=%d late join and leave, subsequent stock=%d%n",lead,old);
        }finally{net=previous;}
    }
}

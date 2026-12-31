import arc.util.Time;
import java.util.*;
import mindustry.content.*;
import mindustry.core.GameState;
import mindustry.game.Gamemode;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.io.*;
import mindustry.logic.*;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import static mindustry.Vars.*;

class FirstStrikeCheck extends FirstStrike {
    static void load()throws Exception{
        var map=MapIO.createMap(file,true);
        check(NAME.equals(map.tags.get("name")) && AUTHOR.equals(map.tags.get("author")),"Map name or credited author");
        var rules=map.applyRules(Gamemode.pvp);
        world.loadMap(map,rules);
        rules.retainContentFields(state.rules);
        state.rules=rules;
        check(world.width()==750 && world.height()==560 && !world.isInvalidMap(),"Dimensions");
        verifyAssets();
        System.out.printf("PvP=%s attack=%s neutralCapture=%s health=%.2f build=%.2f teams=%d%n",
            rules.pvp,rules.attackMode,rules.coreCapture,rules.blockHealthMultiplier,rules.buildSpeedMultiplier,
            state.teams.getActive().count(d->d.hasCore()));
        // The atlas computes free sites next to the initial wells. On site
        // copies only that comparison must wait until the first tick.
        verifyPrograms(SiteMap.installed());
        logic.play();
        state.set(GameState.State.playing);
        Time.setDeltaProvider(()->1f);
        Time.delta=1;
    }
    static void verifyPrograms(boolean deferAtlas)throws Exception{
        for(var s:Programs.sources()){
            var wp=proc(s.x(),s.y());
            check(wp.enabled && wp.links.size==s.cells(),"Disabled or missing link "+s.name());
            if(!deferAtlas || !s.name().equals("atlas"))
                check(Programs.compile(s).strip().equals(wp.code.strip()),"Source "+s.name());
            for(int i=0;i<s.cells();i++)check(wp.links.get(i).x==369+i && wp.links.get(i).y==s.cellY(i) && wp.links.get(i).name.equals("cell"+(i+1)),s.name());
        }
    }
    static void step(int ticks){
        for(int i=0;i<ticks;i++){
            Time.delta=1;
            logic.update();
        }
    }
    static LVar cell(int id,int addr){
        var key=new LVar("addr");
        key.setnum(addr);
        var out=new LVar("out");
        ((MemoryBuild)world.build(368+id,3)).read(key,out);
        return out;
    }
    static int num(int id,int addr){return (int)cell(id,addr).num();}
    static LogicBuild proc(int x,int y){return (LogicBuild)world.build(x,y);}
    static double val(int x,int y,String name){return proc(x,y).executor.optionalVar(name).num();}
    static Player human(int id){
        var p=Player.create();
        p.name="Observer "+id;
        Team t=Team.get(id);
        p.team(t);
        p.add();
        var u=UnitTypes.alpha.spawn(t,t.core().x,t.core().y);
        p.unit(u);
        return p;
    }
    static ItemTurretBuild well(int id){
        var r=globe.capital(id);
        return (ItemTurretBuild)world.build(r.x()+(r.armed()?5:-6),r.y());
    }
    static void probe(){
        human(2);
        for(int t:new int[]{1,15,120,600,1200,3600,8640,9000}){
            step(t-(int)state.tick);
            var gun=well(2);
            var d=well(16);
            if(t==3600){
                check(gun.sense(LAccess.progress)>.38&&gun.sense(LAccess.progress)<.45,"Offensive reload at one minute");
                check(d.senseObject(LAccess.currentAmmoType)==Items.titanium&&d.sense(LAccess.progress)==1,"Starter interceptors");
            }
            if(t==8640)check(gun.sense(LAccess.progress)<1&&gun.sense(LAccess.progress)>.96,"First round timing");
            if(t==9000){
                check(gun.sense(LAccess.progress)==1 && gun.totalShots==0,"Player retains authority over loaded weapons");
                double first=val(371,4,"first")/60;
                check(first>=120&&first<=150,"AI did not respond on schedule");
            }
            System.out.printf(Locale.ROOT,"t=%.1f n=%d human=%d first=%d age=%d team2=%d core=%d ammo=%.1f oil=%.1f progress=%.3f guard=%.1f/%.3f over=%s groups=%d%n",
                state.tick,num(1,500),num(1,505),num(1,501),num(1,504),Team.crux.cores().size,
                Team.crux.core().items.get(it("dp-crystal-thorium")),gun.sense(LAccess.ammo),gun.sense(Liquids.oil),
                gun.sense(LAccess.progress),d.sense(LAccess.ammo),d.sense(LAccess.progress),state.gameOver,Groups.unit.size());
        }
    }
    static void campaign(int limit,int country){
        human(country);
        WarReport.air.clear();
        long start=System.nanoTime();
        int shots=0;
        for(int t=0;t<limit && !state.gameOver;t+=300){
            for(int j=t;j<Math.min(t+300,limit);j+=10){
                step(Math.min(10,limit-j));
                if(j>=36000)WarReport.trace();
            }
            if(num(1,506)<=5 && ((t+300)%18000==0 || state.gameOver)) WarReport.report();
            int current=(int)val(371,4,"firedCount");
            if(t%1800!=0 && shots==current && t+300<limit && !state.gameOver)continue;
            shots=current;
            StringJoiner row=new StringJoiner(",");
            int armed=0,guards=0,empty=0,neutral=globe.regions.size();
            for(int id:Globe.TEAMS){
                var tm=Team.get(id);
                row.add(String.valueOf(tm.cores().size));
                neutral-=tm.cores().size;
                for(var gun:tm.data().getBuildings(b("dp-peregrine"))){
                    Object item=gun.senseObject(LAccess.currentAmmoType);
                    if(item==Items.titanium)guards++;
                    else if(item==it("dp-crystal-thorium"))armed++;
                    else empty++;
                }
            }
            System.out.printf(Locale.ROOT,"t=%.1f alive=%d claims=%.0f neutral=%d AIbuild=%.0f AIshot=%d industry=%.0f salvo=%.0f first=%.0f armed=%d guard=%d other=%d units=%d cores=%s runtime=%.1f%n",
                state.tick/60,num(1,506),val(370,5,"taken"),neutral,val(370,4,"builds"),shots,val(377,3,"deployments"),val(371,4,"heavyCount"),val(371,4,"first"),
                armed,guards,empty,Groups.unit.size(),row,(System.nanoTime()-start)/1e9);
        }
    }
    static void guard(){
        step(20);
        int successes=0;
        for(int variant:new int[]{0,1,72,96,120,138}){
            int delay=variant==1?0:variant;
            int lane=variant==0?0:22;
            var wp=proc(381,4);
            wp.updateCode(wp.code.replaceAll("set missileHold [0-9]+","set missileHold "+delay)
                .replaceAll("set approach [0-9]+","set approach "+lane),false,null);
            for(int side=0;side<2;side++){
                int team=16, defender=side==0?5:11;
                int origin=side==0?62:686, target=side==0?664:85;
                var gun=(ItemTurretBuild)place(origin,191,b("dp-peregrine"),team);
                var wall=place(target,191,Blocks.copperWall,defender);
                var shield=(ItemTurretBuild)place(target,200,b("dp-peregrine"),defender);
                gun.handleStack(it("dp-crystal-thorium"),13,gun);
                shield.handleStack(Items.titanium,25,shield);
                gun.reloadCounter=shield.reloadCounter=10800;
                Unit round=null;
                int cross=-1,start=-1,launch=-1,stopped=0,last=-1;
                float ax=0,ay=0;
                for(int i=0;i<850;i++){
                    gun.liquids.set(Liquids.oil,100);
                    shield.liquids.set(Liquids.oil,100);
                    if(start<0)gun.control(LAccess.shoot,target,191,1,0);
                    if(shield.totalShots>0)shield.handleStack(Items.titanium,shield.acceptStack(Items.titanium,13,shield),shield);
                    step(1);
                    if(round==null&&gun.totalShots>0){
                        round=Groups.unit.find(u->u.team.id==team && u.type==content.unit("dp-peregrine-missile-requiem"));
                        if(round!=null)start=i;
                    }
                    if(launch<0&&shield.totalShots>0)launch=i;
                    if(round==null)continue;
                    if(cross<0&&Math.abs(round.x/8-origin)>300){cross=i;ax=round.x;ay=round.y;}
                    if(cross>=0&&round.within(ax,ay,8.5f))stopped++;
                    if(!round.isAdded()){last=i;break;}
                }
                step(200);
                System.out.printf(Locale.ROOT,"HOLD %d lane=%d side=%d actual=%d cross=%d response=%d end=%d intercept=%.1f wall=%s guard=%d range=%.1f%n",delay,lane,side,stopped,cross-start,launch>0?launch-cross:-1,last-cross,round==null?0:Math.abs(round.x/8-target),wall.isValid(),shield.totalShots,shield.range()/8);
                check(start>=0&&cross>start,"Genuine cross-border round");
                if(delay==120&&wall.isValid()&&launch>cross)successes++;
                for(var build:List.of(gun,wall,shield))if(build.isValid())build.tile.setAir();
            }
        }
        System.out.println("GUARDED "+successes);
        check(successes==2,"Both directions need a real interception after the crossing");
    }
    static void geo(){
        // A real round is fired at a target on the other side of the projection.
        step(30);
        var team=Team.get(16);
        var patrol=UnitTypes.flare.spawn(team,15*8,280*8);
        patrol.flag=99143;
        patrol.vel.x=-2;
        step(3);
        System.out.printf("TRAFFIC id=%d x=%.1f y=%.1f vx=%.2f%n",patrol.id,patrol.x/8,patrol.y/8,patrol.vel.x);
        check(patrol.isAdded()&&patrol.x/8>720&&Math.abs(patrol.y/8-280)<1&&patrol.vel.x<0&&patrol.flag==99143,
            "Crossing changed Flare, direction or logic flag");
        patrol.remove();
        for(int side=0; side<2; side++){
            int origin=side==0?62:686, target=side==0?686:62;
            var gun=(ItemTurretBuild)place(origin,191,b("dp-peregrine"),16);
            var wall=place(target,191,Blocks.copperWall,5);
            gun.handleStack(it("dp-crystal-thorium"),13,gun);
            gun.reloadCounter=10800;
            int x=origin;
            Unit round=null;
            int shot=-1;
            for(int i=0;i<740;i++){
                gun.liquids.set(Liquids.oil,100);
                if(shot<0)gun.control(LAccess.shoot,target,191,1,0);
                step(1);
                if(round==null && gun.totalShots>0){
                    round=Groups.unit.find(u->u.team==team && u.type==content.unit("dp-peregrine-missile-requiem"));
                    if(round!=null)shot=i;
                }
                if(round!=null){
                    int t=i-shot;
                    if(t%30==0 || !round.isAdded() || Math.abs(x-round.x/8)>300)
                        System.out.printf(Locale.ROOT,"FLIGHT %d t=%d x=%.2f y=%.2f vx=%.2f rot=%.1f v=%.2f flag=%.0f rawAim=%.1f%n",
                            side,t,round.x/8,round.y/8,round.vel.x,round.rotation,round.sense(LAccess.speed),round.flag,gun.sense(LAccess.shootX));
                    x=(int)(round.x/8);
                    if(!round.isAdded())break;
                }
            }
            step(3);
            System.out.printf("RESULT side=%d launch=%d transits=%.0f valid=%s hp=%.0f%n",side,shot,val(381,4,"rounds"),wall.isValid(),wall.health);
            check(shot>=0&&val(381,4,"rounds")==side+1&&!wall.isValid(),"Real crossing "+side);
            gun.tile.setAir();
        }
    }
    static void treaty(){
        var a=human(17);
        var b=human(16);
        step(540);
        var one=world.build(308,285);
        var two=world.build(658,203);
        check(num(1,503)==0 && a.team()!=b.team(),"No passive victory");
        one.enabled=true;
        step(180);
        System.out.printf("VOTE one=%d phase=%d controller=%s online=%d%n",num(1,507),num(1,503),one.block,num(1,505));
        check(num(1,503)==0&&num(1,507)==1,"One vote cannot bind another country");
        two.enabled=true;
        step(360);
        System.out.printf("VOTE two=%d phase=%d left=%d signed=%s%n",num(1,507),num(1,503),num(1,508),two.enabled);
        check(num(1,503)==1,"Quiet period");
        two.enabled=false;
        step(180);
        check(num(1,503)==0,"Withdrawal");
        two.enabled=true;
        step(2100);
        System.out.printf("VOTE phase=%d scrapped=%.0f left=%d%n",num(1,503),val(372,4,"scrapped"),num(1,508));
        check(num(1,503)==2 && val(372,4,"scrapped")>=8,"AI disarmament");
        var banned=place(305,259,b("dp-peregrine"),17);
        step(180);
        check(num(1,503)==0 && banned.isValid(),"New offensive launcher cancels");
        banned.tile.setAir();
        step(5700);
        System.out.printf("TREATY status=%d players=%s/%s ready=%d active=%d%n",num(1,503),a.team(),b.team(),num(1,508),num(1,502));
        step(600);
        System.out.printf("TREATY over=%s switched=%s/%s count=%d%n",state.gameOver,a.team(),b.team(),a.team().cores().size);
        check(state.gameOver && a.team()==b.team() && a.team().cores().size>16,"Shared native victory");
    }
    static void setCell(int id,int addr,double num){
        var key=new LVar("addr");key.setnum(addr);
        var v=new LVar("tmp");v.setnum(num);
        ((MemoryBuild)world.build(368+id,3)).write(key,v);
    }
    static void workshop(){
        human(4);
        step(120);
        int id=0,sites=0;
        for(int i=0;i<globe.regions.size();i++){
            int owner=num(1,400+i);
            if(num(2,400+i)!=0){
                sites++;
                if(id==0&&owner>0&&owner!=4)id=owner;
            }
        }
        check(id>0,"No buildable side");
        var core=Team.get(id).core();
        for(String item:List.of("dp-crystal-thorium","dp-doralia","dp-einsteinium","coal","metaglass","titanium","lead","copper","graphite","phase-fabric","silicon"))
            core.items.set(it(item),3500);
        setCell(1,504,43400);
        proc(370,4).enabled=false;
        proc(369,4).enabled=false;
        for(int i:Globe.TEAMS)if(globe.capital(i).armed())well(i).tile.setAir();
        step(600);
        int point=num(3,160+id);
        System.out.printf("ENDGAME sites=%d team=%d position=%d builds=%.0f alloy=%d ore=%d%n",sites,id,point,val(377,3,"deployments"),core.items.get(it("dp-crystal-thorium")),core.items.get(it("dp-doralia")));
        check(point>0,"No AI industry");
        var gun=(ItemTurretBuild)world.build(point/1000,point%1000);
        int loaded=-1;
        for(int t=0;t<=18000;t+=60){
            if(t%3000==0)System.out.printf("ENDGAME t=%d heat=%.1f charge=%.3f ammo=%d liquid=%.1f spentCoal=%d%n",
                t,gun.heatReq,gun.sense(LAccess.progress),gun.totalAmmo,gun.liquids.get(content.liquid("dp-liquid-doralian")),3500-core.items.get(Items.coal));
            if(gun.totalShots>0){
                loaded=t;
                break;
            }
            step(60);
        }
        step(60);
        System.out.printf("ENDGAME real AI shot at %d heavy=%.0f%n",loaded,val(371,4,"heavyCount"));
        check(loaded>=2400&&loaded<3600&&val(371,4,"heavyCount")>=1,"AI Meridian self-supply");
    }
    static void crossSave() throws Exception{
        // Exercise both directions, a local flight, and the 8192-tick clock boundary.
        resumeRound(62,191,686,191,true,true);
        logic.reset();load();
        resumeRound(668,425,144,442,true,false);
        logic.reset();load();
        resumeRound(408,325,515,325,false,false);
    }
    static void resumeRound(int from,int y,int to,int ty,boolean wraps,boolean saveInLane){
        state.tick=8030;
        step(30);
        String type="dp-peregrine-missile-requiem";
        var gun=(ItemTurretBuild)place(from,y,b("dp-peregrine"),16);
        check(world.build(to,ty)==null,"Expected an empty aim point");
        place(to,ty+6,Blocks.copperWall,5);
        gun.handleStack(it("dp-crystal-thorium"),13,gun);
        gun.reloadCounter=10800;
        int fired=-1;
        for(int i=0;i<600;i++){
            gun.liquids.set(Liquids.oil,100);
            if(gun.totalShots==0)gun.control(LAccess.shoot,to,ty,1,0);
            step(1);
            if(gun.totalShots==1&&fired<0)fired=i;
            if(saveInLane?num(8,0)>0:fired>=0&&i-fired>=48)break;
        }
        if(saveInLane)step(25);
        var u=Groups.unit.find(v->v.team.id==16&&v.type.name.equals(type));
        check(u!=null&&gun.totalShots==1,"Missing round before save");
        check(saveInLane==(num(8,0)==1),"Unexpected position before save");
        int id=u.id;
        double flag=u.flag;
        ScenarioChecks.roundTrip();
        var restored=Groups.unit.find(v->v.team.id==16&&v.type.name.equals(type));
        check(restored!=null&&restored.id==id&&restored.flag==flag,"Missing or replaced round after load");
        int released=-1;
        for(int i=0;i<760&&restored.isAdded();i++){
            step(1);
            if(num(8,0)==0&&released<0)released=i;
        }
        step(60);
        double error=restored.dst(to*8,ty*8)/8;
        System.out.printf("RESUME from=%d saveInLane=%s released=%d wraps=%.0f error=%.2f%n",
            from,saveInLane,released,val(381,4,"rounds"),error);
        if(saveInLane)check(released>=88&&released<=103,"Lost or extended entry after reload");
        check(num(8,0)==0&&val(381,4,"rounds")== (wraps?1:0),"Duplicate crossing");
        check(!restored.isAdded()&&error<3.6&&world.build(to,ty+6)==null,"Missed saved aim");
    }
    static void run(String[] args)throws Exception{
        if(args[0].equals("legacy")){
            ScenarioChecks.legacy(args[2]);
            return;
        }
        boolean server=args[0].equals("serverRounds");
        if(server||args[0].equals("rounds")){
            if(server)net=CaptureChecks.serverRules();
            for(int j=3;j<args.length;j++){
                logic.reset();
                load();
                int side=Integer.parseInt(args[j]);
                campaign(Integer.parseInt(args[2]),side);
                var remaining=new StringJoiner(",");
                for(int id:Globe.TEAMS)if(Team.get(id).core()!=null){
                    var core=Team.get(id).core();
                    remaining.add(id+"x"+Team.get(id).cores().size+" at "+core.tileX()+"/"+core.tileY());
                }
                System.out.printf("ROUND pilot=%d time=%.1f over=%s first=%.1f deployed=%.0f heavy=%.0f remaining=%s%n",side,
                    state.tick/60,state.gameOver,val(371,4,"first")/60,val(377,3,"deployments"),val(371,4,"heavyCount"),remaining);
            }
            return;
        }
        int failures=0;
        for(String test:args[0].split(",")){
            System.out.println("RUN "+test);
            try{
                logic.reset();
                load();
                switch(test){
                    case "campaign" -> campaign(Integer.parseInt(args[2]),Integer.parseInt(args[3]));
                    case "screen1" -> MatchChecks.screening(1);
                    case "screen3" -> MatchChecks.screening(3);
                    case "resupply" -> MatchChecks.lateGame();
                    case "heavyTravel" -> DefenseChecks.crossWarhead(true,false,false);
                    case "heavySave" -> DefenseChecks.crossWarhead(true,true,false);
                    case "lightTravel" -> DefenseChecks.crossWarhead(false,false,false);
                    case "lightSave" -> DefenseChecks.crossWarhead(false,true,false);
                    case "lostTarget" -> {
                        DefenseChecks.crossWarhead(true,false,true);
                        logic.reset();load();
                        DefenseChecks.crossWarhead(true,true,true);
                    }
                    case "lateSave" -> DefenseChecks.lateSave();
                    case "beam0","beam1","beam2","beam4" -> DefenseChecks.beamField(Integer.parseInt(test.substring(4)));
                    case "guard" -> guard();
                    case "defense" -> DefenseChecks.defense();
                    case "battery1","battery3","battery4","battery6" -> DefenseChecks.battery(Integer.parseInt(test.substring(7)));
                    case "geo" -> geo();
                    case "crossSave" -> crossSave();
                    case "treaty" -> treaty();
                    case "territory" -> CaptureChecks.territory();
                    case "cap" -> CaptureChecks.cap();
                    case "strikes" -> CaptureChecks.strikes();
                    case "rings" -> CaptureChecks.rings();
                    case "crossfire" -> CaptureChecks.crossfire();
                    case "patrol" -> CaptureChecks.patrol();
                    case "settle" -> CaptureChecks.settlement(false);
                    case "serverSettle" -> CaptureChecks.settlement(true);
                    case "reserve" -> ReserveChecks.stock();
                    case "reserveLive" -> ReserveChecks.live();
                    case "reserveLarge" -> ReserveChecks.large();
                    case "reserveWar" -> ReserveChecks.boundaries();
                    case "reserveBattle" -> ReserveChecks.simultaneous();
                    case "reservePause" -> ReserveChecks.paused();
                    case "reserveDefeat" -> ReserveChecks.defeat();
                    case "reserveSave" -> ReserveChecks.save();
                    case "salvo" -> CaptureChecks.salvo();
                    case "demo" -> ScenarioChecks.demonstration(false);
                    case "save" -> ScenarioChecks.demonstration(true);
                    case "supply" -> ScenarioChecks.logistics();
                    case "handover" -> MatchChecks.handover();
                    case "win" -> MatchChecks.nativeVictory();
                    case "income" -> MatchChecks.income();
                    case "signers" -> MatchChecks.signers();
                    case "front" -> MatchChecks.front();
                    case "buildOrders" -> MatchChecks.buildOrders();
                    case "recover" -> CaptureChecks.recover();
                    case "traffic" -> MatchChecks.traffic();
                    case "layout" -> ScenarioChecks.layout();
                    case "bootstrap" -> SiteMap.checkOpening();
                    case "range" -> RangeTrials.ranges();
                    case "oil" -> RangeTrials.oil();
                    case "retarget" -> RangeTrials.retarget();
                    case "heavy" -> RangeTrials.endgame();
                    case "corridor" -> RangeTrials.corridor(false,false);
                    case "corridorSave" -> RangeTrials.corridor(true,false);
                    case "obstacle" -> RangeTrials.corridor(false,true);
                    case "workshop" -> workshop();
                    case "check" -> probe();
                    default -> throw new IllegalArgumentException(test);
                }
                System.out.println("PASS "+test);
            }catch(Throwable failure){
                failures++;
                System.out.println("FAIL "+test+" "+failure);
                failure.printStackTrace();
            }
        }
        check(failures==0,"Failed scenarios "+failures);
    }
}

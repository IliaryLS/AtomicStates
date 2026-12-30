import arc.Events;
import arc.func.Cons;
import java.util.ArrayList;
import java.util.List;
import mindustry.content.*;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.entities.units.BuildPlan;
import mindustry.world.Build;
import mindustry.logic.LAccess;
import mindustry.logic.LVar;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import static mindustry.Vars.*;

/** Match-state regressions. All timers below run on the actual game clock. */
final class MatchChecks extends FirstStrikeCheck {
    static Unit scout(int id){
        return Groups.unit.find(u->u.type==UnitTypes.flare&&u.team.id==id&&u.flag==261);
    }

    static void handover(){
        step(60*180);
        check(num(1,504)==0 && num(1,501)==0 && val(370,5,"taken")==0,"Empty server advanced");
        check(well(2).totalAmmo==0&&well(2).reloadCounter==0,"Standby weapon");
        check(ScenarioChecks.trainingShots()==0,"Interceptors sent to a connecting player");
        human(16);
        step(60*48);
        check(ScenarioChecks.trainingShots()>0,"Training did not resume");
        check(num(1,505)==1 && num(1,506)==16 && val(370,5,"taken")>0,"AI expansion");
        var ai=scout(2);
        check(ai!=null&&ai.senseObject(LAccess.controller)==proc(369,4),"No bot control");
        var pilot=human(2);
        step(120);
        check(num(1,505)==2&&ai.flag==0&&ai.senseObject(LAccess.controller)!=proc(369,4),"Transfer of unit");
        check(num(3,62)==0&&scout(2)==null,"Old orders released");
        var gun=well(2);
        gun.reloadCounter=10800;
        step(60*10);
        check(gun.totalShots==0 && num(3,182)==0,"AI fired for player");
        pilot.clearUnit();
        pilot.remove();
        int until=num(3,2);
        step(60*27);
        check(scout(2)==null&&gun.totalShots==0&&until>state.tick,"Reconnection grace");
        step(60*10);
        System.out.printf("HANDOVER grace=%d resumed=%s shots=%d age=%d%n",until,scout(2)!=null,gun.totalShots,num(1,504));
        check(scout(2)!=null&&gun.totalShots>0,"AI did not resume");
    }

    static void traffic(){
        step(60);
        var wave=new ArrayList<Unit>();
        for(int id=1;id<=16;id++){
            for(int sign:new int[]{-1,1}){
                float y=224+id*6+sign*2;
                float x=(float)(375+sign*(Globe.width(y)-2));
                var u=UnitTypes.flare.spawn(Team.get(id),x*8,y*8);
                u.vel.x=sign*2;
                u.flag=sign*(id+300);
                wave.add(u);
            }
        }
        step(9);
        for(var u:wave){
            check(u.isAdded()&&Math.abs(u.flag)==300+u.team.id && (u.x/8-375)*u.flag<0,"Crossing "+u);
            check(Math.abs(u.y/8-(224+u.team.id*6+Math.signum(u.flag)*2))<2,"Latitude "+u);
        }
        for(int i=0;i<4;i++)check(num(5+i,0)==8,"Transit occupancy "+i);
        for(int n=0;n<7;n++){
            step(6);
            System.out.printf("WAVE t=%.0f counts=%d,%d,%d,%d total=%.0f first=%.1f/%.1f vx=%.2f until=%d%n",
                state.tick,num(5,0),num(6,0),num(7,0),num(8,0),val(378,4,"crossings"),
                wave.get(0).x/8,wave.get(0).y/8,wave.get(0).vel.x,num(5,1));
        }
        for(int i=0;i<4;i++){
            check(num(5+i,0)==0,"Leaked transit "+i);
            check(val(378+i,4,"crossings")==8,"Rebound "+i);
        }
        System.out.println("PASS 32 simultaneous two-way crossings in four sectors");
    }

    static void recover(){
        human(16);
        step(90);
        proc(369,4).enabled=false;
        Groups.unit.copy().each(u->{if(u.type==UnitTypes.flare)u.remove();});
        int index=44;
        var r=globe.regions.get(index);
        int x=r.x(),y=r.y();
        check(r.team()==0,"Neutral fixture");
        var unit=UnitTypes.zenith.spawn(Team.get(16),x*8,y*8);
        for(int i=0;i<320;i++){unit.set(x*8,y*8);step(1);}
        int since=num(2,index+100);
        check(since>0&&num(2,index)==16,"Fixture did not start");
        int age=num(1,504);
        ScenarioChecks.roundTrip();
        check(num(2,index)==16&&num(2,index+100)==since,"Lost claim at load");
        check(num(1,504)==age&&num(1,500)==87,"Lost match clock or atlas");
        check(r.name().equals(cell(1,index+300).obj()),"Region name at load");
        if(Groups.player.find(p->p.team().id==16)==null)human(16);
        var restored=Groups.unit.find(u->u.team.id==16&&u.type==UnitTypes.zenith);
        check(restored!=null,"Lost garrison");
        for(int i=0;i<210;i++){restored.set(x*8,y*8);step(1);}
        check(world.build(x,y).team==Team.derelict,"Fast capture after load");
        for(int i=0;i<180;i++){restored.set(x*8,y*8);step(1);}
        check(world.build(x,y).team.id==16&&num(1,504)>age,"Restored capture and clock");
        System.out.printf("RESUME claim team=16 since=%d age=%d -> %d%n",since,age,num(1,504));
    }

    static void buildOrders(){
        var p=human(2);
        var faction=Team.get(2);
        var drone=UnitTypes.gamma.spawn(faction,296*8,368*8);
        p.unit(drone);
        step(60);
        int pads=0;
        for(var r:globe.regions){
            if(!r.capital())continue;
            var side=Team.get(r.team());
            int u=r.x()+(r.armed()?-3:3),x=u+(r.armed()?-3:2),y=r.y();
            for(var part:List.of(new BuildPlan(u,y,0,Blocks.unloader),new BuildPlan(x,y,0,b("dp-peregrine")),
                new BuildPlan(x,y+3,0,Blocks.mechanicalPump),new BuildPlan(x+1,y+3,0,Blocks.mechanicalPump))){
                check(Build.validPlace(part.block,side,part.x,part.y,0),"Cannot place "+r.name()+" "+part);
            }
            pads++;
        }
        // Use the player's normal queue, including resource costs, oil pumps and unloader configuration.
        drone.updateBuilding(true);
        drone.addBuild(new BuildPlan(293,368,0,Blocks.unloader,Items.titanium));
        drone.addBuild(new BuildPlan(290,368,0,b("dp-peregrine")));
        drone.addBuild(new BuildPlan(290,371,0,Blocks.mechanicalPump));
        drone.addBuild(new BuildPlan(291,371,0,Blocks.mechanicalPump));
        int elapsed=0;
        while(!drone.plans().isEmpty()&&elapsed<8200){step(1);elapsed++;}
        step(180);
        var launcher=world.build(290,368);
        System.out.printf("BUILD starterPads=%d time=%.1f launcher=%s feeder=%s queue=%d%n",pads,elapsed/60f,
            launcher,world.build(293,368),drone.plans().size);
        check(pads==16&&elapsed<8200&&launcher!=null&&launcher.block==b("dp-peregrine"),"Player queue");
        var gun=(ItemTurretBuild)launcher;
        System.out.printf("BUILD ammo=%d oil=%.1f charge=%.4f%n",gun.totalAmmo,gun.sense(Liquids.oil),gun.sense(LAccess.progress));
        check(gun.senseObject(LAccess.currentAmmoType)==Items.titanium&&gun.totalAmmo>=13
            &&gun.sense(Liquids.oil)>0&&gun.sense(LAccess.progress)>0,"Actual anti-missile supply");
    }

    static void payday(){
        double start=val(371,5,"payments");
        for(int i=0;i<720;i++){
            step(1);
            if(val(371,5,"payments")>start)return;
        }
        throw new AssertionError("Missed district income");
    }
    static void income(){
        human(6);
        proc(369,4).enabled=false;
        step(180);
        Groups.unit.copy().each(u->{if(u.type==UnitTypes.flare)u.remove();});
        var stock=Team.get(6).core().items;
        var rare=it("dp-doralia");
        int copper=stock.get(Items.copper),ore=stock.get(rare),phase=stock.get(Items.phaseFabric);
        payday();
        check(stock.get(Items.copper)==copper+48&&stock.get(rare)==ore+34
            &&stock.get(Items.phaseFabric)==phase+1,"Starting income");
        var r=globe.regions.stream().filter(d->d.name().equals("新西兰")).findFirst().orElseThrow();
        check(world.build(r.x(),r.y()).team==Team.derelict,"District in use");
        var u=UnitTypes.zenith.spawn(Team.get(6),r.x()*8,r.y()*8);
        for(int j=0;j<730;j++){u.set(r.x()*8,r.y()*8);step(1);}
        check(world.build(r.x(),r.y()).team.id==6,"District not held");
        copper=stock.get(Items.copper);ore=stock.get(rare);phase=stock.get(Items.phaseFabric);
        payday();
        System.out.printf("INCOME cores=%d copper=%d ore=%d fabric=%d%n",Team.get(6).cores().size,
            stock.get(Items.copper)-copper,stock.get(rare)-ore,stock.get(Items.phaseFabric)-phase);
        check(stock.get(Items.copper)==copper+60&&stock.get(rare)==ore+68
            &&stock.get(Items.phaseFabric)==phase+2,"New district income");
    }

    static void signers(){
        var a=human(2);
        var b=human(16);
        var c=human(16);
        step(360);
        // A secondary core can sign for a country that has lost its capital switch.
        world.build(658,203).tile.setAir();
        place(636,226,Blocks.switchBlock,16).enabled=true;
        world.build(296,371).enabled=true;
        step(120);
        check(num(1,507)==1&&num(1,503)==0,"Fissile launcher must veto");
        well(2).tile.setAir();
        var heavy=place(325,250,b("dp-meridian"),2);
        step(120);
        check(num(1,507)==1&&num(1,503)==0,"Empty Meridian must veto");
        heavy.tile.setAir();
        b.unit(well(16).unit());
        step(200);
        check(num(1,507)==2&&num(1,505)==2&&num(1,503)==1,"Count countries once, including a turret pilot");
        step(2100);
        check(num(1,503)==2&&well(16).isValid()&&well(11).isValid(),"Retain human and AI defences");
        int waited=0;
        while(waited<4000&&well(16).team!=a.team()){step(1);waited++;}
        double reserve=well(16).sense(Liquids.oil);
        check(reserve>0 && waited<4000,"Transferred interceptor oil");
        step(4200-waited);
        check(well(16).team==a.team() && well(16).senseObject(LAccess.currentAmmoType)==Items.titanium
            && well(16).totalAmmo==25,"Transferred interceptor charge");
        System.out.printf("SIGNERS over=%s phase=%d teams=%d/%d/%d%n",state.gameOver,num(1,503),
            a.team().id,b.team().id,c.team().id);
        check(state.gameOver&&a.team()==b.team()&&b.team()==c.team(),"All ratifying pilots must win");
    }

    static void front(){
        human(2);
        var planner=proc(369,4);
        planner.enabled=false;
        proc(370,4).enabled=false;
        proc(371,4).enabled=false;
        proc(377,3).enabled=false;
        for(int id=1;id<=16;id++)if(id!=2&&id!=8)
            for(var c:Team.get(id).cores().copy())c.tile.setAir();
        step(120);
        check(num(1,506)==2&&scout(8)!=null,"Final duel");
        setCell(1,504,88800);
        setCell(3,188,state.tick);
        place(325,250,b("dp-meridian"),8);
        planner.enabled=true;
        step(720);
        check(num(3,68)==0,"Premature move away from a reloading battery");
        step(960);
        int goal=num(3,68);
        check(goal>0&&num(1,399+goal)==0,"One isolated battery cannot pin its own expedition forever");
        System.out.printf("FRONT new goal=%s%n",globe.regions.get(goal-1).name());
    }

    static void setCell(int id,int addr,double number){
        var key=new LVar("address");
        var value=new LVar("input");
        key.setnum(addr);
        value.setnum(number);
        ((MemoryBuild)world.build(368+id,3)).write(key,value);
    }

    static void lateGame(){
        // Two stranded industrial sites. No fresh ore, one paid scout and a recent launch.
        human(16);
        for(int id=2;id<16;id++)for(var core:Team.get(id).cores().copy())core.tile.setAir();
        place(106,229,b("dp-meridian"),1);
        place(123,247,b("dp-meridian"),1);
        var country=Team.get(1);
        // Do not carry a half-executed opening order into the late-game fixture.
        var orders=proc(369,4);
        orders.enabled=false;
        step(100);
        var u=scout(1);
        check(num(1,506)==2&&country.cores().size==3&&u!=null,"Late duel fixture");
        var base=country.core();
        base.items.set(it("dp-doralia"),0);
        setCell(1,504,125000);
        setCell(3,181,state.tick);
        setCell(3,61,0);
        u.set(base.x,base.y+4*8);
        u.vel.setZero();
        orders.enabled=true;
        step(300);
        System.out.printf("REGROUP clock=%d distance=%.1f order=%d%n",num(1,504),u.dst(base)/8,num(3,61));
        check(num(1,504)<126000&&num(3,61)==0&&u.within(base,10*8),"Scout left before the late deployment window");
        step(4300);
        System.out.printf("RESUPPLY age=%d owned=%d ore=%d unit=%.1f/%.1f order=%d%n",num(1,504),
            country.cores().size,base.items.get(it("dp-doralia")),u.x/8,u.y/8,num(3,61));
        check(country.cores().size>3&&base.items.get(it("dp-doralia"))>0,"Late AI failed to secure crystal income");
    }

    static void screening(int count){
        human(16);
        for(int id=2;id<16;id++)for(var core:Team.get(id).cores().copy())core.tile.setAir();
        world.tile(405,187).setBlock(Blocks.coreShard,Team.get(16));
        step(90);
        var defenses=new ArrayList<ItemTurretBuild>();
        defenses.add(well(16));
        if(count>=3){
            defenses.add((ItemTurretBuild)place(646,190,b("dp-peregrine"),16));
            defenses.add((ItemTurretBuild)place(673,190,b("dp-peregrine"),16));
        }
        for(var g:defenses){
            g.liquids.set(Liquids.oil,100);
            g.handleStack(Items.titanium,g.acceptStack(Items.titanium,25,g),g);
            g.reloadCounter=10800;
        }
        var gun=(ItemTurretBuild)place(520,240,b("dp-meridian"),1);
        gun.setProp(it("dp-crystal-thorium"),75);
        gun.liquids.set(content.liquid("dp-liquid-doralian"),100);
        gun.reloadCounter=3960;
        step(120);
        int selected=num(4,21);
        System.out.printf("SCREENS n=%d selected=%d defenders=%d%n",count,selected,defenses.size());
        check(selected==(count==1?658200:405187),"Misjudged Oblivion interception risk");
    }

    static void nativeVictory(){
        human(2);
        human(16);
        var attacker=Team.get(2);
        var enemy=Team.get(16);
        var winner=new Team[1];
        Cons<GameOverEvent> listener=e->winner[0]=e.winner;
        Events.on(GameOverEvent.class,listener);
        try{
            step(90);
            for(int i=1;i<=16;i++){
                var side=Team.get(i);
                for(var c:side.cores().copy())if(i!=2&&!(i==16&&c.block==Blocks.coreNucleus))c.tile.setAir();
                if(!globe.regions.get(i-1).armed())well(i).tile.setAir();
            }
            step(90);
            check(enemy.cores().size==1&&num(1,506)==2&&!state.gameOver,"Final sovereign core");
            var target=enemy.core();
            var guns=new ArrayList<ItemTurretBuild>();
            for(int i=0;i<4;i++){
                var gun=(ItemTurretBuild)place(513,182+i*11,b("dp-peregrine"),2);
                gun.handleStack(it("dp-crystal-thorium"),13,gun);
                gun.reloadCounter=10800;
                guns.add(gun);
            }
            for(int i=0;i<1100&&!state.gameOver;i++){
                for(var gun:guns){
                    gun.liquids.set(Liquids.oil,100);
                    gun.control(LAccess.shoot,target.tileX(),target.tileY(),1,0);
                }
                step(1);
            }
            int fired=guns.stream().mapToInt(g->g.totalShots).sum();
            System.out.printf("WIN fired=%d life=%.1f over=%s winner=%s left=%d%n",fired,target.health,state.gameOver,winner[0],enemy.cores().size);
            check(fired==4&&enemy.cores().isEmpty()&&!target.isValid()&&state.gameOver&&winner[0]==attacker,"Final strike");
        }finally{Events.remove(GameOverEvent.class,listener);}
    }
}

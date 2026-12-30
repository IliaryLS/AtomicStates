import arc.Events;
import arc.util.Time;
import mindustry.game.EventType.GameOverEvent;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.content.*;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import static mindustry.Vars.*;

/** Dedicated v160.8 simulation. Both sockets are bound by FirstStrikeLoopback. */
final class FirstStrikeHost extends FirstStrikeCheck {
    static final int tx=377,ty=415;
    static long started;
    static ItemTurretBuild shield,opening;
    static Building district;
    static boolean held,peace,coast,crossed,flown,defense,expiry;
    static int released,stable,lastGuard;
    static Unit tracked;
    static int firstShot,secondShot,finish;
    static Team winner;
    static int frame,first=-1,both=-1;

    static void listen(int port)throws Exception{
        peace=argv.length>3&&argv[3].equals("peace");
        coast=argv.length>3&&argv[3].equals("coast");
        defense=argv.length>3&&argv[3].equals("defense");
        expiry=argv.length>3&&argv[3].equals("expiry");
        logic.reset();
        load();
        if(expiry)loadFlight();
        netServer.init();
        netServer.assigner=(p,others)->Team.get(p.name.startsWith("Beta")?(coast?11:16):peace?6:coast?3:2);
        Events.on(GameOverEvent.class,e->{
            winner=e.winner;
            finish=frame;
            // The harness has no ServerControl UI. Report the engine's actual result to both peers.
            Call.updateGameOver(winner);
            System.out.printf("HOST victory=%d phase=%d frame=%d%n",winner.id,num(1,503),frame);
        });
        net.host(port);
        started=System.nanoTime();
        System.out.println("HOST ready 127.0.0.1 "+port);
    }
    // Keep this round stationary to measure only the terminal fuse and the
    // replication of the witness wall. Both players join the restored world.
    static final int witnessX=DefenseChecks.x/8,witnessY=DefenseChecks.y/8+10;
    static void loadFlight(){
        step(25);
        place(witnessX,witnessY,Blocks.copperWall,5);
        int id=DefenseChecks.fixed("dp-meridian-missile-oblivion").id;
        step(5000);
        ScenarioChecks.roundTrip();
        tracked=Groups.unit.getByID(id);
        check(tracked!=null&&((TimedKillc)tracked).time()==5000,"Flight lost on save");
        tracked.controller(new mindustry.ai.types.NoAI());
        tracked.vel.setZero();
        district=world.build(witnessX,witnessY);
    }
    static void expiryTest(){
        check(district.isValid()&&district.health==district.maxHealth&&DefenseChecks.flashes()==0,"Unexpected blast");
        if(tracked.isAdded()){
            if(tracked.disarmed&&released==0)released=(int)((TimedKillc)tracked).time();
            return;
        }
        check(both-first>120&&released>=7839&&released<7850&&((TimedKillc)tracked).time()==7850,"Missed expiry window");
        if(finish==0)finish=frame;
        if(frame-finish>300){
            System.out.printf("PASS HOST restored at 5000, safety=%d, expired at 7850 with intact wall%n",released);
            System.exit(0);
        }
    }
    static void duel(){
        // Prepare a two-country endgame at a real marked district. No other defence can mask
        // the one we are measuring. Do this only on the disposable server, after the late join.
        for(int id=1;id<=16;id++){
            var side=Team.get(id);
            for(var c:side.cores().copy())if(id!=2 && id!=16)c.tile.setNet(Blocks.air,Team.derelict,0);
            for(var g:side.data().getBuildings(b("dp-peregrine")).copy()){
                if(id!=2)g.tile.setNet(Blocks.air,Team.derelict,0);
            }
        }
        world.tile(tx,ty).setNet(Blocks.coreShard,Team.get(16),0);
        district=world.build(tx,ty);
        for(var c:Team.get(16).cores().copy())if(c!=district)c.tile.setNet(Blocks.air,Team.derelict,0);
        for(var u:Groups.unit.copy())if(u.type==UnitTypes.flare)u.kill();
        world.tile(358,390).setNet(b("dp-peregrine"),Team.get(16),0);
        shield=(ItemTurretBuild)world.build(358,390);
        shield.handleStack(Items.titanium,25,shield);
        shield.reloadCounter=well(2).reloadCounter=10800;
        check(well(2).totalShots==0&&district.health==district.maxHealth,"Unexpected initial damage");
    }
    static void combat(){
        var gun=well(2);
        if(shield.isValid()){
            shield.liquids.set(Liquids.oil,100);
            shield.handleStack(Items.titanium,shield.acceptStack(Items.titanium,13,shield),shield);
        }
        if(frame%120==0)System.out.printf("HOST pilot=%s aim=%.1f,%.1f shots=%d guard=%d hp=%.1f%n",
            gun.isControlled(),gun.targetPos.x/8,gun.targetPos.y/8,gun.totalShots,shield.totalShots,district.health);
        if(gun.totalShots==1&&firstShot==0)firstShot=frame;
        if(firstShot>0&&!held&&frame-firstShot>430){
            check(shield.totalShots==1&&district.isValid()&&district.health>district.maxHealth*.95,"First attack not intercepted");
            held=true;
            shield.tile.setNet(Blocks.air,Team.derelict,0);
            gun.reloadCounter=10800;
            System.out.println("HOST first salvo stopped, clearing test defence");
        }
        if(gun.totalShots==2&&secondShot==0)secondShot=frame;
        if(secondShot>0&&frame-secondShot==435){
            check(district.health<district.maxHealth*.95,"No damage from the unguarded attack");
            gun.reloadCounter=10800;
        }
    }
    static void crossing(){
        // No fixture or accelerated reload. The peers use an opening arsenal on the live map.
        var gun=opening;
        var pilot=Groups.player.find(p->p.team().id==11);
        if(pilot!=null&&!pilot.dead()){
            stable=pilot.x/8<200?stable+1:0;
            if(stable>=120)flown=true;
            if(frame%300==0)System.out.printf("COAST pilot=%.1f/%.1f travel=%s guard=%d firing=%s reload=%.2f%n",
                pilot.x/8,pilot.y/8,flown,shield.totalShots,gun.isShooting(),gun.sense(mindustry.logic.LAccess.progress));
        }
        if(gun.totalShots==1&&released==0){
            var u=Groups.unit.find(a->a.team.id==3&&a.type.name.equals("dp-peregrine-missile-requiem"));
            if(u!=null){
                tracked=u;
                released=num(1,504);
                firstShot=frame;
                check(gun.isControlled()&&released>=7200&&released<10800,"Natural hand-fired first shot");
                System.out.println("COAST manual launch age="+released/60f);
            }
        }
        if(tracked!=null&&tracked.isAdded()){
            if(tracked.x/8>520)crossed=true;
            if(frame%30==0)System.out.printf("COAST missile=%d %.1f/%.1f guard=%d%n",tracked.id,tracked.x/8,tracked.y/8,shield.totalShots);
        }
        if(released!=0&&frame-firstShot>=1080){
            check(flown&&crossed&&!tracked.isAdded(),"No two-way transit");
            System.out.printf("PASS HOST natural opening cross, guard=%d, end=%.1f/%.1f%n",shield.totalShots,tracked.x/8,tracked.y/8);
            System.exit(0);
        }
    }
    static DefenseChecks.Battery battery;
    static void airDefense(){
        int elapsed=frame-both;
        if(elapsed==120){
            battery=new DefenseChecks.Battery(4);
            tracked=DefenseChecks.Battery.approach();
        }
        if(elapsed>=120&&elapsed<620){
            battery.feed();
            check(DefenseChecks.flashes()==0,"Unexpected airburst in the defended pass");
        }
        if(elapsed==620){
            check(!tracked.isAdded()&&battery.wall.isValid()&&battery.fired()==4,"First round broke through");
            System.out.printf("HOST defended %.1f tiles from target, four Counterpoints%n",tracked.dst(battery.wall)/8);
            tracked=DefenseChecks.Battery.approach();
        }
        if(elapsed==840){
            check(tracked.isAdded()&&tracked.x>400*8,"Missing second round");
            tracked.damage(50000);
        }
        if(elapsed==850)check(!tracked.isAdded()&&DefenseChecks.flashes()==1,"No conventional airburst");
        if(elapsed==870){
            // Keep the light missile's sweeping laser out of this shield-only test.
            tracked=DefenseChecks.fixed("dp-peregrine-missile-photolysis");
            tracked.mounts[1].reload=100;
            DefenseChecks.incoming(0);
        }
        if(elapsed==930){
            check(!tracked.isAdded(),"Photolysis still in flight");
            check(DefenseChecks.bombs(tracked)==0,"Photolysis left a delayed bomb");
        }
        if(elapsed>=1140){
            System.out.println("PASS HOST four interceptors, one conventional airburst, no Photolysis bomb");
            System.exit(0);
        }
    }
    static void tick(){
        Time.delta=1;
        logic.update();
        netServer.update();
        frame++;
        if(frame%180==0)
            System.out.printf("HOST t=%d clients=%d players=%d votes=%d phase=%d age=%d alive=%d markers=%d%n",frame,Groups.player.size(),
                num(1,505),num(1,507),num(1,503),num(1,504),num(1,506),state.markers.size());
        if(first==-1&&num(1,505)>=1)first=frame;
        if(both==-1&&num(1,505)==2){
            both=frame;
            System.out.printf("HOST second join %d delay=%d%n",frame,both-first);
            if(coast){opening=well(3);shield=well(11);}
            else if(!peace&&!defense&&!expiry)duel();
        }
        if(expiry){expiryTest();return;}
        if(both>=0&&coast)crossing();
        if(peace&&num(1,503)==2&&well(16).isControlled())lastGuard=frame;
        if(both>=0&&defense)airDefense();
        else if(both>=0&&!peace&&!coast&&winner==null)combat();
        if(winner!=null&&frame-finish>210){
            check(both-first>120,"Expected staggered join");
            if(peace){
                check(winner.id==6&&num(1,503)==3&&val(372,4,"scrapped")>=8,"Missing peace");
                check(lastGuard>0&&finish-lastGuard<560&&well(16).team==winner,"Guard pilot or turret left behind");
                System.out.println("PASS HOST two votes, AI disarmament, pilot on a defence turret, shared victory");
            }else{
                check(winner.id==2&&held&&secondShot>firstShot&&!district.isValid(),"Missing victory after duel");
                System.out.println("PASS HOST late join, player control, interception, hit, last-core victory");
            }
            System.exit(0);
        }
        if(winner==null&&both>0&&frame-both>360&&Groups.player.size()<2&&!(coast&&released!=0)&&!(defense&&frame-both>=930))
            throw new AssertionError("Peer disconnected before completion");
        if((System.nanoTime()-started)>300_000_000_000L)throw new AssertionError("Match timeout");
    }
}

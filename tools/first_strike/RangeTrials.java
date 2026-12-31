import mindustry.content.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.logic.LAccess;
import mindustry.type.Item;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import static mindustry.Vars.*;

/** Launch from real turrets. No spawned substitute projectile, simulated detonation or forced hit. */
final class RangeTrials extends FirstStrikeCheck {
    static void flight(int x,int y,int tx,int ty,boolean manual,String ammo,String kind,boolean cross){
        flight(x,y,tx,ty,manual,ammo,kind,cross,0);
    }
    static void flight(int x,int y,int tx,int ty,boolean manual,String ammo,String kind,boolean cross,int dy){
        var source=(ItemTurretBuild)place(x,y,b("dp-peregrine"),16);
        if(dy!=0)check(world.build(tx,ty)==null,"Expected clear detonation point");
        var wall=place(tx,ty+dy,Blocks.copperWall,3);
        var team=Team.get(16);
        var unitType=content.unit("dp-peregrine-missile-"+kind);
        source.handleStack(it(ammo),13,source);
        source.reloadCounter=10800;
        var p=Player.create();
        p.team(team);
        if(manual)p.unit(source.unit());
        var pilot=source.unit();
        Unit round=null;
        int shot=0,wraps=0,arrived=0;
        float last=x,err=999;
        for(int i=1;i<=1280;i++){
            source.liquids.set(Liquids.oil,100);
            if(manual){
                pilot.aimX=tx*8;
                pilot.aimY=ty*8;
                pilot.isShooting=shot==0;
            }else if(shot==0)source.control(LAccess.shoot,tx,ty,1,0);
            step(1);
            if(round==null && source.totalShots>0){
                round=Groups.unit.find(u->u.team==team&&u.type==unitType);
                if(round!=null)shot=i;
            }
            if(round==null)continue;
            if(Math.abs(round.x/8-last)>300)wraps++;
            last=round.x/8;
            if(!round.isAdded()){
                err=round.dst(tx*8,ty*8)/8;
                arrived=i;
                break;
            }
        }
        step(40);
        System.out.printf("FIRE %s %s %d,%d to %d,%d flight=%d wraps=%d error=%.2f wall=%s launch=%d%n",
            manual?"pilot":"logic",kind+(dy!=0?"-open":""),x,y,tx,ty,arrived-shot,wraps,err,wall.isValid(),shot);
        boolean destroyed=!wall.isValid();
        if(manual)p.clearUnit();
        if(wall.isValid())wall.tile.setAir();
        if(source.isValid())source.tile.setAir();
        step(50);
        check(shot>0&&wraps==(cross?1:0)&&arrived>shot,"Live flight "+x+" "+kind);
        if(kind.equals("requiem"))check(destroyed&&err<3.6,"Pinpoint "+x+" "+y+" "+err);
        else check(err<2,"Off-course "+kind+" "+err);
    }
    static void retarget(){
        step(30);
        // The saved waypoint must not lock a live human's cursor.
        var gun=(ItemTurretBuild)place(408,325,b("dp-peregrine"),16);
        var first=place(515,325,Blocks.copperWall,3);
        var next=place(515,372,Blocks.copperWall,3);
        gun.handleStack(it("dp-crystal-thorium"),13,gun);
        gun.reloadCounter=10800;
        var p=Player.create();
        p.team(Team.get(16));
        p.unit(gun.unit());
        Unit missile=null;
        int shot=0;
        for(int i=1;i<=750;i++){
            gun.liquids.set(Liquids.oil,100);
            var pilot=gun.unit();
            pilot.aimX=515*8;
            pilot.aimY=(shot>0&&i-shot>=125?372:325)*8;
            pilot.isShooting=shot==0;
            step(1);
            if(gun.totalShots==1&&missile==null){
                missile=Groups.unit.find(u->u.team.id==16&&u.type.name.equals("dp-peregrine-missile-requiem"));
                if(missile!=null)shot=i;
            }
            if(missile!=null&&!missile.isAdded())break;
        }
        step(60);
        p.clearUnit();
        check(shot>0&&gun.totalShots==1,"No live control");
        System.out.printf("RETARGET first=%s second=%s end=%.2f/%.2f%n",first.isValid(),next.isValid(),
            missile.x/8,missile.y/8);
        check(first.isValid()&&!next.isValid()&&missile.dst(next)/8<3.6,"Cursor should supersede the saved waypoint");
    }
    static void oil(){
        // Keep a hostile building inside range and never order a shot.
        human(16);
        var gun=(ItemTurretBuild)place(408,325,b("dp-peregrine"),16);
        var wall=place(515,325,Blocks.copperWall,3);
        gun.handleStack(it("dp-crystal-thorium"),13,gun);
        for(int i=0;i<600;i++){
            gun.liquids.set(Liquids.water,100);
            step(1);
        }
        double dry=gun.sense(LAccess.progress);
        for(int i=0;i<600;i++){
            gun.liquids.set(Liquids.oil,100);
            step(1);
        }
        double wet=gun.sense(LAccess.progress);
        gun.reloadCounter=10800;
        for(int i=0;i<240;i++){
            gun.liquids.set(Liquids.oil,100);
            step(1);
        }
        System.out.printf("OIL water=%.4f oil=%.4f shots=%d%n",dry,wet,gun.totalShots);
        check(dry==0&&wet>.05&&wet<.1,"Oil required for reload");
        check(gun.totalShots==0 && wall.isValid(),"Uncommanded launch");
    }
    static void ranges(){
        step(50);
        String rq="dp-crystal-thorium";
        flight(408,325,515,325,true,rq,"requiem",false);
        flight(493,248,372,248,false,rq,"requiem",false);
        // No wall or unit at the cursor, only a witness six tiles off the trajectory.
        flight(406,305,501,305,true,rq,"requiem",false,6);
        flight(134,274,642,274,false,rq,"requiem",true,-6);
        flight(135,280,636,280,true,rq,"requiem",true);
        flight(616,271,113,272,false,rq,"requiem",true);
        flight(122,441,649,425,true,rq,"requiem",true);
        flight(668,425,144,442,false,rq,"requiem",true);
        flight(643,185,105,207,true,"dp-einsteinium","photolysis",true);
        flight(90,200,604,204,false,"dp-doralia","fractal",true);
    }
    static void corridor(boolean restore,boolean obstruction) throws Exception{
        step(80);
        int sx=396,y=415,to=541;
        var gun=(ItemTurretBuild)place(sx,y,b("dp-meridian"),16);
        var a=place(sx-4,y-2,b("dp-combustion-boiler"),16);
        var z=place(sx-4,y+1,b("dp-combustion-boiler"),16);
        place(440,y,Blocks.coreShard,0);
        var target=world.build(to,y);
        check(target.team.id==11&&target.block==Blocks.coreShard,"West coast district");
        if(obstruction)place(481,y,Blocks.copperWall,5);
        gun.setProp(it("dp-crystal-thorium"),75);
        gun.reloadCounter=2760;
        Unit round=null;
        var t=Team.get(16);
        for(int i=0;i<1200&&round==null;i++){
            a.items.set(Items.coal,4);
            z.items.set(Items.coal,4);
            gun.liquids.set(content.liquid("dp-liquid-doralian"),100);
            gun.control(LAccess.shoot,to,y,1,0);
            step(1);
            round=Groups.unit.find(u->u.team==t&&u.type==content.unit("dp-meridian-missile-oblivion"));
        }
        check(round!=null,"Missing heavy launch");
        int elapsed=0;
        boolean outside=false;
        while(round.isAdded()&&elapsed<1800){
            step(1);
            elapsed++;
            if(elapsed==368&&restore){
                int id=round.id;
                ScenarioChecks.roundTrip();
                round=Groups.unit.getByID(id);
                check(round!=null,"Lost travelling round");
            }
            if(round.x/8>to+5||round.x/8<sx-5)outside=true;
        }
        step(80);
        System.out.printf("CORRIDOR reload=%s wall=%s flight=%d x=%.1f y=%.1f overran=%s neutral=%s target=%s%n",
            restore,obstruction,elapsed,round.x/8,round.y/8,outside,world.build(440,y).team,world.build(to,y).team);
        int hit=obstruction?481:to;
        check(!round.isAdded()&&!outside&&Math.abs(round.x/8-hit)<2.5f,"Contact at the wrong place");
        check(world.build(440,y).team==Team.derelict&&world.build(to,y).team.id==(obstruction?11:0),
            "An empty core must not stop the round or become an offensive beachhead");
    }

    static void endgame(){
        step(20);
        for(int id:Globe.TEAMS)if(!globe.capital(id).armed())well(id).tile.setAir();
        int x=325,y=250;
        var t=Team.get(16);
        var gun=(ItemTurretBuild)place(x,y,b("dp-meridian"),16);
        var aim=place(616,250,Blocks.copperWall,5);
        var fluid=content.liquid("dp-liquid-doralian");
        Item fuel=it("dp-crystal-thorium");
        gun.setProp(fuel,75);
        System.out.printf("ENDGAME items=%s ammo=%d fuel=%d heat=%.1f oil=%.1f%n",gun.items,gun.totalAmmo,gun.items.get(fuel),gun.heatReq,gun.liquids.get(fluid));
        if(gun.totalAmmo==0)gun.handleStack(fuel,75,gun);
        for(int i=0;i<600;i++){gun.control(LAccess.shoot,616,250,1,0);step(1);}
        check(gun.totalShots==0&&gun.reloadCounter==0,"Dry launch");
        var a=place(x-4,y-2,b("dp-combustion-boiler"),16);
        var c=place(x-4,y+1,b("dp-combustion-boiler"),16);
        Unit round=null;
        int launch=-1;
        for(int i=0;i<20800;i++){
            if(i%40==0){
                a.items.set(Items.coal,4);
                c.items.set(Items.coal,4);
                if(i>=600)gun.liquids.set(fluid,100);
            }
            if(launch<0)gun.control(LAccess.shoot,616,250,1,0);
            step(1);
            if(i==599||i==900||i%4000==0)System.out.printf("ENDGAME t=%d heat=%.2f charge=%.4f fluid=%.1f ammo=%d%n",i,gun.heatReq,gun.sense(LAccess.progress),gun.liquids.get(fluid),gun.totalAmmo);
            if(gun.totalShots>0&&round==null){
                round=Groups.unit.find(u->u.team==t&&u.type==content.unit("dp-meridian-missile-oblivion"));
                if(round!=null)launch=i;
            }
            if(round!=null && (i-launch)%250==0)
                System.out.printf("ENDGAME t=%d @%.1f,%.1f aim=%.1f/%.1f%n",i,round.x/8,round.y/8,gun.unit().aimX/8,gun.unit().aimY/8);
            if(round!=null&&!round.isAdded()){
                System.out.printf("ENDGAME launched=%d arrived=%d error=%.2f%n",launch,i,round.dst(aim)/8);
                break;
            }
        }
        step(120);
        System.out.println("ENDGAME wall="+aim.isValid()+" ammo="+gun.totalAmmo+" shots="+gun.totalShots);
        check(launch>0&&!aim.isValid(),"Meridian must launch once supplied and destroy its target");
    }
}

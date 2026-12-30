import arc.math.Angles;
import mindustry.ai.types.NoAI;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.logic.LAccess;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import mindustry.gen.*;
import static mindustry.Vars.*;

/** Exercise the two upstream defense changes after the map CP has been applied. */
final class DefenseChecks extends FirstStrikeCheck {
    static final int x=450*8, y=305*8;
    static final Team attacker=Team.get(16), defender=Team.get(5);

    static Unit fixed(String id){
        var round=content.unit(id).spawn(attacker,x,y);
        round.controller(new NoAI());
        round.vel.setZero();
        round.rotation=0;
        return round;
    }

    static Unit incoming(int angle){
        var type=content.unit("dp-peregrine-missile-counterpoint");
        var unit=type.spawn(defender,x+Angles.trnsx(angle,330),y+Angles.trnsy(angle,330));
        unit.rotation=angle+180;
        check(unit.isMissile()&&!type.targetGround&&type.homingDelay==0,"Unguided or unabsorbable Counterpoint");
        return unit;
    }

    static int flashes(){
        return Groups.unit.count(u->u.type==content.unit("dp-meridian-oblivion-flash"));
    }

    // Fire with real fluid and heat consumers. Prefill the test silo to
    // isolate the transit rather than measuring the entire production cycle.
    static void crossWarhead(boolean heavy,boolean save,boolean removeTarget){
        state.tick=7000; // the long flight spans the 13-bit clock rollover
        step(30);
        int from=78,y=191,to=663;
        var gun=(ItemTurretBuild)place(from,y,b(heavy?"dp-meridian":"dp-peregrine"),16);
        var target=place(to,y,Blocks.copperWall,5);
        var type=content.unit(heavy?"dp-meridian-missile-oblivion":"dp-peregrine-missile-photolysis");
        var fuel=it(heavy?"dp-crystal-thorium":"dp-einsteinium");
        var fluid=heavy?content.liquid("dp-liquid-doralian"):Liquids.oil;
        Building left=null,right=null;
        if(heavy){
            left=place(from-4,y-2,b("dp-combustion-boiler"),16);
            right=place(from-4,y+1,b("dp-combustion-boiler"),16);
        }
        gun.handleStack(fuel,heavy?75:13,gun);
        gun.reloadCounter=heavy?2760:10800;
        for(int i=0;i<5500;i++){
            if(heavy){
                left.items.set(Items.coal,4);
                right.items.set(Items.coal,4);
            }
            gun.liquids.set(fluid,100);
            if(gun.totalShots==0)gun.control(LAccess.shoot,to,y,1,0);
            step(1);
            if(num(8,0)>0)break;
        }
        step(25);
        var u=Groups.unit.find(v->v.team.id==16&&v.type==type);
        check(u!=null&&gun.totalShots==1&&num(8,0)==1,"Missing round at entry");
        int id=u.id;
        double flag=u.flag;
        String name=u.type.name;
        if(removeTarget)target.tile.setAir();
        if(save)ScenarioChecks.roundTrip();
        var restored=Groups.unit.find(v->v.team.id==16&&v.type.name.equals(name));
        check(restored!=null&&restored.id==id&&restored.flag==flag,"Round lost at save");
        int release=-1,impact=0,flashCount=0;
        double safeAt=-1;
        if(heavy)check(restored.type.immunities.contains(StatusEffects.disarmed),"Upstream immunity");
        for(int i=0;i<(removeTarget?7900:1400)&&restored.isAdded();i++){
            step(1);
            if(num(8,0)==0&&release==-1)release=i;
            if(restored.disarmed&&safeAt<0)safeAt=((TimedKillc)restored).time();
            impact=i;
        }
        for(int i=0;i<156;i++){step(1);flashCount=Math.max(flashCount,flashes());}
        double err=restored.dst(to*8,y*8)/8;
        System.out.printf("PASSAGE %s save=%s removed=%s release=%d impact=%d err=%.2f safe=%.0f flashes=%d%n",
            name,save,removeTarget,release,impact,err,safeAt,flashCount);
        check(release>=88&&release<=103&&val(381,4,"rounds")==1,"Transit after save");
        check(!restored.isAdded()&&world.build(to,y)==null,"Target at end of transit");
        if(removeTarget){
            check(safeAt>=7839&&safeAt<7850&&impact>7100,"Missing or premature safety catch");
            if(save)check(err>100,"Restored contact round stalled at the absent target");
        }else check(err<2&&safeAt<0,"Missed target or prematurely disarmed");
        check(flashCount==(heavy&&!removeTarget?1:0),"Unexpected number of explosions");
    }

    static void lateSave(){
        // Reproduce #263's save at tick 7600. Two identical local rounds
        // sit next to enemy walls. Shoot one before the final safety window.
        step(25);
        String name="dp-meridian-missile-oblivion";
        int[] ids=new int[2];
        Unit[] rounds=new Unit[2];
        for(int i=0;i<2;i++){
            int cx=x/8+60*i;
            place(cx,y/8+10,Blocks.copperWall,5);
            var u=fixed(name);
            u.set(cx*8,y);
            ids[i]=u.id;
        }
        step(7600);
        ScenarioChecks.roundTrip();
        for(int i=0;i<2;i++){
            var u=rounds[i]=Groups.unit.getByID(ids[i]);
            check(u!=null&&u.type.name.equals(name)&&((TimedKillc)u).time()==7600,"Late save lifetime");
            u.controller(new NoAI());
            u.vel.setZero();
        }
        step(200);
        check(!rounds[0].disarmed&&!rounds[1].disarmed,"Premature safety catch");
        rounds[0].damage(50000);
        step(16);
        check(!rounds[0].isAdded()&&flashes()==1&&world.build(x/8,y/8+10)==null,"Live warhead failed to burst");
        int firstFlash=Groups.unit.find(u->u.type==content.unit("dp-meridian-oblivion-flash")).id;
        var wall=world.build(x/8+60,y/8+10);
        check(wall!=null&&wall.health==wall.maxHealth,"Missing control wall");
        int safe=-1;
        for(int j=0;j<50;j++){
            step(1);
            if(rounds[1].disarmed&&safe<0)safe=(int)((TimedKillc)rounds[1]).time();
        }
        System.out.printf("EXPIRY save=7600 hit=7800 safe=%d lifetime=%.0f wall=%s flashes=%d%n",
            safe,((TimedKillc)rounds[1]).time(),wall.isValid(),flashes());
        check(safe>=7839&&safe<7850&&!rounds[1].isAdded()&&((TimedKillc)rounds[1]).time()==7850,"Safety window");
        check(wall.isValid()&&wall.health==wall.maxHealth&&flashes()==1&&Groups.unit.getByID(firstFlash)!=null,
            "Unexpected second explosion at expiry after reload");
        // The first cue lives through its 239-tick shock wave.
        step(216);
        check(flashes()==0,"Oblivion cue survived its own wave");
    }

    static void arc(int angle,int blocked){
        // Fix the sector and let each real interceptor travel to the same point.
        var target=fixed("dp-meridian-missile-oblivion");
        int inner=0,outer=0;
        for(var a:target.abilities)if(a instanceof ShieldArcAbility s){
            if(s.max==800&&s.radius==15&&s.missileUnitMultiplier==.22f)inner++;
            if(s.max==800&&s.radius==100&&s.missileUnitMultiplier==2)outer++;
        }
        check(inner==3&&outer==3,"Oblivion shield layout");
        for(int n=1;n<=blocked+1;n++){
            var ti=incoming(angle);
            step(60);
            System.out.printf("ARC angle=%d n=%d ti=%s target=%s hp=%.0f flashes=%d%n",
                angle,n,ti.isAdded(),target.isAdded(),target.health,flashes());
            if(n<=blocked)check(!ti.isAdded()&&target.isAdded()&&target.health==target.type.health,"Arc "+angle+" shot "+n);
            else check(!target.isAdded(),"Failed to stop Oblivion");
            check(flashes()==0,"Arc absorption triggered a nuclear explosion");
            if(ti.isAdded())ti.remove();
        }
    }

    /** Field trial on the open Pacific. Only the map WPs aim and fire the titanium guns. */
    static final class Battery {
        static final int cx=530,cy=291;
        final ItemTurretBuild[] guns;
        final Building wall;
        Battery(int count){
            wall=install(cx,cy,Blocks.copperWall);
            guns=new ItemTurretBuild[count];
            for(int j=0;j<count;j++){
                int dy=(j%2==0?1:-1)*(5+j/2*5);
                var g=guns[j]=(ItemTurretBuild)install(cx-22,cy+dy,b("dp-peregrine"));
                g.handleStack(Items.titanium,25,g);
                g.reloadCounter=10800;
            }
        }
        static Building install(int x,int y,mindustry.world.Block block){
            if(!net.server())return place(x,y,block,defender.id);
            check(world.tile(x,y).block()==Blocks.air,"Occupied battery site");
            world.tile(x,y).setNet(block,defender,0);
            return world.build(x,y);
        }
        static Unit approach(){
            var heavy=content.unit("dp-meridian-missile-oblivion").spawn(attacker,(cx-160)*8,cy*8);
            ((TimedKillc)heavy).time(heavy.type.missileAccelTime+1);
            heavy.rotation=0;
            heavy.vel.set(heavy.type.speed,0);
            return heavy;
        }
        void feed(){
            for(var g:guns){
                g.liquids.set(Liquids.oil,100);
                g.handleStack(Items.titanium,g.acceptStack(Items.titanium,13,g),g);
            }
        }
        int fired(){
            int shots=0;
            for(var g:guns)shots+=g.totalShots;
            return shots;
        }
    }

    static void battery(int count){
        step(45);
        var site=new Battery(count);
        var heavy=Battery.approach();
        int first=-1;
        for(int t=0;t<700&&heavy.isAdded();t++){
            site.feed();
            step(1);
            if(first==-1&&site.fired()>0)first=t;
        }
        step(12);
        System.out.printf("BATTERY n=%d fired=%d first=%d removed=%s wall=%s distance=%.1f flashes=%d%n",
            count,site.fired(),first,!heavy.isAdded(),site.wall.isValid(),heavy.dst(site.wall)/8,flashes());
        check(site.fired()==count&&!heavy.isAdded(),"Battery failed to engage");
        boolean stopped=count>=4;
        check(stopped==site.wall.isValid()&&flashes()==(stopped?0:1),"Unexpected end of the fixed approach");
    }

    static int bombs(Unit round){
        // The Antarctic range can have a live bomb of exactly the same type.
        var bomb=round.type.weapons.first().bullet;
        return Groups.bullet.count(b->b.type==bomb&&b.team==round.team);
    }

    // Same battery, live Photolysis launched by an actual Peregrine.
    // Do not touch its laser timing or status effects. Observe for longer
    // than the delayed bomb's lifetime after the missile has disappeared.
    static void beamField(int count){
        step(45);
        var site=new Battery(count);
        var kind=content.unit("dp-peregrine-missile-photolysis");
        var gun=(ItemTurretBuild)place(Battery.cx-160,Battery.cy,b("dp-peregrine"),attacker.id);
        gun.handleStack(it("dp-einsteinium"),13,gun);
        gun.reloadCounter=10800;
        Unit round=null;
        int beams=0,ended=-1,bombCount=0;
        for(int i=0;i<1280;i++){
            site.feed();
            gun.liquids.set(Liquids.oil,100);
            if(gun.totalShots==0)gun.control(LAccess.shoot,Battery.cx,Battery.cy,1,0);
            step(1);
            if(round==null)round=Groups.unit.find(u->u.team==attacker&&u.type==kind);
            if(round==null)continue;
            if(round.isAdded()){
                beams=Math.max(beams,round.mounts[1].totalShots);
            }else{
                if(ended<0)ended=i;
                bombCount=Math.max(bombCount,bombs(round));
                if(i-ended>kind.weapons.first().bullet.lifetime+20)break;
            }
        }
        check(gun.totalShots==1&&round!=null&&ended>=0&&beams>0,"No live Photolysis passage");
        System.out.printf("BEAM n=%d shots=%d beams=%d dist=%.1f bomb=%d wall=%s%n",
            count,site.fired(),beams,round.dst(site.wall)/8,bombCount,site.wall.isValid());
        check(site.fired()==count&&site.wall.isValid()==(count>0),"Unexpected Photolysis approach");
        check(bombCount==(count==0?1:0),"Photolysis delayed bomb");
    }

    static void defense(){
        step(20);
        arc(0,3);
        arc(45,2);
        var light=fixed("dp-peregrine-missile-photolysis");
        int arcs=0;
        for(var a:light.abilities)if(a instanceof ShieldArcAbility s){
            if(s.max==240&&s.radius==20&&s.width==8&&s.angle==160&&s.chanceDeflect==.8f&&
              !s.whenShooting&&!s.pushUnits&&s.missileUnitMultiplier==-1)arcs++;
        }
        var laser=light.type.weapons.get(1).bullet;
        check(arcs==1&&light.type.targetable&&laser.damage==540&&laser.shieldDamageMultiplier==5,"Photolysis protection or beam");
        // Isolate the two shields from the random sweeping laser for this collision.
        light.mounts[1].reload=100;
        var ti=incoming(0);
        step(50);
        float shield=0;
        for(var a:ti.abilities)if(a instanceof ShieldArcAbility s)shield=s.data;
        System.out.printf("LIGHT removed=%s tiShield=%.1f bombs=%d%n",!light.isAdded(),shield,bombs(light));
        check(!light.isAdded()&&ti.isAdded()&&shield>=1900&&shield<2200,"Photolysis not absorbed");
        check(bombs(light)==0,"Delayed blast on interception");
        ti.remove();
        light=fixed("dp-peregrine-missile-photolysis");
        step(2);
        light.damage(50000);
        step(2);
        check(!light.isAdded()&&bombs(light)==1,"No bomb after conventional kill");
        var other=light.type.spawn(Team.get(226),470*8,180*8);
        other.damage(50000);
        step(2);
        check(bombs(light)==1&&bombs(other)==1,"Training and field bomb counts interfered");
        step(130);
        var heavy=fixed("dp-meridian-missile-oblivion");
        step(2);
        var aa=new BasicBulletType(8,50000);
        aa.absorbable=aa.collidesGround=false;
        aa.create(null,defender,heavy.x,heavy.y+24,270);
        step(15);
        check(!heavy.isAdded()&&flashes()==1,"Expected one airburst after a conventional kill");
        var signal=Groups.unit.find(u->u.type==content.unit("dp-meridian-oblivion-flash"));
        check(signal.within(x,y,8),"Explosion point");
        System.out.println("AIRBURST light=1 heavy=1");
    }
}

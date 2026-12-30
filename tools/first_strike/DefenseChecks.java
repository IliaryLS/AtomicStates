import arc.math.Angles;
import mindustry.ai.types.NoAI;
import mindustry.entities.abilities.ShieldArcAbility;
import mindustry.entities.bullet.BasicBulletType;
import mindustry.content.*;
import mindustry.game.Team;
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
        var bomb=light.type.weapons.first().bullet;
        System.out.printf("LIGHT removed=%s tiShield=%.1f bombs=%d%n",!light.isAdded(),shield,Groups.bullet.count(b->b.type==bomb));
        check(!light.isAdded()&&ti.isAdded()&&shield>=1900&&shield<2200,"Photolysis not absorbed");
        check(!Groups.bullet.contains(b->b.type==bomb),"Delayed blast on interception");
        ti.remove();
        light=fixed("dp-peregrine-missile-photolysis");
        step(2);
        light.damage(50000);
        step(2);
        check(!light.isAdded()&&Groups.bullet.count(b->b.type==bomb)==1,"No bomb after conventional kill");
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

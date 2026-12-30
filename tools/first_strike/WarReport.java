import java.util.StringJoiner;
import mindustry.content.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.logic.LAccess;
import mindustry.world.blocks.defense.turrets.ItemTurret.ItemTurretBuild;
import static mindustry.Vars.*;

final class WarReport extends FirstStrikeCheck {
    record Flight(Unit round, float x, float y, Building target, int tick){}
    static final java.util.HashMap<Integer,Flight> air=new java.util.HashMap<>();
    static void trace(){
        for(var u:Groups.unit){
            if(!u.type.name.equals("dp-meridian-missile-oblivion")||air.containsKey(u.id))continue;
            if(!(u.controller() instanceof mindustry.ai.types.MissileAI ai) || ai.shooter==null)continue;
            float x=ai.shooter.aimX,y=ai.shooter.aimY;
            air.put(u.id,new Flight(u,x,y,world.buildWorld(x,y),(int)state.tick));
        }
        air.values().removeIf(f->{
            var u=f.round;
            if(u.isAdded())return false;
            String target=f.target==null?"-":f.target.team.id+" "+f.target.block+" ("+Math.round(f.target.health)+")";
            System.out.printf("BURN %.1f side=%d aim %.1f/%.1f %s end %.1f/%.1f d=%.1f time=%.1f health=%.1f%n",state.tick/60,u.team.id,
                f.x/8,f.y/8,target,u.x/8,u.y/8,u.dst(f.x,f.y)/8,(state.tick-f.tick)/60,u.health);
            return true;
        });
    }
    static void report(){
        for(int id=1;id<=16;id++){
            var t=Team.get(id);
            if(t.core()==null)continue;
            var stock=t.core().items;
            var sites=new StringJoiner(" ");
            for(var c:t.cores())sites.add(spot(c)+"("+Math.round(c.health)+")");
            var guns=new StringJoiner(" ");
            for(var block:new String[]{"dp-peregrine","dp-meridian"}){
                for(var structure:t.data().getBuildings(b(block))){
                    var g=(ItemTurretBuild)structure;
                    boolean heavy=block.equals("dp-meridian");
                    String kind=heavy?"M":g.senseObject(LAccess.currentAmmoType)==Items.titanium?"D":"A";
                    int nearest=1000;
                    for(int j=1;j<=16;j++)if(j!=id){
                        for(var c:Team.get(j).cores()){
                            double dx=Math.abs(c.x-g.x)/8;
                            double arc=Globe.width(c.y/8)+Globe.width(g.y/8)-6-dx;
                            nearest=Math.min(nearest,(int)Math.hypot(Math.min(arc,dx),(c.y-g.y)/8));
                        }
                    }
                    guns.add(kind+spot(g)+":"+nearest+"d/"+g.totalAmmo+"a/"+(int)(g.sense(LAccess.progress)*100)+"%/"+g.totalShots+"s"+
                        (heavy?" fluid="+(int)g.liquids.get(content.liquid("dp-liquid-doralian"))+" heat="+g.heatReq+" Es="+stock.get(it("dp-einsteinium")):""));
                }
            }
            int order=num(3,60+id);
            String craft="";
            for(var u:t.data().units)if(u.type==UnitTypes.flare)craft+=" "+Math.round(u.x/8)+"/"+Math.round(u.y/8)+"#"+(int)u.flag+" "+u.controller().getClass().getSimpleName()+" since="+(int)((num(1,504)-num(3,140+id))/60)+"s";
            System.out.printf("LAST %.0fs %d core[%s] gun[%s] coal=%d fuel=%d rare=%d silicon=%d plast=%d last=%ds pilot=%s goal=%s%n",
                state.tick/60,id,sites,guns,stock.get(Items.coal),stock.get(it("dp-crystal-thorium")),stock.get(it("dp-doralia")),
                stock.get(Items.silicon),stock.get(Items.plastanium),((int)state.tick-num(3,180+id))/60,craft,
                order>0?globe.regions.get(order-1).name():"-");
        }
    }
    static String spot(Building g){return g.tileX()+"/"+g.tileY();}
}

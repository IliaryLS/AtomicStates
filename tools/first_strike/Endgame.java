import java.io.IOException;
import java.util.*;
import mindustry.content.Blocks;
import mindustry.world.Block;
import static mindustry.Vars.*;

/** One optional late-game AI construction plan. All heat and liquid production is physical.
 * Every consumer is fed from real stock. The generator checks both the footprint and costs. */
final class Endgame extends FirstStrike {
    static final String gun="dp-meridian", boiler="dp-combustion-boiler", melter="dp-doralian-melter";
    record Part(int x,int y,String id,int rotation){}
    static final List<Part> parts=List.of(
        new Part(0,0,gun,0),
        new Part(-4,-2,boiler,0),new Part(-4,1,boiler,0),
        new Part(0,3,melter,0), new Part(-2,3,boiler,0),new Part(2,3,boiler,2),new Part(0,5,boiler,3),
        new Part(0,-4,melter,0),new Part(-2,-4,boiler,0),new Part(2,-4,boiler,2),new Part(0,-6,boiler,1),
        new Part(3,0,melter,0), new Part(3,-2,boiler,1),new Part(4,2,boiler,3),new Part(5,0,boiler,2)
    );
    static List<int[]> footprint(){
        var cells=new ArrayList<int[]>();
        var seen=new HashSet<Integer>();
        for(var part:parts){
            int size=b(part.id).size;
            for(int i=0;i<size;i++)for(int j=0;j<size;j++){
                int x=part.x+i-(size-1)/2,y=part.y+j-(size-1)/2;
                check(seen.add(1000*x+y),"Overlap in Meridian supply plan "+part);
                cells.add(new int[]{x,y});
            }
        }
        return cells;
    }
    static int site(Globe.Region r,List<int[]> cells){
        // Pick a dry site away from other bases. Never clear a block or place a floating boiler.
        int best=999,key=0;
        for(int i=-16;i<=16;i++)for(int j=-16;j<=16;j++){
            int d=i*i+j*j;
            if(d>=best||d<169||d>260)continue;
            int x=r.x()+i,y=r.y()+j;
            if(y<151||y>488||Math.abs(x-375)>Globe.width(y)-12)continue;
            if(globe.regions.stream().anyMatch(q->q!=r&&Math.hypot(x-q.x(),y-q.y())<Math.sqrt(d)+4))continue;
            boolean ok=true;
            for(var v:cells){
                var tile=world.tile(x+v[0],y+v[1]);
                if(tile==null || tile.floor().isLiquid || tile.block()!=Blocks.air){ok=false;break;}
            }
            if(ok){key=x*1000+y;best=d;}
        }
        return key;
    }
    static String col(int v){return "col"+(v+7);}
    static String row(int v){return "row"+(v+7);}
    static String indices(){
        var s=new StringBuilder();
        for(int i=-6;i<=6;i++)s.append("op add "+col(i)+" x "+i+"\nop add "+row(i)+" y "+i+"\n");
        return s.toString();
    }
    static String construct()throws IOException{
        var empty=new StringBuilder();
        var build=new StringBuilder();
        var blocks=new ArrayList<Block>();
        for(var v:footprint())empty.append("getblock block test "+col(v[0])+" "+row(v[1])+"\njump search notEqual test @air\n");
        for(var p:parts){
            blocks.add(b(p.id));
            build.append("setblock block @"+p.id+" "+col(p.x)+" "+row(p.y)+" t "+p.rotation+"\n");
        }
        return Programs.file("commission").replace("__INDICES__",indices()).replace("__EMPTY__",empty)
            .replace("__BILL__",Programs.bill(blocks)).replace("__BUILD__",build);
    }
    static String upkeep()throws IOException{
        var services=new StringBuilder();
        int index=0;
        for(var p:parts){
            String next="part"+index++;
            services.append("getblock building unit "+col(p.x)+" "+row(p.y)+"\nsensor kind unit @type\n"+
                "jump "+next+" notEqual kind @"+p.id+"\nsensor side unit @team\njump "+next+" notEqual side t\n");
            if(p.id.equals(boiler))serve(services,"coal",2);
            if(p.id.equals(melter)){
                serve(services,"dp-doralia",6);
                serve(services,"dp-einsteinium",2);
            }
            if(p.id.equals(gun))serve(services,"dp-crystal-thorium",75);
            services.append(next+":\n");
        }
        return Programs.file("upkeep").replace("__INDICES__",indices()).replace("__SERVICES__",services);
    }
    static void serve(StringBuilder s,String id,int need){
        s.append("set item @"+it(id).name+"\nset capacity "+need+"\nop add ret @counter 1\njump replenish always 0 0\n");
    }
}

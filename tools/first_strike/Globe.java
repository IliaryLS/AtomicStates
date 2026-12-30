import java.awt.geom.Path2D;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import mindustry.world.Block;
import mindustry.world.Tile;
import static mindustry.Vars.*;
import static mindustry.content.Blocks.*;

/** Pacific-centred projection. The coast outline and the province table have separate jobs.
 * The table also drives the capture processor, the map key, and the opening arsenals. */
final class Globe {
    static final int W=750, H=560, CX=375, CY=280, A=362, B=270;
    record Region(int x, int y, int start, int industry, String name){
        int team(){return Math.abs(start);}
        boolean capital(){return start>0;}
        int radius(){return capital()?2:1;}
        int key(){return 1000*x+y;}
        boolean armed(){return capital() && (team()==1 || team()==2 || team()==3 || team()==4 ||
            team()==5 || team()==7 || team()==8 || team()==10);}
    }
    final List<Region> regions = new ArrayList<>();
    final Path2D.Double land = new Path2D.Double(Path2D.WIND_NON_ZERO);
    final Path2D.Double lakes = new Path2D.Double(Path2D.WIND_NON_ZERO);
    final boolean[][] solid = new boolean[W][H];
    // Team.neoplastic (6) ignores the engine's per-type unit cap. Keep the same
    // capital order and give that country an ordinary PvP team instead.
    static final int[] TEAMS={1,2,3,4,5,17,7,8,9,10,11,12,13,14,15,16};
    Region capital(int team){
        for(int i=0;i<TEAMS.length;i++)if(TEAMS[i]==team)return regions.get(i);
        throw new IllegalArgumentException("No country "+team);
    }

    Globe() throws IOException {
        for(String line : Files.readAllLines(Path.of("tools/first_strike/regions.tsv"))){
            if(line.isBlank() || line.startsWith("#")) continue;
            String[] f=line.strip().split("\\s+");
            var r=new Region(Integer.parseInt(f[0]),Integer.parseInt(f[1]),Integer.parseInt(f[2]),
                Integer.parseInt(f[3]),f[4]);
            if(r.capital() && r.team()!=TEAMS[regions.size()]) throw new IOException("Capital order "+r);
            if(Math.abs(r.x-CX)+15>width(r.y) || regions.size()>=100) throw new IOException("Rim "+r);
            for(var other : regions) if(Math.hypot(other.x-r.x,other.y-r.y)<23)
                throw new IOException("District overlap "+r+" "+other);
            regions.add(r);
            if(r.start()<0)capital(r.team());
        }
        // West Eurasia, Scandinavian peninsula, Siberia, coast of Asia and the subcontinent.
        shape(land, 44,375, 62,376, 75,383, 71,393, 84,403, 97,401, 106,413, 101,431,
            132,458, 151,459, 156,436, 183,443, 200,464, 210,443, 219,466, 231,466, 238,449,
            266,470, 299,474, 309,463, 325,466, 335,451, 369,463, 400,449, 414,433,
            391,434, 385,410, 367,397, 362,424, 342,413, 332,394, 349,379, 340,357,
            331,364, 318,383, 314,356, 294,325, 283,322, 296,295, 281,290, 270,319,
            267,295, 273,277, 260,287, 258,317, 246,320, 240,308, 228,299, 211,336,
            189,342, 184,321, 160,299, 141,334, 156,343, 138,347, 121,350, 126,371,
            107,366, 101,376, 89,357, 78,376, 65,365, 52,357);
        shape(land, 69,403, 76,426, 85,431, 90,407, 81,398);
        shape(land, 351,346, 362,365, 369,383, 378,382, 372,355, 359,341);
        shape(lakes, 111,366, 123,375, 149,376, 158,365, 136,363, 127,367);
        shape(lakes, 181,395, 190,392, 187,365, 177,372);
        shape(lakes, 100,417, 113,421, 116,403, 108,409);
        shape(lakes, 261,410, 278,420, 287,415, 266,405);
        // Africa, Red Sea, Indian Ocean.
        shape(land, 36,305, 39,328, 56,348, 94,356, 111,345, 135,343, 147,318,
            159,295, 180,295, 151,268, 151,242, 124,211, 107,210, 89,256,
            96,282, 84,295, 54,292);
        shape(land, 158,216, 157,236, 169,249, 174,229, 165,215);
        shape(lakes, 115,262, 122,278, 127,274, 124,261);
        // Indonesia, the Philippines, Australia and the two islands of New Zealand.
        shape(land, 260,290, 278,279, 302,267, 323,266, 322,257, 283,263);
        shape(land, 294,294, 308,302, 321,281, 307,270, 293,281);
        shape(land, 329,279, 341,293, 358,280, 342,266);
        shape(land, 349,325, 362,309, 355,293, 346,304);
        shape(land, 371,273, 392,278, 418,258, 396,252);
        shape(land, 300,204, 306,226, 328,235, 342,250, 362,247, 368,237, 379,258,
            394,215, 376,189, 354,186, 345,205, 318,200);
        shape(land, 355,180, 368,181, 361,173);
        shape(land, 410,208, 417,195, 407,182, 404,198);
        shape(land, 405,183, 399,172, 384,163, 393,180);
        // North America, Arctic archipelago, Caribbean. Open Pacific, no relay chain.
        shape(land, 452,428, 477,453, 516,460, 555,455, 575,470, 577,448, 603,442,
            618,467, 645,440, 643,422, 670,415, 692,384, 670,379, 647,366,
            640,342, 631,328, 622,352, 602,346, 590,330, 610,321, 623,334,
            624,317, 605,299, 627,290, 613,284, 583,312, 553,347, 546,341,
            540,377, 528,400, 540,421, 511,440, 493,429, 480,438);
        shape(land, 460,459, 452,477, 473,491, 482,478, 474,464);
        shape(land, 547,477, 566,493, 581,483, 567,465);
        shape(land, 599,478, 609,491, 617,482, 616,471);
        shape(land, 627,325, 640,329, 664,320, 653,314);
        shape(lakes, 585,465, 610,449, 594,424, 581,426, 578,439);
        shape(lakes, 602,391, 618,405, 629,396, 648,400, 639,390, 621,393, 618,379, 610,390);
        // South America.
        shape(land, 610,286, 639,304, 667,313, 688,300, 712,287, 715,266, 697,240,
            689,223, 672,207, 674,197, 658,185, 662,161, 646,153, 633,189, 628,232, 607,263);
        shape(lakes, 653,251, 657,237, 661,232, 662,247);
    }

    static void shape(Path2D.Double p,int... xy){
        // Keep orientation consistent so overlapping coastal contours join.
        long area=0;
        for(int i=0;i<xy.length;i+=2){
            int j=(i+2)%xy.length;
            area+=(long)xy[i]*xy[j+1]-(long)xy[j]*xy[i+1];
        }
        int step=area>0?2:-2, i=step==2?0:xy.length-2;
        p.moveTo(xy[i],xy[i+1]);
        for(i+=step; i>=0 && i<xy.length; i+=step) p.lineTo(xy[i],xy[i+1]);
        p.closePath();
    }

    static double width(double y){return A*Math.sqrt(Math.max(0,1-Math.pow((y-CY)/B,2)));}
    static double random(int x,int y,int seed){
        int k=x*374761393+y*668265263+seed*1442695041;
        k=(k^(k>>>13))*1274126177;
        return ((k^(k>>>16))&0x7fffffff)/1073741824.0-1;
    }
    static double noise(double x,double y,int size,int seed){
        x/=size;y/=size;
        int i=(int)Math.floor(x),j=(int)Math.floor(y);
        double u=x-i,v=y-j;
        u=u*u*(3-2*u);v=v*v*(3-2*v);
        return (random(i,j,seed)*(1-u)+random(i+1,j,seed)*u)*(1-v)
            +(random(i,j+1,seed)*(1-u)+random(i+1,j+1,seed)*u)*v;
    }
    static double warp(int x,int y,int seed){
        return 4.5*noise(x,y,11,seed)+2*noise(x,y,4,seed+31)+.68*noise(x,y,2,seed+53);
    }
    static void floor(Tile t,Block f){ t.setFloor(f.asFloor()); }
    static void paint(int x,int y,Block f){ floor(world.tile(x,y),f); }
    static Block block(String id){
        var b=content.block(id);
        if(b==null)throw new IllegalArgumentException("Unknown block "+id);
        return b;
    }

    void draw(){
        for(int y=136;y<505;y++) for(int x=3;x<W-3;x++){
            double px=x+warp(x,y,29),py=y+warp(x,y,82);
            solid[x][y]=land.contains(px,py) && !lakes.contains(px,py);
        }
        // All regions have a usable centre, including the smaller natural islands.
        for(var r:regions) for(int dx=-16;dx<=16;dx++) for(int dy=-16;dy<=16;dy++){
            int x=r.x+dx,y=r.y+dy;
            if(Math.hypot(dx,dy*1.2)<11.8+2*noise(x,y,6,3)) solid[x][y]=true;
        }
        var mid=block("shallow-water");
        var deep=block("deep-water");
        var voidFloor=block("empty");
        var tiles=block("metal-tiles-9");
        var ridge=block("darksand");

        var rich=block("ore-crystal-thorium");
        for(int y=0;y<H;y++) for(int x=0;x<W;x++){
            var tile=world.tile(x,y);
            double edge=width(y)-Math.abs(x-CX);
            boolean room=x>=368 && x<=382 && y>=1 && y<=6;
            if(room){floor(tile,tiles);continue;}
            if(edge<=0){floor(tile,voidFloor);continue;}
            double z=noise(x,y,30,8)*10+noise(x,y,58,13)*14;
            if(y<113+z+11*Math.cos((x-350)/65.0) || y>503+z){
                floor(tile,z>5?snow:ice);
                continue;
            }
            if(!solid[x][y]){
                boolean near=false;
                for(int d=1;d<=7;d+=2) if(solid[x-d][y] || solid[x+d][y] || solid[x][y-d] || solid[x][y+d]){
                    near=true;break;
                }
                floor(tile, near || y<131+z || y>484+z?mid:deep);
                continue;
            }
            // A narrow cadastral boundary follows the nearest two districts.
            double d1=1e8,d2=1e8;
            for(var r:regions){
                int dx=x-r.x,dy=y-r.y;
                if(dx*dx>d2) continue;
                int d=dx*dx+dy*dy;
                if(d<d1){d2=d1;d1=d;}else if(d<d2)d2=d;
            }
            boolean line=d2-d1<2.55*Math.sqrt(d1) && d1>110;
            double latitude=y+z*.6;
            boolean dry=x<205 && latitude>295 && latitude<357 || x<285 && x>183 && latitude>358 &&
                latitude<386 || x>300 && x<390 && latitude<242 || x>520 && x<608 && latitude<372;
            Block soil=latitude>448 || latitude<191?snow:latitude>436 || latitude<201?iceSnow:
                dry? sand : grass;
            boolean forest=x>265 && x<359 && y>302 && y<420;
            if(z>12 && soil!=snow && !forest) soil=dry?ridge:stone;
            if(z<-13 && !dry && !forest && soil==grass) soil=shale;
            if(!solid[x-1][y] || !solid[x+1][y] || !solid[x][y-1] || !solid[x][y+1])
                soil=latitude>422||latitude<209?iceSnow:sand;
            floor(tile,line?dacite:soil);
            if(!line && d1>133 && z>10 && (soil==stone || soil==snow || forest) && random(x,y,7)>.91) {
                tile.setBlock(soil==snow?snowPine:pine);
            }
        }
        for(var r:regions) pad(r,rich);
        for(int x=368;x<=382;x++) for(int y=1;y<=6;y++){
            if(y==1 || y==6 || x==368 || x==382){
                var tile=world.tile(x,y);
                tile.setBlock(block("colored-wall"));
                tile.extraData=0x89bcd1ff;
            }
        }
        world.tile(375,2).setBlock(cliff);
        world.tile(375,2).extraData=0x6235f8ff;
        for(int[] p : new int[][]{{351,36},{425,42},{468,42}})paint(p[0],p[1],ice);
    }

    void pad(Region r,Block rich){
        int x=r.x,y=r.y,a=r.radius();
        // Keep a square pad buildable without painting a rectangle over the host biome.
        // Both first-line and rebuilt cores can reach oil two tiles north of the well centre.
        for(int i=-8;i<=8;i++)for(int j=-5;j<=5;j++){
            var t=world.tile(x+i,y+j);
            t.setAir();
            int dx=Math.abs(i),dy=Math.abs(j);
            if(t.floor().isLiquid)floor(t,sand);
            if(dx<=a && dy<=a)floor(t,darkPanel3);
            else if((j==0 && dx==a+1) || (i==0 && dy==a+1))floor(t,metalFloor);
            if(j==3 && dx>=4 && dx<=6 || j==4 && dx>=4 && dx<=7)
                floor(t,tar);
        }
        // The specialty always lies to the south. Both deposits accommodate at least one 2x2 drill.
        var specialty=r.industry==2?block("dp-ore-doralia-poor"):r.industry==1?rich:oreTitanium;
        var minor=switch((x+y)%4){
            case 0 -> oreCoal;
            case 1 -> oreLead;
            case 2 -> oreCopper;
            default -> oreThorium;
        };
        deposit(x,y-7,specialty);
        deposit(x,y+7,minor);
    }

    void deposit(int x,int y,Block ore){
        int offset=random(x,y,6)>0?1:-1;
        for(int i=-4;i<=4;i++)for(int j=-2;j<=2;j++){
            double d=Math.hypot(i-j*offset*.6, j*1.5);
            if(d>2.9)continue;
            var t=world.tile(x+i,y+j);
            if(t.floor().isLiquid || t.block()!=air)continue;
            t.setOverlay(ore);
        }
    }
}

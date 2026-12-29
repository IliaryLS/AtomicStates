import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Original pixel layers for the DP launcher and its missiles. Run from the repository root with JDK 17. */
public class PeregrineSprites {
    static final int ink=0x292a35, pit=0x343541, dark=0x494954, mid=0x6d6e7d, light=0x989aa6,
        steel=0xb0bac0, white=0xf4f5fb, pink=0xffb6c1, rose=0xd27d8c, blue=0x8abcd1, slate=0x597f99;
    static final File out=new File("assets/sprites");

    static class Layer extends BufferedImage {
        boolean right;
        Layer(int n){ this(n,n); }
        Layer(int w,int h){ super(w,h,TYPE_INT_ARGB); }
        int lit(int a,int b){return right?b:a;}
        void face(int color,int... p){
            Polygon poly=new Polygon();
            for(int i=0,j=p.length-2;i<p.length;j=i,i+=2){
                int dx=Math.abs(p[i]-p[j]),dy=Math.abs(p[i+1]-p[j+1]);
                if(dx!=0&&dy!=0&&dx!=dy)throw new IllegalArgumentException(java.util.Arrays.toString(p));
                poly.addPoint(p[i],p[i+1]);
            }
            if(!poly.getBounds().intersection(getRaster().getBounds()).equals(poly.getBounds()))
                throw new IllegalArgumentException("outside sprite");
            for(int y=0;y<getHeight();y++)for(int x=0;x<getWidth();x++)
                if(poly.contains(x+.5,y+.5))setRGB(right?getWidth()-1-x:x,y,0xff000000|color);
        }
        void panel(int c,int x,int y,int w,int h,int r){
            face(c,x+r,y,x+w-r,y,x+w,y+r,x+w,y+h-r,x+w-r,y+h,x+r,y+h,x,y+h-r,x,y+r);
        }
        void add(Layer l){
            var g=createGraphics();g.drawImage(l,(getWidth()-l.getWidth())/2,(getHeight()-l.getHeight())/2,null);g.dispose();
        }
        void save(String suffix)throws Exception{
            ImageIO.write(this,"png",new File(out,"peregrine"+suffix+".png"));
        }
    }

    static final int ochre=0xd19d68, gold=0xffda77, sun=0xffec9b;
    static Layer rack(){
        Layer b=new Layer(128);
        // Fixed crosshead with an inset launch channel.
        b.panel(ink,7,32,114,70,17);
        b.panel(pit,12,37,104,60,15);
        b.panel(ink,34,13,60,104,14);
        b.panel(pit,39,18,50,94,12);
        for(boolean r:new boolean[]{false,true}){
            b.right=r;
            int plate=b.lit(dark,mid), rim=b.lit(mid,light);
            b.face(ink,6,50,17,39,27,39,27,78,6,78);
            b.face(plate,9,52,18,43,23,43,23,72,9,72);
            b.face(rim,9,52,18,43,23,43,14,52);
            b.face(b.lit(ochre,gold),9,61,17,53,17,64,9,72);
            b.face(plate,50,22,58,14,58,91,50,99);
            b.face(rim,50,22,58,14,58,23,50,31);
            b.face(ink,53,37,58,32,58,87,53,92);
            b.face(mid,61,40,64,37,64,83,61,86);
            // Rear trunnions hold the sliding jaws.
            b.face(ink,6,81,21,66,38,66,56,84,56,111,43,124,24,124,6,106);
            b.face(plate,10,83,23,70,36,70,52,86,52,109,41,120,26,120,10,104);
            b.face(rim,10,83,23,70,36,70,22,84,10,96);
            b.face(dark,11,99,31,79,38,86,18,106);
            b.face(b.lit(ochre,gold),17,96,33,80,43,90,27,106);
            b.face(b.lit(gold,sun),32,81,38,87,22,103,16,97);
            b.face(pit,27,110,44,93,48,97,31,114);
            b.face(rim,32,119,48,103,48,110,39,119);
            // Split exhaust manifold behind the missile.
            b.face(ink,41,98,48,91,64,107,64,117,57,124,51,124,41,114);
            b.face(plate,45,100,48,97,64,113,57,120,53,120,45,112);
            b.face(rim,45,100,48,97,60,109,56,113,45,102);
        }
        return b;
    }

    static Layer door(boolean right){
        Layer b=new Layer(128);b.right=right;
        int plate=b.lit(dark,mid),rim=b.lit(mid,light),band=b.lit(ochre,gold);
        // A deep shoulder, a recessed actuator and a single continuous front jaw.
        b.face(ink,14,33,33,14,37,14,47,4,52,4,58,10,58,55,44,69,44,78,
            36,86,31,86,14,69);
        b.face(plate,18,35,35,18,46,18,46,60,40,66,40,76,34,82,18,66);
        b.face(rim,18,35,35,18,42,18,24,36,18,42);
        b.face(pit,27,39,40,26,40,57,27,70);
        b.face(band,18,49,26,41,26,58,18,66);
        b.face(rim,31,64,37,58,37,72,32,77,31,76);
        b.face(ink,31,24,47,8,52,8,56,12,56,54,45,65,31,51);
        b.face(plate,34,23,49,8,51,8,54,11,54,52,45,61,34,50);
        b.face(rim,34,23,49,8,51,8,54,11,54,15,45,15,34,26);
        b.face(band,34,32,54,52,45,61,34,50);
        b.face(b.lit(gold,sun),48,46,54,52,49,57,43,51);
        b.face(pit,41,25,49,17,49,26,41,34);
        return b;
    }
    // Armoured nose, split forward collar, two-stage charge and swept tail.
    static Layer rest()throws Exception{
        Layer b=new Layer(56,96),cell=new Layer(56,96);
        for(boolean r:new boolean[]{false,true}){
            b.right=cell.right=r;
            int plate=b.lit(dark,mid),edge=b.lit(mid,light),cap=b.lit(light,steel);
            b.face(dark,28,4,25,4,18,11,18,20,13,25,13,31,5,39,5,48,13,56,
                16,56,16,65,5,76,5,85,11,91,17,91,22,86,28,86);
            b.face(edge,28,4,25,4,18,11,18,20,28,30);
            b.face(cap,28,4,25,4,18,11,18,16,26,8,28,8);
            b.face(plate,28,13,25,13,18,20,28,30);
            b.face(cap,13,25,18,20,28,30,28,39,24,39,13,28);
            b.face(plate,13,31,24,42,24,54,16,54,5,43,5,39);
            b.face(edge,5,39,13,31,19,37,9,47,5,43);
            b.face(b.lit(rose,pink),17,39,28,28,28,51,24,51,17,44);
            b.face(b.lit(pink,0xffdee3),23,38,28,33,28,44,23,39);
            b.face(pit,15,50,19,46,28,55,28,65,15,52);
            b.face(b.lit(rose,pink),15,52,19,48,28,57,28,66,25,66,15,56);
            b.face(plate,16,62,28,74,28,86,22,86,16,80);
            b.face(edge,5,76,16,65,22,71,9,84,5,80);
            b.face(plate,11,82,17,76,22,81,16,87);
            b.face(cap,17,70,22,65,28,71,28,80,27,80);
            b.face(pit,20,82,28,82,28,88,23,88,20,85);
            // Recessed fuses, fin roots and nozzle lips.
            b.face(pit,28,14,21,21,28,28);
            b.face(plate,5,46,10,41,14,45,9,50);
            b.face(edge,14,45,19,50,16,53,11,48);
            b.face(pit,12,81,16,77,20,81,16,85);
            b.face(edge,22,81,28,81,28,84,25,84);
            cell.face(r?0xffffff:0xdcc6c6,28,16,23,21,28,26);
        }
        b.save("-missile");cell.save("-missile-cell");return b;
    }

    // Core lens floats inside a two-pronged emitter. Small aft pods drive the outer field.
    static void photolysis()throws Exception{
        Layer b=new Layer(56,96),cell=new Layer(56,96);
        for(boolean r:new boolean[]{false,true}){
            b.right=cell.right=r;
            int plate=b.lit(dark,mid),edge=b.lit(mid,light),cap=b.lit(light,steel);
            b.face(dark,28,6,24,6,17,13,17,22,5,34,5,54,14,63,14,68,8,74,8,82,
                16,90,21,85,28,85);
            b.face(edge,28,6,24,6,17,13,17,22,28,33);
            b.face(cap,28,6,24,6,17,13,17,16,28,16);
            b.face(plate,17,19,23,19,28,24,28,33,17,22);
            b.face(edge,5,34,17,22,22,27,5,44);
            b.face(cap,5,34,12,27,16,31,9,38,5,38);
            b.face(plate,5,44,13,36,13,53,28,68,28,82,5,59);
            b.face(b.lit(slate,blue),5,45,10,40,10,51,20,61,16,65,5,54);
            b.face(pit,13,38,25,26,28,26,28,63,13,48);
            b.face(b.lit(slate,blue),28,28,16,40,16,46,28,58);
            b.face(b.lit(blue,0xc4f4ff),28,34,19,43,28,52);
            b.face(b.lit(0xe1f6ff,white),28,39,24,43,28,47);
            b.face(edge,15,64,18,61,28,71,28,79,25,79,15,69);
            b.face(plate,8,74,14,68,21,75,21,85,16,90,8,82);
            b.face(edge,8,74,14,68,18,72,8,82);
            b.face(b.lit(slate,blue),11,81,18,74,18,82,15,85);
            b.face(pit,22,81,28,81,28,87,25,87,22,84);
            b.face(plate,20,13,24,9,28,9,28,14,21,14);
            b.face(edge,5,54,10,49,10,54,17,61,14,64,5,55);
            b.face(pit,23,73,28,78,28,85,23,80);
            b.face(cap,24,79,28,83,28,86,24,82);
            cell.face(r?0xffffff:0xdcc6c6,28,57,23,62,28,67);
        }
        b.save("-missile-phase");cell.save("-missile-phase-cell");
    }

    // A short interceptor with a reinforced nose and a shield emitter in each wing.
    static void deflection()throws Exception{
        Layer b=new Layer(48,68),cell=new Layer(48,68);
        for(boolean r:new boolean[]{false,true}){
            b.right=cell.right=r;
            int edge=b.lit(mid,light),cap=b.lit(light,steel);
            b.face(dark,24,4,22,4,15,11,15,23,4,34,4,49,10,55,16,49,19,52,19,59,
                23,63,24,63);
            b.face(edge,24,4,22,4,15,11,15,23,24,32);
            b.face(cap,24,4,22,4,15,11,15,14,24,14);
            b.face(b.lit(ochre,gold),15,17,24,26,24,34,15,25);
            b.face(b.lit(dark,mid),4,34,15,23,20,28,20,43,10,53,4,47);
            b.face(edge,4,34,15,23,18,26,4,40);
            b.face(b.lit(ochre,gold),4,40,14,30,14,40,7,47,4,44);
            b.face(b.lit(gold,sun),7,40,11,36,11,40,7,44);
            b.face(pit,16,29,24,37,24,51,16,43);
            b.face(edge,16,35,24,43,24,54,16,46);
            b.face(b.lit(dark,mid),19,51,24,56,24,63,19,58);
            b.face(pit,24,24,17,31,24,38);
            b.face(edge,19,51,24,56,24,60,19,55);
            b.face(b.lit(dark,mid),15,17,20,12,24,12,24,17,20,21,19,21);
            cell.face(r?0xffffff:0xdcc6c6,24,26,19,31,24,36);
        }
        b.save("-interceptor");cell.save("-interceptor-cell");
    }

    public static void main(String[] args)throws Exception{
        Layer rack=rack(),l=door(false),r=door(true),preview=new Layer(128),heat=new Layer(128);
        rack.save("");l.save("-door-l");r.save("-door-r");
        // DrawTurret supplies the stock block-4 base. Only the assembly rotates.
        preview.add(rack);preview.add(rest());preview.add(l);preview.add(r);
        preview.save("-preview");
        for(boolean side:new boolean[]{false,true}){
            heat.right=side;
            heat.face(gold,45,101,48,98,59,109,56,112);
            heat.panel(gold,39,53,4,16,1);
        }
        heat.save("-heat");
        photolysis();deflection();
    }
}

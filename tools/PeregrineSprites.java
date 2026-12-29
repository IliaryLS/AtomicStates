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
    static Layer requiem()throws Exception{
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
        b.save("-missile-requiem");cell.save("-missile-requiem-cell");return b;
    }

    // Open emitter, flanked by two shoulder plates. The hexagon is drawn by ShapePart.
    static void photolysis()throws Exception{
        Layer b=new Layer(56,96),cell=new Layer(56,96);
        for(boolean r:new boolean[]{false,true}){
            b.right=cell.right=r;
            int plate=b.lit(dark,mid),rim=b.lit(mid,light),cap=b.lit(light,steel);
            int cyan=b.lit(slate,blue),glint=b.lit(blue,0xc1ebfb);
            // Forward sensor and a short neck above the aperture.
            b.face(dark,28,4,24,4,18,10,18,20,11,27,11,39,15,39,15,34,22,27,28,27);
            b.face(rim,28,4,24,4,18,10,18,18,26,26,28,26);
            b.face(cap,28,4,24,4,18,10,18,15,25,8,28,8);
            b.face(plate,28,9,25,9,18,16,18,19,25,26,28,26);
            b.face(pit,28,10,21,17,28,24);
            cell.face(r?0xffffff:0xdcc6c6,28,12,23,17,28,22);
            // Split arms wrap around a 26-pixel void centred at (28,40).
            b.face(dark,19,18,5,32,5,42,9,46,6,49,6,55,17,66,28,66,
                28,53,22,53,15,46,15,34,24,25,24,23);
            b.face(rim,19,18,5,32,5,39,11,33,11,31,21,21,21,20);
            b.face(cap,19,18,9,28,13,28,21,20);
            b.face(plate,5,37,16,26,20,30,15,35,15,44,11,48,5,42);
            b.face(cyan,5,37,11,31,11,40,8,43,5,40);
            b.face(glint,5,37,11,31,11,34,5,40);
            b.face(pit,11,44,15,40,15,46,22,53,28,53,28,61);
            b.face(rim,6,49,10,45,16,51,12,55);
            b.face(plate,6,49,12,55,16,51,28,63,28,70,21,70,6,55);
            // Paired phase bands lock the lower shoulders to the engine.
            b.face(cyan,12,55,16,51,28,63,28,70,27,70);
            b.face(glint,15,52,16,51,28,63,28,66,26,66,15,55);
            b.face(dark,15,62,28,75,28,86,22,86,15,79);
            b.face(pit,17,62,28,73,28,80,17,69);
            b.face(cyan,17,65,28,76,28,82,26,82,17,73);
            // Swept tail fins, recessed vents and exhaust collar.
            b.face(dark,15,64,5,74,5,82,13,90,22,81,22,71);
            b.face(rim,15,64,5,74,5,81,19,67,16,64);
            b.face(plate,5,81,17,69,22,74,22,81,13,90,5,82);
            b.face(pit,10,81,16,75,19,78,13,84);
            b.face(cap,17,70,20,67,28,75,28,81);
            b.face(pit,21,79,28,86,28,89,24,89,21,86);
            b.face(rim,21,80,25,84,28,84,28,87,24,87,21,84);
        }
        b.save("-missile-photolysis");cell.save("-missile-photolysis-cell");
    }

    // A short interceptor with a reinforced nose and a shield emitter in each wing.
    static void counterpoint()throws Exception{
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
        b.save("-missile-counterpoint");cell.save("-missile-counterpoint-cell");
    }

    // Doralia cleaves along a bright central ridge. Each side bay repeats the crystal.
    static void shard(Layer b,int x,int y,int w,int h){
        int m=y+h-w;
        b.face(b.lit(0xb17634,0xe7aa3d),x,y,x-w,y+w,x-w,m,x,y+h);
        b.face(b.lit(0xe9ae44,0xffda68),x,y,x-w,y+w,x-w,m,x,m-w);
        b.face(b.lit(0xffdb71,0xffefab),x,y,x-w,y+w,x,y+2*w);
        if(h>4*w)b.face(b.lit(0xffcb54,0xffe992),x,y+2*w,x-w,y+w,x-w,y+w+3,x,y+2*w+3);
    }

    static void fractal()throws Exception{
        Layer b=new Layer(56,96),cell=new Layer(56,96);
        for(boolean r:new boolean[]{false,true}){
            b.right=cell.right=r;
            int plate=b.lit(dark,mid),rim=b.lit(mid,light),cap=b.lit(light,steel);
            // Nose fairing, aft keel and thruster.
            b.face(dark,28,4,24,4,17,11,17,24,11,30,11,56,17,62,17,77,
                23,83,23,88,28,88);
            b.face(rim,28,4,24,4,17,11,17,22,28,33);
            b.face(cap,28,4,24,4,17,11,17,16,25,8,28,8);
            b.face(plate,28,10,25,10,17,18,28,29);
            b.face(pit,28,12,21,19,28,26);
            cell.face(r?0xffffff:0xdcc6c6,28,14,23,19,28,24);
            b.face(rim,17,20,22,25,17,30,12,25);
            b.face(cap,12,25,17,20,17,26,12,31);
            b.face(pit,28,25,17,36,17,57,28,68);
            b.face(plate,17,57,28,68,28,79,17,68);
            b.face(rim,17,61,28,72,28,78,17,67);
            b.face(pit,21,76,28,83,28,89,24,89,21,86);
            b.face(rim,21,78,25,82,28,82,28,85,24,85,21,82);
            // Three stepped crystal nests on a common spine.
            shard(b,28,27,8,34);
            // A thin blue seam across the gold mother crystal.
            b.face(b.lit(slate,blue),20,38,28,46,28,49,20,41);
            b.face(dark,15,24,5,34,5,49,13,57,18,52,18,27);
            b.face(rim,5,34,15,24,18,27,5,40);
            b.face(cap,5,34,12,27,15,30,8,37,5,37);
            b.face(plate,5,41,9,37,9,46,16,53,12,57,5,50);
            b.face(pit,14,30,8,36,8,46,14,52,18,48,18,34);
            b.panel(dark,10,32,8,18,4);
            // Paired rear fins with a cutout for the launch shoe.
            b.face(dark,5,62,16,51,22,57,22,76,12,86,5,79);
            b.face(plate,5,62,15,52,20,57,5,72);
            b.face(rim,5,62,15,52,18,55,5,68);
            b.face(cap,5,62,11,56,14,59,5,68);
            b.face(rim,5,72,15,62,15,72,8,79,5,76);
            b.face(pit,11,76,17,70,20,73,14,79);
            b.face(plate,11,79,21,69,21,76,14,83,11,83);
            b.face(pit,16,49,28,61,28,69,16,57);
            b.face(b.lit(ochre,gold),16,53,28,65,28,69,16,57);
            shard(b,14,33,4,16);
            shard(b,42,33,4,16);
        }
        b.save("-missile-fractal");cell.save("-missile-fractal-cell");
    }

    // A projectile sprite with a separate back region. Its two side facets turn inwards.
    static void oscillator()throws Exception{
        Layer b=new Layer(28,40),back=new Layer(28,40);
        for(boolean r:new boolean[]{false,true}){
            b.right=back.right=r;
            int root=b.lit(0x286546,0x38894d),leaf=b.lit(0x4fb648,0x8cde6c);
            int shine=b.lit(0xbeef89,0xe6ffbd);
            back.face(ink,14,0,5,9,5,13,0,18,0,27,9,36,10,36,14,40);
            back.face(pit,14,2,7,9,7,18,2,23,2,26,14,38);
            b.face(root,14,3,8,9,8,19,14,25);
            b.face(leaf,14,3,8,9,8,16,14,10);
            b.face(shine,14,7,10,11,10,15,14,19);
            b.face(white,14,8,11,11,14,14);
            b.face(root,2,19,6,15,6,20,12,26,12,32,2,22);
            b.face(leaf,2,19,6,15,6,21,10,25,7,28,2,23);
            b.face(shine,2,19,5,16,5,20,2,23);
            b.face(b.lit(ochre,gold),6,26,14,34,14,37,6,29);
            b.face(leaf,14,24,10,28,14,32);
        }
        back.save("-missile-crystal-oscillator-back");
        b.save("-missile-crystal-oscillator");
    }

    public static void main(String[] args)throws Exception{
        Layer rack=rack(),l=door(false),r=door(true),preview=new Layer(128),heat=new Layer(128);
        rack.save("");l.save("-door-l");r.save("-door-r");
        // DrawTurret supplies the stock block-4 base. Only the assembly rotates.
        preview.add(rack);preview.add(requiem());preview.add(l);preview.add(r);
        preview.save("-preview");
        for(boolean side:new boolean[]{false,true}){
            heat.right=side;
            heat.face(gold,45,101,48,98,59,109,56,112);
            heat.panel(gold,39,53,4,16,1);
        }
        heat.save("-heat");
        photolysis();counterpoint();fractal();oscillator();
    }
}

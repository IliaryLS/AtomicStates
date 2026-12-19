import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pixel sources for all seven 3x3 mantle drill regions. Run with JDK 17 from the repository root. */
public class MantleDrillSprites {
    static final int well=0x2e2f34, shadow=0x4a4b53, grey=0x6e7080, steel=0x989aa4, silver=0xb0bac0;
    static final int fired=0xb83b2c, alloy=0xff8a47, gold=0xffb87c, white=0xffffff;
    static final int size=96;
    static File out;

    static class Layer extends BufferedImage {
        int turn;
        Layer() { super(size, size, TYPE_INT_ARGB); }

        void put(int x, int y, int color) {
            for (int i=0; i<turn; i++) {
                int t=x;
                x=y;
                y=size-1-t;
            }
            setRGB(x, y, 0xff000000 | color);
        }

        // Fill a convex face with horizontal, vertical and 45-degree edges.
        void face(int color, int... xy) {
            for (int i=0,j=xy.length-2; i<xy.length;j=i,i+=2) {
                int dx=Math.abs(xy[i]-xy[j]), dy=Math.abs(xy[i+1]-xy[j+1]);
                if (dx!=0 && dy!=0 && dx!=dy) {
                    throw new IllegalArgumentException("Face edges must follow a 45-degree increment");
                }
            }
            for (int y=0; y<size; y++) {
                int left=size, right=0;
                for (int i=0, j=xy.length-2; i<xy.length; j=i, i+=2) {
                    int a=xy[j+1], b=xy[i+1];
                    if ((a>y)==(b>y)) continue;
                    int slope=(xy[i]-xy[j])/(b-a);
                    int x=xy[j]+slope*(y-a)+Math.min(0,slope);
                    left=Math.min(left,x);
                    right=Math.max(right,x);
                }
                for (int x=left; x<right; x++) put(x,y,color);
            }
        }

        // Fixed castings share the smelter's upper-right light source.
        void rim(int radius, int cut, int band, int dark, int mid, int light) {
            int lo=size/2-radius, hi=size/2+radius;
            for (int y=lo; y<hi; y++) {
                int trim=Math.max(0,cut-Math.min(y-lo,hi-1-y));
                for (int x=lo+trim; x<hi-trim; x++) {
                    put(x,y,x>y+band ? light : y>x+band ? dark : mid);
                }
            }
        }

        void solid(int radius, int cut, int color) {
            rim(radius,cut,0,color,color,color);
        }

        void save(String suffix) throws IOException {
            ImageIO.write(this,"png",new File(out,"mantle-drill"+suffix+".png"));
        }
    }

    static void frame(Layer base, Layer liquid) {
        base.rim(48,0,10,grey,steel,silver);
        base.solid(48,32,steel);
        base.rim(40,21,7,grey,steel,silver);
        // Overlapping steel plates reinforce each corner.
        for (int q=0; q<4; q++) {
            base.turn=q;
            int rail=q==3?steel:q==1?shadow:grey;
            int face=q==3?silver:q==1?grey:steel;
            base.face(rail, 0,18, 18,0, 36,18, 18,36);
            base.face(shadow, 0,20, 20,0, 29,0, 0,29);
            base.face(face, 0,13, 13,0, 18,0, 0,18);
            base.face(rail, 0,26, 26,0, 32,0, 0,32);
            base.face(face, 2,30, 30,2, 34,2, 34,12, 12,34, 2,34);
            base.face(rail, 9,32, 32,9, 35,9, 35,15, 15,35, 9,35);
            base.face(face, 14,35, 35,14, 40,19, 19,40);
        }
        base.turn=0;
        base.solid(35,21,shadow);
        base.solid(32,19,well);
        liquid.solid(29,18,white);

        // Fixed seats for the four hot shoes, aligned with the arms at rest.
        for (int q=0; q<4; q++) {
            base.turn=q;
            boolean lit=q==0||q==3;
            int face=lit?silver:grey, rim=lit?steel:shadow;
            base.face(face, 23,0, 73,0, 73,6, 60,19, 36,19, 23,6);
            base.face(rim, 27,0, 69,0, 69,5, 58,16, 38,16, 27,5);
            base.face(lit?gold:fired, 31,0, 65,0, 65,5, 55,15, 41,15, 31,5);
            base.face(alloy, 39,0, 57,0, 57,3, 51,9, 45,9, 39,3);
        }
    }

    static void drill(Layer arms, Layer cap) {
        for (int q=0; q<4; q++) {
            arms.turn=q;
            boolean lit=q==0||q==3;
            int face=lit?silver:steel, side=lit?steel:grey, recess=lit?grey:shadow;
            arms.face(shadow, 36,22, 42,16, 54,16, 60,22, 60,31, 53,38, 43,38, 36,31);
            arms.face(side, 36,21, 42,15, 54,15, 60,21, 60,29, 53,36, 43,36, 36,29);
            arms.face(face, 36,21, 42,15, 54,15, 60,21, 60,25, 55,30, 41,30, 36,25);
            arms.face(recess, 42,15, 54,15, 54,25, 42,25);
            arms.face(lit?gold:alloy, 42,15, 54,15, 54,20, 42,20);
        }
        // The fixed sleeve hides the inner ends of the spinning arms.
        cap.solid(21,12,shadow);
        cap.rim(19,11,4,fired,alloy,gold);
        cap.rim(13,8,2,shadow,grey,steel);
        cap.rim(8,4,2,grey,steel,silver);
    }

    public static void main(String[] args) throws IOException {
        out=new File(args.length>0 ? args[0] : "assets/sprites");
        out.mkdirs();
        var base=new Layer();
        var liquid=new Layer();
        var arms=new Layer();
        var cap=new Layer();
        frame(base,liquid);
        drill(arms,cap);
        base.save("");
        base.save("-icon");
        liquid.save("-liquid");
        arms.save("-rotator");
        cap.save("-top");
        cap.save("-top-icon");
        var icon=new Layer();
        var g=icon.createGraphics();
        for (var layer : new Layer[]{base,arms,cap}) g.drawImage(layer,0,0,null);
        g.dispose();
        icon.save("-full");
    }
}

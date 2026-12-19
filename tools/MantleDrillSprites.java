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

    public static void main(String[] args) throws IOException {
        out=new File(args.length>0 ? args[0] : "assets/sprites");
        out.mkdirs();
        var base=new Layer();
        var liquid=new Layer();
        var teeth=new Layer();
        var cap=new Layer();
        base.solid(48,0,steel);
        base.rim(42,16,12,shadow,grey,steel);
        base.rim(37,14,7,grey,steel,silver);
        base.solid(33,19,well);
        liquid.solid(27,17,white);
        for (int q=0; q<4; q++) {
            base.turn=teeth.turn=q;
            int dark=q==3?steel:q==1?shadow:grey;
            int lit=q==3?silver:q==1?grey:steel;
            base.face(lit, 0,0, 36,0, 36,15, 15,36, 0,36);
            base.face(dark, 0,14, 14,0, 32,18, 18,32);
            base.face(shadow, 6,14, 14,6, 22,14, 14,22);
            base.face(lit, 3,33, 33,3, 40,10, 40,16, 16,40, 10,40);
            base.face(q==3?gold:q==1?fired:alloy, 14,30, 30,14, 36,20, 20,36);
            base.face(q<2?silver:grey, 82,41, 93,30, 96,30, 96,66, 93,66, 82,55);
            base.face(q<2?steel:shadow, 87,45, 96,36, 96,60, 87,51);
            base.face(q<2?grey:steel, 91,48, 96,43, 96,53);

            // Four hooked cutters. The cutting edges lead the clockwise turn.
            teeth.face(grey, 48,44, 60,32, 67,32, 76,41, 76,52, 67,61, 62,61, 48,47);
            teeth.face(steel, 50,42, 60,32, 67,32, 76,41, 76,46, 65,57);
            teeth.face(shadow, 53,45, 63,35, 68,40, 58,50);
            teeth.face(q<2?silver:steel, 59,51, 72,38, 76,42, 76,46, 66,56, 64,56);
            teeth.face(q<2?0xffd28e:gold, 66,56, 76,46, 76,52, 69,59);
        }
        cap.solid(13,7,shadow);
        cap.rim(10,6,2,fired,alloy,gold);
        cap.rim(5,2,1,grey,steel,silver);
        base.save("");
        base.save("-icon");
        liquid.save("-liquid");
        teeth.save("-rotator");
        cap.save("-top");
        cap.save("-top-icon");
        var icon=new Layer();
        var g=icon.createGraphics();
        for (var layer : new Layer[]{base,teeth,cap}) g.drawImage(layer,0,0,null);
        g.dispose();
        icon.save("-full");
    }
}

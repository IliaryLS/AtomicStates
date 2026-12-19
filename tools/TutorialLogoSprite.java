import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** D2-A pixel source for the 2x2 Atomic States emblem. Run with JDK 17. */
public class TutorialLogoSprite {
    static final int blue=0xff8abcd1, pink=0xffffb6c1, white=0xffececec, orbit=0xff75788e;
    static final int background=0xff30313c, outline=0xff23242d, shade=0xffd77992;
    static final int ice=0xffc6e9f2, light=0xffffd8e2, marine=0xff587d98;

    static class Sprite extends BufferedImage {
        int tx, ty;
        Sprite() { super(64, 64, TYPE_INT_ARGB); }
        void at(int x, int y) { tx=x; ty=y; }

        void box(int color, int l, int t, int width, int height) {
            for (int x=Math.max(l+tx,0); x<Math.min(l+tx+width,64); x++)
                for (int y=Math.max(t+ty,0); y<Math.min(t+ty+height,64); y++)
                    setRGB(x,y,color);
        }

        void oct(int c, int x, int y, int width, int h, int trim) {
            for (int i=0; i<h; i++) {
                int q=Math.max(0,trim-Math.min(i,h-1-i));
                box(c,x+q,y+i,width-2*q,1);
            }
        }

        void disc(int c, int x, int y, int radius) {
            for (int dy=-radius; dy<radius; dy++) {
                int dx=(int)Math.round(Math.sqrt(radius*radius-(dy+.5)*(dy+.5)));
                box(c,x-dx,y+dy,2*dx,1);
            }
        }

        void line(int c, int pen, int x, int y, int endX, int endY) {
            int dx=endX-x, dy=endY-y, r=(pen-1)/2;
            if (dx*dy!=0 && Math.abs(dx)!=Math.abs(dy)) throw new IllegalArgumentException("Line angle");
            for (int i=0; i<=Math.max(Math.abs(dx),Math.abs(dy)); i++)
                oct(c,x+i*Integer.signum(dx)-r,y+i*Integer.signum(dy)-r,pen,pen,r);
        }

        // Fill the angular facets of the nucleus and rim one scanline at a time.
        void face(int c, int... xy) {
            int[] xx=new int[xy.length/2];
            for (int y=-ty; y<64-ty; y++) {
                int n=0;
                for (int i=0,j=xy.length-2; i<xy.length; j=i,i+=2) {
                    int x0=xy[j],y0=xy[j+1],x1=xy[i],y1=xy[i+1];
                    if ((y0>y)==(y1>y)) continue;
                    if (x0!=x1 && Math.abs(x1-x0)!=Math.abs(y1-y0))
                        throw new IllegalArgumentException("Facet angle");
                    int slope=(x1-x0)/(y1-y0);
                    xx[n++]=x0+slope*(y-y0)+Math.min(0,slope);
                }
                Arrays.sort(xx,0,n);
                for (int i=0; i<n; i+=2) box(c,xx[i],y,xx[i+1]-xx[i],1);
            }
        }

        void star(int x, int y, int r) {
            line(white,1,x-r,y,x+r,y);
            line(white,1,x,y-r,x,y+r);
            oct(white,x-r/2,y-1,r/2*2+1,3,1);
            oct(white,x-1,y-r/2,3,r/2*2+1,1);
        }

        void outlineFragments() {
            for (int y=0; y<32; y++) for (int x=30; x<64; x++) {
                int t=getRGB(x,y);
                if (t==outline || t==0 || t==background || t==orbit) continue;
                if (t==blue && x<50 && y>10) continue;
                for (int dx=-1; dx<=1; dx++) for (int dy=-1; dy<=1; dy++) {
                    int xx=x+dx, yy=y+dy;
                    if (xx<64 && yy>=0 && getRGB(xx,yy)==0) setRGB(xx,yy,outline);
                }
            }
        }
    }

    // Sample rotated ellipses at pixel centers, clipped to the dark backing.
    static void ellipse(Sprite a, int col, double angle, double rx, double ry, double stroke) {
        double cs=Math.cos(Math.toRadians(angle)), sn=Math.sin(Math.toRadians(angle));
        for (int y=0; y<64; ++y) for (int x=0; x<64; ++x) {
            if (a.getRGB(x,y)==0) continue;
            double dx=x+.5-31, dy=y+.5-33.5;
            double u=dx*cs+dy*sn, v=dy*cs-dx*sn, t=stroke/2;
            if (sq(u/(rx+t))+sq(v/(ry+t))<=1 && sq(u/(rx-t))+sq(v/(ry-t))>=1)
                a.setRGB(x,y,col);
        }
    }

    static double sq(double v) { return v*v; }

    static Sprite emblem() {
        var a=new Sprite();
        a.disc(outline,31,33,31);
        a.disc(blue,31,33,29);
        a.disc(background,31,33,25);
        a.line(0,15,45,15,59,1);
        breakRing(a);
        a.box(outline,48,13,1,2);
        // The two back orbits are obscured by the nucleus.
        ellipse(a,orbit, 60,22.35,10.4,2.0);
        ellipse(a,orbit,-60,22.35,10.4,2.0);
        a.at(29,34);
        a.disc(background,0,0,14);
        a.box(background,10,-7,4,14);
        ellipse(a,blue,0,22.2,13.9,2);
        a.face(pink,-12,-4,-5,-11,0,-11,-3,-8,-3,-5,-6,-2,-4,-2,-4,1,-2,3,-5,3,-2,6,-2,11,-6,11,-12,5);
        a.face(shade,-12,2,-6,8,-2,8,-2,11,-6,11,-12,5);
        a.face(light,-9,-4,-4,-9,-2,-9,-7,-4);
        a.face(pink,0,11,2,9,2,7,0,5,4,5,4,3,7,0,11,0,11,5,5,11);
        a.face(shade,0,11,2,9,5,9,11,3,11,5,5,11);
        a.face(pink,5,-4,8,-7,11,-7,11,-5,8,-2,5,-2);
        a.face(shade,7,-2,11,-6,11,-5,8,-2);
        a.line(background,9,6,-13,17,-24);
        a.box(background,8,-13,6,2);
        a.box(background,7,-11,3,1);
        a.star(0,0,3);
        a.box(white,-1,-1,3,3);
        a.box(pink,0,-8,2,2);
        a.box(white,3,-11,2,2);
        a.face(pink,5,-13,5,-16,12,-23,18,-23,18,-17,14,-13,10,-13,8,-11,7,-11,7,-13);
        a.face(shade,11,-13,18,-20,18,-17,14,-13);
        a.face(light,9,-20,12,-23,17,-23,14,-20);
        a.at(0,0);
        a.face(pink,47,19,52,14,55,14,55,17,51,21,47,21);
        a.line(white,1,44,9,46,7);
        a.oct(pink,51,4,6,6,1);
        a.box(white,60,1,2,2);
        a.box(pink,59,9,2,2);
        a.oct(outline,7,36,7,7,2);
        a.oct(blue,8,37,5,5,1);
        a.box(white,11,38,1,1);
        a.oct(outline,42,45,7,7,2);
        a.oct(blue,43,46,5,5,1);
        a.box(white,46,47,1,1);
        a.outlineFragments();
        return a;
    }

    static void breakRing(Sprite a) {
        // The core still travels northeast. The top and right rim fragments
        // fly away from its path in two different directions.
        a.box(0,35,0,29,10);
        a.box(0,54,10,10,19);
        a.face(background,32,6,36,6,41,11,41,13,32,13);
        a.face(background,51,23,53,23,58,28,58,32,51,32);

        // Lift both lips. The sheared faces stay dark under the broken band.
        a.face(blue,32,4,35,4,38,1,40,1,40,5,36,9,35,9,34,8,32,8);
        a.face(marine,36,7,40,3,40,5,36,9);
        a.face(blue,56,26,57,26,61,22,63,22,63,26,60,29,60,31,56,31);
        a.face(marine,56,26,57,26,61,22,63,22,57,28,56,28);
        a.face(blue,42,3,44,1,50,1,46,5,42,5);
        a.face(ice,44,1,50,1,49,2,43,2);
        a.face(blue,58,16,61,13,63,13,63,17,60,20,58,20);
        a.face(ice,62,13,63,13,63,17,62,18);
        a.box(blue,41,7,2,2);
        a.box(blue,55,22,2,2);
    }

    public static void main(String[] args) throws IOException {
        var dir=new File(args.length==0 ? "assets/sprites" : args[0]);
        dir.mkdirs();
        ImageIO.write(emblem(), "png", new File(dir,"AtomicStates.png"));
    }
}

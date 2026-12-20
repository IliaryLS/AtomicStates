import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** B1 pixel source for the 2x2 Atomic States emblem. Run with JDK 17. */
public class TutorialLogoSprite {
    static final int blue=0xff8abcd1, pink=0xffffb6c1, front=0xff92c6df, orbit=0xff8396b0;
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

        void traceOutline() {
            for (int y=0; y<64; y++) for (int x=0; x<64; x++) {
                int t=getRGB(x,y);
                if (t==outline || t==0) continue;
                for (int dx=-1; dx<=1; dx++) for (int dy=-1; dy<=1; dy++) {
                    int xx=x+dx, yy=y+dy;
                    if (xx>=0 && xx<64 && yy>=0 && yy<64 && getRGB(xx,yy)==0) setRGB(xx,yy,outline);
                }
            }
        }
    }

    // Sample rotated ellipses at pixel centers.
    static void ellipse(Sprite a, int col, double angle, double rx, double ry, double stroke) {
        double cs=Math.cos(Math.toRadians(angle)), sn=Math.sin(Math.toRadians(angle));
        for (int y=0; y<64; ++y) for (int x=0; x<64; ++x) {
            double dx=x+.5-31, dy=y+.5-33;
            double u=dx*cs+dy*sn, v=dy*cs-dx*sn, t=stroke/2;
            if (sq(u/(rx+t))+sq(v/(ry+t))<=1 && sq(u/(rx-t))+sq(v/(ry-t))>=1)
                a.setRGB(x,y,col);
        }
    }

    static double sq(double v) { return v*v; }

    static Sprite emblem() {
        var a=new Sprite();
        breakRing(a);
        for (int angle : new int[]{60,-60,0})
            ellipse(a,angle==0 ? front : orbit,angle,21.8,8.85,2.05);
        a.disc(background,31,33,9);
        splitNucleus(a);
        a.traceOutline();
        return a;
    }

    static void splitNucleus(Sprite a) {
        // Offset each side of the stepped fracture by one pixel.
        int r=6;
        for (int dy=-r; dy<=r; dy++) for (int dx=-r; dx<=r; dx++) {
            if (dx*dx+dy*dy>r*r+r/3) continue;
            int split=dy<0 ? -dy-3 : 2-dy;
            int side=dx>=split ? 1 : -1;
            int color=dy>=r-2 || (dy>1 && dy*dy+dx*dx>sq(r-1)) ? shade : pink;
            if (dx<0 && dy<0 && sq(dx-1.5)+sq(dy-1)>sq(r)) color=light;
            a.setRGB(30+dx+side,33+dy+side,color);
        }

        a.line(background,6,37,27,46,18);
        a.face(pink,36,24,40,20,44,20,44,24,41,27,36,27);
        a.face(shade,39,27,44,22,44,24,41,27);
        a.oct(pink,46,12,6,6,1);
        a.box(light,47,12,3,1);
        a.oct(pink,54,5,4,4,1);
    }

    static void breakRing(Sprite a) {
        // Cut a 72-degree opening facing northeast. Taper the two exposed edges.
        for (int y=0; y<64; y++) for (int x=0; x<64; x++) {
            double dx=x+.5-31, dy=33-(y+.5), radius=Math.hypot(dx,dy);
            double theta=Math.toDegrees(Math.atan2(dy,dx));
            double cut=Math.abs(theta-45)-36, slope=radius-27;
            if (radius<25 && (cut>=-2 || radius<23.8)) a.setRGB(x,y,background);
            if (radius>=25 && radius<29 && cut>(theta<45 ? slope*1.65 : -slope*1.3))
                a.setRGB(x,y,blue);
        }
        a.face(blue,36,4,39,4,41,6,41,8,40,9,38,9,37,8,36,8);
        a.face(blue,55,23,58,23,60,25,60,27,55,27);

        // Move the four shards independently, keeping their tips inside the tile.
        a.at(3,0);
        a.face(blue,42,3,46,3,49,0,49,5,46,8,44,8,44,5);
        a.face(ice,46,3,49,0,49,2,48,3);
        a.face(marine,44,6,48,6,46,8,44,8);
        a.at(2,-3);
        a.face(blue,54,20,55,19,55,16,59,12,59,18,57,20);
        a.face(ice,55,16,59,12,59,14,57,16);
        a.at(0,-2);
        a.face(blue,58,22,62,18,64,18,64,21,63,22);
        a.at(3,-4);
        a.face(blue,50,8,52,6,52,8);
        a.at(0,0);
    }

    public static void main(String[] args) throws IOException {
        var dir=new File(args.length==0 ? "assets/sprites" : args[0]);
        dir.mkdirs();
        ImageIO.write(emblem(), "png", new File(dir,"AtomicStates.png"));
    }
}

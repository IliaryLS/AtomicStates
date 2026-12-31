import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Build the 96 px reactor sprites. The collapse uses separate artwork in ParadoxLight.
 * Run java tools/ParadoxSprites.java [--preview] from the repository root.
 * An explicit directory instead of --preview writes just the PNGs there.
 */
public final class ParadoxSprites {
    static final int N = 96, C = N / 2, clear = -1;
    static final int pit = 0x383749, recess = 0x545666, grey = 0x6e7080,
        steel = 0x989aa4, silver = 0xb0bac0;
    static final int deep = 0x60478b, plum = 0x5b4192, iris = 0x9269d4, violet = 0xb288f7;

    // Pixel centres on either side of the common pivot are -1 and 0.
    static int abs(int i) { return i < 0 ? -1 - i : i; }
    static boolean oct(int a, int b, int r, int bevel) {
        return a < r && b < r && a + b < bevel;
    }

    interface Mask { boolean at(int x, int y); }
    interface Pixel { int at(int x, int y); }

    // Three broad steps in the well. Only the moving lights break their continuity.
    static int base(int x, int y) {
        int a = abs(x), b = abs(y), u = Math.max(a, b), v = Math.min(a, b);
        if (!oct(a, b, 48, 89)) return clear;
        if (oct(a, b, 18, 25)) return pit;
        if (oct(a, b, 26, 37)) return 0x514d65;
        if (oct(a, b, 35, 49)) return 0x403d51;
        if (oct(a, b, 40, 56)) return x > y ? recess : grey;
        if (v < 7 && u >= 42 && u - v >= 38) return x > y ? 0x9980ca : 0x705ea3;
        return x > y ? silver : steel;
    }

    static boolean window(int x, int y) {
        int a = abs(x), b = abs(y);
        return Math.abs(a - b) < 11 && a + b >= 55 && a + b < 71;
    }

    static int top(int x, int y) {
        int a = abs(x), b = abs(y), h = a + b, d = Math.abs(a - b);
        // The fixed socket is exposed when cold. ShapePart draws the entire singularity.
        if (oct(a, b, 4, 6)) return x > y ? iris : deep;
        if (oct(a, b, 6, 9)) return x > y ? recess : steel;
        if (oct(a, b, 9, 13)) return x > y ? silver : grey;
        if (oct(a, b, 12, 17)) return deep;
        if (h >= 89) return clear;
        if (d < 16 && h >= 42 && h < 80) {
            if (h < 48 || h >= 71) return x > y ? steel : grey;
            if (h < 55) return x > y ? silver : steel;
            // Project the upper-right light about the centre of each diagonal window.
            int along = x >= 0 && y < 0 ? 1 : x < 0 && y >= 0 ? -1 : 0;
            int offset = x - y - 63 * along;
            if (window(x, y)) return offset >= 4 ? violet : offset < -4 ? plum : iris;
            return offset >= 7 ? silver : offset < -7 ? grey : steel;
        }
        if (h >= 80) return x > y ? silver : steel;
        if (d < 24 && h >= 48) return x > y ? grey : recess;
        return clear;
    }

    static boolean outer(int x, int y) {
        int a = abs(x), b = abs(y);
        return oct(a, b, 34, 48) && !oct(a, b, 29, 41) && Math.min(a, b) >= 5;
    }

    static boolean middle(int x, int y) {
        int a = abs(x), b = abs(y);
        return oct(a, b, 25, 35) && !oct(a, b, 20, 28) && Math.abs(a - b) >= 6;
    }

    static boolean inner(int x, int y) {
        int a = abs(x), b = abs(y);
        return oct(a, b, 17, 24) && !oct(a, b, 14, 20) && Math.min(a, b) >= 3;
    }

    static BufferedImage make(Pixel f) {
        var img = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        for (int y=-C;y<C;y++) for (int x=-C;x<C;x++) {
            int rgb = f.at(x, y);
            if (rgb != clear) img.setRGB(x+C, y+C, 0xff000000 | rgb);
        }
        return img;
    }

    // Local falloff only. A wide additive wash would bridge the gaps between the rings.
    static BufferedImage lamp(Mask m, int hot, int rim, int strength, double spread, int phase) {
        var img = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        int reach = (int)Math.ceil(spread * 2);
        for (int y=-C;y<C;y++) for (int x=-C;x<C;x++) {
            if (oct(abs(x), abs(y), 9, 13)) continue;
            int d = reach * reach;
            for (int j=-reach;j<=reach;j++) for (int i=-reach;i<=reach;i++) {
                int r = i*i + j*j;
                if (r < d && m.at(x+i, y+j)) d = r;
            }
            int alpha = d == 0 ? strength : (int)Math.round(8 * Math.exp(-d/(spread*spread))) * 13;
            if (phase != 0 && alpha > 0) {
                double turn = 4 * Math.atan2(y + .5, x + .5) + phase;
                alpha = (int)Math.round(alpha * (0.86 + 0.14 * Math.sin(turn)));
            }
            if (alpha > 0) img.setRGB(x+C, y+C, (alpha << 24) | (d == 0 ? hot : rim));
        }
        return img;
    }

    // One-pixel paths with only axial and diagonal steps, relative to the socket.
    static void trace(boolean[][] path, int... points) {
        int x = points[0], y = points[1];
        path[y+C][x+C] = true;
        for (int i=2; i<points.length; i+=2) {
            int dx = points[i]-x, dy = points[i+1]-y;
            if (dx != 0 && dy != 0 && Math.abs(dx) != Math.abs(dy))
                throw new IllegalArgumentException("arc segment off the 45 degree grid");
            for (int n=Math.max(Math.abs(dx), Math.abs(dy)); n>0; n--) {
                x += Integer.signum(dx);
                y += Integer.signum(dy);
                path[y+C][x+C] = true;
            }
        }
    }

    static BufferedImage discharge() {
        boolean[][] path = new boolean[N][N];
        trace(path, 22,-23, 18,-19, 14,-19, 14,-15, 10,-11, 12,-11, 6,-5);
        trace(path, 14,-15, 10,-15, 8,-17);
        trace(path, -22,21, -18,17, -18,14, -13,14, -13,11, -7,5);
        trace(path, -18,14, -20,12, -20,10);
        return lamp((x,y) -> abs(x)<C && abs(y)<C && path[y+C][x+C],
            0xf4eaff, 0x9757ff, 235, 1.2, 0);
    }

    static double clamp(double x) { return Math.max(0, Math.min(1, x)); }
    static double falloff(double x) { return Math.exp(-x*x); }

    static int violetLight(double red, double green, double opacity) {
        int alpha = (int)Math.round(255 * clamp(opacity));
        return alpha == 0 ? 0 : alpha << 24 | (int)Math.round(red) << 16 | (int)Math.round(green) << 8 | 255;
    }

    // A fixed octagonal rim scales with the singularity. Only the four bent arcs rotate.
    static void singularity(BufferedImage rim, BufferedImage arcs) {
        double apothem = 4 * 4 * .862 * Math.cos(Math.PI / 8);
        for (int i=0;i<N;i++) for (int j=0;j<N;j++) {
            double x = i-C+.5, y = j-C+.5, t = Math.atan2(y,x), r = Math.hypot(x,y);
            double a = Math.abs(x), b = Math.abs(y);
            double d = Math.max(Math.max(a,b), (a+b)/Math.sqrt(2)) - apothem;
            double glint = falloff((d-.36)/.67), haze = falloff((d-.18)/1.64);
            double level = (.16*haze + .68*glint) * (.92 + .08*Math.cos(2*t+.9));
            rim.setRGB(i,j,violetLight(151+68*glint, 79+98*glint, level));

            if (r<10 || r>21) continue;
            double center = 15.38 + 1.52*Math.sin(4*t) + .48*Math.sin(2*t+.6);
            double width = 1.04 + .44*Math.cos(4*t-.8);
            double lit = clamp(.5 + (Math.cos(4*t-.36*(r-15.45)) + .71)*2.2);
            double body = clamp(.5 + width - Math.abs(r-center));
            double arc = (.19*falloff((r-center)/2.1) + .74*body)*lit;
            arcs.setRGB(i,j,violetLight(160+36*body, 92+62*body, arc));
        }
    }

    static int add(int rgb, int lamp) {
        int out = 0xff000000;
        for (int s=0;s<24;s+=8) {
            int v = (rgb>>s & 255) + (lamp>>s & 255) * (lamp>>>24) / 255;
            out |= Math.min(v, 255) << s;
        }
        return out;
    }

    static BufferedImage join(BufferedImage base, BufferedImage outer, BufferedImage middle,
                              BufferedImage inner, BufferedImage top, BufferedImage glow) {
        var img = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        for (int y=0;y<N;y++) for (int x=0;x<N;x++) {
            int c = base.getRGB(x, y);
            if (c == 0) continue;
            int cover = top.getRGB(x, y);
            if (cover != 0) c = cover;
            else c = add(add(add(c, outer.getRGB(x, y)), middle.getRGB(x, y)), inner.getRGB(x, y));
            // Keep the menu icon's 20 px silhouette independent of the startup animation.
            boolean shadow = oct(abs(x-C), abs(y-C), 10, 14);
            img.setRGB(x, y, shadow ? 0xff000000 : add(c, glow.getRGB(x, y)));
        }
        return img;
    }

    static void save(Path dir, String suffix, BufferedImage img) throws IOException {
        var file = dir.resolve("paradox-reactor"+suffix+".png");
        if (!ImageIO.write(img, "png", file.toFile())) throw new IOException("PNG writer unavailable");
    }

    static BufferedImage[] layers() {
        var base = make(ParadoxSprites::base);
        var top = make(ParadoxSprites::top);
        var outer = lamp(ParadoxSprites::outer, 0x661ecc, 0x5422be, 208, 2.1, 1);
        var middle = lamp(ParadoxSprites::middle, 0x994ff1, 0x7737de, 214, 1.9, -2);
        var iconInner = lamp(ParadoxSprites::inner, 0xc6a3ff, 0xaa63ff, 223, 1.3, 2);
        var glow = lamp(ParadoxSprites::window, 0x6732a8, 0x6c33c2, 120, 2.0, 0);
        var rim = lamp((x, y) -> oct(abs(x), abs(y), 12, 17), 0x9b66ff, 0x6c33c2, 192, 1.7, 0);
        for (int y=0;y<N;y++) for (int x=0;x<N;x++) {
            if (rim.getRGB(x, y) != 0) glow.setRGB(x, y, rim.getRGB(x, y));
        }
        // Keep the original straight segments in the static icon.
        var full = join(base, outer, middle, iconInner, top, glow);
        var edge = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        var inner = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
        singularity(edge, inner);
        return new BufferedImage[]{base, outer, middle, inner, top, glow, full, edge};
    }

    static BufferedImage rotate(BufferedImage img,double degrees){
        double s=Math.sin(Math.toRadians(degrees)), c=Math.cos(Math.toRadians(degrees));
        var rotated=new BufferedImage(N,N,BufferedImage.TYPE_INT_ARGB);
        for(int y=-C;y<C;y++)for(int x=-C;x<C;x++){
            int a=(int)Math.floor((x+0.5)*c-(y+0.5)*s)+C;
            int b=(int)Math.floor((x+0.5)*s+(y+0.5)*c)+C;
            if(a>=0 && b>=0 && a<N && b<N)rotated.setRGB(x+C,y+C,img.getRGB(a,b));
        }
        return rotated;
    }

    static BufferedImage zoom(BufferedImage img,int scale){
        var result=new BufferedImage(N*scale,N*scale,BufferedImage.TYPE_INT_ARGB);
        for(int y=0;y<N*scale;y++)for(int x=0;x<N*scale;x++)
            result.setRGB(x,y,img.getRGB(x/scale,y/scale));
        return result;
    }

    static void preview(BufferedImage base,BufferedImage outer,BufferedImage middle,
                        BufferedImage inner,BufferedImage top,BufferedImage glow,BufferedImage full)throws IOException{
        Path path=Files.createDirectories(Path.of("dist/paradox-preview"));
        ImageIO.write(zoom(full,6),"png",path.resolve("full-6x.png").toFile());
        var sheet=new BufferedImage(928,320,BufferedImage.TYPE_INT_RGB);
        var g=sheet.createGraphics();
        g.setColor(new java.awt.Color(pit));
        g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        for(int i=0;i<3;i++){
            int t=i*41;
            var frame=join(base,rotate(outer,t*0.38),rotate(middle,-t*0.65),rotate(inner,t*1.1),top,glow);
            g.drawImage(zoom(frame,3),16+i*304,16,null);
        }
        g.dispose();
        ImageIO.write(sheet,"png",path.resolve("ring-check.png").toFile());
    }

    public static void main(String[] args) throws IOException {
        boolean show = args.length == 1 && args[0].equals("--preview");
        var dir = Files.createDirectories(Path.of(args.length == 0 || show ? "assets/sprites" : args[0]));
        var imgs = layers();
        String[] suffix = {"", "-outer", "-middle", "-inner", "-top", "-glow", "-full", "-rim"};
        for (int i=0;i<suffix.length;i++) save(dir, suffix[i], imgs[i]);
        save(dir, "-arc", discharge());
        if (show) preview(imgs[0], imgs[1], imgs[2], imgs[3], imgs[4], imgs[5], imgs[6]);
    }
}

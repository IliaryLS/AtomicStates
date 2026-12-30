import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Build the seven 96 px reactor sprites. The collapse uses separate artwork in ParadoxLight.
 * Run java tools/ParadoxSprites.java [--preview] from the repository root.
 * An explicit directory instead of --preview writes just the seven PNGs there.
 */
public final class ParadoxSprites {
    static final int N = 96, C = N / 2, clear = -1;
    static final int pit = 0x242231, ink = 0x393845, recess = 0x484856, grey = 0x6e7080,
        steel = 0x989aa4, silver = 0xb0bac0;
    static final int deep = 0x392261, plum = 0x6236a2, iris = 0x9260d5, violet = 0xb67dff;

    // Pixel centres on either side of the common pivot are -1 and 0.
    static int abs(int i) { return i < 0 ? -1 - i : i; }
    static boolean oct(int a, int b, int r, int bevel) {
        return a < r && b < r && a + b < bevel;
    }

    interface Mask { boolean at(int x, int y); }
    interface Pixel { int at(int x, int y); }

    static int bevel(Mask m, int x, int y, int d, int shade, int face, int light) {
        boolean lit = !m.at(x + d, y) || !m.at(x, y - d);
        boolean dim = !m.at(x - d, y) || !m.at(x, y + d);
        if (lit && dim) {
            if (!m.at(x + d, y - d)) return light;
            if (!m.at(x - d, y + d)) return shade;
            return face;
        }
        return lit ? light : dim ? shade : face;
    }

    // The track floor has no gaps. Its shaded lips remain fixed under the turning emitters.
    static int base(int x, int y) {
        int a = abs(x), b = abs(y), u = Math.max(a, b), v = Math.min(a, b);
        if (!oct(a, b, 48, 89)) return clear;
        if (oct(a, b, 14, 20)) return pit;
        if (oct(a, b, 17, 24)) return 0x554f6c;
        if (oct(a, b, 20, 28)) return pit;
        if (oct(a, b, 25, 35)) return 0x4b465f;
        if (oct(a, b, 29, 41)) return pit;
        if (oct(a, b, 34, 48)) return 0x423d56;
        if (v < 6 && u >= 43) return x > y ? 0x9980ca : 0x674996;
        if (v < 12 && u >= 39) return x > y ? silver : steel;
        if (oct(a, b, 37, 52)) return ink;
        if (oct(a, b, 42, 59)) return x > y ? 0x5c5d70 : grey;
        return recess;
    }

    static boolean seat(int x, int y) {
        int a = abs(x), b = abs(y);
        return Math.max(a, b) < 48 && Math.min(a, b) >= 15 && a + b >= 54 && a + b < 89;
    }

    static boolean yoke(int x, int y) {
        int a = abs(x), b = abs(y);
        return Math.abs(a - b) < 14 && a + b >= 43 && a + b < 79;
    }

    static boolean window(int x, int y) {
        int a = abs(x), b = abs(y);
        return Math.abs(a - b) < 8 && a + b >= 55 && a + b < 71;
    }

    static int top(int x, int y) {
        int a = abs(x), b = abs(y), h = a + b, d = Math.abs(a - b);
        // Leave the pulsing rim exposed down to the smallest runtime silhouette.
        if (oct(a, b, 9, 13)) return 0;
        if (oct(a, b, 12, 17)) return deep;
        if (oct(a, b, 13, 18)) return ink;
        if (h >= 89) return clear;
        // Project the same upper-right light onto each diagonal clamp before shading its caps.
        int along = x >= 0 && y < 0 ? 1 : x < 0 && y >= 0 ? -1 : 0;
        if (window(x, y)) {
            int normal = x - y - 63 * along;
            return normal >= 4 ? violet : normal < -4 ? plum : iris;
        }
        if (yoke(x, y)) {
            if (h < 48) return x > y ? grey : recess;
            if (h < 55 || h >= 71) {
                int offset = x - y - (h < 55 ? 51 : 75) * along;
                if (along == 0) return offset >= 5 ? silver : offset < -5 ? grey : steel;
                if (h < 55) return offset > 0 ? silver : steel;
                return offset > 0 ? steel : grey;
            }
            return x > y ? grey : recess;
        }
        if (d < 18 && h >= 40 && h < 79) return recess;
        if (seat(x, y)) {
            if (h >= 79) return x > y ? silver : grey;
            return bevel(ParadoxSprites::seat, x, y, 5, grey, steel, silver);
        }
        if (Math.min(a, b) >= 12 && h >= 50) return recess;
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
            // The static menu icon shows the neutral (20 px) diameter.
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
        var outer = lamp(ParadoxSprites::outer, 0x6829ca, 0x5422be, 210, 2.3, 1);
        var middle = lamp(ParadoxSprites::middle, 0x9958fa, 0x7737de, 218, 2.05, -2);
        var inner = lamp(ParadoxSprites::inner, 0xc6a3ff, 0xaa63ff, 223, 1.3, 2);
        var glow = lamp(ParadoxSprites::window, 0x6230b6, 0x6c33c2, 133, 2.4, 0);
        var rim = lamp((x, y) -> oct(abs(x), abs(y), 12, 17), 0x9b66ff, 0x6c33c2, 192, 1.7, 0);
        for (int y=0;y<N;y++) for (int x=0;x<N;x++) {
            if (rim.getRGB(x, y) != 0) glow.setRGB(x, y, rim.getRGB(x, y));
        }
        var full = join(base, outer, middle, inner, top, glow);
        return new BufferedImage[]{base, outer, middle, inner, top, glow, full};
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
                        BufferedImage inner,BufferedImage top,BufferedImage glow)throws IOException{
        Path path=Files.createDirectories(Path.of("dist/paradox-preview"));
        ImageIO.write(zoom(join(base,outer,middle,inner,top,glow),6),"png",path.resolve("full-6x.png").toFile());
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
        String[] suffix = {"", "-outer", "-middle", "-inner", "-top", "-glow", "-full"};
        for (int i=0;i<suffix.length;i++) save(dir, suffix[i], imgs[i]);
        if (show) preview(imgs[0], imgs[1], imgs[2], imgs[3], imgs[4], imgs[5]);
    }
}

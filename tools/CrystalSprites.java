import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pixel sources for the two crystal items and their orange Myriad Alloy phases. */
public class CrystalSprites {
    private final BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);

    // Each row of a facet is a single span. Coordinates are pixel edges, not pixel centers.
    private void face(int color, int... xy) {
        for (int y = 0; y < icon.getHeight(); y++) {
            int left = icon.getWidth(), right = 0;
            for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
                int a = xy[j + 1], b = xy[i + 1];
                if ((a > y) == (b > y)) continue;
                double x = xy[j] + (xy[i] - xy[j]) * (y + .5 - a) / (b - a);
                left = Math.min(left, (int)Math.floor(x));
                right = Math.max(right, (int)Math.ceil(x));
            }
            for (int x = left; x < right; x++) icon.setRGB(x, y, 0xff000000 | color);
        }
    }

    private static final int[] fuel = {0, 0xffa94a73, 0xfff886b1, 0xffffd5e3};
    private static final int[] crystal = {0, 0xffb57523, 0xffeac34f, 0xffffeda9};
    private static final int[] alloy = {0, 0xffb83b2c, 0xffff8a47, 0xffffb87c};

    private void thorium(int[] colors) {
        // Two cells in back, one in front. All three have the same hexagonal end face.
        for (int x : new int[]{10, 24, 17}) {
            int y = x == 17 ? 19 : 9;
            for (int depth = 5; depth >= 0; depth--) {
                int u = x - depth / 2, v = y + depth;
                face(colors[depth == 0 ? 2 : 1], u,v-6, u+6,v-3, u+6,v+3, u,v+6, u-6,v+3, u-6,v-3);
            }
            face(colors[3], x-6,y-3, x,y-6, x+6,y-3, x+6,y+3, x+2,y+1, x+2,y-1);
        }
    }

    private void doralia(int[] colors) {
        int shade = colors[1], body = colors[2], light = colors[3];
        // The long crystals grow outwards behind two shorter foreground shards.
        face(shade, 1,8, 9,12, 16,26, 12,29, 4,21);
        face(body, 1,8, 9,12, 16,26, 8,19);
        face(light, 1,8, 9,12, 7,17);

        face(shade, 13,1, 20,9, 19,26, 12,30, 9,11);
        face(body, 13,1, 20,9, 19,26, 14,28);
        face(light, 13,1, 20,9, 14,15);

        face(shade, 28,5, 28,15, 20,30, 12,30, 18,15);
        face(body, 28,5, 28,15, 17,29, 13,29);
        face(light, 28,5, 28,15, 21,18);

        face(shade, 31,18, 27,26, 20,30, 15,30, 23,21);
        face(body, 31,18, 27,24, 18,29, 23,21);
        face(light, 31,18, 27,22, 23,21);

        face(shade, 4,17, 12,20, 17,30, 10,29, 6,25);
        face(body, 4,17, 12,20, 17,30);
        face(light, 4,17, 12,20, 11,23);
    }

    // Signed distance to the edges of three nested masks: silhouette, midtones and highlights.
    // Blending distances keeps all frames opaque or clear, using only the original alloy palette.
    private static double[][] fields(BufferedImage frame) {
        int[] pixels = frame.getRGB(0, 0, 32, 32, null, 0, 32);
        int[] value = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            int level = 0;
            while (level < alloy.length && pixels[i] != alloy[level]) level++;
            if (level == alloy.length) throw new IllegalArgumentException("Unexpected alloy color");
            value[i] = level;
        }
        var distance = new double[alloy.length][pixels.length];
        for (int layer = 1; layer < alloy.length; layer++) {
            for (int i = 0; i < value.length; i++) {
                boolean inside = value[i] >= layer;
                int min = 32*32*2;
                for (int j = 0; j < value.length; j++) {
                    if ((value[j] >= layer) == inside) continue;
                    int dx = i%32 - j%32, dy = i/32 - j/32;
                    min = Math.min(min, dx*dx + dy*dy);
                }
                distance[layer][i] = (inside ? 1 : -1) * (Math.sqrt(min) - .5);
            }
        }
        return distance;
    }

    private static void transition(File dir, int from, double[][] a, int to, double[][] b) throws IOException {
        for (int n = from + 1; n < to; n++) {
            double t = (n - from) / (double)(to - from);
            t = t*t*(3 - 2*t);
            var frame = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < 32*32; i++) {
                int level = 0;
                for (int k = 1; k < alloy.length; k++) {
                    if (a[k][i]*(1 - t) + b[k][i]*t >= 0) level = k;
                }
                frame.setRGB(i%32, i/32, alloy[level]);
            }
            ImageIO.write(frame, "png", new File(dir, "myriad-alloy" + n + ".png"));
        }
    }

    private static void phase(File dir, BufferedImage shape, int start, int center, int end) throws IOException {
        var sprites = new File("assets/sprites");
        var a = ImageIO.read(new File(sprites, "myriad-alloy" + start + ".png"));
        var b = ImageIO.read(new File(sprites, "myriad-alloy" + (end == 121 ? 1 : end) + ".png"));
        var key = fields(shape);
        transition(dir, start, fields(a), center - 1, key);
        for (int n = center - 1; n <= center + 1; n++) {
            ImageIO.write(shape, "png", new File(dir, "myriad-alloy" + n + ".png"));
        }
        transition(dir, center + 1, key, end, fields(b));
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected output directory");
        var dir = new File(args[0]);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        var thorium = new CrystalSprites();
        var doralia = new CrystalSprites();
        thorium.thorium(fuel);
        doralia.doralia(crystal);
        ImageIO.write(thorium.icon, "png", new File(dir, "crystal-thorium.png"));
        ImageIO.write(doralia.icon, "png", new File(dir, "doralia.png"));

        // Draw the same facets in orange. Frame 1 follows 120 at the loop seam.
        var alloyThorium = new CrystalSprites();
        var alloyDoralia = new CrystalSprites();
        alloyThorium.thorium(alloy);
        alloyDoralia.doralia(alloy);
        phase(dir, alloyDoralia.icon, 60, 72, 83);
        phase(dir, alloyThorium.icon, 97, 108, 121);
    }
}

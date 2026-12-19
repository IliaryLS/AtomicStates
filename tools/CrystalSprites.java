import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pixel sources for the two crystal items and their orange Myriad Alloy phases. */
public class CrystalSprites {
    private final BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);

    // Each row of a facet is a single span. Coordinates are pixel edges, not pixel centers.
    private void face(int color, int... xy) {
        // Enforce the direction rule on every edge, including the closing edge.
        for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
            int dx = Math.abs(xy[i] - xy[j]), dy = Math.abs(xy[i + 1] - xy[j + 1]);
            if (dx != 0 && dy != 0 && dx != dy) {
                throw new IllegalArgumentException("Off-grid facet at " + xy[i] + "," + xy[i + 1]);
            }
        }
        for (int y = 0; y < icon.getHeight(); y++) {
            int left = icon.getWidth(), right = 0;
            for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
                int a = xy[j + 1], b = xy[i + 1];
                if ((a > y) == (b > y)) continue;
                int slope = (xy[i] - xy[j]) / (b - a);
                int x = xy[j] + slope * (y - a);
                left = Math.min(left, Math.min(x, x + slope));
                right = Math.max(right, Math.max(x, x + slope));
            }
            for (int x = left; x < right; x++) icon.setRGB(x, y, color);
        }
    }

    private static final int[] fuel = {0, 0xff985173, 0xffff88c1, 0xffffdbec};
    private static final int[] crystal = {0, 0xffb57523, 0xffeac34f, 0xffffeda9};
    private static final int[] alloy = {0, 0xffb83b2c, 0xffff8a47, 0xffffb87c};

    private void thorium(int[] colors) {
        // Draw the partly overlapping fuel blocks from back to front.
        hexagon(colors, 11, 9);
        // Contact shadow where the lower block covers the back one.
        face(colors[1], 10,11, 16,11, 16,13, 10,13);
        hexagon(colors, 16, 19);
        hexagon(colors, 23, 9);
    }

    private void hexagon(int[] colors, int x, int y) {
        for (int d = 3; d >= 0; d--) {
            int u = x - d, v = y + d;
            face(colors[d == 0 ? 2 : 1], u-6,v-6, u,v-6, u+6,v, u+6,v+6, u,v+6, u-6,v);
        }
        face(colors[3], x-6,y-6, x,y-6, x+6,y, x+6,y+6);
    }

    private void doralia(int[] colors) {
        int shade = colors[1], body = colors[2], light = colors[3];
        // Four parallel shafts with staggered chisel tips, pointing up and left.
        face(shade, 14,5, 20,5, 30,15, 30,18, 27,21, 24,21, 14,11);
        face(body, 14,5, 20,5, 30,15, 30,18, 27,18);
        face(light, 14,5, 21,5, 25,9, 18,9);

        face(shade, 2,2, 11,2, 28,19, 28,24, 24,28, 19,28, 2,11);
        face(body, 2,2, 11,2, 28,19, 28,24, 24,24);
        face(light, 2,2, 12,2, 18,8, 8,8);

        face(shade, 4,13, 11,13, 21,23, 21,27, 18,30, 14,30, 4,20);
        face(body, 4,13, 11,13, 21,23, 21,27, 18,27);
        face(light, 4,13, 12,13, 16,17, 8,17);

        face(shade, 16,14, 22,14, 30,22, 30,25, 27,28, 24,28, 16,20);
        face(body, 16,14, 22,14, 30,22, 30,25, 27,25);
        face(light, 16,14, 23,14, 27,18, 20,18);
    }

    // Reveal the new facets along a 45-degree front. The offsets are in pixels
    // and keep the cuts away from small, detached corners of the two silhouettes.
    private static void transition(File dir, int from, BufferedImage a, int to, BufferedImage b) throws IOException {
        int span = to - from;
        for (int i = 1; i < span; i++) {
            var frame = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 32; x++) {
                    boolean change = switch (from) {
                        case 60 -> x + y >= 53 - (46*i + 10)/span;
                        case 73 -> x + y <= 5 + (47*i + 6)/span;
                        case 97 -> y + Math.abs(x - 15) <= 7 + (21*i + 1)/span;
                        case 109 -> x - y <= -15 + (31*i + 11)/span;
                        default -> throw new IllegalArgumentException("No transition from frame " + from);
                    };
                    frame.setRGB(x, y, (change ? b : a).getRGB(x, y));
                }
            }
            ImageIO.write(frame, "png", new File(dir, "myriad-alloy" + (from+i) + ".png"));
        }
    }

    private static void phase(File dir, BufferedImage shape, int start, int center, int end) throws IOException {
        var sprites = new File("assets/sprites");
        var a = ImageIO.read(new File(sprites, "myriad-alloy" + start + ".png"));
        var b = ImageIO.read(new File(sprites, "myriad-alloy" + (end == 121 ? 1 : end) + ".png"));
        transition(dir, start, a, center - 1, shape);
        for (int n = center - 1; n <= center + 1; n++) {
            ImageIO.write(shape, "png", new File(dir, "myriad-alloy" + n + ".png"));
        }
        transition(dir, center + 1, shape, end, b);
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

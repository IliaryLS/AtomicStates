import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** The two crystal icons and the rectangular shapes that suggest them in Myriad Alloy. */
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

    private void thorium() {
        // Draw the partly overlapping fuel blocks from back to front.
        hexagon(11, 9);
        // Contact shadow where the lower block covers the back one.
        face(fuel[1], 10,11, 16,11, 16,13, 10,13);
        hexagon(16, 19);
        hexagon(23, 9);
    }

    private void hexagon(int x, int y) {
        for (int d = 3; d >= 0; d--) {
            int u = x - d, v = y + d;
            face(fuel[d == 0 ? 2 : 1], u-6,v-6, u,v-6, u+6,v, u+6,v+6, u,v+6, u-6,v);
        }
        face(fuel[3], x-6,y-6, x,y-6, x+6,y, x+6,y+6);
        // A recessed stamp on the bevel and a small reflection on the front.
        face(fuel[2], x-3,y-5, x-1,y-5, x+2,y-2, x,y-2);
        face(fuel[3], x-4,y, x-2,y, x,y+2, x-2,y+2);
    }

    private void doralia() {
        int shade = crystal[1], body = crystal[2], light = crystal[3];
        // Four parallel shafts with staggered chisel tips, pointing up and left.
        face(shade, 14,5, 20,5, 30,15, 30,18, 27,21, 24,21, 14,11);
        face(body, 14,5, 20,5, 30,15, 30,18, 27,18);
        face(light, 14,5, 21,5, 25,9, 18,9);
        // Separate the two rear tips, then catch the light on the parallel ridges.
        face(body, 15,5, 17,5, 21,9, 19,9);

        face(shade, 2,2, 11,2, 28,19, 28,24, 24,28, 19,28, 2,11);
        face(body, 2,2, 11,2, 28,19, 28,24, 24,24);
        face(light, 2,2, 12,2, 18,8, 8,8);
        face(light, 12,10, 15,10, 18,13, 15,13);
        face(body, 5,4, 8,4, 10,6, 7,6);

        face(shade, 4,13, 11,13, 21,23, 21,27, 18,30, 14,30, 4,20);
        face(body, 4,13, 11,13, 21,23, 21,27, 18,27);
        face(light, 4,13, 12,13, 16,17, 8,17);
        face(light, 10,18, 13,18, 16,21, 13,21);

        face(shade, 16,14, 22,14, 30,22, 30,25, 27,28, 24,28, 16,20);
        face(body, 16,14, 22,14, 30,22, 30,25, 27,25);
        face(light, 16,14, 23,14, 27,18, 20,18);
        face(light, 22,19, 24,19, 26,21, 24,21);
    }

    // Alloy suggests each crystal arrangement with rectangles. The source icons
    // keep their own independent silhouettes, colors and shading.
    private void alloyCluster() {
        bar(18, 42, 7, 17);
        bar(9, 32, -4, 8);
        bar(16, 42, -16, -4);
        bar(29, 52, -8, 4);
    }

    private void alloyFuel() {
        bar(11, 29, -5, 10);
        bar(22, 40, -13, 2);
        bar(23, 41, 3, 18);
    }

    // u = x + y runs down the shaft, v = x - y across it.
    private void bar(int start, int end, int low, int high) {
        int width = high - low;
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                int u = x + y, v = x - y;
                if (u < start || u >= end || v < low || v >= high) continue;
                int level = v < low + width/3 ? 1 : v < low + width/2 + 1 ? 2 : 3;
                icon.setRGB(x, y, alloy[level]);
            }
        }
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

    // Each palette entry belongs to some of these five masks (low to high bits):
    // silhouette, body + highlight, shadow alone, body alone, highlight alone.
    private static final int[] masks = {0, 0b00101, 0b01011, 0b10011};

    // Search both axes for five edge pixels offset by 0,0,1,1,2 or 0,1,1,2,2.
    // Mark both sides so a correction can add or remove a boundary pixel.
    private static int countSteps(int[] frame, boolean[] marked) {
        int count = 0;
        for (int along : new int[]{1, 32}) {
            int across = 32 / along;
            for (int side : new int[]{-1, 1}) {
                for (int slope : new int[]{-1, 1}) {
                    int low = Math.max(0, -side) + Math.max(0, -2*slope);
                    int high = 32 - Math.max(0, side) - Math.max(0, 2*slope);
                    for (int y = low; y < high; y++) {
                        for (int x = 0; x + 4 < 32; x++) {
                            int start = x*along + y*across;
                            int edge = masks[frame[start]] & ~masks[frame[start + side*across]];
                            if (edge == 0) continue;
                            count += scanEdge(frame, marked, start, along, slope*across, side*across, edge);
                        }
                    }
                }
            }
        }
        return count;
    }

    private static int scanEdge(int[] frame, boolean[] marked, int start, int along, int step, int side, int edge) {
        int count = 0;
        for (int phase = 0; phase <= 1; phase++) {
            int shared = edge;
            for (int k = 1; k < 5 && shared != 0; k++) {
                int p = start + k*along + (k+phase)/2*step;
                shared &= masks[frame[p]] & ~masks[frame[p + side]];
            }
            if (shared == 0) continue;
            count += Integer.bitCount(shared);
            if (marked == null) continue;
            for (int k = 0; k < 5; k++) {
                int p = start + k*along + (k+phase)/2*step;
                marked[p] = marked[p + side] = true;
            }
        }
        return count;
    }

    private static int support(int[] pixels, int p, int color) {
        int score = 0;
        if (p%32 > 0 && pixels[p-1] == color) score++;
        if (p%32 < 31 && pixels[p+1] == color) score++;
        if (p >= 32 && pixels[p-32] == color) score++;
        if (p < pixels.length - 32 && pixels[p+32] == color) score++;
        return score;
    }

    // Move a boundary pixel to its previous or next state only. Each edit must
    // remove steps; break ties by preferring the most coherent color patches.
    private static void alignEdges(int[] prev, int[] frame, int[] next, int number) {
        while (true) {
            var marked = new boolean[frame.length];
            int count = countSteps(frame, marked);
            if (count == 0) return;
            int best = count, bestSupport = 0, position = -1, color = -1;
            for (int i = 0; i < frame.length; i++) {
                if (!marked[i]) continue;
                int original = frame[i];
                for (int value : new int[]{prev[i], next[i]}) {
                    if (value == original) continue;
                    frame[i] = value;
                    int score = countSteps(frame, null);
                    frame[i] = original;
                    if (score >= count) continue;
                    int gain = support(frame, i, value) - support(frame, i, original);
                    if (score < best || (score == best && gain > bestSupport)) {
                        best = score;
                        bestSupport = gain;
                        position = i;
                        color = value;
                    }
                }
            }
            if (position < 0) throw new IllegalStateException("Unresolved 2:1 steps in frame " + number);
            frame[position] = color;
        }
    }

    private static void transition(File dir, int from, double[][] a, int to, double[][] b) throws IOException {
        int span = to - from;
        var frames = new int[span + 1][32*32];
        for (int n = 0; n <= span; n++) {
            double t = n / (double)span;
            t = t*t*(3 - 2*t);
            for (int i = 0; i < 32*32; i++) {
                for (int k = 1; k < alloy.length; k++) {
                    if (a[k][i]*(1 - t) + b[k][i]*t >= 0) frames[n][i] = k;
                }
            }
        }
        for (int n = 1; n < span; n++) {
            alignEdges(frames[n-1], frames[n], frames[n+1], from + n);
            var frame = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
            for (int i = 0; i < 32*32; i++) frame.setRGB(i%32, i/32, alloy[frames[n][i]]);
            ImageIO.write(frame, "png", new File(dir, "myriad-alloy" + (from + n) + ".png"));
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
        thorium.thorium();
        doralia.doralia();
        ImageIO.write(thorium.icon, "png", new File(dir, "crystal-thorium.png"));
        ImageIO.write(doralia.icon, "png", new File(dir, "doralia.png"));

        // Render independent alloy shapes. Frame 1 follows 120 at the loop seam.
        var alloyThorium = new CrystalSprites();
        var alloyDoralia = new CrystalSprites();
        alloyThorium.alloyFuel();
        alloyDoralia.alloyCluster();
        phase(dir, alloyDoralia.icon, 60, 72, 83);
        phase(dir, alloyThorium.icon, 97, 108, 121);
    }
}

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Rebuild the two status icons and their effect masks with java tools/StatusSprites.java [directory]. */
public class StatusSprites {
    static final int violet = 0xb67dff, lilac = 0xe1c9ff, purple = 0x8055c5;
    static final int ice = 0x6ecdec, frost = 0xc3f5ff;
    static final int amber = 0xffb360;
    final BufferedImage image;

    StatusSprites(int size) {
        image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    }

    // All polygon segments meet on an integer grid, with no antialiasing.
    void polygon(int color, int... xy) {
        int n = image.getWidth();
        for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
            int dx = xy[j] - xy[i], dy = xy[j + 1] - xy[i + 1];
            if (dx != 0 && dy != 0 && Math.abs(dx) != Math.abs(dy))
                throw new IllegalArgumentException("Off-grid slope at " + xy[i] + "," + xy[i + 1]);
        }
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
            boolean in = false;
            for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
                int dx = xy[j] - xy[i], dy = xy[j + 1] - xy[i + 1];
                if ((xy[i + 1] > y) == (xy[j + 1] > y)) continue;
                if (x + 0.5 < xy[i] + (y + 0.5 - xy[i + 1]) * dx / dy) in = !in;
            }
            if (in) image.setRGB(x, y, 0xff000000 | color);
        }
    }

    // Two opposed hooks. Rotate only the silhouette so the upper arm stays lighter.
    static StatusSprites daze() {
        var s = new StatusSprites(32);
        s.polygon(violet, 9,7, 23,7, 29,13, 29,15, 26,15, 24,13, 9,13);
        s.polygon(lilac, 3,9, 9,3, 10,3, 10,17, 9,17, 3,11);
        int[] upper = s.image.getRGB(0, 0, 32, 32, null, 0, 32);
        for (int i = 0; i < upper.length; i++) {
            if (upper[i] == 0) continue;
            int color = upper[i] == (0xff000000 | violet) ? purple : lilac;
            s.image.setRGB(31 - i % 32, 31 - i / 32, 0xff000000 | color);
        }
        return s;
    }

    // The gap cuts through the shield. Only the exposed rim is still hot.
    static StatusSprites embrittled() {
        var s = new StatusSprites(32);
        s.polygon(ice, 3,7, 7,3, 16,3, 16,9, 11,14, 16,19, 11,24, 3,16);
        s.polygon(frost, 3,7, 7,3, 16,3, 16,7, 9,7, 3,13);
        s.polygon(ice, 17,14, 21,10, 21,4, 26,4, 29,7, 29,18, 18,29, 16,29, 13,26, 21,18);
        s.polygon(amber, 17,14, 21,10, 21,4, 24,4, 24,11, 21,14, 25,18, 15,28, 13,26, 21,18);
        return s;
    }

    static StatusSprites turn() {
        var s = new StatusSprites(16);
        s.polygon(0xffffff, 1,10, 6,5, 9,5, 9,1, 10,1, 15,6, 15,8, 10,13, 9,13, 9,9, 7,9, 1,15);
        return s;
    }

    static StatusSprites splinter() {
        var s = new StatusSprites(16);
        s.polygon(0xffffff, 2,8, 9,1, 14,1, 14,4, 10,8, 10,10, 5,15, 2,15);
        return s;
    }

    static StatusSprites crack() {
        var s = new StatusSprites(32);
        s.polygon(0xffffff, 21,1, 24,1, 24,5, 15,14, 21,20, 10,31, 8,31, 8,28, 16,20, 10,14, 21,3);
        s.polygon(0xffffff, 15,15, 21,15, 26,10, 26,12, 21,17, 15,17);
        return s;
    }

    void save(Path dir, String name) throws IOException {
        if (!ImageIO.write(image, "png", dir.resolve(name + ".png").toFile()))
            throw new IOException("PNG writer unavailable");
    }

    public static void main(String[] args) throws IOException {
        Path dir = Files.createDirectories(Path.of(args.length == 0 ? "assets/sprites" : args[0]));
        daze().save(dir, "daze");
        embrittled().save(dir, "embrittled");
        turn().save(dir, "daze-turn");
        crack().save(dir, "embrittled-crack");
        splinter().save(dir, "embrittled-shard");
    }
}

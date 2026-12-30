import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Rebuild the two status icons and their effect masks with java tools/StatusSprites.java [directory]. */
public class StatusSprites {
    static final int lilac = 0xcfafff, violet = 0xac88ec, purple = 0x7a55b9;
    static final int frost = 0xc6f4ff, ice = 0x8bd7ef, blue = 0x79c1e2, shadow = 0x5a95c8;
    static final int white = 0xffffff;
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

    // Keep the open channel of the spiral legible after the editor outlines it.
    static StatusSprites daze() {
        var s = new StatusSprites(32);
        s.polygon(violet, 3,11, 11,3, 21,3, 29,11, 29,18, 23,24, 16,24, 11,19, 11,15,
                15,11, 19,11, 20,12, 16,16, 16,17, 18,19, 20,19, 24,15, 24,13,
                19,8, 13,8, 8,13, 8,20, 13,25, 13,27, 11,29, 10,29, 3,22);
        s.polygon(lilac, 3,11, 11,3, 21,3, 26,8, 13,8, 10,11);
        s.polygon(purple, 3,16, 6,19, 8,19, 8,20, 13,25, 13,27, 11,29, 10,29, 3,22);
        s.polygon(purple, 11,17, 14,17, 18,21, 21,21, 29,13, 29,18, 23,24, 16,24, 11,19);
        return s;
    }

    // Offset the two facets along the fracture and chip the lower left corner.
    static StatusSprites embrittled() {
        var s = new StatusSprites(32);
        s.polygon(ice, 5,12, 14,3, 16,3, 22,9, 15,16, 14,16, 14,12, 7,19, 5,19);
        s.polygon(shadow, 10,23, 18,15, 18,19, 26,11, 27,11, 27,20, 18,29, 16,29);
        s.polygon(frost, 5,12, 14,3, 16,3, 20,7, 15,7, 10,12);
        s.polygon(blue, 10,23, 18,15, 18,19, 26,11, 27,11, 27,16, 21,22,
                16,22, 13,25, 12,25);
        s.polygon(ice, 3,26, 3,24, 5,22, 9,26, 6,29);
        s.polygon(shadow, 3,26, 9,26, 6,29);
        return s;
    }

    // The unit sits at the empty center of this orbit. Spin the mask about that pivot.
    static StatusSprites turn() {
        var s = new StatusSprites(32);
        s.polygon(white, 18,2, 22,2, 27,7, 27,10, 22,5, 18,5);
        s.polygon(white, 11,3, 13,1, 15,1, 17,3, 14,6);
        return s;
    }

    static StatusSprites splinter() {
        var s = new StatusSprites(16);
        s.polygon(white, 2,7, 8,1, 14,1, 14,6, 5,15, 2,15);
        return s;
    }

    // Two short fracture marks outside the unit silhouette.
    static StatusSprites crack() {
        var s = new StatusSprites(32);
        s.polygon(white, 3,10, 3,7, 7,3, 7,6);
        s.polygon(white, 9,4, 11,2, 13,4, 11,6);
        s.polygon(white, 25,29, 25,26, 29,22, 29,25);
        s.polygon(white, 19,28, 21,26, 23,28, 21,30);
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

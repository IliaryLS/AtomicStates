import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Editable Skim pixel geometry. Run with JDK 17 from the repository root. */
public final class SkimSprite {
    private static final int half = 37, height = 54, pad = 4;
    private static final int dark = 0x414455, slate = 0x565666, steel = 0x6e7080, edge = 0x989aa4;
    private static final int glass = 0x537a96, ice = 0x8abcd1;
    private static final BufferedImage body = layer(), cell = layer();

    private static BufferedImage layer() {
        return new BufferedImage((half + pad) * 2, height + pad * 2, BufferedImage.TYPE_INT_ARGB);
    }

    // Vertices measure distance from the centreline and depth from the nose.
    // Rasterize one half on pixel centres, then reflect it onto the other half.
    private static void face(BufferedImage image, int rgb, int... xy) {
        var shape = new Polygon();
        for (int i = 0; i < xy.length; i += 2) {
            int x = xy[i], y = xy[i + 1], next = (i + 2) % xy.length;
            int dx = Math.abs(x - xy[next]), dy = Math.abs(y - xy[next + 1]);
            if (x < 0 || x > half || y < 0 || y > height || (dx != 0 && dy != 0 && dx != dy)) {
                throw new IllegalArgumentException("Invalid edge from " + x + ", " + y);
            }
            shape.addPoint(x, y);
        }
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < half; x++) {
                if (!shape.contains(x + 0.5, y + 0.5)) continue;
                int right = half + pad + x;
                if (image == cell && body.getRGB(right, y + pad) == 0) throw new AssertionError("Unbacked team colour");
                image.setRGB(right, y + pad, 0xff000000 | rgb);
                image.setRGB(half + pad - 1 - x, y + pad, 0xff000000 | rgb);
            }
        }
    }

    public static void main(String[] args) throws IOException {
        var dir = Path.of(args.length == 0 ? "assets/sprites" : args[0]);
        Files.createDirectories(dir);

        // Flying wing with clipped tips and recessed trailing edges.
        face(body, dark, 0,0, 2,0, 37,35, 37,44, 35,46, 32,46, 26,40, 24,40,
            13,51, 11,51, 5,45, 5,49, 0,54);
        face(body, slate, 0,0, 2,0, 37,35, 37,42, 34,42, 27,35, 23,35,
            17,41, 9,41, 0,32);
        face(body, steel, 0,0, 2,0, 37,35, 37,40, 35,40, 28,33, 21,33, 9,21, 0,21);
        face(body, edge, 0,0, 2,0, 31,29, 24,29, 0,5);
        face(body, 0xb0bac0, 0,0, 2,0, 13,11, 6,11, 0,5);

        // Engine nacelles, recessed exhausts and team panels.
        face(body, dark, 7,12, 17,22, 17,40, 13,44, 7,44);
        face(body, steel, 8,13, 16,21, 16,32, 11,37, 8,37);
        face(cell, 0xe3a880, 10,18, 15,23, 15,30, 10,35);
        face(cell, 0xefe4ca, 10,18, 15,23, 15,26, 10,31);
        face(body, glass, 8,40, 15,40, 15,43, 8,43);
        face(body, ice, 9,40, 14,40, 14,42, 9,42);

        // Slim central cockpit and keel.
        face(body, dark, 0,5, 7,12, 7,40, 4,43, 4,46, 0,50);
        face(body, slate, 0,20, 5,25, 5,39, 3,41, 3,45, 0,48);
        face(body, steel, 0,22, 5,27, 5,32, 0,37);
        face(body, dark, 0,5, 6,11, 6,22, 0,28);
        face(body, glass, 0,8, 4,12, 4,21, 0,25);
        face(body, ice, 0,8, 4,12, 4,16, 0,20);
        face(body, 0xc4dde8, 0,8, 3,11, 0,14);

        ImageIO.write(body, "png", dir.resolve("skim.png").toFile());
        ImageIO.write(cell, "png", dir.resolve("skim-cell.png").toFile());
    }
}

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** JDK 17+: java tools/McvCells.java [--write] from the repository root. */
public class McvCells {
    private static final Path sprites = Path.of("assets", "sprites");

    // The unit renderer multiplies -cell by the live team color. Convert the
    // baked Sharded panels to the three tones of the default core team mask.
    private static int mask(int argb) {
        return switch (argb) {
            case 0xffffd27e -> 0xffffffff;
            case 0xffeab678, 0xffe6b579 -> 0xffdcc6c6;
            case 0xffd4806b -> 0xff9d7e7e;
            default -> 0;
        };
    }

    private static BufferedImage read(String name) throws IOException {
        return ImageIO.read(sprites.resolve(name + ".png").toFile());
    }

    private static void convert(String unit, String source, boolean write) throws IOException {
        var body = read(unit);
        var team = read(source + "-team");
        int w = body.getWidth(), h = body.getHeight();
        int dx = w - team.getWidth(), dy = h - team.getHeight();
        if (dx < 0 || dy < 0 || dx % 2 != 0 || dy % 2 != 0)
            throw new IllegalStateException("Cannot center " + source + "-team on " + unit);
        var cell = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int count = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sx = x - dx / 2, sy = y - dy / 2;
                int panel = sx >= 0 && sy >= 0 && sx < team.getWidth() && sy < team.getHeight()
                        ? team.getRGB(sx, sy) : 0;
                int pixel = body.getRGB(x, y);
                if ((panel >>> 24) == 0 && mask(pixel) == 0) continue;
                if (panel != pixel || mask(panel) == 0)
                    throw new IllegalStateException(unit + " panel mismatch at " + x + "," + y);
                cell.setRGB(x, y, mask(panel));
                count++;
            }
        }
        if (count == 0) throw new IllegalStateException("Empty mask for " + unit);
        if (write) ImageIO.write(cell, "png", sprites.resolve(unit + "-cell.png").toFile());
        var actual = read(unit + "-cell");
        if (actual.getWidth() != w || actual.getHeight() != h ||
                !Arrays.equals(cell.getRGB(0, 0, w, h, null, 0, w),
                               actual.getRGB(0, 0, w, h, null, 0, w)))
            throw new IllegalStateException("Outdated " + unit + "-cell.png");
        System.out.printf("%s-cell: %dx%d, %d team pixels%n", unit, w, h, count);
    }

    public static void main(String[] args) throws IOException {
        if (args.length > 1 || (args.length == 1 && !args[0].equals("--write")))
            throw new IllegalArgumentException("Expected no arguments or --write");
        boolean write = args.length == 1;
        convert("aleph", "aleph", write);
        // The original Bet and Gimel layers were saved under each other's names.
        convert("bet", "gimel", write);
        convert("gimel", "bet", write);
    }
}

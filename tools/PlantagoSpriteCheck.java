import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.imageio.ImageIO;

/** JDK 17+, from the repository root: java tools/PlantagoSpriteCheck.java [assets] */
public class PlantagoSpriteCheck {
    static final String[] ids = {"plantago", "centaurea", "lilium", "nelumbo", "lycoris", "bulbil", "unlimited-drone"};
    static final Set<Integer> palette = Set.of(0xffb0bac0, 0xff989aa4, 0xff6e7080, 0xffffb6c1, 0xffb27f87);

    static BufferedImage read(Path path) throws IOException {
        var image = ImageIO.read(path.toFile());
        if (image == null) throw new IOException("Unreadable PNG " + path);
        return image;
    }

    static void check(String id, BufferedImage body, BufferedImage cell) {
        int w = body.getWidth(), h = body.getHeight();
        if (cell.getWidth() != w || cell.getHeight() != h) throw new IllegalArgumentException("canvas mismatch");
        if (w % 2 != 0 || h % 2 != 0) throw new IllegalArgumentException("odd canvas size " + w + "x" + h);
        int[] b = body.getRGB(0, 0, w, h, null, 0, w);
        int[] c = cell.getRGB(0, 0, w, h, null, 0, w);
        var colors = new HashSet<Integer>();
        var blocks = new boolean[b.length];
        var edge = new boolean[b.length];
        int area = 0, pink = 0, team = 0, margin = Math.min(w, h);
        for (int i = 0; i < b.length; i++) {
            int x = i % w, y = i / w, a = b[i] >>> 24, t = c[i] >>> 24;
            if ((a != 0 && a != 255) || (t != 0 && t != 255))
                throw new IllegalArgumentException("partial alpha at " + x + "," + y);
            if (t != 0) {
                if (a == 0) throw new IllegalArgumentException("cell outside body at " + x + "," + y);
                // UnitType.drawCell tints these source shades with the active team color.
                if (c[i] != 0xffffffff && c[i] != 0xffdcc6c6)
                    throw new IllegalArgumentException("unexpected cell color " + Integer.toHexString(c[i]));
                team++;
            }
            if (a == 0) continue;
            margin = Math.min(margin, Math.min(Math.min(x, w-1-x), Math.min(y, h-1-y)));
            if (margin < 4) throw new IllegalArgumentException("less than 4px clearance at " + x + "," + y);
            colors.add(b[i]);
            area++;
            if (b[i] == 0xffffb6c1 && t == 0) pink++;
            if (b[i] == b[i+1] && b[i] == b[i+w] && b[i] == b[i+w+1])
                blocks[i] = blocks[i+1] = blocks[i+w] = blocks[i+w+1] = true;
            edge[i] = (b[i-1] & b[i+1] & b[i-w] & b[i+w]) >>> 24 == 0;
        }
        if (team == 0 || pink == 0) throw new IllegalArgumentException("empty cell or missing visible #ffb6c1");
        if (!colors.equals(palette)) throw new IllegalArgumentException("unexpected body palette " +
            colors.stream().map(Integer::toHexString).sorted().toList());

        // Count straight three-pixel runs. Corners and short segments cannot establish polygon angles.
        int flat = 0, axis = 0, diagonal = 0, other = 0;
        for (int i = 0; i < b.length; i++) {
            if (blocks[i]) flat++;
            if (!edge[i]) continue;
            if ((edge[i-1] && edge[i+1]) || (edge[i-w] && edge[i+w])) axis++;
            else if ((edge[i-w-1] && edge[i+w+1]) || (edge[i-w+1] && edge[i+w-1])) diagonal++;
            else other++;
        }
        System.out.printf(Locale.ROOT, "%-10s %dx%d margin=%dpx colors=%d body=%dpx " +
            "same-color-2x2=%.1f%% pink=%.1f%% cell=%.1f%% edge(axis/45/other)=%d/%d/%d%n",
            id, w, h, margin, colors.size(), area, 100d*flat/area, 100d*pink/area, 100d*team/area,
            axis, diagonal, other);
    }

    static void checkOres(Path dir) throws IOException {
        for (String stage : new String[]{"normal", "poor", "trace"}) {
            String name = "ore-doralia-" + stage;
            var base = read(dir.resolve(name + ".png"));
            for (int i = 1; i <= 3; i++) {
                var icon = read(dir.resolve(name + i + ".png"));
                var floor = read(dir.resolve("ore-un-" + stage + i + ".png"));
                for (var image : new BufferedImage[]{base, icon, floor}) {
                    if (image.getWidth() != 32 || image.getHeight() != 32)
                        throw new IllegalArgumentException(name + i + " expected a 32x32 tile");
                }
                int shadows = 0, crystals = 0;
                for (int y = 0; y < 32; y++) {
                    for (int x = 0; x < 32; x++) {
                        int src = icon.getRGB(x, y), tile = floor.getRGB(x, y);
                        if (i == 1 && src != base.getRGB(x, y))
                            throw new IllegalArgumentException(name + " base differs from first icon");
                        if (src == 0 && tile == 0x66b9781b) {
                            shadows++;
                        } else if (src != tile || (src != 0 && src >>> 24 != 255)) {
                            throw new IllegalArgumentException(name + i + " invalid shadow or facet at " + x + "," + y);
                        } else if (src != 0) {
                            crystals++;
                        }
                    }
                }
                if (shadows == 0 || crystals == 0)
                    throw new IllegalArgumentException(name + i + " missing shadow or crystal");
            }
        }
        System.out.println("PASS Doralia: 3 base icons, 9 unshaded icon sources and 9 shaded terrain variants");
    }

    public static void main(String[] args) throws IOException {
        Path sprites = Path.of(args.length == 0 ? "assets" : args[0], "sprites");
        int failed = 0;
        for (String id : ids) {
            try {
                check(id, read(sprites.resolve(id + ".png")), read(sprites.resolve(id + "-cell.png")));
            } catch (IOException | IllegalArgumentException e) {
                System.err.println(id + ": " + e.getMessage());
                failed++;
            }
        }
        if (failed != 0) throw new AssertionError(failed + " sprite pair(s) failed");
        checkOres(sprites.resolve("blocks/environment"));
    }
}

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Rebuild the eight 4x4 Sundial source sprites with JDK 17.
 * Run java tools/SundialSprites.java [output-directory] from the repository root.
 * PatchEditor generates the separate sprites/generated entries on a clean import.
 */
public class SundialSprites {
    static final int size = 128, centre = size / 2, clear = -1;
    static final int ink = 0x404049, recess = 0x4a4b53, grey = 0x6e7080, steel = 0x989aa4, silver = 0xb0bac0;
    static final int bronze = 0x8c672f, brass = 0xd4aa55, gold = 0xf5df92;
    static final int blue = 0x4b7c96, ice = 0x8abcd1, glint = 0xdcf5ff;

    // Evaluate at pixel centres. Rotate the shape before shading, keeping the light at the upper right.
    interface Mask {
        boolean at(int x, int y);

        default Mask or(Mask b)  { return (x, y) -> at(x, y) || b.at(x, y); }
        default Mask and(Mask b) { return (x, y) -> at(x, y) && b.at(x, y); }
        default Mask sub(Mask b) { return (x, y) -> at(x, y) && !b.at(x, y); }
        default Mask shift(int dx, int dy) { return (x, y) -> at(x - dx, y - dy); }

        default Mask turn(int quarters) {
            return switch (quarters) {
                case 0 -> this;
                case 1 -> (x, y) -> at(y, size - 1 - x);
                case 2 -> (x, y) -> at(size - 1 - x, size - 1 - y);
                case 3 -> (x, y) -> at(size - 1 - y, x);
                default -> throw new IllegalArgumentException("Expected a quarter turn");
            };
        }

        default Mask four() { return or(turn(1)).or(turn(2)).or(turn(3)); }

        // Match Arc Pixmaps.outline for the 4 px stroke configured in sundial.json.
        default Mask outline() {
            Mask result = this;
            for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
                if (x * x + y * y <= 16) result = result.or(shift(x, y));
            }
            return result;
        }
    }

    static Mask box(int l, int t, int r, int b) {
        return (x, y) -> x >= l && x < r && y >= t && y < b;
    }

    static Mask oct(int l, int t, int r, int b, int cut) {
        return box(l, t, r, b).and((x, y) ->
            Math.min(x - l, r - 1 - x) + Math.min(y - t, b - 1 - y) >= cut);
    }

    static Mask ringFace(int radius, int cut) {
        int l = centre - radius, r = centre + radius;
        return oct(l, l, r, r, cut);
    }

    // Diagonal rectangle along the top-left to bottom-right axis.
    static Mask strip(int start, int end, int halfWidth) {
        return (x, y) -> x + y + 1 >= start && x + y + 1 < end && Math.abs(x - y) <= halfWidth;
    }

    // Screen-space x - y at the centre of a turned strip. Increasing x - y faces the light.
    static int lightAxis(int quarter, int diagonal) {
        return quarter == 1 ? size - diagonal : quarter == 3 ? diagonal - size : 0;
    }

    interface Paint { int at(int x, int y); }

    // Broad, uninterrupted facets on small diagonal parts, without a second edge along a fork.
    static Paint facets(int axis, int halfFace, int dark, int face, int light) {
        return (x, y) -> {
            int distance = x - y - axis;
            return distance > halfFace ? light : distance < -halfFace ? dark : face;
        };
    }

    static class Layer {
        final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final Mask body;

        Layer() { this((x, y) -> false); }
        Layer(Mask body) { this.body = body; }

        void fill(Mask mask, Paint paint) {
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                if (!mask.at(x, y)) continue;
                int rgb = paint.at(x, y);
                image.setRGB(x, y, rgb == clear ? 0 : 0xff000000 | rgb);
            }
        }

        void put(Mask mask, int color) { fill(mask, (x, y) -> color); }

        void over(Layer top) {
            for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                int color = top.image.getRGB(x, y);
                if ((color >>> 24) != 0) image.setRGB(x, y, color);
            }
        }

        void bevel(Mask m, int n, int dark, int face, int light) {
            fill(m, (x, y) -> {
                boolean lit = !m.at(x + n, y) || !m.at(x, y - n);
                boolean shade = !m.at(x - n, y) || !m.at(x, y + n);
                if (lit && shade) {
                    if (!m.at(x + n, y - n)) return light;
                    if (!m.at(x - n, y + n)) return dark;
                    return face;
                }
                return lit ? light : shade ? dark : face;
            });
        }

        void metal(Mask m, int n) { bevel(m, n, grey, steel, silver); }

        void save(Path dir, String suffix) throws IOException {
            Path file = dir.resolve("sundial" + suffix + ".png");
            if (!ImageIO.write(image, "png", file.toFile())) throw new IOException("No PNG writer");
        }
    }

    static Layer base() {
        Layer l = new Layer();
        l.fill(ringFace(64, 7), (x, y) -> x > y ? silver : grey);
        l.put(ringFace(58, 12), grey);
        l.put(ringFace(52, 15), recess);
        // Extend the rail under the corner seats. A butt joint here exposes the dark bed.
        l.put(ringFace(46, 14), steel);
        l.bevel(ringFace(40, 11), 4, silver, grey, grey);
        l.put(ringFace(36, 10), recess);

        Mask tick = box(58, 2, 70, 6);
        Mask arrow = box(46, 2, 52, 8).and((x, y) -> x - y >= 44);
        Mask marks = tick.or(arrow).or((x, y) -> arrow.at(size - 1 - x, y)).four();
        l.fill(marks, (x, y) -> x > y ? gold : brass);
        l.put(oct(56, 6, 72, 22, 3).four(), steel);
        l.put(box(60, 10, 68, 20).four(), brass);

        // This scale appears through the gaps between the moving parts.
        Mask scale = ringFace(29, 9).sub(ringFace(26, 8))
            .or(box(61, 28, 67, 36).four()).or(strip(79, 90, 2).four());
        l.put(scale, brass);

        Mask corner = oct(4, 4, 36, 36, 6).and((x, y) -> x + y + 1 <= 51);
        Mask slots = box(17, 0, 23, 10).or(box(0, 17, 10, 23));
        Mask inset = strip(27, 44, 4);
        for (int i = 0; i < 4; i++) {
            l.bevel(corner.turn(i), 4, bronze, brass, gold);
            l.fill(slots.turn(i), (x, y) -> x > y ? silver : grey);
            // A recessed steel slot catches light on its lower-left side.
            int axis = lightAxis(i, 35);
            l.fill(inset.turn(i), (x, y) -> x - y < axis ? steel : grey);
        }
        return l;
    }

    // TL, TR, BR, BL. Each wing moves 14 source pixels along both axes at full warmup.
    static Layer wing(int i) {
        Mask shell = oct(28, 28, 51, 51, 7).and((x, y) -> x + y < 91).turn(i);
        Mask cap = strip(62, 71, 4).turn(i);
        Mask fork = strip(74, 87, 9).sub(strip(80, 100, 3)).turn(i);
        Layer l = new Layer(shell.or(cap));
        l.put(l.body.outline(), ink);
        l.metal(shell, 3);
        // Keep the middle face flat where the rotor crosses the wing shoulders.
        int plane = lightAxis(i, 77);
        l.put(shell.and((x, y) -> Math.abs(x - y - plane) < 8), steel);
        int halfFace = i % 2 == 0 ? 6 : 3;
        l.fill(fork, facets(lightAxis(i, 80), halfFace, bronze, brass, gold));
        l.fill(cap, facets(lightAxis(i, 66), 1, bronze, brass, gold));
        return l;
    }

    static Mask diamond(int radius) {
        return (x, y) -> Math.abs(x * 2 + 1 - size) + Math.abs(y * 2 + 1 - size) <= 2 * radius;
    }

    static Layer rotor() {
        Mask hub = ringFace(24, 8);
        Mask arms = oct(53, 22, 75, 50, 6).four();
        Mask bosses = oct(59, 18, 69, 28, 1).four();
        Layer l = new Layer(hub.or(arms).or(bosses));
        l.put(l.body.outline(), ink);
        l.metal(arms, 4);

        // Match the lit side of each pair of rods and let their ends overlap the caps and hub.
        Mask rods = box(61, 25, 67, 42).four();
        l.bevel(rods, 2, bronze, brass, gold);
        l.bevel(bosses, 2, bronze, brass, gold);

        l.metal(hub, 4);
        Mask rim = ringFace(17, 5);
        l.fill(rim, (x, y) -> {
            if (!rim.at(x + 3, y - 3)) return gold;
            if (!rim.at(x - 3, y + 3)) return bronze;
            return brass;
        });
        l.put(ringFace(11, 3), recess);
        // Only bridge the opening. Repainting the outer band would notch the rim.
        l.put(box(62, 53, 66, 60).four(), brass);
        l.fill(diamond(10), facets(0, 7, blue, ice, glint));
        l.put(diamond(4), glint);
        return l;
    }

    static void checkAssembly(Layer rotor, Layer assembly, Mask bodies) {
        Mask stroke = bodies.outline();
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            // Drawf.spinSprite crossfades adjacent quarter turns.
            if ((rotor.image.getRGB(x, y) >>> 24) != (rotor.image.getRGB(size - 1 - y, x) >>> 24))
                throw new IllegalStateException("Rotor silhouette changes on rotation");
            if (bodies.at(x, y)) continue;
            int expected = stroke.at(x, y) ? 0xff000000 | ink : 0;
            if (assembly.image.getRGB(x, y) != expected)
                throw new IllegalStateException("Build preview differs at " + x + "," + y);
        }
    }

    public static void main(String[] args) throws IOException {
        Path out = Path.of(args.length == 0 ? "assets/sprites" : args[0]);
        Files.createDirectories(out);
        Layer base = base(), rotor = rotor(), assembly = new Layer();
        base.save(out, "-base");
        rotor.save(out, "");

        Mask bodies = rotor.body;
        String[] names = {"tl", "tr", "br", "bl"};
        for (int i = 0; i < names.length; i++) {
            Layer wing = wing(i);
            wing.save(out, "-wing-" + names[i]);
            assembly.over(wing);
            bodies = bodies.or(wing.body);
        }
        assembly.over(rotor);
        checkAssembly(rotor, assembly, bodies);
        base.over(assembly);
        base.save(out, "-full");

        // DrawBlockParts outlines the plan automatically. Keep overlaps inside the
        // assembly but drop the exposed stroke so the plan receives it exactly once.
        Mask keep = bodies;
        assembly.put((x, y) -> !keep.at(x, y), clear);
        assembly.save(out, "-preview");
    }
}

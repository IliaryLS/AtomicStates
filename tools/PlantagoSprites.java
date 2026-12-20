import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Editable, north-facing miner sprites and the three depleted Doralia ore stages. JDK 17+.
 * Run from the repo root with {@code java tools/PlantagoSprites.java assets/sprites}. */
public final class PlantagoSprites {
    static final int shadow = 0x414455, dark = 0x565666, steel = 0x6e7080;
    static final int grey = 0x989aa4, rim = 0xb0bac0, white = 0xe5edf2;
    static final int blue = 0x416d9c, azure = 0x689bce, ice = 0xabdffa;
    static final int ash = 0xc6ccd5, pearl = 0xfafbff;
    static final int amber = 0x996b37, gold = 0xeac34f, sun = 0xffed9e;
    static final int team = 0xe3a880, teamLight = 0xefe4ca;

    // Coordinates are pixel edges. Test pixel centres; do not antialias.
    static Polygon polygon(int w, int h, int... xy) {
        var shape = new Polygon();
        for (int i = 0; i < xy.length; i += 2) {
            int x = xy[i], y = xy[i+1], j = (i+2) % xy.length;
            int dx = Math.abs(x - xy[j]), dy = Math.abs(y - xy[j+1]);
            if (x < 0 || x > w || y < 0 || y > h || dx != 0 && dy != 0 && dx != dy) {
                throw new IllegalArgumentException("Invalid facet: " + x + "," + y + " -> " + xy[j] + "," + xy[j+1]);
            }
            shape.addPoint(x, y);
        }
        return shape;
    }

    static BufferedImage image(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    }

    static void write(BufferedImage img, Path dir, String name) throws IOException {
        ImageIO.write(img, "png", dir.resolve(name + ".png").toFile());
    }

    // Draw both halves from the centreline. Leave 4 px for the engine's automatic outline.
    static final class Hull {
        final int half, height;
        final BufferedImage body, cell;

        Hull(int half, int height) {
            this.half = half;
            this.height = height;
            body = image(half*2+8, height+8);
            cell = image(half*2+8, height+8);
        }

        void plate(int left, int right, int... xy) {
            paint(body, left, right, xy);
        }

        void panel(int color, int... xy) {
            paint(cell, color, color, xy);
        }

        void paint(BufferedImage layer, int left, int right, int... xy) {
            var p = polygon(half, height, xy);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < half; x++) {
                    if (!p.contains(x + 0.5, y + 0.5)) continue;
                    int u = half + x + 4, v = y + 4;
                    if (layer == cell && body.getRGB(u, v) == 0) throw new AssertionError("Unbacked team panel");
                    layer.setRGB(u, v, 0xff000000 | right);
                    layer.setRGB(half + 3 - x, v, 0xff000000 | left);
                }
            }
        }

        void save(Path dir, String id) throws IOException {
            write(body, dir, id);
            write(cell, dir, id + "-cell");
        }
    }

    private static void centaurea(Path out) throws IOException {
        var p = new Hull(27, 56);
        // Inner frame and the single central exhaust.
        p.plate(shadow, shadow, 0,9, 5,9, 14,18, 14,40, 6,48, 6,51, 0,51);
        p.plate(steel, grey, 0,35, 13,35, 13,39, 5,47, 0,47);
        p.plate(blue, blue, 0,48, 5,48, 5,52, 0,52);
        p.plate(ice, ice, 0,50, 4,50, 4,52, 0,52);

        // Back-swept tail petals.
        p.plate(dark, steel, 8,31, 11,31, 19,39, 19,56, 17,56, 9,48, 9,43, 6,40, 6,33);
        p.plate(grey, rim, 7,32, 11,32, 19,40, 19,53, 16,53, 11,48, 11,42, 7,38);
        p.plate(steel, grey, 7,37, 13,43, 13,47, 17,51, 16,52, 11,47, 11,43, 7,39);
        p.plate(blue, azure, 13,39, 16,42, 16,48, 13,45);

        // Outboard blue blades. Leave a notch between the outboard and rear pair.
        p.plate(dark, steel, 8,19, 14,13, 27,26, 27,37, 24,37, 16,29, 13,29, 8,24);
        p.plate(blue, blue, 9,21, 15,15, 27,27, 27,35, 24,35, 14,25, 9,25);
        p.plate(azure, azure, 12,18, 15,15, 27,27, 27,34, 19,26, 19,25);
        p.plate(ice, ice, 14,16, 16,14, 27,25, 27,29);
        p.plate(steel, grey, 6,22, 12,22, 18,28, 15,31, 11,31, 6,26);

        // Twin forward scoops.
        p.plate(dark, steel, 5,13, 18,0, 21,0, 21,11, 11,21, 5,21);
        p.plate(grey, rim, 4,13, 16,1, 20,1, 20,9, 10,19, 4,19);
        p.plate(blue, azure, 9,9, 18,0, 21,0, 21,8, 14,15, 9,15);
        p.plate(ice, ice, 9,9, 18,0, 21,0, 21,2, 14,9);

        // Central rangefinder, armoured cargo bay and exposed team cell.
        p.plate(shadow, dark, 0,3, 2,3, 10,11, 10,32, 4,38, 4,41, 0,45);
        p.plate(grey, rim, 0,3, 3,3, 9,9, 9,18, 0,27);
        p.plate(steel, steel, 0,12, 8,12, 8,25, 0,33);
        p.plate(blue, azure, 0,6, 2,6, 5,9, 5,13, 2,16, 0,16);
        p.plate(ice, ice, 0,6, 2,6, 5,9, 0,9);
        p.plate(shadow, shadow, 0,15, 2,15, 9,22, 9,33, 0,42);
        p.plate(steel, grey, 0,33, 6,33, 6,37, 0,43);
        p.panel(team, 0,18, 2,18, 6,22, 6,32, 0,38);
        p.panel(teamLight, 0,18, 2,18, 6,22, 6,27, 0,33);
        p.save(out, "centaurea");
    }

    private static void lilium(Path out) throws IOException {
        var p = new Hull(44, 84);
        // The shoulders are secured to a common frame under the three pairs of vanes.
        p.plate(shadow, shadow, 0,13, 7,13, 24,30, 24,54, 8,70, 0,70);
        p.plate(steel, grey, 0,17, 6,17, 20,31, 20,51, 6,65, 0,65);
        p.plate(dark, dark, 0,52, 11,52, 11,65, 4,72, 0,72);

        // Armoured tail nacelles and two offset thrust bells.
        p.plate(shadow, dark, 9,48, 16,48, 24,56, 24,70, 20,74, 12,74, 9,71);
        p.plate(grey, ash, 9,62, 21,62, 21,69, 10,69, 9,68);
        p.plate(blue, blue, 12,71, 20,71, 20,75, 12,75);
        p.plate(ice, ice, 12,73, 20,73, 20,75, 12,75);
        p.plate(steel, grey, 13,50, 23,50, 34,61, 34,84, 30,84, 22,76, 22,67, 13,58);
        p.plate(ash, white, 15,50, 22,50, 34,62, 34,82, 26,74, 26,66, 15,55);
        p.plate(grey, ash, 15,55, 34,74, 34,81, 22,69, 22,65, 15,58);
        p.plate(white, pearl, 19,50, 23,50, 34,61, 34,67, 19,52);
        p.plate(amber, amber, 23,57, 30,64, 30,72, 23,65);
        p.plate(gold, gold, 23,57, 30,64, 30,69, 23,62);
        p.plate(sun, sun, 27,61, 30,64, 30,66, 27,63);

        // Horizontal petal pair with gold crystal resonators.
        p.plate(dark, steel, 13,33, 20,26, 33,26, 44,37, 44,42, 36,50, 20,50, 13,43);
        p.plate(grey, ash, 16,34, 23,27, 33,27, 44,38, 44,41, 37,48, 20,48, 16,44);
        p.plate(ash, white, 15,35, 24,26, 34,26, 44,36, 44,40, 20,40);
        p.plate(white, pearl, 25,26, 34,26, 44,36, 39,36, 33,30, 21,30);
        p.plate(steel, grey, 18,36, 22,40, 44,40, 42,42, 37,42, 34,45, 21,45, 18,42);
        p.plate(amber, amber, 17,38, 22,33, 33,33, 38,38, 34,42, 21,42);
        p.plate(gold, gold, 17,38, 22,33, 33,33, 38,38, 37,39, 18,39);
        p.plate(sun, sun, 21,34, 22,33, 33,33, 35,35, 20,35);
        p.plate(dark, steel, 9,38, 17,30, 23,36, 23,42, 17,48, 9,40);
        p.plate(grey, ash, 13,34, 17,30, 22,35, 22,39, 18,43, 13,43);
        p.plate(steel, grey, 14,35, 17,32, 20,35, 20,40, 17,43, 14,40);

        // The raised front pair divides around the central mining aperture.
        p.plate(steel, grey, 6,18, 24,0, 29,0, 29,17, 13,33, 6,33);
        p.plate(ash, white, 6,18, 24,0, 29,0, 29,13, 12,30, 6,30);
        p.plate(white, pearl, 9,15, 24,0, 29,0, 29,2, 16,15);
        p.plate(grey, ash, 11,19, 29,1, 29,13, 12,30, 11,30);
        p.plate(amber, amber, 13,16, 24,5, 24,13, 13,24);
        p.plate(gold, gold, 13,16, 24,5, 24,10, 13,21);
        p.plate(sun, sun, 18,11, 24,5, 24,8, 21,11);
        p.plate(dark, steel, 10,29, 19,20, 19,25, 10,34);

        // Central cargo pod and team hatch.
        p.plate(shadow, dark, 0,10, 4,10, 15,21, 15,55, 7,63, 0,63);
        p.plate(ash, white, 0,9, 4,9, 13,18, 13,29, 0,42);
        p.plate(steel, grey, 0,17, 6,17, 13,24, 13,36, 0,49);
        p.plate(dark, steel, 0,12, 3,12, 7,16, 7,23, 0,30);
        p.plate(blue, azure, 0,14, 2,14, 5,17, 5,21, 0,26);
        p.plate(ice, ice, 0,14, 2,14, 5,17, 0,17);
        p.plate(shadow, shadow, 0,24, 4,24, 14,34, 14,48, 4,58, 0,58);
        p.plate(grey, ash, 0,56, 6,56, 12,50, 12,55, 5,62, 0,62);
        p.plate(steel, grey, 0,63, 7,63, 1,69, 0,69);
        p.plate(steel, grey, 0,28, 4,28, 11,35, 11,46, 4,53, 0,53);
        p.panel(team, 0,29, 4,29, 9,34, 9,47, 4,52, 0,52);
        p.panel(teamLight, 0,29, 4,29, 9,34, 9,41, 4,46, 0,46);
        p.save(out, "lilium");
    }

    // Small lily and crystal insignia used for the dwell status.
    private static void dwell(Path out) throws IOException {
        var p = new Hull(12, 24);
        p.plate(white, pearl, 0,20, 0,15, 5,10, 12,10, 12,13, 5,20);
        p.plate(ash, white, 0,20, 10,20, 7,23, 0,23);
        p.plate(amber, gold, 0,0, 4,4, 4,9, 0,13);
        p.plate(gold, sun, 0,0, 4,4, 4,6, 0,6);
        write(p.body, out, "lilium-dwell");
    }

    // Amber palette and translucent ground shadow match ore-un1..3.
    static final class Ore {
        final BufferedImage image = image(32, 32);
        int x, y;
        void facet(int argb, int... points) {
            for (int i = 0; i < points.length; i += 2) {
                points[i] += x;
                points[i+1] += y;
            }
            var shape = polygon(32, 32, points);
            for (int v = 0; v < 32; v++) {
                for (int u = 0; u < 32; u++) {
                    if (shape.contains(u + 0.5, v + 0.5)) image.setRGB(u, v, argb);
                }
            }
        }

        void crystal(int left, int top, int cut, int length) {
            int a = cut, b = 2*a, s = b+length;
            x = left;
            y = top + Math.min(3, a);
            facet(0x66b9781b, 0,a, a,0, b,0, s,length, s,s-a, s-a,s, length,s, 0,b);
            y = top;
            facet(0xffb8791c, 0,a, a,0, b,0, s,length, s,s-a, s-a,s, length,s, 0,b);
            facet(0xffd19e33, 1,a, a,1, b,1, s,length+1, s,s-a, s-a,s, length+2,s, 1,b-1);
            facet(0xffeac34a, 1,a, a,1, b,1, s,length+1, s,s-a, s-a+2,s-2, length,s-2, 1,b-1);
            facet(0xffefd37b, 0,a, a,0, b,0, s,length, s,s-a, s-1,s-a+1, b-2,a, a-1,a, 1,b-2, 0,b-2);
            facet(0xfff5e4ad, a,0, b,0, s,length, s,length+a, b,a);
        }
    }

    private static void ores(Path out) throws IOException {
        // Each column keeps its cluster in roughly the same position as the corresponding full tile.
        String[] stages = {"normal", "poor", "trace"};
        int[][][] shards = {
            {{8,5,4,4, 18,18,3,3}, {9,6,4,5, 4,20,2,2, 22,8,2,2}, {6,5,2,3, 18,11,3,5, 7,20,2,4}},
            {{10,7,3,3, 19,20,2,3}, {10,8,3,4, 5,21,2,2}, {18,12,3,3, 8,20,2,2}},
            {{10,10,2,3}, {13,12,2,4}, {20,14,2,3}}
        };
        for (int k = 0; k < stages.length; k++) {
            for (int v = 0; v < 3; v++) {
                var tile = new Ore();
                var row = shards[k][v];
                for (int i = 0; i < row.length; i += 4) {
                    tile.crystal(row[i], row[i+1], row[i+2], row[i+3]);
                }
                write(tile.image, out, "ore-doralia-" + stages[k] + (v+1));
            }
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Specify the output sprites directory");
        Path dir = Files.createDirectories(Path.of(args[0]));
        centaurea(dir);
        lilium(dir);
        dwell(dir);
        ores(Files.createDirectories(dir.resolve("blocks/environment")));
    }
}

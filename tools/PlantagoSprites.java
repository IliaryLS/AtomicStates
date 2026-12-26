import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Editable, north-facing miner sprites and the three depleted Doralia ore stages. JDK 17+.
 * Run from the repo root with {@code java tools/PlantagoSprites.java assets/sprites}. */
public final class PlantagoSprites {
    // Three flat metal planes, the series colour and its underside. The white
    // masks in the separate cell layer are multiplied by the player's team.
    static final int base = 0x6e7080, mid = 0x989aa4, top = 0xb0bac0;
    static final int pink = 0xffb6c1, rose = 0xb27f87;
    static final int team = 0xffffff, shade = 0xdcc6c6;
    // Status icons and ore tiles keep their independent palettes.
    static final int white = 0xe5edf2, pearl = 0xfafbff, ash = 0xc6ccd5;
    static final int amber = 0x996b37, gold = 0xeac34f, sun = 0xffed9e;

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

        void face(int color, int... xy) {
            paint(body, color, color, xy);
        }

        // Diagonal bars with square-cut ends. Positive length slopes down
        // towards the wing tip, negative length slopes up.
        void bar(int color, int x, int y, int size, int length) {
            int u = x + Math.abs(length), v = y + length;
            if (length > 0) {
                face(color, x,y, x+size,y, u+size,v, u+size,v+size, u,v+size, x,y+size);
            } else {
                face(color, x,y, u,v, u+size,v, u+size,v+size, x+size,y+size, x,y+size);
            }
        }

        void diamond(int color, int x, int y, int r) {
            face(color, x,y-r, x+r,y, x,y+r, x-r,y);
        }

        void marker(int x, int y, int r) {
            panel(shade, x,y-r, x+r,y, x,y+r, x-r,y);
            panel(team, x,y-r, x+r,y, x-r,y);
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

    private static void plantago(Path out) throws IOException {
        var p = new Hull(18,36);
        // Retain the original four short leaves and recessed nose.
        p.face(base, 0,6, 6,6, 6,0, 11,0, 16,5, 16,11, 12,15,
            12,19, 18,25, 18,30, 14,34, 9,34, 6,31, 1,36, 0,36);
        p.face(mid, 0,6, 6,6, 6,0, 11,0, 16,5, 16,9, 8,17, 0,17);
        p.face(top, 6,0, 11,0, 16,5, 9,5, 6,8);
        p.face(mid, 5,22, 10,17, 18,25, 18,27, 14,31, 9,31, 5,27);
        p.face(top, 7,20, 10,17, 18,25, 15,28, 10,28, 7,25);
        p.face(rose, 0,9, 3,9, 9,15, 9,19, 5,23, 0,23);
        p.face(pink, 0,9, 3,9, 9,15, 5,19, 0,19);
        p.panel(shade, 0,15, 4,19, 4,24, 0,28);
        p.panel(team, 0,15, 4,19, 0,23);
        p.save(out, "plantago");
    }

    private static void centaurea(Path out) throws IOException {
        var p = new Hull(24,48);
        // A forked pair of forward prongs and a swept pair of rear vanes.
        p.face(base, 0,5, 4,5, 9,10, 19,0, 22,0, 22,10, 15,17,
            15,22, 24,31, 24,38, 19,43, 15,43, 9,37, 9,41, 2,48, 0,48);
        p.face(mid, 7,12, 19,0, 22,0, 22,7, 11,18, 7,18);
        p.face(top, 7,12, 19,0, 22,0, 22,2, 10,14, 7,14);
        p.face(mid, 7,24, 12,19, 24,31, 24,35, 19,40, 16,40, 7,31);
        p.face(top, 7,24, 12,19, 24,31, 19,36);
        p.face(base, 0,2, 3,2, 11,10, 11,30, 0,41);
        p.face(top, 0,2, 3,2, 11,10, 11,14, 0,25);
        p.face(mid, 0,10, 3,10, 11,18, 11,27, 0,38);
        p.bar(rose, 4,15, 4,-6);
        p.bar(pink, 4,12, 4,-6);
        p.face(rose, 12,29, 15,26, 21,32, 21,35, 18,38, 12,32);
        p.face(pink, 12,29, 15,26, 21,32, 18,35);
        p.panel(shade, 0,21, 6,27, 6,32, 0,38);
        p.panel(team, 0,21, 6,27, 0,33);
        p.save(out, "centaurea");
    }

    private static void lilium(Path out) throws IOException {
        var p = new Hull(42,80);
        // Three leading lobes. The short aft vanes frame a single central nozzle.
        p.face(base, 0,0, 4,0, 14,10, 14,18, 19,18, 31,6, 35,6,
            35,19, 27,27, 27,32, 42,47, 42,55, 34,63, 29,63,
            25,59, 25,71, 16,80, 13,80, 13,74, 7,68, 0,68);
        p.face(mid, 12,25, 31,6, 35,6, 35,16, 17,34, 12,34);
        p.face(top, 12,25, 31,6, 35,6, 35,9, 18,26, 12,26);
        p.bar(rose, 16,26, 5,-10);
        p.bar(pink, 16,23, 5,-10);
        p.face(mid, 9,34, 17,26, 21,26, 42,47, 42,51, 34,59, 28,59, 9,40);
        p.face(top, 9,34, 17,26, 21,26, 42,47, 37,52, 28,52, 23,47, 22,47);
        p.bar(base, 23,35, 4,9);
        p.face(mid, 0,41, 10,41, 25,56, 25,65, 16,74, 15,74, 5,64, 0,64);
        p.face(top, 4,45, 12,45, 23,56, 23,61, 17,67, 4,54);
        p.bar(rose, 12,55, 5,6);
        p.bar(pink, 12,52, 5,6);
        p.face(base, 0,0, 4,0, 14,10, 14,24, 19,29, 19,39, 0,58);
        p.face(mid, 0,0, 4,0, 14,10, 14,24, 18,28, 18,34, 0,52);
        p.face(top, 0,0, 4,0, 14,10, 14,18, 10,22, 0,12);
        p.face(rose, 0,6, 6,12, 6,22, 0,28);
        p.face(pink, 0,6, 6,12, 6,17, 0,23);
        p.face(top, 0,29, 5,24, 16,35, 11,40, 0,40);
        p.panel(shade, 0,32, 3,32, 10,39, 10,44, 0,54);
        p.panel(team, 0,32, 3,32, 10,39, 0,49);
        p.marker(33,53,4);
        p.save(out, "lilium");
    }

    private static void bulbil(Path out) throws IOException {
        var p = new Hull(14,30);
        // Smaller tender with two short repair forks.
        p.face(base, 0,7, 4,7, 11,0, 13,0, 13,11, 10,14, 14,18,
            14,23, 9,28, 5,28, 3,26, 0,29);
        p.face(mid, 0,7, 4,7, 11,0, 13,0, 13,8, 7,14, 14,21, 10,25, 5,25, 0,20);
        p.face(top, 0,9, 4,9, 11,16, 7,20, 0,20);
        p.face(rose, 0,7, 4,7, 10,1, 10,8, 4,14, 0,14);
        p.face(pink, 0,7, 4,7, 10,1, 10,5, 4,11, 0,11);
        p.panel(shade, 0,14, 4,18, 4,20, 0,24);
        p.panel(team, 0,14, 4,18, 0,22);
        p.save(out, "bulbil");
    }

    private static void assemblyDrone(Path out) throws IOException {
        var p = new Hull(20,44);
        // Two inward-facing jaws straddle the assembly beam. The wider
        // shoulders carry pink plates, leaving a single nozzle aft.
        p.face(base, 0,14, 5,14, 10,19, 10,10, 6,6, 6,0, 12,0, 18,6, 18,18,
            20,20, 20,30, 13,37, 9,37, 9,40, 5,44, 0,44);
        p.face(mid, 6,0, 12,0, 18,6, 18,19, 14,23, 10,19, 10,10, 6,6);
        p.face(top, 6,0, 12,0, 18,6, 18,11, 15,11, 6,2);
        p.face(rose, 10,12, 13,9, 18,14, 18,23, 13,28, 10,25);
        p.face(pink, 10,12, 13,9, 18,14, 18,19, 13,24, 10,21);
        p.face(mid, 10,28, 20,18, 20,26, 13,33, 10,33);
        p.face(top, 10,28, 20,18, 20,22, 13,29, 10,29);
        // Recessed octagonal head with a centred team-coloured locator.
        p.face(base, 0,14, 5,14, 12,21, 12,31, 5,38, 0,38);
        p.face(mid, 0,14, 5,14, 10,19, 10,30, 5,35, 0,35);
        p.face(top, 0,14, 5,14, 10,19, 10,23, 7,23, 3,19, 0,19);
        p.face(mid, 0,36, 5,36, 5,38, 3,40, 0,40);
        p.panel(shade, 0,20, 3,20, 6,23, 6,29, 3,32, 0,32);
        p.panel(team, 0,20, 3,20, 6,23, 6,25, 3,28, 0,28);
        p.save(out, "unlimited-drone");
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

    // Grayscale folds take the tint of each ParticleEffect. Keep square pixels at the edges.
    static void petalFacet(BufferedImage img, int tone, int... xy) {
        var shape = polygon(img.getWidth(), img.getHeight(), xy);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if (shape.contains(x + 0.5, y + 0.5)) img.setRGB(x, y, 0xff000000 | tone * 0x010101);
            }
        }
    }

    private static void petals(Path out) throws IOException {
        var open = image(20, 26);
        petalFacet(open, 255, 0,7, 5,2, 8,2, 11,5, 16,0, 17,0, 20,3, 20,11,
            17,14, 17,16, 7,26, 4,23, 4,18, 0,14);
        petalFacet(open, 218, 7,26, 7,17, 11,13, 11,16, 20,7, 20,11, 17,14, 17,16);
        petalFacet(open, 181, 7,26, 4,23, 4,19, 7,22, 7,19, 9,17, 9,21, 14,16, 14,19);
        write(open, out, "plantago-petal");

        var curled = image(14, 24);
        petalFacet(curled, 255, 0,5, 4,1, 6,3, 9,0, 11,0, 14,3, 14,8, 10,12,
            10,17, 3,24, 3,17, 5,15, 5,13, 0,8);
        petalFacet(curled, 193, 3,24, 3,17, 7,13, 7,11, 14,4, 14,8, 10,12, 10,17);
        write(curled, out, "plantago-petal-curled");
    }

    // Amber palette and translucent ground shadow match ore-un1..3.
    static final class Ore {
        final BufferedImage image = image(32, 32);
        final boolean groundShadow;
        int x, y;

        Ore(boolean groundShadow) {
            this.groundShadow = groundShadow;
        }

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
            if (groundShadow) {
                y = top + Math.min(3, a);
                facet(0x66b9781b, 0,a, a,0, b,0, s,length, s,s-a, s-a,s, length,s, 0,b);
            }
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
                // OreBlock creates its own shadow on the numbered icon sources.
                // Keep the shaded floor variants on the environment page under distinct names.
                var icon = new Ore(false);
                var tile = new Ore(true);
                var row = shards[k][v];
                for (int i = 0; i < row.length; i += 4) {
                    icon.crystal(row[i], row[i+1], row[i+2], row[i+3]);
                    tile.crystal(row[i], row[i+1], row[i+2], row[i+3]);
                }
                String base = "ore-doralia-" + stages[k];
                if (v == 0) write(icon.image, out, base);
                write(icon.image, out, base + (v+1));
                write(tile.image, out, "ore-un-" + stages[k] + (v+1));
            }
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 2 && args[0].equals("--petals")) {
            petals(Files.createDirectories(Path.of(args[1])));
            return;
        }
        if (args.length == 2 && args[0].equals("--ores")) {
            ores(Files.createDirectories(Path.of(args[1], "blocks/environment")));
            return;
        }
        if (args.length != 1) throw new IllegalArgumentException("Specify the output sprites directory");
        Path dir = Files.createDirectories(Path.of(args[0]));
        plantago(dir);
        centaurea(dir);
        lilium(dir);
        bulbil(dir);
        assemblyDrone(dir);
        dwell(dir);
        petals(dir);
        ores(Files.createDirectories(dir.resolve("blocks/environment")));
    }
}

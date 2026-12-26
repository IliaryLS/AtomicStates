import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** Original hull and turret artwork. JDK 17+, java tools/TideSprites.java [output directory] [--check] */
public final class TideSprites {
    private static final int well = 0x414455, shadow = 0x565666, steel = 0x6e7080;
    private static final int deck = 0x989aa4, light = 0xb0bac0, ice = 0xc4dde8;
    private static final int blue = 0x8abcd1, glass = 0x537a96;
    private static final int team = 0xffffff, shade = 0xdcc6c6;

    // Each polygon describes the starboard half, measured from the rotation
    // axis. Positive y goes aft. Mirror pixel centres, keeping the light at right.
    private final int cx, cy;
    private final BufferedImage body, cell;

    private TideSprites(int width, int height) {
        cx = width / 2;
        cy = height / 2;
        body = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        cell = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }

    private void plate(int left, int right, int... xy) {
        var p = new Polygon();
        for (int i = 0; i < xy.length; i += 2) {
            int x = xy[i], y = xy[i+1], j = (i+2) % xy.length;
            int dx = Math.abs(xy[j]-x), dy = Math.abs(xy[j+1]-y);
            if (x < 0 || x > cx-4 || Math.abs(y) > cy-4 || (dx != 0 && dy != 0 && dx != dy))
                throw new IllegalArgumentException("Invalid margin or angle at " + x + "," + y + " in " + Arrays.toString(xy));
            p.addPoint(x, y);
        }
        var bounds = p.getBounds();
        var layer = left == team || left == shade ? cell : body;
        for (int y = bounds.y; y < bounds.y + bounds.height; y++) {
            for (int x = bounds.x; x < bounds.x + bounds.width; x++) {
                if (!p.contains(x + 0.5, y + 0.5)) continue;
                if (layer == cell && body.getRGB(cx+x, cy+y) == 0)
                    throw new IllegalArgumentException("Cell outside deck at " + x + "," + y);
                layer.setRGB(cx-1-x, cy+y, 0xff000000 | left);
                layer.setRGB(cx+x, cy+y, 0xff000000 | right);
            }
        }
    }

    private void face(int color, int... xy) {
        plate(color, color, xy);
    }

    private void bar(int color, int x, int y, int w, int h) {
        face(color, x,y, x+w,y, x+w,y+h, x,y+h);
    }

    // Fixed mounting socket. Leave the moving turret free to rotate over it.
    private void socket(int x, int y, int r, int cut) {
        int k = r-cut, l = Math.max(0,x-r), b = Math.max(0,x-k);
        face(shadow, b,y-r, x+k,y-r, x+r,y-k, x+r,y+k, x+k,y+r, b,y+r, l,y+k, l,y-k);
        face(steel, b,y-r, x+k,y-r, x+r,y-k, x+r,y, l,y, l,y-k);
    }

    private static TideSprites flux() {
        var s = new TideSprites(72,136);
        // Knife bow, exposed launcher wells and two long engine casings.
        s.face(shadow, 0,-64, 3,-64, 17,-50, 17,-35, 28,-24, 28,39, 18,49, 18,56, 10,64, 0,64);
        s.plate(steel,light, 0,-64, 3,-64, 17,-50, 17,-35, 24,-28, 24,36, 15,45, 15,54, 8,61, 0,61);
        s.face(deck, 0,-60, 13,-47, 13,-31, 19,-25, 19,31, 12,38, 12,51, 5,58, 0,58);
        s.face(shadow, 0,-27, 9,-27, 15,-21, 15,20, 8,27, 0,27);
        s.face(steel, 0,-24, 8,-24, 12,-20, 12,19, 7,24, 0,24);
        s.face(blue, 9,-52, 13,-48, 13,-36, 9,-40);
        s.face(ice, 9,-52, 13,-48, 13,-43, 9,-47);
        s.socket(0,-40,10,4);
        s.socket(0,40,10,4);
        s.face(well, 20,-26, 32,-14, 32,10, 27,15, 27,43, 18,52, 18,-24);
        s.plate(steel,deck, 20,-26, 32,-14, 32,5, 24,13, 20,13);
        s.plate(deck,light, 20,-26, 32,-14, 32,-7, 20,-19);
        s.face(shade, 22,-12, 29,-5, 29,3, 22,10);
        s.face(team, 22,-12, 29,-5, 29,0, 22,7);
        s.plate(steel,light, 18,22, 27,13, 27,39, 18,48);
        s.face(blue, 18,33, 27,24, 27,29, 18,38);
        s.bar(glass, 5,54,7,4);
        s.bar(blue, 5,54,7,2);
        s.face(light, 0,-6, 13,-6, 18,-1, 18,4, 0,4);
        s.face(glass, 0,-4, 14,-4, 17,-1, 0,-1);
        s.face(blue, 0,-4, 8,-4, 12,0, 0,0);
        s.face(steel, 0,0, 9,0, 6,3, 0,3);
        return s;
    }

    private static TideSprites momentum() {
        var s = new TideSprites(116,216);
        // Flush forecastle, stepped gun deck and broad AA sponsons.
        s.face(shadow, 0,-104, 6,-104, 26,-84, 26,-62, 40,-48, 40,48, 29,59,
            29,86, 11,104, 0,104);
        s.plate(steel,light, 0,-104, 6,-104, 26,-84, 26,-62, 40,-48, 40,43,
            26,57, 26,83, 9,100, 0,100);
        s.face(deck, 0,-98, 20,-78, 20,-58, 33,-45, 33,35, 20,48, 20,80, 4,96, 0,96);
        s.face(shadow, 0,-100, 17,-83, 17,-78, 0,-95);
        s.face(ice, 0,-100, 10,-90, 10,-86, 0,-96);
        s.face(steel, 16,-84, 23,-77, 23,-66, 16,-73);
        s.face(blue, 16,-84, 23,-77, 23,-72, 16,-79);
        s.face(steel, 15,-63, 32,-46, 32,46, 15,63);
        s.face(light, 14,-57, 26,-45, 26,-38, 14,-50);
        s.face(light, 14,57, 26,45, 26,38, 14,50);
        s.face(team, 19,-53, 30,-42, 30,-34, 19,-45);
        s.face(shade, 19,-45, 30,-34, 30,-30, 19,-41);
        s.face(team, 19,41, 30,30, 30,41, 19,52);
        s.face(shade, 19,47, 30,36, 30,41, 19,52);
        for (int y : new int[]{-70,-40,40,70}) s.socket(0,y,14,6);
        s.face(shadow, 24,-39, 42,-39, 54,-27, 54,-8, 49,-3, 49,3, 54,8, 54,27,
            41,40, 29,40, 19,30, 19,-34);
        s.plate(deck,light, 24,-39, 42,-39, 54,-27, 54,-14, 43,-3, 20,-3, 20,-35);
        s.plate(deck,light, 20,3, 43,3, 54,14, 54,24, 42,36, 26,36, 20,30);
        s.plate(steel,deck, 47,-28, 54,-21, 54,-14, 43,-3, 43,-24);
        s.plate(steel,deck, 43,3, 54,14, 54,24, 47,31, 43,27);
        s.face(ice, 46,-30, 54,-22, 54,-17, 46,-25);
        s.face(ice, 46,30, 54,22, 54,17, 46,25);
        for (int y : new int[]{-18,18}) s.socket(32,y,10,4);
        // The blue split belt carries the sensor array along both sides.
        s.face(glass, 21,-7, 44,-7, 51,0, 44,7, 21,7);
        s.face(blue, 21,-4, 44,-4, 48,0, 44,4, 21,4);
        s.bar(ice, 24,-4,14,4);
        s.face(well, 0,-27, 10,-27, 22,-15, 22,15, 10,27, 0,27);
        s.plate(steel,deck, 0,-25, 10,-25, 20,-15, 20,11, 10,21, 0,21);
        s.face(glass, 0,-22, 9,-22, 20,-11, 20,-4, 11,-13, 0,-13);
        s.face(blue, 0,-22, 9,-22, 16,-15, 16,-11, 10,-17, 0,-17);
        s.face(light, 0,-10, 9,-10, 16,-3, 16,5, 8,13, 0,13);
        s.face(shadow, 0,-10, 10,0, 0,10);
        s.face(shade, 0,-7, 7,0, 0,7);
        s.face(team, 0,-7, 7,0, 0,0);
        s.face(glass, 3,89, 16,76, 16,83, 9,90, 3,90);
        s.face(blue, 3,89, 16,76, 16,80, 7,89);
        return s;
    }

    private static TideSprites apex() {
        var s = new TideSprites(176,336);
        // Three raised barbette platforms, wide armour belt, twin outboard drives.
        s.face(shadow, 0,-164, 14,-164, 44,-134, 44,-104, 66,-82, 66,84,
            50,100, 50,138, 24,164, 0,164);
        s.plate(steel,light, 0,-164, 14,-164, 44,-134, 44,-104, 66,-82, 66,75,
            44,97, 44,137, 23,158, 0,158);
        s.face(deck, 0,-155, 35,-120, 35,-98, 54,-79, 54,74, 34,94, 34,129, 16,147, 0,147);
        s.face(steel, 0,-164, 7,-164, 37,-134, 37,-124, 7,-154, 0,-154);
        s.face(ice, 0,-164, 7,-164, 26,-145, 26,-140, 7,-159, 0,-159);
        s.face(glass, 0,-153, 15,-138, 0,-138);
        s.face(blue, 0,-153, 10,-143, 0,-143);
        s.face(shadow, 29,-133, 40,-122, 40,-100, 29,-111);
        s.face(glass, 32,-127, 40,-119, 40,-106, 32,-114);
        s.face(blue, 32,-127, 40,-119, 40,-113, 32,-121);
        s.face(shadow, 24,-106, 44,-86, 44,-74, 24,-94);
        s.face(ice, 24,-106, 44,-86, 44,-81, 24,-101);
        s.face(steel, 0,-82, 24,-82, 36,-70, 36,-20, 0,-20);
        s.plate(deck,light, 0,-82, 24,-82, 31,-75, 31,-64, 23,-72, 0,-72);
        s.face(shadow, 26,121, 41,106, 41,133, 26,148);
        s.face(blue, 31,124, 41,114, 41,121, 31,131);
        for (int y : new int[]{-112,-56,100}) s.socket(0,y,24,10);
        // Forward shoulders. Cast the belt in broad faceted slabs.
        s.face(well, 39,-97, 51,-97, 84,-64, 84,-21, 78,-15, 78,15, 84,21,
            84,74, 73,85, 73,111, 46,138, 37,129, 37,93, 27,83, 27,-85);
        s.plate(steel,deck, 39,-97, 51,-97, 84,-64, 84,-38, 68,-22, 36,-22, 27,-31, 27,-85);
        s.plate(deck,light, 39,-97, 51,-97, 84,-64, 84,-50, 60,-74, 46,-74, 34,-86, 34,-92);
        s.face(glass, 38,-78, 57,-78, 73,-62, 73,-53, 56,-70, 38,-70);
        s.face(blue, 38,-78, 57,-78, 73,-62, 73,-57, 57,-73, 38,-73);
        s.face(shade, 43,-66, 55,-66, 67,-54, 55,-54);
        s.face(team, 43,-66, 55,-66, 63,-58, 51,-58);
        s.face(shadow, 67,-50, 81,-36, 81,-27, 67,-41);
        s.face(light, 67,-50, 81,-36, 81,-32, 67,-46);
        s.plate(steel,deck, 27,22, 65,22, 84,41, 84,67, 66,85, 66,109, 45,130,
            37,122, 37,93, 27,83);
        s.plate(deck,light, 37,90, 67,60, 67,78, 37,108);
        s.plate(deck,light, 67,25, 84,42, 84,62, 67,45);
        s.face(steel, 43,89, 61,71, 61,80, 43,98);
        s.face(ice, 43,89, 61,71, 61,75, 43,93);
        s.face(glass, 41,113, 67,87, 67,99, 41,125);
        s.face(blue, 41,113, 67,87, 67,94, 41,120);
        s.face(shade, 37,69, 56,50, 65,50, 65,58, 46,77, 37,77);
        s.face(team, 37,69, 56,50, 65,50, 65,53, 45,73, 37,73);
        s.plate(steel,light, 40,-21, 68,-21, 78,-11, 78,11, 68,21, 40,21);
        for (int y : new int[]{-36,36}) s.socket(52,y,14,6);
        s.socket(60,0,11,4);
        // Armoured command island, observation windows and propulsion plant.
        s.face(shadow, 0,-30, 20,-30, 42,-8, 42,19, 31,30, 31,58, 15,74, 0,74);
        s.plate(steel,deck, 0,-30, 20,-30, 42,-8, 42,13, 27,28, 27,54, 14,67, 0,67);
        s.face(light, 0,-30, 20,-30, 42,-8, 42,3, 19,-20, 0,-20);
        s.face(glass, 0,-24, 15,-24, 34,-5, 34,8, 13,-13, 0,-13);
        s.face(blue, 0,-24, 15,-24, 34,-5, 34,2, 15,-17, 0,-17);
        s.face(ice, 0,-24, 15,-24, 19,-20, 0,-20);
        s.face(shadow, 0,15, 21,15, 21,53, 13,61, 0,61);
        for (int y : new int[]{27,39,51}) {
            s.face(steel, 0,y, 10,y, 21,y-11, 21,y-3, 10,y+8, 0,y+8);
            s.face(blue, 0,y, 10,y, 21,y-11, 21,y-7, 10,y+4, 0,y+4);
        }
        s.face(deck, 0,-10, 10,-10, 27,7, 27,15, 14,28, 0,28);
        s.face(light, 0,-10, 10,-10, 25,5, 0,5);
        s.face(shadow, 0,-8, 17,9, 0,26);
        s.face(shade, 0,-3, 12,9, 0,21);
        s.face(team, 0,-3, 12,9, 0,9);
        s.face(shadow, 0,132, 24,132, 24,141, 12,153, 0,153);
        s.face(shade, 0,145, 9,136, 20,136, 5,151, 0,151);
        s.face(team, 0,145, 9,136, 15,136, 3,148, 0,148);
        return s;
    }

    private static TideSprites gun(int count, int step, int length, int radius) {
        var s = new TideSprites(2*radius+8, 2*length+8);
        int width = count == 3 ? 8 : 6;
        for (int i = 0; i < (count+1)/2; i++) {
            int x = count == 2 ? step/2 : i*step;
            int start = Math.max(0,x-width/2), w = x == 0 ? width/2 : width;
            s.bar(well,start,-length,w,length);
            s.bar(deck,start,-length+2,w,length-2);
            s.bar(steel,start,-length+5,w,length-5);
            s.bar(ice,start,-length+2,w/2,length/2);
            if (count == 3) s.bar(blue,start,-length+9,w,5);
        }
        int r = radius, c = r/2;
        s.face(shadow, 0,-r, c,-r, r,-c, r,c, c,r, 0,r);
        s.plate(steel,deck, 0,-c, r,-c, r,c-2, c,r-2, 0,r-2);
        s.face(light, r-c,-c, r,-c, r,0);
        s.face(shadow, 0,-1, c,-1-c, c,1, 0,c+1);
        s.face(blue, 0,-2, c,-2-c, c,-1, 0,c-1);
        if (count == 3) {
            s.face(light, 13,-7, 20,-7, 20,1, 13,8);
            s.face(ice, 0,-2, 4,-6, 4,1, 0,5);
        }
        return s;
    }

    private static TideSprites flak() {
        var s = new TideSprites(24,28);
        s.face(shadow, 0,-5, 8,-5, 8,3, 3,8, 0,8);
        s.bar(well,0,-10,2,8);
        s.bar(ice,0,-8,2,6);
        s.plate(deck,light, 4,-8, 8,-4, 8,1, 4,5);
        s.bar(steel, 0,-3,4,7);
        s.bar(blue, 0,0,4,4);
        return s;
    }

    // Paired interceptors sit at the ends of Momentum's sensor belt.
    private static TideSprites ciws() {
        var s = new TideSprites(20,24);
        s.face(well, 0,-4, 4,-4, 6,-2, 6,3, 3,6, 0,6);
        s.bar(well,1,-8,4,7);
        s.bar(ice,1,-8,3,3);
        s.bar(steel,1,-5,3,3);
        s.plate(deck,light, 0,-2, 4,-2, 6,0, 6,2, 3,5, 0,5);
        s.face(shadow, 0,-3, 2,-3, 4,-1, 4,2, 2,4, 0,4);
        s.bar(blue,0,0,3,2);
        s.bar(ice,0,0,1,2);
        return s;
    }

    private static TideSprites tubes() {
        var s = new TideSprites(28,28);
        s.face(shadow, 0,-7, 10,-7, 10,5, 5,10, 0,10);
        for (int x : new int[]{0,4}) {
            int w = x == 0 ? 2 : 4;
            s.bar(well,x,-10,w,17);
            s.bar(light,x,-8,w,14);
            s.bar(steel,x,-2,w,8);
            s.bar(blue,x,1,w,3);
        }
        return s;
    }

    private static void output(Path dir, boolean check, String name, BufferedImage image) throws IOException {
        var file = dir.resolve(name + ".png").toFile();
        if (!check) {
            ImageIO.write(image, "png", file);
            return;
        }
        var stored = ImageIO.read(file);
        int w = image.getWidth(), h = image.getHeight();
        if (stored.getWidth() != w || stored.getHeight() != h || stored.getColorModel().getPixelSize() != 32 ||
            !Arrays.equals(image.getRGB(0,0,w,h,null,0,w), stored.getRGB(0,0,w,h,null,0,w)))
            throw new AssertionError("Sprite mismatch " + file);
    }

    public static void main(String[] args) throws IOException {
        boolean check = args.length > 0 && args[args.length-1].equals("--check");
        int paths = args.length - (check ? 1 : 0);
        if (paths > 1 || (paths == 1 && args[0].startsWith("--")))
            throw new IllegalArgumentException("Usage: java tools/TideSprites.java [directory] [--check]");
        Path dir = Path.of(paths == 0 ? "assets/sprites" : args[0]);
        if (!check) Files.createDirectories(dir);
        var ids = new String[]{"flux","momentum","apex"};
        var hulls = new TideSprites[]{flux(),momentum(),apex()};
        for (int i = 0; i < ids.length; i++) {
            output(dir,check,ids[i],hulls[i].body);
            output(dir,check,ids[i]+"-cell",hulls[i].cell);
        }
        output(dir,check,"flux-gun",gun(1,0,14,8).body);
        output(dir,check,"flux-tubes",tubes().body);
        output(dir,check,"momentum-gun",gun(2,10,20,11).body);
        output(dir,check,"momentum-ciws",ciws().body);
        output(dir,check,"apex-gun",gun(3,12,34,20).body);
        output(dir,check,"tide-aa",flak().body);
        System.out.println((check ? "Verified" : "Wrote") + " 12 Tide fleet sprites in " + dir);
    }
}

import java.awt.AlphaComposite;
import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** JDK 17. Run from the repository root, optionally with --check to compare without writing. */
public class PeregrineSprites {
    static final File out = new File("assets/sprites");
    static final int rackRim = 4, unitRim = 3, unitOutline = 0x2d2f39;
    static boolean checkOnly;

    static class Layer extends BufferedImage {
        boolean right;

        Layer(int size){
            this(size, size);
        }

        Layer(int width, int height){
            super(width, height, TYPE_INT_ARGB);
        }

        int lit(int leftColor, int rightColor){
            return right ? rightColor : leftColor;
        }

        // Mirror geometry around the centre between pixels, never the baked lighting.
        void face(int color, int... xy){
            Polygon poly = new Polygon();
            for(int i = 0, prev = xy.length - 2; i < xy.length; prev = i, i += 2){
                int dx = Math.abs(xy[i] - xy[prev]), dy = Math.abs(xy[i+1] - xy[prev+1]);
                if(dx != 0 && dy != 0 && dx != dy)
                    throw new IllegalArgumentException("Non-45 degree edge in " + Arrays.toString(xy));
                poly.addPoint(xy[i], xy[i+1]);
            }
            var bounds = poly.getBounds();
            if(!getRaster().getBounds().contains(bounds))
                throw new IllegalArgumentException("Outside sprite " + Arrays.toString(xy));
            for(int y = bounds.y; y < bounds.y + bounds.height; y++){
                for(int x = bounds.x; x < bounds.x + bounds.width; x++){
                    if(poly.contains(x + .5, y + .5))
                        setRGB(right ? getWidth() - 1 - x : x, y, 0xff000000 | color);
                }
            }
        }

        // Use the same disk as Pixmaps.outline. DrawTurret leaves the sliding doors unoutlined.
        Layer outlined(int radius, int color){
            Layer dst = new Layer(getWidth(), getHeight());
            for(int y = 0; y < getHeight(); y++) for(int x = 0; x < getWidth(); x++){
                if(getRGB(x, y) == 0) continue;
                if(x < radius || y < radius || x >= getWidth() - radius || y >= getHeight() - radius)
                    throw new IllegalStateException("No room for outline at " + x + ", " + y);
                for(int dy = -radius; dy <= radius; dy++) for(int dx = -radius; dx <= radius; dx++){
                    if(dx*dx + dy*dy <= radius*radius) dst.setRGB(x + dx, y + dy, 0xff000000 | color);
                }
            }
            dst.add(this);
            return dst;
        }

        void add(Layer layer){
            add(layer, AlphaComposite.SrcOver);
        }

        void add(Layer layer, AlphaComposite mode){
            var g = createGraphics();
            g.setComposite(mode);
            g.drawImage(layer, (getWidth() - layer.getWidth())/2, (getHeight() - layer.getHeight())/2, null);
            g.dispose();
        }

        void compare(BufferedImage image, String name){
            int w = getWidth(), h = getHeight();
            if(image == null || image.getWidth() != w || image.getHeight() != h ||
                !Arrays.equals(getRGB(0, 0, w, h, null, 0, w), image.getRGB(0, 0, w, h, null, 0, w)))
                throw new IllegalStateException("Sprite differs: " + name);
        }

        void save(String suffix) throws IOException{
            File file = new File(out, "peregrine" + suffix + ".png");
            if(checkOnly) compare(ImageIO.read(file), file.getName());
            else ImageIO.write(this, "png", file);
        }
    }

    // Local right-facing facets stay lit even at the inside of a fold.
    static final int shade = 0x4d4e58, metal = 0x7b7b7b, outline = 0x404049, bore = 0x2c2d38;
    static final int brass = 0xd4806b, gold = 0xffd27e;

    static Layer rack(){
        Layer b = new Layer(128);
        for(boolean right : new boolean[]{false, true}){
            b.right = right;
            int outer = b.lit(shade, metal), inner = b.lit(metal, shade);
            int band = b.lit(brass, gold), turn = b.lit(gold, brass);

            // Keep the recessed seat dark behind Photolysis throughout the 4px stroke.
            b.face(outer, 64,32, 44,32, 23,53, 23,82, 48,107, 64,107);
            b.face(bore, 53,18, 57,18, 61,14, 64,14, 64,26, 53,26);
            b.face(inner, 36,32, 50,18, 56,18, 64,26, 64,100, 36,72);
            b.face(outer, 50,18, 56,18, 64,26, 64,40, 50,26);
            b.face(outline, 64,32, 52,32, 44,40, 44,83, 49,88, 64,88);
            b.face(bore, 64,38, 60,38, 54,44, 54,69, 64,79);
            b.face(outer, 44,83, 50,83, 50,71, 64,85, 64,97, 57,97, 44,84);

            // The two lateral slides carry the movable jaws.
            b.face(outer, 8,54, 22,40, 29,40, 39,50, 39,67, 22,84, 8,70);
            b.face(inner, 17,45, 22,40, 26,40, 26,81, 21,81, 17,77);
            b.face(band, 8,54, 17,45, 17,55, 8,64);
            b.face(turn, 17,45, 22,40, 22,50, 17,55);

            // Tapered aft blocks with recessed exhausts.
            b.face(outer, 10,88, 27,71, 52,96, 52,107, 39,120, 29,120, 10,101);
            b.face(inner, 20,78, 27,71, 46,90, 46,100, 43,103, 33,103, 20,90);
            b.face(band, 10,88, 20,78, 20,92, 10,102);
            b.face(turn, 20,78, 38,96, 38,110, 20,92);
            b.face(outer, 38,96, 51,83, 64,96, 64,122, 57,122, 38,103);
            b.face(inner, 38,96, 51,83, 64,96, 64,114, 57,114, 44,101, 42,103, 38,103);
            vents(b, bore);
        }
        return b;
    }

    static Layer door(boolean right){
        Layer b = new Layer(128);
        b.right = right;
        int outer = b.lit(shade, metal), inner = b.lit(metal, shade);
        int band = b.lit(brass, gold), turn = b.lit(gold, brass);

        // One folded cheek and a hooked tip. The clamping shoe slides 10px.
        b.face(outer, 41,8, 49,8, 54,13, 54,21, 40,35, 40,63, 42,65, 42,81,
            37,86, 30,79, 30,74, 17,61, 17,47, 24,40, 24,25);
        b.face(inner, 44,8, 49,8, 54,13, 54,21, 40,35, 40,63, 42,65, 42,81,
            37,86, 37,73, 30,66, 30,30, 44,16);
        b.face(outer, 30,55, 40,45, 40,52, 30,62);
        b.face(band, 17,47, 24,40, 30,34, 30,48, 17,61);
        b.face(turn, 30,34, 40,24, 40,38, 30,48);
        b.face(band, 24,25, 38,11, 38,18, 24,32);
        return b;
    }

    // Cut slots into the rack and stamp the heat mask from exactly the same faces.
    static void vents(Layer b, int color){
        b.face(color, 16,101, 20,97, 35,112, 31,116);
        b.face(color, 56,106, 64,114, 64,119, 56,111);
    }

    static Layer heat(){
        Layer b = new Layer(128);
        for(boolean right : new boolean[]{false, true}){
            b.right = right;
            vents(b, 0xffffff);
        }
        return b;
    }

    // Long rounds share a recessed sensor. Shade the lower face of the
    // cell before team tinting, and keep its socket when the round is on deck.
    static final int dark = 0x4a4b53, mid = 0x6e7080, light = 0x989aa4;
    static final int pink = 0xffb6c1, rose = 0xb96885, blue = 0x8abcd1, slate = 0x587a90;
    static final int cellLight = 0xffffff, cellShade = 0xdcc6c6;

    static void sensor(Layer body, Layer cell, int x, int y){
        body.face(dark, x,y-8, x-8,y, x-8,y+3, x-2,y+9, x,y+9);
        cell.face(cellShade, x,y-6, x-6,y, x-6,y+2, x-2,y+6, x,y+6);
        cell.face(cellLight, x,y-6, x-6,y, x-4,y+2, x,y+2);
    }

    // Short, swept foreplanes on the three long rounds. The root is on the hull.
    static void canard(Layer b, int x, int y, int span){
        int tipX = x - span, tipY = y + span;
        b.face(mid, tipX,tipY, x,y, x+6,y+6, tipX+5,tipY+7, tipX,tipY+7);
        b.face(light, tipX,tipY, x,y, x+3,y+3, tipX,tipY+6);
    }

    // Requiem's long pink charge sits between the canards and the split tail.
    static Layer requiem() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            b.face(dark, 28,4, 26,4, 17,13, 17,63, 4,76, 4,86, 10,92, 21,81, 25,85, 28,85);
            b.face(mid, 28,4, 26,4, 17,13, 17,24, 28,35);
            b.face(light, 28,4, 26,4, 17,13, 17,19, 26,10, 28,10);
            sensor(b, cell, 28, 18);
            canard(b, 17, 24, 9);
            // Chisel cut through the crystal, above the locking collar.
            b.face(rose, 28,27, 18,37, 18,45, 28,55);
            b.face(pink, 28,27, 18,37, 28,47);
            b.face(rose, 17,49, 28,60, 28,70, 24,70, 17,63);
            b.face(pink, 17,49, 28,60, 28,66, 17,55);
            // The two long trailing edges frame the engine at (28,88).
            b.face(mid, 4,76, 16,64, 22,70, 5,87, 4,86);
            b.face(light, 4,76, 16,64, 20,68, 4,84);
            b.face(mid, 21,75, 25,79, 28,79, 28,83, 25,83, 21,79);
        }
        b.save("-missile-requiem");
        cell.save("-missile-requiem-cell");
        return b;
    }

    // Photolysis: an open prism. The moving hexagon is a ShapePart.
    static void photolysis() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            // The 18px aperture at (28,40) leaves 12px after the unit outline.
            b.face(dark, 28,4, 26,4, 18,12, 18,22, 14,26, 14,54, 17,57,
                17,65, 7,75, 7,91, 10,91, 20,81, 24,81, 27,84, 28,84,
                28,49, 24,49, 19,44, 19,36, 24,31, 28,31);
            b.face(mid, 28,4, 26,4, 18,12, 18,22, 23,27, 28,27);
            b.face(light, 28,4, 26,4, 18,12, 18,19, 26,11, 28,11);
            sensor(b, cell, 28, 16);
            canard(b, 18, 22, 9);
            b.face(slate, 14,38, 18,34, 18,46, 28,56, 28,69, 14,55);
            b.face(blue, 14,38, 18,34, 18,46, 28,56, 28,63, 14,49);
            b.face(mid, 7,75, 17,65, 23,71, 7,87);
            b.face(light, 7,75, 17,65, 21,69, 7,83);
            b.face(mid, 21,70, 28,77, 28,82, 21,75);
        }
        b.save("-missile-photolysis");
        cell.save("-missile-photolysis-cell");
    }

    // Counterpoint carries the titanium stripe on the leading edge of each tail fin.
    static final int titanium = 0x8aa3f4, titaniumShade = 0x6874c4;

    static void counterpoint() throws IOException{
        Layer b = new Layer(48, 68), cell = new Layer(48, 68);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            b.face(dark, 24,4, 23,4, 17,10, 17,40, 7,50, 7,61, 10,64,
                18,56, 18,58, 23,63, 24,63);
            b.face(mid, 24,4, 23,4, 17,10, 17,18, 24,25);
            b.face(light, 24,4, 23,4, 17,10, 17,14, 23,8, 24,8);
            b.face(dark, 24,10, 17,17, 17,20, 22,25, 24,25);
            cell.face(cellShade, 24,12, 19,17, 19,19, 22,22, 24,22);
            cell.face(cellLight, 24,12, 19,17, 21,19, 24,19);
            b.face(mid, 11,26, 17,20, 22,25, 15,32, 11,32);
            b.face(light, 11,26, 17,20, 19,22, 11,30);
            b.face(titaniumShade, 17,28, 24,35, 24,45, 17,38);
            b.face(titanium, 17,28, 24,35, 24,40, 17,33);
            b.face(mid, 7,50, 17,40, 23,46, 7,62);
            b.face(titaniumShade, 7,50, 17,40, 21,44, 7,58);
            b.face(titanium, 7,50, 17,40, 19,42, 7,54);
            b.face(mid, 19,49, 24,54, 24,58, 19,53);
        }
        b.save("-missile-counterpoint");
        cell.save("-missile-counterpoint-cell");
    }

    // The same cut is used on the mother crystal and its two smaller buds.
    static final int amber = 0xb57523, doralia = 0xeac34f, lemon = 0xffeda9;

    static void fractal() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            // Split fairings and three seats on a common stem.
            b.face(dark, 28,4, 26,4, 18,12, 18,21, 12,27, 12,48, 16,52, 16,58,
                17,59, 17,61, 4,74, 4,84, 9,89, 12,89, 12,82, 18,76, 21,79, 21,81, 26,86, 28,86);
            b.face(mid, 28,4, 26,4, 18,12, 18,21, 24,27, 28,27);
            b.face(light, 28,4, 26,4, 18,12, 18,19, 26,11, 28,11);
            sensor(b, cell, 28, 17);
            canard(b, 18, 21, 10);
            // Mirror half of the centre crystal, but a whole bud on each wing.
            b.face(amber, 28,27, 21,34, 21,51, 28,58);
            b.face(doralia, 28,27, 21,34, 21,44, 28,51);
            b.face(lemon, 28,27, 21,34, 28,41);
            b.face(amber, 15,32, 11,36, 11,47, 15,51, 19,47, 19,36);
            b.face(doralia, 15,32, 11,36, 11,42, 15,46, 19,42, 19,36);
            b.face(lemon, 15,32, 11,36, 15,40, 19,36);
            b.face(mid, 4,74, 17,61, 23,67, 5,85, 4,84);
            b.face(light, 4,74, 17,61, 21,65, 4,82);
            b.face(slate, 16,50, 28,62, 28,70, 16,58);
            b.face(blue, 16,50, 28,62, 28,66, 16,54);
            b.face(mid, 21,69, 28,76, 28,81, 21,74);
        }
        b.save("-missile-fractal");
        cell.save("-missile-fractal-cell");
    }

    // BasicBulletType draws these two sheets with white tint.
    static void oscillator() throws IOException{
        Layer b = new Layer(28, 40), back = new Layer(28, 40);
        for(boolean right : new boolean[]{false, true}){
            b.right = back.right = right;
            back.face(unitOutline, 14,1, 5,10, 5,14, 1,18, 1,26, 14,39);
            back.face(0x286347, 14,3, 8,9, 8,22, 14,28);
            back.face(doralia, 6,25, 14,33, 14,37, 6,29);
            // A bright cut, a lower facet, and a pair of branches folding back.
            b.face(0x4fb648, 14,3, 8,9, 8,16, 14,22);
            b.face(0xa5eb78, 14,3, 8,9, 14,15);
            b.face(0xedffb9, 14,5, 10,9, 14,13);
            b.face(0x4fb648, 2,18, 6,14, 6,20, 14,28, 14,32, 9,32, 2,25);
            b.face(0xa5eb78, 2,18, 6,14, 6,20, 10,24, 7,27, 2,22);
        }
        back.save("-missile-crystal-oscillator-back");
        b.save("-missile-crystal-oscillator");
    }

    public static void main(String[] args) throws IOException{
        if(args.length > 1 || (args.length == 1 && !"--check".equals(args[0])))
            throw new IllegalArgumentException("Expected [--check]");
        checkOnly = args.length == 1;
        Layer rack = rack(), left = door(false), right = door(true);
        Layer leftDoor = left.outlined(rackRim, outline), rightDoor = right.outlined(rackRim, outline);
        Layer round = requiem().outlined(unitRim, unitOutline);

        // DrawTurret outlines the whole preview. Keep only the seams inside the
        // closed silhouette, then compare both ways of assembling the icon.
        Layer preview = new Layer(128);
        preview.add(rack);
        preview.add(left);
        preview.add(right);
        preview.add(round, AlphaComposite.SrcAtop);
        preview.add(leftDoor, AlphaComposite.SrcAtop);
        preview.add(rightDoor, AlphaComposite.SrcAtop);

        Layer closed = rack.outlined(rackRim, outline);
        closed.add(round);
        closed.add(leftDoor);
        closed.add(rightDoor);
        closed.compare(preview.outlined(rackRim, outline), "closed launcher vs. preview");

        rack.save("");
        leftDoor.save("-door-l");
        rightDoor.save("-door-r");
        heat().save("-heat");
        preview.save("-preview");
        photolysis();
        counterpoint();
        fractal();
        oscillator();
    }
}

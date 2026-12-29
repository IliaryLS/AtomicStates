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

        void add(BufferedImage layer, AlphaComposite mode){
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

            // Two angled outlets and one straight aft port, cut into thicker lips.
            b.face(inner, 16,96, 20,92, 38,110, 34,114);
            b.face(outer, 51,106, 64,106, 64,122, 57,122, 51,116);
            b.face(inner, 51,106, 64,106, 64,116, 56,116, 51,111);
            ports(b, bore);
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

    // At shootY = -1 the launch point is (64,68). The two oblique ports
    // sit 13.45 world units from it and the central port sits 11.75 behind it.
    static void ports(Layer b, int color){
        b.face(color, 17,99, 23,99, 34,110, 34,114, 29,114, 17,102);
        b.face(color, 55,111, 64,111, 64,118, 58,118, 55,115);
    }

    static Layer heat(){
        Layer b = new Layer(128);
        for(boolean right : new boolean[]{false, true}){
            b.right = right;
            ports(b, 0xffffff);
        }
        return b;
    }

    static final int dark = 0x4a4b53, mid = 0x6e7080, light = 0x989aa4;
    static final int pink = 0xffb6c1, rose = 0xb96885, blue = 0x8abcd1, slate = 0x587a90;
    static final int cellLight = 0xffffff, cellShade = 0xdcc6c6;

    // The upper half of each sensor catches light before team tinting.
    static void sensor(Layer body, Layer cell, int x, int y){
        body.face(dark, x,y-8, x-8,y, x-8,y+3, x-2,y+9, x,y+9);
        cell.face(cellShade, x,y-6, x-6,y, x-6,y+2, x-2,y+6, x,y+6);
        cell.face(cellLight, x,y-6, x-6,y, x-4,y+2, x,y+2);
    }

    // Requiem: split collar, two pink charges and low, wide fins.
    static Layer requiem() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            b.face(dark, 28,4, 25,4, 18,11, 18,20, 13,25, 13,31, 5,39, 5,48, 13,56,
                16,56, 16,65, 5,76, 5,85, 11,91, 15,91, 22,84, 28,84);
            b.face(mid, 28,4, 25,4, 18,11, 18,20, 26,28, 28,28);
            b.face(light, 28,4, 25,4, 18,11, 18,17, 25,10, 28,10);
            sensor(b, cell, 28, 19);

            // The leading facets on the collar and the elbows turn inwards.
            b.face(light, 13,25, 18,20, 28,30, 23,35);
            b.face(mid, 13,25, 23,35, 19,39, 13,33);
            b.face(mid, 5,39, 13,31, 19,37, 9,47, 5,43);
            b.face(light, 5,39, 13,31, 16,34, 5,45);
            b.face(mid, 11,48, 15,44, 20,49, 16,53);

            b.face(rose, 17,39, 28,28, 28,51, 24,51, 17,44);
            b.face(pink, 17,39, 28,28, 28,50);
            b.face(0xffdee3, 23,39, 28,34, 28,44);
            b.face(rose, 15,52, 19,48, 28,57, 28,66, 25,66, 15,56);
            b.face(pink, 15,52, 19,48, 28,57, 28,65);

            b.face(mid, 5,76, 16,65, 22,71, 9,84, 5,80);
            b.face(light, 5,76, 16,65, 19,68, 5,82);
            b.face(mid, 17,70, 22,65, 28,71, 28,80, 27,80);
            b.face(light, 19,68, 22,65, 28,71, 28,77);
            b.face(mid, 6,81, 16,71, 24,79, 14,89);
            b.face(dark, 11,81, 15,77, 19,81, 15,85);
            b.face(mid, 22,78, 25,81, 28,81, 28,85, 25,85, 22,82);
        }
        b.save("-missile-requiem");
        cell.save("-missile-requiem-cell");
        return b;
    }

    // Photolysis: two short foreplanes flank the aperture. The charge hangs below it.
    static void photolysis() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            // The 24px aperture at (28,40) leaves 18px after the unit outline.
            b.face(dark, 28,4, 27,4, 19,12, 19,21, 10,30, 10,47, 16,53, 16,63,
                9,70, 9,85, 14,90, 16,90, 16,82, 20,78, 24,82, 28,82,
                28,52, 25,52, 16,43, 16,37, 25,28, 28,28);
            b.face(mid, 28,4, 27,4, 19,12, 19,21, 23,25, 28,25);
            b.face(light, 28,4, 27,4, 19,12, 19,17, 27,9, 28,9);
            sensor(b, cell, 28, 18);

            // Clear notches separate the foreplanes from the lower jaws.
            b.face(mid, 4,34, 18,20, 24,26, 8,42, 4,38);
            b.face(light, 4,34, 18,20, 21,23, 5,39, 4,38);
            b.face(mid, 7,49, 13,43, 24,54, 18,60);
            b.face(light, 7,49, 13,43, 17,47, 11,53);

            b.face(dark, 5,71, 16,60, 23,67, 9,81, 5,77);
            b.face(mid, 5,71, 16,60, 21,65, 8,78, 5,75);
            b.face(light, 5,71, 16,60, 19,63, 6,76, 5,75);
            b.face(mid, 9,81, 16,74, 16,83, 13,86, 9,82);
            b.face(slate, 20,57, 25,52, 28,52, 28,81, 20,73);
            b.face(blue, 20,57, 25,52, 28,52, 28,66, 20,58);
            b.face(blue, 20,63, 28,71, 28,76, 20,68);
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

    // Three Doralia crystals on a single spine, with a blue seam across the centre.
    static final int amber = 0xb57523, doralia = 0xeac34f, lemon = 0xffeda9;

    static void fractal() throws IOException{
        Layer b = new Layer(56, 96), cell = new Layer(56, 96);
        for(boolean right : new boolean[]{false, true}){
            b.right = cell.right = right;
            b.face(dark, 28,4, 24,4, 17,11, 17,20, 5,32, 5,50,
                11,56, 5,62, 5,79, 12,86, 19,79, 25,85, 28,85);
            b.face(mid, 28,4, 24,4, 17,11, 17,22, 28,33);
            b.face(light, 28,4, 24,4, 17,11, 17,17, 24,10, 28,10);
            sensor(b, cell, 28, 18);
            b.face(mid, 5,42, 8,39, 8,47, 14,53, 11,56, 5,50);
            b.face(mid, 5,32, 17,20, 22,25, 5,42);
            b.face(light, 5,32, 13,24, 16,27, 5,38);
            b.face(light, 11,26, 17,20, 22,25, 16,31);

            b.face(amber, 28,27, 20,35, 20,53, 28,61);
            b.face(doralia, 28,27, 20,35, 20,46, 28,54);
            b.face(lemon, 28,27, 20,35, 28,43);
            b.face(blue, 20,38, 28,46, 28,49, 20,41);
            b.face(amber, 14,33, 10,37, 10,46, 14,50, 18,46, 18,37);
            b.face(doralia, 14,33, 10,37, 10,41, 14,45, 18,41, 18,37);
            b.face(lemon, 14,33, 10,37, 14,41, 18,37);

            b.face(mid, 5,62, 15,52, 20,57, 5,72);
            b.face(light, 5,62, 15,52, 18,55, 5,68);
            b.face(mid, 5,75, 15,65, 15,73, 9,79);
            b.face(light, 5,75, 15,65, 15,71, 8,78);
            b.face(mid, 17,61, 28,72, 28,78, 17,67);
            b.face(mid, 21,76, 25,80, 28,80, 28,83, 25,83, 21,79);
            b.face(doralia, 16,53, 28,65, 28,69, 16,57);
        }
        b.save("-missile-fractal");
        cell.save("-missile-fractal-cell");
    }

    // BasicBulletType draws these two sheets with white tint.
    static void oscillator() throws IOException{
        Layer b = new Layer(28, 40), back = new Layer(28, 40);
        for(boolean right : new boolean[]{false, true}){
            b.right = back.right = right;
            back.face(unitOutline, 14,0, 5,9, 5,13, 0,18, 0,27, 9,36, 10,36, 14,40);
            back.face(0x286347, 14,3, 8,9, 8,21, 14,27);
            back.face(doralia, 6,26, 14,34, 14,37, 6,29);
            // A bright cut, a lower facet, and a pair of branches folding back.
            b.face(0x4fb648, 14,3, 8,9, 8,19, 14,25);
            b.face(0xa5eb78, 14,3, 8,9, 8,14, 14,20);
            b.face(0xedffb9, 14,7, 10,11, 10,14, 14,18);
            b.face(0x4fb648, 2,19, 6,15, 6,21, 12,27, 12,32, 9,32, 2,25);
            b.face(0xa5eb78, 2,19, 6,15, 6,21, 10,25, 7,28, 2,23);
            b.face(0x286347, 7,28, 14,21, 14,34, 13,34);
            b.face(0x4fb648, 14,24, 10,28, 14,32);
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

        // DrawTurret adds block-4 at placement time. The UI displays fullOverride on its own.
        BufferedImage base = ImageIO.read(new File(out, "wasteland-base.png"));
        if(base.getWidth() != 128 || base.getHeight() != 128)
            throw new IllegalStateException("Expected the 4x4 turret base");
        Layer full = new Layer(128);
        full.add(base, AlphaComposite.SrcOver);
        full.add(closed);
        full.save("-full");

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

import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import javax.imageio.ImageIO;

/** From the repository root, run java tools/PeregrineMagazineSprites.java [--check] with JDK 17. */
public class PeregrineMagazineSprites {
    enum Load {
        counterpoint(0x6874c4, 0x8aa3f4, 0xc3d7ff),
        requiem(0xb96885, 0xffb6c1, 0xffdee3),
        photolysis(0x587a90, 0x8abcd1, 0xd5efff);

        final int shadow, body, glint;
        Load(int shadow, int body, int glint){
            this.shadow = shadow;
            this.body = body;
            this.glint = glint;
        }
    }

    static final int well = 0x353641, dark = 0x4a4b53, steel = 0x6e7080, light = 0x989aa4, edge = 0xc3c5ce;
    final BufferedImage image;

    PeregrineMagazineSprites(int size){
        image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    }

    void face(int color, int... xy){
        Polygon poly = new Polygon();
        for(int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2){
            int dx = Math.abs(xy[i] - xy[j]), dy = Math.abs(xy[i+1] - xy[j+1]);
            if(dx != 0 && dy != 0 && dx != dy)
                throw new IllegalArgumentException("Non-45 degree edge in " + Arrays.toString(xy));
            poly.addPoint(xy[i], xy[i+1]);
        }
        var r = poly.getBounds();
        for(int y = r.y; y < r.y + r.height; y++)
            for(int x = r.x; x < r.x + r.width; x++)
                if(poly.contains(x + .5, y + .5)) image.setRGB(x, y, 0xff000000 | color);
    }

    // Nose profiles stay distinct in the small item slots, even without the material colors.
    void magazine(Load c){
        face(well, 2,17, 6,13, 26,13, 30,17, 30,26, 26,30, 6,30, 2,26);
        for(int x : new int[]{10, 22}){
            face(dark, x-5,12, x+5,12, x+5,24, x-5,24);
            face(steel, x,12, x+5,12, x+5,24, x,24);
            switch(c){
                case counterpoint -> {
                    face(c.shadow, x,1, x+4,5, x+4,12, x,16, x-4,12, x-4,5);
                    face(c.body, x,1, x+4,5, x+4,12, x,16);
                    face(c.glint, x,3, x+2,5, x+2,10, x,8);
                    face(c.body, x-5,14, x,19, x+5,14, x+5,18, x,23, x-5,18);
                }
                case requiem -> {
                    face(c.shadow, x-5,6, x-2,3, x+2,3, x+5,6, x+5,14, x,19, x-5,14);
                    face(c.body, x-5,6, x-2,3, x+2,3, x+5,6, x+5,11, x,16, x-5,11);
                    face(c.glint, x,5, x+4,9, x,13, x-4,9);
                }
                case photolysis -> {
                    face(c.shadow, x-5,6, x-2,3, x-2,10, x,12, x+5,7, x+5,15, x,20, x-5,15);
                    face(c.body, x-5,8, x,13, x+2,11, x+2,2, x+5,5, x+5,12, x,17, x-5,12);
                    face(c.glint, x+2,4, x+4,6, x+4,11, x+2,13);
                }
            }
        }
        // The two rounds share a single crimped ferrule and central lock.
        face(dark, 2,18, 7,23, 25,23, 30,18, 30,26, 26,30, 6,30, 2,26);
        face(light, 2,15, 9,22, 23,22, 30,15, 30,21, 25,26, 7,26, 2,21);
        face(steel, 2,15, 9,22, 9,26, 7,26, 2,21);
        face(edge, 23,22, 30,15, 30,19, 27,22);
        face(well, 12,24, 16,20, 20,24, 20,30, 12,30);
        face(c.body, 14,25, 16,23, 18,25, 18,28, 14,28);
    }

    // Four anchored braces flank the upper and lower feeds.
    void corners(int shadow, int shine, int... points){
        for(int i = 0; i < 4; i++){
            face(i < 2 ? shine : shadow, points);
            for(int k = 0; k < points.length; k += 2){
                int x = points[k];
                points[k] = 64 - points[k+1];
                points[k+1] = x;
            }
        }
    }

    void jaws(int shadow, int shine, int... points){
        face(shadow, points);
        for(int k = 0; k < points.length; k += 2) points[k] = 64 - points[k];
        face(shine, points);
    }

    // The press jaws and guide rails surround a recessed carrier. The same item fits at 1:1.
    void packer(Load c, BufferedImage load){
        face(steel, 0,0, 64,0, 64,64, 0,64);
        face(light, 0,0, 64,0, 64,64);
        face(dark, 0,16, 16,0, 48,0, 64,16, 64,48, 48,64, 16,64, 0,48);
        face(well, 12,21, 21,12, 43,12, 52,21, 52,43, 43,52, 21,52, 12,43);
        for(int y : new int[]{0, 52}){
            face(steel, 14,y+6, 20,y, 44,y, 50,y+6, 44,y+12, 20,y+12);
            face(light, 14,y+6, 20,y, 44,y, 50,y+6);
            face(c.shadow, 20,y+5, 44,y+5, 40,y+9, 24,y+9);
            face(c.body, 20,y+5, 24,y+1, 40,y+1, 44,y+5);
        }
        corners(steel, light, 0,0, 14,0, 14,7, 20,13, 13,20, 7,14, 0,14);
        corners(light, edge, 0,0, 14,0, 9,5, 5,5, 5,9, 0,14);
        corners(dark, steel, 6,10, 10,6, 19,15, 15,19);
        corners(light, edge, 11,15, 15,11, 18,14, 14,18);
        jaws(steel, light, 0,19, 6,19, 16,29, 16,37, 6,47, 0,47);
        jaws(light, edge, 0,19, 6,19, 16,29, 16,33, 12,33, 4,25, 0,25);
        jaws(dark, steel, 0,39, 8,39, 4,43, 0,43);
        jaws(dark, dark, 0,27, 9,27, 15,33, 9,39, 0,39);
        jaws(c.shadow, c.body, 0,30, 8,30, 11,33, 8,36, 0,36);
        jaws(c.body, c.glint, 0,30, 8,30, 11,33, 0,33);
        var g = image.createGraphics();
        g.drawImage(load, 16, 16, null);
        g.dispose();
    }

    void save(String name, boolean check) throws IOException{
        File file = new File("assets/sprites", name + ".png");
        if(check){
            var saved = ImageIO.read(file);
            int n = image.getWidth();
            if(saved == null || saved.getWidth() != n || saved.getHeight() != n ||
                saved.getColorModel().getPixelSize() != 32 || !saved.getColorModel().hasAlpha() ||
                !Arrays.equals(saved.getRGB(0, 0, n, n, null, 0, n), image.getRGB(0, 0, n, n, null, 0, n)))
                throw new IllegalStateException("Sprite differs: " + file);
        }else{
            ImageIO.write(image, "png", file);
        }
    }

    public static void main(String[] args) throws IOException{
        if(args.length > 1 || (args.length == 1 && !args[0].equals("--check")))
            throw new IllegalArgumentException("Expected [--check]");
        for(Load c : Load.values()){
            var magazine = new PeregrineMagazineSprites(32);
            var packer = new PeregrineMagazineSprites(64);
            magazine.magazine(c);
            packer.packer(c, magazine.image);
            magazine.save(c + "-magazine", args.length == 1);
            packer.save(c + "-packer", args.length == 1);
        }
    }
}

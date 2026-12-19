import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/** Pixel sources for the two static crystal items. Pass the destination sprite directory. */
public class CrystalSprites {
    private final BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);

    // Each row of a facet is a single span. Coordinates are pixel edges, not pixel centers.
    private void face(int color, int... xy) {
        for (int y = 0; y < icon.getHeight(); y++) {
            int left = icon.getWidth(), right = 0;
            for (int i = 0, j = xy.length - 2; i < xy.length; j = i, i += 2) {
                int a = xy[j + 1], b = xy[i + 1];
                if ((a > y) == (b > y)) continue;
                double x = xy[j] + (xy[i] - xy[j]) * (y + .5 - a) / (b - a);
                left = Math.min(left, (int)Math.floor(x));
                right = Math.max(right, (int)Math.ceil(x));
            }
            for (int x = left; x < right; x++) icon.setRGB(x, y, 0xff000000 | color);
        }
    }

    private void thorium() {
        int shade = 0xa94a73, body = 0xf886b1, light = 0xffd5e3;
        // Lay the three rods back to front, with a bevel at each exposed end.
        for (int i = 0; i < 3; i++) {
            int x = 2 + 6*i, y = 14 - 6*i;
            face(shade, x,y+4, x+4,y, x+7,y, x+16,y+9, x+16,y+13, x+13,y+16, x+9,y+16, x,y+7);
            face(body, x,y+3, x+3,y, x+7,y, x+16,y+9, x+16,y+12, x+13,y+15,
                x+11,y+15, x+9,y+13, x+9,y+10, x+2,y+3);
            face(light, x+2,y+1, x+3,y, x+7,y, x+15,y+8, x+11,y+8, x+10,y+9);
        }
    }

    private void doralia() {
        int shade = 0xb57523, body = 0xeac34f, light = 0xffeda9;
        // Two smaller offshoots flank the tall central point.
        face(shade, 2,10, 8,10, 16,18, 16,30, 13,30, 2,19);
        face(body, 2,10, 8,10, 15,17, 15,26, 2,13);
        face(light, 2,10, 8,10, 14,16, 8,16);

        face(shade, 10,8, 17,1, 24,8, 24,19, 13,30, 10,27);
        face(body, 15,11, 21,5, 24,8, 24,19, 15,28);
        face(light, 10,8, 17,1, 24,8, 17,15);

        face(shade, 13,23, 22,14, 30,14, 30,21, 21,30, 13,30);
        face(body, 13,26, 25,14, 30,14, 30,18, 21,27, 13,27);
        face(light, 24,14, 30,14, 30,20, 24,20);
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) throw new IllegalArgumentException("Expected output directory");
        var dir = new File(args[0]);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Cannot create " + dir);
        var fuel = new CrystalSprites();
        var crystal = new CrystalSprites();
        fuel.thorium();
        crystal.doralia();
        ImageIO.write(fuel.icon, "png", new File(dir, "crystal-thorium.png"));
        ImageIO.write(crystal.icon, "png", new File(dir, "doralia.png"));
    }
}

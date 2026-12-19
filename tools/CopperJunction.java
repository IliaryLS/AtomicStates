import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Editable pixel geometry for the 1x1 separator. No input textures or resampling. */
public class CopperJunction {
    static final int seam = 0x393844, channel = 0x514e56;
    static final int copperShadow = 0x965636, copper = 0xd59151, copperLight = 0xfab765;
    static final int steam = 0xffffff, steamShade = 0xb9bdc9, water = 0x8aa3f4, waterShade = 0x5269b1;

    static void pixel(BufferedImage image, int x, int y, int rgb) {
        image.setRGB(x, y, 0xff000000 | rgb);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length == 0 ? "assets/sprites" : args[0]);
        var names = new String[]{"bottom", "steam", "water", "top"};
        var layers = new BufferedImage[names.length];
        for (int i = 0; i < names.length; i++) layers[i] = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
            int u = Math.max(x - 16, 15 - x), v = Math.max(y - 16, 15 - y);
            int lo = Math.min(u, v), hi = Math.max(u, v);
            // Four bevelled copper couplings on a fixed, top-right-lit frame.
            boolean lit = x > y;
            int base = seam;
            if (lo >= 6 && u + v >= 15) {
                base = lit ? copper : copperShadow;
                if (lo >= 8 && u + v >= 19) base = lit ? copperLight : copper;
                if (y >= 30 || x < 2) base = copperShadow;
                if (x >= 30 || y < 2) base = copperLight;
                if (lo >= 11 && hi <= 13) base = lit ? copper : copperShadow;
            }
            if (hi <= 9 && u + v <= 13) base = lit ? 0x9c999f : 0x666575;
            if (hi <= 8 && u + v <= 11) base = seam;
            if (hi <= 7 && u + v <= 10) {
                base = channel;
                if (hi >= 5) pixel(layers[1], x, y, 0xeeeeef);
                else if (hi == 4 || u + v >= 6) base = seam;
                else pixel(layers[2], x, y, 0xffffff);
            }
            pixel(layers[0], x, y, base);

            // Only the port bands turn. White has an outward chevron, blue a split rail.
            if (lo <= 4 && hi >= 10) {
                if (u > v) {
                    int tip = hi + lo;
                    if (tip <= 15) pixel(layers[3], x, y, tip >= 12 ? steam : steamShade);
                } else {
                    pixel(layers[3], x, y, lo < 2 && hi >= 12 ? waterShade : water);
                }
            }
        }
        for (int i = 0; i < names.length; i++) {
            ImageIO.write(layers[i], "PNG", new File(dir, "copper-junction-" + names[i] + ".png"));
        }
        // Supply the empty icon to clients loading raw assets without an editor cache.
        var g = layers[0].createGraphics();
        g.drawImage(layers[3], 0, 0, null);
        g.dispose();
        ImageIO.write(layers[0], "PNG", new File(dir, "copper-junction.png"));
    }
}

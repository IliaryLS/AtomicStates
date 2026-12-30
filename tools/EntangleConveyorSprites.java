import java.awt.image.BufferedImage;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Pixel sources for dp-entangle-conveyor (32x32, 45-degree increments).
 * Run: java tools/EntangleConveyorSprites.java
 *
 * Regions:
 * -0         : minimal directional micro-chevron (middle / move tiles, unpowered base)
 * -1         : compact filled forward-pointing kite (stateLoad, unpowered base)
 * -2         : compact hollow diamond with forward release point (stateUnload, unpowered base)
 * -edge      : transparent (no continuous side rails)
 * -stack     : rotating directional entangle-violet energy field with bright leading crescent (+x)
 * -glow      : powered additive glow for move/unload tiles (scales with power.status)
 * -edge-glow : powered additive glow for intake tiles (scales with power.status)
 * (base)     : UI / build menu icon
 */
public final class EntangleConveyorSprites {
    static final int N = 32;
    static final int CLEAR = 0x00000000;

    // High-contrast two-tone unpowered markers:
    // Deep plum-violet rim stays readable on pure snow/sand; cool lavender core reads on basalt/stone.
    static final int MARK_RIM  = 0xe82a1a42;
    static final int MARK_CORE = 0xecccb8eb;
    static final int MARK_FILL = 0xe88d5fd4;

    // Entangle-violet palette for the moving energy field (-stack).
    static final int VIOLET_RGB = 0xa966ff;
    static final int LILAC_RGB  = 0xe4c6ff;
    static final int CREST_RGB  = 0xf4e4ff;
    static final int DEEP_RGB   = 0x622eb8;

    // Fold along the boundary between the two central pixels (-1 and 0).
    static int abs(int i) {
        return i < 0 ? -1 - i : i;
    }

    static int argb(int a, int rgb) {
        if (a <= 0) return CLEAR;
        if (a > 255) a = 255;
        return (a << 24) | (rgb & 0xffffff);
    }

    static int lerpRgb(int rgbA, int rgbB, double t) {
        t = Math.max(0.0, Math.min(1.0, t));
        int rA = (rgbA >> 16) & 0xff, gA = (rgbA >> 8) & 0xff, bA = rgbA & 0xff;
        int rB = (rgbB >> 16) & 0xff, gB = (rgbB >> 8) & 0xff, bB = rgbB & 0xff;
        int r = (int) Math.round(rA + (rB - rA) * t);
        int g = (int) Math.round(gA + (gB - gA) * t);
        int b = (int) Math.round(bA + (bB - bA) * t);
        return (r << 16) | (g << 8) | b;
    }

    // State 0: minimal 45-degree micro-chevron pointing +x (6x8 px core, >95% open ground).
    static boolean moveCore(int x, int y) {
        int b = abs(y);
        return b < 4 && x >= -2 && x < 4 && (x + b == 1 || x + b == 2);
    }

    // State 1 (intake): compact filled 45-degree forward-pointing kite.
    static boolean loadCore(int x, int y) {
        int a = abs(x), b = abs(y);
        if (x >= 0) return x + b <= 4;
        return a + b <= 2;
    }

    // State 2 (discharge): compact hollow 45-degree diamond + forward release point (+x).
    static boolean unloadCore(int x, int y) {
        int a = abs(x), b = abs(y), h = a + b;
        if (h == 4) return true;
        return x >= 3 && b <= 1 && (x + b == 5);
    }

    static boolean coreMask(int state, int x, int y) {
        return switch (state) {
            case 0 -> moveCore(x, y);
            case 1 -> loadCore(x, y);
            case 2 -> unloadCore(x, y);
            default -> false;
        };
    }

    // Two-tone unpowered marker with 1px 4-neighbor dark plum contrast rim.
    static int markerPixel(int state, int x, int y) {
        if (coreMask(state, x, y)) {
            int a = abs(x), b = abs(y), h = a + b;
            if (state == 1 && h <= 1) return MARK_FILL;
            return MARK_CORE;
        }
        if (coreMask(state, x - 1, y) || coreMask(state, x + 1, y)
            || coreMask(state, x, y - 1) || coreMask(state, x, y + 1)) {
            return MARK_RIM;
        }
        return CLEAR;
    }

    // Rotating directional energy field cradling the cargo (-stack).
    // +x is forward (0 deg): focused luminous leading crescent ahead of cargo,
    // fading openly into transparent terrain on flanks and rear (zero capsule border, zero wake).
    // Tuned to moderate alpha so cutting power (-glow off) visibly dims the field while cargo stays visible.
    static int stackPixel(int x, int y) {
        int a = abs(x), b = abs(y), h = a + b;
        int m = Math.max(a, b);
        // 45-degree chamfered octagon metric: oct = 11 corresponds to m <= 11, h <= 16.
        int oct = Math.max(m, h - 5);
        if (oct > 14) return CLEAR;

        // Forward bias: 0.0 at rear (-10), 1.0 at front (+12).
        double fwd = Math.max(0.0, Math.min(1.0, (x + 10.0) / 22.0));

        // 1. Leading-edge energy crescent (strictly concentrated on the forward arc, x >= 0).
        if (oct >= 10 && oct <= 12) {
            if (x >= 9 && b <= 6) {
                // Bright leading bow right in front of the cargo (+x).
                int rgb = (oct == 11) ? CREST_RGB : LILAC_RGB;
                int alpha = (oct == 11) ? 195 : (oct == 10 ? 150 : 120);
                return argb(alpha, rgb);
            }
            if (x >= 2) {
                // 45-degree forward shoulders smoothly sweeping back and dimming.
                double t = Math.max(0.0, Math.min(1.0, (x - 1.0) / 9.0));
                int rgb = lerpRgb(VIOLET_RGB, LILAC_RGB, t);
                int alpha = (oct == 11)
                    ? (int) Math.round(52 + 118 * t)
                    : (int) Math.round(24 + 82 * t);
                return argb(alpha, rgb);
            }
            if (x >= -4) {
                // Gentle lateral wisp fading cleanly before the rear (no closed rear wall).
                double t = Math.max(0.0, Math.min(1.0, (x + 5.0) / 7.0));
                int rgb = lerpRgb(DEEP_RGB, VIOLET_RGB, t);
                int alpha = (oct == 11)
                    ? (int) Math.round(6 + 40 * t)
                    : (int) Math.round(18 * t);
                return argb(alpha, rgb);
            }
            // Open rear (x < -4): completely transparent outer shell -> zero trail, zero boxy frame!
            return CLEAR;
        }

        // 2. Outer soft bloom (oct = 13..14): strictly ahead of leading crescent (+x >= 3).
        if (oct > 12) {
            if (x < 3) return CLEAR;
            int dist = oct - 12; // 1 or 2
            double f = Math.pow(Math.max(0.0, (x - 2.0) / 11.0), 1.4);
            int maxA = (dist == 1) ? 84 : 28;
            int alpha = (int) Math.round(maxA * f);
            int rgb = lerpRgb(VIOLET_RGB, LILAC_RGB, f * 0.55);
            return argb(alpha, rgb);
        }

        // 3. Soft translucent energy cradle directly under the cargo (oct <= 9).
        // Tapered toward the rear so even under small icons it reads as forward-focused lift.
        if (x < -7 && oct >= 8) return CLEAR;
        double rearFade = Math.max(0.0, Math.min(1.0, (x + 10.0) / 12.0));
        int frontBoost = (x >= 6 && oct >= 8) ? 28 : 0;
        int alpha = (int) Math.round((14 + 36 * fwd) * (0.35 + 0.65 * rearFade) + frontBoost);
        int rgb = lerpRgb(DEEP_RGB, VIOLET_RGB, 0.3 + 0.7 * fwd);
        return argb(alpha, rgb);
    }

    // Powered additive glow layer (-glow for state 0/2, -edge-glow for state 1).
    // Drawn by StackConveyorBuild.draw() with Blending.additive & Draw.color(glowColor, glowAlpha * power.status).
    // Uses a compact centered 45-degree octagonal pulse that fits both state 0 and state 2 cleanly,
    // stays well inside tile edges (oct <= 11 -> never forms a continuous stripe),
    // and provides an unmistakable energized violet aura that drops to 0 on power loss.
    static int glowPixel(boolean intake, int x, int y) {
        int a = abs(x), b = abs(y), h = a + b;
        int m = Math.max(a, b);
        if (intake) {
            // Intake glow: illuminates the filled diamond cleanly, zero by oct >= 11.
            int oct = Math.max(m, h - 4);
            if (oct > 10) return CLEAR;
            int coreA = loadCore(x, y) ? 210 : 0;
            int[] falloff = {195, 190, 180, 162, 136, 106, 76, 48, 26, 12, 4};
            return argb(Math.max(coreA, falloff[oct]), 0xffffff);
        } else {
            // Move / unload glow: centered 45-degree octagonal energy pulse (harmonious on both
            // state 0 micro-chevron and state 2 hollow diamond, plus strong under-bloom behind cargo).
            // Slight +x forward bias inside the tile without clashing with state 2's hollow ring.
            int oct = Math.max(m, h - 4);
            if (oct > 11) return CLEAR;
            int[] halo = {165, 165, 160, 148, 130, 108, 84, 60, 38, 22, 10, 3};
            int alpha = halo[oct];
            if (x >= 1 && x <= 4 && b <= 3) alpha = Math.min(205, alpha + 28);
            return argb(alpha, 0xffffff);
        }
    }

    static int over(int dst, int src) {
        int sa = (src >>> 24) & 0xff;
        if (sa == 0) return dst;
        if (sa == 255) return src;
        int da = (dst >>> 24) & 0xff;
        if (da == 0) return src;
        int sr = (src >>> 16) & 0xff, sg = (src >>> 8) & 0xff, sb = src & 0xff;
        int dr = (dst >>> 16) & 0xff, dg = (dst >>> 8) & 0xff, db = dst & 0xff;
        int inv = 255 - sa;
        int outA = sa + (da * inv + 127) / 255;
        if (outA == 0) return CLEAR;
        int outR = (sr * sa + dr * da * inv / 255) / outA;
        int outG = (sg * sa + dg * da * inv / 255) / outA;
        int outB = (sb * sa + db * da * inv / 255) / outA;
        return (outA << 24) | (Math.min(255, outR) << 16) | (Math.min(255, outG) << 8) | Math.min(255, outB);
    }

    static int addGlow(int dst, int glowMask, int tintRgb, double scale) {
        int ga = (int) Math.round(((glowMask >>> 24) & 0xff) * scale);
        if (ga <= 0) return dst;
        int tr = (tintRgb >>> 16) & 0xff, tg = (tintRgb >>> 8) & 0xff, tb = tintRgb & 0xff;
        int da = (dst >>> 24) & 0xff;
        int dr = (dst >>> 16) & 0xff, dg = (dst >>> 8) & 0xff, db = dst & 0xff;
        int addR = (tr * ga) / 255, addG = (tg * ga) / 255, addB = (tb * ga) / 255;
        int outA = Math.min(255, da + ga);
        int outR = Math.min(255, (dr * da) / 255 + addR);
        int outG = Math.min(255, (dg * da) / 255 + addG);
        int outB = Math.min(255, (db * da) / 255 + addB);
        if (outA == 0) return CLEAR;
        return (outA << 24)
            | (Math.min(255, outR * 255 / outA) << 16)
            | (Math.min(255, outG * 255 / outA) << 8)
            | Math.min(255, outB * 255 / outA);
    }

    static int iconPixel(int x, int y) {
        int c = stackPixel(x, y);
        c = over(c, markerPixel(0, x, y));
        c = addGlow(c, glowPixel(false, x, y), VIOLET_RGB, 0.55);
        return c;
    }

    static int pixel(String suffix, int x, int y) {
        return switch (suffix) {
            case "-0" -> markerPixel(0, x, y);
            case "-1" -> markerPixel(1, x, y);
            case "-2" -> markerPixel(2, x, y);
            case "-edge" -> CLEAR;
            case "-stack" -> stackPixel(x, y);
            case "-glow" -> glowPixel(false, x, y);
            case "-edge-glow" -> glowPixel(true, x, y);
            case "" -> iconPixel(x, y);
            default -> throw new IllegalArgumentException(suffix);
        };
    }

    public static void main(String[] args) throws Exception {
        String[] suffixes = {"-0", "-1", "-2", "-edge", "-stack", "-glow", "-edge-glow", ""};
        for (String suffix : suffixes) {
            var image = new BufferedImage(N, N, BufferedImage.TYPE_INT_ARGB);
            for (int y = -16; y < 16; y++) {
                for (int x = -16; x < 16; x++) {
                    image.setRGB(x + 16, y + 16, pixel(suffix, x, y));
                }
            }
            var path = Path.of("assets/sprites/entangle-conveyor" + suffix + ".png");
            ImageIO.write(image, "png", path.toFile());
        }
    }
}

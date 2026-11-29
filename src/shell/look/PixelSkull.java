package shell.look;

import java.util.ArrayList;
import java.util.List;

import static shell.look.Style.*;

/**
 * The drawn orange skull (MYSHELL_LOGO=orange, and the fallback when no picture can be loaded):
 * angry slanted eyes that burn, a crack, a jagged grin with fangs.
 */
final class PixelSkull implements Logo {
    /**
     * Left half; the right half is the mirror image (without the crack).
     *   # bone   . empty   E eye core (hottest)   e eye edge   c crack
     */
    private static final String[] LEFT = {
            ".......######",
            ".....########",
            "...##########",
            "..######c####",
            ".#######c####",
            ".######c#####",
            "######c######",
            "######cc#####",
            "#######c#####",
            "#############",
            "#############",
            "##....#######", // the sockets slope down towards the nose: angry brows
            "##.......####",
            "##.ee......##",
            "##.eEEe.....#",
            "##..eEEEe...#",
            "##....eEEe..#",
            "###.....ee..#",
            "####........#",
            "#####......##",
            "############.", // nose
            ".##########..",
            "..########...",
            "..##########.",
            "...##########",
            "...###.###.##", // upper teeth with a long fang
            "....#...#...#",
            "........#....",
            "......#...#..", // lower teeth
            "...#.###.###.",
            "...##########",
            "....#########",
            ".....########",
    };
    private static final String[] PIXELS = mirror(LEFT);

    /** Molten colours: hot yellow on the crown, orange, burnt red-brown at the jaw. */
    private static final int[] BONE = {0xffd666, 0xff8c1a, 0xea580c, 0x7c2d12};
    private static final int EYE_CORE = 0xfff0b0, EYE_EDGE = 0xff2e1e, CRACK = 0x3c190f;

    @Override public int width() { return PIXELS[0].length(); }
    @Override public int pixelRows() { return PIXELS.length; }
    @Override public int frameMillis() { return 65; }

    @Override
    public int[][] fadeIn(double heat) {
        return picture(heat, 0); // eyes still dark
    }

    /** The eyes ignite: flicker, then burn. */
    @Override
    public List<int[][]> frames() {
        List<int[][]> frames = new ArrayList<>();
        for (double glow : new double[]{0.0, 0.3, 0.0, 0.6, 0.15, 0.9, 0.45, 1.0, 0.7, 1.0}) frames.add(picture(1, glow));
        return frames;
    }

    private int[][] picture(double heat, double glow) {
        int[][] picture = new int[PIXELS.length][width()];
        for (int y = 0; y < PIXELS.length; y++) {
            for (int x = 0; x < width(); x++) {
                Integer colour = pixel(x, y, heat, glow);
                picture[y][x] = colour == null ? -1 : colour;
            }
        }
        return picture;
    }

    private Integer pixel(int x, int y, double heat, double glow) {
        if (y >= PIXELS.length) return null;
        char c = PIXELS[y].charAt(x);
        return switch (c) {
            case '#' -> {
                // mostly top → bottom, a bit darker towards the sides
                double t = 0.8 * y / (PIXELS.length - 1) + 0.2 * Math.abs(x - width() / 2.0) / (width() / 2.0);
                yield mix(BASE, along(t, BONE), heat);
            }
            case 'c' -> mix(BASE, CRACK, heat);
            case 'E', 'e' -> glow <= 0.02 ? null : mix(BASE, c == 'E' ? EYE_CORE : EYE_EDGE, glow);
            default -> null;
        };
    }

    private static String[] mirror(String[] halves) {
        String[] rows = new String[halves.length];
        for (int i = 0; i < halves.length; i++) {
            rows[i] = halves[i] + new StringBuilder(halves[i]).reverse().toString().replace('c', '#');
        }
        return rows;
    }
}

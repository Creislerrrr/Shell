package shell.look;

import java.util.regex.Pattern;

/**
 * Colours and text effects for the terminal, as ANSI escape codes.
 *
 * Modern terminals (foot, kitty, alacritty, …) understand "truecolor": any RGB colour, written as
 *     ESC [ 38;2;R;G;B m   (text colour)        ESC [ 48;2;R;G;B m   (background colour)
 * The accents are pastel colours (based on Catppuccin Mocha); the neutrals (TEXT … BASE) match myShell's
 * own terminal theme, "Crypt" ({@link Theme}): bone-white text, red-tinted greys on near-black.
 */
public final class Style {
    private Style() { }

    public static final String RESET = "\033[0m", BOLD = "\033[1m", ITALIC = "\033[3m";

    // palette
    public static final int LAVENDER = 0xb4befe, MAUVE = 0xcba6f7, PINK = 0xf5c2e7, FLAMINGO = 0xf2cdcd,
            RED = 0xf38ba8, PEACH = 0xfab387, YELLOW = 0xf9e2af, GREEN = 0xa6e3a1, TEAL = 0x94e2d5,
            SKY = 0x89dceb, BLUE = 0x89b4fa, TEXT = 0xe8dfd3, SUBTEXT = 0xb9aea3, OVERLAY = 0x8a6f73,
            SURFACE = 0x4a3438, BASE = 0x0c0809, EMBER = 0xff2e63;

    private static final Pattern ANSI = Pattern.compile("\033\\[[0-9;?]*[A-Za-z]|\033\\][^\007]*\007");

    public static String fg(int rgb) {
        return "\033[38;2;" + (rgb >> 16 & 0xff) + ";" + (rgb >> 8 & 0xff) + ";" + (rgb & 0xff) + "m";
    }

    public static String bg(int rgb) {
        return "\033[48;2;" + (rgb >> 16 & 0xff) + ";" + (rgb >> 8 & 0xff) + ";" + (rgb & 0xff) + "m";
    }

    /** The colour between a (t = 0) and b (t = 1). */
    public static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) Math.round((a >> 16 & 0xff) + ((b >> 16 & 0xff) - (a >> 16 & 0xff)) * t);
        int g = (int) Math.round((a >> 8 & 0xff) + ((b >> 8 & 0xff) - (a >> 8 & 0xff)) * t);
        int bl = (int) Math.round((a & 0xff) + ((b & 0xff) - (a & 0xff)) * t);
        return r << 16 | g << 8 | bl;
    }

    /** A colour along several stops: t = 0 → first, t = 1 → last. */
    public static int along(double t, int... stops) {
        if (stops.length == 1) return stops[0];
        t = Math.max(0, Math.min(1, t)) * (stops.length - 1);
        int i = Math.min((int) t, stops.length - 2);
        return mix(stops[i], stops[i + 1], t - i);
    }

    /** Every character in its own colour, running through the stops from left to right. */
    public static String gradient(String text, int... stops) {
        StringBuilder result = new StringBuilder();
        int[] chars = text.codePoints().toArray();
        for (int i = 0; i < chars.length; i++) {
            double t = chars.length == 1 ? 0 : (double) i / (chars.length - 1);
            result.append(fg(along(t, stops))).appendCodePoint(chars[i]);
        }
        return result.append(RESET).toString();
    }

    /** How many columns the text takes on screen: escape codes are invisible. (Icons count as 1.) */
    public static int width(String text) {
        return (int) ANSI.matcher(text).replaceAll("").codePoints().count();
    }
}

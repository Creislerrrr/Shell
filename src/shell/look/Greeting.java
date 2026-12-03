package shell.look;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

import static shell.look.Style.*;

/**
 * The startup screen: a skull on the left, facts about the computer on the right (like `fastfetch`).
 *
 * The skull is a picture (assets/skull.png, packed into the program) — or any picture you choose with
 * MYSHELL_LOGO=/path/to/picture.png, or MYSHELL_LOGO=orange for the drawn orange skull ({@link PixelSkull}).
 *
 * The animation, about two seconds:
 *   1. the lines appear one after another from the top, the logo fading in
 *   2. the logo's own animation: the neon skull cracks, bursts apart and snaps back broken
 *      ({@link ImageLogo}); the orange one's eyes ignite ({@link PixelSkull})
 *
 * Drawing pixels with text: a cell is twice as high as wide, so one cell shows TWO pixels on top of each
 * other — the character ▀ with text colour = upper pixel and background colour = lower pixel.
 *
 * Redrawing a line already on the screen: cursor UP n lines (ESC [ n A), print over it, DOWN again (ESC [ n B).
 */
public final class Greeting {
    private Greeting() { }

    private static final String GAP = "   ";
    private static final int MAX_LOGO_ROWS = 24, MIN_SIDE_ROWS = 15;

    /** Accents for the facts: neon reds, like the skull. */
    private static final int[] ACCENTS = {0xff5c7a, 0xff1f45, 0xe0002b, 0xc00026, 0xff3355, 0xff7a90};

    /**
     * Prints the screen.
     * @param animate false for output into a file/pipe, or when animations are switched off
     */
    public static void show(PrintStream out, Map<String, String> env, int terminalWidth, int terminalHeight,
                            boolean animate) {
        List<String> info = infoLines(env);
        Layout layout = arrange(loadLogo(env.get("MYSHELL_LOGO")), info, terminalWidth, terminalHeight);
        Logo logo = layout.logo();
        int rows = layout.rows();

        List<int[][]> frames = logo != null ? logo.frames() : List.of();
        if (!animate) {
            int[][] picture = logo != null ? (frames.isEmpty() ? logo.fadeIn(1) : frames.getLast()) : null;
            for (int row = 0; row < rows; row++) out.println(layout.line(row, picture));
            out.println();
            out.flush();
            return;
        }

        out.print("\033[?25l"); // hide the cursor while drawing
        try {
            // 1. lines appear from the top, the logo fading in
            for (int row = 0; row < rows; row++) {
                double heat = 0.35 + 0.65 * row / Math.max(1, rows - 1);
                out.println(layout.line(row, logo != null ? logo.fadeIn(heat) : null));
                out.flush();
                sleep(28);
            }
            if (logo != null) {
                layout.redrawAll(out, logo.fadeIn(1));
                sleep(160);
                // 2. the logo's own animation
                for (int[][] frame : frames) {
                    layout.redrawAll(out, frame);
                    sleep(logo.frameMillis());
                }
            }
            out.println();
        } finally {
            out.print("\033[?25h"); // cursor back
            out.flush();
        }
    }

    /**
     * Where the logo goes, depending on the window size (a tiled window is often narrow):
     *   1. next to the facts, as big as fits (at least MIN_SIDE_ROWS rows)
     *   2. above the facts — the window is too narrow for both side by side
     *   3. a smaller logo next to the facts
     *   4. no logo at all (tiny window)
     */
    private static Layout arrange(IntFunction<Logo> logoOfSize, List<String> info, int width, int height) {
        if (logoOfSize == null) return Layout.withoutLogo(info);
        int infoWidth = info.stream().mapToInt(Style::width).max().orElse(0);
        int sideSpace = width - 2 - GAP.length() - infoWidth - 1;
        int maxRows = Math.max(8, Math.min(MAX_LOGO_ROWS, height - 6));

        for (int rows = maxRows; rows >= MIN_SIDE_ROWS; rows--) {                     // 1.
            Logo logo = logoOfSize.apply(rows);
            if (logo.width() <= sideSpace) return Layout.besides(logo, info);
        }
        for (int rows = Math.min(maxRows, height - info.size() - 5); rows >= 10; rows--) { // 2.
            Logo logo = logoOfSize.apply(rows);
            if (logo.width() <= width - 3) return Layout.above(logo, info);
        }
        for (int rows = MIN_SIDE_ROWS - 1; rows >= 8; rows--) {                       // 3.
            Logo logo = logoOfSize.apply(rows);
            if (logo.width() <= sideSpace) return Layout.besides(logo, info);
        }
        return Layout.withoutLogo(info);                                               // 4.
    }

    /**
     * MYSHELL_LOGO: a picture file, "orange" for the drawn skull, "none"; default: the packed skull.png.
     * Returns a maker for a logo of a given number of text rows (the orange skull has one fixed size).
     */
    private static IntFunction<Logo> loadLogo(String choice) {
        if ("none".equals(choice)) return null;
        if ("orange".equals(choice)) return rows -> new PixelSkull();
        try (InputStream in = choice != null && !choice.isBlank()
                ? Files.newInputStream(Path.of(choice))
                : Greeting.class.getResourceAsStream("skull.png")) {
            if (in == null) return rows -> new PixelSkull(); // picture missing (not copied into the build)
            BufferedImage image = ImageLogo.read(in);
            return rows -> new ImageLogo(image, rows);
        } catch (IOException | RuntimeException e) {
            return rows -> new PixelSkull();
        }
    }

    // ---------------------------------------------------------------- one line = logo part + facts part

    /**
     * @param above   true: logo on top, facts below; false: side by side
     * @param logoTop first screen line of the logo; infoTop: first line of the facts
     */
    private record Layout(Logo logo, boolean above, int rows, int logoTop, List<String> info, int infoTop) {

        static Layout besides(Logo logo, List<String> info) {
            int logoRows = (logo.pixelRows() + 1) / 2;
            int rows = Math.max(info.size(), logoRows);
            return new Layout(logo, false, rows, (rows - logoRows) / 2, info, (rows - info.size()) / 2);
        }

        static Layout above(Logo logo, List<String> info) {
            int logoRows = (logo.pixelRows() + 1) / 2;
            return new Layout(logo, true, logoRows + 1 + info.size(), 0, info, logoRows + 1);
        }

        static Layout withoutLogo(List<String> info) {
            return new Layout(null, false, info.size(), 0, info, 0);
        }

        /** One screen line; `picture` is the logo frame to draw. */
        String line(int row, int[][] picture) {
            StringBuilder line = new StringBuilder();
            int logoRow = row - logoTop;
            boolean logoHere = logo != null && picture != null && logoRow >= 0 && 2 * logoRow < picture.length;
            if (logo != null && !above) {
                line.append("  ").append(logoHere ? logoRow(picture, logoRow) : " ".repeat(logo.width())).append(GAP);
            } else if (logoHere) {
                return "  " + logoRow(picture, logoRow);
            }
            int infoRow = row - infoTop;
            if (infoRow >= 0 && infoRow < info.size()) line.append(above ? "  " : "").append(info.get(infoRow));
            return line.toString();
        }

        /** One text row = pixel rows 2·row (upper half of each cell) and 2·row + 1 (lower half). */
        private static String logoRow(int[][] picture, int row) {
            int[] upper = picture[2 * row];
            int[] lower = 2 * row + 1 < picture.length ? picture[2 * row + 1] : null;
            StringBuilder result = new StringBuilder();
            for (int x = 0; x < upper.length; x++) {
                int top = upper[x], bottom = lower == null ? -1 : lower[x];
                if (top < 0 && bottom < 0) {
                    result.append(RESET).append(' ');
                } else if (bottom < 0) {
                    result.append(RESET).append(fg(top)).append('▀');
                } else if (top < 0) {
                    result.append(RESET).append(fg(bottom)).append('▄');
                } else if (top == bottom) {
                    result.append(RESET).append(fg(top)).append('█');
                } else {
                    result.append(fg(top)).append(bg(bottom)).append('▀');
                }
            }
            return result.append(RESET).toString();
        }

        /** Draws all lines again with a new logo frame: cursor up to the first line, overwrite everything. */
        void redrawAll(PrintStream out, int[][] picture) {
            StringBuilder screen = new StringBuilder("\033[").append(rows).append('A');
            for (int row = 0; row < rows; row++) screen.append('\r').append(line(row, picture)).append("\033[K\n");
            out.print(screen);
            out.flush();
        }
    }

    // ---------------------------------------------------------------- the facts

    private static List<String> infoLines(Map<String, String> env) {
        List<String> lines = new ArrayList<>();
        String title = SystemInfo.title();
        lines.add(BOLD + gradient(title, ACCENTS[0], ACCENTS[3], ACCENTS[5]));
        lines.add(fg(SURFACE) + "─".repeat(title.length()) + RESET);

        List<SystemInfo.Entry> entries = SystemInfo.collect(env);
        for (int i = 0; i < entries.size(); i++) {
            SystemInfo.Entry entry = entries.get(i);
            int accent = along((double) i / Math.max(1, entries.size() - 1), ACCENTS);
            StringBuilder line = new StringBuilder()
                    .append(fg(accent)).append(entry.icon()).append("  ")
                    .append(BOLD).append(String.format("%-9s", entry.label())).append(RESET).append(' ');
            if (entry.bar() >= 0) line.append(bar(entry.bar(), entry.label().equals("Battery"))).append("  ");
            line.append(fg(TEXT)).append(entry.value()).append(RESET);
            lines.add(line.toString());
        }

        lines.add("");
        lines.add(palette());
        return lines;
    }

    /** A usage bar ━━━━━━──── : green when there's room, yellow, then red. Battery: the other way round. */
    private static String bar(double fraction, boolean higherIsBetter) {
        int width = 12;
        int filled = (int) Math.round(fraction * width);
        double danger = higherIsBetter ? 1 - fraction : fraction;
        int colour = along(danger, GREEN, YELLOW, PEACH, RED);
        return fg(colour) + "━".repeat(filled) + fg(SURFACE) + "━".repeat(width - filled) + RESET;
    }

    /** Round colour dots, like the colour blocks at the end of fastfetch: the theme's colours. */
    private static String palette() {
        StringBuilder dots = new StringBuilder();
        for (int i : new int[]{1, 9, 3, 11, 2, 10, 6, 14, 4, 12, 5, 13}) {
            dots.append(fg(Theme.ANSI[i])).append(" "); // \uf111 = a filled circle (Nerd Font)
        }
        return dots.append(RESET).toString();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}

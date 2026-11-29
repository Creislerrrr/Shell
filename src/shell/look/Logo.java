package shell.look;

import java.util.List;

/**
 * Something the startup screen can draw on the left: a picture made of pixels, as int[y][x] colours
 * (-1 = empty, the terminal background shows). Two pixels on top of each other share one text cell
 * (see {@link Greeting}).
 */
interface Logo {
    /** Width in pixels = text columns. */
    int width();

    /** Height in pixels (two per text row). */
    int pixelRows();

    /** The picture while it appears: heat 0 = dark, 1 = full colour. */
    int[][] fadeIn(double heat);

    /** The logo's own animation after it appeared, one picture per frame. The last frame stays on screen. */
    List<int[][]> frames();

    /** How long one frame of {@link #frames()} is shown. */
    int frameMillis();
}

package shell.look;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static shell.look.Style.mix;

/**
 * A logo made from a picture, in dark red neon, that breaks apart and snaps back together.
 *
 * Steps when loading:
 *   1. cut the picture to its visible part and scale it down (each small pixel = average of the big ones)
 *   2. colour: the brightness of each pixel picks a dark red; red pixels of the picture (cracks, blood)
 *      become hot neon
 *   3. split the skull into a few jagged pieces ("Voronoi": every pixel belongs to the nearest of some
 *      seed points; a bit of noise in the distance makes the borders irregular). The borders are the cracks.
 *
 * Every frame is then drawn freshly: pieces moved by their offset, then a bright neon OUTLINE wherever
 * a pixel touches empty space (the silhouette, eye sockets — and the gaps once the pieces separate),
 * then a dark red HALO around everything, which makes it look like it glows.
 */
final class ImageLogo implements Logo {
    /** Brightness (0–255) up to which a pixel counts as background: for cutting, and for drawing. */
    private static final double CROP_BELOW = 45, TRANSPARENT_BELOW = 62; // dark sockets become holes

    /** Free space around the skull for the halo and the flying pieces. */
    private static final int MARGIN_X = 6, MARGIN_TOP = 2, MARGIN_BOTTOM = 3;

    // neon colours
    private static final int[] BODY = {0x120005, 0x260007, 0x42000c, 0x630012, 0x82071d}; // dark → light parts of the picture
    private static final int EDGE = 0xff1f45, CRACK = 0xff5c7a, FLASH = 0xffe3e8, BLOOD = 0xff3355;
    private static final int HALO_NEAR = 0x4a0014, HALO_FAR = 0x26000b;

    /** Where the skull cracks first (relative position: top right, where the picture has its cracks). */
    private static final double IMPACT_X = 0.72, IMPACT_Y = 0.15;
    /** Seed points of the pieces, relative to the skull's size. */
    private static final double[][] SEEDS = {
            {0.28, 0.15}, {0.72, 0.13}, {0.50, 0.38}, {0.17, 0.55}, {0.83, 0.55}, {0.36, 0.86}, {0.66, 0.86}};

    private final int skullW, skullH;   // the scaled picture
    private final int width, height;    // with margins
    private final int[][] body;         // [y][x] neon colour, -1 = empty
    private final boolean[][] blood;    // red in the original picture
    private final int[][] piece;        // which piece a pixel belongs to
    private final double[][] crackTime; // 0..1 when the crack reaches this pixel; NaN = no crack here
    private final double[] pieceDx, pieceDy; // direction each piece flies

    /** Reads the picture file once; {@link #ImageLogo(BufferedImage, int)} then makes it in any size. */
    static BufferedImage read(InputStream in) throws IOException {
        BufferedImage image = ImageIO.read(in);
        if (image == null) throw new IOException("not a picture");
        return image;
    }

    /** @param rows how many text rows the logo uses (the pixel height is twice that) */
    ImageLogo(BufferedImage image, int rows) {
        int[] box = visibleBox(image); // x0, y0, x1, y1
        int sourceW = box[2] - box[0], sourceH = box[3] - box[1];

        height = rows * 2;
        skullH = height - MARGIN_TOP - MARGIN_BOTTOM;
        skullW = Math.max(1, (int) Math.round((double) sourceW * skullH / sourceH));
        width = skullW + 2 * MARGIN_X;

        // 1 + 2: scale down and colour
        body = new int[skullH][skullW];
        blood = new boolean[skullH][skullW];
        for (int y = 0; y < skullH; y++) {
            for (int x = 0; x < skullW; x++) {
                int fromX = box[0] + x * sourceW / skullW, toX = Math.max(fromX + 1, box[0] + (x + 1) * sourceW / skullW);
                int fromY = box[1] + y * sourceH / skullH, toY = Math.max(fromY + 1, box[1] + (y + 1) * sourceH / skullH);
                long r = 0, g = 0, b = 0, n = 0;
                for (int sy = fromY; sy < toY; sy++) {
                    for (int sx = fromX; sx < toX; sx++) {
                        int rgb = image.getRGB(sx, sy);
                        r += rgb >> 16 & 0xff;
                        g += rgb >> 8 & 0xff;
                        b += rgb & 0xff;
                        n++;
                    }
                }
                int colour = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
                double light = brightness(colour);
                body[y][x] = light <= TRANSPARENT_BELOW ? -1 : Style.along(light / 255, BODY);
                blood[y][x] = r / n > 130 && r > 1.8 * g && r > 1.8 * b;
            }
        }

        // 3: pieces, cracks, directions
        piece = new int[skullH][skullW];
        for (int y = 0; y < skullH; y++) {
            for (int x = 0; x < skullW; x++) {
                double best = Double.MAX_VALUE;
                for (int i = 0; i < SEEDS.length; i++) {
                    double dx = x - SEEDS[i][0] * skullW, dy = y - SEEDS[i][1] * skullH;
                    double distance = Math.sqrt(dx * dx + dy * dy) + 4 * noise(x + 31 * i, y + 17 * i);
                    if (distance < best) {
                        best = distance;
                        piece[y][x] = i;
                    }
                }
            }
        }

        crackTime = new double[skullH][skullW];
        double impactX = IMPACT_X * skullW, impactY = IMPACT_Y * skullH;
        double farthest = Math.hypot(Math.max(impactX, skullW - impactX), Math.max(impactY, skullH - impactY));
        for (int y = 0; y < skullH; y++) {
            for (int x = 0; x < skullW; x++) {
                crackTime[y][x] = Double.NaN;
                if (body[y][x] < 0) continue;
                // on a crack = a neighbour (right or below) is solid but belongs to another piece
                boolean border = (x + 1 < skullW && body[y][x + 1] >= 0 && piece[y][x + 1] != piece[y][x])
                        || (y + 1 < skullH && body[y + 1][x] >= 0 && piece[y + 1][x] != piece[y][x]);
                if (border) crackTime[y][x] = Math.hypot(x - impactX, y - impactY) / farthest;
            }
        }

        pieceDx = new double[SEEDS.length];
        pieceDy = new double[SEEDS.length];
        for (int i = 0; i < SEEDS.length; i++) {
            double dx = SEEDS[i][0] - 0.5, dy = SEEDS[i][1] - 0.5;
            double length = Math.max(0.01, Math.hypot(dx, dy));
            pieceDx[i] = dx / length;
            pieceDy[i] = dy / length * 0.8;
        }
    }

    @Override public int width() { return width; }
    @Override public int pixelRows() { return height; }
    @Override public int frameMillis() { return 38; }

    @Override
    public int[][] fadeIn(double heat) {
        int[][] picture = compose(0, 0, false, 1.0);
        for (int[] row : picture) {
            for (int x = 0; x < row.length; x++) if (row[x] >= 0) row[x] = mix(Style.BASE, row[x], heat);
        }
        return picture;
    }

    @Override
    public List<int[][]> frames() {
        List<int[][]> frames = new ArrayList<>();
        for (int k = 1; k <= 10; k++) frames.add(compose(0, k / 10.0, false, 1.0)); // the cracks spread
        frames.add(compose(0, 1, true, 1.0));                                       // flash
        frames.add(compose(0, 1, true, 1.0));
        for (double spread : new double[]{0.7, 1.6, 2.7, 3.8, 4.8, 5.5, 5.8}) {      // it bursts apart …
            frames.add(compose(spread, 1, false, 1.0));
        }
        for (double spread : new double[]{4.4, 2.8, 1.6, 0.8, 0.3, 0}) {            // … and snaps back together
            frames.add(compose(spread, 1, false, 1.0));
        }
        for (double glow : new double[]{0.3, 1.0, 0.5, 1.0, 0.75, 1.0}) {           // the cracks and neon flicker
            frames.add(compose(0, 1, false, glow));
        }
        return frames;
    }

    /**
     * One picture.
     * @param spread   how far the pieces have flown apart (pixels)
     * @param cracks   0..1 how far the cracks have spread from the impact
     * @param flash    cracks white-hot
     * @param neon     0..1 brightness of the outline
     */
    private int[][] compose(double spread, double cracks, boolean flash, double neon) {
        int[][] canvas = new int[height][width];
        for (int[] row : canvas) java.util.Arrays.fill(row, -1);

        // the pieces, moved
        for (int y = 0; y < skullH; y++) {
            for (int x = 0; x < skullW; x++) {
                if (body[y][x] < 0) continue;
                int p = piece[y][x];
                int cx = x + MARGIN_X + (int) Math.round(pieceDx[p] * spread);
                int cy = y + MARGIN_TOP + (int) Math.round(pieceDy[p] * spread + 0.08 * spread * spread); // falls a bit
                if (cx < 0 || cy < 0 || cx >= width || cy >= height) continue;

                int colour = blood[y][x] ? BLOOD : body[y][x];
                if (!Double.isNaN(crackTime[y][x]) && crackTime[y][x] <= cracks) {
                    colour = flash ? FLASH : mix(body[y][x], CRACK, 0.4 + 0.6 * neon); // the cracks glow
                }
                canvas[cy][cx] = colour;
            }
        }

        // neon outline: solid pixels that touch empty space
        int[][] result = new int[height][width];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                result[y][x] = canvas[y][x];
                if (canvas[y][x] >= 0 && touchesEmpty(canvas, x, y)) {
                    result[y][x] = mix(canvas[y][x], EDGE, 0.35 + 0.65 * neon);
                }
            }
        }

        // halo: empty pixels close to the skull glow dark red
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (canvas[y][x] >= 0) continue;
                int distance = distanceToSolid(canvas, x, y, 2);
                if (distance == 1) result[y][x] = mix(Style.BASE, HALO_NEAR, neon);
                else if (distance == 2) result[y][x] = mix(Style.BASE, HALO_FAR, neon);
            }
        }
        return result;
    }

    private static boolean touchesEmpty(int[][] canvas, int x, int y) {
        return empty(canvas, x - 1, y) || empty(canvas, x + 1, y) || empty(canvas, x, y - 1) || empty(canvas, x, y + 1);
    }

    private static boolean empty(int[][] canvas, int x, int y) {
        return y < 0 || y >= canvas.length || x < 0 || x >= canvas[0].length || canvas[y][x] < 0;
    }

    /** 1 or 2 if a solid pixel is that close (counting diagonals as 1), otherwise 0. */
    private static int distanceToSolid(int[][] canvas, int x, int y, int max) {
        for (int d = 1; d <= max; d++) {
            for (int dy = -d; dy <= d; dy++) {
                for (int dx = -d; dx <= d; dx++) {
                    if (!empty(canvas, x + dx, y + dy)) return d;
                }
            }
        }
        return 0;
    }

    /** Smooth random-looking value 0..1: random numbers on a coarse grid, blended in between. */
    private static double noise(int x, int y) {
        int gx = Math.floorDiv(x, 3), gy = Math.floorDiv(y, 3);
        double fx = (x - gx * 3) / 3.0, fy = (y - gy * 3) / 3.0;
        double top = hash(gx, gy) * (1 - fx) + hash(gx + 1, gy) * fx;
        double bottom = hash(gx, gy + 1) * (1 - fx) + hash(gx + 1, gy + 1) * fx;
        return top * (1 - fy) + bottom * fy;
    }

    /** The same "random" number for the same point, every time (so the skull always breaks the same way). */
    private static double hash(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        return ((h ^ (h >>> 16)) & 0xffff) / 65535.0;
    }

    /** The smallest rectangle around everything that isn't dark background. */
    private static int[] visibleBox(BufferedImage image) {
        int x0 = image.getWidth(), y0 = image.getHeight(), x1 = 0, y1 = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if (brightness(image.getRGB(x, y)) > CROP_BELOW) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x + 1);
                    y1 = Math.max(y1, y + 1);
                }
            }
        }
        return x1 > x0 ? new int[]{x0, y0, x1, y1} : new int[]{0, 0, image.getWidth(), image.getHeight()};
    }

    private static double brightness(int rgb) {
        return 0.299 * (rgb >> 16 & 0xff) + 0.587 * (rgb >> 8 & 0xff) + 0.114 * (rgb & 0xff);
    }
}

package shell.look;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;

/**
 * myShell's own colour theme, "Crypt": near-black with a red tint, bone-white text, neon-red accents —
 * the colours of the startup skull. Without it, the window would look like every other terminal on the
 * system (the background and the 16 colours come from the desktop's theme).
 *
 * Two parts:
 *   1. the TERMINAL colours (background, text, cursor, the 16 ANSI colours every program uses). A program
 *      can change them with escape codes ("OSC" = operating system command):
 *          ESC ] 11 ; #rrggbb BEL     background         ESC ] 4 ; n ; #rrggbb BEL   colour n (0–15)
 *          ESC ] 10 ; #rrggbb BEL     text               ESC ] 12 ; #rrggbb BEL      cursor
 *      and reset them to the terminal's own with ESC ] 104 / 110 / 111 / 112 BEL — done when the shell exits.
 *   2. the FILE colours for `ls`, `eza` and the Tab list: LS_COLORS (understood by ls, tree, eza, …) and
 *      EZA_COLORS (eza's extra columns: permissions, sizes, dates, git, the tree lines). They use truecolor
 *      (38;2;R;G;B), so they look the same in every terminal, whatever its palette.
 *
 * MYSHELL_THEME=terminal (in ~/.myshellrc) keeps the terminal's own colours and the system's file colours.
 */
public final class Theme {
    private Theme() { }

    public static final String NAME = "Crypt";

    public static final int BACKGROUND = 0x0c0809, FOREGROUND = 0xe8dfd3, CURSOR = 0xff2e63;

    /** Colours 0–7 (black, red, green, yellow, blue, magenta, cyan, white) and their bright versions 8–15. */
    public static final int[] ANSI = {
            0x1f1517, 0xe8304f, 0x8ccf7e, 0xf2b56b, 0x9d8cff, 0xff6fa8, 0x63cfc4, 0xcfc5b8,
            0x5a4044, 0xff5470, 0xb5ec9c, 0xffd08f, 0xbfb3ff, 0xff9ccb, 0x93ece2, 0xf7f1e8,
    };

    // ---------------------------------------------------------------- file colours

    private static final int ROSE = 0xff5c7a, TEAL = 0x63cfc4, GREEN = 0x8ccf7e, AMBER = 0xf2b56b,
            RED = 0xe8304f, PINK = 0xff9ccb, VIOLET = 0xc77dff, SAND = 0xe6c79c, LILAC = 0xbfb3ff,
            BONE = 0xe8dfd3, DUSK = 0x8a6f73, ASH = 0x5a4044;

    private static final String[] ARCHIVES = {"zip", "tar", "gz", "tgz", "xz", "zst", "bz2", "7z", "rar", "jar", "deb", "rpm"};
    private static final String[] IMAGES = {"png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "ico", "avif"};
    private static final String[] MEDIA = {"mp3", "flac", "wav", "ogg", "opus", "m4a", "mp4", "mkv", "webm", "mov", "avi"};
    private static final String[] CODE = {"java", "kt", "py", "js", "ts", "jsx", "tsx", "c", "h", "cpp", "hpp", "cs",
            "rs", "go", "rb", "php", "lua", "sh", "bash", "zsh", "html", "css", "sql"};
    private static final String[] CONFIG = {"json", "jsonc", "toml", "yaml", "yml", "xml", "ini", "conf", "cfg", "env"};
    private static final String[] DOCS = {"md", "txt", "pdf", "tex", "rst", "doc", "docx", "odt"};
    private static final String[] JUNK = {"class", "o", "tmp", "bak", "swp", "log", "lock"};

    /** The LS_COLORS value of the theme: di = directory, ln = link, ex = program, *.ext = by file ending. */
    public static String lsColors() {
        List<String> rules = new ArrayList<>(List.of(
                "rs=0", "di=" + bold(ROSE), "ln=" + italic(TEAL), "or=" + "9;" + color(RED), "mi=" + color(RED),
                "ex=" + bold(GREEN), "pi=" + color(AMBER), "so=" + color(PINK), "bd=" + bold(AMBER),
                "cd=" + bold(AMBER), "su=" + bold(RED), "sg=" + bold(RED), "tw=" + bold(ROSE), "ow=" + bold(ROSE)));
        add(rules, ARCHIVES, bold(AMBER));
        add(rules, IMAGES, color(PINK));
        add(rules, MEDIA, color(VIOLET));
        add(rules, CODE, color(SAND));
        add(rules, CONFIG, color(LILAC));
        add(rules, DOCS, color(BONE));
        add(rules, JUNK, color(ASH));
        return String.join(":", rules);
    }

    /**
     * EZA_COLORS: what LS_COLORS can't say — eza's columns and its own file groups.
     * ur/uw/ux = user read/write/execute (g… group, t… others), sn/sb = size number/unit, da = date,
     * uu/un = file owner is you / someone else, hd = header line, lp = link target, xx = punctuation
     * (the "-" in permissions and the lines of `lt`'s tree), ga/gm/gd/gv/gt = git new/modified/deleted/renamed/type change,
     * im/vi/mu/lo/co/sc/do/tm/cm = eza's groups: images, video, music, lossless, compressed, source, documents, temp, compiled.
     */
    public static String ezaColors() {
        return String.join(":",
                "ur=" + color(SAND), "gr=" + color(SAND), "tr=" + color(SAND),
                "uw=" + color(ROSE), "gw=" + color(ROSE), "tw=" + color(ROSE),
                "ux=" + color(GREEN), "ue=" + color(GREEN), "gx=" + color(GREEN), "tx=" + color(GREEN),
                "su=" + color(RED), "sf=" + color(RED), "xa=" + color(DUSK),
                "sn=" + color(BONE), "sb=" + color(DUSK), "df=" + color(BONE), "ds=" + color(DUSK),
                "uu=" + color(AMBER), "uR=" + bold(RED), "un=" + color(DUSK), "gu=" + color(AMBER), "gR=" + bold(RED), "gn=" + color(DUSK),
                "da=" + color(DUSK), "hd=" + "4;" + color(ROSE), "lp=" + color(TEAL), "cc=" + color(RED),
                "xx=" + color(ASH),
                "ga=" + color(GREEN), "gm=" + color(AMBER), "gd=" + color(RED), "gv=" + color(VIOLET), "gt=" + color(LILAC),
                "im=" + color(PINK), "vi=" + color(VIOLET), "mu=" + color(VIOLET), "lo=" + color(VIOLET),
                "co=" + bold(AMBER), "sc=" + color(SAND), "do=" + color(BONE), "tm=" + color(ASH), "cm=" + color(ASH));
    }

    private static void add(List<String> rules, String[] endings, String code) {
        for (String ending : endings) rules.add("*." + ending + "=" + code);
    }

    private static String color(int rgb) {
        return "38;2;" + (rgb >> 16 & 0xff) + ";" + (rgb >> 8 & 0xff) + ";" + (rgb & 0xff);
    }

    private static String bold(int rgb) { return "1;" + color(rgb); }

    private static String italic(int rgb) { return "3;" + color(rgb); }

    // ---------------------------------------------------------------- terminal colours

    /** Switches the terminal to the theme's background, text, cursor and 16 colours. */
    public static void apply(PrintStream out) {
        StringBuilder codes = new StringBuilder();
        for (int i = 0; i < ANSI.length; i++) codes.append(osc("4;" + i + ";" + hex(ANSI[i])));
        codes.append(osc("10;" + hex(FOREGROUND))).append(osc("11;" + hex(BACKGROUND))).append(osc("12;" + hex(CURSOR)));
        out.print(codes);
        out.flush();
    }

    /** Gives the terminal its own colours back. */
    public static void restore(PrintStream out) {
        out.print(osc("104") + osc("110") + osc("111") + osc("112"));
        out.flush();
    }

    private static String osc(String body) {
        return "\033]" + body + "\007";
    }

    private static String hex(int rgb) {
        return String.format("#%06x", rgb);
    }
}

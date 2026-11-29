package shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Colours for file names, so you can tell directories, programs, links and file types apart at a glance.
 *
 * Uses the same rules as `ls --color`: the variable LS_COLORS, a list like
 *     di=01;34:ln=01;36:ex=01;32:*.zip=01;31:*.png=01;35
 * di = directory, ln = symbolic link, ex = executable, *.ext = files ending in .ext.
 * The numbers are ANSI codes: 01 = bold, 31 red, 32 green, 33 yellow, 34 blue, 35 magenta, 36 cyan.
 *
 * Changed from the usual ls colours: links are yellow instead of cyan, because cyan and blue (directories)
 * look almost the same in many themes. See {@link #OVERRIDES}.
 */
public final class FileColors {
    private static final String RESET = "\033[0m";

    /** Used when LS_COLORS isn't set and `dircolors` isn't installed — roughly what ls does by default. */
    private static final String DEFAULTS = String.join(":",
            "di=01;34", "ln=01;33", "ex=01;32", "or=01;31", "pi=33", "so=01;35",
            "*.zip=01;31", "*.tar=01;31", "*.gz=01;31", "*.xz=01;31", "*.zst=01;31", "*.7z=01;31", "*.jar=01;31",
            "*.png=01;35", "*.jpg=01;35", "*.jpeg=01;35", "*.gif=01;35", "*.svg=01;35", "*.webp=01;35",
            "*.mp3=00;36", "*.flac=00;36", "*.wav=00;36", "*.mp4=01;35", "*.mkv=01;35");

    /** Our changes on top of the system's list (`dircolors`): link = bold yellow. */
    static final String OVERRIDES = "ln=01;33";

    /** "di" → "01;34", "*.png" → "01;35", … */
    private final Map<String, String> codes = new HashMap<>();

    public FileColors(String lsColors) {
        String spec = lsColors == null || lsColors.isBlank() ? DEFAULTS : lsColors;
        for (String entry : spec.split(":")) {
            int eq = entry.indexOf('=');
            if (eq > 0) codes.put(entry.substring(0, eq), entry.substring(eq + 1));
        }
    }

    /** The name in the colour for this file's type (unchanged if there's no colour for it). */
    public String paint(String text, Path file) {
        String code = codeFor(file);
        return code == null ? text : "\033[" + code + "m" + text + RESET;
    }

    private String codeFor(Path file) {
        if (Files.isSymbolicLink(file)) {
            return Files.exists(file) ? codes.get("ln") : codes.getOrDefault("or", codes.get("ln")); // or = broken link
        }
        if (Files.isDirectory(file)) return codes.get("di");
        if (!Files.exists(file)) return null;
        if (Files.isRegularFile(file) && Files.isExecutable(file)) return codes.get("ex");

        // by extension: the longest matching one wins (".tar.gz" before ".gz")
        String name = file.getFileName().toString();
        String best = null;
        int bestLength = 0;
        for (Map.Entry<String, String> rule : codes.entrySet()) {
            String key = rule.getKey();
            if (key.startsWith("*") && key.length() > bestLength && name.endsWith(key.substring(1))) {
                best = rule.getValue();
                bestLength = key.length();
            }
        }
        return best != null ? best : codes.get("fi");
    }

    /** Replaces the entries named in OVERRIDES (e.g. "ln=01;36" → "ln=01;33"), keeps everything else. */
    static String withOverrides(String lsColors) {
        StringBuilder result = new StringBuilder();
        for (String entry : lsColors.split(":")) {
            String key = entry.contains("=") ? entry.substring(0, entry.indexOf('=') + 1) : entry;
            if (!OVERRIDES.contains(key)) result.append(entry).append(':');
        }
        return result.append(OVERRIDES).toString();
    }

    /**
     * The LS_COLORS value that `dircolors` would set (the system's full colour list), or null.
     * The shell puts it into the environment, so `ls`, `tree`, … and the shell use the same colours.
     */
    static String fromDircolors() {
        try {
            Process process = new ProcessBuilder("dircolors", "-b").redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor();
            // output: LS_COLORS='rs=0:di=01;34:…';\nexport LS_COLORS
            int start = output.indexOf("LS_COLORS='");
            if (start < 0) return null;
            start += "LS_COLORS='".length();
            int end = output.indexOf('\'', start);
            return end > start ? withOverrides(output.substring(start, end)) : null;
        } catch (IOException e) {
            return null; // dircolors not installed
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }
}

package shell;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Tab completion: what could the word in front of the cursor become?
 *   - first word of a command → builtins, aliases and programs in $PATH (`gi` → git, gio, …)
 *   - any other word         → files and directories (`cd sr` → `cd src/`)
 * Upper and lower case don't matter: `readme` finds README.md, `cd DOW` finds Downloads/.
 */
class Completer {
    /**
     * @param start      where the word begins in the line; candidates replace everything from there to the cursor
     * @param candidates what the word could become
     * @param files      the file behind each candidate (same order; null for command names) — for the colours
     */
    record Result(int start, List<String> candidates, List<Path> files) { }

    private final Shell shell;

    Completer(Shell shell) {
        this.shell = shell;
    }

    /** `beforeCursor` = the text of the line up to the cursor. */
    Result complete(String beforeCursor) {
        int start = wordStart(beforeCursor);
        String word = beforeCursor.substring(start).replace("\\ ", " ");
        boolean commandName = isCommandPosition(beforeCursor.substring(0, start)) && !word.contains("/");

        TreeMap<String, Path> found = commandName ? commands(word) : paths(word);
        List<String> candidates = new ArrayList<>();
        List<Path> files = new ArrayList<>();
        found.forEach((candidate, file) -> {
            candidates.add(candidate.replace(" ", "\\ "));
            files.add(file);
        });
        return new Result(start, candidates, files);
    }

    /** Sorted like a dictionary (a, B, c — not B, a, c); "Readme" and "readme" both stay, as different names. */
    private static final Comparator<String> ALPHABETICAL =
            String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    /** "README.md" starts with "read", "Downloads" with "dOW". */
    private static boolean startsWithIgnoreCase(String text, String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /** The word starts after the last space (but not after "\ ", an escaped space) or operator. */
    private static int wordStart(String text) {
        int i = text.length();
        while (i > 0) {
            char c = text.charAt(i - 1);
            boolean escaped = i >= 2 && text.charAt(i - 2) == '\\';
            if ((c == ' ' && !escaped) || "|;&<>".indexOf(c) >= 0) break;
            i--;
        }
        return i;
    }

    /** Nothing before the word, or it follows | ; && || & — then it's a command name. */
    private static boolean isCommandPosition(String before) {
        String trimmed = before.strip();
        return trimmed.isEmpty() || trimmed.endsWith("|") || trimmed.endsWith(";") || trimmed.endsWith("&");
    }

    /** Command names → null (builtins, aliases) or the program file (for its colour). */
    private TreeMap<String, Path> commands(String prefix) {
        TreeMap<String, Path> found = new TreeMap<>(ALPHABETICAL);
        shell.getBuiltins().all().keySet().stream().filter(n -> startsWithIgnoreCase(n, prefix)).forEach(n -> found.put(n, null));
        shell.getAliases().keySet().stream().filter(n -> startsWithIgnoreCase(n, prefix)).forEach(n -> found.put(n, null));

        String pathVar = shell.getVar("PATH");
        if (pathVar == null) return found;
        for (String dir : pathVar.split(File.pathSeparator)) {
            try (Stream<Path> files = Files.list(Path.of(dir))) {
                files.filter(f -> startsWithIgnoreCase(f.getFileName().toString(), prefix))
                        .filter(f -> Files.isRegularFile(f) && Files.isExecutable(f))
                        .forEach(f -> found.putIfAbsent(f.getFileName().toString(), f)); // first in $PATH wins
            } catch (IOException | RuntimeException ignored) { } // a $PATH entry that doesn't exist
        }
        return found;
    }

    /** Files in the directory part of the word: `src/sh` → everything in src/ starting with "sh". */
    private TreeMap<String, Path> paths(String word) {
        int slash = word.lastIndexOf('/');
        String dirPart = word.substring(0, slash + 1); // "src/" (kept as typed, also "~/")
        String namePart = word.substring(slash + 1);   // "sh"

        String dirToList = dirPart.startsWith("~/") || dirPart.equals("~")
                ? shell.getHome() + dirPart.substring(1)
                : dirPart;
        Path dir = dirPart.isEmpty() ? shell.getCurrentDir() : shell.resolve(dirToList);

        TreeMap<String, Path> found = new TreeMap<>(ALPHABETICAL);
        try (Stream<Path> entries = Files.list(dir)) {
            entries.forEach(entry -> {
                String name = entry.getFileName().toString();
                boolean hidden = name.startsWith(".") && !namePart.startsWith(".");
                if (startsWithIgnoreCase(name, namePart) && !hidden) {
                    found.put(dirPart + name + (Files.isDirectory(entry) ? "/" : ""), entry);
                }
            });
        } catch (IOException | RuntimeException ignored) { }
        return found;
    }
}

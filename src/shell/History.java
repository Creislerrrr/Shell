package shell;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The lines typed so far: ↑/↓ in the prompt and the `history` builtin use it.
 * Saved in ~/.myshell_history, so it survives a restart.
 */
public class History {
    private static final int MAX_LINES = 1000;
    /** A command can have several lines (a pasted commit message); in the file they're joined with this character. */
    private static final char LINE_BREAK = '\u001e';

    private final List<String> lines = new ArrayList<>();
    private final Path file;

    public History(Path file) {
        this.file = file;
        try {
            if (Files.isRegularFile(file)) {
                List<String> saved = Files.readAllLines(file, StandardCharsets.UTF_8);
                saved.subList(Math.max(0, saved.size() - MAX_LINES), saved.size())
                        .forEach(line -> lines.add(line.replace(LINE_BREAK, '\n')));
            }
        } catch (IOException e) {
            // no history then — not worth stopping the shell for
        }
    }

    /** Adds a line. Empty lines, lines starting with a space and repeats of the last line are skipped (like bash). */
    public void add(String line) {
        if (line.isBlank() || line.startsWith(" ")) return;
        if (!lines.isEmpty() && lines.getLast().equals(line)) return;

        lines.add(line);
        if (lines.size() > MAX_LINES) lines.removeFirst();
        try {
            Files.writeString(file, line.replace('\n', LINE_BREAK) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    public List<String> lines() {
        return Collections.unmodifiableList(lines);
    }

    public void clear() {
        lines.clear();
        try {
            Files.deleteIfExists(file);
        } catch (IOException ignored) { }
    }
}

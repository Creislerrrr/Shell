package shell;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

/**
 * Reads one line from the keyboard, with editing — the terminal is in raw mode (see {@link Terminal}),
 * so every key arrives here as bytes and the editor draws the line itself.
 *
 *   ←/→  Ctrl+←/→  Home/End  Ctrl+A/E   move the cursor (by character / word / to the ends)
 *   ↑/↓                                 previous / next line from the history
 *   Backspace  Delete  Ctrl+W  Ctrl+U  Ctrl+K   delete char / word before / everything before / everything after
 *   Tab                                 complete; if several fit: show them, then every Tab picks the next one
 *   Shift+Tab                           pick the previous one
 *   Ctrl+L  Ctrl+C  Ctrl+D              clear screen / drop the line / quit (on an empty line)
 *
 * Special keys come as "escape sequences": ↑ is the 3 bytes ESC [ A, Delete is ESC [ 3 ~, Shift+Tab is ESC [ Z.
 *
 * Limitation: lines longer than the terminal width wrap and then aren't redrawn correctly.
 */
class LineEditor {
    private static final String CLEAR_TO_END = "\033[K";
    private static final String HIGHLIGHT = "\033[7m"; // reverse video: swaps text and background colour
    private static final String RESET = "\033[0m";

    private final Shell shell;
    private final Completer completer;
    private final InputStream in = System.in;
    private final PrintStream out = System.out;

    /** The last line of the prompt — the only part that is redrawn (starship prompts can have several lines). */
    private String prompt;
    private StringBuilder buffer;
    private int cursor;

    /** The Tab menu: the candidates shown under the line, which one is picked, how many screen lines it uses. */
    private Menu menu;

    private record Menu(int start, List<String> candidates, List<Path> files, int lines) { }

    private int menuIndex; // -1 = none picked yet

    LineEditor(Shell shell) {
        this.shell = shell;
        this.completer = new Completer(shell);
    }

    /** Shows the prompt and returns the typed line, or null for Ctrl+D (end of input). */
    String readLine(String prompt) {
        Terminal.enableRaw();
        try {
            return edit(prompt);
        } catch (IOException e) {
            return null;
        } finally {
            Terminal.restore();
        }
    }

    private String edit(String fullPrompt) throws IOException {
        // print the upper lines of the prompt once; only the last line is redrawn on every key
        int lastNewline = fullPrompt.lastIndexOf('\n');
        out.print(fullPrompt.substring(0, lastNewline + 1));
        prompt = fullPrompt.substring(lastNewline + 1);

        buffer = new StringBuilder();
        cursor = 0;
        menu = null;

        List<String> history = shell.getHistory().lines();
        int historyIndex = history.size(); // == size: not in the history, editing a new line
        String draft = "";                  // the new line, kept while browsing the history

        redraw();
        while (true) {
            int key = in.read();
            if (key < 0) return null;
            String sequence = key == 27 ? readEscapeSequence() : null; // ESC: a special key follows

            boolean menuKey = key == 9 || "[Z".equals(sequence); // Tab / Shift+Tab
            if (!menuKey) menu = null; // any other key: the picked candidate stays, the menu is done

            switch (key) {
                case '\r', '\n' -> { // Enter
                    out.print("\n");
                    out.flush();
                    return buffer.toString();
                }
                case 4 -> { // Ctrl+D: quit on an empty line, otherwise delete like the Delete key
                    if (buffer.isEmpty()) return null;
                    deleteAt(cursor);
                }
                case 3 -> { // Ctrl+C: forget the line, new prompt
                    out.print("^C\n");
                    buffer.setLength(0);
                    cursor = 0;
                    historyIndex = history.size();
                }
                case 127, 8 -> deleteAt(cursor - 1); // Backspace
                case 1 -> cursor = 0;                 // Ctrl+A
                case 5 -> cursor = buffer.length();   // Ctrl+E
                case 2 -> cursor = Math.max(0, cursor - 1);               // Ctrl+B
                case 6 -> cursor = Math.min(buffer.length(), cursor + 1); // Ctrl+F
                case 11 -> buffer.setLength(cursor);  // Ctrl+K
                case 21 -> {                          // Ctrl+U
                    buffer.delete(0, cursor);
                    cursor = 0;
                }
                case 23 -> {                          // Ctrl+W
                    int start = wordLeft();
                    buffer.delete(start, cursor);
                    cursor = start;
                }
                case 12 -> out.print("\033[H\033[2J"); // Ctrl+L: clear the screen
                case 9 -> tab(+1);                     // Tab
                case 27 -> {
                    switch (sequence) {
                        case "[A", "OA" -> { // ↑
                            if (historyIndex > 0) {
                                if (historyIndex == history.size()) draft = buffer.toString();
                                historyIndex--;
                                setLine(history.get(historyIndex));
                            }
                        }
                        case "[B", "OB" -> { // ↓
                            if (historyIndex < history.size()) {
                                historyIndex++;
                                setLine(historyIndex == history.size() ? draft : history.get(historyIndex));
                            }
                        }
                        case "[C", "OC" -> cursor = Math.min(buffer.length(), cursor + 1); // →
                        case "[D", "OD" -> cursor = Math.max(0, cursor - 1);               // ←
                        case "[1;5C" -> cursor = wordRight();                               // Ctrl+→
                        case "[1;5D" -> cursor = wordLeft();                                // Ctrl+←
                        case "[H", "OH", "[1~", "[7~" -> cursor = 0;                        // Home
                        case "[F", "OF", "[4~", "[8~" -> cursor = buffer.length();          // End
                        case "[3~" -> deleteAt(cursor);                                     // Delete
                        case "[Z" -> tab(-1);                                               // Shift+Tab
                        default -> { } // a key we don't use
                    }
                }
                default -> {
                    if (key >= 32) insert(readCharacter(key)); // a normal character (control codes are < 32)
                }
            }
            redraw();
        }
    }

    // ---------------------------------------------------------------- editing

    private void insert(String text) {
        buffer.insert(cursor, text);
        cursor += text.length();
    }

    private void deleteAt(int index) {
        if (index < 0 || index >= buffer.length()) return;
        buffer.deleteCharAt(index);
        if (index < cursor) cursor--;
    }

    private void setLine(String line) {
        buffer.setLength(0);
        buffer.append(line);
        cursor = buffer.length();
    }

    /** Start of the word left of the cursor (skips spaces first). */
    private int wordLeft() {
        int i = cursor;
        while (i > 0 && buffer.charAt(i - 1) == ' ') i--;
        while (i > 0 && buffer.charAt(i - 1) != ' ') i--;
        return i;
    }

    private int wordRight() {
        int i = cursor;
        while (i < buffer.length() && buffer.charAt(i) == ' ') i++;
        while (i < buffer.length() && buffer.charAt(i) != ' ') i++;
        return i;
    }

    // ---------------------------------------------------------------- Tab completion

    /**
     * Tab (direction +1) or Shift+Tab (-1).
     *   menu open  → pick the next/previous candidate and put it into the line
     *   one match  → complete it
     *   several    → complete what they have in common and show them all (the menu)
     */
    private void tab(int direction) {
        if (menu != null) {
            int count = menu.candidates().size();
            menuIndex = menuIndex < 0
                    ? (direction > 0 ? 0 : count - 1)
                    : Math.floorMod(menuIndex + direction, count);
            String picked = menu.candidates().get(menuIndex);
            buffer.replace(menu.start(), cursor, picked);
            cursor = menu.start() + picked.length();
            redrawMenu();
            return;
        }
        if (direction < 0) return; // Shift+Tab without a menu: nothing to go back to

        Completer.Result result = completer.complete(buffer.substring(0, cursor));
        List<String> candidates = result.candidates();
        if (candidates.isEmpty()) {
            out.print("\007"); // bell: nothing fits
            return;
        }

        String replacement;
        if (candidates.size() == 1) {
            replacement = candidates.getFirst();
            if (!replacement.endsWith("/")) replacement += " "; // done with this word
        } else {
            replacement = commonPrefix(candidates);
            menuIndex = -1;
            menu = new Menu(result.start(), candidates, result.files(), 0);
            showMenu();
        }
        buffer.replace(result.start(), cursor, replacement);
        cursor = result.start() + replacement.length();
    }

    /** Prints the menu under the current line; the prompt is drawn again below it. */
    private void showMenu() {
        List<String> lines = menuLines();
        out.print("\n");
        for (String line : lines) out.print(line + CLEAR_TO_END + "\n");
        // the menu can only be updated in place if it fits on the screen
        int lineCount = lines.size() < Terminal.height() - 1 ? lines.size() : 0;
        menu = new Menu(menu.start(), menu.candidates(), menu.files(), lineCount);
    }

    /** Draws the menu again with the new pick highlighted: cursor up to its first line, print, back down. */
    private void redrawMenu() {
        if (menu.lines() == 0) return; // too tall to redraw — the picked word still changes in the line
        StringBuilder screen = new StringBuilder("\r\033[").append(menu.lines()).append('A');
        for (String line : menuLines()) screen.append(line).append(CLEAR_TO_END).append('\n');
        out.print(screen); // now back on the prompt line; redraw() draws it
    }

    /** The candidates in columns, coloured by type like `ls`, the picked one highlighted. */
    private List<String> menuLines() {
        List<String> names = menu.candidates().stream().map(LineEditor::lastSegment).toList();
        int columnWidth = names.stream().mapToInt(String::length).max().orElse(0) + 2;
        int columns = Math.max(1, Terminal.width() / columnWidth);
        FileColors colors = shell.getFileColors();

        List<String> lines = new java.util.ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            Path file = menu.files().get(i);
            String shown = file == null ? name : colors.paint(name, file);
            if (i == menuIndex) shown = HIGHLIGHT + shown + RESET;
            // pad by hand: the colour codes are invisible but would count in String.format's width
            line.append(shown).append(" ".repeat(columnWidth - name.length()));
            if ((i + 1) % columns == 0 || i == names.size() - 1) {
                lines.add(line.toString());
                line.setLength(0);
            }
        }
        return lines;
    }

    /** "src/shell/" → "shell/", "Main.java" → "Main.java" */
    private static String lastSegment(String path) {
        int slash = path.lastIndexOf('/', path.length() - 2);
        return path.substring(slash + 1);
    }

    private static String commonPrefix(List<String> words) {
        String prefix = words.getFirst();
        for (String word : words) {
            int i = 0;
            while (i < prefix.length() && i < word.length() && prefix.charAt(i) == word.charAt(i)) i++;
            prefix = prefix.substring(0, i);
        }
        return prefix;
    }

    // ---------------------------------------------------------------- terminal input/output

    /** Draws the line again: back to column 0, prompt + text, clear the rest, move the cursor back. */
    private void redraw() {
        StringBuilder screen = new StringBuilder("\r").append(prompt).append(buffer).append(CLEAR_TO_END);
        int back = buffer.length() - cursor;
        if (back > 0) screen.append("\033[").append(back).append('D');
        out.print(screen);
        out.flush();
    }

    /**
     * After ESC: reads the rest of the sequence. "[" or "O", then parameter characters, then one final
     * character between '@' and '~'. Returns e.g. "[A" for ↑.
     * (A single ESC press waits for the next key — good enough here.)
     */
    private String readEscapeSequence() throws IOException {
        int first = in.read();
        if (first != '[' && first != 'O') return ""; // Alt+key: ignored
        StringBuilder sequence = new StringBuilder().append((char) first);
        int c;
        do {
            c = in.read();
            if (c < 0) break;
            sequence.append((char) c);
        } while (c < '@' || c > '~');
        return sequence.toString();
    }

    /**
     * One character, which can be several bytes: "ä" arrives as 0xC3 0xA4 (UTF-8).
     * The first byte says how many follow: 110xxxxx → 1, 1110xxxx → 2, 11110xxx → 3.
     */
    private String readCharacter(int firstByte) throws IOException {
        int extra = firstByte >= 0xF0 ? 3 : firstByte >= 0xE0 ? 2 : firstByte >= 0xC0 ? 1 : 0;
        byte[] bytes = new byte[1 + extra];
        bytes[0] = (byte) firstByte;
        for (int i = 1; i <= extra; i++) bytes[i] = (byte) in.read();
        return new String(bytes, StandardCharsets.UTF_8);
    }
}

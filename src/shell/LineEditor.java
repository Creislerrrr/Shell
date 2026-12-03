package shell;

import shell.look.Style;
import shell.parse.Parser;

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
 *   Tab                                 complete; if several fit: list them under the line, pick the first,
 *                                       and every further Tab picks the next one (Shift+Tab: the previous one)
 *   Enter (while the list is open)      keep the picked name and close the list (Tab again goes on from there)
 *   Ctrl+L  Ctrl+C  Ctrl+D              clear screen / drop the line / quit (on an empty line)
 *
 * Special keys come as "escape sequences": ↑ is the 3 bytes ESC [ A, Delete is ESC [ 3 ~, Shift+Tab is ESC [ Z.
 *
 * Long lines wrap onto several screen rows; the editor remembers on which row the cursor is, so it can go
 * back to the prompt's first row before drawing again (see redraw).
 * Limitation: characters twice as wide as normal (emoji, Chinese, …) are counted as one column.
 */
class LineEditor {
    private static final String CLEAR_TO_END = "\033[K";
    private static final String HIGHLIGHT = "\033[7m"; // reverse video: swaps text and background colour
    private static final String RESET = "\033[0m";
    private static final String DIM = "\033[2m";

    private final Shell shell;
    private final Completer completer;
    private final InputStream in = System.in;
    private final PrintStream out = System.out;

    /** The last line of the prompt — the only part that is redrawn (starship prompts can have several lines). */
    private String prompt;
    private StringBuilder buffer;
    private int cursor;

    /** The Tab menu, shown under the line while it's open: where the word starts, what it can become. */
    private Menu menu;

    private record Menu(int start, List<String> candidates, List<Path> files) { }

    private int menuIndex; // the picked candidate
    /** On which screen row below the prompt's first row the cursor was left by the last redraw (long lines wrap). */
    private int cursorRow;

    /** At most this many lines of candidates at once; longer lists scroll along with the pick. */
    private static final int MAX_MENU_LINES = 10;

    LineEditor(Shell shell) {
        this.shell = shell;
        this.completer = new Completer(shell);
    }

    /** Shows the prompt and returns the typed line, or null for Ctrl+D (end of input). */
    String readLine(String prompt) {
        Terminal.enableRaw();
        // "bracketed paste": the terminal wraps pasted text in ESC [200~ … ESC [201~, so a paste is only inserted —
        // its line breaks and tabs don't act like Enter and Tab
        out.print("\033[?2004h");
        try {
            return edit(prompt);
        } catch (IOException e) {
            return null;
        } finally {
            out.print("\033[?2004l");
            out.flush();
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
        cursorRow = 0;

        List<String> history = shell.getHistory().lines();
        int historyIndex = history.size(); // == size: not in the history, editing a new line
        String draft = "";                  // the new line, kept while browsing the history

        redraw();
        while (true) {
            int key = in.read();
            if (key < 0) return null;
            String sequence = key == 27 ? readEscapeSequence() : null; // ESC: a special key follows

            boolean menuKey = key == 9 || "[Z".equals(sequence); // Tab / Shift+Tab
            if (!menuKey && menu != null) {
                // any other key: the picked candidate stays in the line, the menu closes
                menu = null;
                if (key == '\r' || key == '\n') { // Enter only accepts the pick, it doesn't run the line yet
                    redraw();
                    continue;
                }
            }

            switch (key) {
                case '\r', '\n' -> { // Enter
                    if (Parser.incomplete(buffer.toString())) { // open quote, \ or | at the end: a new line
                        cursor = buffer.length();
                        insert("\n");
                        break;
                    }
                    cursor = buffer.length(); // so the output starts below the whole line, also when it wrapped
                    redraw(); // without a menu: clears what's left of one under the line
                    out.print("\n");
                    out.flush();
                    return buffer.toString();
                }
                case 4 -> { // Ctrl+D: quit on an empty line, otherwise delete like the Delete key
                    if (buffer.isEmpty()) {
                        cursor = 0;
                        redraw();
                        return null;
                    }
                    deleteAt(cursor);
                }
                case 3 -> { // Ctrl+C: forget the line, new prompt
                    cursor = buffer.length();
                    redraw();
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
                case 12 -> { // Ctrl+L: clear the screen
                    out.print("\033[H\033[2J");
                    cursorRow = 0;
                }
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
                        case "[200~" -> insert(readPaste());                                // pasted text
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
     *   several    → open the menu under the line and put the first (Shift+Tab: the last) into the line
     */
    private void tab(int direction) {
        if (menu == null) {
            Completer.Result result = completer.complete(buffer.substring(0, cursor));
            List<String> candidates = result.candidates();
            if (candidates.isEmpty()) {
                out.print("\007"); // bell: nothing fits
                return;
            }
            if (candidates.size() == 1) {
                String replacement = candidates.getFirst();
                if (!replacement.endsWith("/")) replacement += " "; // done with this word
                buffer.replace(result.start(), cursor, replacement);
                cursor = result.start() + replacement.length();
                return;
            }
            menu = new Menu(result.start(), candidates, result.files());
            menuIndex = direction > 0 ? 0 : candidates.size() - 1;
        } else {
            menuIndex = Math.floorMod(menuIndex + direction, menu.candidates().size());
        }
        String picked = menu.candidates().get(menuIndex);
        buffer.replace(menu.start(), cursor, picked);
        cursor = menu.start() + picked.length();
    }

    /**
     * The menu's screen lines: the candidates in columns, coloured by type like `ls`, the picked one highlighted.
     * A long list shows only the MAX_MENU_LINES around the pick, plus a line saying where you are.
     */
    private List<String> menuLines() {
        List<String> names = menu.candidates().stream().map(LineEditor::lastSegment).toList();
        int columnWidth = names.stream().mapToInt(String::length).max().orElse(0) + 2;
        int columns = Math.max(1, Terminal.width() / columnWidth);
        int rows = (names.size() + columns - 1) / columns;
        int visible = Math.max(1, Math.min(MAX_MENU_LINES, Terminal.height() - 4));
        int pickedRow = menuIndex / columns;
        int firstRow = rows <= visible ? 0 : pickedRow / visible * visible; // page by page
        FileColors colors = shell.getFileColors();

        List<String> lines = new java.util.ArrayList<>();
        for (int row = firstRow; row < Math.min(rows, firstRow + visible); row++) {
            StringBuilder line = new StringBuilder();
            for (int i = row * columns; i < Math.min(names.size(), (row + 1) * columns); i++) {
                String name = names.get(i);
                Path file = menu.files().get(i);
                String shown = file == null ? name : colors.paint(name, file);
                if (i == menuIndex) shown = HIGHLIGHT + shown + RESET;
                // pad by hand: the colour codes are invisible but would count in String.format's width
                line.append(shown).append(" ".repeat(columnWidth - name.length()));
            }
            lines.add(line.toString());
        }
        if (rows > visible) {
            lines.add(DIM + "  " + (menuIndex + 1) + "/" + names.size() + " · Tab/Shift+Tab to scroll" + RESET);
        }
        return lines;
    }

    /** "src/shell/" → "shell/", "Main.java" → "Main.java" */
    private static String lastSegment(String path) {
        int slash = path.lastIndexOf('/', path.length() - 2);
        return path.substring(slash + 1);
    }

    // ---------------------------------------------------------------- terminal input/output

    /** In front of the second, third, … line of a command with line breaks. */
    private static final String CONTINUATION = "\033[38;2;90;64;68m┆\033[0m ";
    private static final int CONTINUATION_WIDTH = 2;

    /**
     * Draws the line again. The text can take several screen rows: long lines wrap, and a command can contain
     * line breaks (an open quote, a paste). So:
     *   1. up to the row the prompt starts on (the cursor is `cursorRow` rows below it), column 0
     *   2. prompt + text, character by character, counting rows and columns; a line break continues on a new
     *      row after a ┆
     *   3. clear everything below (old rows, an old menu), then the open menu's lines, if any
     *   4. the cursor back to where its character was drawn
     */
    private void redraw() {
        int width = Math.max(1, Terminal.width());
        StringBuilder screen = new StringBuilder();
        if (cursorRow > 0) screen.append("\033[").append(cursorRow).append('A');
        screen.append('\r').append(prompt);

        int row = 0, column = Style.width(prompt) % width;
        int targetRow = 0, targetColumn = column;
        for (int i = 0; i < buffer.length(); ) {
            if (i == cursor) {
                targetRow = row;
                targetColumn = column;
            }
            int c = buffer.codePointAt(i);
            i += Character.charCount(c);
            if (c == '\n') {
                screen.append(CLEAR_TO_END).append("\r\n").append(CONTINUATION);
                row++;
                column = CONTINUATION_WIDTH;
                continue;
            }
            screen.appendCodePoint(c == '\t' ? ' ' : c);
            if (++column == width) {
                // the row is full: the terminal would wait at its edge; a space + \r moves on to the next row now
                screen.append(" \r");
                row++;
                column = 0;
            }
        }
        if (cursor >= buffer.length()) {
            targetRow = row;
            targetColumn = column;
        }
        screen.append("\033[J");

        List<String> lines = menu != null ? menuLines() : List.of();
        for (String line : lines) screen.append("\r\n").append(line).append(CLEAR_TO_END);
        row += lines.size();

        if (row > targetRow) screen.append("\033[").append(row - targetRow).append('A');
        screen.append('\r');
        if (targetColumn > 0) screen.append("\033[").append(targetColumn).append('C');
        cursorRow = targetRow;

        out.print(screen);
        out.flush();
    }

    /** The pasted text, up to the end marker ESC [201~. Windows line ends (\r\n) and lone \r become \n. */
    private String readPaste() throws IOException {
        byte[] end = "\033[201~".getBytes(StandardCharsets.US_ASCII);
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        int matched = 0;
        while (matched < end.length) {
            int b = in.read();
            if (b < 0) break;
            if (b == end[matched]) {
                matched++;
                continue;
            }
            bytes.write(end, 0, matched); // looked like the end marker but wasn't
            matched = b == end[0] ? 1 : 0;
            if (matched == 0) bytes.write(b);
        }
        return bytes.toString(StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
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

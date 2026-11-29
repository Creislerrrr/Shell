package shell;

import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.lang.ProcessBuilder.Redirect;
import java.nio.charset.StandardCharsets;

/**
 * Talks to the terminal itself (not to the programs running in it).
 *
 * Normally the terminal is in "cooked" mode: it collects a whole line, handles Backspace itself and only
 * then gives the line to the program. For arrow keys and Tab the shell needs every key immediately, so
 * while the prompt is shown it switches to "raw" mode (with the `stty` program) and back before running
 * a command — programs like vim or less expect the normal mode.
 */
public final class Terminal {
    private Terminal() { }

    private static final boolean INTERACTIVE;

    static {
        Console console = System.console();
        INTERACTIVE = console != null && console.isTerminal();
    }

    /** The settings to go back to, as printed by `stty -g`. */
    private static String savedSettings;

    /** true if a person is typing (stdin is a terminal), false for `echo ls | myshell` or a script. */
    public static boolean isInteractive() {
        return INTERACTIVE;
    }

    /** Every key arrives immediately, nothing is echoed, Ctrl+C is just the byte 3 instead of a signal. */
    static void enableRaw() {
        if (savedSettings == null) savedSettings = stty("-g").trim();
        stty("-icanon", "-echo", "-isig", "-ixon", "-iexten", "min", "1", "time", "0");
    }

    /** Back to normal (cooked) mode. */
    static void restore() {
        if (savedSettings != null) stty(savedSettings);
    }

    /** Width of the terminal in characters (80 if unknown). */
    public static int width() {
        return size(1, 80);
    }

    /** Height of the terminal in lines (24 if unknown). */
    public static int height() {
        return size(0, 24);
    }

    /** `stty size` prints "rows columns"; 0 means the terminal didn't say. */
    private static int size(int index, int fallback) {
        String[] size = stty("size").trim().split("\\s+");
        try {
            int value = Integer.parseInt(size[index]);
            return value > 0 ? value : fallback;
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /**
     * Makes the shell itself ignore Ctrl+C. The running program still gets the signal and stops, the shell
     * survives (without this, Java would quit). `onCtrlC` runs on every Ctrl+C (used by `fg`).
     */
    @SuppressWarnings("restriction")
    static void handleCtrlC(Runnable onCtrlC) {
        sun.misc.Signal.handle(new sun.misc.Signal("INT"), signal -> onCtrlC.run());
    }

    /** Runs `stty args…` on the terminal and returns what it printed. */
    private static String stty(String... args) {
        String[] command = new String[args.length + 1];
        command[0] = "stty";
        System.arraycopy(args, 0, command, 1, args.length);
        try {
            Process process = new ProcessBuilder(command)
                    .redirectInput(Redirect.from(new File("/dev/tty"))) // stty works on its stdin
                    .redirectError(Redirect.DISCARD)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor();
            return output;
        } catch (IOException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }
}

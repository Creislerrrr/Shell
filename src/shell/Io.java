package shell;

import java.io.InputStream;
import java.io.PrintStream;

/**
 * Where a builtin reads from and writes to. Usually the terminal, but with `echo hi > f.txt` the output
 * is a file and with `history | grep git` it's a pipe — so builtins must use these, never System.out directly.
 */
public record Io(InputStream in, PrintStream out, PrintStream err) {

    public static Io terminal() {
        return new Io(System.in, System.out, System.err);
    }
}

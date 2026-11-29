package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/**
 * A command that the shell runs itself instead of starting a program.
 * Some commands MUST be builtins: `cd`, `exit`, `export` change the shell's own state, a child process couldn't do that.
 */
public interface Builtin {
    /**
     * Runs the command. `args` are the words after the command name.
     * Print with io.out() / io.err(), never System.out — the output may go into a file or a pipe.
     * Returns the exit code (0 = success).
     */
    int run(Shell shell, List<String> args, Io io);

    /** One line for `help`. */
    String description();
}

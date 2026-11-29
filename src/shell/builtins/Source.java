package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** source file: runs the lines of a file in THIS shell (so `cd`, `export`, `alias` in it stay in effect). */
public class Source implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.isEmpty()) {
            io.err().println("source: filename argument required");
            return 2;
        }
        return shell.runScript(shell.resolve(args.get(0)));
    }

    @Override
    public String description() { return "source file       run a file's lines in this shell"; }
}

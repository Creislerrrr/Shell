package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** alias [name=value…]: short names for commands, e.g. `alias ll='ls -la'` (without arguments: list them). */
public class Alias implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.isEmpty()) {
            shell.getAliases().forEach((name, value) -> io.out().println("alias " + name + "='" + value + "'"));
            return 0;
        }
        int exitCode = 0;
        for (String arg : args) {
            int eq = arg.indexOf('=');
            if (eq > 0) {
                shell.getAliases().put(arg.substring(0, eq), arg.substring(eq + 1));
            } else if (shell.getAliases().containsKey(arg)) {
                io.out().println("alias " + arg + "='" + shell.getAliases().get(arg) + "'");
            } else {
                io.err().println("alias: " + arg + ": not found");
                exitCode = 1;
            }
        }
        return exitCode;
        // limitation: the value is split into words only, so an alias can't contain | or &&
    }

    @Override
    public String description() { return "alias [n=value]   define or list aliases"; }
}

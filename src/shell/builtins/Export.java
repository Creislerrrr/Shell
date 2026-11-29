package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;
import java.util.regex.Pattern;

/** export [NAME=value…]: sets environment variables (without arguments: lists them). */
public class Export implements Builtin {
    static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.isEmpty()) {
            shell.getEnv().forEach((name, value) -> io.out().println("export " + name + "='" + value + "'"));
            return 0;
        }
        int exitCode = 0;
        for (String arg : args) {
            int eq = arg.indexOf('=');
            String name = eq < 0 ? arg : arg.substring(0, eq);
            if (!NAME.matcher(name).matches()) {
                io.err().println("export: '" + arg + "': not a valid name");
                exitCode = 1;
            } else if (eq >= 0) {
                shell.setVar(name, arg.substring(eq + 1));
            }
            // `export NAME` without value: every variable is exported here anyway, nothing to do
        }
        return exitCode;
    }

    @Override
    public String description() { return "export [N=v…]     set environment variables (no args: list)"; }
}

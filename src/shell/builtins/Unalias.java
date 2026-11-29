package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** unalias name… | -a: removes aliases (-a: all of them). */
public class Unalias implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.contains("-a")) {
            shell.getAliases().clear();
            return 0;
        }
        int exitCode = 0;
        for (String name : args) {
            if (shell.getAliases().remove(name) == null) {
                io.err().println("unalias: " + name + ": not found");
                exitCode = 1;
            }
        }
        return exitCode;
    }

    @Override
    public String description() { return "unalias name|-a   remove aliases"; }
}

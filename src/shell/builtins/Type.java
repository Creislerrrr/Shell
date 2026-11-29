package shell.builtins;

import shell.ExternalCommand;
import shell.Io;
import shell.Shell;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/** type name…: says whether a name is an alias, a builtin or which program in $PATH it runs. */
public class Type implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        int exitCode = 0;
        for (String name : args) {
            String alias = shell.getAliases().get(name);
            if (alias != null) {
                io.out().println(name + " is aliased to '" + alias + "'");
                continue;
            }
            if (shell.getBuiltins().get(name) != null) {
                io.out().println(name + " is a shell builtin");
                continue;
            }
            Optional<Path> program = ExternalCommand.findInPath(shell, name);
            if (program.isPresent()) {
                io.out().println(name + " is " + program.get());
            } else {
                io.err().println(name + ": not found");
                exitCode = 1;
            }
        }
        return exitCode;
    }

    @Override
    public String description() { return "type name…        show what a command name runs"; }
}

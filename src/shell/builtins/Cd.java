package shell.builtins;

import shell.Io;
import shell.Shell;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** cd [dir | -]: changes the current directory (without argument: home, `-`: the previous one). */
public class Cd implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.size() > 1) {
            io.err().println("cd: too many arguments");
            return 1;
        }
        String target = args.isEmpty() ? shell.getHome() : args.get(0); // "~/x" was already expanded by the parser

        if (target.equals("-")) {
            target = shell.getVar("OLDPWD");
            if (target == null) {
                io.err().println("cd: no previous directory");
                return 1;
            }
            io.out().println(shell.shortDir(Path.of(target))); // bash also prints where `cd -` went
        }

        // relative paths start from the shell's current directory; normalize() removes "." and ".."
        Path dir = shell.resolve(target);
        if (!Files.isDirectory(dir)) {
            io.err().println("cd: " + target + ": No such file or directory");
            return 1;
        }
        shell.setCurrentDir(dir);
        return 0;
    }

    @Override
    public String description() { return "cd [dir|-]        change directory (- = previous one)"; }
}

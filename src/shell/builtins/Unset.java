package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** unset NAME…: removes variables. */
public class Unset implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        args.forEach(shell::unsetVar);
        return 0;
    }

    @Override
    public String description() { return "unset NAME…       remove variables"; }
}

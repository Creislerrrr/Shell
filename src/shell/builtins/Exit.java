package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** exit [code]: leaves the shell with this exit code (default: the one of the last command). */
public class Exit implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        int code = shell.getLastExitCode();
        if (!args.isEmpty()) {
            try {
                code = Integer.parseInt(args.get(0)) & 0xFF; // exit codes are 0–255, like in bash
            } catch (NumberFormatException e) {
                io.err().println("exit: " + args.get(0) + ": numeric argument required");
                code = 2;
            }
        }
        shell.stop(code); // Main passes it to System.exit
        return code;
    }

    @Override
    public String description() { return "exit [code]       leave the shell"; }
}

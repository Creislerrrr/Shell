package shell;

import java.nio.file.Path;

/**
 * Entry point.
 *
 *   myshell                 interactive shell
 *   myshell -c "ls | wc"    run one line and quit
 *   myshell script.sh       run every line of a file
 *
 * Run it with ./run.sh (compiles everything into out/ and starts the shell),
 * or install it as an app with ./install.sh.
 */
public class Main {
    public static void main(String[] args) {
        Shell shell = new Shell();
        int code;
        if (args.length >= 2 && args[0].equals("-c")) {
            code = shell.runCommand(args[1]);
        } else if (args.length >= 1) {
            code = shell.runScript(Path.of(args[0]));
        } else {
            code = shell.runInteractive();
        }
        System.exit(code); // the exit code of the shell, e.g. `exit 3` → 3
    }
}

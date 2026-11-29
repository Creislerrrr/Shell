package shell.builtins;

import shell.Io;
import shell.Shell;
import shell.Terminal;
import shell.look.Greeting;

import java.util.List;

/** fetch: shows the startup screen again — skull and system facts, like `fastfetch`. */
public class Fetch implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        // animate only on the real terminal, not into a file or pipe (`fetch > info.txt`)
        boolean animate = io.out() == System.out && Terminal.isInteractive() && !args.contains("--static");
        Greeting.show(io.out(), shell.getEnv(),
                Terminal.isInteractive() ? Terminal.width() : 100, Terminal.isInteractive() ? Terminal.height() : 40, animate);
        return 0;
    }

    @Override
    public String description() { return "fetch [--static]  skull + system info (like fastfetch)"; }
}

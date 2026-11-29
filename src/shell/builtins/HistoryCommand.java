package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** history [n | -c]: shows the typed lines (n: only the last n; -c: delete the history). */
public class HistoryCommand implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        List<String> lines = shell.getHistory().lines();
        int from = 0;
        if (!args.isEmpty()) {
            if (args.get(0).equals("-c")) {
                shell.getHistory().clear();
                return 0;
            }
            try {
                from = Math.max(0, lines.size() - Integer.parseInt(args.get(0)));
            } catch (NumberFormatException e) {
                io.err().println("history: " + args.get(0) + ": numeric argument required");
                return 2;
            }
        }
        for (int i = from; i < lines.size(); i++) io.out().printf("%5d  %s%n", i + 1, lines.get(i));
        return 0;
    }

    @Override
    public String description() { return "history [n|-c]    show (last n) typed lines, -c: clear"; }
}

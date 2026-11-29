package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** echo [-n] words…: prints the words separated by one space. */
public class Echo implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        boolean newline = true;
        int first = 0;
        while (first < args.size() && args.get(first).equals("-n")) { // -n: no newline at the end
            newline = false;
            first++;
        }
        String text = String.join(" ", args.subList(first, args.size()));
        if (newline) io.out().println(text);
        else io.out().print(text);
        return 0;
    }

    @Override
    public String description() { return "echo [-n] words…  print the words (-n: no newline)"; }
}

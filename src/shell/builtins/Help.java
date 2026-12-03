package shell.builtins;

import shell.Io;
import shell.Shell;

import java.util.List;

/** help: lists the builtin commands and what the shell understands. */
public class Help implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        io.out().println("Builtin commands:");
        shell.getBuiltins().all().values().forEach(builtin -> io.out().println("  " + builtin.description()));
        io.out().println("""
                Everything else is looked up in $PATH (ls, git, …).

                Syntax:
                  'single' "double $X" a\\ b    quotes and escapes
                  $NAME ${NAME} $? $$ ~        variables, last exit code, process id, home
                  a | b                        pipe a's output into b
                  > f   >> f   < f             output to / append to / input from a file
                  2> f   2>&1                  error messages to a file / to the normal output
                  a && b   a || b   a ; b      b only if a worked / only if a failed / always
                  cmd &                        run in the background (see jobs, fg, kill)
                  X=1 cmd                      set X only for cmd;  X=1 alone sets it in the shell
                  # comment

                Keys: ↑/↓ history, Tab completion (several: Tab again = next, Shift+Tab = previous),
                      Ctrl+A/E start/end, Ctrl+W/U delete word/line,
                      Ctrl+L clear, Ctrl+C cancel, Ctrl+D quit.
                Names that don't exist are fixed on Enter: cd pro → cd Propra-Gruppe-04
                  (rm, mv, git, … show the fixed line first and wait for Enter).
                Colours: ls (eza), ll, lsa, lt, grep and the Tab list colour files by type (theme "Crypt", MYSHELL_THEME).
                Startup file: ~/.myshellrc (aliases, and the look:
                  export MYSHELL_PROMPT=modern|starship|simple   export MYSHELL_GREETING=animated|static|off
                  export MYSHELL_LOGO=picture.png|orange|none    export MYSHELL_THEME=crypt|terminal)""");
        return 0;
    }

    @Override
    public String description() { return "help              this text"; }
}

package shell.builtins;

import shell.Io;
import shell.Jobs;
import shell.Shell;

import java.util.List;
import java.util.Optional;

/** kill %n | pid…: stops a background job or a process (with SIGTERM). */
public class Kill implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        if (args.isEmpty()) {
            io.err().println("kill: usage: kill %job | pid …");
            return 2;
        }
        int exitCode = 0;
        for (String arg : args) {
            if (arg.startsWith("%")) {
                Jobs.Job job = JobsArgs.find(shell, arg, io);
                if (job == null) exitCode = 1;
                else job.running().destroy();
                continue;
            }
            try {
                Optional<ProcessHandle> process = ProcessHandle.of(Long.parseLong(arg));
                if (process.isPresent() && process.get().destroy()) continue;
                io.err().println("kill: (" + arg + "): no such process");
            } catch (NumberFormatException e) {
                io.err().println("kill: " + arg + ": not a job (%n) or process id");
            }
            exitCode = 1;
        }
        return exitCode;
    }

    @Override
    public String description() { return "kill %n|pid…      stop a background job or process"; }
}

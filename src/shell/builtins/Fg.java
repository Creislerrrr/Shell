package shell.builtins;

import shell.Io;
import shell.Jobs;
import shell.Shell;

import java.util.List;

/**
 * fg [%n]: waits for a background job (default: the newest). Ctrl+C stops it.
 * Simplification: the job doesn't get the terminal's keyboard input, like in bash it would.
 */
public class Fg implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        Jobs.Job job = args.isEmpty() ? shell.getJobs().latest() : JobsArgs.find(shell, args.get(0), io);
        if (job == null) {
            if (args.isEmpty()) io.err().println("fg: no current job");
            return 1;
        }
        io.out().println(job.text());
        shell.setForeground(job.running()); // so Ctrl+C reaches it (it runs in its own session, see Executor)
        try {
            return job.running().waitFor();
        } finally {
            shell.setForeground(null);
            shell.getJobs().remove(job.id());
        }
    }

    @Override
    public String description() { return "fg [%n]           wait for a background job (Ctrl+C stops it)"; }
}

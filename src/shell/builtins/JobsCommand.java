package shell.builtins;

import shell.Io;
import shell.Jobs;
import shell.Shell;

import java.util.List;

/** jobs: lists the background jobs (started with &). */
public class JobsCommand implements Builtin {
    @Override
    public int run(Shell shell, List<String> args, Io io) {
        for (Jobs.Job job : shell.getJobs().all()) {
            String state = job.running().isDone() ? "Done   " : "Running";
            io.out().println("[" + job.id() + "]  " + state + "   " + job.text());
        }
        return 0;
    }

    @Override
    public String description() { return "jobs              list background jobs"; }
}

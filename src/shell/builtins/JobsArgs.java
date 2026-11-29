package shell.builtins;

import shell.Io;
import shell.Jobs;
import shell.Shell;

/** Shared by fg and kill: turns "%2" (or "2") into the job, prints an error if there is none. */
final class JobsArgs {
    private JobsArgs() { }

    static Jobs.Job find(Shell shell, String arg, Io io) {
        try {
            Jobs.Job job = shell.getJobs().get(Integer.parseInt(arg.startsWith("%") ? arg.substring(1) : arg));
            if (job == null) io.err().println(arg + ": no such job");
            return job;
        } catch (NumberFormatException e) {
            io.err().println(arg + ": not a job number");
            return null;
        }
    }
}

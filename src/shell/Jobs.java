package shell;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;

/** Pipelines started with `&` that are still known to the shell. Numbered 1, 2, 3, … like in bash (`%1`). */
public class Jobs {
    public record Job(int id, String text, Running running) { }

    private final TreeMap<Integer, Job> jobs = new TreeMap<>();

    public Job add(String text, Running running) {
        int id = jobs.isEmpty() ? 1 : jobs.lastKey() + 1;
        Job job = new Job(id, text, running);
        jobs.put(id, job);
        return job;
    }

    /** The job with this number, or null. */
    public Job get(int id) { return jobs.get(id); }

    /** The newest job, or null. `fg` without argument uses it. */
    public Job latest() { return jobs.isEmpty() ? null : jobs.lastEntry().getValue(); }

    public void remove(int id) { jobs.remove(id); }

    public Collection<Job> all() { return jobs.values(); }

    /** Removes and returns the jobs that have finished since the last call (the shell reports them before the prompt). */
    public List<Job> takeFinished() {
        List<Job> finished = new ArrayList<>();
        for (Job job : List.copyOf(jobs.values())) {
            if (job.running().isDone()) {
                finished.add(job);
                jobs.remove(job.id());
            }
        }
        return finished;
    }
}

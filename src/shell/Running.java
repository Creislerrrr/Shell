package shell;

import java.util.List;

/**
 * A started pipeline: its processes and the copy threads between them.
 *
 * @param processes      the started programs (builtins are already finished when this exists)
 * @param pumps          threads that copy data from one stage to the next
 * @param lastProcess    the process of the LAST stage, or null if the last stage was a builtin
 * @param lastStageCode  exit code of the last stage if it was a builtin (or "command not found")
 */
public record Running(List<Process> processes, List<Thread> pumps, Process lastProcess, int lastStageCode) {

    /** Waits until everything is finished. The exit code of a pipeline is the one of its last command (like bash). */
    public int waitFor() {
        int code = lastStageCode;
        try {
            for (Process process : processes) {
                int exit = process.waitFor();
                if (process == lastProcess) code = exit;
            }
            for (Thread pump : pumps) pump.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 130;
        }
        return code;
    }

    public boolean isDone() {
        return processes.stream().noneMatch(Process::isAlive);
    }

    /** Stops all processes (SIGTERM). */
    public void destroy() {
        processes.forEach(Process::destroy);
    }

    /** Process id of the first program, shown as "[1] 12345" when a job starts. */
    public long firstPid() {
        return processes.isEmpty() ? -1 : processes.get(0).pid();
    }
}

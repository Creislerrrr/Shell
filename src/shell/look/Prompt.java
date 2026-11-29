package shell.look;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static shell.look.Style.*;

/**
 * The prompt, two lines:
 *
 *   ╭─( ~/Shell)─( main !2 ?1)───────────────────────────  3.2s   20:15
 *   ╰─❯
 *
 * The parts in (…) are "pills": coloured background with round ends. The round ends are characters
 * from the Nerd Font ( and ), drawn in the pill's colour on the normal background.
 */
public final class Prompt {
    private Prompt() { }

    private static final String LEFT_CAP = "", RIGHT_CAP = ""; //
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");

    /** What the prompt shows. */
    public record State(Path dir, String home, int lastExitCode, long lastDurationMs, int jobs,
                        Map<String, String> env, int width) { }

    public static String render(State state) {
        // ---- left side: directory, git, error
        StringBuilder left = new StringBuilder(fg(SURFACE)).append("╭─").append(RESET);
        boolean atHome = state.dir().toString().equals(state.home());
        left.append(pill((atHome ? "" : "") + " " + shortDir(state.dir(), state.home()), MAUVE)); //

        Git git = Git.read(state.dir(), state.env());
        if (git != null) {
            left.append(fg(SURFACE)).append("─").append(RESET);
            left.append(pill(" " + git.describe(), git.dirty() ? PEACH : GREEN)); //
        }
        if (state.lastExitCode() != 0) {
            left.append(fg(SURFACE)).append("─").append(RESET);
            left.append(pill(" " + state.lastExitCode(), RED)); //
        }

        // ---- right side: jobs, how long the last command took, clock
        StringBuilder right = new StringBuilder();
        if (state.jobs() > 0) right.append(fg(TEAL)).append(" ").append(state.jobs()).append("  "); //
        if (state.lastDurationMs() >= 1000) {
            right.append(fg(YELLOW)).append(" ").append(duration(state.lastDurationMs())).append("  "); //
        }
        right.append(fg(OVERLAY)).append(" ").append(LocalTime.now().format(CLOCK)).append(RESET); //

        // ---- a thin line connects both sides; leave 2 columns spare so nothing wraps
        int free = state.width() - width(left.toString()) - width(right.toString()) - 4;
        String top = free >= 2
                ? left + " " + fg(SURFACE) + "─".repeat(free) + RESET + " " + right
                : left.toString(); // narrow terminal: no right side

        String arrow = state.lastExitCode() == 0 ? gradient("❯", MAUVE) : gradient("❯", RED);
        return top + "\n" + fg(SURFACE) + "╰─" + RESET + arrow + " ";
    }

    private static String pill(String text, int colour) {
        return fg(colour) + LEFT_CAP + bg(colour) + fg(BASE) + BOLD + text + RESET + fg(colour) + RIGHT_CAP + RESET;
    }

    /** ~/a/b/c/d → …/b/c/d (at most 3 folders) */
    private static String shortDir(Path dir, String home) {
        String text = dir.toString();
        if (text.equals(home)) return "~";
        if (text.startsWith(home + "/")) text = "~" + text.substring(home.length());
        String[] parts = text.split("/");
        if (parts.length <= 4) return text;
        return "…/" + String.join("/", java.util.Arrays.copyOfRange(parts, parts.length - 3, parts.length));
    }

    private static String duration(long millis) {
        if (millis < 60_000) return String.format("%.1fs", millis / 1000.0);
        return millis / 60_000 + "m " + millis / 1000 % 60 + "s";
    }

    // ---------------------------------------------------------------- git

    /**
     * The state of the git repository the directory is in, from `git status --porcelain --branch`:
     *     ## main...origin/main [ahead 1]
     *     M  staged.txt          (X = staged change)
     *      M changed.txt         (Y = changed, not staged)
     *     ?? new.txt             (untracked)
     */
    record Git(String branch, int staged, int modified, int untracked, int ahead, int behind) {

        boolean dirty() {
            return staged + modified + untracked > 0;
        }

        String describe() {
            StringBuilder text = new StringBuilder(branch);
            if (staged > 0) text.append(" +").append(staged);
            if (modified > 0) text.append(" !").append(modified);
            if (untracked > 0) text.append(" ?").append(untracked);
            if (ahead > 0) text.append(" ⇡").append(ahead);
            if (behind > 0) text.append(" ⇣").append(behind);
            return text.toString();
        }

        static Git read(Path dir, Map<String, String> env) {
            if (!insideRepository(dir)) return null; // cheap check first: no git process outside repos
            try {
                ProcessBuilder builder = new ProcessBuilder("git", "--no-optional-locks", "status", "--porcelain=v1", "--branch")
                        .directory(dir.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD);
                builder.environment().putAll(env);
                Process process = builder.start();
                String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
                if (!process.waitFor(500, TimeUnit.MILLISECONDS) || process.exitValue() != 0) return null;
                return parse(output);
            } catch (IOException e) {
                return null; // git not installed
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        private static Git parse(String output) {
            String branch = "?";
            int staged = 0, modified = 0, untracked = 0, ahead = 0, behind = 0;
            for (String line : output.split("\n")) {
                if (line.startsWith("## ")) {
                    String head = line.substring(3);
                    if (head.startsWith("No commits yet on ")) head = head.substring(18);
                    branch = head.split("\\.\\.\\.| ")[0];
                    if (branch.equals("HEAD")) branch = "detached";
                    ahead = number(head, "ahead ");
                    behind = number(head, "behind ");
                } else if (line.startsWith("??")) {
                    untracked++;
                } else if (line.length() >= 2) {
                    if (line.charAt(0) != ' ') staged++;
                    if (line.charAt(1) != ' ') modified++;
                }
            }
            return new Git(branch, staged, modified, untracked, ahead, behind);
        }

        /** "[ahead 3, behind 1]" → 3 for "ahead " */
        private static int number(String text, String word) {
            int at = text.indexOf(word);
            if (at < 0) return 0;
            int start = at + word.length(), end = start;
            while (end < text.length() && Character.isDigit(text.charAt(end))) end++;
            return Integer.parseInt(text.substring(start, end));
        }

        private static boolean insideRepository(Path dir) {
            for (Path d = dir; d != null; d = d.getParent()) {
                if (Files.exists(d.resolve(".git"))) return true;
            }
            return false;
        }
    }
}

package shell;

import shell.builtins.Builtins;
import shell.look.Greeting;
import shell.look.Prompt;
import shell.look.Theme;
import shell.parse.Parser;
import shell.parse.Step;
import shell.parse.SyntaxError;
import shell.parse.Word;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * The shell itself: the read → parse → execute loop (REPL), and the state every command can see.
 *
 * One round of the loop:
 *   1. report background jobs that finished, print the prompt, read one line (LineEditor),
 *   2. parse the line into steps (Parser),
 *   3. run them (Executor): builtins directly, everything else as programs found in $PATH.
 */
public final class Shell {
    private static final String RC_FILE = ".myshellrc";
    private static final String HISTORY_FILE = ".myshell_history";

    // ANSI colour codes for the prompt
    private static final String RESET = "\033[0m", BOLD_BLUE = "\033[1;34m", MAGENTA = "\033[35m",
            GREEN = "\033[32m", RED = "\033[31m";

    private final String home = System.getProperty("user.home");

    /** Current working directory. Java can't change the process's own directory, so the shell keeps its own. */
    private Path currentDir = Path.of(System.getProperty("user.dir"));
    /** Set to false by the `exit` builtin to leave the loop. */
    private boolean running = true;
    /** Exit code of the last command (0 = success), like $? in bash. */
    private int lastExitCode = 0;
    /** The code `exit` asked for. */
    private int exitCode = 0;
    /** How long the last line took to run (shown in the prompt when ≥ 1 s). */
    private long lastDurationMs = 0;

    /** Environment variables. Simplification: every variable is exported to the programs (bash has two kinds). */
    private final Map<String, String> env = new TreeMap<>(System.getenv());
    private final Map<String, String> aliases = new TreeMap<>();

    private final Builtins builtins = new Builtins();
    private final Jobs jobs = new Jobs();
    private final History history = new History(Path.of(home, HISTORY_FILE));
    private final Executor executor = new Executor(this);
    private final Corrector corrector = new Corrector(this);
    private FileColors fileColors;

    /** starship (the prompt Omarchy uses), if installed; otherwise the shell draws its own prompt. */
    private final Path starship;
    /** No empty line before the very first prompt (like starship's add_newline in bash). */
    private boolean firstPrompt = true;

    /** The job `fg` is waiting for — Ctrl+C has to stop it by hand (see Terminal.handleCtrlC). */
    private volatile Running foreground;

    public Shell() {
        env.put("PWD", currentDir.toString());
        env.put("SHELL", "myshell");

        // File colours: myShell's own theme (look/Theme.java) for ls, eza, tree, … and our Tab list.
        // MYSHELL_THEME=terminal in ~/.myshellrc switches back to the system's colours (see applyTheme).
        env.put("LS_COLORS", Theme.lsColors());
        env.put("EZA_COLORS", Theme.ezaColors());
        fileColors = new FileColors(env.get("LS_COLORS"));

        // Default aliases (override them in ~/.myshellrc, or remove them with `unalias`).
        if (ExternalCommand.findInPath(this, "eza").isPresent()) {
            // eza = a modern ls with icons; our layout: header line, no owner column, relative times
            String eza = "eza --icons=auto --group-directories-first --header --no-user --time-style=relative";
            aliases.put("ls", eza + " -l");
            aliases.put("lsa", eza + " -la");
            aliases.put("ll", eza + " -l --git");
            aliases.put("lt", "eza --icons=auto --group-directories-first --tree --level=2");
            aliases.put("lta", "eza --icons=auto --group-directories-first --tree --level=2 -a");
        } else {
            // --color=auto: colours only when the output goes to the terminal, not into a file or pipe
            aliases.put("ls", "ls --color=auto --group-directories-first");
            aliases.put("lsa", "ls -lAh --color=auto --group-directories-first");
            aliases.put("ll", "ls -lh --color=auto --group-directories-first");
        }
        aliases.put("grep", "grep --color=auto");
        aliases.put("diff", "diff --color=auto");
        // the system's fetch tools show the desktop's logo; in myShell they show our skull screen
        aliases.put("fastfetch", "fetch");
        aliases.put("neofetch", "fetch");

        starship = ExternalCommand.findInPath(this, "starship").orElse(null);
    }

    // ---------------------------------------------------------------- the three ways to run

    /** Interactive: prompt, line editing, history. Without a terminal (`echo ls | myshell`): just reads lines. */
    public int runInteractive() {
        if (!Terminal.isInteractive()) {
            BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
            try {
                String line;
                while (running && (line = in.readLine()) != null) execute(line);
            } catch (IOException e) {
                System.err.println("read error: " + e.getMessage());
            }
            return result();
        }

        Terminal.handleCtrlC(() -> {
            Running job = foreground;
            if (job != null) job.destroy();
        });
        System.out.print("\033]0;myShell\007"); // window title
        Path rc = Path.of(home, RC_FILE);
        if (Files.isRegularFile(rc)) runScript(rc);
        applyTheme();

        // the startup screen: MYSHELL_GREETING=off (none), static (no animation), anything else: animated
        String greeting = env.getOrDefault("MYSHELL_GREETING", "animated");
        if (!greeting.equals("off")) {
            Greeting.show(System.out, env, Terminal.width(), Terminal.height(), !greeting.equals("static"));
            firstPrompt = true; // the greeting ends with an empty line already
        }

        LineEditor editor = new LineEditor(this);
        while (running) {
            for (Jobs.Job job : jobs.takeFinished()) {
                System.out.println("[" + job.id() + "]  Done (exit " + job.running().waitFor() + ")   " + job.text());
            }
            String line = editor.readLine(prompt());
            if (line == null) { // Ctrl+D
                System.out.println("exit");
                break;
            }
            // names that don't exist → the best-matching file (`cd pro` → `cd Propra-Gruppe-04`)
            Optional<Corrector.Correction> correction = corrector.correct(line);
            if (correction.isPresent() && !confirm(correction.get())) {
                history.add(line); // not run, but ↑ brings it back for editing
                continue;
            }
            line = correction.map(Corrector.Correction::line).orElse(line);
            history.add(line);
            execute(line);
        }
        return result();
    }

    /**
     * MYSHELL_THEME: "terminal" keeps the terminal's colours and the system's file colours (`dircolors`);
     * anything else (default "crypt") paints the window in myShell's own colours until the shell exits.
     */
    private void applyTheme() {
        if (env.getOrDefault("MYSHELL_THEME", "crypt").equals("terminal")) {
            if (Theme.lsColors().equals(env.get("LS_COLORS"))) { // only if ~/.myshellrc didn't set its own
                String system = FileColors.fromDircolors();
                if (system != null) setVar("LS_COLORS", system); else unsetVar("LS_COLORS");
            }
            if (Theme.ezaColors().equals(env.get("EZA_COLORS"))) env.remove("EZA_COLORS");
            return;
        }
        Theme.apply(System.out);
        // also when the window is closed or the JVM stops some other way
        Runtime.getRuntime().addShutdownHook(new Thread(() -> Theme.restore(System.out)));
    }

    /**
     * Shows the fixed line (→ cd Propra-Gruppe-04). For commands that change things (rm, mv, …) it also waits:
     * Enter runs the fixed line, any other key cancels. Returns whether to run it.
     */
    private boolean confirm(Corrector.Correction correction) {
        String arrow = "\033[38;2;138;111;115m→\033[0m ";
        if (!correction.needsConfirmation()) {
            System.out.println(arrow + correction.display());
            return true;
        }
        System.out.print(arrow + correction.display() + "   \033[2mEnter = run, any other key = cancel\033[0m");
        System.out.flush();
        Terminal.enableRaw();
        int key;
        try {
            key = System.in.read();
            while (System.in.available() > 0) System.in.read(); // the rest of a special key like ↑ (ESC [ A)
        } catch (IOException e) {
            key = -1;
        } finally {
            Terminal.restore();
        }
        boolean run = key == '\r' || key == '\n';
        System.out.println(run ? "" : "  \033[2mcancelled\033[0m");
        return run;
    }

    /** `myshell -c "ls | wc -l"` */
    public int runCommand(String line) {
        execute(line);
        return result();
    }

    /** `myshell script.sh` and the `source` builtin: every line of the file, until the end or `exit`. */
    public int runScript(Path file) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("myshell: " + file + ": cannot read file");
            return 1;
        }
        for (String line : lines) {
            if (!running) break;
            execute(line);
        }
        return result();
    }

    private int result() {
        return running ? lastExitCode : exitCode;
    }

    /** Parses one input line and runs it. */
    public void execute(String line) {
        List<Step> steps;
        try {
            steps = Parser.parse(line);
        } catch (SyntaxError e) {
            System.err.println("myshell: syntax error: " + e.getMessage());
            lastExitCode = 2;
            return;
        }
        long start = System.nanoTime();
        executor.run(steps);
        lastDurationMs = (System.nanoTime() - start) / 1_000_000;
    }

    // ---------------------------------------------------------------- prompt

    /**
     * The text in front of the cursor. MYSHELL_PROMPT chooses the style (e.g. in ~/.myshellrc):
     *   modern (default)  two lines with coloured pills, git status, duration and clock (see look/Prompt.java)
     *   starship          exactly like Omarchy's terminal (reads ~/.config/starship.toml)
     *   simple            one line: "~/Shell (main) $ "
     * An empty line separates the commands (not before the first prompt).
     */
    String prompt() {
        String newline = firstPrompt ? "" : "\n";
        firstPrompt = false;
        String style = env.getOrDefault("MYSHELL_PROMPT", "modern");
        String text = switch (style) {
            case "starship" -> starshipPrompt();
            case "simple" -> ownPrompt();
            default -> Prompt.render(new Prompt.State(currentDir, home, lastExitCode, lastDurationMs,
                    jobs.all().size(), env, Terminal.width()));
        };
        return newline + (text != null ? text : ownPrompt());
    }

    /** Asks starship for the prompt; it needs the exit code and the directory. null if it fails. */
    private String starshipPrompt() {
        if (starship == null) return null;
        try {
            ProcessBuilder builder = new ProcessBuilder(starship.toString(), "prompt",
                    "--status=" + lastExitCode,
                    "--jobs=" + jobs.all().size(),
                    "--terminal-width=" + Terminal.width())
                    .directory(currentDir.toFile())
                    .redirectError(ProcessBuilder.Redirect.DISCARD);
            builder.environment().clear();
            builder.environment().putAll(env);
            builder.environment().remove("STARSHIP_SHELL"); // no bash-specific escapes, just colours
            Process process = builder.start();
            String text = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            return process.waitFor() == 0 && !text.isBlank() ? text : null;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private String ownPrompt() {
        StringBuilder prompt = new StringBuilder(BOLD_BLUE).append(shortDir(currentDir)).append(RESET);
        String branch = gitBranch();
        if (branch != null) prompt.append(' ').append(MAGENTA).append('(').append(branch).append(')').append(RESET);
        if (lastExitCode != 0) prompt.append(' ').append(RED).append('[').append(lastExitCode).append(']').append(RESET);
        prompt.append(' ').append(lastExitCode == 0 ? GREEN : RED).append('$').append(RESET).append(' ');
        return prompt.toString();
    }

    /** /home/you/Shell → ~/Shell */
    public String shortDir(Path dir) {
        String text = dir.toString();
        if (text.equals(home)) return "~";
        if (text.startsWith(home + "/")) return "~" + text.substring(home.length());
        return text;
    }

    /** The current git branch: looks for .git/HEAD in this directory and its parents. */
    private String gitBranch() {
        for (Path dir = currentDir; dir != null; dir = dir.getParent()) {
            Path head = dir.resolve(".git").resolve("HEAD");
            if (!Files.isRegularFile(head)) continue;
            try {
                String content = Files.readString(head).trim();
                String prefix = "ref: refs/heads/";
                if (content.startsWith(prefix)) return content.substring(prefix.length());
                return content.substring(0, Math.min(7, content.length())); // detached: short commit hash
            } catch (IOException e) {
                return null;
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- variables, aliases, paths

    /** Value of a variable: $? and $$ are special, everything else comes from the environment. */
    public String getVar(String name) {
        return switch (name) {
            case "?" -> String.valueOf(lastExitCode);
            case "$" -> String.valueOf(ProcessHandle.current().pid());
            default -> env.get(name);
        };
    }

    public void setVar(String name, String value) {
        env.put(name, value);
        if (name.equals("LS_COLORS")) fileColors = new FileColors(value); // `export LS_COLORS=…` changes our colours too
    }

    public void unsetVar(String name) {
        env.remove(name);
        if (name.equals("LS_COLORS")) fileColors = new FileColors(null);
    }

    /** Fills in the variables and ~ of a parsed word. */
    public String expand(Word word) {
        return word.expand(this::getVar, home);
    }

    /** If the first word is an alias, it is replaced by the alias's words (`ll -h` → `ls -la -h`). Only once, so `alias ls='ls --color'` works. */
    public List<String> expandAlias(List<String> words) {
        if (words.isEmpty() || !aliases.containsKey(words.get(0))) return words;
        List<String> result = new ArrayList<>();
        try {
            for (Word word : Parser.words(aliases.get(words.get(0)))) result.add(expand(word));
        } catch (SyntaxError e) {
            return words;
        }
        result.addAll(words.subList(1, words.size()));
        return result;
    }

    /** A path as typed (relative to the shell's directory, or absolute) → absolute and without "." / "..". */
    public Path resolve(String path) {
        return currentDir.resolve(path).normalize();
    }

    // ---------------------------------------------------------------- state for builtins

    public Path getCurrentDir() { return currentDir; }

    /** Changes the directory and keeps $PWD / $OLDPWD up to date (for `cd -`). */
    public void setCurrentDir(Path dir) {
        env.put("OLDPWD", currentDir.toString());
        currentDir = dir;
        env.put("PWD", dir.toString());
    }

    public void stop(int code) {
        running = false;
        exitCode = code;
    }

    public boolean isRunning() { return running; }
    public int getLastExitCode() { return lastExitCode; }
    public void setLastExitCode(int code) { lastExitCode = code; }
    public String getHome() { return home; }
    public Map<String, String> getEnv() { return env; }
    public Map<String, String> getAliases() { return aliases; }
    public Builtins getBuiltins() { return builtins; }
    public Jobs getJobs() { return jobs; }
    public FileColors getFileColors() { return fileColors; }
    public History getHistory() { return history; }
    public void setForeground(Running job) { foreground = job; }
}

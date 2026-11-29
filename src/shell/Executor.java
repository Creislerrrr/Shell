package shell;

import shell.builtins.Builtin;
import shell.parse.Command;
import shell.parse.Pipeline;
import shell.parse.Step;
import shell.parse.Word;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.ProcessBuilder.Redirect;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Runs parsed lines: decides which steps run (&& ||), connects the commands of a pipeline (|),
 * sets up redirections (> >> < 2> 2>&1) and starts background jobs (&).
 *
 * How a pipeline `a | b | c` is connected: each external program is started with its stdin/stdout
 * as a pipe to Java, and a small "pump" thread copies a's output into b's input, and so on.
 * A builtin in the middle writes into a byte buffer, which becomes the input of the next stage.
 */
class Executor {
    private static final Pattern ASSIGNMENT = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*=.*", Pattern.DOTALL);

    /** `setsid` puts background jobs in their own session, so Ctrl+C in the terminal doesn't kill them too. */
    private static final Optional<Path> SETSID = Optional.of(Path.of("/usr/bin/setsid")).filter(Files::isExecutable);

    private final Shell shell;

    Executor(Shell shell) {
        this.shell = shell;
    }

    /** Runs the steps of one line. */
    void run(List<Step> steps) {
        for (Step step : steps) {
            int last = shell.getLastExitCode();
            if (step.condition() == Step.Condition.IF_SUCCESS && last != 0) continue;
            if (step.condition() == Step.Condition.IF_FAILURE && last == 0) continue;

            shell.setLastExitCode(runPipeline(step.pipeline()));
            if (!shell.isRunning()) return; // `exit` was called
        }
    }

    // ---------------------------------------------------------------- one pipeline

    /** A command after expansion: final words, `NAME=value` prefixes and the redirections. */
    private record Stage(List<String> words, Map<String, String> assignments, Command command) { }

    private int runPipeline(Pipeline pipeline) {
        List<Stage> stages = new ArrayList<>();
        for (Command command : pipeline.commands()) stages.add(expand(command));

        // `X=5` alone sets a variable in the shell (in `X=5 cmd` it's only for that command)
        if (stages.size() == 1 && stages.get(0).words().isEmpty()) {
            stages.get(0).assignments().forEach(shell::setVar);
            return 0;
        }

        Running running = start(stages, pipeline.background());
        if (pipeline.background()) {
            Jobs.Job job = shell.getJobs().add(pipeline.text(), running);
            System.out.println("[" + job.id() + "] " + running.firstPid());
            return 0;
        }

        int code = running.waitFor();
        if (code == 130 && Terminal.isInteractive()) System.out.println(); // after ^C, start the prompt on a new line
        return code;
    }

    /** Fills in variables and ~, splits off `NAME=value` prefixes and replaces an alias with its value. */
    private Stage expand(Command command) {
        List<String> words = new ArrayList<>();
        for (Word word : command.words()) {
            String value = shell.expand(word);
            if (!value.isEmpty() || word.quoted()) words.add(value); // unquoted empty $X disappears
        }

        Map<String, String> assignments = new LinkedHashMap<>();
        while (!words.isEmpty() && ASSIGNMENT.matcher(words.get(0)).matches()) {
            String assignment = words.remove(0);
            int eq = assignment.indexOf('=');
            assignments.put(assignment.substring(0, eq), assignment.substring(eq + 1));
        }
        return new Stage(shell.expandAlias(words), assignments, command);
    }

    /**
     * Starts all stages. Builtins run right here (they are fast), programs are started and NOT waited for —
     * the caller waits ({@link Running#waitFor}) or keeps them as a background job.
     */
    private Running start(List<Stage> stages, boolean background) {
        List<Process> processes = new ArrayList<>();
        List<Thread> pumps = new ArrayList<>();
        InputStream input = null; // output of the previous stage; null = the first stage reads the terminal
        Process lastProcess = null;
        int lastCode = 0;

        for (int i = 0; i < stages.size(); i++) {
            Stage stage = stages.get(i);
            boolean last = i == stages.size() - 1;
            lastProcess = null;
            try {
                if (stage.words().isEmpty()) { // e.g. `X=1 | cat`: does nothing
                    drain(input, pumps);
                    input = InputStream.nullInputStream();
                    lastCode = 0;
                    continue;
                }
                Builtin builtin = shell.getBuiltins().get(stage.words().get(0));
                if (builtin != null) {
                    ByteArrayOutputStream buffer = last ? null : new ByteArrayOutputStream();
                    lastCode = runBuiltin(builtin, stage, input, buffer, pumps);
                    input = buffer != null ? new ByteArrayInputStream(buffer.toByteArray()) : null;
                    continue;
                }

                String name = stage.words().get(0);
                Optional<Path> program = ExternalCommand.findInPath(shell, name);
                if (program.isEmpty()) {
                    System.err.println(name + ": command not found");
                    drain(input, pumps);
                    input = InputStream.nullInputStream();
                    lastCode = 127; // same code bash uses
                    continue;
                }

                Process process = startProcess(program.get(), stage, input, last, background, pumps);
                processes.add(process);
                lastProcess = process;
                boolean pipesOut = !last && stage.command().outFile() == null;
                input = pipesOut ? process.getInputStream() : InputStream.nullInputStream();
            } catch (IOException e) { // e.g. `cat < missing.txt`, or the program couldn't be started
                System.err.println("myshell: " + e.getMessage());
                drain(input, pumps);
                input = InputStream.nullInputStream();
                lastCode = 1;
            }
        }
        return new Running(processes, pumps, lastProcess, lastCode);
    }

    private Process startProcess(Path program, Stage stage, InputStream input, boolean last, boolean background,
                                 List<Thread> pumps) throws IOException {
        Command command = stage.command();

        List<String> argv = new ArrayList<>(stage.words());
        argv.set(0, program.toString()); // Java would search the JVM's PATH, not ours — so pass the full path
        if (background && SETSID.isPresent()) argv.addAll(0, List.of(SETSID.get().toString(), "--wait"));

        ProcessBuilder builder = new ProcessBuilder(argv).directory(shell.getCurrentDir().toFile());
        builder.environment().clear();
        builder.environment().putAll(shell.getEnv());
        builder.environment().putAll(stage.assignments());

        // stdin: file > previous stage > terminal (background jobs must not read the terminal)
        boolean feedInput = false;
        if (command.inFile() != null) {
            builder.redirectInput(file(command.inFile()));
            drain(input, pumps);
        } else if (input == null) {
            builder.redirectInput(background ? Redirect.from(new File("/dev/null")) : Redirect.INHERIT);
        } else {
            feedInput = true; // stays a pipe, a pump fills it
        }

        // stdout: file > terminal (last stage) > pipe to the next stage
        if (command.outFile() != null) {
            File out = file(command.outFile());
            builder.redirectOutput(command.appendOut() ? Redirect.appendTo(out) : Redirect.to(out));
        } else if (last) {
            builder.redirectOutput(Redirect.INHERIT);
        }

        // stderr
        if (command.errToOut()) {
            builder.redirectErrorStream(true);
        } else if (command.errFile() != null) {
            File err = file(command.errFile());
            builder.redirectError(command.appendErr() ? Redirect.appendTo(err) : Redirect.to(err));
        } else {
            builder.redirectError(Redirect.INHERIT);
        }

        Process process = builder.start();
        if (feedInput) pumps.add(pump(input, process.getOutputStream()));
        return process;
    }

    /** Runs a builtin with the stage's redirections. `buffer` != null: write the output there for the next stage. */
    private int runBuiltin(Builtin builtin, Stage stage, InputStream input, ByteArrayOutputStream buffer,
                           List<Thread> pumps) throws IOException {
        Command command = stage.command();
        List<AutoCloseable> toClose = new ArrayList<>();

        InputStream in = System.in;
        if (command.inFile() != null) {
            in = Files.newInputStream(file(command.inFile()).toPath());
            toClose.add(in);
        } else if (input != null) {
            in = input;
        }

        PrintStream out;
        if (command.outFile() != null) {
            out = open(command.outFile(), command.appendOut());
            toClose.add(out);
        } else if (buffer != null) {
            out = new PrintStream(buffer, true);
        } else {
            out = System.out;
        }

        PrintStream err = System.err;
        if (command.errToOut()) {
            err = out;
        } else if (command.errFile() != null) {
            err = open(command.errFile(), command.appendErr());
            toClose.add(err);
        }

        try {
            List<String> args = stage.words().subList(1, stage.words().size());
            return builtin.run(shell, args, new Io(in, out, err));
        } finally {
            out.flush();
            err.flush();
            for (AutoCloseable closeable : toClose) {
                try { closeable.close(); } catch (Exception ignored) { }
            }
            if (input != null) drain(input, pumps); // the previous program may still be writing
        }
    }

    // ---------------------------------------------------------------- helpers

    private File file(Word word) {
        return shell.resolve(shell.expand(word)).toFile();
    }

    private PrintStream open(Word word, boolean append) throws IOException {
        OutputStream stream = append
                ? Files.newOutputStream(file(word).toPath(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
                : Files.newOutputStream(file(word).toPath());
        return new PrintStream(stream, true);
    }

    /** Copies everything from `from` to `to` in a background thread, then closes both. */
    private static Thread pump(InputStream from, OutputStream to) {
        return Thread.ofVirtual().start(() -> {
            try (from; to) {
                from.transferTo(to);
            } catch (IOException ignored) {
                // the reader quit early (e.g. `yes | head -1`): fine, closing `from` stops the writer
            }
        });
    }

    /** Reads and throws away an input nobody uses, so the program writing it doesn't block forever. */
    private static void drain(InputStream input, List<Thread> pumps) {
        if (input != null && input != System.in) pumps.add(pump(input, OutputStream.nullOutputStream()));
    }
}

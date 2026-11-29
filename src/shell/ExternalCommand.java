package shell;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Finds programs that are not builtins (ls, git, java, …). Starting them happens in {@link Executor}.
 */
public class ExternalCommand {
    private ExternalCommand() { }

    /**
     * Finds an executable file: a name with a "/" is taken as a path (relative to the shell's directory),
     * otherwise every directory in the shell's $PATH is searched.
     */
    public static Optional<Path> findInPath(Shell shell, String name) {
        if (name.contains("/")) {
            Path path = shell.resolve(name);
            return Files.isRegularFile(path) && Files.isExecutable(path) ? Optional.of(path) : Optional.empty();
        }
        String pathVar = shell.getVar("PATH");
        if (pathVar == null) return Optional.empty();

        for (String dir : pathVar.split(File.pathSeparator)) {
            if (dir.isEmpty()) continue;
            Path candidate = Path.of(dir, name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) return Optional.of(candidate);
        }
        return Optional.empty();
    }
}

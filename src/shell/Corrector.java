package shell;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Fixes names that don't exist before a line runs: `cd pro` → `cd Propra-Gruppe-04`, `cat read` → `cat README.md`,
 * `cd pro/cli` → `cd Propra-Gruppe-04/client` (folder by folder).
 *
 * Which file is "the most matching" one, best first:
 *   1. same name, other case        (shell → Shell)
 *   2. starts with what you typed   (pro → Propra-Gruppe-04)
 *   3. contains it                  (gruppe → Propra-Gruppe-04)
 *   4. has its letters in order     (prgr → Propra-Gruppe-04; the first letter has to match)
 * Upper/lower case never matter. Among equally good ones: the shortest name, then alphabetical.
 * 3 and 4 are guesses — only for cd and the open/read commands; the others need 1 or 2.
 *
 * How sure it has to be depends on the command:
 *   - cd and commands that only open or read files (cat, less, nvim, code, …): fixed and run right away
 *   - everything else (rm, mv, mkdir, git, …): the fixed line is shown and runs only after another Enter
 *   - commands whose words aren't files (echo, export, kill, …): never touched
 *
 * Left alone: everything after a command that doesn't exist (a pasted line of text), the subcommand of git, docker, npm, … (`git add`), names that exist, options (-x), VAR=value, quoted words or words with $ \ * ? [ ] ~user,
 * URLs and host names, and redirection targets (`> new.txt` should create that file).
 */
final class Corrector {

    /** The fixed line; `display` is the same with the changed words coloured. */
    record Correction(String line, String display, boolean needsConfirmation) { }

    /** Opening or reading a wrong file does no harm: fixed without asking. */
    private static final Set<String> AUTOMATIC = Set.of(
            "cd", "pushd", "ls", "lsa", "ll", "lt", "lta", "eza", "tree", "cat", "bat", "less", "more", "head", "tail",
            "nvim", "vim", "vi", "nano", "micro", "hx", "code", "xdg-open", "open", "source", ".", "file", "du", "wc",
            "stat", "realpath", "java", "python", "python3", "node", "bash", "sh", "zsh", "imv", "mpv", "zathura");

    /** The words after these are names, texts or numbers, not files. */
    private static final Set<String> NEVER = Set.of(
            "echo", "printf", "export", "alias", "unalias", "unset", "kill", "jobs", "fg", "bg", "history", "help",
            "exit", "type", "which", "man", "sleep", "pacman", "yay", "paru", "systemctl", "journalctl", "ping", "ssh",
            "curl", "wget", "fetch", "fastfetch", "neofetch", "true", "false");

    /** Their first word is a subcommand, not a file: `git add`, `docker run`, `npm install`. */
    private static final Set<String> SUBCOMMANDS = Set.of(
            "git", "gh", "docker", "podman", "npm", "pnpm", "yarn", "bun", "deno", "cargo", "go", "mise", "uv", "pip",
            "pip3", "dotnet", "mvn", "gradle", "kubectl", "flatpak", "snap", "apt", "brew", "omarchy", "hyprctl",
            "claude", "nmcli", "bluetoothctl", "timedatectl", "localectl", "loginctl");

    private static final String NOT_A_COMMAND = "";

    private static final String CHANGED = "\033[1;38;2;255;92;122m", RESET = "\033[0m";

    private final Shell shell;

    Corrector(Shell shell) {
        this.shell = shell;
    }

    /** The fixed line, or empty if nothing needed fixing (or nothing fitting was found). */
    Optional<Correction> correct(String line) {
        List<Token> tokens = tokenize(line);
        List<Fix> fixes = new ArrayList<>();
        boolean confirm = false;

        String command = null;    // the command of the current pipeline part, once seen
        boolean subcommandSeen = false;
        boolean afterRedirect = false;
        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            if (token.operator()) {
                boolean redirect = token.text().startsWith("<") || token.text().startsWith(">");
                afterRedirect = redirect;
                if (!redirect) command = null; // | ; & && || → a new command starts
                continue;
            }
            if (afterRedirect) { // the file after > or <: leave as typed
                afterRedirect = false;
                continue;
            }
            // "2" in "2>file" is a file descriptor, not a file
            if (i + 1 < tokens.size() && tokens.get(i + 1).operator() && tokens.get(i + 1).start() == token.end()
                    && token.text().matches("\\d+")) continue;
            if (command == null) {
                if (token.plain() && token.text().matches("[A-Za-z_][A-Za-z0-9_]*=.*")) continue; // X=1 cmd
                command = token.text();
                subcommandSeen = false;
                if (!exists(command)) command = NOT_A_COMMAND; // `- A new colour…` is text, not a command
                continue;
            }
            if (SUBCOMMANDS.contains(command) && !subcommandSeen && !token.text().startsWith("-")) {
                subcommandSeen = true; // `git add`: "add" is git's, not a file
                continue;
            }
            if (command.equals(NOT_A_COMMAND) || NEVER.contains(command) || !fixable(token)) continue;

            boolean automatic = AUTOMATIC.contains(command);
            String fixed = bestPath(token.text(), command.equals("cd") || command.equals("pushd"), automatic ? 1 : 3);
            if (fixed != null && !fixed.equals(token.text())) {
                fixes.add(new Fix(token, escape(fixed)));
                if (!automatic) confirm = true;
            }
        }
        if (fixes.isEmpty()) return Optional.empty();

        StringBuilder fixedLine = new StringBuilder(), display = new StringBuilder();
        int at = 0;
        for (Fix fix : fixes) {
            String between = line.substring(at, fix.token().start());
            fixedLine.append(between).append(fix.replacement());
            display.append(between).append(CHANGED).append(fix.replacement()).append(RESET);
            at = fix.token().end();
        }
        fixedLine.append(line.substring(at));
        display.append(line.substring(at));
        return Optional.of(new Correction(fixedLine.toString(), display.toString(), confirm));
    }

    private record Fix(Token token, String replacement) { }

    /** A builtin, an alias, a program in $PATH or a path to a program (./run.sh). */
    private boolean exists(String command) {
        if (shell.getBuiltins().get(command) != null || shell.getAliases().containsKey(command)) return true;
        if (command.contains("/")) return Files.isExecutable(toPath(command));
        return ExternalCommand.findInPath(shell, command).isPresent();
    }

    /** Only plain words that could be a file name and don't exist yet. */
    private boolean fixable(Token token) {
        String text = token.text();
        if (!token.plain() || text.isEmpty() || text.startsWith("-") || text.contains("=")) return false;
        if (text.contains("://") || text.contains("@") || text.contains(":")) return false; // URLs, user@host
        if (text.startsWith("~") && !text.equals("~") && !text.startsWith("~/")) return false; // ~otheruser
        return !Files.exists(toPath(text), java.nio.file.LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * Walks the typed path folder by folder; every part that doesn't exist is replaced by its best match.
     * @param foldersOnly true for cd: the last part has to be a folder too
     * @param minRank     how good a match has to be (see rank): 1 = any, 3 = same name or starts with it
     * @return the fixed path as it should be typed, or null if some part has no match at all
     */
    private String bestPath(String typed, boolean foldersOnly, int minRank) {
        String prefix = "";
        String rest = typed;
        if (rest.startsWith("~/")) {
            prefix = "~/";
            rest = rest.substring(2);
        } else if (rest.startsWith("/")) {
            prefix = "/";
            rest = rest.substring(1);
        }
        boolean trailingSlash = rest.endsWith("/");
        String[] parts = rest.split("/+");

        Path dir = prefix.equals("~/") ? Path.of(shell.getHome()) : prefix.equals("/") ? Path.of("/") : shell.getCurrentDir();
        StringBuilder result = new StringBuilder(prefix);
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty()) continue;
            boolean last = i == parts.length - 1;
            String name;
            if (part.equals(".") || part.equals("..") || Files.exists(dir.resolve(part))) {
                name = part;
            } else {
                name = bestMatch(dir, part, !last || foldersOnly, minRank);
                if (name == null) return null;
            }
            dir = dir.resolve(name).normalize();
            result.append(name).append(last ? "" : "/");
        }
        if (trailingSlash) result.append('/');
        return result.toString();
    }

    /** The best-matching entry of `dir` for `typed` (see the class comment), or null. */
    private static String bestMatch(Path dir, String typed, boolean foldersOnly, int minRank) {
        String want = typed.toLowerCase(Locale.ROOT);
        try (Stream<Path> entries = Files.list(dir)) {
            return entries
                    .filter(entry -> !foldersOnly || Files.isDirectory(entry))
                    .map(entry -> entry.getFileName().toString())
                    .filter(name -> !name.startsWith(".") || typed.startsWith("."))
                    .filter(name -> rank(name.toLowerCase(Locale.ROOT), want) >= minRank)
                    .min(Comparator.comparingInt((String name) -> -rank(name.toLowerCase(Locale.ROOT), want))
                            .thenComparingInt(String::length)
                            .thenComparing(String.CASE_INSENSITIVE_ORDER))
                    .orElse(null);
        } catch (IOException | RuntimeException e) {
            return null; // not a directory, no permission, …
        }
    }

    /** 4 = same name, 3 = starts with it, 2 = contains it, 1 = its letters in order (same first letter), 0 = no match. */
    private static int rank(String name, String want) {
        if (name.equals(want)) return 4;
        if (name.startsWith(want)) return 3;
        if (name.contains(want)) return 2;
        if (want.isEmpty() || name.isEmpty() || name.charAt(0) != want.charAt(0)) return 0;
        int at = 0;
        for (char c : name.toCharArray()) if (at < want.length() && c == want.charAt(at)) at++;
        return at == want.length() && want.length() >= 2 ? 1 : 0;
    }

    private Path toPath(String text) {
        if (text.equals("~")) return Path.of(shell.getHome());
        if (text.startsWith("~/")) return Path.of(shell.getHome(), text.substring(2));
        return shell.resolve(text);
    }

    /** A backslash before every character the parser would treat specially: "Dub Party" → "Dub\ Party". */
    private static String escape(String path) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            boolean keepTilde = c == '~' && i == 0;
            if (!keepTilde && " \t'\"\\$&|;<>()*?[]#!`{}~".indexOf(c) >= 0) result.append('\\');
            result.append(c);
        }
        return result.toString();
    }

    // ---------------------------------------------------------------- splitting the raw line

    /**
     * A word or an operator, with its place in the line.
     * plain = no quotes, backslashes, $ or wildcards in it: what you see is the file name.
     */
    private record Token(String text, int start, int end, boolean operator, boolean plain) { }

    /** Splits the line like the parser does, but keeps the positions (to replace words in the original text). */
    private static List<Token> tokenize(String line) {
        List<Token> tokens = new ArrayList<>();
        int i = 0, n = line.length();
        while (i < n) {
            char c = line.charAt(i);
            if (c == '\n') { // a new line = a new command, like ;
                tokens.add(new Token(";", i, i + 1, true, false));
                i++;
            } else if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '#') { // a comment: the rest of this line doesn't count
                int end = line.indexOf('\n', i);
                i = end < 0 ? n : end;
            } else if ("|;&<>".indexOf(c) >= 0) {
                int start = i;
                while (i < n && "|;&<>".indexOf(line.charAt(i)) >= 0) i++;
                tokens.add(new Token(line.substring(start, i), start, i, true, false));
            } else {
                int start = i;
                boolean plain = true;
                char quote = 0;
                while (i < n) {
                    char d = line.charAt(i);
                    if (quote != 0) {
                        if (d == quote) quote = 0;
                    } else if (d == '\'' || d == '"') {
                        quote = d;
                        plain = false;
                    } else if (d == '\\') {
                        plain = false;
                        i++; // the escaped character belongs to the word
                    } else if (Character.isWhitespace(d) || "|;&<>".indexOf(d) >= 0) {
                        break;
                    } else if ("$*?[]{}`".indexOf(d) >= 0) {
                        plain = false;
                    }
                    i++;
                }
                i = Math.min(i, n);
                tokens.add(new Token(line.substring(start, i), start, i, false, plain));
            }
        }
        return tokens;
    }
}

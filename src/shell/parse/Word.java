package shell.parse;

import java.util.List;
import java.util.function.Function;

/**
 * One word of a command line, as the parser read it — before variables are filled in.
 *
 * Why not just a String? Because `$X` must be looked up when the command RUNS, not when the line is read:
 * in `X=5; echo $X` the whole line is parsed first, and only then is X set. So the parser keeps
 * the word as parts (plain text, variables, ~) and {@link #expand} joins them at the last moment.
 *
 * @param quoted true if any part of the word was in quotes: `""` is then still a word (an empty argument),
 *               while an unquoted `$UNSET` disappears completely, like in bash.
 */
public record Word(List<Part> parts, boolean quoted) {

    /** A piece of a word. */
    public sealed interface Part permits Text, Variable, Home { }

    /** Literal text (quotes and backslashes already removed). */
    public record Text(String text) implements Part { }

    /** `$NAME`, `${NAME}`, `$?` (last exit code) or `$$` (process id). */
    public record Variable(String name) implements Part { }

    /** `~` at the start of a word: the home directory. */
    public record Home() implements Part { }

    /** Joins the parts. `lookup` returns a variable's value (null = not set, becomes empty). */
    public String expand(Function<String, String> lookup, String home) {
        StringBuilder result = new StringBuilder();
        for (Part part : parts) {
            switch (part) {
                case Text text -> result.append(text.text());
                case Variable variable -> {
                    String value = lookup.apply(variable.name());
                    if (value != null) result.append(value);
                }
                case Home ignored -> result.append(home);
            }
        }
        return result.toString();
        // TODO: word splitting — in bash an unquoted $X with spaces becomes several words
    }
}

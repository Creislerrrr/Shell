package shell.parse;

import java.util.List;

/**
 * Commands connected with `|`: the output of each one is the input of the next (`ls | grep java | wc -l`).
 * A single command is a pipeline of length 1.
 *
 * @param background true if the line had `&` after it: start it and don't wait (`sleep 10 &`)
 * @param text       the original text, shown by `jobs`
 */
public record Pipeline(List<Command> commands, boolean background, String text) {
}

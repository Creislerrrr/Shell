package shell.parse;

import java.util.List;

/**
 * One simple command, e.g. `grep java < list.txt > out.txt 2>&1`: its words and where its input/output go.
 *
 * @param words     the command name and its arguments
 * @param inFile    `< file`: read input from this file (null = from the pipe or the terminal)
 * @param outFile   `> file` / `>> file`: write output to this file (null = to the pipe or the terminal)
 * @param appendOut true for `>>` (add to the end of the file instead of overwriting it)
 * @param errFile   `2> file` / `2>> file`: write error messages to this file
 * @param appendErr true for `2>>`
 * @param errToOut  `2>&1`: error messages go wherever the normal output goes.
 *                  Simplification: bash cares about the order (`2>&1 > f` ≠ `> f 2>&1`), we don't.
 */
public record Command(
        List<Word> words,
        Word inFile,
        Word outFile, boolean appendOut,
        Word errFile, boolean appendErr,
        boolean errToOut) {
}

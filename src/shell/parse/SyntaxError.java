package shell.parse;

/** The line can't be understood, e.g. `echo "abc` (quote never closed) or `ls |` (nothing after the pipe). */
public class SyntaxError extends Exception {
    public SyntaxError(String message) {
        super(message);
    }
}

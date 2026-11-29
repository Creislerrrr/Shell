package shell.parse;

/**
 * One pipeline of a line, plus the condition under which it runs.
 * `make && ./app || echo failed` → [ALWAYS make], [IF_SUCCESS ./app], [IF_FAILURE echo failed].
 */
public record Step(Condition condition, Pipeline pipeline) {

    public enum Condition {
        /** first pipeline, or after `;` / `&` */
        ALWAYS,
        /** after `&&`: only if the previous one succeeded (exit code 0) */
        IF_SUCCESS,
        /** after `||`: only if the previous one failed */
        IF_FAILURE
    }
}

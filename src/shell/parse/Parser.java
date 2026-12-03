package shell.parse;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns an input line into {@link Step}s, in two phases:
 *
 * 1. tokenize: split the line into words and operators.
 *      echo "a  b" $HOME > out.txt && ls   →   [echo] [a  b] [$HOME] > [out.txt] && [ls]
 *    This is where quotes, backslashes, $VAR, ~ and # comments are handled.
 *
 * 2. parse: group the tokens: words + redirections → Command, Commands joined by | → Pipeline,
 *    Pipelines joined by ; && || & → Steps.
 */
public final class Parser {
    private Parser() { }

    /** The operators, longest first where one is the start of another (">>" before ">"). */
    private enum Op {
        ERR_TO_OUT("2>&1"), ERR_APPEND("2>>"), ERR_OUT("2>"),
        AND("&&"), OR("||"), APPEND(">>"),
        PIPE("|"), BACKGROUND("&"), SEMICOLON(";"), OUT(">"), IN("<");

        final String symbol;

        Op(String symbol) { this.symbol = symbol; }

        /** "2>…" only counts at the start of a word: in `echo a2>f` the 2 belongs to the word "a2". */
        boolean needsWordStart() { return symbol.startsWith("2"); }
    }

    /** A word (op == null) or an operator (word == null). start/end = position in the line. */
    private record Token(Word word, Op op, int start, int end) { }

    // ---------------------------------------------------------------- public API

    /** Parses a whole line. An empty line (or only a comment) gives an empty list. */
    public static List<Step> parse(String line) throws SyntaxError {
        return new StepReader(line, tokenize(line)).readAll();
    }

    /**
     * Whether the line can't be run yet because it goes on: an open quote, a \ at the end, or a | && || at the end.
     * Enter then starts a new line instead of running it (like bash's "> " prompt).
     */
    public static boolean incomplete(String line) {
        int backslashes = 0;
        for (int i = line.length() - 1; i >= 0 && line.charAt(i) == '\\'; i--) backslashes++;
        if (backslashes % 2 == 1) return true;
        try {
            List<Token> tokens = tokenize(line);
            if (tokens.isEmpty()) return false;
            Op last = tokens.getLast().op();
            return last == Op.PIPE || last == Op.AND || last == Op.OR;
        } catch (SyntaxError e) {
            return e.getMessage().startsWith("unclosed");
        }
    }

    /** Only the words of a text, operators are ignored. Used for alias values like `ls -la --color`. */
    public static List<Word> words(String text) throws SyntaxError {
        List<Word> words = new ArrayList<>();
        for (Token token : tokenize(text)) {
            if (token.word() != null) words.add(token.word());
        }
        return words;
    }

    // ---------------------------------------------------------------- phase 1: tokenize

    private static List<Token> tokenize(String line) throws SyntaxError {
        List<Token> tokens = new ArrayList<>();
        WordBuilder word = new WordBuilder();
        int i = 0;

        while (i < line.length()) {
            char c = line.charAt(i);

            if (c == '\n') { // a line break between commands works like ';' (pasted or typed after an open quote)
                word.finishInto(tokens, i);
                // …but not after | && || ; & or at the very start: `ls |⏎ wc` is one pipeline
                if (!tokens.isEmpty() && tokens.getLast().word() != null) tokens.add(new Token(null, Op.SEMICOLON, i, i + 1));
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                word.finishInto(tokens, i);
                i++;
                continue;
            }
            if (c == '\\' && i + 1 < line.length() && line.charAt(i + 1) == '\n') { // \ at a line's end: continues
                i += 2;
                continue;
            }
            if (c == '#' && word.isEmpty()) { // comment until the end of the line
                int end = line.indexOf('\n', i);
                i = end < 0 ? line.length() : end;
                continue;
            }

            Op op = operatorAt(line, i, word.isEmpty());
            if (op != null) {
                word.finishInto(tokens, i);
                tokens.add(new Token(null, op, i, i + op.symbol.length()));
                i += op.symbol.length();
                continue;
            }

            word.markStart(i);
            switch (c) {
                case '\'' -> { // single quotes: everything inside is literal, even $ and \
                    int close = line.indexOf('\'', i + 1);
                    if (close < 0) throw new SyntaxError("unclosed '");
                    word.append(line.substring(i + 1, close));
                    word.quoted = true;
                    i = close + 1;
                }
                case '"' -> i = readDoubleQuoted(line, i, word);
                case '\\' -> { // backslash: the next character is literal ("a\ b" is one word)
                    if (i + 1 < line.length()) {
                        word.append(line.charAt(i + 1));
                        i += 2;
                    } else {
                        word.append('\\');
                        i++;
                    }
                }
                case '$' -> i = readVariable(line, i, word);
                case '~' -> {
                    // only "~" or "~/…" at the start of a word means home (in "a~b" it's just a character)
                    boolean alone = i + 1 == line.length() || line.charAt(i + 1) == '/'
                            || Character.isWhitespace(line.charAt(i + 1));
                    if (word.isEmpty() && alone) word.addPart(new Word.Home());
                    else word.append('~');
                    i++;
                }
                default -> {
                    word.append(c);
                    i++;
                }
            }
        }
        word.finishInto(tokens, line.length());
        return tokens;
    }

    /** Which operator starts at position i, or null. */
    private static Op operatorAt(String line, int i, boolean atWordStart) {
        for (Op op : Op.values()) {
            if (op.needsWordStart() && !atWordStart) continue;
            if (line.startsWith(op.symbol, i)) return op;
        }
        return null;
    }

    /** Double quotes: spaces and operators are literal, but $VAR still works and \ escapes $ " \ `. */
    private static int readDoubleQuoted(String line, int open, WordBuilder word) throws SyntaxError {
        word.quoted = true;
        int i = open + 1;
        while (i < line.length()) {
            char c = line.charAt(i);
            if (c == '"') return i + 1;
            if (c == '\\' && i + 1 < line.length() && "$\"\\`".indexOf(line.charAt(i + 1)) >= 0) {
                word.append(line.charAt(i + 1));
                i += 2;
            } else if (c == '$') {
                i = readVariable(line, i, word);
            } else {
                word.append(c);
                i++;
            }
        }
        throw new SyntaxError("unclosed \"");
    }

    /** At a '$': reads $NAME, ${NAME}, $? or $$. A '$' followed by anything else is just a '$'. Returns the next index. */
    private static int readVariable(String line, int dollar, WordBuilder word) throws SyntaxError {
        int i = dollar + 1;
        if (i < line.length()) {
            char c = line.charAt(i);
            if (c == '?' || c == '$') {
                word.addPart(new Word.Variable(String.valueOf(c)));
                return i + 1;
            }
            if (c == '{') {
                int close = line.indexOf('}', i);
                if (close < 0) throw new SyntaxError("missing }");
                word.addPart(new Word.Variable(line.substring(i + 1, close)));
                return close + 1;
            }
            if (Character.isLetter(c) || c == '_') {
                int end = i;
                while (end < line.length() && (Character.isLetterOrDigit(line.charAt(end)) || line.charAt(end) == '_')) end++;
                word.addPart(new Word.Variable(line.substring(i, end)));
                return end;
            }
        }
        word.append('$');
        return i;
    }

    /** Collects the parts of the word that is currently being read. */
    private static final class WordBuilder {
        private final List<Word.Part> parts = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        boolean quoted;
        private int start = -1;

        void markStart(int i) { if (start < 0) start = i; }
        void append(char c) { text.append(c); }
        void append(String s) { text.append(s); }

        void addPart(Word.Part part) {
            flushText();
            parts.add(part);
        }

        boolean isEmpty() { return parts.isEmpty() && text.isEmpty() && !quoted; }

        /** If a word was being read, adds it as a token and starts a new one. */
        void finishInto(List<Token> tokens, int end) {
            if (isEmpty()) return;
            flushText();
            tokens.add(new Token(new Word(List.copyOf(parts), quoted), null, start, end));
            parts.clear();
            quoted = false;
            start = -1;
        }

        private void flushText() {
            if (!text.isEmpty()) {
                parts.add(new Word.Text(text.toString()));
                text.setLength(0);
            }
        }
    }

    // ---------------------------------------------------------------- phase 2: parse

    /** Reads the token list from left to right. */
    private static final class StepReader {
        private final String line;
        private final List<Token> tokens;
        private int pos = 0;

        StepReader(String line, List<Token> tokens) {
            this.line = line;
            this.tokens = tokens;
        }

        /** line := pipeline ( (; | && | || | &) pipeline )* [; | &] */
        List<Step> readAll() throws SyntaxError {
            List<Step> steps = new ArrayList<>();
            Step.Condition condition = Step.Condition.ALWAYS;

            while (pos < tokens.size()) {
                int firstToken = pos;
                List<Command> commands = new ArrayList<>();
                commands.add(readCommand());
                while (peek() == Op.PIPE) {
                    pos++;
                    commands.add(readCommand());
                }
                String text = line.substring(tokens.get(firstToken).start(), tokens.get(pos - 1).end()).trim();

                boolean background = false;
                Step.Condition next = Step.Condition.ALWAYS;
                if (pos < tokens.size()) {
                    Op op = tokens.get(pos).op(); // readCommand stopped, so this is an operator
                    switch (op) {
                        case SEMICOLON -> { }
                        case BACKGROUND -> background = true;
                        case AND -> next = Step.Condition.IF_SUCCESS;
                        case OR -> next = Step.Condition.IF_FAILURE;
                        default -> throw unexpected();
                    }
                    pos++;
                    if ((op == Op.AND || op == Op.OR) && pos == tokens.size()) {
                        throw new SyntaxError("nothing after " + op.symbol);
                    }
                }
                steps.add(new Step(condition, new Pipeline(commands, background, text)));
                condition = next;
            }
            return steps;
        }

        /** command := ( word | redirection )+ */
        private Command readCommand() throws SyntaxError {
            List<Word> words = new ArrayList<>();
            Word in = null, out = null, err = null;
            boolean appendOut = false, appendErr = false, errToOut = false;

            loop:
            while (pos < tokens.size()) {
                Token token = tokens.get(pos);
                if (token.word() != null) {
                    words.add(token.word());
                    pos++;
                    continue;
                }
                switch (token.op()) {
                    case IN -> in = fileAfter(token.op());
                    case OUT, APPEND -> {
                        appendOut = token.op() == Op.APPEND;
                        out = fileAfter(token.op());
                    }
                    case ERR_OUT, ERR_APPEND -> {
                        appendErr = token.op() == Op.ERR_APPEND;
                        err = fileAfter(token.op());
                    }
                    case ERR_TO_OUT -> {
                        errToOut = true;
                        pos++;
                    }
                    default -> { break loop; } // | ; && || & end the command
                }
            }
            if (words.isEmpty()) throw unexpected();
            return new Command(words, in, out, appendOut, err, appendErr, errToOut);
        }

        /** After > < 2> …: the next token must be the file name. */
        private Word fileAfter(Op op) throws SyntaxError {
            pos++;
            if (pos >= tokens.size() || tokens.get(pos).word() == null) {
                throw new SyntaxError("missing file name after " + op.symbol);
            }
            return tokens.get(pos++).word();
        }

        private Op peek() { return pos < tokens.size() ? tokens.get(pos).op() : null; }

        private SyntaxError unexpected() {
            return pos < tokens.size()
                    ? new SyntaxError("unexpected " + tokens.get(pos).op().symbol)
                    : new SyntaxError("unexpected end of line");
        }
    }
}

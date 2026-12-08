package etalii.lark;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * One of the unexpected-input errors (Lark's {@code UnexpectedInput}): {@link UnexpectedCharacters},
 * {@link UnexpectedToken} and {@link UnexpectedEOF}.
 */
public abstract class UnexpectedInput extends LarkException {

    /** The line of the error, or -1 at the end of the input. */
    public int line = -1;
    /** The column of the error, or -1 at the end of the input. */
    public int column = -1;
    /** The offset of the error in the text; null when unknown. */
    public Integer posInStream;
    /** The parser state at the error: the LALR parser's {@code ParserState}, or null. */
    public Object state;
    /** An interactive parser at the error, to resume from (LALR only); null when not available. */
    public InteractiveParser interactiveParser;
    /** The tokens before the error. */
    public List<Token> tokenHistory;
    Map<String, TerminalDef> terminalsByName;
    private String message;

    protected UnexpectedInput(String larkName) {
        super(larkName, "");
    }

    @Override
    public String getMessage() {
        return message;
    }

    protected void setMessage(String value) {
        message = value;
    }

    /** A string pinpointing the error in the text, with {@code span} characters of context (Lark's {@code get_context}). */
    public String getContext(String text, int span) {
        return context(text, posInStream == null ? 0 : posInStream, span);
    }

    /** A string pinpointing a position in the text, with {@code span} characters of context around it. */
    public static String context(String text, int pos, int span) {
        pos = Math.min(Math.max(pos, 0), text.length());
        int start = Math.max(pos - span, 0);
        int end = Math.min(pos + span, text.length());
        String beforeAll = text.substring(start, pos);
        String before = beforeAll.substring(beforeAll.lastIndexOf('\n') + 1);
        String afterAll = text.substring(pos, end);
        int newline = afterAll.indexOf('\n');
        String after = newline < 0 ? afterAll : afterAll.substring(0, newline);
        return before + after + "\n" + " ".repeat(Utils.codePointLength(Utils.expandTabs(before))) + "^\n";
    }

    /**
     * Finds what is wrong in the input by matching the error against example errors: given a parse function and (label,
     * malformed examples) pairs, the label of the example that matches the error best, or null (Lark's {@code match_examples}).
     */
    public String matchExamples(java.util.function.Function<String, Object> parseFn, Object[][] examples, boolean tokenTypeMatchFallback, boolean useAccepts) {
        if (state == null) {
            throw new IllegalStateException("Not supported for this exception");
        }
        String candidate = null;
        boolean isFallback = false;
        boolean hasCandidate = false;
        for (Object[] entry : examples) {
            String label = (String) entry[0];
            for (String malformed : (String[]) entry[1]) {
                try {
                    parseFn.apply(malformed);
                } catch (UnexpectedInput ut) {
                    if (!java.util.Objects.equals(ut.state, state)) {
                        continue;
                    }
                    if (useAccepts && this instanceof UnexpectedToken self && ut instanceof UnexpectedToken other
                            && !java.util.Objects.equals(other.accepts(), self.accepts())) {
                        continue;
                    }
                    Token mine = tokenOf(this);
                    Token theirs = tokenOf(ut);
                    if (mine != null && theirs != null) {
                        if (theirs.sameAs(mine)) {
                            return label;
                        }
                        if (tokenTypeMatchFallback && theirs.type.equals(mine.type) && !isFallback) {
                            candidate = label;
                            isFallback = true;
                            hasCandidate = true;
                        }
                    }
                    if (!hasCandidate) {
                        candidate = label;
                        hasCandidate = true;
                    }
                }
            }
        }
        return candidate;
    }

    private static Token tokenOf(UnexpectedInput e) {
        if (e instanceof UnexpectedToken t) {
            return t.token;
        }
        if (e instanceof UnexpectedEOF eof) {
            return eof.token;
        }
        return null;
    }

    static String formatExpected(List<String> expected, Map<String, TerminalDef> terminals) {
        List<String> names = expected.stream().map(name -> terminals != null && terminals.get(name) != null ? terminals.get(name).userRepr() : name).toList();
        return "Expected one of: \n\t* " + String.join("\n\t* ", names) + "\n";
    }

    static String history(List<Token> tokens) {
        return tokens.stream().map(Token::repr).collect(Collectors.joining(", "));
    }
}

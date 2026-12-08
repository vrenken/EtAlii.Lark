package etalii.lark;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The parser received a token that does not fit the grammar at that point (Lark's {@code UnexpectedToken}). */
public final class UnexpectedToken extends UnexpectedInput {

    /** The mismatched token. */
    public final Token token;
    /** The terminals that were expected, sorted. */
    public final List<String> expected;
    private Set<String> accepts;
    private boolean acceptsComputed;

    public UnexpectedToken(Token token, Collection<String> expected, Object state, Map<String, TerminalDef> terminalsByName) {
        super("UnexpectedToken");
        this.token = token;
        this.expected = Utils.sortedUnique(expected);
        this.line = token.line != null ? token.line : -1;
        this.column = token.column != null ? token.column : -1;
        this.posInStream = token.startPos;
        this.state = state;
        this.terminalsByName = terminalsByName;
    }

    /** The terminals that would have been accepted at this point (LALR only); null when not known. */
    public Set<String> accepts() {
        if (!acceptsComputed) {
            accepts = interactiveParser == null ? null : interactiveParser.accepts();
            acceptsComputed = interactiveParser != null;
        }
        return accepts;
    }

    /** Kept for callers that wrote the message again after a change; the message is always current. */
    public void refreshMessage() {
    }

    @Override
    public String getMessage() {
        Set<String> a = accepts();
        Collection<String> shown = a != null && !a.isEmpty() ? a : expected;
        String message = "Unexpected token " + token.repr() + " at line " + line + ", column " + column + ".\n" + formatExpected(List.copyOf(shown), terminalsByName);
        if (tokenHistory != null && !tokenHistory.isEmpty()) {
            message += "Previous tokens: [" + history(tokenHistory) + "]\n";
        }
        return message;
    }
}

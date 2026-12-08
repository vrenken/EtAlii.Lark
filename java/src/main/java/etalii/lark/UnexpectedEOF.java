package etalii.lark;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/** The input ended while the parser still expected a token (Lark's {@code UnexpectedEOF}). */
public final class UnexpectedEOF extends UnexpectedInput {

    /** The terminals that were expected, sorted. */
    public final List<String> expected;
    /** The token Lark gives an end-of-input error: {@code <EOF>}, empty. */
    public final Token token = new Token("<EOF>", "");

    public UnexpectedEOF(Collection<String> expected, Object state, Map<String, TerminalDef> terminalsByName) {
        super("UnexpectedEOF");
        this.expected = Utils.sortedUnique(expected);
        this.state = state;
        this.terminalsByName = terminalsByName;
        this.posInStream = -1;
        setMessage("Unexpected end-of-input. " + formatExpected(this.expected, terminalsByName));
    }
}

package etalii.lark;

import java.util.List;
import java.util.Map;

/** The lexer found no terminal that matches the text at its position (Lark's {@code UnexpectedCharacters}). */
public final class UnexpectedCharacters extends UnexpectedInput {

    /** The character that did not match. */
    public final String character;
    /** The terminals that were allowed at this point; null when not known. */
    public List<String> allowed;
    private final String context;

    public UnexpectedCharacters(String text, int pos, int line, int column, List<String> allowed, Object state, List<Token> tokenHistory,
            Map<String, TerminalDef> terminalsByName) {
        super("UnexpectedCharacters");
        int at = Math.min(pos, text.length());
        this.character = at < text.length() ? new String(Character.toChars(text.codePointAt(at))) : "";
        this.line = line;
        this.column = column;
        this.posInStream = pos;
        this.allowed = allowed;
        this.state = state;
        this.tokenHistory = tokenHistory;
        this.terminalsByName = terminalsByName;
        this.context = context(text, pos, 40);
        refreshMessage();
    }

    /** Writes the message again, after {@link #allowed} or the history changed. */
    public void refreshMessage() {
        String message = "No terminal matches '" + character + "' in the current parser context, at line " + line + " col " + column;
        message += "\n\n" + context;
        if (allowed != null && !allowed.isEmpty()) {
            message += formatExpected(allowed, terminalsByName);
        }
        if (tokenHistory != null && !tokenHistory.isEmpty()) {
            message += "\nPrevious tokens: " + history(tokenHistory) + "\n";
        }
        setMessage(message);
    }
}

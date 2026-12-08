package etalii.lark;

import java.util.Objects;

/** The state of the lexer as it scans a text (a lexer is made per grammar, a state per text). */
public final class LexerState {
    public TextSlice text;
    public final LineCounter lineCounter;
    public Token lastToken;
    private String matchText;

    public LexerState(TextSlice text, LineCounter lineCounter, Token lastToken) {
        if (lineCounter == null) {
            lineCounter = new LineCounter();
            if (text.start() > 0) {
                lineCounter.feed(new TextSlice(text.text(), 0, text.start()), true);
            }
        }
        if (!(text.start() <= lineCounter.charPos && lineCounter.charPos <= text.end())) {
            throw new IllegalArgumentException("LineCounter.charPos is out of bounds");
        }
        this.text = text;
        this.lineCounter = lineCounter;
        this.lastToken = lastToken;
    }

    public LexerState(TextSlice text) {
        this(text, null, null);
    }

    /** The string that regular expressions are matched against: the text up to the end of the slice. */
    String matchText() {
        if (matchText == null) {
            matchText = text.end() == text.text().length() ? text.text() : text.text().substring(0, text.end());
        }
        return matchText;
    }

    public LexerState copy() {
        LexerState copy = new LexerState(text, lineCounter.copy(), lastToken);
        copy.matchText = matchText;
        return copy;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LexerState s && text.equals(s.text) && lineCounter.equals(s.lineCounter) && Objects.equals(lastToken, s.lastToken);
    }

    @Override
    public int hashCode() {
        return Objects.hash(text.start(), text.end(), lineCounter);
    }
}

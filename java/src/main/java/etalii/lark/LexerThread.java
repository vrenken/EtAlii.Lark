package etalii.lark;

import java.util.Iterator;

/** Ties a lexer to a lexer state, for the parser. */
public class LexerThread {
    public final Lexer lexer;
    public final LexerState state;

    public LexerThread(Lexer lexer, LexerState state) {
        this.lexer = lexer;
        this.state = state;
    }

    public static LexerThread fromText(Lexer lexer, TextSlice text) {
        return new LexerThread(lexer, new LexerState(text));
    }

    public Iterator<Token> lex(Object parserState) {
        if (state == null) {
            throw new IllegalStateException("Cannot lex: No text assigned to lexer state");
        }
        return lexer.lex(state, parserState);
    }

    public LexerThread copy() {
        return new LexerThread(lexer, state == null ? null : state.copy());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LexerThread t && lexer == t.lexer && java.util.Objects.equals(state, t.state);
    }

    @Override
    public int hashCode() {
        return state == null ? 0 : state.hashCode();
    }
}

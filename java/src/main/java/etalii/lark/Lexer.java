package etalii.lark;

import java.util.Iterator;

/** A lexer: implement {@link #lex} to write a custom one. */
public interface Lexer {
    /** Lexes the text of the state; {@code parserState} is the parser's state, if any. */
    Iterator<Token> lex(LexerState lexerState, Object parserState);
}

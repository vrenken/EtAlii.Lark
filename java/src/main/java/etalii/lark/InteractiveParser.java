package etalii.lark;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Advanced control over an LALR parse and its error handling: feed tokens, look at the choices, copy the state, resume.
 */
public class InteractiveParser {
    final LalrParser.Core parser;
    public final ParserState parserState;
    public final LexerThread lexerThread;
    /** The result of the parse, once the end token was fed. */
    public Object result;

    InteractiveParser(LalrParser.Core parser, ParserState parserState, LexerThread lexerThread) {
        this.parser = parser;
        this.parserState = parserState;
        this.lexerThread = lexerThread;
    }

    /** Feeds a token to the parser and advances it, as if the lexer had given it. */
    public Object feedToken(Token token) {
        return parserState.feedToken(token, token.type.equals("$END"));
    }

    /** Reads the rest of the text through the lexer into the parser; does not feed the end token. */
    public List<Token> exhaustLexer() {
        List<Token> tokens = new ArrayList<>();
        Iterator<Token> it = lexerThread.lex(parserState);
        while (it.hasNext()) {
            Token token = it.next();
            tokens.add(token);
            result = feedToken(token);
        }
        return tokens;
    }

    /** Feeds the end token, at the position of {@code lastToken} when given. */
    public Object feedEof(Token lastToken) {
        Token eof = lastToken != null ? Token.newBorrowPos("$END", "", lastToken) : new Token("$END", "", 0, 1, 1, null, null, null);
        return feedToken(eof);
    }

    public Object feedEof() {
        return feedEof(null);
    }

    /** A parser with a state of its own. */
    public InteractiveParser copy(boolean deepCopyValues) {
        return new InteractiveParser(parser, parserState.copy(deepCopyValues), lexerThread.copy());
    }

    public InteractiveParser copy() {
        return copy(true);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof InteractiveParser p && parserState.equals(p.parserState) && lexerThread.equals(p.lexerThread);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parserState, lexerThread);
    }

    /** The token types the current state has an action for, with that action. */
    public Map<String, ParseTable.Action> choices() {
        return parserState.parseConf.parseTable.states.get(parserState.position());
    }

    /** The token types that move the parser into a new valid state. */
    public Set<String> accepts() {
        Set<String> accepts = new LinkedHashSet<>();
        ParseConf confNoCallbacks = parserState.parseConf.withoutCallbacks();
        for (String t : choices().keySet()) {
            if (!Utils.isUpper(t)) {
                continue;
            }
            ParserState state = parserState.copy(false);
            state.parseConf = confNoCallbacks;
            try {
                state.feedToken(new Token(t, ""), t.equals("$END"));
            } catch (UnexpectedToken e) {
                continue;
            }
            accepts.add(t);
        }
        return accepts;
    }

    /** Resumes automated parsing from the current state. */
    public Object resumeParse() {
        return parser.parseFromState(parserState, lexerThread.state == null ? null : lexerThread.state.lastToken);
    }

    /** Lark's {@code pretty}: the choices, one per line. */
    public String pretty() {
        List<String> lines = new ArrayList<>();
        lines.add("Parser choices:");
        choices().forEach((k, v) -> lines.add("\t- " + k + " -> " + v));
        lines.add("stack size: " + parserState.stateStack.size());
        return String.join("\n", lines);
    }
}

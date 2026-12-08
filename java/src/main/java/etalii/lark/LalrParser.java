package etalii.lark;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** The LALR(1) parser. */
public final class LalrParser {
    public final ParseTable parseTable;
    final Core parser;

    LalrParser(ParserConf parserConf, boolean debug, boolean strict) {
        LalrAnalyzer analysis = new LalrAnalyzer(parserConf, debug, strict);
        analysis.computeLalr();
        parseTable = analysis.parseTable;
        parser = new Core(parseTable, parserConf.callbacks, null);
    }

    LalrParser(ParseTable parseTable, Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks) {
        this.parseTable = parseTable;
        this.parser = new Core(parseTable, callbacks, null);
    }

    public InteractiveParser parseInteractive(LexerThread lexer, String start) {
        return parser.startInteractive(lexer, start);
    }

    public Object parse(LexerThread lexer, String start, Predicate<UnexpectedInput> onError) {
        try {
            return parser.parse(lexer, start);
        } catch (UnexpectedInput e0) {
            if (onError == null) {
                throw e0;
            }
            UnexpectedInput e = e0;
            while (true) {
                LexerState s = null;
                int p = 0;
                if (e instanceof UnexpectedCharacters) {
                    s = e.interactiveParser.lexerThread.state;
                    p = s.lineCounter.charPos;
                }
                if (!onError.test(e)) {
                    throw e;
                }
                if (e instanceof UnexpectedCharacters && s != null && p == s.lineCounter.charPos) {
                    String text = s.text.text();
                    s.lineCounter.feed(text.substring(p, p + Math.min(1, text.length() - p)), true);
                }
                try {
                    return e.interactiveParser.resumeParse();
                } catch (UnexpectedToken e2) {
                    if (e instanceof UnexpectedToken et && et.token.type.equals("$END") && e2.token.type.equals("$END")
                            && java.util.Objects.equals(e.interactiveParser, e2.interactiveParser)) {
                        throw e2;
                    }
                    e = e2;
                } catch (UnexpectedCharacters e2) {
                    e = e2;
                }
            }
        }
    }

    /** The parser loop. */
    static final class Core {
        final ParseTable parseTable;
        final Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks;
        final Map<String, UnaryOperator<Token>> tokenCallbacks;

        Core(ParseTable parseTable, Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks, Map<String, UnaryOperator<Token>> tokenCallbacks) {
            this.parseTable = parseTable;
            this.callbacks = callbacks;
            this.tokenCallbacks = tokenCallbacks;
        }

        private ParserState state(LexerThread lexer, String start, List<Integer> stateStack, List<Object> valueStack) {
            return new ParserState(new ParseConf(parseTable, callbacks, tokenCallbacks, start), lexer, stateStack, valueStack);
        }

        InteractiveParser startInteractive(LexerThread lexer, String start) {
            ParserState state = state(lexer, start, null, null);
            return new InteractiveParser(this, state, state.lexer);
        }

        Object parse(LexerThread lexer, String start) {
            return parseFromState(state(lexer, start, null, null), null);
        }

        Object parseFromState(ParserState state, Token lastToken) {
            try {
                Token token = lastToken;
                Iterator<Token> it = state.lexer.lex(state);
                while (it.hasNext()) {
                    Token t = it.next();
                    token = t;
                    state.feedToken(t, false);
                }
                Token endToken = token != null ? Token.newBorrowPos("$END", "", token) : new Token("$END", "", 0, 1, 1, null, null, null);
                return state.feedToken(endToken, true);
            } catch (UnexpectedInput e) {
                e.interactiveParser = new InteractiveParser(this, state, state.lexer);
                throw e;
            }
        }
    }
}

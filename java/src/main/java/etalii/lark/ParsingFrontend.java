package etalii.lark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Ties a lexer and the LALR parser together (Lark's {@code ParsingFrontend}). */
final class ParsingFrontend {
    final LexerConf lexerConf;
    final ParserConf parserConf;
    final LalrParser parser;
    final Lexer lexer;
    final Lexer rawLexer;

    ParsingFrontend(LexerConf lexerConf, ParserConf parserConf, boolean contextual, boolean debug, boolean strict, LalrParser parser) {
        this.lexerConf = lexerConf;
        this.parserConf = parserConf;
        this.parser = parser != null ? parser : new LalrParser(parserConf, debug, strict);
        if (contextual) {
            Map<Integer, Collection<String>> states = new LinkedHashMap<>();
            this.parser.parseTable.states.forEach((k, v) -> states.put(k, new ArrayList<>(v.keySet())));
            Collection<String> alwaysAccept = lexerConf.postLex != null ? lexerConf.postLex.alwaysAccept() : List.of();
            rawLexer = new ContextualLexer(lexerConf, states, alwaysAccept, null);
        } else {
            rawLexer = new BasicLexer(lexerConf);
        }
        PostLex postLex = lexerConf.postLex;
        lexer = postLex == null ? rawLexer : new Lexer() {
            @Override
            public Iterator<Token> lex(LexerState lexerState, Object parserState) {
                return postLex.process(rawLexer.lex(lexerState, parserState));
            }
        };
    }

    String verifyStart(String start) {
        if (start == null) {
            if (parserConf.start.size() > 1) {
                throw LarkException.configuration("Lark initialized with more than 1 possible start rule. Must specify which start rule to parse: "
                        + String.join(", ", parserConf.start));
            }
            return parserConf.start.get(0);
        }
        if (!parserConf.start.contains(start)) {
            List<String> quoted = new ArrayList<>();
            for (String s : parserConf.start) {
                quoted.add("'" + s + "'");
            }
            throw LarkException.configuration("Unknown start rule " + start + ". Must be one of [" + String.join(", ", quoted) + "]");
        }
        return start;
    }

    private LexerThread lexerThread(TextSlice text) {
        return text == null ? new LexerThread(lexer, null) : LexerThread.fromText(lexer, text);
    }

    Object parse(TextSlice text, String start, Predicate<UnexpectedInput> onError) {
        String chosen = verifyStart(start);
        return parser.parse(lexerThread(text), chosen, onError);
    }

    InteractiveParser parseInteractive(TextSlice text, String start) {
        String chosen = verifyStart(start);
        return parser.parseInteractive(lexerThread(text), chosen);
    }
}

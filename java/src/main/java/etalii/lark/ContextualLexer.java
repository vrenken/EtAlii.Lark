package etalii.lark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** A lexer that matches only the terminals the parser accepts in its current state (LALR only). */
public class ContextualLexer implements Lexer {
    final Map<Integer, BasicLexer> lexers = new HashMap<>();
    final BasicLexer rootLexer;

    public ContextualLexer(LexerConf conf, Map<Integer, ? extends Collection<String>> states, Collection<String> alwaysAccept,
            Function<LexerConf, BasicLexer> basicLexerFactory) {
        Function<LexerConf, BasicLexer> factory = basicLexerFactory == null ? BasicLexer::new : basicLexerFactory;
        Map<String, TerminalDef> terminalsByName = conf.terminalsByName();
        Collection<String> always = alwaysAccept == null ? List.of() : alwaysAccept;
        Map<String, BasicLexer> lexerByTokens = new HashMap<>();
        for (Map.Entry<Integer, ? extends Collection<String>> e : states.entrySet()) {
            List<String> sorted = new ArrayList<>(e.getValue());
            sorted.sort(Utils::compareStrings);
            String key = String.join("\u0001", sorted);
            BasicLexer lexer = lexerByTokens.get(key);
            if (lexer == null) {
                LinkedHashSet<String> all = new LinkedHashSet<>(e.getValue());
                all.addAll(conf.ignore);
                all.addAll(always);
                List<TerminalDef> terminals = new ArrayList<>();
                for (String n : all) {
                    TerminalDef t = terminalsByName.get(n);
                    if (t != null) {
                        terminals.add(t);
                    }
                }
                lexer = factory.apply(conf.withTerminals(terminals));
                lexerByTokens.put(key, lexer);
            }
            lexers.put(e.getKey(), lexer);
        }
        LexerConf rootConf = conf.withTerminals(conf.terminals());
        rootConf.skipValidation = true;
        rootLexer = factory.apply(rootConf);
    }

    @Override
    public Iterator<Token> lex(LexerState lexerState, Object parserState) {
        ParserState state = (ParserState) parserState;
        return new BasicLexer.TokenIterator(() -> next(lexerState, state));
    }

    private Token next(LexerState lexerState, ParserState state) {
        BasicLexer lexer = lexers.get(state.position());
        try {
            return lexer.nextToken(lexerState, state);
        } catch (UnexpectedCharacters e) {
            // The terminal may be defined, but not in the current context: test the input against every terminal for a nicer error.
            Token lastToken = lexerState.lastToken;
            Token rootToken;
            try {
                rootToken = rootLexer.nextToken(lexerState, state);
            } catch (UnexpectedCharacters ignored) {
                throw e;
            }
            if (rootToken == null) {
                throw e;
            }
            UnexpectedToken error = new UnexpectedToken(rootToken, e.allowed == null ? List.of() : e.allowed, state, rootLexer.terminalsByName());
            List<Token> history = new ArrayList<>();
            history.add(lastToken);
            error.tokenHistory = history;
            error.refreshMessage();
            throw error;
        }
    }
}

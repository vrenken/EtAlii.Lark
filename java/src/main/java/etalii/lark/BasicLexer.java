package etalii.lark;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;

/** A lexer that matches every terminal of the grammar, whatever the parser's state. */
public class BasicLexer implements Lexer {
    public final List<TerminalDef> terminals;
    public final Set<String> ignoreTypes;
    public final Set<String> newlineTypes;
    private final Map<String, TerminalDef> terminalsByName;
    private final Map<String, UnaryOperator<Token>> userCallbacks;
    private final int regexFlags;
    private Map<String, UnaryOperator<Token>> callback = new LinkedHashMap<>();
    private Scanner scanner;

    public BasicLexer(LexerConf conf) {
        List<TerminalDef> list = new ArrayList<>(conf.terminals());
        if (!conf.skipValidation) {
            for (TerminalDef t : list) {
                String regexp = t.pattern.toRegexp();
                try {
                    PyRegex.compile(regexp, conf.regexFlags);
                } catch (IllegalArgumentException e) {
                    throw LarkException.lex("Cannot compile token " + t.name + ": " + t.pattern);
                }
                if (t.pattern.minWidth() == 0) {
                    throw LarkException.lex("Lexer does not allow zero-width terminals. (" + t.name + ": " + t.pattern + ")");
                }
            }
            Set<String> names = new HashSet<>();
            for (TerminalDef t : list) {
                names.add(t.name);
            }
            List<String> missing = new ArrayList<>();
            for (String i : conf.ignore) {
                if (!names.contains(i)) {
                    missing.add(Utils.repr(i));
                }
            }
            if (!missing.isEmpty()) {
                throw LarkException.lex("Ignore terminals are not defined: {" + String.join(", ", missing) + "}");
            }
            if (conf.strict) {
                RegexCollisions.check(list, conf.regexFlags, true);
            }
        }
        newlineTypes = new HashSet<>();
        for (TerminalDef t : list) {
            if (regexpHasNewline(t.pattern.toRegexp())) {
                newlineTypes.add(t.name);
            }
        }
        ignoreTypes = new LinkedHashSet<>(conf.ignore);
        list.sort(Comparator.<TerminalDef>comparingInt(t -> -t.priority)
                .thenComparing((a, b) -> Long.compare(b.pattern.maxWidth(), a.pattern.maxWidth()))
                .thenComparing((a, b) -> Integer.compare(b.pattern.value().length(), a.pattern.value().length()))
                .thenComparing((a, b) -> Utils.compareStrings(a.name, b.name)));
        terminals = list;
        userCallbacks = conf.callbacks;
        regexFlags = conf.regexFlags;
        terminalsByName = conf.terminalsByName();
    }

    public Map<String, TerminalDef> terminalsByName() {
        return terminalsByName;
    }

    /** The terminal callbacks, including those that tell keywords out of a pattern's matches. */
    Map<String, UnaryOperator<Token>> callbacks() {
        scanner();
        return callback;
    }

    static boolean regexpHasNewline(String r) {
        return r.contains("\n") || r.contains("\\n") || r.contains("\\s") || r.contains("[^") || (r.contains("(?s") && r.contains("."));
    }

    synchronized Scanner scanner() {
        if (scanner == null) {
            List<TerminalDef> kept = createUnless();
            for (Map.Entry<String, UnaryOperator<Token>> e : userCallbacks.entrySet()) {
                String type = e.getKey();
                UnaryOperator<Token> f = e.getValue();
                UnaryOperator<Token> existing = callback.get(type);
                if (existing != null) {
                    callback.put(type, token -> {
                        Token t2 = existing.apply(token);
                        return t2.type.equals(type) ? f.apply(token) : t2;
                    });
                } else {
                    callback.put(type, f);
                }
            }
            scanner = new Scanner(kept, regexFlags);
        }
        return scanner;
    }

    private List<TerminalDef> createUnless() {
        List<TerminalDef> strs = new ArrayList<>();
        for (TerminalDef t : terminals) {
            if (t.pattern instanceof LarkPattern.Str) {
                strs.add(t);
            }
        }
        Set<TerminalDef> embeddedStrs = new HashSet<>();
        Map<String, UnaryOperator<Token>> result = new LinkedHashMap<>();
        for (TerminalDef retok : terminals) {
            if (!(retok.pattern instanceof LarkPattern.Re)) {
                continue;
            }
            List<TerminalDef> unless = new ArrayList<>();
            for (TerminalDef strtok : strs) {
                if (strtok.priority != retok.priority) {
                    continue;
                }
                String s = strtok.pattern.value();
                Matcher m = PyRegex.matchStart(retok.pattern.toRegexp(), s, regexFlags);
                if (m != null && m.group().equals(s)) {
                    unless.add(strtok);
                    boolean all = true;
                    for (char f : strtok.pattern.flags().toCharArray()) {
                        if (retok.pattern.flags().indexOf(f) < 0) {
                            all = false;
                        }
                    }
                    if (all) {
                        embeddedStrs.add(strtok);
                    }
                }
            }
            if (!unless.isEmpty()) {
                Scanner s = new Scanner(unless, regexFlags);
                result.put(retok.name, t -> {
                    String res = s.fullMatch(t.value);
                    if (res != null) {
                        t.type = res;
                    }
                    return t;
                });
            }
        }
        callback = result;
        List<TerminalDef> kept = new ArrayList<>();
        for (TerminalDef t : terminals) {
            if (!embeddedStrs.contains(t)) {
                kept.add(t);
            }
        }
        return kept;
    }

    /** The next token, or null at the end of the input. */
    public Token nextToken(LexerState lexState, Object parserState) {
        LineCounter lineCtr = lexState.lineCounter;
        Scanner scanner = scanner();
        while (lineCtr.charPos < lexState.text.end()) {
            Scanner.Match res = scanner.match(lexState.matchText(), lineCtr.charPos);
            if (res == null) {
                List<String> allowed = new ArrayList<>();
                for (String t : scanner.allowedTypes) {
                    if (!ignoreTypes.contains(t)) {
                        allowed.add(t);
                    }
                }
                if (allowed.isEmpty()) {
                    allowed.add("<END-OF-FILE>");
                }
                throw new UnexpectedCharacters(lexState.text.text(), lineCtr.charPos, lineCtr.line, lineCtr.column, Utils.sortedUnique(allowed), parserState,
                        lexState.lastToken == null ? null : List.of(lexState.lastToken), terminalsByName);
            }
            String value = res.value();
            String type = res.type();
            boolean ignored = ignoreTypes.contains(type);
            Token t = null;
            if (!ignored || callback.containsKey(type)) {
                t = new Token(type, value, lineCtr.charPos, lineCtr.line, lineCtr.column, null, null, null);
            }
            lineCtr.feed(value, newlineTypes.contains(type));
            if (t != null) {
                t.endLine = lineCtr.line;
                t.endColumn = lineCtr.column;
                t.endPos = lineCtr.charPos;
                UnaryOperator<Token> cb = callback.get(t.type);
                if (cb != null) {
                    t = cb.apply(t);
                }
                if (!ignored) {
                    if (t == null) {
                        throw LarkException.lex("Callbacks must return a token (returned None)");
                    }
                    lexState.lastToken = t;
                    return t;
                }
            }
        }
        return null;
    }

    @Override
    public Iterator<Token> lex(LexerState state, Object parserState) {
        return new TokenIterator(() -> nextToken(state, parserState));
    }

    /** An iterator over the tokens a supplier gives until it gives null. */
    static final class TokenIterator implements Iterator<Token> {
        private final java.util.function.Supplier<Token> next;
        private Token pending;
        private boolean done;

        TokenIterator(java.util.function.Supplier<Token> next) {
            this.next = next;
        }

        @Override
        public boolean hasNext() {
            if (pending == null && !done) {
                pending = next.get();
                if (pending == null) {
                    done = true;
                }
            }
            return pending != null;
        }

        @Override
        public Token next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            Token t = pending;
            pending = null;
            return t;
        }
    }
}

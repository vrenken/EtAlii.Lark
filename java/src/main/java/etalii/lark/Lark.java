package etalii.lark;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * A parser built from a Lark grammar: the main interface of the package. Only the LALR(1) parser, with the basic or
 * contextual lexer, is ported.
 */
public final class Lark {
    public final LarkOptions options;
    public final String sourcePath;
    public final Grammar grammar;
    public final List<TerminalDef> terminals;
    public final List<Rule> rules;
    public final List<String> ignoreTokens;
    public final LexerConf lexerConf;
    private final Map<String, TerminalDef> terminalsDict = new LinkedHashMap<>();
    private final ParsingFrontend frontend;

    public Lark(String grammarText, LarkOptions options) {
        this.options = options == null ? new LarkOptions() : options.copy();
        this.options.validate();
        this.sourcePath = this.options.sourcePath != null ? this.options.sourcePath : "<string>";
        this.grammar = GrammarBuilder.load(grammarText, sourcePath, this.options.importPaths, this.options.keepAllTokens);
        Set<String> terminalsToKeep = this.options.postLex != null ? new HashSet<>(this.options.postLex.alwaysAccept()) : Set.of();
        Grammar.Compiled compiled = grammar.compile(this.options.start, terminalsToKeep);
        terminals = compiled.terminals();
        rules = compiled.rules();
        ignoreTokens = compiled.ignore();
        if (this.options.editTerminals != null) {
            terminals.forEach(this.options.editTerminals);
        }
        for (TerminalDef t : terminals) {
            terminalsDict.put(t.name, t);
        }
        if (this.options.priority == LarkOptions.PriorityMode.INVERT) {
            for (Rule rule : rules) {
                if (rule.options.priority != null) {
                    rule.options.priority = -rule.options.priority;
                }
            }
            for (TerminalDef t : terminals) {
                t.priority = -t.priority;
            }
        } else if (this.options.priority == LarkOptions.PriorityMode.NONE) {
            for (Rule rule : rules) {
                rule.options.priority = null;
            }
            for (TerminalDef t : terminals) {
                t.priority = 0;
            }
        }
        lexerConf = lexerConf(this.options);
        frontend = buildFrontend(null);
    }

    public Lark(String grammarText) {
        this(grammarText, null);
    }

    /** A parser for the same grammar with other lexer callbacks and post-lexer; the grammar and its table are not built again. */
    private Lark(Lark built, LarkOptions options) {
        this.options = options;
        this.sourcePath = built.sourcePath;
        this.grammar = built.grammar;
        this.terminals = built.terminals;
        this.rules = built.rules;
        this.ignoreTokens = built.ignoreTokens;
        this.terminalsDict.putAll(built.terminalsDict);
        this.lexerConf = lexerConf(options);
        this.lexerConf.skipValidation = true;
        this.frontend = buildFrontend(built.frontend.parser.parseTable);
    }

    /**
     * The same parser with other lexer callbacks, post-lexer and position propagation, without building the grammar or
     * its table again. EtAlii.Lark for .NET does this by saving and loading the parser.
     */
    public Lark with(Map<String, UnaryOperator<Token>> lexerCallbacks, PostLex postLex, boolean propagatePositions) {
        LarkOptions copy = options.copy();
        copy.lexerCallbacks = new LinkedHashMap<>(lexerCallbacks == null ? Map.of() : lexerCallbacks);
        copy.postLex = postLex;
        copy.propagatePositions = propagatePositions;
        return new Lark(this, copy);
    }

    /** Reads a grammar file; its imports are read beside it. */
    public static Lark open(Path grammarFile, LarkOptions options) {
        try {
            String text = Files.readString(grammarFile, StandardCharsets.UTF_8);
            LarkOptions copy = options == null ? new LarkOptions() : options.copy();
            if (copy.sourcePath == null) {
                copy.sourcePath = grammarFile.toString();
            }
            return new Lark(text, copy);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private LexerConf lexerConf(LarkOptions o) {
        return new LexerConf(terminals, ignoreTokens, o.postLex, o.lexerCallbacks, o.regexFlags, false, o.strict);
    }

    private ParsingFrontend buildFrontend(ParseTable table) {
        Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks = new ParseTreeBuilder(rules, options.propagatePositions || options.propagatePositionsFilter != null,
                options.propagatePositionsFilter, options.maybePlaceholders).createCallback();
        ParserConf parserConf = new ParserConf(rules, callbacks, options.start);
        LalrParser parser = table == null ? null : new LalrParser(table, callbacks);
        return new ParsingFrontend(lexerConf, parserConf, options.lexer == LarkOptions.LexerKind.CONTEXTUAL, options.debug, options.strict, parser);
    }

    /** The parse table of the LALR(1) parser. */
    public ParseTable parseTable() {
        return frontend.parser.parseTable;
    }

    public TerminalDef getTerminal(String name) {
        return terminalsDict.get(name);
    }

    /** Lexes the text with the basic lexer (lexer-only use); {@code dontIgnore} keeps the ignored tokens. */
    public Iterator<Token> lex(TextSlice text, boolean dontIgnore) {
        LexerConf conf = lexerConf;
        if (dontIgnore) {
            conf = conf.copy();
            conf.ignore = List.of();
        }
        Iterator<Token> stream = LexerThread.fromText(new BasicLexer(conf), text).lex(null);
        return options.postLex != null ? options.postLex.process(stream) : stream;
    }

    public Iterator<Token> lex(String text) {
        return lex(TextSlice.of(text), false);
    }

    /** Parses the text; {@code start} may be null when the parser has one start rule. */
    public Object parseObject(TextSlice text, String start, Predicate<UnexpectedInput> onError) {
        return frontend.parse(text, start, onError);
    }

    public Tree parse(TextSlice text, String start, Predicate<UnexpectedInput> onError) {
        Object result = parseObject(text, start, onError);
        if (result instanceof Tree tree) {
            return tree;
        }
        throw new ClassCastException("The parse result is a " + (result == null ? "null" : result.getClass().getSimpleName()) + ", not a Tree.");
    }

    public Tree parse(String text, String start) {
        return parse(TextSlice.of(text), start, null);
    }

    public Tree parse(String text) {
        return parse(text, null);
    }

    /** An interactive parser at the start of the text. */
    public InteractiveParser parseInteractive(TextSlice text, String start) {
        return frontend.parseInteractive(text, start);
    }

    public InteractiveParser parseInteractive(String text, String start) {
        return parseInteractive(TextSlice.of(text), start);
    }

    /** The terminals of the parser's lexer, by name. */
    public Map<String, TerminalDef> terminalsByName() {
        return terminalsDict;
    }

    /** The start rules. */
    public Collection<String> startRules() {
        return options.start;
    }

    @Override
    public String toString() {
        return "Lark(open(" + Utils.repr(sourcePath) + "), parser=lalr, lexer=" + options.lexer.name().toLowerCase(java.util.Locale.ROOT) + ", ...)";
    }
}

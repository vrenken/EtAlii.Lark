package etalii.lark;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The parser of Lark grammars (the meta-grammar), on the LALR parser and the basic lexer. */
final class MetaGrammar {
    private MetaGrammar() {
    }

    static final String[][] TERMINALS = {
        {"_LPAR", "\\("},
        {"_RPAR", "\\)"},
        {"_LBRA", "\\["},
        {"_RBRA", "\\]"},
        {"_LBRACE", "\\{"},
        {"_RBRACE", "\\}"},
        {"OP", "[+*]|[?](?![a-z_])"},
        {"_COLON", ":"},
        {"_COMMA", ","},
        {"_OR", "\\|"},
        {"_DOT", "\\.(?!\\.)"},
        {"_DOTDOT", "\\.\\."},
        {"TILDE", "~"},
        {"RULE_MODIFIERS", "(!|![?]?|[?]!?)(?=[_a-z])"},
        {"RULE", "_?[a-z][_a-z0-9]*"},
        {"TERMINAL", "_?[A-Z][_A-Z0-9]*"},
        {"STRING", "\"(\\\\\"|\\\\\\\\|[^\"\\n])*?\"i?"},
        {"REGEXP", "/(?!/)(\\\\/|\\\\\\\\|[^/])*?/[imslux]*"},
        {"_NL", "(\\r?\\n)+\\s*"},
        {"_NL_OR", "(\\r?\\n)+\\s*\\|"},
        {"WS", "[ \\t]+"},
        {"COMMENT", "\\s*//[^\\n]*|\\s*#[^\\n]*"},
        {"BACKSLASH", "\\\\[ ]*\\n"},
        {"_TO", "->"},
        {"_IGNORE", "%ignore"},
        {"_OVERRIDE", "%override"},
        {"_DECLARE", "%declare"},
        {"_EXTEND", "%extend"},
        {"_IMPORT", "%import"},
        {"NUMBER", "[+-]?\\d+"},
    };

    static final Object[][] RULES = {
        {"start", new String[] {"_list"}},
        {"_list", new String[] {"_item", "_list _item"}},
        {"_item", new String[] {"rule", "term", "ignore", "import", "declare", "override", "extend", "_NL"}},
        {"rule", new String[] {"rule_modifiers RULE template_params priority _COLON expansions _NL"}},
        {"rule_modifiers", new String[] {"RULE_MODIFIERS", ""}},
        {"priority", new String[] {"_DOT NUMBER", ""}},
        {"template_params", new String[] {"_LBRACE _template_params _RBRACE", ""}},
        {"_template_params", new String[] {"RULE", "_template_params _COMMA RULE"}},
        {"expansions", new String[] {"_expansions"}},
        {"_expansions", new String[] {"alias", "_expansions _OR alias", "_expansions _NL_OR alias"}},
        {"?alias", new String[] {"expansion _TO nonterminal", "expansion"}},
        {"expansion", new String[] {"_expansion"}},
        {"_expansion", new String[] {"", "_expansion expr"}},
        {"?expr", new String[] {"atom", "atom OP", "atom TILDE NUMBER", "atom TILDE NUMBER _DOTDOT NUMBER"}},
        {"?atom", new String[] {"_LPAR expansions _RPAR", "maybe", "value"}},
        {"value", new String[] {"terminal", "nonterminal", "literal", "range", "template_usage"}},
        {"terminal", new String[] {"TERMINAL"}},
        {"nonterminal", new String[] {"RULE"}},
        {"?name", new String[] {"RULE", "TERMINAL"}},
        {"?symbol", new String[] {"terminal", "nonterminal"}},
        {"maybe", new String[] {"_LBRA expansions _RBRA"}},
        {"range", new String[] {"STRING _DOTDOT STRING"}},
        {"template_usage", new String[] {"nonterminal _LBRACE _template_args _RBRACE"}},
        {"_template_args", new String[] {"value", "_template_args _COMMA value"}},
        {"term", new String[] {"TERMINAL _COLON expansions _NL", "TERMINAL _DOT NUMBER _COLON expansions _NL"}},
        {"override", new String[] {"_OVERRIDE rule", "_OVERRIDE term"}},
        {"extend", new String[] {"_EXTEND rule", "_EXTEND term"}},
        {"ignore", new String[] {"_IGNORE expansions _NL"}},
        {"declare", new String[] {"_DECLARE _declare_args _NL"}},
        {"import", new String[] {"_IMPORT _import_path _NL", "_IMPORT _import_path _LPAR name_list _RPAR _NL", "_IMPORT _import_path _TO name _NL"}},
        {"_import_path", new String[] {"import_lib", "import_rel"}},
        {"import_lib", new String[] {"_import_args"}},
        {"import_rel", new String[] {"_DOT _import_args"}},
        {"_import_args", new String[] {"name", "_import_args _DOT name"}},
        {"name_list", new String[] {"_name_list"}},
        {"_name_list", new String[] {"name", "_name_list _COMMA name"}},
        {"_declare_args", new String[] {"symbol", "_declare_args symbol"}},
        {"literal", new String[] {"REGEXP", "STRING"}},
    };

    /** The example errors that make friendly grammar error messages (Lark's {@code GRAMMAR_ERRORS}). */
    static final Object[][] GRAMMAR_ERRORS = {
        {"Incorrect type of value", new String[] {"a: 1\n"}},
        {"Unclosed parenthesis", new String[] {"a: (\n"}},
        {"Unmatched closing parenthesis", new String[] {"a: )\n", "a: [)\n", "a: (]\n"}},
        {"Expecting rule or terminal definition (missing colon)", new String[] {"a\n", "A\n", "a->\n", "A->\n", "a A\n"}},
        {"Illegal name for rules or terminals", new String[] {"Aa:\n"}},
        {"Alias expects lowercase name", new String[] {"a: -> \"a\"\n"}},
        {"Unexpected colon", new String[] {"a::\n", "a: b:\n", "a: B:\n", "a: \"a\":\n"}},
        {"Misplaced operator", new String[] {"a: b??", "a: b(?)", "a:+\n", "a:?\n", "a:*\n", "a:|*\n"}},
        {"Expecting option (\"|\") or a new rule or terminal definition", new String[] {"a:a\n()\n"}},
        {"Terminal names cannot contain dots", new String[] {"A.B\n"}},
        {"Expecting rule or terminal definition", new String[] {"\"a\"\n"}},
        {"%import expects a name", new String[] {"%import \"a\"\n"}},
        {"%ignore expects a value", new String[] {"%ignore %import\n"}},
    };

    private static final class Holder {
        static final ParsingFrontend PARSER = create();
    }

    private static Symbol symbolFromStrCase(String s) {
        return Utils.isUpper(s) ? new Symbol(s, true, s.startsWith("_")) : Symbol.rule(s);
    }

    private static ParsingFrontend create() {
        List<TerminalDef> terminals = new ArrayList<>();
        for (String[] t : TERMINALS) {
            terminals.add(new TerminalDef(t[0], new LarkPattern.Re(t[1])));
        }
        List<Rule> rules = new ArrayList<>();
        for (Object[] r : RULES) {
            String name = (String) r[0];
            String[] expansions = (String[]) r[1];
            RuleOptions options = new RuleOptions(false, name.startsWith("?"), null, null, null);
            Symbol origin = Symbol.rule(name.replaceFirst("^\\?+", ""));
            for (int i = 0; i < expansions.length; i++) {
                List<Symbol> expansion = new ArrayList<>();
                for (String part : expansions[i].split(" ")) {
                    if (!part.isEmpty()) {
                        expansion.add(symbolFromStrCase(part));
                    }
                }
                rules.add(new Rule(origin, expansion, i, null, options));
            }
        }
        Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks = new ParseTreeBuilder(rules, false, null, false).createCallback();
        LexerConf lexerConf = new LexerConf(terminals, List.of("WS", "COMMENT", "BACKSLASH"), null, null, 0, false, false);
        ParserConf parserConf = new ParserConf(rules, callbacks, List.of("start"));
        return new ParsingFrontend(lexerConf, parserConf, false, false, false, null);
    }

    static Object parse(String text, String start) {
        return Holder.PARSER.parse(TextSlice.of(text), start, null);
    }

    static String translateParserException(UnexpectedToken e) {
        String error = e.matchExamples(s -> parse(s, null), GRAMMAR_ERRORS, false, true);
        if (error != null) {
            return error;
        }
        if (e.expected.contains("STRING")) {
            return "Expecting a value";
        }
        return null;
    }

    static Tree parseGrammar(String text, String name) {
        Tree tree;
        try {
            tree = (Tree) parse(text + "\n", "start");
        } catch (UnexpectedCharacters e) {
            String context = e.getContext(text, 40);
            throw LarkException.grammar("Unexpected input at line " + e.line + " column " + e.column + " in " + name + ": \n\n" + context);
        } catch (UnexpectedToken e) {
            String context = e.getContext(text, 40);
            String error = translateParserException(e);
            if (error != null) {
                throw LarkException.grammar(error + ", at line " + e.line + " column " + e.column + "\n\n" + context);
            }
            throw e;
        }
        return GrammarTransforms.prepareGrammar(tree);
    }
}

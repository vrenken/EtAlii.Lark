package etalii.lark;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** The tree transformations used while a grammar is loaded and compiled. */
final class GrammarTransforms {
    private static final String RE_FLAGS = "imslux";

    private GrammarTransforms() {
    }

    record NewRule(String name, Tree tree, RuleOptions options) {
    }

    record Expansion(List<Symbol> symbols, String alias) {
    }

    /** A key with the structural equality of grammar trees. */
    static final class NodeKey {
        final Object value;
        private final int hash;

        NodeKey(Object value) {
            this.value = value;
            this.hash = Tree.nodeHash(value);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof NodeKey k && Tree.nodesEqual(value, k.value);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** A deep copy of the trees of a definition; leaves are shared (Lark's {@code nr_deepcopy_tree}). */
    static Tree copyTrees(Tree t) {
        List<Object> children = new ArrayList<>(t.children.size());
        for (Object c : t.children) {
            children.add(c instanceof Tree ct ? copyTrees(ct) : c);
        }
        return new Tree(t.data, children);
    }

    /** A deep copy that copies symbols and tokens too. */
    static Tree deepCopy(Tree t) {
        List<Object> children = new ArrayList<>(t.children.size());
        for (Object c : t.children) {
            if (c instanceof Tree ct) {
                children.add(deepCopy(ct));
            } else if (c instanceof Symbol s && s != Symbol.EMPTY) {
                children.add(new Symbol(s.name(), s.isTerm(), s.filterOut));
            } else if (c instanceof Token tok) {
                children.add(tok.copy());
            } else {
                children.add(c);
            }
        }
        return new Tree(t.data, children);
    }

    /** Lark's {@code Transformer_InPlace}: bottom-up, each subtree replaced by what {@code call} gives for it. */
    static Object inPlace(Tree tree, Function<Tree, Object> call) {
        for (Tree subtree : tree.iterSubtrees()) {
            List<Object> newChildren = new ArrayList<>(subtree.children.size());
            for (Object c : subtree.children) {
                newChildren.add(c instanceof Tree ct ? call.apply(ct) : c);
            }
            subtree.children = newChildren;
        }
        return call.apply(tree);
    }

    /** Makes symbols of the {@code terminal} and {@code nonterminal} nodes of a parsed grammar. */
    static Tree prepareGrammar(Tree tree) {
        return (Tree) inPlace(tree, t -> switch (t.data) {
            case "terminal" -> {
                String name = t.children.get(0).toString();
                yield new Symbol(name, true, name.startsWith("_"));
            }
            case "nonterminal" -> Symbol.rule(((Token) t.children.get(0)).value);
            default -> t;
        });
    }

    /** Makes patterns of literals and ranges. */
    static Object prepareLiterals(Tree tree) {
        return inPlace(tree, t -> {
            switch (t.data) {
                case "literal":
                    return new Tree("pattern", new ArrayList<>(List.of(literalToPattern((Token) t.children.get(0)))));
                case "range": {
                    Token start = (Token) t.children.get(0);
                    Token end = (Token) t.children.get(1);
                    String s = start.value.substring(1, start.value.length() - 1);
                    String e = end.value.substring(1, end.value.length() - 1);
                    String sv = EvalEscaping.eval(s);
                    String ev = EvalEscaping.eval(e);
                    if (sv.codePointCount(0, sv.length()) != 1 || ev.codePointCount(0, ev.length()) != 1) {
                        throw LarkException.grammar("Range bounds must be single characters (" + start + ".." + end + ")");
                    }
                    // Java's regular expressions match a code point beyond the BMP as one character, as Python does.
                    return new Tree("pattern", new ArrayList<>(List.of(new LarkPattern.Re("[" + s + "-" + e + "]"))));
                }
                default:
                    return t;
            }
        });
    }

    static Object validateSymbols(Tree tree) {
        return inPlace(tree, t -> {
            if (!t.data.equals("value")) {
                return t;
            }
            if (t.children.size() != 1) {
                throw new IllegalStateException("Unexpected value " + t);
            }
            Object v = t.children.get(0);
            if (!(v instanceof Tree || v instanceof Symbol)) {
                throw new IllegalStateException("Unexpected value " + v);
            }
            return v;
        });
    }

    static LarkPattern literalToPattern(Token literal) {
        String v = literal.value;
        int flagStart = Math.max(v.lastIndexOf('/'), v.lastIndexOf('"')) + 1;
        if (flagStart <= 0) {
            throw new IllegalStateException("Bad literal");
        }
        String flags = v.substring(flagStart);
        for (char f : flags.toCharArray()) {
            if (RE_FLAGS.indexOf(f) < 0) {
                throw new IllegalStateException("Bad flags");
            }
        }
        if (literal.type.equals("STRING") && v.contains("\n")) {
            throw LarkException.grammar("You cannot put newlines in string literals");
        }
        if (literal.type.equals("REGEXP") && v.contains("\n") && !flags.contains("x")) {
            throw LarkException.grammar("You can only use newlines in regular expressions with the `x` (verbose) flag");
        }
        v = v.substring(0, flagStart);
        String x = v.substring(1, v.length() - 1);
        String s = EvalEscaping.eval(x);
        if (s.isEmpty()) {
            throw LarkException.grammar("Empty terminals are not allowed (" + literal + ")");
        }
        if (literal.type.equals("STRING")) {
            return new LarkPattern.Str(s.replace("\\\\", "\\"), flags, literal.value);
        }
        if (literal.type.equals("REGEXP")) {
            return new LarkPattern.Re(s, flags, literal.value);
        }
        throw new IllegalStateException("Invariant failed: literal.type not in [\"STRING\", \"REGEXP\"]");
    }

    /** Makes one pattern of a terminal's tree (Lark's {@code TerminalTreeToPattern}, without recursion). */
    static LarkPattern terminalTreeToPattern(Object root) {
        List<Object> revPostfix = new ArrayList<>();
        Deque<Object> q = new ArrayDeque<>();
        q.push(root == null ? NULL : root);
        while (!q.isEmpty()) {
            Object t = q.pop();
            revPostfix.add(t);
            if (t instanceof Tree tt) {
                for (Object c : tt.children) {
                    q.push(c == null ? NULL : c);
                }
            }
        }
        List<Object> stack = new ArrayList<>();
        for (int i = revPostfix.size() - 1; i >= 0; i--) {
            Object x = revPostfix.get(i);
            if (x instanceof Tree xt) {
                int size = xt.children.size();
                List<Object> tail = stack.subList(stack.size() - size, stack.size());
                List<Object> args = new ArrayList<>(tail);
                tail.clear();
                stack.add(terminalNode(xt.data, args));
            } else {
                stack.add(x);
            }
        }
        if (stack.size() != 1) {
            throw new IllegalStateException("Bad terminal tree");
        }
        Object result = stack.get(0);
        if (result instanceof LarkPattern p) {
            return p;
        }
        throw LarkException.grammar("Invalid terminal definition: " + Tree.reprNode(result));
    }

    private static final Object NULL = new Object();

    private static Object terminalNode(String data, List<Object> args) {
        switch (data) {
            case "pattern":
                return args.get(0);
            case "expansion": {
                if (args.isEmpty()) {
                    return new LarkPattern.Str("");
                }
                if (args.size() == 1) {
                    return args.get(0);
                }
                StringBuilder sb = new StringBuilder();
                for (Object a : args) {
                    sb.append(((LarkPattern) a).toRegexp());
                }
                return new LarkPattern.Re(sb.toString());
            }
            case "expansions": {
                List<LarkPattern> exps = new ArrayList<>();
                for (Object a : args) {
                    exps.add((LarkPattern) a);
                }
                if (exps.size() == 1) {
                    return exps.get(0);
                }
                exps.sort(Comparator.<LarkPattern>comparingLong(p -> -p.maxWidth()).thenComparingLong(p -> -p.minWidth())
                        .thenComparingInt(p -> -p.value().length()));
                List<String> parts = new ArrayList<>();
                for (LarkPattern p : exps) {
                    parts.add(p.toRegexp());
                }
                return new LarkPattern.Re("(?:" + String.join("|", parts) + ")");
            }
            case "expr":
                return terminalExpr(args);
            case "maybe": {
                List<Object> withOp = new ArrayList<>(args);
                withOp.add("?");
                return terminalExpr(withOp);
            }
            case "alias":
                throw LarkException.grammar("Aliasing not allowed in terminals (You used -> in the wrong place)");
            case "value":
                return args.get(0);
            default:
                return new Tree(data, args);
        }
    }

    private static LarkPattern terminalExpr(List<Object> args) {
        LarkPattern inner = (LarkPattern) args.get(0);
        String op = args.get(1).toString();
        if (op.equals("~")) {
            if (args.size() == 3) {
                op = "{" + Integer.parseInt(args.get(2).toString().trim()) + "}";
            } else {
                int mn = Integer.parseInt(args.get(2).toString().trim());
                int mx = Integer.parseInt(args.get(3).toString().trim());
                if (mx < mn) {
                    throw LarkException.grammar("Bad Range for " + inner + " (" + mn + ".." + mx + " isn't allowed)");
                }
                op = "{" + mn + "," + mx + "}";
            }
        } else if (args.size() != 2) {
            throw new IllegalStateException("Unexpected arguments for terminal expression");
        }
        return new LarkPattern.Re("(?:" + inner.toRegexp() + ")" + op, inner.flags(), null);
    }

    private static void flatten(Tree tree) {
        while (tree.expandKidsByData(tree.data)) {
            // until no child has the tree's data
        }
    }

    /** Lark's {@code SimplifyRule_Visitor}. */
    static Tree simplifyRule(Tree tree) {
        for (Tree subtree : tree.iterSubtrees()) {
            simplifyCall(subtree);
        }
        return tree;
    }

    private static void simplifyCall(Tree tree) {
        switch (tree.data) {
            case "expansion" -> simplifyExpansion(tree);
            case "alias" -> simplifyAlias(tree);
            case "expansions" -> {
                flatten(tree);
                List<Object> unique = dedupChildren(tree.children);
                if (unique.size() != tree.children.size()) {
                    tree.children = unique;
                }
            }
            default -> {
            }
        }
    }

    private static List<Object> dedupChildren(List<Object> children) {
        Set<NodeKey> seen = new HashSet<>();
        List<Object> result = new ArrayList<>();
        for (Object c : children) {
            if (seen.add(new NodeKey(c))) {
                result.add(c);
            }
        }
        return result;
    }

    private static void simplifyExpansion(Tree tree) {
        flatten(tree);
        for (int i = 0; i < tree.children.size(); i++) {
            if (tree.children.get(i) instanceof Tree child && child.data.equals("expansions")) {
                List<Object> original = tree.children;
                tree.data = "expansions";
                List<Object> options = new ArrayList<>();
                for (Object option : dedupChildren(child.children)) {
                    List<Object> expansion = new ArrayList<>(original);
                    expansion.set(i, option);
                    options.add(simplifyRule(new Tree("expansion", expansion)));
                }
                tree.children = options;
                flatten(tree);
                break;
            }
        }
    }

    private static void simplifyAlias(Tree tree) {
        Tree rule = (Tree) tree.children.get(0);
        Object aliasName = tree.children.get(1);
        if (rule.data.equals("expansions")) {
            List<Object> aliases = new ArrayList<>();
            for (Object child : rule.children) {
                aliases.add(new Tree("alias", new ArrayList<>(List.of(child, aliasName))));
            }
            tree.data = "expansions";
            tree.children = aliases;
        }
    }

    /** Lark's {@code RuleTreeToText}: a simplified rule tree as a list of (expansion, alias). */
    static List<Expansion> ruleTreeToText(Tree tree) {
        if (!tree.data.equals("expansions")) {
            throw LarkException.grammar("Unexpected rule structure: " + tree);
        }
        List<Expansion> result = new ArrayList<>();
        for (Object c : tree.children) {
            result.add(convert(c));
        }
        return result;
    }

    private static Expansion convert(Object node) {
        if (node instanceof Tree t && t.data.equals("expansion")) {
            List<Symbol> symbols = new ArrayList<>();
            for (Object c : t.children) {
                symbols.add((Symbol) c);
            }
            return new Expansion(symbols, null);
        }
        if (node instanceof Tree t && t.data.equals("alias")) {
            Expansion inner = convert(t.children.get(0));
            if (inner.alias() != null) {
                throw new IllegalStateException("Double alias not allowed");
            }
            return new Expansion(inner.symbols(), ((Symbol) t.children.get(1)).name());
        }
        throw LarkException.grammar("Unexpected rule structure: " + Tree.reprNode(node));
    }

    /** Gives the anonymous terminals unique names, meaningful ones where it can. */
    static final class PrepareAnonTerminals {
        private static final Map<String, String> TERMINAL_NAMES = new HashMap<>();

        static {
            String[] pairs = {".", "DOT", ",", "COMMA", ":", "COLON", ";", "SEMICOLON", "+", "PLUS", "-", "MINUS", "*", "STAR", "/", "SLASH", "\\", "BACKSLASH",
                "|", "VBAR", "?", "QMARK", "!", "BANG", "@", "AT", "#", "HASH", "$", "DOLLAR", "%", "PERCENT", "^", "CIRCUMFLEX", "&", "AMPERSAND", "_",
                "UNDERSCORE", "<", "LESSTHAN", ">", "MORETHAN", "=", "EQUAL", "\"", "DBLQUOTE", "'", "QUOTE", "`", "BACKQUOTE", "~", "TILDE", "(", "LPAR",
                ")", "RPAR", "{", "LBRACE", "}", "RBRACE", "[", "LSQB", "]", "RSQB", "\n", "NEWLINE", "\r\n", "CRLF", "\t", "TAB", " ", "SPACE"};
            for (int i = 0; i < pairs.length; i += 2) {
                TERMINAL_NAMES.put(pairs[i], pairs[i + 1]);
            }
        }

        private final List<TerminalDef> terminals;
        private final Set<String> termSet = new HashSet<>();
        private final Map<LarkPattern, TerminalDef> termReverse = new HashMap<>();
        private int i;
        RuleOptions ruleOptions;

        PrepareAnonTerminals(List<TerminalDef> terminals) {
            this.terminals = terminals;
            for (TerminalDef td : terminals) {
                termSet.add(td.name);
                termReverse.put(td.pattern, td);
            }
        }

        Object call(Tree t) {
            if (!t.data.equals("pattern")) {
                return t;
            }
            LarkPattern p = (LarkPattern) t.children.get(0);
            String value = p.value();
            TerminalDef existing = termReverse.get(p);
            if (existing != null && !p.flags().equals(existing.pattern.flags())) {
                throw LarkException.grammar("Conflicting flags for the same terminal: " + p);
            }
            String termName = null;
            if (p instanceof LarkPattern.Str) {
                if (existing != null) {
                    termName = existing.name;
                } else {
                    String n = TERMINAL_NAMES.get(value);
                    if (n != null) {
                        termName = n;
                    } else if (!value.isEmpty() && Utils.isIdContinue(value) && Utils.isIdStart(value.substring(0, Character.charCount(value.codePointAt(0))))
                            && !termSet.contains(value.toUpperCase(java.util.Locale.ROOT))) {
                        termName = value.toUpperCase(java.util.Locale.ROOT);
                    }
                    if (termName != null && termSet.contains(termName)) {
                        termName = null;
                    }
                }
            } else if (existing != null) {
                termName = existing.name;
            }
            if (termName == null) {
                termName = "__ANON_" + i;
                i++;
            }
            if (!termSet.contains(termName)) {
                termSet.add(termName);
                TerminalDef termdef = new TerminalDef(termName, p);
                termReverse.put(p, termdef);
                terminals.add(termdef);
            }
            boolean filterOut = ruleOptions != null && ruleOptions.keepAllTokens ? false : p instanceof LarkPattern.Str;
            return new Symbol(termName, true, filterOut);
        }
    }

    /** Applies the templates, making a rule for each use of a template. */
    static final class ApplyTemplates {
        private final List<Grammar.RuleDef> ruleDefs;
        private final Set<String> createdTemplates = new HashSet<>();

        ApplyTemplates(List<Grammar.RuleDef> ruleDefs) {
            this.ruleDefs = ruleDefs;
        }

        Object call(Tree t) {
            if (!t.data.equals("template_usage")) {
                return t;
            }
            List<Object> c = t.children;
            String name = ((Symbol) c.get(0)).name();
            List<Symbol> args = new ArrayList<>();
            List<String> argNames = new ArrayList<>();
            for (int k = 1; k < c.size(); k++) {
                Symbol a = (Symbol) c.get(k);
                args.add(a);
                argNames.add(a.name());
            }
            String resultName = name + "{" + String.join(",", argNames) + "}";
            if (createdTemplates.add(resultName)) {
                Grammar.RuleDef def = null;
                for (Grammar.RuleDef r : ruleDefs) {
                    if (r.name().equals(name)) {
                        if (def != null) {
                            throw new IllegalStateException("Template defined twice");
                        }
                        def = r;
                    }
                }
                if (def == null || def.params().size() != args.size()) {
                    throw new IllegalStateException("Wrong number of template arguments");
                }
                Tree resultTree = deepCopy(def.tree());
                Map<String, Symbol> names = new HashMap<>();
                for (int k = 0; k < args.size(); k++) {
                    names.put(def.params().get(k), args.get(k));
                }
                resultTree = (Tree) inPlace(resultTree, sub -> replaceSymbols(sub, names));
                ruleDefs.add(new Grammar.RuleDef(resultName, List.of(), resultTree, def.options() == null ? null : def.options().copy()));
            }
            return Symbol.rule(resultName);
        }

        private static Object replaceSymbols(Tree t, Map<String, Symbol> names) {
            List<Object> c = t.children;
            if (t.data.equals("value")) {
                if (c.size() == 1 && c.get(0) instanceof Symbol s && names.containsKey(s.name())) {
                    return names.get(s.name());
                }
                return t;
            }
            if (t.data.equals("template_usage")) {
                String name = ((Symbol) c.get(0)).name();
                Symbol replacement = names.get(name);
                if (replacement != null) {
                    List<Object> children = new ArrayList<>();
                    children.add(replacement);
                    children.addAll(c.subList(1, c.size()));
                    return new Tree("template_usage", children);
                }
            }
            return t;
        }
    }

    /** Turns the EBNF constructs ({@code ?}, {@code *}, {@code +}, {@code ~}, {@code []}) into BNF. */
    static final class EbnfToBnf {
        private static final int SMALL_FACTOR_THRESHOLD = 5;
        private static final int REPEAT_BREAK_THRESHOLD = 50;

        private final Map<List<Object>, Symbol> rulesCache = new HashMap<>();
        private int i;
        final List<NewRule> newRules = new ArrayList<>();
        String prefix = "anon";
        RuleOptions ruleOptions;

        private static Tree st(String data, Object... children) {
            return new Tree(data, new ArrayList<>(List.of(children)));
        }

        private static Tree st(String data, List<Object> children) {
            return new Tree(data, new ArrayList<>(children));
        }

        private String nameRule(String inner) {
            String newName = "__" + prefix + "_" + inner + "_" + i;
            i++;
            return newName;
        }

        private Symbol addRule(List<Object> key, String name, Tree expansions) {
            Symbol t = Symbol.rule(name);
            newRules.add(new NewRule(name, expansions, ruleOptions));
            rulesCache.put(key, t);
            return t;
        }

        private Symbol addRecurseRule(String type, Object expr) {
            List<Object> key = List.of(new NodeKey(expr));
            Symbol cached = rulesCache.get(key);
            if (cached != null) {
                return cached;
            }
            String newName = nameRule(type);
            Symbol t = Symbol.rule(newName);
            Tree tree = st("expansions", st("expansion", expr), st("expansion", t, expr));
            return addRule(key, newName, tree);
        }

        private Symbol addRepeatRule(int a, int b, Object target, Object atom) {
            List<Object> key = List.of(a, b, new NodeKey(target), new NodeKey(atom));
            Symbol cached = rulesCache.get(key);
            if (cached != null) {
                return cached;
            }
            String newName = nameRule("repeat_a" + a + "_b" + b);
            List<Object> children = new ArrayList<>();
            children.addAll(Collections.nCopies(a, target));
            children.addAll(Collections.nCopies(b, atom));
            return addRule(key, newName, st("expansions", st("expansion", children)));
        }

        private Symbol addRepeatOptRule(int a, int b, Object target, Object targetOpt, Object atom) {
            List<Object> key = List.of(a, b, new NodeKey(target), new NodeKey(atom), "opt");
            Symbol cached = rulesCache.get(key);
            if (cached != null) {
                return cached;
            }
            String newName = nameRule("repeat_a" + a + "_b" + b + "_opt");
            List<Object> exps = new ArrayList<>();
            for (int k = 0; k < a; k++) {
                List<Object> e = new ArrayList<>(Collections.nCopies(k, target));
                e.add(targetOpt);
                exps.add(st("expansion", e));
            }
            for (int k = 0; k < b; k++) {
                List<Object> e = new ArrayList<>(Collections.nCopies(a, target));
                e.addAll(Collections.nCopies(k, atom));
                exps.add(st("expansion", e));
            }
            return addRule(key, newName, st("expansions", exps));
        }

        private Object generateRepeats(Object rule, int mn, int mx) {
            if (mx < REPEAT_BREAK_THRESHOLD) {
                List<Object> exps = new ArrayList<>();
                for (int n = mn; n <= mx; n++) {
                    exps.add(st("expansion", new ArrayList<>(Collections.nCopies(n, rule))));
                }
                return st("expansions", exps);
            }
            Object mnTarget = rule;
            for (int[] ab : Utils.smallFactors(mn, SMALL_FACTOR_THRESHOLD)) {
                mnTarget = addRepeatRule(ab[0], ab[1], mnTarget, rule);
            }
            if (mx == mn) {
                return mnTarget;
            }
            int diff = mx - mn + 1;
            List<int[]> diffFactors = Utils.smallFactors(diff, SMALL_FACTOR_THRESHOLD);
            Object diffTarget = rule;
            Object diffOptTarget = st("expansion");
            for (int k = 0; k < diffFactors.size() - 1; k++) {
                int[] ab = diffFactors.get(k);
                diffOptTarget = addRepeatOptRule(ab[0], ab[1], diffTarget, diffOptTarget, rule);
                diffTarget = addRepeatRule(ab[0], ab[1], diffTarget, rule);
            }
            int[] last = diffFactors.get(diffFactors.size() - 1);
            diffOptTarget = addRepeatOptRule(last[0], last[1], diffTarget, diffOptTarget, rule);
            return st("expansions", st("expansion", mnTarget, diffOptTarget));
        }

        private Object expr(Object rule, Token op, List<Object> args) {
            switch (op.value) {
                case "?":
                    return st("expansions", rule, st("expansion"));
                case "+":
                    return addRecurseRule("plus", rule);
                case "*":
                    return st("expansions", addRecurseRule("star", rule), st("expansion"));
                case "~": {
                    int mn;
                    int mx;
                    if (args.size() == 1) {
                        mn = Integer.parseInt(args.get(0).toString().trim());
                        mx = mn;
                    } else {
                        mn = Integer.parseInt(args.get(0).toString().trim());
                        mx = Integer.parseInt(args.get(1).toString().trim());
                        if (mx < mn || mn < 0) {
                            throw LarkException.grammar("Bad Range for " + Tree.reprNode(rule) + " (" + mn + ".." + mx + " isn't allowed)");
                        }
                    }
                    return generateRepeats(rule, mn, mx);
                }
                default:
                    throw new IllegalStateException("Unknown operator " + op);
            }
        }

        private Object maybe(Object rule) {
            boolean keepAllTokens = ruleOptions != null && ruleOptions.keepAllTokens;
            int ruleSize = findRuleSize(rule, keepAllTokens);
            Tree empty = st("expansion", new ArrayList<>(Collections.nCopies(ruleSize, (Object) Symbol.EMPTY)));
            return st("expansions", rule, empty);
        }

        private static int findRuleSize(Object node, boolean keepAllTokens) {
            if (node instanceof Tree t && t.data.equals("expansion")) {
                int sum = 0;
                for (Object c : t.children) {
                    sum += findRuleSize(c, keepAllTokens);
                }
                return sum;
            }
            if (node instanceof Tree t && t.data.equals("expansions")) {
                int max = 0;
                for (Object c : t.children) {
                    max = Math.max(max, findRuleSize(c, keepAllTokens));
                }
                return max;
            }
            if (node == Symbol.EMPTY) {
                return 0;
            }
            if (node instanceof Symbol s && !s.isTerm()) {
                return s.name().startsWith("_") ? 0 : 1;
            }
            if (node instanceof Symbol s) {
                return keepAllTokens || !s.filterOut ? 1 : 0;
            }
            throw new IllegalStateException("Unexpected node in rule: " + node);
        }

        private Object call(Tree t) {
            return switch (t.data) {
                case "expr" -> expr(t.children.get(0), (Token) t.children.get(1), new ArrayList<>(t.children.subList(2, t.children.size())));
                case "maybe" -> maybe(t.children.get(0));
                default -> t;
            };
        }

        Object transform(Tree tree) {
            return inPlace(tree, this::call);
        }
    }
}

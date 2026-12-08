package etalii.lark;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/** Builds a {@link Grammar} from grammar text, resolving its imports (Lark's {@code GrammarBuilder}). */
final class GrammarBuilder {
    private static final String EXT = ".lark";
    private static final int MAX_PRIORITY = 1_000_000_000;

    private record Definition(boolean isTerm, Tree tree, List<String> params, int termPriority, RuleOptions ruleOptions) {
    }

    private record Unpacked(String name, boolean isTerm, Tree exp, List<String> params, int termPriority, RuleOptions ruleOptions) {
    }

    private record Import(List<String> dottedPath, String basePath, Map<String, String> aliases) {
    }

    private Map<String, Definition> definitions = new LinkedHashMap<>();
    private final List<String> ignoreNames = new ArrayList<>();
    final boolean globalKeepAllTokens;
    final List<GrammarLoader> importPaths;
    /** The files used while the grammar was loaded, with their SHA-256 digest. */
    final Map<String, String> usedFiles;

    GrammarBuilder(boolean globalKeepAllTokens, List<GrammarLoader> importPaths, Map<String, String> usedFiles) {
        this.globalKeepAllTokens = globalKeepAllTokens;
        this.importPaths = importPaths == null ? List.of() : importPaths;
        this.usedFiles = usedFiles == null ? new LinkedHashMap<>() : usedFiles;
    }

    private static String formatGrammarError(boolean isTerm, String msg, String... names) {
        String lowercaseType = isTerm ? "terminal" : "rule";
        String titleType = isTerm ? "Terminal" : "Rule";
        for (int i = 1; i <= names.length; i++) {
            String postfix = i == 1 ? "" : String.valueOf(i);
            msg = msg.replace("{name" + postfix + "}", names[i - 1]).replace("{type" + postfix + "}", lowercaseType).replace("{Type" + postfix + "}", titleType);
        }
        return msg;
    }

    private static LarkException grammarError(boolean isTerm, String msg, String... names) {
        return LarkException.grammar(formatGrammarError(isTerm, msg, names));
    }

    private RuleOptions checkRuleOptions(RuleOptions options) {
        RuleOptions result = options == null ? new RuleOptions() : options;
        if (globalKeepAllTokens) {
            result.keepAllTokens = true;
        }
        return result;
    }

    private void define(String name, boolean isTerm, Tree exp, List<String> params, int termPriority, RuleOptions ruleOptions, boolean override) {
        if (definitions.containsKey(name)) {
            if (!override) {
                throw grammarError(isTerm, "{Type} '{name}' defined more than once", name);
            }
        } else if (override) {
            throw grammarError(isTerm, "Cannot override a nonexisting {type} {name}", name);
        }
        if (name.startsWith("__")) {
            throw grammarError(isTerm, "Names starting with double-underscore are reserved (Error at {name})", name);
        }
        definitions.put(name, new Definition(isTerm, exp, params == null ? List.of() : params, termPriority, isTerm ? null : checkRuleOptions(ruleOptions)));
    }

    private void extend(String name, boolean isTerm, Tree exp, List<String> params) {
        Definition d = definitions.get(name);
        if (d == null) {
            throw grammarError(isTerm, "Can't extend {type} {name} as it wasn't defined before", name);
        }
        if (isTerm != d.isTerm()) {
            throw grammarError(isTerm, "Cannot extend {type} {name} - one is a terminal, while the other is not.", name);
        }
        if (!params.equals(d.params())) {
            throw grammarError(isTerm, "Cannot extend {type} with different parameters: {name}", name);
        }
        if (d.tree() == null) {
            throw grammarError(isTerm, "Can't extend {type} {name} - it is abstract.", name);
        }
        Tree base = d.tree();
        if (!base.data.equals("expansions")) {
            throw new IllegalStateException("Expected an expansions tree");
        }
        base.children.add(0, exp);
    }

    private void ignore(Tree t) {
        if (t.data.equals("expansions") && t.children.size() == 1 && t.children.get(0) instanceof Tree t2 && t2.data.equals("expansion")
                && t2.children.size() == 1 && t2.children.get(0) instanceof Tree item && item.data.equals("value") && item.children.size() == 1
                && item.children.get(0) instanceof Symbol terminal && terminal.isTerm()) {
            ignoreNames.add(terminal.name());
            return;
        }
        String name = "__IGNORE_" + ignoreNames.size();
        ignoreNames.add(name);
        definitions.put(name, new Definition(true, t, List.of(), TerminalDef.DEFAULT_PRIORITY, null));
    }

    private static Import unpackImport(Tree stmt, String grammarName) {
        Tree pathNode = (Tree) stmt.children.get(0);
        Object arg1 = stmt.children.size() > 1 ? stmt.children.get(1) : null;
        List<String> dottedPath = new ArrayList<>();
        Map<String, String> aliases = new LinkedHashMap<>();
        if (arg1 instanceof Tree nameList) {
            for (Object c : pathNode.children) {
                dottedPath.add(c.toString());
            }
            for (Object n : nameList.children) {
                aliases.put(n.toString(), n.toString());
            }
        } else {
            for (int i = 0; i < pathNode.children.size() - 1; i++) {
                dottedPath.add(pathNode.children.get(i).toString());
            }
            if (dottedPath.isEmpty()) {
                throw LarkException.grammar("Nothing was imported from grammar `" + pathNode.children.get(0) + "`");
            }
            Token name = (Token) pathNode.children.get(pathNode.children.size() - 1);
            aliases.put(name.value, arg1 != null ? ((Token) arg1).value : name.value);
        }
        String basePath;
        if (pathNode.data.equals("import_lib")) {
            basePath = null;
        } else if (grammarName.equals("<string>")) {
            basePath = Path.of("").toAbsolutePath().toString();
        } else {
            basePath = GrammarLoader.directoryOf(grammarName);
        }
        return new Import(dottedPath, basePath, aliases);
    }

    private static Tree mangleDefinitionTree(Tree exp, UnaryOperator<String> mangle) {
        if (mangle == null || exp == null) {
            return exp;
        }
        Tree copy = GrammarTransforms.deepCopy(exp);
        for (Tree t : copy.iterSubtrees()) {
            for (int i = 0; i < t.children.size(); i++) {
                if (t.children.get(i) instanceof Symbol s) {
                    t.children.set(i, s.renamed(mangle));
                }
            }
        }
        return copy;
    }

    private static Unpacked unpackDefinition(Tree tree, UnaryOperator<String> mangle) {
        String name;
        List<String> params;
        Tree exp;
        boolean isTerm;
        int termPriority = TerminalDef.DEFAULT_PRIORITY;
        RuleOptions ruleOptions = null;
        if (tree.data.equals("rule")) {
            Tree modifiersTree = (Tree) tree.children.get(0);
            name = ((Token) tree.children.get(1)).value;
            Tree paramsTree = (Tree) tree.children.get(2);
            Tree priorityTree = (Tree) tree.children.get(3);
            exp = (Tree) tree.children.get(4);
            boolean keepAllTokens = false;
            boolean expand1 = false;
            if (!modifiersTree.children.isEmpty()) {
                String m = modifiersTree.children.get(0).toString();
                expand1 = m.contains("?");
                if (expand1 && name.startsWith("_")) {
                    throw LarkException.grammar("Inlined rules (_rule) cannot use the ?rule modifier.");
                }
                keepAllTokens = m.contains("!");
            }
            Integer priority = priorityTree.children.isEmpty() ? null : parsePriority(priorityTree.children.get(0).toString());
            params = new ArrayList<>();
            for (Object t : paramsTree.children) {
                params.add(((Token) t).value);
            }
            ruleOptions = new RuleOptions(keepAllTokens, expand1, priority, params.isEmpty() ? null : name, null);
            isTerm = false;
        } else {
            name = ((Token) tree.children.get(0)).value;
            params = List.of();
            if (tree.children.size() == 3) {
                termPriority = parsePriority(tree.children.get(1).toString());
            }
            exp = (Tree) tree.children.get(tree.children.size() - 1);
            isTerm = true;
        }
        if (mangle != null) {
            List<String> mangled = new ArrayList<>();
            for (String p : params) {
                mangled.add(mangle.apply(p));
            }
            params = mangled;
            name = mangle.apply(name);
        }
        exp = mangleDefinitionTree(exp, mangle);
        return new Unpacked(name, isTerm, exp, params, termPriority, ruleOptions);
    }

    /** Parses a priority; Python's integers are unbounded, so huge values are clamped to ±1e9. */
    private static int parsePriority(String s) {
        BigInteger value = new BigInteger(s.startsWith("+") ? s.substring(1) : s);
        if (value.compareTo(BigInteger.valueOf(MAX_PRIORITY)) > 0) {
            return MAX_PRIORITY;
        }
        if (value.compareTo(BigInteger.valueOf(-MAX_PRIORITY)) < 0) {
            return -MAX_PRIORITY;
        }
        return value.intValue();
    }

    private void defineUnpacked(Unpacked d, boolean override) {
        define(d.name(), d.isTerm(), d.exp(), d.params(), d.termPriority(), d.ruleOptions(), override);
    }

    /** Parses the grammar text and adds its definitions, and those it imports. */
    void loadGrammar(String grammarText, String grammarName, UnaryOperator<String> mangle) {
        Tree tree = MetaGrammar.parseGrammar(grammarText, grammarName);
        Map<String, Import> imports = new LinkedHashMap<>();
        for (Object o : tree.children) {
            Tree stmt = (Tree) o;
            if (!stmt.data.equals("import")) {
                continue;
            }
            Import imp = unpackImport(stmt, grammarName);
            String key = String.join(".", imp.dottedPath());
            Import existing = imports.get(key);
            if (existing != null) {
                if (!java.util.Objects.equals(existing.basePath(), imp.basePath())) {
                    throw new IllegalStateException("Inconsistent base_path for " + key + ".");
                }
                existing.aliases().putAll(imp.aliases());
            } else {
                imports.put(key, imp);
            }
        }
        for (Import imp : imports.values()) {
            doImport(imp.dottedPath(), imp.basePath(), imp.aliases(), mangle);
        }
        for (Object o : tree.children) {
            Tree stmt = (Tree) o;
            switch (stmt.data) {
                case "term", "rule" -> defineUnpacked(unpackDefinition(stmt, mangle), false);
                case "override" -> defineUnpacked(unpackDefinition((Tree) single(stmt), mangle), true);
                case "extend" -> {
                    Unpacked d = unpackDefinition((Tree) single(stmt), mangle);
                    extend(d.name(), d.isTerm(), d.exp(), d.params());
                }
                case "ignore" -> {
                    if (mangle == null) {
                        ignore((Tree) single(stmt));
                    }
                }
                case "declare" -> {
                    for (Object child : stmt.children) {
                        if (!(child instanceof Symbol symbol)) {
                            throw new IllegalStateException("Unexpected " + child);
                        }
                        String name = mangle == null ? symbol.name() : mangle.apply(symbol.name());
                        define(name, symbol.isTerm(), null, null, TerminalDef.DEFAULT_PRIORITY, null, false);
                    }
                }
                case "import" -> {
                }
                default -> throw new IllegalStateException("Unexpected statement " + stmt.data);
            }
        }
        Map<String, Tree> termDefs = new LinkedHashMap<>();
        definitions.forEach((k, v) -> {
            if (v.isTerm()) {
                termDefs.put(k, v.tree());
            }
        });
        resolveTermReferences(termDefs);
    }

    private static Object single(Tree t) {
        if (t.children.size() != 1) {
            throw new IllegalStateException("Expected one child in " + t.data);
        }
        return t.children.get(0);
    }

    private static void resolveTermReferences(Map<String, Tree> termDict) {
        while (true) {
            boolean changed = false;
            for (Map.Entry<String, Tree> e : termDict.entrySet()) {
                Tree tokenTree = e.getValue();
                if (tokenTree == null) {
                    continue;
                }
                for (Tree exp : tokenTree.findData("value")) {
                    Object item = single(exp);
                    if (item instanceof Symbol s && !s.isTerm()) {
                        throw LarkException.grammar("Rules aren't allowed inside terminals (" + s.repr() + " in " + e.getKey() + ")");
                    }
                    if (item instanceof Symbol terminal) {
                        if (!termDict.containsKey(terminal.name()) || termDict.get(terminal.name()) == null) {
                            throw LarkException.grammar("Terminal used but not defined: " + terminal.name());
                        }
                        exp.children.set(0, termDict.get(terminal.name()));
                        changed = true;
                    }
                }
            }
            if (!changed) {
                break;
            }
        }
        for (Map.Entry<String, Tree> e : termDict.entrySet()) {
            Tree term = e.getValue();
            if (term == null) {
                continue;
            }
            for (Object child : term.children) {
                if (child instanceof Tree ct) {
                    for (Tree x : ct.iterSubtrees()) {
                        if (x == term) {
                            throw LarkException.grammar("Recursion in terminal '" + e.getKey() + "' (recursion is only allowed in rules, not terminals)");
                        }
                    }
                }
            }
        }
    }

    private static Set<String> findUsedSymbols(Tree tree) {
        if (!tree.data.equals("expansions")) {
            throw new IllegalStateException("Expected an expansions tree");
        }
        Set<String> result = new LinkedHashSet<>();
        for (Tree x : tree.findData("expansion")) {
            for (Object s : x.scanAll(v -> v instanceof Symbol)) {
                result.add(((Symbol) s).name());
            }
        }
        return result;
    }

    private void removeUnused(List<String> used) {
        Set<String> usedSet = new LinkedHashSet<>();
        Deque<String> queue = new ArrayDeque<>();
        for (String u : used) {
            if (usedSet.add(u)) {
                queue.add(u);
            }
        }
        while (!queue.isEmpty()) {
            String symbol = queue.poll();
            Definition d = definitions.get(symbol);
            if (d == null || d.isTerm()) {
                continue;
            }
            Set<String> deps = findUsedSymbols(d.tree());
            deps.removeAll(d.params());
            for (String dep : deps) {
                if (usedSet.add(dep)) {
                    queue.add(dep);
                }
            }
        }
        Map<String, Definition> kept = new LinkedHashMap<>();
        definitions.forEach((k, v) -> {
            if (usedSet.contains(k)) {
                kept.put(k, v);
            }
        });
        definitions = kept;
    }

    private static UnaryOperator<String> getMangle(String prefix, Map<String, String> aliases, UnaryOperator<String> baseMangle) {
        return s -> {
            String result;
            if (aliases.containsKey(s)) {
                result = aliases.get(s);
            } else if (s.charAt(0) == '_') {
                result = "_" + prefix + "__" + s.substring(1);
            } else {
                result = prefix + "__" + s;
            }
            return baseMangle != null ? baseMangle.apply(result) : result;
        };
    }

    void doImport(List<String> dottedPath, String basePath, Map<String, String> aliases, UnaryOperator<String> baseMangle) {
        if (dottedPath.isEmpty()) {
            throw new IllegalArgumentException("Empty import path");
        }
        UnaryOperator<String> mangle = getMangle(String.join("__", dottedPath), aliases, baseMangle);
        String grammarPath = String.join("/", dottedPath) + EXT;
        List<GrammarLoader> toTry = new ArrayList<>(importPaths);
        if (basePath != null) {
            toTry.add(GrammarLoader.folder(Path.of(basePath)));
        }
        toTry.add(GrammarLoader.STANDARD_LIBRARY);
        for (GrammarLoader source : toTry) {
            GrammarLoader.Loaded loaded = source.tryLoad(basePath, grammarPath);
            if (loaded == null) {
                continue;
            }
            String h = sha256(loaded.text());
            String existing = usedFiles.get(loaded.fullPath());
            if (existing != null && !existing.equals(h)) {
                throw new IllegalStateException("Grammar file was changed during importing");
            }
            usedFiles.put(loaded.fullPath(), h);
            GrammarBuilder gb = new GrammarBuilder(globalKeepAllTokens, importPaths, usedFiles);
            gb.loadGrammar(loaded.text(), loaded.fullPath(), mangle);
            List<String> wanted = new ArrayList<>();
            for (String k : aliases.keySet()) {
                wanted.add(mangle.apply(k));
            }
            gb.removeUnused(wanted);
            for (String name : gb.definitions.keySet()) {
                if (definitions.containsKey(name)) {
                    throw LarkException.grammar("Cannot import '" + name + "' from '" + grammarPath + "': Symbol already defined.");
                }
            }
            definitions.putAll(gb.definitions);
            return;
        }
        throw new LarkException("FileNotFoundError", "Cannot find grammar '" + grammarPath + "' in the import paths");
    }

    private static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    void validate() {
        for (Map.Entry<String, Definition> e : definitions.entrySet()) {
            String name = e.getKey();
            Definition d = e.getValue();
            List<String> params = d.params();
            for (int i = 0; i < params.size(); i++) {
                String p = params.get(i);
                if (definitions.containsKey(p)) {
                    throw LarkException.grammar("Template Parameter conflicts with rule " + p + " (in template " + name + ")");
                }
                if (params.subList(0, i).contains(p)) {
                    throw LarkException.grammar("Duplicate Template Parameter " + p + " (in template " + name + ")");
                }
            }
            Tree exp = d.tree();
            if (exp == null) {
                continue;
            }
            for (Tree temp : exp.findData("template_usage")) {
                String sym = ((Symbol) temp.children.get(0)).name();
                int argCount = temp.children.size() - 1;
                if (!params.contains(sym)) {
                    Definition symDef = definitions.get(sym);
                    if (symDef == null) {
                        throw grammarError(d.isTerm(), "Template '" + sym + "' used but not defined (in {type} {name})", name);
                    }
                    if (argCount != symDef.params().size()) {
                        throw grammarError(d.isTerm(), "Wrong number of template arguments used for {name} (expected " + symDef.params().size() + ", got " + argCount
                                + ") (in {type2} {name2})", sym, name);
                    }
                }
            }
            for (String sym : findUsedSymbols(exp)) {
                if (!definitions.containsKey(sym) && !params.contains(sym)) {
                    throw grammarError(d.isTerm(), "{Type} '{name}' used but not defined (in {type2} {name2})", sym, name);
                }
            }
        }
        List<String> missing = new ArrayList<>();
        for (String n : ignoreNames) {
            if (!definitions.containsKey(n)) {
                missing.add(Utils.repr(n));
            }
        }
        if (!missing.isEmpty()) {
            throw LarkException.grammar("Terminals {" + String.join(", ", missing) + "} were marked to ignore but were not defined!");
        }
    }

    Grammar build() {
        validate();
        List<Grammar.RuleDef> ruleDefs = new ArrayList<>();
        List<Grammar.TermDef> termDefs = new ArrayList<>();
        definitions.forEach((name, d) -> {
            if (d.isTerm()) {
                termDefs.add(new Grammar.TermDef(name, d.tree(), d.termPriority()));
            } else {
                ruleDefs.add(new Grammar.RuleDef(name, d.params(), d.tree(), d.ruleOptions()));
            }
        });
        return new Grammar(ruleDefs, termDefs, new ArrayList<>(ignoreNames));
    }

    /** Loads and builds a grammar. */
    static Grammar load(String grammar, String source, List<GrammarLoader> importPaths, boolean globalKeepAllTokens) {
        GrammarBuilder builder = new GrammarBuilder(globalKeepAllTokens, importPaths, null);
        builder.loadGrammar(grammar, source, null);
        return builder.build();
    }

    /** The full paths of the grammars the grammar imports, recursively. */
    static List<String> listGrammarImports(String grammar, List<GrammarLoader> importPaths) {
        GrammarBuilder builder = new GrammarBuilder(false, importPaths, null);
        builder.loadGrammar(grammar, "<string>", null);
        return new ArrayList<>(builder.usedFiles.keySet());
    }

}

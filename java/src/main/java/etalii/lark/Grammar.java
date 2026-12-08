package etalii.lark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** A loaded grammar, not yet compiled: its rule definitions, terminal definitions and ignored terminals. */
public final class Grammar {
    private static final Logger LOG = Logger.getLogger("etalii.lark");

    record RuleDef(String name, List<String> params, Tree tree, RuleOptions options) {
    }

    record TermDef(String name, Tree tree, int priority) {
    }

    /** The result of {@link #compile}. */
    public record Compiled(List<TerminalDef> terminals, List<Rule> rules, List<String> ignore) {
    }

    final List<RuleDef> ruleDefs;
    final List<TermDef> termDefs;
    /** The names of the ignored terminals. */
    public final List<String> ignore;

    Grammar(List<RuleDef> ruleDefs, List<TermDef> termDefs, List<String> ignore) {
        this.ruleDefs = ruleDefs;
        this.termDefs = termDefs;
        this.ignore = ignore;
    }

    /** The names of the rules defined in the grammar. */
    public List<String> ruleNames() {
        return ruleDefs.stream().map(RuleDef::name).toList();
    }

    /** The names of the terminals defined in the grammar. */
    public List<String> terminalNames() {
        return termDefs.stream().map(TermDef::name).toList();
    }

    /**
     * Compiles the EBNF grammar into BNF rules and terminal definitions.
     *
     * @param terminalsToKeep terminals to keep even if unused; null keeps every terminal
     */
    public Compiled compile(List<String> start, Collection<String> terminalsToKeep) {
        List<TermDef> terms = new ArrayList<>();
        for (TermDef t : termDefs) {
            terms.add(new TermDef(t.name(), t.tree() == null ? null : GrammarTransforms.copyTrees(t.tree()), t.priority()));
        }
        List<RuleDef> rules = new ArrayList<>();
        for (RuleDef r : ruleDefs) {
            rules.add(new RuleDef(r.name(), r.params(), GrammarTransforms.copyTrees(r.tree()), r.options()));
        }
        for (TermDef td : terms) {
            if (td.tree() == null) {
                continue;
            }
            List<Tree> expansions = td.tree().findData("expansion");
            if (expansions.size() == 1 && expansions.get(0).children.isEmpty()) {
                throw LarkException.grammar("Terminals cannot be empty (" + td.name() + ")");
            }
        }
        List<TerminalDef> terminals = new ArrayList<>();
        for (TermDef td : terms) {
            if (td.tree() != null) {
                terminals.add(new TerminalDef(td.name(), GrammarTransforms.terminalTreeToPattern(GrammarTransforms.prepareLiterals(td.tree())), td.priority()));
            }
        }
        GrammarTransforms.PrepareAnonTerminals anonTokens = new GrammarTransforms.PrepareAnonTerminals(terminals);
        GrammarTransforms.ApplyTemplates applyTemplates = new GrammarTransforms.ApplyTemplates(rules);
        GrammarTransforms.EbnfToBnf ebnfToBnf = new GrammarTransforms.EbnfToBnf();
        List<GrammarTransforms.NewRule> bnf = new ArrayList<>();
        int i = 0;
        while (i < rules.size()) {
            RuleDef def = rules.get(i);
            i++;
            if (!def.params().isEmpty()) {
                continue;
            }
            RuleOptions ruleOptions = def.options() != null && def.options().keepAllTokens ? new RuleOptions(true, false, null, null, null) : null;
            ebnfToBnf.ruleOptions = ruleOptions;
            ebnfToBnf.prefix = def.name();
            anonTokens.ruleOptions = ruleOptions;
            Object r = GrammarTransforms.prepareLiterals(def.tree());
            r = GrammarTransforms.validateSymbols((Tree) r);
            r = GrammarTransforms.inPlace((Tree) r, anonTokens::call);
            r = GrammarTransforms.inPlace((Tree) r, applyTemplates::call);
            Tree res = (Tree) ebnfToBnf.transform((Tree) r);
            bnf.add(new GrammarTransforms.NewRule(def.name(), res, def.options()));
        }
        bnf.addAll(ebnfToBnf.newRules);
        Set<String> names = new HashSet<>();
        for (GrammarTransforms.NewRule r : bnf) {
            if (!names.add(r.name())) {
                throw new IllegalStateException("Whoops, name collision");
            }
        }
        List<Rule> compiledRules = new ArrayList<>();
        for (GrammarTransforms.NewRule nr : bnf) {
            GrammarTransforms.simplifyRule(nr.tree());
            List<GrammarTransforms.Expansion> expansions = GrammarTransforms.ruleTreeToText(nr.tree());
            for (int idx = 0; idx < expansions.size(); idx++) {
                List<Symbol> expansion = expansions.get(idx).symbols();
                String alias = expansions.get(idx).alias();
                if (alias != null && nr.name().startsWith("_")) {
                    throw LarkException.grammar("Rule " + nr.name() + " is marked for expansion (it starts with an underscore) and isn't allowed to have aliases (alias="
                            + alias + ")");
                }
                List<Boolean> emptyIndices = new ArrayList<>();
                boolean anyEmpty = false;
                for (Symbol x : expansion) {
                    boolean empty = x == Symbol.EMPTY;
                    emptyIndices.add(empty);
                    anyEmpty |= empty;
                }
                RuleOptions expOptions;
                if (anyEmpty) {
                    expOptions = nr.options() != null ? nr.options().copy() : new RuleOptions();
                    expOptions.emptyIndices = emptyIndices;
                    List<Symbol> kept = new ArrayList<>();
                    for (Symbol x : expansion) {
                        if (x != Symbol.EMPTY) {
                            kept.add(x);
                        }
                    }
                    expansion = kept;
                } else {
                    expOptions = nr.options();
                }
                for (Symbol sym : expansion) {
                    if (sym.isTerm() && expOptions != null && expOptions.keepAllTokens) {
                        sym.filterOut = false;
                    }
                }
                compiledRules.add(new Rule(Symbol.rule(nr.name()), expansion, idx, alias, expOptions));
            }
        }
        if (new HashSet<>(compiledRules).size() != compiledRules.size()) {
            Map<Rule, List<Rule>> duplicates = Utils.classify(compiledRules, x -> x, x -> x);
            for (List<Rule> dups : duplicates.values()) {
                if (dups.size() > 1 && !dups.get(0).expansion().isEmpty()) {
                    StringBuilder sb = new StringBuilder("Rules defined twice: ");
                    for (Rule d : dups) {
                        sb.append("\n  * ").append(d);
                    }
                    sb.append("\n\n(Might happen due to colliding expansion of optionals: [] or ?)");
                    throw LarkException.grammar(sb.toString());
                }
            }
            compiledRules = new ArrayList<>(new LinkedHashSet<>(compiledRules));
        }
        while (true) {
            int c = compiledRules.size();
            Set<Symbol> usedRules = new HashSet<>();
            for (Rule r : compiledRules) {
                for (Symbol s : r.expansion()) {
                    if (!s.isTerm() && !s.equals(r.origin())) {
                        usedRules.add(s);
                    }
                }
            }
            for (String s : start) {
                usedRules.add(Symbol.rule(s));
            }
            List<Rule> used = new ArrayList<>();
            for (Rule r : compiledRules) {
                if (usedRules.contains(r.origin())) {
                    used.add(r);
                } else {
                    LOG.fine("Unused rule: " + r);
                }
            }
            compiledRules = used;
            if (compiledRules.size() == c) {
                break;
            }
        }
        if (terminalsToKeep != null) {
            Set<String> usedTerms = new HashSet<>();
            for (Rule r : compiledRules) {
                for (Symbol s : r.expansion()) {
                    if (s.isTerm()) {
                        usedTerms.add(s.name());
                    }
                }
            }
            List<TerminalDef> kept = new ArrayList<>();
            for (TerminalDef t : terminals) {
                if (usedTerms.contains(t.name) || ignore.contains(t.name) || terminalsToKeep.contains(t.name)) {
                    kept.add(t);
                }
            }
            terminals = kept;
        }
        return new Compiled(terminals, compiledRules, ignore);
    }

    /** The definitions in the order they were made, for tools that list them. */
    Map<String, Boolean> definitions() {
        Map<String, Boolean> result = new LinkedHashMap<>();
        ruleDefs.forEach(r -> result.put(r.name(), false));
        termDefs.forEach(t -> result.put(t.name(), true));
        return result;
    }
}

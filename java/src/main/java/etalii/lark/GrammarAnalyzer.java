package etalii.lark;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The FIRST, FOLLOW and NULLABLE sets of a grammar, and the start items of its LR(0) automaton. */
class GrammarAnalyzer {

    /** A rule with a dot in its expansion: an LR(0) item. */
    record RulePtr(Rule rule, int index) {
        Symbol next() {
            return rule.expansion().get(index);
        }

        boolean isSatisfied() {
            return index == rule.expansion().size();
        }

        RulePtr advance() {
            return new RulePtr(rule, index + 1);
        }

        @Override
        public String toString() {
            List<String> before = new ArrayList<>();
            List<String> after = new ArrayList<>();
            for (int i = 0; i < rule.expansion().size(); i++) {
                (i < index ? before : after).add(rule.expansion().get(i).name());
            }
            return "<" + rule.origin().name() + " : " + String.join(" ", before) + " * " + String.join(" ", after) + ">";
        }
    }

    /** A state of the LR(0) automaton; compared by identity. */
    static final class LR0ItemSet {
        final Set<RulePtr> kernel;
        final LinkedHashSet<RulePtr> closure;
        final Map<Symbol, LR0ItemSet> transitions = new LinkedHashMap<>();
        final Map<Symbol, LinkedHashSet<Rule>> lookaheads = new LinkedHashMap<>();

        LR0ItemSet(Collection<RulePtr> kernel, Collection<RulePtr> closure) {
            this.kernel = Set.copyOf(kernel);
            this.closure = new LinkedHashSet<>(closure);
        }

        @Override
        public String toString() {
            return "{" + kernel + " | " + closure + "}";
        }
    }

    final boolean debug;
    final boolean strict;
    final Map<Symbol, List<Rule>> rulesByOrigin;
    final Map<Symbol, List<Rule>> lr0RulesByOrigin;
    final Map<String, LR0ItemSet> lr0StartStates = new LinkedHashMap<>();
    final Map<Symbol, Set<Symbol>> first = new LinkedHashMap<>();
    final Map<Symbol, Set<Symbol>> follow = new LinkedHashMap<>();
    final Set<Symbol> nullable = new LinkedHashSet<>();

    GrammarAnalyzer(ParserConf parserConf, boolean debug, boolean strict) {
        this.debug = debug;
        this.strict = strict;
        List<Rule> rules = new ArrayList<>(parserConf.rules);
        for (String start : parserConf.start) {
            rules.add(new Rule(Symbol.rule("$root_" + start), List.of(Symbol.rule(start), Symbol.terminal("$END")), 0, null, null));
        }
        rulesByOrigin = Utils.classify(rules, Rule::origin, r -> r);
        if (rules.size() != new HashSet<>(rules).size()) {
            Map<Rule, Integer> counts = new LinkedHashMap<>();
            for (Rule r : rules) {
                counts.merge(r, 1, Integer::sum);
            }
            List<String> duplicates = new ArrayList<>();
            counts.forEach((r, c) -> {
                if (c > 1) {
                    duplicates.add(r.toString());
                }
            });
            throw LarkException.grammar("Rules defined twice: " + String.join(", ", duplicates));
        }
        for (Rule r : rules) {
            for (Symbol sym : r.expansion()) {
                if (!(sym.isTerm() || rulesByOrigin.containsKey(sym))) {
                    throw LarkException.grammar("Using an undefined rule: " + sym.repr());
                }
            }
        }
        List<Rule> lr0Rules = new ArrayList<>(parserConf.rules);
        Map<String, Rule> lr0RootRules = new LinkedHashMap<>();
        for (String start : parserConf.start) {
            Rule root = new Rule(Symbol.rule("$root_" + start), List.of(Symbol.rule(start)), 0, null, null);
            lr0RootRules.put(start, root);
            lr0Rules.add(root);
        }
        lr0RulesByOrigin = Utils.classify(lr0Rules, Rule::origin, r -> r);
        lr0RootRules.forEach((start, root) -> lr0StartStates.put(start, new LR0ItemSet(List.of(new RulePtr(root, 0)), expandRule(root.origin(), lr0RulesByOrigin))));
        calculateSets(rules);
    }

    /** Every initial item reachable from the rule, recursively. */
    LinkedHashSet<RulePtr> expandRule(Symbol sourceRule, Map<Symbol, List<Rule>> byOrigin) {
        LinkedHashSet<RulePtr> initPtrs = new LinkedHashSet<>();
        Deque<Symbol> queue = new ArrayDeque<>();
        Set<Symbol> visited = new HashSet<>();
        queue.add(sourceRule);
        visited.add(sourceRule);
        while (!queue.isEmpty()) {
            Symbol rule = queue.poll();
            for (Rule r : byOrigin.get(rule)) {
                RulePtr initPtr = new RulePtr(r, 0);
                initPtrs.add(initPtr);
                if (!r.expansion().isEmpty()) {
                    Symbol newR = initPtr.next();
                    if (!newR.isTerm() && visited.add(newR)) {
                        queue.add(newR);
                    }
                }
            }
        }
        return initPtrs;
    }

    private static boolean updateSet(Set<Symbol> set1, Set<Symbol> set2) {
        if (set2.isEmpty()) {
            return false;
        }
        int before = set1.size();
        set1.addAll(set2);
        return set1.size() != before;
    }

    private void calculateSets(List<Rule> rules) {
        Set<Symbol> symbols = new LinkedHashSet<>();
        for (Rule r : rules) {
            symbols.addAll(r.expansion());
            symbols.add(r.origin());
        }
        for (Symbol sym : symbols) {
            Set<Symbol> f = new LinkedHashSet<>();
            if (sym.isTerm()) {
                f.add(sym);
            }
            first.put(sym, f);
            follow.put(sym, new LinkedHashSet<>());
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Rule rule : rules) {
                if (nullable.containsAll(rule.expansion()) && nullable.add(rule.origin())) {
                    changed = true;
                }
                List<Symbol> exp = rule.expansion();
                for (int i = 0; i < exp.size(); i++) {
                    boolean allNullable = true;
                    for (int k = 0; k < i; k++) {
                        if (!nullable.contains(exp.get(k))) {
                            allNullable = false;
                            break;
                        }
                    }
                    if (!allNullable) {
                        break;
                    }
                    if (updateSet(first.get(rule.origin()), first.get(exp.get(i)))) {
                        changed = true;
                    }
                }
            }
        }
        changed = true;
        while (changed) {
            changed = false;
            for (Rule rule : rules) {
                List<Symbol> exp = rule.expansion();
                for (int i = 0; i < exp.size(); i++) {
                    Symbol sym = exp.get(i);
                    boolean restNullable = true;
                    for (int k = i + 1; k < exp.size(); k++) {
                        if (!nullable.contains(exp.get(k))) {
                            restNullable = false;
                            break;
                        }
                    }
                    if ((i == exp.size() - 1 || restNullable) && updateSet(follow.get(sym), follow.get(rule.origin()))) {
                        changed = true;
                    }
                    for (int j = i + 1; j < exp.size(); j++) {
                        boolean midNullable = true;
                        for (int k = i + 1; k < j; k++) {
                            if (!nullable.contains(exp.get(k))) {
                                midNullable = false;
                                break;
                            }
                        }
                        if (midNullable && updateSet(follow.get(sym), first.get(exp.get(j)))) {
                            changed = true;
                        }
                    }
                }
            }
        }
    }
}

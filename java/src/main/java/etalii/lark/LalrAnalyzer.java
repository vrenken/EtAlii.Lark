package etalii.lark;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;

/** Builds an LALR(1) parse table; a shift/reduce conflict is resolved as a shift, or refused in strict mode. */
final class LalrAnalyzer extends GrammarAnalyzer {
    private static final Logger LOG = Logger.getLogger("etalii.lark");

    /** A transition of the LR(0) automaton on a symbol. */
    private record Transition(LR0ItemSet state, Symbol symbol) {
    }

    private record Lookback(LR0ItemSet state, Rule rule) {
    }

    private record Act(boolean isShift, LR0ItemSet next, Rule rule) {
    }

    private final List<LR0ItemSet> lr0ItemSets = new ArrayList<>();
    private final List<Transition> nonterminalTransitions = new ArrayList<>();
    private final Map<Transition, Set<Symbol>> directlyReads = new LinkedHashMap<>();
    private final Map<Transition, LinkedHashSet<Transition>> reads = new LinkedHashMap<>();
    private final Map<Transition, LinkedHashSet<Transition>> includes = new LinkedHashMap<>();
    private final Map<Transition, LinkedHashSet<Lookback>> lookback = new LinkedHashMap<>();
    ParseTable parseTable;

    LalrAnalyzer(ParserConf parserConf, boolean debug, boolean strict) {
        super(parserConf, debug, strict);
    }

    void computeLalr() {
        computeLr0States();
        computeReadsRelations();
        computeIncludesLookback();
        computeLookaheads();
        computeLalr1States();
    }

    private void computeLr0States() {
        Map<Set<RulePtr>, LR0ItemSet> cache = new LinkedHashMap<>();
        Set<LR0ItemSet> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Set<LR0ItemSet> visited = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<LR0ItemSet> queue = new ArrayDeque<>();
        for (LR0ItemSet s : lr0StartStates.values()) {
            if (visited.add(s)) {
                queue.add(s);
            }
        }
        while (!queue.isEmpty()) {
            LR0ItemSet state = queue.poll();
            Map<Symbol, List<RulePtr>> d = new LinkedHashMap<>();
            for (RulePtr rp : state.closure) {
                if (!rp.isSatisfied()) {
                    d.computeIfAbsent(rp.next(), k -> new ArrayList<>()).add(rp);
                }
            }
            for (Map.Entry<Symbol, List<RulePtr>> e : d.entrySet()) {
                Symbol sym = e.getKey();
                List<RulePtr> advanced = new ArrayList<>();
                for (RulePtr rp : e.getValue()) {
                    advanced.add(rp.advance());
                }
                Set<RulePtr> kernel = Set.copyOf(advanced);
                LR0ItemSet newState = cache.get(kernel);
                if (newState == null) {
                    LinkedHashSet<RulePtr> closure = new LinkedHashSet<>(kernel);
                    for (RulePtr rp : kernel) {
                        if (!rp.isSatisfied() && !rp.next().isTerm()) {
                            closure.addAll(expandRule(rp.next(), lr0RulesByOrigin));
                        }
                    }
                    newState = new LR0ItemSet(kernel, closure);
                    cache.put(kernel, newState);
                }
                state.transitions.put(sym, newState);
                if (visited.add(newState)) {
                    queue.add(newState);
                }
            }
            if (seen.add(state)) {
                lr0ItemSets.add(state);
            }
        }
    }

    private void computeReadsRelations() {
        for (LR0ItemSet root : lr0StartStates.values()) {
            for (RulePtr rp : root.kernel) {
                Set<Symbol> end = new LinkedHashSet<>();
                end.add(Symbol.terminal("$END"));
                directlyReads.put(new Transition(root, rp.next()), end);
            }
        }
        for (LR0ItemSet state : lr0ItemSets) {
            Set<Symbol> seen = new LinkedHashSet<>();
            for (RulePtr rp : state.closure) {
                if (rp.isSatisfied()) {
                    continue;
                }
                Symbol s = rp.next();
                if (s.isTerm() || !lr0RulesByOrigin.containsKey(s)) {
                    continue;
                }
                if (!seen.add(s)) {
                    continue;
                }
                Transition nt = new Transition(state, s);
                nonterminalTransitions.add(nt);
                Set<Symbol> dr = directlyReads.computeIfAbsent(nt, k -> new LinkedHashSet<>());
                Set<Transition> r = reads.computeIfAbsent(nt, k -> new LinkedHashSet<>());
                LR0ItemSet nextState = state.transitions.get(s);
                for (RulePtr rp2 : nextState.closure) {
                    if (rp2.isSatisfied()) {
                        continue;
                    }
                    Symbol s2 = rp2.next();
                    if (s2.isTerm() || !lr0RulesByOrigin.containsKey(s2)) {
                        dr.add(s2);
                    }
                    if (nullable.contains(s2)) {
                        r.add(new Transition(nextState, s2));
                    }
                }
            }
        }
    }

    private void computeIncludesLookback() {
        for (Transition nt : nonterminalTransitions) {
            List<Transition> incl = new ArrayList<>();
            Set<Lookback> lb = lookback.computeIfAbsent(nt, k -> new LinkedHashSet<>());
            for (RulePtr rp : nt.state().closure) {
                if (!rp.rule().origin().equals(nt.symbol())) {
                    continue;
                }
                LR0ItemSet state2 = nt.state();
                List<Symbol> exp = rp.rule().expansion();
                for (int i = rp.index(); i < exp.size(); i++) {
                    Symbol s = exp.get(i);
                    Transition nt2 = new Transition(state2, s);
                    state2 = state2.transitions.get(s);
                    if (!reads.containsKey(nt2)) {
                        continue;
                    }
                    boolean allNullable = true;
                    for (int j = i + 1; j < exp.size(); j++) {
                        if (!nullable.contains(exp.get(j))) {
                            allNullable = false;
                            break;
                        }
                    }
                    if (allNullable) {
                        incl.add(nt2);
                    }
                }
                if (rp.index() == 0) {
                    for (RulePtr rp2 : state2.closure) {
                        if (rp2.rule().equals(rp.rule()) && rp2.isSatisfied()) {
                            lb.add(new Lookback(state2, rp2.rule()));
                        }
                    }
                }
            }
            for (Transition nt2 : incl) {
                includes.computeIfAbsent(nt2, k -> new LinkedHashSet<>()).add(nt);
            }
        }
    }

    private static <T> Map<T, Set<Symbol>> digraph(List<T> x, Function<T, Collection<T>> r, Function<T, Set<Symbol>> g) {
        Map<T, Set<Symbol>> f = new LinkedHashMap<>();
        Deque<T> s = new ArrayDeque<>();
        Map<T, Integer> n = new LinkedHashMap<>();
        for (T k : x) {
            n.put(k, 0);
        }
        for (T node : x) {
            if (n.get(node) == 0) {
                traverse(node, s, n, r, g, f);
            }
        }
        return f;
    }

    private static <T> void traverse(T x, Deque<T> s, Map<T, Integer> n, Function<T, Collection<T>> r, Function<T, Set<Symbol>> g, Map<T, Set<Symbol>> f) {
        s.push(x);
        int d = s.size();
        n.put(x, d);
        f.put(x, new LinkedHashSet<>(g.apply(x)));
        for (T y : r.apply(x)) {
            if (n.get(y) == 0) {
                traverse(y, s, n, r, g, f);
            }
            int nX = n.get(x);
            int nY = n.get(y);
            if (nY > 0 && nY < nX) {
                n.put(x, nY);
            }
            f.get(x).addAll(f.get(y));
        }
        if (n.get(x) == d) {
            Set<Symbol> fX = f.get(x);
            while (true) {
                T z = s.pop();
                n.put(z, -1);
                f.put(z, fX);
                if (z.equals(x)) {
                    break;
                }
            }
        }
    }

    private void computeLookaheads() {
        Map<Transition, Set<Symbol>> readSets = digraph(nonterminalTransitions, k -> reads.getOrDefault(k, new LinkedHashSet<>()),
                k -> directlyReads.getOrDefault(k, new LinkedHashSet<>()));
        Map<Transition, Set<Symbol>> followSets = digraph(nonterminalTransitions, k -> includes.getOrDefault(k, new LinkedHashSet<>()), readSets::get);
        for (Map.Entry<Transition, LinkedHashSet<Lookback>> e : lookback.entrySet()) {
            for (Lookback lb : e.getValue()) {
                for (Symbol s : followSets.get(e.getKey())) {
                    lb.state().lookaheads.computeIfAbsent(s, k -> new LinkedHashSet<>()).add(lb.rule());
                }
            }
        }
    }

    private record Conflict(LR0ItemSet itemset, Symbol la, Collection<Rule> rules) {
    }

    private void computeLalr1States() {
        List<LR0ItemSet> order = new ArrayList<>();
        List<Map<String, Act>> actionsOf = new ArrayList<>();
        List<Conflict> reduceReduce = new ArrayList<>();
        for (LR0ItemSet itemset : lr0ItemSets) {
            Map<Symbol, Act> actions = new LinkedHashMap<>();
            itemset.transitions.forEach((la, next) -> actions.put(la, new Act(true, next, null)));
            for (Map.Entry<Symbol, LinkedHashSet<Rule>> e : itemset.lookaheads.entrySet()) {
                Symbol la = e.getKey();
                Collection<Rule> rules = e.getValue();
                if (rules.size() > 1) {
                    List<Rule> p = new ArrayList<>(rules);
                    p.sort(Comparator.comparingInt((Rule r) -> r.options.priority == null ? 0 : r.options.priority).reversed());
                    int best = priority(p.get(0));
                    int secondBest = priority(p.get(1));
                    if (best > secondBest) {
                        rules = List.of(p.get(0));
                    } else {
                        reduceReduce.add(new Conflict(itemset, la, rules));
                        continue;
                    }
                }
                Rule rule = rules.iterator().next();
                if (actions.containsKey(la)) {
                    if (strict) {
                        throw LarkException.grammar("Shift/Reduce conflict for terminal " + la.name() + ". [strict-mode]\n * " + rule + "\n");
                    }
                    if (debug) {
                        LOG.warning("Shift/Reduce conflict for terminal " + la.name() + ": (resolving as shift)\n * " + rule);
                    } else {
                        LOG.fine("Shift/Reduce conflict for terminal " + la.name() + ": (resolving as shift)\n * " + rule);
                    }
                } else {
                    actions.put(la, new Act(false, null, rule));
                }
            }
            Map<String, Act> byName = new LinkedHashMap<>();
            actions.forEach((k, v) -> byName.put(k.name(), v));
            order.add(itemset);
            actionsOf.add(byName);
        }
        if (!reduceReduce.isEmpty()) {
            List<String> msgs = new ArrayList<>();
            for (Conflict c : reduceReduce) {
                StringBuilder msg = new StringBuilder("Reduce/Reduce collision in " + c.la().repr() + " between the following rules: ");
                for (Rule r : c.rules()) {
                    msg.append("\n\t- ").append(r);
                }
                if (debug) {
                    msg.append("\n    collision occurred in state: {");
                    for (RulePtr x : c.itemset().closure) {
                        msg.append("\n\t").append(x);
                    }
                    msg.append("\n    }");
                }
                msgs.add(msg.toString());
            }
            throw LarkException.grammar(String.join("\n\n", msgs));
        }
        Map<LR0ItemSet, Integer> stateToIdx = new IdentityHashMap<>();
        for (int i = 0; i < order.size(); i++) {
            stateToIdx.put(order.get(i), i);
        }
        Map<Integer, Map<String, ParseTable.Action>> intStates = new LinkedHashMap<>();
        for (int i = 0; i < order.size(); i++) {
            Map<String, ParseTable.Action> acts = new LinkedHashMap<>();
            actionsOf.get(i).forEach((k, v) -> acts.put(k, v.isShift() ? ParseTable.Action.shift(stateToIdx.get(v.next())) : ParseTable.Action.reduce(v.rule())));
            intStates.put(i, acts);
        }
        Map<String, Integer> endStates = new LinkedHashMap<>();
        for (LR0ItemSet itemset : order) {
            for (RulePtr rp : itemset.closure) {
                for (String start : lr0StartStates.keySet()) {
                    if (rp.rule().origin().name().equals("$root_" + start) && rp.isSatisfied()) {
                        endStates.put(start, stateToIdx.get(itemset));
                    }
                }
            }
        }
        Map<String, Integer> startStates = new LinkedHashMap<>();
        lr0StartStates.forEach((k, v) -> startStates.put(k, stateToIdx.get(v)));
        parseTable = new ParseTable(intStates, startStates, endStates);
    }

    private static int priority(Rule r) {
        return r.options.priority == null ? 0 : r.options.priority;
    }
}

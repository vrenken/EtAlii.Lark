package etalii.lark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** Builds the callbacks that make (and shape) the parse tree for each rule (LALR only: no ambiguity). */
final class ParseTreeBuilder {
    /** Makes a node from its children. */
    interface NodeBuilder extends Function<List<Object>, Object> {
    }

    private record Include(int index, boolean toExpand, int addNone) {
    }

    private record Entry(Rule rule, List<UnaryOperator<NodeBuilder>> chain) {
    }

    private final List<Entry> ruleBuilders = new ArrayList<>();

    ParseTreeBuilder(List<Rule> rules, boolean propagatePositions, Predicate<Object> propagateFilter, boolean maybePlaceholders) {
        for (Rule rule : rules) {
            RuleOptions options = rule.options;
            List<UnaryOperator<NodeBuilder>> chain = new ArrayList<>();
            if (options.expand1 && rule.alias() == null) {
                chain.add(ParseTreeBuilder::expandSingleChild);
            }
            UnaryOperator<NodeBuilder> cf = maybeCreateChildFilter(rule.expansion(), options.keepAllTokens, maybePlaceholders ? options.emptyIndices : null);
            if (cf != null) {
                chain.add(cf);
            }
            if (propagatePositions) {
                chain.add(nb -> propagatePositions(nb, propagateFilter));
            }
            ruleBuilders.add(new Entry(rule, chain));
        }
    }

    Map<Rule, NodeBuilder> createCallback() {
        Map<Rule, NodeBuilder> callbacks = new LinkedHashMap<>();
        for (Entry e : ruleBuilders) {
            Rule rule = e.rule();
            String name = rule.alias() != null ? rule.alias() : rule.options.templateSource != null ? rule.options.templateSource : rule.origin().name();
            NodeBuilder f = children -> new Tree(name, children);
            for (UnaryOperator<NodeBuilder> w : e.chain()) {
                f = w.apply(f);
            }
            if (callbacks.containsKey(rule)) {
                throw LarkException.grammar("Rule '" + rule + "' already exists");
            }
            callbacks.put(rule, f);
        }
        return callbacks;
    }

    private static NodeBuilder expandSingleChild(NodeBuilder nodeBuilder) {
        return children -> children.size() == 1 ? children.get(0) : nodeBuilder.apply(children);
    }

    /** The position of a child: a tree's meta or a token, the first one in the order given. */
    private static Object ppGetMeta(List<Object> children, boolean reverse, Predicate<Object> nodeFilter) {
        for (int k = 0; k < children.size(); k++) {
            Object c = children.get(reverse ? children.size() - 1 - k : k);
            if (nodeFilter != null && !nodeFilter.test(c)) {
                continue;
            }
            if (c instanceof Tree t) {
                if (!t.meta().empty) {
                    return t.meta();
                }
            } else if (c instanceof Token tok) {
                return tok;
            }
        }
        return null;
    }

    private static Integer first(Integer a, Integer b) {
        return a != null ? a : b;
    }

    private static NodeBuilder propagatePositions(NodeBuilder nodeBuilder, Predicate<Object> nodeFilter) {
        return children -> {
            Object res = nodeBuilder.apply(children);
            if (res instanceof Tree tree) {
                Meta resMeta = tree.meta();
                Object firstMeta = ppGetMeta(children, false, nodeFilter);
                if (firstMeta != null) {
                    Integer line;
                    Integer column;
                    Integer startPos;
                    if (firstMeta instanceof Meta m) {
                        line = first(m.containerLine, m.line);
                        column = first(m.containerColumn, m.column);
                        startPos = first(m.containerStartPos, m.startPos);
                    } else {
                        Token t = (Token) firstMeta;
                        line = t.line;
                        column = t.column;
                        startPos = t.startPos;
                    }
                    if (resMeta.line == null) {
                        resMeta.line = line;
                        resMeta.column = column;
                        resMeta.startPos = startPos;
                        resMeta.empty = false;
                    }
                    resMeta.containerLine = line;
                    resMeta.containerColumn = column;
                    resMeta.containerStartPos = startPos;
                }
                Object lastMeta = ppGetMeta(children, true, nodeFilter);
                if (lastMeta != null) {
                    Integer endLine;
                    Integer endColumn;
                    Integer endPos;
                    if (lastMeta instanceof Meta m) {
                        endLine = first(m.containerEndLine, m.endLine);
                        endColumn = first(m.containerEndColumn, m.endColumn);
                        endPos = first(m.containerEndPos, m.endPos);
                    } else {
                        Token t = (Token) lastMeta;
                        endLine = t.endLine;
                        endColumn = t.endColumn;
                        endPos = t.endPos;
                    }
                    if (resMeta.endLine == null) {
                        resMeta.endLine = endLine;
                        resMeta.endColumn = endColumn;
                        resMeta.endPos = endPos;
                        resMeta.empty = false;
                    }
                    resMeta.containerEndLine = endLine;
                    resMeta.containerEndColumn = endColumn;
                    resMeta.containerEndPos = endPos;
                }
            }
            return res;
        };
    }

    /** The child filter of the LALR parser: it may reuse a child's list, since no node is shared. */
    private static NodeBuilder childFilter(List<Include> toInclude, int appendNone, NodeBuilder nodeBuilder) {
        return children -> {
            List<Object> filtered = new ArrayList<>();
            for (Include inc : toInclude) {
                for (int k = 0; k < inc.addNone(); k++) {
                    filtered.add(null);
                }
                if (inc.toExpand()) {
                    List<Object> sub = ((Tree) children.get(inc.index())).children;
                    if (!filtered.isEmpty()) {
                        filtered.addAll(sub);
                    } else {
                        filtered = sub;
                    }
                } else {
                    filtered.add(children.get(inc.index()));
                }
            }
            for (int k = 0; k < appendNone; k++) {
                filtered.add(null);
            }
            return nodeBuilder.apply(filtered);
        };
    }

    private static boolean shouldExpand(Symbol sym) {
        return !sym.isTerm() && sym.name().startsWith("_");
    }

    private static UnaryOperator<NodeBuilder> maybeCreateChildFilter(List<Symbol> expansion, boolean keepAllTokens, List<Boolean> emptyIndicesIn) {
        int[] emptyIndices;
        boolean hasEmptyIndices = emptyIndicesIn != null && !emptyIndicesIn.isEmpty();
        if (hasEmptyIndices) {
            List<Integer> counts = new ArrayList<>();
            int ones = 0;
            for (boolean b : emptyIndicesIn) {
                if (b) {
                    ones++;
                } else {
                    counts.add(ones);
                    ones = 0;
                }
            }
            counts.add(ones);
            emptyIndices = counts.stream().mapToInt(Integer::intValue).toArray();
            if (emptyIndices.length != expansion.size() + 1) {
                throw new IllegalStateException("Bad empty indices");
            }
        } else {
            emptyIndices = new int[expansion.size() + 1];
        }
        List<Include> toInclude = new ArrayList<>();
        int nonesToAdd = 0;
        boolean anyExpand = false;
        for (int i = 0; i < expansion.size(); i++) {
            Symbol sym = expansion.get(i);
            nonesToAdd += emptyIndices[i];
            if (keepAllTokens || !(sym.isTerm() && sym.filterOut)) {
                boolean expand = shouldExpand(sym);
                anyExpand |= expand;
                toInclude.add(new Include(i, expand, nonesToAdd));
                nonesToAdd = 0;
            }
        }
        nonesToAdd += emptyIndices[expansion.size()];
        if (hasEmptyIndices || toInclude.size() < expansion.size() || anyExpand) {
            int finalNones = nonesToAdd;
            return nb -> childFilter(toInclude, finalNones, nb);
        }
        return null;
    }
}

package etalii.lark;

import java.util.List;
import java.util.stream.Collectors;

/** A BNF production: {@code origin: expansion} (Lark's {@code Rule}). Rules are equal when their origin and expansion are equal. */
public final class Rule {

    private final Symbol origin;
    private final List<Symbol> expansion;
    private final int order;
    private final String alias;
    /** How the rule is built into the tree. */
    public RuleOptions options;
    private String key;

    public Rule(Symbol origin, List<Symbol> expansion, int order, String alias, RuleOptions options) {
        this.origin = origin;
        this.expansion = List.copyOf(expansion);
        this.order = order;
        this.alias = alias;
        this.options = options == null ? new RuleOptions() : options;
    }

    public Symbol origin() {
        return origin;
    }

    public List<Symbol> expansion() {
        return expansion;
    }

    /** The index of the expansion among the expansions of the same rule. */
    public int order() {
        return order;
    }

    /** The alias ({@code -> name}); null for none. */
    public String alias() {
        return alias;
    }

    /** A string that identifies the rule: equal rules have equal keys. */
    public String key() {
        if (key == null) {
            StringBuilder builder = new StringBuilder(origin.key());
            for (Symbol symbol : expansion) {
                builder.append('\u0000').append(symbol.key());
            }
            key = builder.toString();
        }
        return key;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Rule rule && rule.key().equals(key());
    }

    @Override
    public int hashCode() {
        return key().hashCode();
    }

    /** {@code <origin : a b c>}. */
    @Override
    public String toString() {
        return "<" + origin.name() + " : " + expansion.stream().map(Symbol::name).collect(Collectors.joining(" ")) + ">";
    }
}

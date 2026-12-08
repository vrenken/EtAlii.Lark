package etalii.lark;

/**
 * A grammar symbol: a terminal or a rule (Lark's {@code Terminal} and {@code NonTerminal}). Symbols are equal when their
 * kind and name are equal; {@code filterOut} is not compared.
 */
public final class Symbol {

    /** The placeholder of an {@code [optional]} item that matched nothing, while a grammar is compiled; compared by identity. */
    static final Symbol EMPTY = new Symbol("__empty__", false, false);

    private final String name;
    private final boolean isTerm;
    /** For terminals: whether the token is left out of the tree (anonymous strings and {@code _TERMINALS}). */
    public boolean filterOut;

    public Symbol(String name, boolean isTerm, boolean filterOut) {
        this.name = name;
        this.isTerm = isTerm;
        this.filterOut = filterOut;
    }

    /** A terminal. */
    public static Symbol terminal(String name) {
        return new Symbol(name, true, false);
    }

    /** A terminal, left out of the tree or not. */
    public static Symbol terminal(String name, boolean filterOut) {
        return new Symbol(name, true, filterOut);
    }

    /** A rule (non-terminal). */
    public static Symbol rule(String name) {
        return new Symbol(name, false, false);
    }

    public String name() {
        return name;
    }

    public boolean isTerm() {
        return isTerm;
    }

    /** A string that identifies the symbol: equal symbols have equal keys. */
    public String key() {
        return (isTerm ? "T:" : "N:") + name;
    }

    /** The symbol with its name passed through {@code f}. */
    public Symbol renamed(java.util.function.UnaryOperator<String> f) {
        if (this == EMPTY) {
            return this;
        }
        return new Symbol(f.apply(name), isTerm, filterOut);
    }

    /** Lark's {@code repr}: {@code Terminal('NAME')} or {@code NonTerminal('name')}. */
    public String repr() {
        return (isTerm ? "Terminal" : "NonTerminal") + "(" + Utils.repr(name) + ")";
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Symbol symbol && symbol.isTerm == isTerm && symbol.name.equals(name);
    }

    @Override
    public int hashCode() {
        return name.hashCode() * 31 + (isTerm ? 1 : 0);
    }

    @Override
    public String toString() {
        return name;
    }
}

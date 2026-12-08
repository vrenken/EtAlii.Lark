package etalii.lark;

/** A definition of a terminal. */
public final class TerminalDef {
    public static final int DEFAULT_PRIORITY = 0;

    public String name;
    public LarkPattern pattern;
    public int priority;

    public TerminalDef(String name, LarkPattern pattern, int priority) {
        this.name = name;
        this.pattern = pattern;
        this.priority = priority;
    }

    public TerminalDef(String name, LarkPattern pattern) {
        this(name, pattern, DEFAULT_PRIORITY);
    }

    @Override
    public String toString() {
        return "TerminalDef(" + Utils.repr(name) + ", " + pattern + ")";
    }

    /** A user-friendly representation: the pattern for anonymous terminals, otherwise the name. */
    public String userRepr() {
        if (name.startsWith("__")) {
            return pattern.raw() != null ? pattern.raw() : name;
        }
        return name;
    }
}

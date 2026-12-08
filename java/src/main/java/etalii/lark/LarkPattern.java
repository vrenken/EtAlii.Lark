package etalii.lark;

import java.util.Objects;
import java.util.TreeSet;

/**
 * An abstraction over regular expressions. Patterns are kept in Lark's (Python) regular expression dialect and
 * translated to Java regular expressions when compiled.
 */
public abstract sealed class LarkPattern permits LarkPattern.Str, LarkPattern.Re {
    private final String value;
    private final String flags;
    private final String raw;

    protected LarkPattern(String value, String flags, String raw) {
        this.value = value;
        TreeSet<Character> sorted = new TreeSet<>();
        if (flags != null) {
            for (char c : flags.toCharArray()) {
                sorted.add(c);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (char c : sorted) {
            sb.append(c);
        }
        this.flags = sb.toString();
        this.raw = raw;
    }

    /** The literal string, or the regular expression (in Lark/Python syntax). */
    public String value() {
        return value;
    }

    /** The regular expression flags of this pattern (any of {@code imslux}), sorted. */
    public String flags() {
        return flags;
    }

    /** The pattern as written in the grammar, if known. */
    public String raw() {
        return raw;
    }

    /** "str" for literal strings, "re" for regular expressions. */
    public abstract String type();

    /** The pattern as a regular expression in Lark/Python syntax. */
    public abstract String toRegexp();

    public abstract long minWidth();

    public abstract long maxWidth();

    protected String withFlags(String regexp) {
        String result = regexp;
        for (char f : flags.toCharArray()) {
            result = "(?" + f + ":" + result + ")";
        }
        return result;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof LarkPattern p && getClass() == p.getClass() && value.equals(p.value) && flags.equals(p.flags);
    }

    @Override
    public int hashCode() {
        return Objects.hash(getClass(), value, flags);
    }

    @Override
    public String toString() {
        return Utils.repr(toRegexp());
    }

    /** A pattern that matches a literal string. */
    public static final class Str extends LarkPattern {
        public Str(String value, String flags, String raw) {
            super(value, flags, raw);
        }

        public Str(String value) {
            this(value, "", null);
        }

        @Override
        public String type() {
            return "str";
        }

        @Override
        public String toRegexp() {
            return withFlags(PyRegex.escape(value()));
        }

        @Override
        public long minWidth() {
            return Utils.codePointLength(value());
        }

        @Override
        public long maxWidth() {
            return Utils.codePointLength(value());
        }
    }

    /** A pattern that matches a regular expression. */
    public static final class Re extends LarkPattern {
        private long[] width;

        public Re(String value, String flags, String raw) {
            super(value, flags, raw);
        }

        public Re(String value) {
            this(value, "", null);
        }

        Re(String value, String flags, String raw, long[] width) {
            super(value, flags, raw);
            this.width = width;
        }

        @Override
        public String type() {
            return "re";
        }

        @Override
        public String toRegexp() {
            return withFlags(value());
        }

        long[] width() {
            if (width == null) {
                width = PyRegex.width(toRegexp());
            }
            return width;
        }

        boolean hasWidth() {
            return width != null;
        }

        @Override
        public long minWidth() {
            return width()[0];
        }

        @Override
        public long maxWidth() {
            return width()[1];
        }
    }
}

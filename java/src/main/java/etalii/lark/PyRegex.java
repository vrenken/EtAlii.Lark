package etalii.lark;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Regular expressions written in Lark's (Python {@code re}) dialect: escaping, translation to Java's dialect with
 * Python's meaning, and the width of a pattern (mirroring {@code sre_parse.getwidth}). Patterns compile with
 * {@link Pattern#UNIX_LINES}, so that {@code .} excludes only {@code \n} and {@code $} matches only before a final
 * {@code \n}, and with {@link Pattern#UNICODE_CHARACTER_CLASS}, so that {@code \w}, {@code \d} and {@code \s} are
 * Unicode-aware, as in Python 3.
 */
public final class PyRegex {

    /** The width of an unbounded pattern. */
    public static final long MAX_WIDTH = Long.MAX_VALUE;

    private static final String SPECIAL_CHARS = "()[]{}?*+-|^$\\.&~# \t\n\r\u000b\f";

    private PyRegex() {
    }

    /** Python's {@code re.escape} (3.7+). */
    public static String escape(String value) {
        StringBuilder sb = new StringBuilder(value.length() * 2);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (SPECIAL_CHARS.indexOf(c) >= 0) {
                switch (c) {
                    case '\t' -> sb.append("\\t");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\u000b' -> sb.append("\\x0B");
                    case '\f' -> sb.append("\\f");
                    case ' ' -> sb.append("\\ ");
                    default -> sb.append('\\').append(c);
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** The Java flags of Python's flag letters ({@code imsx}); other letters are accepted and ignored. */
    public static int flags(String letters) {
        int flags = 0;
        for (int i = 0; i < letters.length(); i++) {
            switch (letters.charAt(i)) {
                case 'i' -> flags |= Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
                case 'm' -> flags |= Pattern.MULTILINE;
                case 's' -> flags |= Pattern.DOTALL;
                case 'x' -> flags |= Pattern.COMMENTS;
                default -> {
                }
            }
        }
        return flags;
    }

    private static final int BASE_FLAGS = Pattern.UNIX_LINES | Pattern.UNICODE_CHARACTER_CLASS;

    private static final Map<String, String> TRANSLATIONS = new ConcurrentHashMap<>();
    private static final Map<String, Pattern> PATTERNS = new ConcurrentHashMap<>();

    /** A Python regular expression in Java's syntax, with Python's meaning. */
    public static String toJava(String pattern) {
        return TRANSLATIONS.computeIfAbsent(pattern, p -> new Translator(p).translate());
    }

    /** Compiles a Python regular expression with the flags of {@link #flags}; a {@link PatternSyntaxException} when it is no regular expression. */
    public static Pattern compile(String pattern, int flags) {
        return PATTERNS.computeIfAbsent(flags + "\u0000" + pattern, key -> Pattern.compile(toJava(pattern), flags | BASE_FLAGS));
    }

    /** Compiles a regular expression already in Java's syntax with the flags every translated expression is compiled with. */
    static Pattern compileJava(String javaPattern, int flags) {
        return Pattern.compile(javaPattern, flags | BASE_FLAGS);
    }

    /** Python's {@code re.match}: the match at the start of the text, or null. */
    public static Matcher matchStart(String pattern, String text, int flags) {
        Matcher m = compile(pattern, flags).matcher(text);
        return m.lookingAt() ? m : null;
    }

    /** Python's {@code re.fullmatch}: the match of the whole text, or null. */
    public static Matcher fullMatch(String pattern, String text, int flags) {
        Matcher m = compile(pattern, flags).matcher(text);
        return m.matches() ? m : null;
    }

    /** Python's {@code re.match} at {@code pos}: the match that starts there, or null; it may not look past {@code end}. */
    public static Matcher matchAt(Pattern compiled, String text, int pos, int end) {
        Matcher m = compiled.matcher(text);
        m.region(pos, end);
        m.useTransparentBounds(true);
        m.useAnchoringBounds(false);
        return m.lookingAt() ? m : null;
    }

    /** The minimum and maximum number of characters the pattern matches; an unbounded maximum is {@link #MAX_WIDTH}. */
    public static long[] width(String pattern) {
        try {
            return new WidthCalculator(pattern).calculate();
        } catch (IllegalArgumentException e) {
            Pattern compiled;
            try {
                compiled = compile(pattern, 0);
            } catch (PatternSyntaxException invalid) {
                throw new IllegalArgumentException(pattern, invalid);
            }
            Matcher m = compiled.matcher("");
            return m.lookingAt() ? new long[] {0, MAX_WIDTH} : new long[] {1, MAX_WIDTH};
        }
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAsciiLetter(char c) {
        return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
    }

    /** Translates the Python dialect into Java's. */
    private static final class Translator {

        private final String p;
        private final StringBuilder sb = new StringBuilder();
        private int i;
        private final Deque<Boolean> verbose = new ArrayDeque<>();
        /** Group names as Java takes them: letters and digits only. */
        private final Map<String, String> names = new HashMap<>();

        Translator(String pattern) {
            p = pattern;
        }

        private boolean verbose() {
            return !verbose.isEmpty() && verbose.peek();
        }

        String translate() {
            verbose.push(false);
            while (i < p.length()) {
                char c = p.charAt(i);
                if (verbose() && c == '#') {
                    while (i < p.length() && p.charAt(i) != '\n') {
                        sb.append(p.charAt(i++));
                    }
                    continue;
                }
                switch (c) {
                    case '\\' -> translateEscape(false);
                    case '[' -> translateClass();
                    case '(' -> translateGroupOpen();
                    case ')' -> {
                        if (verbose.size() > 1) {
                            verbose.pop();
                        }
                        sb.append(c);
                        i++;
                    }
                    case '{' -> translateBrace();
                    default -> {
                        sb.append(c);
                        i++;
                    }
                }
            }
            return sb.toString();
        }

        /** A Java group name for a Python one. */
        private String name(String python) {
            return names.computeIfAbsent(python, n -> {
                StringBuilder name = new StringBuilder("g");
                for (int k = 0; k < n.length(); k++) {
                    char c = n.charAt(k);
                    if (isAsciiLetter(c) || isAsciiDigit(c)) {
                        name.append(c);
                    } else {
                        name.append("x").append(Integer.toHexString(c)).append("x");
                    }
                }
                return name.toString();
            });
        }

        /** {@code {,n}} is {@code {0,n}}; a brace that starts no repeat is a literal in Python. */
        private void translateBrace() {
            int j = i + 1;
            int k = j;
            while (k < p.length() && isAsciiDigit(p.charAt(k))) {
                k++;
            }
            String min = p.substring(j, k);
            String max = null;
            if (k < p.length() && p.charAt(k) == ',') {
                int s = ++k;
                while (k < p.length() && isAsciiDigit(p.charAt(k))) {
                    k++;
                }
                max = p.substring(s, k);
            }
            if (k < p.length() && p.charAt(k) == '}' && !(min.isEmpty() && max == null)) {
                sb.append('{').append(min.isEmpty() ? "0" : min);
                if (max != null) {
                    sb.append(',').append(max);
                }
                sb.append('}');
                i = k + 1;
                return;
            }
            sb.append("\\{");
            i++;
        }

        private void translateGroupOpen() {
            if (i + 1 < p.length() && p.charAt(i + 1) == '?') {
                String rest = p.substring(i);
                if (rest.startsWith("(?P<")) {
                    int end = p.indexOf('>', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Unterminated group name in " + p);
                    }
                    sb.append("(?<").append(name(p.substring(i + 4, end))).append('>');
                    i = end + 1;
                    verbose.push(verbose());
                    return;
                }
                if (rest.startsWith("(?<") && !rest.startsWith("(?<=") && !rest.startsWith("(?<!")) {
                    int end = p.indexOf('>', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Unterminated group name in " + p);
                    }
                    sb.append("(?<").append(name(p.substring(i + 3, end))).append('>');
                    i = end + 1;
                    verbose.push(verbose());
                    return;
                }
                if (rest.startsWith("(?P=")) {
                    int end = p.indexOf(')', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Unterminated group reference in " + p);
                    }
                    sb.append("\\k<").append(name(p.substring(i + 4, end))).append('>');
                    i = end + 1;
                    return;
                }
                if (rest.startsWith("(?#")) {
                    int end = p.indexOf(')', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Unterminated comment in " + p);
                    }
                    i = end + 1;
                    return;
                }
                // Flag groups: (?aiLmsux-imsx:...) or (?aiLmsux)
                int j = i + 2;
                StringBuilder on = new StringBuilder();
                StringBuilder off = new StringBuilder();
                StringBuilder target = on;
                while (j < p.length() && (isAsciiLetter(p.charAt(j)) || p.charAt(j) == '-')) {
                    if (p.charAt(j) == '-') {
                        target = off;
                    } else {
                        target.append(p.charAt(j));
                    }
                    j++;
                }
                if (j > i + 2 && j < p.length() && (p.charAt(j) == ':' || p.charAt(j) == ')')) {
                    String onFlags = javaFlags(on.toString());
                    String offFlags = javaFlags(off.toString());
                    boolean v = verbose();
                    if (onFlags.contains("x")) {
                        v = true;
                    }
                    if (offFlags.contains("x")) {
                        v = false;
                    }
                    String flagText = onFlags + (offFlags.isEmpty() ? "" : "-" + offFlags);
                    if (p.charAt(j) == ':') {
                        sb.append(flagText.isEmpty() ? "(?:" : "(?" + flagText + ":");
                        verbose.push(v);
                    } else {
                        if (!flagText.isEmpty()) {
                            sb.append("(?").append(flagText).append(')');
                        }
                        if (!verbose.isEmpty()) {
                            verbose.pop();
                            verbose.push(v);
                        }
                    }
                    i = j + 1;
                    return;
                }
                if (rest.startsWith("(?:") || rest.startsWith("(?=") || rest.startsWith("(?!") || rest.startsWith("(?<=") || rest.startsWith("(?<!")
                        || rest.startsWith("(?>")) {
                    int length = rest.startsWith("(?<") ? 4 : 3;
                    sb.append(rest, 0, length);
                    i += length;
                    verbose.push(verbose());
                    return;
                }
            }
            sb.append('(');
            i++;
            verbose.push(verbose());
        }

        /** Python's flag letters as Java's: {@code i} is Unicode-aware, as in Python 3. */
        private static String javaFlags(String letters) {
            StringBuilder flags = new StringBuilder();
            for (char f : letters.toCharArray()) {
                if ("imsx".indexOf(f) >= 0 && flags.indexOf(String.valueOf(f)) < 0) {
                    flags.append(f);
                    if (f == 'i') {
                        flags.append('u');
                    }
                }
            }
            return flags.toString();
        }

        private void translateClass() {
            sb.append('[');
            i++;
            if (i < p.length() && p.charAt(i) == '^') {
                sb.append('^');
                i++;
            }
            if (i < p.length() && p.charAt(i) == ']') {
                sb.append("\\]");
                i++;
            }
            while (i < p.length()) {
                char c = p.charAt(i);
                if (c == ']') {
                    sb.append(']');
                    i++;
                    return;
                }
                if (c == '\\') {
                    translateEscape(true);
                    continue;
                }
                if (c == '[' || c == '&' || (c == ' ' || c == '#') && verbose()) {
                    // Python reads these as literals in a class; Java nests a class at '[', intersects at "&&", and in
                    // comments mode skips whitespace and comments even in a class.
                    sb.append('\\').append(c);
                    i++;
                    continue;
                }
                if (Character.isWhitespace(c) && verbose()) {
                    sb.append(String.format("\\x{%x}", (int) c));
                    i++;
                    continue;
                }
                sb.append(c);
                i++;
            }
            throw new IllegalArgumentException("Unterminated character class in " + p);
        }

        private void translateEscape(boolean inClass) {
            if (i + 1 >= p.length()) {
                throw new IllegalArgumentException("Pattern ends with a backslash: " + p);
            }
            char n = p.charAt(i + 1);
            switch (n) {
                case 'Z' -> {
                    sb.append(inClass ? "Z" : "\\z");
                    i += 2;
                }
                case 'v' -> {
                    sb.append("\\x0B");
                    i += 2;
                }
                case 'b' -> {
                    sb.append(inClass ? "\\x08" : "\\b");
                    i += 2;
                }
                case 'U' -> {
                    if (i + 10 > p.length()) {
                        throw new IllegalArgumentException("Bad \\U escape in " + p);
                    }
                    sb.append("\\x{").append(p, i + 2, i + 10).append('}');
                    i += 10;
                }
                case 'N' -> throw new IllegalArgumentException("Named unicode escapes (\\N{...}) are not supported: " + p);
                default -> {
                    if (isAsciiDigit(n) && n != '0' && !inClass) {
                        // A back reference: up to two digits.
                        int j = i + 1;
                        while (j < p.length() && j < i + 3 && isAsciiDigit(p.charAt(j))) {
                            j++;
                        }
                        sb.append("\\").append(p, i + 1, j);
                        if (j < p.length() && isAsciiDigit(p.charAt(j))) {
                            sb.append("(?:)");
                        }
                        i = j;
                        return;
                    }
                    if (n == '0') {
                        // Python's \0 and up to two more octal digits.
                        int j = i + 2;
                        while (j < p.length() && j < i + 4 && p.charAt(j) >= '0' && p.charAt(j) <= '7') {
                            j++;
                        }
                        sb.append(String.format("\\x{%x}", Integer.parseInt("0" + p.substring(i + 2, j), 8)));
                        i = j;
                        return;
                    }
                    sb.append('\\').append(n);
                    i += 2;
                }
            }
        }
    }

    /** Computes the width of a Python regular expression, mirroring {@code sre_parse.getwidth}. */
    private static final class WidthCalculator {

        private final String p;
        private int i;
        private final Map<String, long[]> namedGroups = new HashMap<>();
        private final Map<Integer, long[]> groups = new HashMap<>();
        private int groupCount;
        private final Deque<Boolean> verbose = new ArrayDeque<>();

        WidthCalculator(String pattern) {
            p = pattern;
        }

        private boolean verbose() {
            return !verbose.isEmpty() && verbose.peek();
        }

        long[] calculate() {
            verbose.push(false);
            long[] width = parseAlternation();
            if (i < p.length()) {
                throw new IllegalArgumentException("Unbalanced parenthesis in " + p);
            }
            return width;
        }

        private static long add(long a, long b) {
            return a >= MAX_WIDTH - b ? MAX_WIDTH : a + b;
        }

        private static long mul(long a, long b) {
            if (a == 0 || b == 0) {
                return 0;
            }
            if (a >= MAX_WIDTH / b) {
                return MAX_WIDTH;
            }
            return a * b;
        }

        private long[] parseAlternation() {
            long lo = Long.MAX_VALUE;
            long hi = 0;
            while (true) {
                long[] w = parseSequence();
                lo = Math.min(lo, w[0]);
                hi = Math.max(hi, w[1]);
                if (i < p.length() && p.charAt(i) == '|') {
                    i++;
                    continue;
                }
                break;
            }
            return new long[] {lo, hi};
        }

        private void skipVerbose() {
            while (verbose() && i < p.length()) {
                char c = p.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                } else if (c == '#') {
                    while (i < p.length() && p.charAt(i) != '\n') {
                        i++;
                    }
                } else {
                    break;
                }
            }
        }

        private long[] parseSequence() {
            long lo = 0;
            long hi = 0;
            while (true) {
                skipVerbose();
                if (i >= p.length() || p.charAt(i) == '|' || p.charAt(i) == ')') {
                    break;
                }
                long[] w = parseItem();
                lo = add(lo, w[0]);
                hi = add(hi, w[1]);
            }
            return new long[] {lo, hi};
        }

        private long[] parseItem() {
            long[] w = parseAtom();
            long lo = w[0];
            long hi = w[1];
            while (true) {
                skipVerbose();
                if (i >= p.length()) {
                    break;
                }
                char c = p.charAt(i);
                long min;
                long max;
                if (c == '*') {
                    min = 0;
                    max = MAX_WIDTH;
                    i++;
                } else if (c == '+') {
                    min = 1;
                    max = MAX_WIDTH;
                    i++;
                } else if (c == '?') {
                    min = 0;
                    max = 1;
                    i++;
                } else if (c == '{') {
                    long[] repeat = tryParseRepeat();
                    if (repeat == null) {
                        break;
                    }
                    min = repeat[0];
                    max = repeat[1];
                } else {
                    break;
                }
                if (i < p.length() && (p.charAt(i) == '?' || p.charAt(i) == '+')) {
                    i++;
                }
                lo = mul(lo, min);
                hi = max >= MAX_WIDTH && hi > 0 ? MAX_WIDTH : mul(hi, max);
            }
            return new long[] {lo, hi};
        }

        private long[] tryParseRepeat() {
            int j = i + 1;
            int start = j;
            while (j < p.length() && isAsciiDigit(p.charAt(j))) {
                j++;
            }
            String minText = p.substring(start, j);
            String maxText = null;
            if (j < p.length() && p.charAt(j) == ',') {
                j++;
                int s2 = j;
                while (j < p.length() && isAsciiDigit(p.charAt(j))) {
                    j++;
                }
                maxText = p.substring(s2, j);
            }
            if (j >= p.length() || p.charAt(j) != '}' || minText.isEmpty() && maxText == null) {
                return null;
            }
            long min = minText.isEmpty() ? 0 : Long.parseLong(minText);
            long max = maxText == null ? min : maxText.isEmpty() ? MAX_WIDTH : Long.parseLong(maxText);
            i = j + 1;
            return new long[] {min, max};
        }

        private long[] parseAtom() {
            char c = p.charAt(i);
            switch (c) {
                case '(':
                    return parseGroup();
                case '[':
                    skipClass();
                    return new long[] {1, 1};
                case '^':
                case '$':
                    i++;
                    return new long[] {0, 0};
                case '\\':
                    return parseEscape();
                case '*':
                case '+':
                case '?':
                    throw new IllegalArgumentException("Nothing to repeat in " + p);
                default:
                    i++;
                    return new long[] {1, 1};
            }
        }

        private long[] parseEscape() {
            if (i + 1 >= p.length()) {
                throw new IllegalArgumentException("Bad escape at end of " + p);
            }
            char n = p.charAt(i + 1);
            switch (n) {
                case 'A', 'Z', 'b', 'B', 'z', 'G' -> {
                    i += 2;
                    return new long[] {0, 0};
                }
                case 'x' -> {
                    i += 4;
                    return new long[] {1, 1};
                }
                case 'u' -> {
                    i += 6;
                    return new long[] {1, 1};
                }
                case 'U' -> {
                    i += 10;
                    return new long[] {1, 1};
                }
                case 'p', 'P' -> {
                    if (i + 2 < p.length() && p.charAt(i + 2) == '{') {
                        int end = p.indexOf('}', i);
                        if (end < 0) {
                            throw new IllegalArgumentException("Bad \\p escape in " + p);
                        }
                        i = end + 1;
                    } else {
                        i += 3;
                    }
                    return new long[] {1, 1};
                }
                case 'N' -> {
                    int end = p.indexOf('}', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Bad \\N escape in " + p);
                    }
                    i = end + 1;
                    return new long[] {1, 1};
                }
                case '0' -> {
                    int j = i + 2;
                    while (j < p.length() && j < i + 4 && p.charAt(j) >= '0' && p.charAt(j) <= '7') {
                        j++;
                    }
                    i = j;
                    return new long[] {1, 1};
                }
                default -> {
                    if (isAsciiDigit(n)) {
                        int j = i + 1;
                        while (j < p.length() && j < i + 3 && isAsciiDigit(p.charAt(j))) {
                            j++;
                        }
                        int group = Integer.parseInt(p.substring(i + 1, j));
                        i = j;
                        long[] w = groups.get(group);
                        if (w != null) {
                            return w;
                        }
                        throw new IllegalArgumentException("Invalid group reference in " + p);
                    }
                    i += 2;
                    return new long[] {1, 1};
                }
            }
        }

        private void skipClass() {
            i++;
            if (i < p.length() && p.charAt(i) == '^') {
                i++;
            }
            if (i < p.length() && p.charAt(i) == ']') {
                i++;
            }
            while (i < p.length()) {
                char c = p.charAt(i);
                if (c == '\\') {
                    i += 2;
                    continue;
                }
                i++;
                if (c == ']') {
                    return;
                }
            }
            throw new IllegalArgumentException("Unterminated character set in " + p);
        }

        private long[] parseGroup() {
            int start = i;
            i++;
            String name = null;
            boolean capturing = true;
            boolean zeroWidth = false;
            boolean v = verbose();
            if (i < p.length() && p.charAt(i) == '?') {
                i++;
                if (i >= p.length()) {
                    throw new IllegalArgumentException("Unexpected end of pattern " + p);
                }
                char c = p.charAt(i);
                if (c == ':' || c == '>') {
                    capturing = false;
                    i++;
                } else if (c == '=' || c == '!') {
                    capturing = false;
                    zeroWidth = true;
                    i++;
                } else if (c == '<' && i + 1 < p.length() && (p.charAt(i + 1) == '=' || p.charAt(i + 1) == '!')) {
                    capturing = false;
                    zeroWidth = true;
                    i += 2;
                } else if (c == '#') {
                    int end = p.indexOf(')', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Missing ) in " + p);
                    }
                    i = end + 1;
                    return new long[] {0, 0};
                } else if (c == 'P' && i + 1 < p.length() && p.charAt(i + 1) == '=') {
                    int end = p.indexOf(')', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Missing ) in " + p);
                    }
                    String refName = p.substring(i + 2, end);
                    i = end + 1;
                    long[] w = namedGroups.get(refName);
                    if (w != null) {
                        return w;
                    }
                    throw new IllegalArgumentException("Unknown group name in " + p);
                } else if (c == 'P' && i + 1 < p.length() && p.charAt(i + 1) == '<' || c == '<') {
                    i += c == 'P' ? 2 : 1;
                    int end = p.indexOf('>', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Missing > in " + p);
                    }
                    name = p.substring(i, end);
                    i = end + 1;
                } else if (c == '(') {
                    int end = p.indexOf(')', i);
                    if (end < 0) {
                        throw new IllegalArgumentException("Missing ) in " + p);
                    }
                    i = end + 1;
                    verbose.push(v);
                    long[] w = parseAlternation();
                    verbose.pop();
                    expect(')');
                    if (p.substring(start, i).indexOf('|') < 0) {
                        w[0] = 0;
                    }
                    return w;
                } else {
                    boolean flagsOn = true;
                    while (i < p.length() && (isAsciiLetter(p.charAt(i)) || p.charAt(i) == '-')) {
                        if (p.charAt(i) == '-') {
                            flagsOn = false;
                        } else if (p.charAt(i) == 'x') {
                            v = flagsOn;
                        }
                        i++;
                    }
                    if (i >= p.length()) {
                        throw new IllegalArgumentException("Unexpected end of pattern " + p);
                    }
                    if (p.charAt(i) == ')') {
                        i++;
                        if (!verbose.isEmpty()) {
                            verbose.pop();
                            verbose.push(v);
                        }
                        return new long[] {0, 0};
                    }
                    if (p.charAt(i) != ':') {
                        throw new IllegalArgumentException("Unknown extension in " + p);
                    }
                    i++;
                    capturing = false;
                }
            }
            int groupIndex = capturing ? ++groupCount : 0;
            verbose.push(v);
            long[] width = parseAlternation();
            verbose.pop();
            expect(')');
            if (capturing) {
                groups.put(groupIndex, width);
                if (name != null) {
                    namedGroups.put(name, width);
                }
            }
            return zeroWidth ? new long[] {0, 0} : width;
        }

        private void expect(char c) {
            if (i >= p.length() || p.charAt(i) != c) {
                throw new IllegalArgumentException("Expected '" + c + "' in " + p);
            }
            i++;
        }
    }
}

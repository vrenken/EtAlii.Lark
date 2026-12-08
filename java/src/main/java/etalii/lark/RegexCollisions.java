package etalii.lark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds collisions between regular expression terminals of the same priority (strict mode, and warnings). Upstream
 * Lark computes the intersection of the expressions with {@code interegular}; like EtAlii.Lark for .NET, this samples
 * strings from each expression's structure and checks whether a sample fully matches both. A reported collision is
 * always real, but some may go undetected.
 */
final class RegexCollisions {
    private static final int MAX_COLLISIONS_TO_SHOW = 8;
    private static final Logger LOG = Logger.getLogger("etalii.lark");

    private RegexCollisions() {
    }

    static void check(List<TerminalDef> terminals, int flags, boolean strict) {
        Map<Integer, List<TerminalDef>> groups = new LinkedHashMap<>();
        for (TerminalDef t : terminals) {
            if (t.pattern instanceof LarkPattern.Re) {
                groups.computeIfAbsent(t.priority, k -> new ArrayList<>()).add(t);
            }
        }
        int found = 0;
        for (List<TerminalDef> list : groups.values()) {
            for (int i = 0; i < list.size(); i++) {
                for (int j = i + 1; j < list.size(); j++) {
                    TerminalDef a = list.get(i);
                    TerminalDef b = list.get(j);
                    String example = findOverlap(a, b, flags);
                    if (example == null) {
                        example = findOverlap(b, a, flags);
                    }
                    if (example == null) {
                        continue;
                    }
                    String message = "Collision between Terminals " + a.name + " and " + b.name + ". ";
                    String exampleText = "Example of a string matched by both: " + Utils.repr(example);
                    if (strict) {
                        throw LarkException.lex(message + "\n" + exampleText);
                    }
                    LOG.warning(message + " The lexer will choose between them arbitrarily.\n" + exampleText);
                    if (++found >= MAX_COLLISIONS_TO_SHOW) {
                        LOG.warning("Found " + MAX_COLLISIONS_TO_SHOW + " regex collisions, will not check for more.");
                        return;
                    }
                }
            }
        }
    }

    private static String findOverlap(TerminalDef a, TerminalDef b, int flags) {
        String ra = a.pattern.toRegexp();
        String rb = b.pattern.toRegexp();
        for (String sample : RegexSampler.samples(ra)) {
            if (sample.isEmpty()) {
                continue;
            }
            if (PyRegex.fullMatch(ra, sample, flags) != null && PyRegex.fullMatch(rb, sample, flags) != null) {
                return sample;
            }
        }
        return null;
    }
}

/** Makes a bounded set of strings that (likely) match a regular expression in Lark's (Python) dialect. */
final class RegexSampler {
    private static final int LIMIT = 256;
    private static final String ALPHABET = "aAbBzZ09_ -+*/.,:;!?#$%&@'\"\\()[]{}<>=|^~`\t\n\r\u00e9\u00a3\u03b1";

    private RegexSampler() {
    }

    private interface Node {
        List<String> enumerate();
    }

    private record Literal(List<String> options) implements Node {
        @Override
        public List<String> enumerate() {
            return options;
        }
    }

    private static final class Seq implements Node {
        final List<Node> items = new ArrayList<>();

        @Override
        public List<String> enumerate() {
            List<String> acc = List.of("");
            for (Node item : items) {
                List<String> options = take(item.enumerate(), LIMIT);
                if (options.isEmpty()) {
                    return List.of();
                }
                List<String> next = new ArrayList<>();
                outer:
                for (String prefix : acc) {
                    for (String o : options) {
                        if (next.size() >= LIMIT) {
                            break outer;
                        }
                        next.add(prefix + o);
                    }
                }
                acc = next;
            }
            return acc;
        }
    }

    private static final class Alt implements Node {
        final List<Node> options = new ArrayList<>();

        @Override
        public List<String> enumerate() {
            List<List<String>> lists = new ArrayList<>();
            int max = 0;
            for (Node o : options) {
                List<String> e = take(o.enumerate(), LIMIT);
                lists.add(e);
                max = Math.max(max, e.size());
            }
            List<String> result = new ArrayList<>();
            for (int i = 0; i < max && result.size() < LIMIT; i++) {
                for (List<String> e : lists) {
                    if (i < e.size()) {
                        result.add(e.get(i));
                    }
                }
            }
            return result;
        }
    }

    private record Repeat(Node node, int min, int max) implements Node {
        @Override
        public List<String> enumerate() {
            Set<Integer> counts = new LinkedHashSet<>();
            for (int c : new int[] {min, min + 1, min + 2, min + 3}) {
                if (c <= max) {
                    counts.add(c);
                }
            }
            List<String> options = take(node.enumerate(), 16);
            List<String> result = new ArrayList<>();
            for (int count : counts) {
                Seq seq = new Seq();
                for (int i = 0; i < count; i++) {
                    seq.items.add(new Literal(options));
                }
                result.addAll(take(seq.enumerate(), LIMIT / 4));
            }
            return result;
        }
    }

    private static List<String> take(List<String> list, int n) {
        return list.size() <= n ? list : list.subList(0, n);
    }

    static List<String> samples(String pattern) {
        Node node;
        try {
            node = new Parser(pattern).parse();
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return List.of();
        }
        return take(new ArrayList<>(new LinkedHashSet<>(node.enumerate())), LIMIT * 4);
    }

    private record Escape(Node node, IntPredicate pred) {
    }

    private static boolean isWhiteSpace(int ch) {
        return Character.isWhitespace(ch) || Character.isSpaceChar(ch) || ch == 0x85;
    }

    private static final class Parser {
        private static final Pattern QUANTIFIER = Pattern.compile("^(\\d*)(,(\\d*))?$");
        private final String s;
        private int pos;
        private boolean ignoreCase;
        private boolean dotAll;
        private boolean verbose;

        Parser(String s) {
            this.s = s;
        }

        Node parse() {
            Node node = parseAlt();
            if (pos < s.length()) {
                throw new IllegalArgumentException("Unbalanced parenthesis");
            }
            return node;
        }

        private boolean atEnd() {
            return pos >= s.length();
        }

        private Node parseAlt() {
            Alt alt = new Alt();
            alt.options.add(parseSeq());
            while (!atEnd() && s.charAt(pos) == '|') {
                pos++;
                alt.options.add(parseSeq());
            }
            return alt.options.size() == 1 ? alt.options.get(0) : alt;
        }

        private Node parseSeq() {
            Seq seq = new Seq();
            while (!atEnd() && s.charAt(pos) != '|' && s.charAt(pos) != ')') {
                if (verbose) {
                    char c = s.charAt(pos);
                    if (isWhiteSpace(c)) {
                        pos++;
                        continue;
                    }
                    if (c == '#') {
                        while (!atEnd() && s.charAt(pos) != '\n') {
                            pos++;
                        }
                        continue;
                    }
                }
                Node atom = parseAtom();
                if (atom == null) {
                    continue;
                }
                seq.items.add(parseQuantifier(atom));
            }
            return seq;
        }

        private Node parseQuantifier(Node atom) {
            if (atEnd()) {
                return atom;
            }
            int min;
            int max;
            switch (s.charAt(pos)) {
                case '*' -> {
                    min = 0;
                    max = Integer.MAX_VALUE;
                    pos++;
                }
                case '+' -> {
                    min = 1;
                    max = Integer.MAX_VALUE;
                    pos++;
                }
                case '?' -> {
                    min = 0;
                    max = 1;
                    pos++;
                }
                case '{' -> {
                    int close = s.indexOf('}', pos);
                    String body = close < 0 ? null : s.substring(pos + 1, close);
                    Matcher m = body == null ? null : QUANTIFIER.matcher(body);
                    if (m == null || !m.matches() || (m.group(1).isEmpty() && m.group(2) == null)) {
                        return atom;
                    }
                    min = !m.group(1).isEmpty() ? Integer.parseInt(m.group(1)) : 0;
                    max = m.group(2) == null ? min : !m.group(3).isEmpty() ? Integer.parseInt(m.group(3)) : Integer.MAX_VALUE;
                    pos = close + 1;
                }
                default -> {
                    return atom;
                }
            }
            if (!atEnd() && (s.charAt(pos) == '?' || s.charAt(pos) == '+')) {
                pos++;
            }
            return new Repeat(atom, min, max);
        }

        private Node parseAtom() {
            char c = s.charAt(pos++);
            return switch (c) {
                case '(' -> parseGroup();
                case '[' -> parseClass();
                case '.' -> charsMatching(ch -> dotAll || ch != '\n');
                case '^', '$' -> null;
                case '\\' -> {
                    Escape e = parseEscape(false);
                    yield e == null ? null : e.node;
                }
                default -> character(c);
            };
        }

        private Node character(char c) {
            char upper = Character.toUpperCase(c);
            char lower = Character.toLowerCase(c);
            if (ignoreCase && upper != lower) {
                return new Literal(List.of(String.valueOf(c), String.valueOf(Character.isUpperCase(c) ? lower : upper)));
            }
            return new Literal(List.of(String.valueOf(c)));
        }

        private static Node charsMatching(IntPredicate pred) {
            List<String> chars = new ArrayList<>();
            for (char ch : ALPHABET.toCharArray()) {
                if (pred.test(ch)) {
                    chars.add(String.valueOf(ch));
                }
            }
            return new Literal(chars);
        }

        private Node parseGroup() {
            boolean savedIgnoreCase = ignoreCase;
            boolean savedDotAll = dotAll;
            boolean savedVerbose = verbose;
            boolean lookaround = false;
            if (!atEnd() && s.charAt(pos) == '?') {
                pos++;
                char c = s.charAt(pos);
                if (c == ':') {
                    pos++;
                } else if (c == 'P' && s.charAt(pos + 1) == '<') {
                    pos = s.indexOf('>', pos) + 1;
                } else if (c == 'P' && s.charAt(pos + 1) == '=') {
                    throw new IllegalArgumentException("Backreferences are not supported");
                } else if (c == '<' && (s.charAt(pos + 1) == '=' || s.charAt(pos + 1) == '!')) {
                    pos += 2;
                    lookaround = true;
                } else if (c == '<') {
                    pos = s.indexOf('>', pos) + 1;
                } else if (c == '=' || c == '!') {
                    pos++;
                    lookaround = true;
                } else if (c == '#') {
                    pos = s.indexOf(')', pos) + 1;
                    return null;
                } else if (c == '(') {
                    throw new IllegalArgumentException("Conditionals are not supported");
                } else {
                    int start = pos;
                    while (!atEnd() && s.charAt(pos) != ':' && s.charAt(pos) != ')') {
                        pos++;
                    }
                    String flags = s.substring(start, pos);
                    String on = flags.split("-", -1)[0];
                    if (on.contains("i")) {
                        ignoreCase = true;
                    }
                    if (on.contains("s")) {
                        dotAll = true;
                    }
                    if (on.contains("x")) {
                        verbose = true;
                    }
                    if (s.charAt(pos) == ')') {
                        pos++;
                        return null;
                    }
                    pos++;
                }
            }
            Node inner = parseAlt();
            if (atEnd() || s.charAt(pos) != ')') {
                throw new IllegalArgumentException("Missing )");
            }
            pos++;
            ignoreCase = savedIgnoreCase;
            dotAll = savedDotAll;
            verbose = savedVerbose;
            return lookaround ? null : inner;
        }

        private Escape single(char ch) {
            return new Escape(character(ch), x -> x == ch);
        }

        private static Escape cls(IntPredicate pred) {
            return new Escape(charsMatching(pred), pred);
        }

        private static boolean isWord(int ch) {
            return Character.isLetterOrDigit(ch) || ch == '_';
        }

        private Escape parseEscape(boolean inClass) {
            char c = s.charAt(pos++);
            switch (c) {
                case 'd':
                    return cls(Character::isDigit);
                case 'D':
                    return cls(ch -> !Character.isDigit(ch));
                case 'w':
                    return cls(Parser::isWord);
                case 'W':
                    return cls(ch -> !isWord(ch));
                case 's':
                    return cls(RegexSampler::isWhiteSpace);
                case 'S':
                    return cls(ch -> !isWhiteSpace(ch));
                case 'B', 'A', 'Z', 'z', 'G':
                    return null;
                case 'n':
                    return single('\n');
                case 't':
                    return single('\t');
                case 'r':
                    return single('\r');
                case 'f':
                    return single('\f');
                case 'v':
                    return single('\u000b');
                case 'a':
                    return single('\u0007');
                case 'b':
                    return inClass ? single('\b') : null;
                case '0':
                    return single('\0');
                case 'x':
                    return single((char) Integer.parseInt(take(2), 16));
                case 'u':
                    return single((char) Integer.parseInt(take(4), 16));
                case 'U': {
                    String str = new String(Character.toChars(Integer.parseInt(take(8), 16)));
                    return new Escape(new Literal(List.of(str)), ch -> str.length() == 1 && ch == str.charAt(0));
                }
                case 'p', 'P': {
                    int close = s.indexOf('}', pos);
                    String name = s.substring(pos + 1, close);
                    pos = close + 1;
                    Pattern regex = Pattern.compile("\\" + c + "{" + name + "}");
                    return cls(ch -> regex.matcher(String.valueOf((char) ch)).find());
                }
                default:
                    if (Character.isDigit(c)) {
                        throw new IllegalArgumentException("Backreferences are not supported");
                    }
                    return single(c);
            }
        }

        private String take(int n) {
            String result = s.substring(pos, pos + n);
            pos += n;
            return result;
        }

        private Node parseClass() {
            boolean negate = false;
            if (s.charAt(pos) == '^') {
                negate = true;
                pos++;
            }
            List<IntPredicate> preds = new ArrayList<>();
            StringBuilder explicitChars = new StringBuilder();
            boolean first = true;
            while (s.charAt(pos) != ']' || first) {
                first = false;
                char lo;
                if (s.charAt(pos) == '\\') {
                    pos++;
                    Escape esc = parseEscape(true);
                    if (esc == null) {
                        continue;
                    }
                    List<String> samples = esc.node.enumerate();
                    String sample = samples.isEmpty() ? null : samples.get(0);
                    if (sample != null && sample.length() == 1 && s.charAt(pos) == '-' && s.charAt(pos + 1) != ']') {
                        lo = sample.charAt(0);
                    } else {
                        preds.add(esc.pred);
                        for (String ch : samples) {
                            explicitChars.append(ch);
                        }
                        continue;
                    }
                } else {
                    lo = s.charAt(pos++);
                }
                if (s.charAt(pos) == '-' && s.charAt(pos + 1) != ']') {
                    pos++;
                    char hi;
                    if (s.charAt(pos) == '\\') {
                        pos++;
                        Escape esc = parseEscape(true);
                        hi = esc == null ? lo : esc.node.enumerate().get(0).charAt(0);
                    } else {
                        hi = s.charAt(pos++);
                    }
                    char l = lo;
                    char h = hi;
                    preds.add(ch -> ch >= l && ch <= h);
                    explicitChars.append(l).append(h).append((char) ((l + h) / 2));
                } else {
                    char l = lo;
                    preds.add(ch -> ch == l);
                    explicitChars.append(l);
                }
            }
            pos++;
            boolean negated = negate;
            boolean folds = ignoreCase;
            IntPredicate matches = ch -> {
                boolean m = false;
                for (IntPredicate p : preds) {
                    if (p.test(ch) || (folds && (p.test(Character.toLowerCase(ch)) || p.test(Character.toUpperCase(ch))))) {
                        m = true;
                        break;
                    }
                }
                return negated != m;
            };
            String pool = negate ? ALPHABET : explicitChars + ALPHABET;
            LinkedHashSet<Character> distinct = new LinkedHashSet<>();
            for (char ch : pool.toCharArray()) {
                distinct.add(ch);
            }
            List<String> candidates = new ArrayList<>();
            for (char ch : distinct) {
                if (matches.test(ch)) {
                    candidates.add(String.valueOf(ch));
                }
            }
            return new Literal(candidates);
        }
    }
}

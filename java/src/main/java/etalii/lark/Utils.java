package etalii.lark;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Small helpers shared by the classes, mirroring {@code lark.utils}. */
public final class Utils {

    private Utils() {
    }

    /** Groups the items by key, keeping the order in which the keys first appear (Lark's {@code classify}). */
    public static <T, K, V> Map<K, List<V>> classify(Iterable<T> items, Function<T, K> key, Function<T, V> value) {
        Map<K, List<V>> map = new LinkedHashMap<>();
        for (T item : items) {
            map.computeIfAbsent(key.apply(item), k -> new ArrayList<>()).add(value.apply(item));
        }
        return map;
    }

    /** Breadth-first search that visits every node once; {@code id} gives the identity of a node. */
    public static <T> List<T> bfs(Iterable<T> initial, Function<T, Iterable<T>> expand, Function<T, Object> id) {
        Set<Object> visited = new HashSet<>();
        List<T> queue = new ArrayList<>();
        for (T i : initial) {
            if (visited.add(id.apply(i))) {
                queue.add(i);
            }
        }
        List<T> result = new ArrayList<>();
        for (int head = 0; head < queue.size(); head++) {
            T node = queue.get(head);
            for (T next : expand.apply(node)) {
                if (visited.add(id.apply(next))) {
                    queue.add(next);
                }
            }
            result.add(node);
        }
        return result;
    }

    /** Splits {@code n} up into smaller factors and summands at most {@code maxFactor} (Lark's {@code small_factors}). */
    public static List<int[]> smallFactors(int n, int maxFactor) {
        if (n <= maxFactor) {
            List<int[]> result = new ArrayList<>();
            result.add(new int[] {n, 0});
            return result;
        }
        for (int a = maxFactor; a >= 2; a--) {
            int r = n / a;
            int b = n % a;
            if (a + b <= maxFactor) {
                List<int[]> result = smallFactors(r, maxFactor);
                result.add(new int[] {a, b});
                return result;
            }
        }
        throw new IllegalStateException("Failed to factorize " + n);
    }

    /** Python's {@code str.isupper()}. */
    public static boolean isUpper(String s) {
        boolean cased = false;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isLowerCase(c) || Character.isTitleCase(c)) {
                return false;
            }
            if (Character.isUpperCase(c)) {
                cased = true;
            }
        }
        return cased;
    }

    private static final Pattern ID_START = Pattern.compile("^[\\p{Lu}\\p{Ll}\\p{Lt}\\p{Lm}\\p{Lo}\\p{Mn}\\p{Mc}\\p{Pc}_]*$");
    private static final Pattern ID_CONTINUE = Pattern.compile("^[\\p{Lu}\\p{Ll}\\p{Lt}\\p{Lm}\\p{Lo}\\p{Mn}\\p{Mc}\\p{Pc}\\p{Nd}\\p{Nl}_]*$");

    /** Lark's {@code is_id_start}: every character is a letter, a mark, connector punctuation or {@code _}. */
    public static boolean isIdStart(String s) {
        return ID_START.matcher(s).matches();
    }

    /** Lark's {@code is_id_continue}: like {@link #isIdStart}, plus decimal digits and letter numbers. */
    public static boolean isIdContinue(String s) {
        return ID_CONTINUE.matcher(s).matches();
    }

    /** Python's {@code repr()} of a string. */
    public static String repr(String s) {
        char quote = s.indexOf('\'') >= 0 && s.indexOf('"') < 0 ? '"' : '\'';
        StringBuilder out = new StringBuilder().append(quote);
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\\') {
                out.append("\\\\");
            } else if (cp == '\n') {
                out.append("\\n");
            } else if (cp == '\r') {
                out.append("\\r");
            } else if (cp == '\t') {
                out.append("\\t");
            } else if (cp == quote) {
                out.append('\\').append(quote);
            } else if (cp < 0x20 || cp == 0x7f) {
                out.append(String.format("\\x%02x", cp));
            } else {
                out.appendCodePoint(cp);
            }
        }
        return out.append(quote).toString();
    }

    /** Python's {@code str.expandtabs()}. */
    public static String expandTabs(String s) {
        if (s.indexOf('\t') < 0) {
            return s;
        }
        StringBuilder out = new StringBuilder();
        int column = 0;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c == '\t') {
                int spaces = 8 - (column % 8);
                out.append(" ".repeat(spaces));
                column += spaces;
            } else {
                out.appendCodePoint(c);
                column = c == '\n' || c == '\r' ? 0 : column + 1;
            }
        }
        return out.toString();
    }

    /** The number of code points in the string, which is what Python's {@code len()} counts. */
    public static int codePointLength(String s) {
        return s.codePointCount(0, s.length());
    }

    /** Compares strings by code point, as Python does. */
    public static int compareStrings(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            int x = a.codePointAt(i);
            int y = b.codePointAt(j);
            if (x != y) {
                return x < y ? -1 : 1;
            }
            i += Character.charCount(x);
            j += Character.charCount(y);
        }
        return Integer.compare(a.length() - i, b.length() - j);
    }

    /** The strings, sorted by code point and without duplicates. */
    public static List<String> sortedUnique(Collection<String> values) {
        TreeSet<String> set = new TreeSet<>(Utils::compareStrings);
        set.addAll(values);
        return new ArrayList<>(set);
    }
}

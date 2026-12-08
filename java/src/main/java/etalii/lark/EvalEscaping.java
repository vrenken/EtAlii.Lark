package etalii.lark;

/** Evaluates the escapes in grammar literals, as upstream Lark does with Python's {@code literal_eval}. */
final class EvalEscaping {
    private EvalEscaping() {
    }

    static String eval(String s) {
        StringBuilder w = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char n = s.charAt(i);
            w.append(n);
            if (n == '\\') {
                if (i + 1 >= s.length()) {
                    throw LarkException.grammar("Literal ended unexpectedly (bad escaping): `" + s + "`");
                }
                char n2 = s.charAt(++i);
                if (n2 == '\\') {
                    w.append("\\\\");
                } else if ("Uuxnftr".indexOf(n2) < 0) {
                    w.append('\\');
                }
                w.append(n2);
            }
        }
        String str = w.toString().replace("\\\"", "\"").replace("'", "\\'");
        try {
            return literalEval(str);
        } catch (IllegalArgumentException e) {
            throw new LarkException("GrammarError", s + ": " + e.getMessage(), e);
        }
    }

    private static String literalEval(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                sb.append(c);
                continue;
            }
            if (i + 1 >= s.length()) {
                throw new IllegalArgumentException("EOL while scanning string literal");
            }
            char e = s.charAt(++i);
            switch (e) {
                case '\n' -> {
                }
                case '\\' -> sb.append('\\');
                case '\'' -> sb.append('\'');
                case '"' -> sb.append('"');
                case 'a' -> sb.append('\u0007');
                case 'b' -> sb.append('\b');
                case 'f' -> sb.append('\f');
                case 'n' -> sb.append('\n');
                case 'r' -> sb.append('\r');
                case 't' -> sb.append('\t');
                case 'v' -> sb.append('\u000b');
                case 'x' -> {
                    sb.append((char) hex(s, i, 2));
                    i += 2;
                }
                case 'u' -> {
                    sb.append((char) hex(s, i, 4));
                    i += 4;
                }
                case 'U' -> {
                    int cp = hex(s, i, 8);
                    i += 8;
                    if (cp > 0x10FFFF || cp < 0) {
                        throw new IllegalArgumentException("illegal Unicode character");
                    }
                    sb.appendCodePoint(cp);
                }
                case 'N' -> throw new IllegalArgumentException("\\N{...} escapes are not supported");
                default -> {
                    if (e >= '0' && e <= '7') {
                        int value = e - '0';
                        int count = 1;
                        while (count < 3 && i + 1 < s.length() && s.charAt(i + 1) >= '0' && s.charAt(i + 1) <= '7') {
                            value = value * 8 + (s.charAt(++i) - '0');
                            count++;
                        }
                        sb.append((char) value);
                    } else {
                        sb.append('\\').append(e);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static int hex(String s, int i, int digits) {
        String hex = s.substring(i + 1, Math.min(i + 1 + digits, s.length()));
        String message = "truncated \\" + s.charAt(i) + "X".repeat(digits) + " escape";
        if (hex.length() != digits) {
            throw new IllegalArgumentException(message);
        }
        for (char c : hex.toCharArray()) {
            if (Character.digit(c, 16) < 0) {
                throw new IllegalArgumentException(message);
            }
        }
        return (int) Long.parseLong(hex, 16);
    }
}

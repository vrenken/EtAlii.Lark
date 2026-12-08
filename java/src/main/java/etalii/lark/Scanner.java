package etalii.lark;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Matches text against one combined regular expression of several terminals. */
final class Scanner {
    /** A match: its text and its terminal. */
    record Match(String value, String type) {
    }

    final List<TerminalDef> terminals;
    final Set<String> allowedTypes;
    private final Pattern regex;
    private final List<String> groups = new ArrayList<>();
    private final List<String> names = new ArrayList<>();

    Scanner(List<TerminalDef> terminals, int flags) {
        this.terminals = terminals;
        this.allowedTypes = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < terminals.size(); i++) {
            TerminalDef t = terminals.get(i);
            allowedTypes.add(t.name);
            if (i > 0) {
                sb.append('|');
            }
            String group = "zzlarkterminal" + i;
            groups.add(group);
            names.add(t.name);
            sb.append("(?<").append(group).append('>').append(PyRegex.toJava(t.pattern.toRegexp())).append(')');
        }
        regex = PyRegex.compileJava("(?:" + sb + ")", flags);
    }

    private String type(Matcher m) {
        for (int i = 0; i < groups.size(); i++) {
            if (m.start(groups.get(i)) >= 0) {
                return names.get(i);
            }
        }
        return null;
    }

    Match match(String text, int pos) {
        Matcher m = PyRegex.matchAt(regex, text, pos, text.length());
        if (m == null) {
            return null;
        }
        String type = type(m);
        return type == null ? null : new Match(m.group(), type);
    }

    String fullMatch(String text) {
        Matcher m = regex.matcher(text);
        if (!m.matches()) {
            return null;
        }
        return type(m);
    }
}

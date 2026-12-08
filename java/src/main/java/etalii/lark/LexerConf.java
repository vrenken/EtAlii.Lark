package etalii.lark;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** The configuration of a lexer. */
public final class LexerConf implements Cloneable {
    private List<TerminalDef> terminals;
    private Map<String, TerminalDef> terminalsByName;
    public Collection<String> ignore;
    public PostLex postLex;
    public Map<String, UnaryOperator<Token>> callbacks;
    /** Flags of {@link java.util.regex.Pattern} applied to all terminals (Lark's {@code g_regex_flags}). */
    public int regexFlags;
    public boolean skipValidation;
    public boolean strict;

    public LexerConf(List<TerminalDef> terminals, Collection<String> ignore, PostLex postLex, Map<String, UnaryOperator<Token>> callbacks, int regexFlags,
            boolean skipValidation, boolean strict) {
        setTerminals(terminals);
        if (terminalsByName.size() != terminals.size()) {
            throw new IllegalArgumentException("Duplicate terminal names");
        }
        this.ignore = ignore == null ? List.of() : ignore;
        this.postLex = postLex;
        this.callbacks = callbacks == null ? Map.of() : callbacks;
        this.regexFlags = regexFlags;
        this.skipValidation = skipValidation;
        this.strict = strict;
    }

    private void setTerminals(List<TerminalDef> value) {
        terminals = value;
        terminalsByName = new LinkedHashMap<>();
        for (TerminalDef t : value) {
            terminalsByName.put(t.name, t);
        }
    }

    public List<TerminalDef> terminals() {
        return terminals;
    }

    public Map<String, TerminalDef> terminalsByName() {
        return terminalsByName;
    }

    LexerConf withTerminals(List<TerminalDef> value) {
        LexerConf copy = copy();
        copy.setTerminals(value);
        return copy;
    }

    LexerConf copy() {
        try {
            return (LexerConf) clone();
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }
}

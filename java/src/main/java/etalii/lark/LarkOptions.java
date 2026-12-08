package etalii.lark;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/** The options of a {@link Lark} parser. The parser is always LALR(1): Earley and CYK are not ported. */
public final class LarkOptions implements Cloneable {

    /** The lexer: {@code BASIC} matches every terminal, {@code CONTEXTUAL} only those the parser accepts in its state. */
    public enum LexerKind {
        BASIC, CONTEXTUAL
    }

    /** How priorities are used. */
    public enum PriorityMode {
        NORMAL, INVERT, NONE
    }

    public List<String> start = List.of("start");
    public boolean debug;
    /** Refuses shift/reduce conflicts and collisions between regular expressions. */
    public boolean strict;
    public boolean keepAllTokens;
    public PostLex postLex;
    public LexerKind lexer = LexerKind.CONTEXTUAL;
    public PriorityMode priority = PriorityMode.NORMAL;
    public boolean propagatePositions;
    public Predicate<Object> propagatePositionsFilter;
    public Map<String, UnaryOperator<Token>> lexerCallbacks = new LinkedHashMap<>();
    public boolean maybePlaceholders = true;
    public Consumer<TerminalDef> editTerminals;
    /** Flags of {@link java.util.regex.Pattern} for every terminal (Lark's {@code g_regex_flags}). */
    public int regexFlags;
    public List<GrammarLoader> importPaths = new ArrayList<>();
    public String sourcePath;

    public LarkOptions copy() {
        try {
            LarkOptions copy = (LarkOptions) clone();
            copy.lexerCallbacks = new LinkedHashMap<>(lexerCallbacks);
            copy.importPaths = new ArrayList<>(importPaths);
            return copy;
        } catch (CloneNotSupportedException e) {
            throw new IllegalStateException(e);
        }
    }

    void validate() {
        if (start == null || start.isEmpty()) {
            throw LarkException.configuration("At least one start rule is required");
        }
    }
}

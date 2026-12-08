package etalii.lark;

import java.util.ArrayList;
import java.util.List;

/** How a rule is built into the tree. */
public final class RuleOptions {

    /** The {@code !} modifier: keep all tokens. */
    public boolean keepAllTokens;
    /** The {@code ?} modifier: inline the rule when it has a single child. */
    public boolean expand1;
    /** The priority ({@code rule.N:}); null for none. */
    public Integer priority;
    /** The template the rule was created from; null for none. */
    public String templateSource;
    /** For each position of the expansion before {@code [optional]} items were removed: whether it was removed. */
    public List<Boolean> emptyIndices = new ArrayList<>();

    public RuleOptions() {
    }

    public RuleOptions(boolean keepAllTokens, boolean expand1, Integer priority, String templateSource, List<Boolean> emptyIndices) {
        this.keepAllTokens = keepAllTokens;
        this.expand1 = expand1;
        this.priority = priority;
        this.templateSource = templateSource;
        this.emptyIndices = emptyIndices == null ? new ArrayList<>() : new ArrayList<>(emptyIndices);
    }

    public RuleOptions copy() {
        return new RuleOptions(keepAllTokens, expand1, priority, templateSource, emptyIndices);
    }
}

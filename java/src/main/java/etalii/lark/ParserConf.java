package etalii.lark;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The configuration of a parser: its rules, the callbacks that build the tree, and its start rules. */
public final class ParserConf {
    public final List<Rule> rules;
    public Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks;
    public final List<String> start;

    public ParserConf(List<Rule> rules, Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks, List<String> start) {
        this.rules = rules;
        this.callbacks = callbacks == null ? new LinkedHashMap<>() : callbacks;
        this.start = start;
    }
}

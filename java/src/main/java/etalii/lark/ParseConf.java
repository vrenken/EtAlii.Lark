package etalii.lark;

import java.util.Map;

/** The configuration of one LALR parse: its table, callbacks and start symbol. */
public final class ParseConf {
    public final ParseTable parseTable;
    /** The callbacks that build the tree; null makes every reduction a plain list. */
    public final Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks;
    public final Map<String, java.util.function.UnaryOperator<Token>> tokenCallbacks;
    public final String start;
    public final int startState;
    public final int endState;

    public ParseConf(ParseTable parseTable, Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks, Map<String, java.util.function.UnaryOperator<Token>> tokenCallbacks,
            String start) {
        this.parseTable = parseTable;
        this.callbacks = callbacks;
        this.tokenCallbacks = tokenCallbacks;
        this.start = start;
        Integer s = parseTable.startStates.get(start);
        if (s == null) {
            throw LarkException.configuration("Unknown start rule " + start + ". Must be one of " + parseTable.startStates.keySet());
        }
        this.startState = s;
        this.endState = parseTable.endStates.get(start);
    }

    ParseConf withoutCallbacks() {
        return new ParseConf(parseTable, null, null, start);
    }
}

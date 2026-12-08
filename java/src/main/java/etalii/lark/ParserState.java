package etalii.lark;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;

/** The state of an LALR parse: the state stack and the value stack. */
public final class ParserState {
    public ParseConf parseConf;
    public LexerThread lexer;
    public final List<Integer> stateStack;
    public final List<Object> valueStack;

    public ParserState(ParseConf parseConf, LexerThread lexer, List<Integer> stateStack, List<Object> valueStack) {
        this.parseConf = parseConf;
        this.lexer = lexer;
        if (stateStack != null && !stateStack.isEmpty()) {
            this.stateStack = stateStack;
        } else {
            this.stateStack = new ArrayList<>();
            this.stateStack.add(parseConf.startState);
        }
        this.valueStack = valueStack != null ? valueStack : new ArrayList<>();
    }

    /** The current state: the top of the state stack. */
    public int position() {
        return stateStack.get(stateStack.size() - 1);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ParserState s && stateStack.size() == s.stateStack.size() && position() == s.position();
    }

    @Override
    public int hashCode() {
        return Objects.hash(stateStack.size(), position());
    }

    public ParserState copy(boolean deepCopyValues) {
        List<Object> values = new ArrayList<>(valueStack.size());
        for (Object v : valueStack) {
            values.add(deepCopyValues ? Tree.deepCopyValue(v) : v);
        }
        return new ParserState(parseConf, lexer, new ArrayList<>(stateStack), values);
    }

    public ParserState copy() {
        return copy(true);
    }

    /** Feeds a token to the parser; the result when the end token completes the parse, else null. */
    public Object feedToken(Token token, boolean isEnd) {
        Map<Integer, Map<String, ParseTable.Action>> states = parseConf.parseTable.states;
        int endState = parseConf.endState;
        Map<Rule, ParseTreeBuilder.NodeBuilder> callbacks = parseConf.callbacks;
        while (true) {
            int state = stateStack.get(stateStack.size() - 1);
            ParseTable.Action action = states.get(state).get(token.type);
            if (action == null) {
                Set<String> expected = new LinkedHashSet<>();
                for (String k : states.get(state).keySet()) {
                    if (Utils.isUpper(k)) {
                        expected.add(k);
                    }
                }
                throw new UnexpectedToken(token, expected, this, null);
            }
            if (action.isShift()) {
                stateStack.add(action.state());
                Map<String, UnaryOperator<Token>> tc = parseConf.tokenCallbacks;
                UnaryOperator<Token> f = tc == null ? null : tc.get(token.type);
                valueStack.add(f != null ? f.apply(token) : token);
                return null;
            }
            Rule rule = action.rule();
            int size = rule.expansion().size();
            List<Object> s;
            if (size > 0) {
                List<Object> tail = valueStack.subList(valueStack.size() - size, valueStack.size());
                s = new ArrayList<>(tail);
                tail.clear();
                stateStack.subList(stateStack.size() - size, stateStack.size()).clear();
            } else {
                s = new ArrayList<>();
            }
            Object value = callbacks != null ? callbacks.get(rule).apply(s) : s;
            ParseTable.Action goTo = states.get(stateStack.get(stateStack.size() - 1)).get(rule.origin().name());
            stateStack.add(goTo.state());
            valueStack.add(value);
            if (isEnd && stateStack.get(stateStack.size() - 1) == endState) {
                return valueStack.get(valueStack.size() - 1);
            }
        }
    }
}

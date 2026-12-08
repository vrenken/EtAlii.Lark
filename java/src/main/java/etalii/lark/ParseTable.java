package etalii.lark;

import java.util.Map;

/** The LALR(1) parse table: for each state, the action on each terminal or rule name. */
public final class ParseTable {

    /** An action: shift to a state, or reduce by a rule. */
    public record Action(boolean isShift, int state, Rule rule) {
        public static Action shift(int state) {
            return new Action(true, state, null);
        }

        public static Action reduce(Rule rule) {
            return new Action(false, -1, rule);
        }

        @Override
        public String toString() {
            return isShift ? "(Shift, " + state + ")" : "(Reduce, " + rule + ")";
        }
    }

    public final Map<Integer, Map<String, Action>> states;
    public final Map<String, Integer> startStates;
    public final Map<String, Integer> endStates;

    public ParseTable(Map<Integer, Map<String, Action>> states, Map<String, Integer> startStates, Map<String, Integer> endStates) {
        this.states = states;
        this.startStates = startStates;
        this.endStates = endStates;
    }
}

package etalii.lark;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * A parse tree: the name of a rule or alias, and its children (Lark's {@code Tree}). A child is a {@link Tree}, a
 * {@link Token}, or null, the placeholder {@code maybePlaceholders} puts in place of a missing {@code [optional]} item.
 */
public final class Tree {

    /** The name of the rule or alias. */
    public String data;
    /** The matched subrules, tokens and placeholders. */
    public List<Object> children;
    private Meta meta;

    public Tree(String data, List<Object> children) {
        this(data, children, null);
    }

    public Tree(String data, List<Object> children, Meta meta) {
        this.data = data;
        this.children = children;
        this.meta = meta;
    }

    /** The position of the tree (empty unless {@code propagatePositions} was on). */
    public Meta meta() {
        if (meta == null) {
            meta = new Meta();
        }
        return meta;
    }

    public void setMeta(Meta value) {
        meta = value;
    }

    /** A deep copy: trees, tokens and lists are copied, the meta is shared. */
    public Tree deepCopy() {
        return (Tree) deepCopyValue(this);
    }

    /** A shallow copy, with a list of its own. */
    public Tree copy() {
        return new Tree(data, new ArrayList<>(children), meta);
    }

    static Object deepCopyValue(Object value) {
        if (value instanceof Tree t) {
            List<Object> children = new ArrayList<>(t.children.size());
            for (Object c : t.children) {
                children.add(deepCopyValue(c));
            }
            return new Tree(t.data, children, t.meta);
        }
        if (value instanceof Token token) {
            return token.copy();
        }
        if (value instanceof List<?> list) {
            List<Object> copy = new ArrayList<>(list.size());
            for (Object c : list) {
                copy.add(deepCopyValue(c));
            }
            return copy;
        }
        return value;
    }

    /** Whether a position was set. */
    public boolean hasMeta() {
        return meta != null && !meta.empty;
    }

    /** An indented representation of the tree (Lark's {@code pretty}). */
    public String pretty(String indent) {
        StringBuilder out = new StringBuilder();
        Deque<Object[]> stack = new ArrayDeque<>();
        stack.push(new Object[] {this, 0});
        while (!stack.isEmpty()) {
            Object[] top = stack.pop();
            Object node = top[0];
            int level = (Integer) top[1];
            if (!(node instanceof Tree tree)) {
                out.append(indent.repeat(level)).append(node == null ? "None" : ((Token) node).value).append('\n');
                continue;
            }
            out.append(indent.repeat(level)).append(tree.data);
            if (tree.children.size() == 1 && !(tree.children.get(0) instanceof Tree)) {
                Object c = tree.children.get(0);
                out.append('\t').append(c == null ? "None" : ((Token) c).value).append('\n');
            } else {
                out.append('\n');
                for (int i = tree.children.size() - 1; i >= 0; i--) {
                    stack.push(new Object[] {tree.children.get(i), level + 1});
                }
            }
        }
        return out.toString();
    }

    /** All subtrees, bottom-up: every tree after its children (Lark's {@code iter_subtrees}). */
    public List<Tree> iterSubtrees() {
        List<Tree> queue = new ArrayList<>(List.of(this));
        Map<Tree, Boolean> seen = new IdentityHashMap<>();
        List<Tree> ordered = new ArrayList<>();
        for (int i = 0; i < queue.size(); i++) {
            Tree subtree = queue.get(i);
            if (seen.containsKey(subtree)) {
                continue;
            }
            seen.put(subtree, true);
            ordered.add(subtree);
            for (int j = subtree.children.size() - 1; j >= 0; j--) {
                if (subtree.children.get(j) instanceof Tree c && !seen.containsKey(c)) {
                    queue.add(c);
                }
            }
        }
        Collections.reverse(ordered);
        return ordered;
    }

    /** All subtrees, top-down, in the order of {@link #pretty} (Lark's {@code iter_subtrees_topdown}). */
    public List<Tree> iterSubtreesTopdown() {
        Deque<Tree> stack = new ArrayDeque<>(List.of(this));
        List<Tree> result = new ArrayList<>();
        while (!stack.isEmpty()) {
            Tree t = stack.pop();
            result.add(t);
            for (int j = t.children.size() - 1; j >= 0; j--) {
                if (t.children.get(j) instanceof Tree c) {
                    stack.push(c);
                }
            }
        }
        return result;
    }

    /** The subtrees for which the predicate holds, bottom-up (Lark's {@code find_pred}). */
    public List<Tree> findPred(Predicate<Tree> pred) {
        return iterSubtrees().stream().filter(pred).toList();
    }

    /** The subtrees with the given data, bottom-up (Lark's {@code find_data}). */
    public List<Tree> findData(String name) {
        return findPred(t -> t.data.equals(name));
    }

    /** All non-tree children, in order, for which the predicate holds (Lark's {@code scan_values}); they are tokens. */
    public List<Token> scanValues(Predicate<Token> pred) {
        List<Token> result = new ArrayList<>();
        for (Object value : scanAll(v -> pred.test((Token) v))) {
            result.add((Token) value);
        }
        return result;
    }

    /** All non-tree children, in order, for which the predicate holds, whatever they are (grammar trees hold symbols and patterns). */
    public List<Object> scanAll(Predicate<Object> pred) {
        List<Object> result = new ArrayList<>();
        Deque<Object> stack = new ArrayDeque<>();
        for (int i = children.size() - 1; i >= 0; i--) {
            stack.push(children.get(i) == null ? NULL : children.get(i));
        }
        while (!stack.isEmpty()) {
            Object c = stack.pop();
            if (c instanceof Tree t) {
                for (int j = t.children.size() - 1; j >= 0; j--) {
                    stack.push(t.children.get(j) == null ? NULL : t.children.get(j));
                }
            } else {
                Object value = c == NULL ? null : c;
                if (pred.test(value)) {
                    result.add(value);
                }
            }
        }
        return result;
    }

    private static final Object NULL = new Object();

    /** The tokens of the given type, in order (Lark's {@code find_token}). */
    public List<Token> findToken(String type) {
        return scanValues(v -> v != null && v.type.equals(type));
    }

    /** Inlines the children that are trees with any of the given data; whether anything changed. */
    public boolean expandKidsByData(String... names) {
        boolean changed = false;
        List<String> wanted = List.of(names);
        for (int i = children.size() - 1; i >= 0; i--) {
            if (children.get(i) instanceof Tree child && wanted.contains(child.data)) {
                children.remove(i);
                children.addAll(i, child.children);
                changed = true;
            }
        }
        return changed;
    }

    /** Whether two nodes are equal: trees by data and children, tokens by type and value. */
    public static boolean nodesEqual(Object a, Object b) {
        Deque<Object[]> stack = new ArrayDeque<>();
        stack.push(new Object[] {a, b});
        while (!stack.isEmpty()) {
            Object[] pair = stack.pop();
            Object x = pair[0];
            Object y = pair[1];
            if (x == null || y == null) {
                if (x != y) {
                    return false;
                }
            } else if (x instanceof Token tx) {
                if (!(y instanceof Token ty) || !tx.sameAs(ty)) {
                    return false;
                }
            } else if (!(x instanceof Tree)) {
                if (!x.equals(y)) {
                    return false;
                }
            } else {
                Tree tx = (Tree) x;
                if (!(y instanceof Tree ty) || !tx.data.equals(ty.data) || tx.children.size() != ty.children.size()) {
                    return false;
                }
                for (int i = 0; i < tx.children.size(); i++) {
                    stack.push(new Object[] {tx.children.get(i), ty.children.get(i)});
                }
            }
        }
        return true;
    }

    /** A hash of a node that agrees with {@link #nodesEqual}. */
    public static int nodeHash(Object node) {
        if (node == null) {
            return 0;
        }
        if (node instanceof Token token) {
            return token.type.hashCode() * 31 + token.value.hashCode();
        }
        if (node instanceof Tree tree) {
            int h = tree.data.hashCode();
            for (Object c : tree.children) {
                h = h * 31 + nodeHash(c);
            }
            return h;
        }
        return node.hashCode();
    }

    /** Lark's {@code repr} of a node. */
    public static String reprNode(Object node) {
        if (node == null) {
            return "None";
        }
        if (node instanceof Token token) {
            return token.repr();
        }
        if (node instanceof Symbol symbol) {
            return symbol.repr();
        }
        if (!(node instanceof Tree tree)) {
            return node.toString();
        }
        return "Tree(" + Utils.repr(tree.data) + ", [" + tree.children.stream().map(Tree::reprNode).collect(Collectors.joining(", ")) + "])";
    }

    @Override
    public String toString() {
        return reprNode(this);
    }
}

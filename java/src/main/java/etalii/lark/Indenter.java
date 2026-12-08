package etalii.lark;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;

/** A post-lexer that adds indent and dedent tokens after newlines, as Python's grammar needs. */
public abstract class Indenter implements PostLex {
    private int parenLevel;
    private List<Integer> indentLevel = new ArrayList<>(List.of(0));

    protected Indenter() {
    }

    public abstract String nlType();

    public abstract Collection<String> openParenTypes();

    public abstract Collection<String> closeParenTypes();

    public abstract String indentType();

    public abstract String dedentType();

    public abstract int tabLen();

    public int parenLevel() {
        return parenLevel;
    }

    private int top() {
        return indentLevel.get(indentLevel.size() - 1);
    }

    protected void handleNl(Token token, Deque<Token> out) {
        if (parenLevel > 0) {
            return;
        }
        out.add(token);
        String value = token.value;
        String indentStr = value.substring(value.lastIndexOf('\n') + 1);
        int indent = 0;
        for (char c : indentStr.toCharArray()) {
            if (c == ' ') {
                indent++;
            } else if (c == '\t') {
                indent += tabLen();
            }
        }
        if (indent > top()) {
            indentLevel.add(indent);
            out.add(Token.newBorrowPos(indentType(), indentStr, token));
        } else {
            while (indent < top()) {
                indentLevel.remove(indentLevel.size() - 1);
                out.add(Token.newBorrowPos(dedentType(), indentStr, token));
            }
            if (indent != top()) {
                throw new LarkException("DedentError", "Unexpected dedent to column " + indent + ". Expected dedent to " + top());
            }
        }
    }

    private void processToken(Token t, Deque<Token> out) {
        if (t.type.equals(nlType())) {
            handleNl(t, out);
        } else {
            out.add(t);
        }
        if (openParenTypes().contains(t.type)) {
            parenLevel++;
        } else if (closeParenTypes().contains(t.type)) {
            parenLevel--;
            if (parenLevel < 0) {
                throw new IllegalStateException("Unbalanced parentheses");
            }
        }
    }

    private void finish(Token token, Deque<Token> out) {
        while (indentLevel.size() > 1) {
            indentLevel.remove(indentLevel.size() - 1);
            out.add(token != null ? Token.newBorrowPos(dedentType(), "", token) : new Token(dedentType(), "", 0, 0, 0, 0, 0, 0));
        }
    }

    @Override
    public Iterator<Token> process(Iterator<Token> stream) {
        if (tabLen() <= 0) {
            throw new IllegalArgumentException("tabLen must be greater than zero");
        }
        parenLevel = 0;
        indentLevel = new ArrayList<>(List.of(0));
        Deque<Token> out = new ArrayDeque<>();
        return new Iterator<>() {
            private Token last;
            private boolean finished;

            @Override
            public boolean hasNext() {
                while (out.isEmpty() && !finished) {
                    if (stream.hasNext()) {
                        Token t = stream.next();
                        last = t;
                        processToken(t, out);
                    } else {
                        finish(last, out);
                        finished = true;
                    }
                }
                return !out.isEmpty();
            }

            @Override
            public Token next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                return out.poll();
            }
        };
    }

    @Override
    public Collection<String> alwaysAccept() {
        return List.of(nlType());
    }

    /** The indenter of Python's grammar. */
    public static class Python extends Indenter {
        @Override
        public String nlType() {
            return "_NEWLINE";
        }

        @Override
        public Collection<String> openParenTypes() {
            return List.of("LPAR", "LSQB", "LBRACE");
        }

        @Override
        public Collection<String> closeParenTypes() {
            return List.of("RPAR", "RSQB", "RBRACE");
        }

        @Override
        public String indentType() {
            return "_INDENT";
        }

        @Override
        public String dedentType() {
            return "_DEDENT";
        }

        @Override
        public int tabLen() {
            return 8;
        }
    }
}

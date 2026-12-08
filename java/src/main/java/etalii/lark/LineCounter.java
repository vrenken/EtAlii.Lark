package etalii.lark;

import java.util.Objects;

/** Keeps track of line and column information. */
public final class LineCounter {
    public final char newlineChar;
    public int charPos;
    public int line = 1;
    public int column = 1;
    public int lineStartPos;

    public LineCounter(char newlineChar) {
        this.newlineChar = newlineChar;
    }

    public LineCounter() {
        this('\n');
    }

    /** Consumes a token and calculates the new line and column. */
    public void feed(String token, boolean testNewline) {
        if (testNewline) {
            int newlines = 0;
            int last = -1;
            for (int i = 0; i < token.length(); i++) {
                if (token.charAt(i) == newlineChar) {
                    newlines++;
                    last = i;
                }
            }
            if (newlines > 0) {
                line += newlines;
                lineStartPos = charPos + last + 1;
            }
        }
        charPos += token.length();
        column = charPos - lineStartPos + 1;
    }

    /** Consumes a slice and calculates the new line and column. */
    public void feed(TextSlice slice, boolean testNewline) {
        if (testNewline) {
            int newlines = slice.count(newlineChar);
            if (newlines > 0) {
                line += newlines;
                lineStartPos = charPos + (slice.rindex(newlineChar) - slice.start()) + 1;
            }
        }
        charPos += slice.length();
        column = charPos - lineStartPos + 1;
    }

    public LineCounter copy() {
        LineCounter copy = new LineCounter(newlineChar);
        copy.charPos = charPos;
        copy.line = line;
        copy.column = column;
        copy.lineStartPos = lineStartPos;
        return copy;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof LineCounter l && charPos == l.charPos && newlineChar == l.newlineChar;
    }

    @Override
    public int hashCode() {
        return Objects.hash(charPos, newlineChar);
    }
}

package etalii.lark;

/**
 * A piece of the text, produced by the lexer (Lark's {@code Token}). Offsets are into the Java string (UTF-16 code
 * units), so {@code text.substring(startPos, endPos)} is the matched text; {@code line} and {@code column} start at 1,
 * columns counting UTF-16 code units as well. Two tokens are equal ({@link #sameAs}) when their type and value are.
 */
public final class Token {

    /** The name of the terminal. */
    public String type;
    /** The matched text. */
    public String value;
    public Integer startPos;
    public Integer line;
    public Integer column;
    public Integer endLine;
    public Integer endColumn;
    public Integer endPos;

    public Token(String type, String value) {
        this(type, value, null, null, null, null, null, null);
    }

    public Token(String type, String value, Integer startPos, Integer line, Integer column, Integer endLine, Integer endColumn, Integer endPos) {
        this.type = type;
        this.value = value;
        this.startPos = startPos;
        this.line = line;
        this.column = column;
        this.endLine = endLine;
        this.endColumn = endColumn;
        this.endPos = endPos;
    }

    /** A token with the position of another (Lark's {@code Token.new_borrow_pos}). */
    public static Token newBorrowPos(String type, String value, Token borrow) {
        return new Token(type, value, borrow.startPos, borrow.line, borrow.column, borrow.endLine, borrow.endColumn, borrow.endPos);
    }

    /** A copy with another type and/or value, at the same position (Lark's {@code Token.update}). */
    public Token update(String newType, String newValue) {
        return newBorrowPos(newType != null ? newType : type, newValue != null ? newValue : value, this);
    }

    public Token copy() {
        return new Token(type, value, startPos, line, column, endLine, endColumn, endPos);
    }

    /** Whether the other token has the same type and value. */
    public boolean sameAs(Token other) {
        return type.equals(other.type) && value.equals(other.value);
    }

    @Override
    public String toString() {
        return value;
    }

    /** Lark's {@code repr}: {@code Token('NAME', 'value')}. */
    public String repr() {
        return "Token(" + Utils.repr(type) + ", " + Utils.repr(value) + ")";
    }
}

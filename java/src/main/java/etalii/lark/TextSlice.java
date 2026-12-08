package etalii.lark;

/**
 * A view of a string, between the start and end indices; never a copy. Lark accepts a slice as input when the lexer is
 * basic or contextual.
 */
public record TextSlice(String text, int start, int end) {

    public TextSlice {
        if (text == null) {
            throw new IllegalArgumentException("text");
        }
        if (start < 0) {
            start += text.length();
            if (start < 0) {
                throw new IndexOutOfBoundsException("start");
            }
        }
        if (end < 0) {
            end += text.length();
        }
        if (end > text.length() || end < 0) {
            throw new IndexOutOfBoundsException("end");
        }
        if (start > text.length()) {
            throw new IndexOutOfBoundsException("start");
        }
    }

    public TextSlice(String text, int start) {
        this(text, start, text.length());
    }

    public static TextSlice of(String text) {
        return new TextSlice(text, 0, text.length());
    }

    public int length() {
        return end - start;
    }

    public boolean isCompleteText() {
        return start == 0 && end == text.length();
    }

    public int count(char c) {
        int count = 0;
        for (int i = start; i < end; i++) {
            if (text.charAt(i) == c) {
                count++;
            }
        }
        return count;
    }

    public int rindex(char c) {
        for (int i = end - 1; i >= start; i--) {
            if (text.charAt(i) == c) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public String toString() {
        return text.substring(start, end);
    }
}

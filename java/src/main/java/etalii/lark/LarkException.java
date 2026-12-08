package etalii.lark;

/** The base of all of the package's errors (Lark's {@code LarkError}); {@link #larkName} is the Lark exception it stands for. */
public class LarkException extends RuntimeException {

    private final String larkName;

    public LarkException(String larkName, String message) {
        super(message);
        this.larkName = larkName;
    }

    public LarkException(String larkName, String message, Throwable cause) {
        super(message, cause);
        this.larkName = larkName;
    }

    /** The name of the Lark exception: {@code GrammarError}, {@code LexError}, {@code ConfigurationError}, {@code ParseError}, ... */
    public String larkName() {
        return larkName;
    }

    /** Invalid options. */
    public static LarkException configuration(String message) {
        return new LarkException("ConfigurationError", message);
    }

    /** An invalid grammar. */
    public static LarkException grammar(String message) {
        return new LarkException("GrammarError", message);
    }

    /** A lexer error, such as a terminal that cannot be compiled. */
    public static LarkException lex(String message) {
        return new LarkException("LexError", message);
    }

    /** A parse error that is no unexpected input. */
    public static LarkException parse(String message) {
        return new LarkException("ParseError", message);
    }

    /** Whether Lark would raise the error as a {@code ParseError} (including {@code UnexpectedToken} and {@code UnexpectedEOF}). */
    public boolean isParseError() {
        return larkName.equals("ParseError") || larkName.equals("UnexpectedToken") || larkName.equals("UnexpectedEOF");
    }

    /** Whether Lark would raise the error as a {@code LexError} (including {@code UnexpectedCharacters}). */
    public boolean isLexError() {
        return larkName.equals("LexError") || larkName.equals("UnexpectedCharacters");
    }
}

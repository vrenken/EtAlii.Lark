package etalii.lark;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;

/** Post-processes the token stream of the lexer, for example to add indentation tokens. */
public interface PostLex {
    Iterator<Token> process(Iterator<Token> stream);

    /** The terminals the contextual lexer must always accept, because the post-lexer consumes them. */
    default Collection<String> alwaysAccept() {
        return List.of();
    }
}

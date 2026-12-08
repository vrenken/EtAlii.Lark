package etalii.lark;

import java.util.List;

/** The position of a tree in the text, set when {@code propagatePositions} is on (Lark's {@code Meta}). Offsets and columns as for {@link Token}. */
public final class Meta {

    /** True until a position is set. */
    public boolean empty = true;
    public Integer line;
    public Integer column;
    public Integer startPos;
    public Integer endLine;
    public Integer endColumn;
    public Integer endPos;
    /** The position of the tree including the tokens that were filtered out of it. */
    public Integer containerLine;
    public Integer containerColumn;
    public Integer containerStartPos;
    public Integer containerEndLine;
    public Integer containerEndColumn;
    public Integer containerEndPos;
    /** The expansion that matched. */
    public List<Symbol> origExpansion;
    public boolean matchTree;
}

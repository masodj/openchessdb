package cz.technecium.openchessdb.db.pgn;

import java.util.ArrayList;
import java.util.List;

/** One move of a line with its annotations. */
public final class PgnMove {
    public String san;
    /** Comment standing before the move (start of a line, or after a variation); null if none. */
    public String commentBefore;
    /** Comment following the move; null if none. */
    public String commentAfter;
    /** Numeric annotation glyphs; 1..6 are ! ? !! ?? !? ?!. */
    public final List<Integer> nags = new ArrayList<>(0);
    /** Alternatives to this move, each played from the position before it. */
    public final List<PgnLine> variations = new ArrayList<>(0);

    public PgnMove(String san) {
        this.san = san;
    }
}

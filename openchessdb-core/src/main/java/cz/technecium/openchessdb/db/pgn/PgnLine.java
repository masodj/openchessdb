package cz.technecium.openchessdb.db.pgn;

import java.util.ArrayList;
import java.util.List;

/** A sequence of moves: the main line of a game or a variation. */
public final class PgnLine {
    public final List<PgnMove> moves = new ArrayList<>();
    /** Comment after the last move's variations, or the only content of a line without moves; null if none. */
    public String trailingComment;
}

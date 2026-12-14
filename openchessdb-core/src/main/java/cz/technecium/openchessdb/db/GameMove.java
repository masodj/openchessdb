package cz.technecium.openchessdb.db;

import java.util.List;

/**
 * One half-move of a game, with its annotations and the positions around it.
 *
 * @param ply            half-move number within the game: 1 for the first half-move from the start position
 * @param moveNumber     the full-move number shown in notation
 * @param white          true if White made the move
 * @param san            standard algebraic notation, e.g. "Nbd7", "O-O", "exd8=Q+"; "--" for a null move
 * @param from           origin square, e.g. "e2" (for castling the king's square); null for a null move
 * @param to             destination square, e.g. "e4" (for castling the king's destination); null for a null move
 * @param promotion      "Q", "R", "B" or "N" for a promotion, otherwise null
 * @param fenBefore      the position the move is played in
 * @param fenAfter       the position after the move
 * @param nags           numeric annotation glyphs ($n in PGN); 1..6 are ! ? !! ?? !? ?!
 * @param commentBefore  comment standing in front of the move, or null
 * @param comment        comment following the move, or null
 * @param variations     alternatives to this move, each starting from {@code fenBefore}
 */
public record GameMove(int ply, int moveNumber, boolean white, String san, String from, String to,
        String promotion, String fenBefore, String fenAfter, List<Integer> nags, String commentBefore,
        String comment, List<GameLine> variations) {

    private static final String[] GLYPHS = {"!", "?", "!!", "??", "!?", "?!"};

    /** True for a null move, a pass: the side to move lets the other move again. */
    public boolean isNull() {
        return from == null;
    }

    /** Coordinate notation as used by engines, e.g. "e2e4", "e7e8q"; "0000" for a null move. */
    public String uci() {
        if (from == null) {
            return "0000";
        }
        return from + to + (promotion == null ? "" : promotion.toLowerCase());
    }

    /** The move-quality mark among the NAGs: "!", "?", "!!", "??", "!?" or "?!"; empty if there is none. */
    public String symbol() {
        for (int nag : nags) {
            if (nag >= 1 && nag <= GLYPHS.length) {
                return GLYPHS[nag - 1];
            }
        }
        return "";
    }
}

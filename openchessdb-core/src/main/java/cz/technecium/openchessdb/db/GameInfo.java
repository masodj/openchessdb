package cz.technecium.openchessdb.db;

/**
 * One row of a game list: everything about a game except its moves.
 *
 * @param id        the game's id in its database; stable for the life of the database
 * @param date      PGN date, unknown parts as question marks, e.g. "1994.03.??"
 * @param year      0 if unknown
 * @param round     the round number as text, "?" if unknown
 * @param eco       ECO code such as "B33", or null
 * @param whiteElo  0 if unknown
 * @param blackElo  0 if unknown
 * @param plyCount  number of half-moves in the main line
 * @param hasComments    the game has at least one comment
 * @param hasVariations  the game has at least one variation
 * @param chess960       the game is Chess960 (Fischer random chess)
 * @param fromPosition   the game starts from a position of its own - a fragment of a game, a study, a
 *                       problem -, not from the start position of chess or of Chess960
 */
public record GameInfo(int id, String white, String black, String event, String site, String date, int year,
        String round, Result result, String eco, int whiteElo, int blackElo, int plyCount,
        boolean hasComments, boolean hasVariations, boolean chess960, boolean fromPosition) {

    /** Number of full moves, rounded up. */
    public int moveCount() {
        return (plyCount + 1) / 2;
    }
}

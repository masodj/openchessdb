package cz.technecium.openchessdb.db.book;

/**
 * A move an opening book has for a position, and what the book says of it. What a book does not
 * say is -1: a Polyglot book has a weight alone, a ChessBase book has games and their results.
 *
 * @param move the move, as {@link cz.technecium.openchessdb.db.chess.Move} packs it, legal in the position asked for
 * @param weight how much the book prefers the move among those of the position, or -1
 * @param games the games with the move, or -1
 * @param white the games White won, or -1
 * @param draws the games drawn, or -1
 * @param black the games Black won, or -1
 * @param rating the average rating of who played it, 0 if not known
 * @param mark what the book thinks of the move
 * @param annotation what the book writes after the move, as "!" or "?!", or an empty text
 */
public record BookMove(int move, int weight, long games, long white, long draws, long black, int rating, Mark mark, String annotation) {
    /** What a book thinks of a move. */
    public enum Mark {
        NONE, RECOMMENDED, AVOID
    }
}

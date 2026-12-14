package cz.technecium.openchessdb.db.chess;

/**
 * A move packed into an int: {@code from << 9 | to << 3 | promotion}.
 * Squares are 0..63 (a1 = 0, h1 = 7, a8 = 56). Promotion is the piece type
 * (2 = N, 3 = B, 4 = R, 5 = Q) or 0. Castling is the king's two-square move; in a Chess960
 * position it is the king's move onto its own rook, see {@link Board#isCastling(int)}.
 *
 * <p>The natural int order of this packing (from, to, promotion) is the canonical
 * move order of the database format - see {@link Board#legalMoves(int[])}.
 *
 * <p>{@link #NULL} is the null move, a pass: the side to move lets the other move again. It is
 * no legal move of chess and never among {@link Board#legalMoves(int[])}; games have it where one
 * side moves twice (a game at odds), where a move is not known, and in commentary that shows a threat.
 */
public final class Move {
    /** The null move: a pass. As a move of a piece it would go from a1 to a1, which no move does. */
    public static final int NULL = 0;

    private Move() {}

    public static int of(int from, int to, int promo) {
        return from << 9 | to << 3 | promo;
    }

    public static int from(int m) {
        return m >>> 9;
    }

    public static int to(int m) {
        return (m >>> 3) & 63;
    }

    public static int promo(int m) {
        return m & 7;
    }

    public static String square(int s) {
        return "" + (char) ('a' + (s & 7)) + (char) ('1' + (s >> 3));
    }

    /** Coordinate notation as engines write it; "0000" for the null move. */
    public static String uci(int m) {
        if (m == NULL) {
            return "0000";
        }
        String s = square(from(m)) + square(to(m));
        return promo(m) == 0 ? s : s + " nbrq".charAt(promo(m) - 1);
    }
}

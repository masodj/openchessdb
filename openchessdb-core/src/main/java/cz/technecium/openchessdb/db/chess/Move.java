package cz.technecium.openchessdb.db.chess;

/**
 * A move packed into an int: {@code from << 9 | to << 3 | promotion}.
 * Squares are 0..63 (a1 = 0, h1 = 7, a8 = 56). Promotion is the piece type
 * (2 = N, 3 = B, 4 = R, 5 = Q) or 0. Castling is the king's two-square move; in a Chess960
 * position it is the king's move onto its own rook, see {@link Board#isCastling(int)}.
 *
 * <p>The natural int order of this packing (from, to, promotion) is the canonical
 * move order of the database format - see {@link Board#legalMoves(int[])}.
 */
public final class Move {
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

    public static String uci(int m) {
        String s = square(from(m)) + square(to(m));
        return promo(m) == 0 ? s : s + " nbrq".charAt(promo(m) - 1);
    }
}

package cz.technecium.openchessdb.db.chess;

/** Chess960 (Fischer random chess): its 960 start positions and how PGN names the variant. */
public final class Chess960 {
    /** The number of the start position of standard chess. */
    public static final int STANDARD = 518;
    public static final int POSITIONS = 960;

    /** Where the two knights go among the five squares left, by the number of the position. */
    private static final int[][] KNIGHTS = {{0, 1}, {0, 2}, {0, 3}, {0, 4}, {1, 2}, {1, 3}, {1, 4}, {2, 3}, {2, 4}, {3, 4}};

    private Chess960() {}

    /**
     * The pieces of White's first rank, a-file first, in the start position with the given number
     * (0..959, the usual numbering by Reinhard Scharnagl): 518 gives "RNBQKBNR".
     */
    public static String firstRank(int number) {
        if (number < 0 || number >= POSITIONS) {
            throw new IllegalArgumentException("Chess960 positions are numbered 0 to 959: " + number);
        }
        char[] rank = new char[8];
        int n = number;
        rank[1 + 2 * (n % 4)] = 'B'; // the bishop of the light squares: b, d, f or h
        n /= 4;
        rank[2 * (n % 4)] = 'B';     // the bishop of the dark squares: a, c, e or g
        n /= 4;
        place(rank, n % 6, 'Q');
        n /= 6;
        int[] knights = KNIGHTS[n];
        place(rank, knights[1], 'N'); // the later one first, so that the earlier index still counts free squares
        place(rank, knights[0], 'N');
        place(rank, 0, 'R');
        place(rank, 0, 'K');
        place(rank, 0, 'R');
        return new String(rank);
    }

    /** Puts a piece on the free square with the given index, counting free squares from the a-file. */
    private static void place(char[] rank, int index, char piece) {
        for (int f = 0; f < 8; f++) {
            if (rank[f] == 0 && index-- == 0) {
                rank[f] = piece;
                return;
            }
        }
        throw new IllegalStateException();
    }

    /** The start position with the given number as a FEN; castling rights by the files of the rooks unless they are those of standard chess. */
    public static String startFen(int number) {
        String white = firstRank(number);
        StringBuilder rights = new StringBuilder();
        for (int f = 7; f >= 0; f--) {
            if (white.charAt(f) == 'R') {
                rights.append((char) ('A' + f));
            }
        }
        String fen = white.toLowerCase() + "/pppppppp/8/8/8/8/PPPPPPPP/" + white + " w " + rights + rights.toString().toLowerCase() + " - 0 1";
        // as the board writes it: with the king on e1 and the rooks in the corners the rights are KQkq
        return Board.fromFen(fen).toFen();
    }

    /** The start position with the given number. */
    public static Board start(int number) {
        return Board.fromFen(startFen(number));
    }

    /**
     * The number of the Chess960 start position the board shows, or -1 if it is not one of them
     * (pieces moved, other castling rights, Black not mirroring White).
     */
    public static int numberOf(Board board) {
        String fen = board.toFen();
        String placement = fen.substring(0, fen.indexOf(' '));
        String[] ranks = placement.split("/");
        if (ranks.length != 8 || !ranks[0].equals(ranks[7].toLowerCase())) {
            return -1;
        }
        for (int n = 0; n < POSITIONS; n++) {
            if (firstRank(n).equals(ranks[7])) {
                return fen.equals(startFen(n)) ? n : -1;
            }
        }
        return -1;
    }

    /**
     * True if a PGN Variant tag names Chess960: "Chess960", "Fischerandom", "Fischer Random",
     * "FRC", "Freestyle chess", "Chess960 (Fischer Random)" ... - but not a variant that merely
     * combines it with other rules, such as "Crazyhouse960".
     */
    public static boolean isVariant(String variantTag) {
        if (variantTag == null) {
            return false;
        }
        String v = variantTag.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return v.matches("(chess)?(960|fischerr?andom|frc|freestyle)(chess)?(960|fischerr?andom)?");
    }
}

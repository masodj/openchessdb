package cz.technecium.openchessdb.db.chess;

/** Standard Algebraic Notation: parsing against and formatting from a list of legal moves. */
public final class San {
    /** How the null move (a pass) is written. */
    public static final String NULL = "--";

    private San() {}

    /**
     * Resolves a SAN token against the legal moves of {@code b}.
     *
     * @return the move, or -1 if the token matches no legal move or more than one; {@link Move#NULL}
     *         for "--" (or "Z0") where the side to move may pass
     */
    public static int parse(Board b, String token, int[] legal, int n) {
        int len = token.length();
        while (len > 0 && "+#!?".indexOf(token.charAt(len - 1)) >= 0) {
            len--;
        }
        if (len < 2) {
            return -1;
        }
        String s = token.substring(0, len);
        if (s.equals(NULL) || s.equals("Z0")) {
            return b.canPass() ? Move.NULL : -1;
        }
        if (s.equals("O-O") || s.equals("0-0")) {
            return castle(b, legal, n, true);
        }
        if (s.equals("O-O-O") || s.equals("0-0-0")) {
            return castle(b, legal, n, false);
        }

        int promo = 0;
        char last = s.charAt(len - 1);
        boolean explicit = len >= 2 && s.charAt(len - 2) == '=';
        int promoIdx = "NBRQ".indexOf(explicit ? Character.toUpperCase(last) : last);
        if (promoIdx >= 0 && len >= 3) {
            promo = promoIdx + Board.KNIGHT;
            len -= explicit ? 2 : 1;
        }
        if (len < 2) {
            return -1;
        }
        int tf = s.charAt(len - 2) - 'a', tr = s.charAt(len - 1) - '1';
        if (tf < 0 || tf > 7 || tr < 0 || tr > 7) {
            return -1;
        }
        int to = tr * 8 + tf;

        int type = Board.PAWN;
        int i = 0;
        int pieceIdx = "PNBRQK".indexOf(s.charAt(0));
        if (pieceIdx >= 0) {
            type = pieceIdx + 1;
            i = 1;
        }
        int fromFile = -1, fromRank = -1;
        for (; i < len - 2; i++) {
            char c = s.charAt(i);
            if (c == 'x' || c == ':' || c == '-') continue;
            if (c >= 'a' && c <= 'h') {
                fromFile = c - 'a';
            } else if (c >= '1' && c <= '8') {
                fromRank = c - '1';
            } else {
                return -1;
            }
        }

        int found = -1;
        for (int k = 0; k < n; k++) {
            int m = legal[k];
            if (Move.to(m) != to || Move.promo(m) != promo) continue;
            int from = Move.from(m);
            if ((b.pieceAt(from) & 7) != type) continue;
            if (fromFile >= 0 && (from & 7) != fromFile) continue;
            if (fromRank >= 0 && (from >> 3) != fromRank) continue;
            if (found >= 0) {
                return -1;
            }
            found = m;
        }
        return found;
    }

    private static int castle(Board b, int[] legal, int n, boolean kingSide) {
        for (int k = 0; k < n; k++) {
            int m = legal[k];
            if (b.isCastling(m) && Board.isKingSide(m) == kingSide) {
                return m;
            }
        }
        return -1;
    }

    /** Formats a legal move of {@code b}, including disambiguation and the check / mate suffix; a null move as "--". */
    public static String format(Board b, int m, int[] legal, int n) {
        if (m == Move.NULL) {
            return NULL;
        }
        int from = Move.from(m), to = Move.to(m), promo = Move.promo(m);
        int type = b.pieceAt(from) & 7;
        StringBuilder sb = new StringBuilder(8);
        if (b.isCastling(m)) {
            sb.append(Board.isKingSide(m) ? "O-O" : "O-O-O");
        } else {
            boolean capture = b.pieceAt(to) != 0 || (type == Board.PAWN && (from & 7) != (to & 7));
            if (type == Board.PAWN) {
                if (capture) {
                    sb.append((char) ('a' + (from & 7)));
                }
            } else {
                sb.append("PNBRQK".charAt(type - 1));
                boolean any = false, sameFile = false, sameRank = false;
                for (int k = 0; k < n; k++) {
                    int other = Move.from(legal[k]);
                    if (other == from || Move.to(legal[k]) != to || (b.pieceAt(other) & 7) != type) continue;
                    any = true;
                    if ((other & 7) == (from & 7)) sameFile = true;
                    if ((other >> 3) == (from >> 3)) sameRank = true;
                }
                if (any) {
                    if (!sameFile) {
                        sb.append((char) ('a' + (from & 7)));
                    } else if (!sameRank) {
                        sb.append((char) ('1' + (from >> 3)));
                    } else {
                        sb.append(Move.square(from));
                    }
                }
            }
            if (capture) {
                sb.append('x');
            }
            sb.append(Move.square(to));
            if (promo != 0) {
                sb.append('=').append("PNBRQK".charAt(promo - 1));
            }
        }
        Board after = b.copy();
        after.make(m);
        if (after.inCheck()) {
            sb.append(after.legalMoves(new int[Board.MAX_MOVES]) == 0 ? '#' : '+');
        }
        return sb.toString();
    }
}

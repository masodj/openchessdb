package cz.technecium.openchessdb.db.chess;

import java.util.Arrays;

/**
 * Chess position with legal move generation (standard chess, no Chess960 castling).
 *
 * <p>Pieces are {@code type | (black ? 8 : 0)}, 0 = empty square. Internally bitboards plus a
 * mailbox; legal moves are generated directly (pins and checks), without trying moves out.
 */
public final class Board {
    public static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;
    public static final int BLACK = 8;
    public static final int WK = 1, WQ = 2, BK = 4, BQ = 8;
    /** Size of the buffer {@link #legalMoves(int[])} needs (a position has at most 218 legal moves). */
    public static final int MAX_MOVES = 256;
    public static final String START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

    private static final long RANK_4 = 0x00000000FF000000L, RANK_5 = 0x000000FF00000000L;

    private static final long[] KNIGHT_ATT = new long[64];
    private static final long[] KING_ATT = new long[64];
    /** [0] = squares a white pawn on the square attacks, [1] = a black pawn. */
    private static final long[][] PAWN_ATT = new long[2][64];
    /** Rank, file, diagonal and anti-diagonal through a square, without the square itself. */
    private static final long[] RANK_EX = new long[64], FILE_EX = new long[64], DIAG_EX = new long[64], ANTI_EX = new long[64];
    /** Squares strictly between two squares on a common line, else 0. */
    private static final long[][] BETWEEN = new long[64][64];
    /** The whole line through two squares on a common line, else 0. */
    private static final long[][] LINE = new long[64][64];
    private static final int[] CASTLE_MASK = new int[64];

    /** Zobrist keys by piece code and square, by castling rights, by en passant file. */
    private static final long[][] Z_PIECE = new long[16][64];
    private static final long[] Z_CASTLE = new long[16];
    private static final long[] Z_EP = new long[8];
    private static final long Z_WHITE_TO_MOVE = PolyglotKeys.RANDOM[780];

    private static final Board START;

    static {
        int[][] knight = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
        int[][] dirs = {{0, 1}, {0, -1}, {1, 0}, {-1, 0}, {1, 1}, {-1, -1}, {1, -1}, {-1, 1}};
        for (int s = 0; s < 64; s++) {
            int f = s & 7, r = s >> 3;
            KNIGHT_ATT[s] = steps(f, r, knight);
            KING_ATT[s] = steps(f, r, dirs);
            PAWN_ATT[0][s] = steps(f, r, new int[][] {{-1, 1}, {1, 1}});
            PAWN_ATT[1][s] = steps(f, r, new int[][] {{-1, -1}, {1, -1}});
            long[] lines = new long[4];
            for (int d = 0; d < 8; d++) {
                long ray = 0;
                int ff = f + dirs[d][0], rr = r + dirs[d][1];
                while (ff >= 0 && ff < 8 && rr >= 0 && rr < 8) {
                    int t = rr * 8 + ff;
                    BETWEEN[s][t] = ray;
                    ray |= 1L << t;
                    ff += dirs[d][0];
                    rr += dirs[d][1];
                }
                lines[d / 2] |= ray;
            }
            FILE_EX[s] = lines[0];
            RANK_EX[s] = lines[1];
            DIAG_EX[s] = lines[2];
            ANTI_EX[s] = lines[3];
            for (long line : lines) {
                for (long b = line; b != 0; b &= b - 1) {
                    LINE[s][Long.numberOfTrailingZeros(b)] = line | 1L << s;
                }
            }
        }
        Arrays.fill(CASTLE_MASK, 15);
        CASTLE_MASK[0] = ~WQ & 15;
        CASTLE_MASK[7] = ~WK & 15;
        CASTLE_MASK[4] = ~(WK | WQ) & 15;
        CASTLE_MASK[56] = ~BQ & 15;
        CASTLE_MASK[63] = ~BK & 15;
        CASTLE_MASK[60] = ~(BK | BQ) & 15;

        long[] random = PolyglotKeys.RANDOM;
        for (int type = PAWN; type <= KING; type++) {
            for (int s = 0; s < 64; s++) {
                Z_PIECE[type | BLACK][s] = random[64 * (2 * (type - 1)) + s];
                Z_PIECE[type][s] = random[64 * (2 * (type - 1) + 1) + s];
            }
        }
        for (int c = 0; c < 16; c++) {
            for (int bit = 0; bit < 4; bit++) {
                if ((c & 1 << bit) != 0) {
                    Z_CASTLE[c] ^= random[768 + bit];
                }
            }
        }
        System.arraycopy(random, 772, Z_EP, 0, 8);
        START = fromFen(START_FEN);
    }

    private static long steps(int f, int r, int[][] deltas) {
        long out = 0;
        for (int[] d : deltas) {
            int ff = f + d[0], rr = r + d[1];
            if (ff >= 0 && ff < 8 && rr >= 0 && rr < 8) {
                out |= 1L << (rr * 8 + ff);
            }
        }
        return out;
    }

    private final byte[] sq = new byte[64];
    /** Bitboards by piece type (index 0 unused) and by colour. */
    private final long[] bb = new long[7];
    private long whiteBB, blackBB;
    private boolean white = true;
    private int castling;
    private int ep = -1;
    private int halfmove;
    private int fullmove = 1;
    /** XOR of the Zobrist keys of all pieces; the rest of the hash is added in {@link #hash()}. */
    private long pieceKey;

    private Board() {}

    public static Board start() {
        return START.copy();
    }

    /** @throws IllegalArgumentException if the FEN is malformed or the position cannot be played from */
    public static Board fromFen(String fen) {
        String[] p = fen.trim().split("\\s+");
        if (p.length < 2) {
            throw new IllegalArgumentException("FEN needs at least placement and side to move: " + fen);
        }
        Board b = new Board();
        int r = 7, f = 0;
        for (int i = 0; i < p[0].length(); i++) {
            char c = p[0].charAt(i);
            if (c == '/') {
                if (f != 8 || r == 0) {
                    throw new IllegalArgumentException("Bad FEN placement: " + fen);
                }
                r--;
                f = 0;
            } else if (c >= '1' && c <= '8') {
                f += c - '0';
            } else {
                int type = "PNBRQK".indexOf(Character.toUpperCase(c)) + 1;
                if (type == 0 || f > 7) {
                    throw new IllegalArgumentException("Bad FEN placement: " + fen);
                }
                b.put(r * 8 + f, type | (Character.isLowerCase(c) ? BLACK : 0));
                f++;
            }
            if (f > 8) {
                throw new IllegalArgumentException("Bad FEN placement: " + fen);
            }
        }
        if (r != 0 || f != 8 || Long.bitCount(b.bb[KING] & b.whiteBB) != 1 || Long.bitCount(b.bb[KING] & b.blackBB) != 1) {
            throw new IllegalArgumentException("Bad FEN placement (need 8 ranks and one king each): " + fen);
        }
        if (p[1].equals("w")) {
            b.white = true;
        } else if (p[1].equals("b")) {
            b.white = false;
        } else {
            throw new IllegalArgumentException("Bad FEN side to move: " + fen);
        }
        if (p.length > 2) {
            // Rights without king and rook on their home squares are dropped.
            String c = p[2];
            if (c.indexOf('K') >= 0 && b.sq[4] == KING && b.sq[7] == ROOK) b.castling |= WK;
            if (c.indexOf('Q') >= 0 && b.sq[4] == KING && b.sq[0] == ROOK) b.castling |= WQ;
            if (c.indexOf('k') >= 0 && b.sq[60] == (KING | BLACK) && b.sq[63] == (ROOK | BLACK)) b.castling |= BK;
            if (c.indexOf('q') >= 0 && b.sq[60] == (KING | BLACK) && b.sq[56] == (ROOK | BLACK)) b.castling |= BQ;
        }
        if (p.length > 3 && p[3].length() == 2) {
            // Kept only if a pawn could really have just made the double step.
            int ef = p[3].charAt(0) - 'a', er = p[3].charAt(1) - '1';
            if (ef >= 0 && ef < 8 && er == (b.white ? 5 : 2)) {
                int s = er * 8 + ef;
                int pawn = b.white ? s - 8 : s + 8;
                if (b.sq[s] == 0 && b.sq[pawn] == (PAWN | (b.white ? BLACK : 0))) {
                    b.ep = s;
                }
            }
        }
        b.halfmove = p.length > 4 ? number(p[4], 0) : 0;
        b.fullmove = p.length > 5 ? Math.max(1, number(p[5], 1)) : 1;
        long other = b.white ? b.blackBB : b.whiteBB;
        int otherKing = Long.numberOfTrailingZeros(b.bb[KING] & other);
        if ((b.attackersTo(otherKing, b.whiteBB | b.blackBB) & ~other) != 0) {
            throw new IllegalArgumentException("Side not to move is in check: " + fen);
        }
        return b;
    }

    private static int number(String s, int fallback) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public String toFen() {
        StringBuilder sb = new StringBuilder(80);
        for (int r = 7; r >= 0; r--) {
            int empty = 0;
            for (int f = 0; f < 8; f++) {
                int p = sq[r * 8 + f];
                if (p == 0) {
                    empty++;
                    continue;
                }
                if (empty > 0) {
                    sb.append(empty);
                    empty = 0;
                }
                char c = "PNBRQK".charAt((p & 7) - 1);
                sb.append((p & BLACK) != 0 ? Character.toLowerCase(c) : c);
            }
            if (empty > 0) {
                sb.append(empty);
            }
            if (r > 0) {
                sb.append('/');
            }
        }
        sb.append(white ? " w " : " b ");
        if (castling == 0) {
            sb.append('-');
        } else {
            if ((castling & WK) != 0) sb.append('K');
            if ((castling & WQ) != 0) sb.append('Q');
            if ((castling & BK) != 0) sb.append('k');
            if ((castling & BQ) != 0) sb.append('q');
        }
        sb.append(' ').append(ep < 0 ? "-" : Move.square(ep));
        sb.append(' ').append(halfmove).append(' ').append(fullmove);
        return sb.toString();
    }

    public Board copy() {
        Board b = new Board();
        b.copyFrom(this);
        return b;
    }

    /** Resets this board to the initial position. */
    public void setStart() {
        copyFrom(START);
    }

    public void copyFrom(Board o) {
        System.arraycopy(o.sq, 0, sq, 0, 64);
        System.arraycopy(o.bb, 0, bb, 0, 7);
        whiteBB = o.whiteBB;
        blackBB = o.blackBB;
        white = o.white;
        castling = o.castling;
        ep = o.ep;
        halfmove = o.halfmove;
        fullmove = o.fullmove;
        pieceKey = o.pieceKey;
    }

    public int pieceAt(int s) {
        return sq[s];
    }

    public boolean whiteToMove() {
        return white;
    }

    public int castling() {
        return castling;
    }

    /** Square behind a pawn that just made a double step, or -1. Set regardless of whether a capture is possible. */
    public int epSquare() {
        return ep;
    }

    public int fullmove() {
        return fullmove;
    }

    /**
     * Zobrist hash of the position, identical to the Polyglot opening book key: piece placement,
     * side to move, castling rights, and the en passant file only when a pawn of the side to move
     * stands next to the pawn that just made the double step. Move counters are not part of it.
     */
    public long hash() {
        long h = pieceKey ^ Z_CASTLE[castling];
        if (white) {
            h ^= Z_WHITE_TO_MOVE;
        }
        if (ep >= 0 && (PAWN_ATT[white ? 1 : 0][ep] & bb[PAWN] & (white ? whiteBB : blackBB)) != 0) {
            h ^= Z_EP[ep & 7];
        }
        return h;
    }

    public boolean inCheck() {
        long own = white ? whiteBB : blackBB;
        return (attackersTo(Long.numberOfTrailingZeros(bb[KING] & own), whiteBB | blackBB) & ~own) != 0;
    }

    // Hyperbola quintessence: sliding attacks along one line, given the line without the piece's square.
    private static long lineAttacks(long occ, long lineEx, int s) {
        long o = occ & lineEx;
        return ((o - (1L << s)) ^ Long.reverse(Long.reverse(o) - (1L << (63 - s)))) & lineEx;
    }

    private static long rookAttacks(int s, long occ) {
        return lineAttacks(occ, RANK_EX[s], s) | lineAttacks(occ, FILE_EX[s], s);
    }

    private static long bishopAttacks(int s, long occ) {
        return lineAttacks(occ, DIAG_EX[s], s) | lineAttacks(occ, ANTI_EX[s], s);
    }

    /** Pieces of both colours that attack the square, with the given occupancy for sliders. */
    private long attackersTo(int s, long occ) {
        return (PAWN_ATT[1][s] & bb[PAWN] & whiteBB)
                | (PAWN_ATT[0][s] & bb[PAWN] & blackBB)
                | (KNIGHT_ATT[s] & bb[KNIGHT])
                | (KING_ATT[s] & bb[KING])
                | (rookAttacks(s, occ) & (bb[ROOK] | bb[QUEEN]))
                | (bishopAttacks(s, occ) & (bb[BISHOP] | bb[QUEEN]));
    }

    /**
     * Writes all legal moves into {@code out} (length at least {@link #MAX_MOVES}) and returns their count.
     *
     * <p>The moves are sorted ascending by their {@link Move} packing, i.e. by (from, to, promotion).
     * <b>This order is part of the database format</b>: a stored move is its index in this list.
     */
    public int legalMoves(int[] out) {
        final long own = white ? whiteBB : blackBB;
        final long opp = white ? blackBB : whiteBB;
        final long occ = own | opp;
        final int us = white ? 0 : 1;
        final long kingBit = bb[KING] & own;
        final int ksq = Long.numberOfTrailingZeros(kingBit);
        final long rq = (bb[ROOK] | bb[QUEEN]) & opp;
        final long bq = (bb[BISHOP] | bb[QUEEN]) & opp;

        long checkers = attackersTo(ksq, occ) & opp;
        long pinned = 0;
        long snipers = (rookAttacks(ksq, opp) & rq) | (bishopAttacks(ksq, opp) & bq);
        while (snipers != 0) {
            long between = BETWEEN[ksq][Long.numberOfTrailingZeros(snipers)] & own;
            snipers &= snipers - 1;
            if (between != 0 && (between & (between - 1)) == 0) {
                pinned |= between;
            }
        }
        // Where pieces other than the king may go: anywhere, or onto the checking line.
        long target;
        if (checkers == 0) {
            target = ~own;
        } else if ((checkers & (checkers - 1)) == 0) {
            target = checkers | BETWEEN[ksq][Long.numberOfTrailingZeros(checkers)];
        } else {
            target = 0;
        }

        int n = 0;
        // Ascending from-square, then ascending to-square: the canonical order falls out without sorting.
        for (long pieces = own; pieces != 0; pieces &= pieces - 1) {
            int from = Long.numberOfTrailingZeros(pieces);
            long fromBit = 1L << from;
            long t;
            switch (sq[from] & 7) {
                case PAWN -> {
                    long one, two;
                    if (white) {
                        one = (fromBit << 8) & ~occ;
                        two = (one << 8) & ~occ & RANK_4;
                    } else {
                        one = (fromBit >>> 8) & ~occ;
                        two = (one >>> 8) & ~occ & RANK_5;
                    }
                    t = (one | two | (PAWN_ATT[us][from] & opp)) & target;
                    if ((pinned & fromBit) != 0) {
                        t &= LINE[ksq][from];
                    }
                    if (ep >= 0 && (PAWN_ATT[us][from] & (1L << ep)) != 0) {
                        long capBit = 1L << (white ? ep - 8 : ep + 8);
                        long occ2 = occ ^ fromBit ^ capBit | 1L << ep;
                        if ((rookAttacks(ksq, occ2) & rq) == 0 && (bishopAttacks(ksq, occ2) & bq) == 0
                                && (KNIGHT_ATT[ksq] & bb[KNIGHT] & opp) == 0
                                && (PAWN_ATT[us][ksq] & bb[PAWN] & opp & ~capBit) == 0) {
                            t |= 1L << ep;
                        }
                    }
                    for (; t != 0; t &= t - 1) {
                        int to = Long.numberOfTrailingZeros(t);
                        if (to >= 56 || to < 8) {
                            int base = Move.of(from, to, 0);
                            out[n++] = base | KNIGHT;
                            out[n++] = base | BISHOP;
                            out[n++] = base | ROOK;
                            out[n++] = base | QUEEN;
                        } else {
                            out[n++] = Move.of(from, to, 0);
                        }
                    }
                    continue;
                }
                case KNIGHT -> t = (pinned & fromBit) != 0 ? 0 : KNIGHT_ATT[from] & target;
                case BISHOP -> t = bishopAttacks(from, occ) & target;
                case ROOK -> t = rookAttacks(from, occ) & target;
                case QUEEN -> t = (bishopAttacks(from, occ) | rookAttacks(from, occ)) & target;
                default -> {
                    t = 0;
                    long occNoKing = occ ^ kingBit;
                    for (long c = KING_ATT[ksq] & ~own; c != 0; c &= c - 1) {
                        if ((attackersTo(Long.numberOfTrailingZeros(c), occNoKing) & opp) == 0) {
                            t |= c & -c;
                        }
                    }
                    if (checkers == 0 && castling != 0) {
                        int shift = white ? 0 : 56;
                        int rights = white ? castling : castling >> 2;
                        if ((rights & WK) != 0 && (occ & 0x60L << shift) == 0
                                && (attackersTo(5 + shift, occ) & opp) == 0 && (attackersTo(6 + shift, occ) & opp) == 0) {
                            t |= 0x40L << shift;
                        }
                        if ((rights & WQ) != 0 && (occ & 0x0EL << shift) == 0
                                && (attackersTo(3 + shift, occ) & opp) == 0 && (attackersTo(2 + shift, occ) & opp) == 0) {
                            t |= 0x04L << shift;
                        }
                    }
                }
            }
            if ((pinned & fromBit) != 0) {
                t &= LINE[ksq][from];
            }
            for (; t != 0; t &= t - 1) {
                out[n++] = Move.of(from, Long.numberOfTrailingZeros(t), 0);
            }
        }
        return n;
    }

    private void put(int s, int piece) {
        long bit = 1L << s;
        sq[s] = (byte) piece;
        bb[piece & 7] |= bit;
        if ((piece & BLACK) != 0) {
            blackBB |= bit;
        } else {
            whiteBB |= bit;
        }
        pieceKey ^= Z_PIECE[piece][s];
    }

    private void remove(int s) {
        long bit = 1L << s;
        int piece = sq[s];
        sq[s] = 0;
        bb[piece & 7] ^= bit;
        if ((piece & BLACK) != 0) {
            blackBB ^= bit;
        } else {
            whiteBB ^= bit;
        }
        pieceKey ^= Z_PIECE[piece][s];
    }

    /** Plays a move without checking its legality; pass only moves from {@link #legalMoves(int[])}. */
    public void make(int m) {
        int from = Move.from(m), to = Move.to(m), promo = Move.promo(m);
        int p = sq[from];
        int type = p & 7;
        boolean capture = sq[to] != 0;
        if (capture) {
            remove(to);
        } else if (type == PAWN && to == ep) {
            remove(white ? to - 8 : to + 8);
            capture = true;
        }
        remove(from);
        put(to, promo != 0 ? promo | (p & BLACK) : p);
        if (type == KING) {
            if (to - from == 2) {
                int rook = sq[to + 1];
                remove(to + 1);
                put(to - 1, rook);
            } else if (from - to == 2) {
                int rook = sq[to - 2];
                remove(to - 2);
                put(to + 1, rook);
            }
        }
        castling &= CASTLE_MASK[from] & CASTLE_MASK[to];
        ep = type == PAWN && Math.abs(to - from) == 16 ? (from + to) / 2 : -1;
        halfmove = type == PAWN || capture ? 0 : halfmove + 1;
        if (!white) {
            fullmove++;
        }
        white = !white;
    }
}

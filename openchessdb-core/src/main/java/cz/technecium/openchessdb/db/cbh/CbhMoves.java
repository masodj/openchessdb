package cz.technecium.openchessdb.db.cbh;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import cz.technecium.openchessdb.db.chess.San;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes the moves of one game of a ChessBase database: its record of the {@code .cbg} file.
 *
 * <p>The record is {@code [flags][size, 3 bytes]}, then - if bit 6 of the flags is set - a start
 * position of 28 bytes, then - in the Chess960 modes - 8 bytes naming kings and castling rooks,
 * then the move stream. The low six bits of the flags are the encoding mode. Every byte of the
 * stream is translated through the table of the mode, shifted by the number of moves decoded so
 * far. A translated byte then names a move by piece and movement ("the second rook, three squares
 * up"), so the decoder keeps lists of the pieces next to the board. The stream holds the whole tree
 * of the game depth first, the main line first at every position.
 *
 * <p>Written for OpenChessDB after the description of the format in the MIT-licensed cbvault
 * project and its ancestor oschess-cb-bridge; see THIRD-PARTY.md.
 */
final class CbhMoves {
    /** Most variations open at once; a record that nests deeper is damaged. */
    private static final int MAX_DEPTH = 1024;
    /** What {@link Node#move} holds for a null move (a pass), which ChessBase allows in analysis. */
    static final int NULL_MOVE = -1;

    /** A move of the game with what follows it: the first child continues the line, the others are alternatives to it. */
    static final class Node {
        final Node parent;
        final int move;
        final String san;
        /** Half-moves from the start of the game to the position before this move. */
        final int ply;
        final List<Node> children = new ArrayList<>(1);
        String before, after;
        int[] symbols;

        Node(Node parent, int move, String san, int ply) {
            this.parent = parent;
            this.move = move;
            this.san = san;
            this.ply = ply;
        }
    }

    /** The decoded game. */
    static final class Tree {
        /** The start position, or null for the usual one. */
        String fen;
        boolean chess960;
        boolean blackStarts;
        int firstMoveNumber = 1;
        final Node root = new Node(null, 0, null, 0);
        /** The moves in the order the record stores them, which is how annotations name them. */
        final List<Node> stored = new ArrayList<>();
        boolean hasNullMove;
    }

    /** A castling move was met that the start position gives no right to. */
    private static final class MissingRight extends CbhException {
        private static final long serialVersionUID = 1L;
        final int right;

        MissingRight(int right, String message) {
            super(message);
            this.right = right;
        }
    }

    private final Tree tree = new Tree();
    private final int[] table;
    private final boolean shiftBefore;
    private Board board;
    private Pieces pieces;
    private Node current = tree.root;
    private final ArrayDeque<Object[]> open = new ArrayDeque<>();
    private int decoded;
    private boolean ended, branchNext;
    private final int[] legal = new int[Board.MAX_MOVES];

    private CbhMoves(int[] table, boolean shiftBefore) {
        this.table = table;
        this.shiftBefore = shiftBefore;
    }

    /**
     * Decodes a whole record of the {@code .cbg} file.
     *
     * @throws CbhException if the record is damaged, uses an encoding that is not known, or holds a move that is not legal
     */
    static Tree decode(byte[] record) throws CbhException {
        if (record.length < 4) {
            throw new CbhException("move record of " + record.length + " bytes");
        }
        int flags = record[0] & 0xff, mode = flags & 0x3f, at = 4;
        if ((flags & 0x80) != 0) {
            throw new CbhException("the record holds a text, not moves");
        }
        byte[] start = null, squares = null;
        if ((flags & 0x40) != 0) {
            start = part(record, at, 28);
            at += 28;
        }
        if (mode == 10 || mode == 11) {
            if (start == null) {
                throw new CbhException("Chess960 game without a start position");
            }
            squares = part(record, at, 8);
            at += 8;
        }
        int[] table;
        switch (mode) {
            case 0 -> table = CbhTables.MODE_0;
            case 4 -> table = CbhTables.MODE_4;
            case 5 -> table = CbhTables.MODE_5;
            case 10 -> table = CbhTables.MODE_10;
            default -> throw new CbhException("move encoding " + mode + " is not supported");
        }
        // ChessBase writes castling moves into set-up games whose stored rights lack them, and older
        // databases store no rights at all: such a game is read again with the right its castling uses
        int rights = start == null ? 0 : start[2] & 0x0f;
        for (int attempt = 0;; attempt++) {
            CbhMoves walk = new CbhMoves(table, mode == 0);
            try {
                walk.setUp(start, squares, rights);
                if (mode == 5) {
                    walk.simple(record, at);
                } else {
                    walk.compact(record, at, squares != null);
                }
                if (!walk.ended && at < record.length) {
                    throw walk.fail("the moves do not end");
                }
                return walk.tree;
            } catch (MissingRight e) {
                // the order of the rights in the record: white long, white short, black long, black short
                int bit = 1 << new int[] {1, 0, 3, 2}[e.right];
                if (start == null || attempt >= 4 || (rights & bit) != 0) {
                    throw e;
                }
                rights |= bit;
            }
        }
    }

    private static byte[] part(byte[] record, int at, int length) throws CbhException {
        if (at + length > record.length) {
            throw new CbhException("the start position runs past the record");
        }
        return java.util.Arrays.copyOfRange(record, at, at + length);
    }

    private CbhException fail(String what) {
        return new CbhException("move " + (decoded + 1) + ": " + what);
    }

    // --- the start position ---

    private void setUp(byte[] start, byte[] squares, int rights) throws CbhException {
        if (start == null) {
            board = Board.start();
            pieces = Pieces.scan(board);
            return;
        }
        // the board: for each square, file by file from a1, one bit "occupied" and then colour and piece
        int[] at = new int[64];
        int bit = 32;
        for (int cb = 0; cb < 64; cb++) {
            if (bit(start, bit++) == 0) {
                continue;
            }
            int colour = bit(start, bit++) == 0 ? 0 : Board.BLACK;
            int code = bit(start, bit) << 2 | bit(start, bit + 1) << 1 | bit(start, bit + 2);
            bit += 3;
            int type = switch (code) {
                case 1 -> Board.KING;
                case 2 -> Board.QUEEN;
                case 3 -> Board.KNIGHT;
                case 4 -> Board.BISHOP;
                case 5 -> Board.ROOK;
                case 6 -> Board.PAWN;
                default -> throw new CbhException("start position: piece code " + code);
            };
            at[square(cb)] = type | colour;
        }
        boolean black = (start[1] & 0x10) != 0;
        int epFile = (start[1] & 0x0f) - 1;
        int number = Math.max(1, start[3] & 0xff);
        StringBuilder fen = new StringBuilder(80);
        for (int rank = 7; rank >= 0; rank--) {
            int empty = 0;
            for (int file = 0; file < 8; file++) {
                int p = at[rank * 8 + file];
                if (p == 0) {
                    empty++;
                    continue;
                }
                if (empty > 0) {
                    fen.append(empty);
                    empty = 0;
                }
                char c = " PNBRQK".charAt(p & 7);
                fen.append((p & Board.BLACK) != 0 ? Character.toLowerCase(c) : c);
            }
            if (empty > 0) {
                fen.append(empty);
            }
            if (rank > 0) {
                fen.append('/');
            }
        }
        fen.append(black ? " b " : " w ");
        int length = fen.length();
        // the record's rights: bit 0 white long, 1 white short, 2 black long, 3 black short
        for (int right : new int[] {1, 0, 3, 2}) {
            boolean forWhite = right < 2, kingSide = (right & 1) == 1;
            if ((rights & 1 << right) == 0) {
                continue;
            }
            int rookFile = rookFile(at, forWhite, kingSide, squares, right);
            if (rookFile < 0) {
                continue;
            }
            char c = squares == null ? (kingSide ? 'K' : 'Q') : (char) ('A' + rookFile);
            fen.append(forWhite ? c : Character.toLowerCase(c));
        }
        if (fen.length() == length) {
            fen.append('-');
        }
        fen.append(' ');
        // a pawn that can be taken en passant: the record names its file
        int epRank = black ? 2 : 5, pawnRank = black ? 3 : 4;
        int mine = Board.PAWN | (black ? Board.BLACK : 0), theirs = Board.PAWN | (black ? 0 : Board.BLACK);
        if (epFile >= 0 && epFile < 8 && at[pawnRank * 8 + epFile] == theirs
                && (epFile > 0 && at[pawnRank * 8 + epFile - 1] == mine || epFile < 7 && at[pawnRank * 8 + epFile + 1] == mine)) {
            fen.append(Move.square(epRank * 8 + epFile));
        } else {
            fen.append('-');
        }
        fen.append(" 0 ").append(number);
        try {
            board = Board.fromFen(fen.toString(), squares != null);
        } catch (RuntimeException e) {
            throw new CbhException("start position: " + e.getMessage());
        }
        pieces = Pieces.scan(board);
        tree.fen = fen.toString();
        tree.chess960 = squares != null;
        tree.blackStarts = black;
        tree.firstMoveNumber = number;
    }

    private static int bit(byte[] start, int index) throws CbhException {
        if (index >= start.length * 8) {
            throw new CbhException("start position: the board runs past its 24 bytes");
        }
        return start[index / 8] >> (7 - index % 8) & 1;
    }

    /** The file of the rook a castling right of the record belongs to, or -1 if the position cannot hold the right. */
    private static int rookFile(int[] at, boolean forWhite, boolean kingSide, byte[] squares, int right) {
        int rank = forWhite ? 0 : 7, colour = forWhite ? 0 : Board.BLACK;
        int kingFile = -1;
        for (int file = 0; file < 8; file++) {
            if (at[rank * 8 + file] == (Board.KING | colour)) {
                kingFile = file;
            }
        }
        if (kingFile < 0) {
            return -1;
        }
        if (squares == null) {
            int home = kingSide ? 7 : 0;
            return kingFile == 4 && at[rank * 8 + home] == (Board.ROOK | colour) ? home : -1;
        }
        // Chess960: the record names the squares of the kings and of the rooks that may castle
        int king = squares[forWhite ? 0 : 1] & 0xff;
        if (king < 64 && king % 8 == rank && king / 8 != kingFile) {
            return -1;
        }
        int named = squares[new int[] {3, 2, 5, 4}[right]] & 0xff;
        if (named < 64 && named % 8 == rank && wingRook(at, rank, named / 8, kingFile, kingSide, colour)) {
            return named / 8;
        }
        int found = -1;
        for (int file = 0; file < 8; file++) {
            if (wingRook(at, rank, file, kingFile, kingSide, colour) && (found < 0 || kingSide)) {
                found = file; // the outermost rook of the wing
            }
        }
        return found;
    }

    private static boolean wingRook(int[] at, int rank, int file, int kingFile, boolean kingSide, int colour) {
        return at[rank * 8 + file] == (Board.ROOK | colour) && (file > kingFile) == kingSide;
    }

    // --- the stream ---

    private int translate(byte b) {
        int n = decoded & 0xff;
        return shiftBefore ? table[(b - n) & 0xff] : (table[b & 0xff] - n) & 0xff;
    }

    /** The usual stream: one byte a move, two more after 235, 254 before a move that has alternatives, 255 at the end of a line. */
    private void compact(byte[] s, int from, boolean chess960) throws CbhException {
        int i = from;
        while (i < s.length) {
            int v = translate(s[i++]);
            if (v == 236) {
                continue;
            }
            if (ended) {
                break; // some records carry bytes after the end of the tree
            }
            if (v == 254) {
                startVariation();
            } else if (v == 255) {
                endLine();
            } else if (v == 235) {
                if (i + 2 > s.length) {
                    throw fail("a two-byte move runs past the record");
                }
                int word = translate(s[i]) << 8 | translate(s[i + 1]);
                i += 2;
                play(bySquares(word, chess960));
            } else if (v >= 237) {
                throw fail("code " + v + " is not used");
            } else {
                play(byCode(v));
            }
        }
    }

    /** The stream of the oldest encoding: two bytes a move, with bits for "has alternatives" and "ends the line". */
    private void simple(byte[] s, int from) throws CbhException {
        int i = from;
        for (; i + 1 < s.length && !ended; i += 2) {
            int word = translate(s[i]) << 8 | translate(s[i + 1]);
            if ((word & 0x8000) != 0) {
                startVariation();
            }
            play(bySquares(word & 0x3fff, false));
            if ((word & 0x4000) != 0) {
                endLine();
            }
        }
        if (i < s.length && !ended) {
            throw fail("odd length of a stream of two-byte moves");
        }
    }

    private void startVariation() throws CbhException {
        if (branchNext) {
            throw fail("two variation starts in a row");
        }
        if (open.size() >= MAX_DEPTH) {
            throw fail("variations nested deeper than " + MAX_DEPTH);
        }
        branchNext = true;
    }

    private void endLine() throws CbhException {
        if (branchNext) {
            throw fail("a variation start before the end of a line");
        }
        Object[] saved = open.poll();
        if (saved == null) {
            ended = true;
        } else {
            board = (Board) saved[0];
            pieces = (Pieces) saved[1];
            current = (Node) saved[2];
        }
    }

    private void play(int move) throws CbhException {
        // the alternatives to this move are played later, from the position before it
        Object[] saved = branchNext ? new Object[] {board.copy(), pieces.copy(), current} : null;
        branchNext = false;
        Node node;
        if (move == NULL_MOVE) {
            node = new Node(current, move, "--", current == tree.root ? 0 : current.ply + 1);
            board = pass(board);
            tree.hasNullMove = true;
        } else {
            int n = board.legalMoves(legal);
            boolean found = false;
            for (int k = 0; k < n && !found; k++) {
                found = legal[k] == move;
            }
            if (!found) {
                throw fail("illegal move " + Move.uci(move));
            }
            node = new Node(current, move, San.format(board, move, legal, n), current == tree.root ? 0 : current.ply + 1);
            pieces.update(board, move);
            board.make(move);
        }
        current.children.add(node);
        tree.stored.add(node);
        decoded++;
        if (saved != null) {
            open.push(saved);
        }
        current = node;
    }

    /** The position after a null move: the other side is to move, and nothing else changed. */
    private static Board pass(Board b) throws CbhException {
        String[] f = b.toFen().split(" ");
        boolean white = f[1].equals("w");
        f[1] = white ? "b" : "w";
        f[3] = "-";
        if (!white) {
            f[5] = String.valueOf(Integer.parseInt(f[5]) + 1);
        }
        try {
            return Board.fromFen(String.join(" ", f), b.isChess960());
        } catch (RuntimeException e) {
            throw new CbhException("null move: " + e.getMessage());
        }
    }

    // --- moves ---

    private static final int[][] KING = {{0, 1}, {1, 1}, {1, 0}, {1, -1}, {0, -1}, {-1, -1}, {-1, 0}, {-1, 1}};
    private static final int[][] KNIGHT = {{2, 1}, {1, 2}, {-1, 2}, {-2, 1}, {-2, -1}, {-1, -2}, {1, -2}, {2, -1}};
    private static final int[][] QUEEN = {{0, 1}, {1, 0}, {1, 1}, {1, -1}};
    private static final int[][] ROOK = {{0, 1}, {1, 0}};
    private static final int[][] BISHOP = {{1, 1}, {1, -1}};

    /** The square of the application for a square as ChessBase numbers it (a1 = 0, a2 = 1, file by file). */
    static int square(int cb) {
        return (cb & 7) * 8 + (cb >> 3);
    }

    /** The other way round. */
    static int cbSquare(int square) {
        return (square & 7) * 8 + (square >> 3);
    }

    /** The move from a square by so many files and ranks, each coordinate taken modulo 8. */
    private static int step(int from, int files, int ranks) {
        int file = ((from & 7) + files) & 7, rank = ((from >> 3) + ranks) & 7;
        return Move.of(from, rank * 8 + file, 0);
    }

    private static int[] line(int k, int[][] directions) {
        int[] d = directions[k / 7];
        int steps = k % 7 + 1;
        return new int[] {d[0] * steps, d[1] * steps};
    }

    private int kingSquare(boolean white) throws CbhException {
        int king = Board.KING | (white ? 0 : Board.BLACK);
        for (int s = 0; s < 64; s++) {
            if (board.pieceAt(s) == king) {
                return s;
            }
        }
        throw fail("no king");
    }

    /** A move other than castling: it may not land on a piece of the side that moves. */
    private int ordinary(int move) throws CbhException {
        int target = board.pieceAt(Move.to(move));
        if (target != 0 && ((target & Board.BLACK) == 0) == board.whiteToMove()) {
            throw fail("the move " + Move.uci(move) + " lands on a piece of the side to move");
        }
        return move;
    }

    private int castle(boolean kingSide) throws CbhException {
        boolean white = board.whiteToMove();
        int right = (white ? 0 : 2) + (kingSide ? 0 : 1);
        int rook = board.castlingRookSquare(right);
        if (rook < 0) {
            throw new MissingRight(right, "move " + (decoded + 1) + ": castling " + (kingSide ? "O-O" : "O-O-O") + " without the right");
        }
        int king = kingSquare(white);
        return Move.of(king, board.isChess960() ? rook : (king & 56) + (kingSide ? 6 : 2), 0);
    }

    /** A move of one byte: which piece, and how it moves. */
    private int byCode(int code) throws CbhException {
        boolean white = board.whiteToMove();
        int kind, index;
        int[] delta;
        if (code == 0) {
            return NULL_MOVE;
        } else if (code <= 8) {
            int[] d = KING[code - 1];
            return ordinary(step(kingSquare(white), d[0], d[1]));
        } else if (code == 9) {
            return castle(true);
        } else if (code == 10) {
            return castle(false);
        } else if (code <= 38) {
            kind = 0;
            index = 0;
            delta = line(code - 11, QUEEN);
        } else if (code <= 52) {
            kind = 1;
            index = 0;
            delta = line(code - 39, ROOK);
        } else if (code <= 66) {
            kind = 1;
            index = 1;
            delta = line(code - 53, ROOK);
        } else if (code <= 80) {
            kind = 2;
            index = 0;
            delta = line(code - 67, BISHOP);
        } else if (code <= 94) {
            kind = 2;
            index = 1;
            delta = line(code - 81, BISHOP);
        } else if (code <= 102) {
            kind = 3;
            index = 0;
            delta = KNIGHT[code - 95];
        } else if (code <= 110) {
            kind = 3;
            index = 1;
            delta = KNIGHT[code - 103];
        } else if (code <= 142) {
            int pawn = (code - 111) / 4, how = (code - 111) % 4, forward = white ? 1 : -1;
            int from = pieces.pawn(white, pawn);
            if (from < 0) {
                throw fail("no pawn number " + (pawn + 1));
            }
            int[] d = new int[][] {{0, forward}, {0, 2 * forward}, {forward, forward}, {-forward, forward}}[how];
            int move = step(from, d[0], d[1]);
            int rank = Move.to(move) >> 3;
            if (rank == 0 || rank == 7) {
                throw fail("a promotion in a one-byte move");
            }
            return ordinary(move);
        } else if (code <= 170) {
            kind = 0;
            index = 1;
            delta = line(code - 143, QUEEN);
        } else if (code <= 198) {
            kind = 0;
            index = 2;
            delta = line(code - 171, QUEEN);
        } else if (code <= 212) {
            kind = 1;
            index = 2;
            delta = line(code - 199, ROOK);
        } else if (code <= 226) {
            kind = 2;
            index = 2;
            delta = line(code - 213, BISHOP);
        } else if (code <= 234) {
            kind = 3;
            index = 2;
            delta = KNIGHT[code - 227];
        } else {
            throw fail("code " + code + " is not a move");
        }
        int from = pieces.piece(white, kind, index);
        if (from < 0) {
            throw fail("no " + new String[] {"queen", "rook", "bishop", "knight"}[kind] + " number " + (index + 1));
        }
        return ordinary(step(from, delta[0], delta[1]));
    }

    /** A move given by its two squares, as the two-byte forms give it. */
    private int bySquares(int word, boolean chess960) throws CbhException {
        int from = square(word & 63), to = square(word >> 6 & 63);
        boolean white = board.whiteToMove();
        int back = white ? 0 : 7;
        if (from == to) {
            if ((word & 0x0fff) == 0) {
                return NULL_MOVE;
            }
            // castling of a Chess960 game: the square the king ends on, twice
            if (chess960 && (to >> 3) == back && (to & 7) == 6) {
                return castle(true);
            }
            if (chess960 && (to >> 3) == back && (to & 7) == 2) {
                return castle(false);
            }
            throw fail("a move from " + Move.square(from) + " to itself");
        }
        int piece = board.pieceAt(from);
        boolean mine = piece != 0 && ((piece & Board.BLACK) == 0) == white;
        if (!chess960 && mine && (piece & 7) == Board.KING && from == back * 8 + 4 && (to >> 3) == back) {
            if ((to & 7) == 6) {
                return castle(true);
            }
            if ((to & 7) == 2) {
                return castle(false);
            }
        }
        if ((piece & 7) == Board.PAWN && ((to >> 3) == 0 || (to >> 3) == 7)) {
            int promotion = new int[] {Board.QUEEN, Board.ROOK, Board.BISHOP, Board.KNIGHT}[word >> 12 & 3];
            return ordinary(Move.of(from, to, promotion));
        }
        return ordinary(Move.of(from, to, 0));
    }

    // --- the piece lists ---

    /**
     * The pieces as the encoding numbers them. Queens, rooks, bishops and knights of a side are
     * numbered in the order a scan of the start position finds them (a1, a2 ... h8); when one is
     * captured, those after it move down. Only three of a kind have numbers: a further promoted
     * piece is moved by its squares. A pawn keeps its number all game.
     */
    private static final class Pieces {
        /** By side (0 white, 1 black) and kind (queen, rook, bishop, knight): the squares, how many, and how many of them have numbers. */
        private final int[][][] squares = new int[2][4][10];
        private final int[][] count = new int[2][4], numbered = new int[2][4];
        private final int[][] pawns = new int[2][8];

        static Pieces scan(Board b) throws CbhException {
            Pieces p = new Pieces();
            for (int[] side : p.pawns) {
                java.util.Arrays.fill(side, -1);
            }
            int[] nextPawn = new int[2];
            for (int cb = 0; cb < 64; cb++) {
                int s = square(cb), piece = b.pieceAt(s);
                if (piece == 0) {
                    continue;
                }
                int side = (piece & Board.BLACK) == 0 ? 0 : 1, type = piece & 7;
                if (type == Board.PAWN) {
                    if (nextPawn[side] == 8) {
                        throw new CbhException("start position: more than eight pawns");
                    }
                    p.pawns[side][nextPawn[side]++] = s;
                } else if (type != Board.KING && !p.push(side, Board.QUEEN - type, s)) {
                    throw new CbhException("start position: more than ten pieces of a kind");
                }
            }
            return p;
        }

        Pieces copy() {
            Pieces p = new Pieces();
            for (int side = 0; side < 2; side++) {
                for (int kind = 0; kind < 4; kind++) {
                    System.arraycopy(squares[side][kind], 0, p.squares[side][kind], 0, 10);
                }
                System.arraycopy(count[side], 0, p.count[side], 0, 4);
                System.arraycopy(numbered[side], 0, p.numbered[side], 0, 4);
                System.arraycopy(pawns[side], 0, p.pawns[side], 0, 8);
            }
            return p;
        }

        int pawn(boolean white, int index) {
            return pawns[white ? 0 : 1][index];
        }

        int piece(boolean white, int kind, int index) {
            int side = white ? 0 : 1;
            return index < numbered[side][kind] ? squares[side][kind][index] : -1;
        }

        private boolean push(int side, int kind, int square) {
            int[] list = squares[side][kind];
            int n = count[side][kind], with = numbered[side][kind];
            if (n == list.length) {
                return false;
            }
            if (with < 3) {
                System.arraycopy(list, with, list, with + 1, n - with);
                list[with] = square;
                numbered[side][kind]++;
            } else {
                list[n] = square;
            }
            count[side][kind]++;
            return true;
        }

        private int find(int side, int kind, int square) {
            for (int i = 0; i < count[side][kind]; i++) {
                if (squares[side][kind][i] == square) {
                    return i;
                }
            }
            return -1;
        }

        private boolean remove(int side, int kind, int square) {
            int i = find(side, kind, square);
            if (i < 0) {
                return false;
            }
            int[] list = squares[side][kind];
            System.arraycopy(list, i + 1, list, i, count[side][kind] - i - 1);
            count[side][kind]--;
            if (i < numbered[side][kind]) {
                numbered[side][kind]--;
            }
            return true;
        }

        private boolean relocate(int side, int kind, int from, int to) {
            int i = find(side, kind, from);
            if (i >= 0) {
                squares[side][kind][i] = to;
            }
            return i >= 0;
        }

        private static int pawnAt(int[] pawns, int square) {
            for (int i = 0; i < 8; i++) {
                if (pawns[i] == square) {
                    return i;
                }
            }
            return -1;
        }

        /** Follows a legal move, about to be made in the position, through the lists. */
        void update(Board before, int move) throws CbhException {
            int from = Move.from(move), to = Move.to(move);
            int moving = before.pieceAt(from), target = before.pieceAt(to);
            int me = (moving & Board.BLACK) == 0 ? 0 : 1, them = 1 - me, type = moving & 7;
            if (before.isCastling(move)) {
                boolean kingSide = Board.isKingSide(move);
                // the rook stands where the king goes in Chess960 notation, else in its corner
                int rook = target != 0 ? to : (from & 56) + (kingSide ? 7 : 0);
                if (!relocate(me, 1, rook, (from & 56) + (kingSide ? 5 : 3))) {
                    throw new CbhException("piece lists: the castling rook does not match the board");
                }
                return;
            }
            int takenType = 0, takenAt = to;
            if (target != 0) {
                takenType = target & 7;
            } else if (type == Board.PAWN && (from & 7) != (to & 7)) {
                takenType = Board.PAWN; // en passant
                takenAt = (from & 56) + (to & 7);
            }
            if (takenType == Board.PAWN) {
                int i = pawnAt(pawns[them], takenAt);
                if (i < 0) {
                    throw new CbhException("piece lists: the captured pawn does not match the board");
                }
                pawns[them][i] = -1;
            } else if (takenType != 0 && takenType != Board.KING && !remove(them, Board.QUEEN - takenType, takenAt)) {
                throw new CbhException("piece lists: the captured piece does not match the board");
            }
            boolean ok = true;
            if (type == Board.PAWN) {
                int i = pawnAt(pawns[me], from);
                if (i < 0) {
                    ok = false;
                } else if (Move.promo(move) != 0) {
                    pawns[me][i] = -1;
                    ok = push(me, Board.QUEEN - Move.promo(move), to);
                } else {
                    pawns[me][i] = to;
                }
            } else if (type != Board.KING) {
                ok = relocate(me, Board.QUEEN - type, from, to);
            }
            if (!ok) {
                throw new CbhException("piece lists: the moving piece does not match the board");
            }
        }
    }
}

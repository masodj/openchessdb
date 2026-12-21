package cz.technecium.openchessdb.db.cbh;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Chess960;
import cz.technecium.openchessdb.db.chess.Move;
import cz.technecium.openchessdb.db.chess.San;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes the moves of one game of a ChessBase database in the newer format: the content of its
 * record of the {@code .2cbg} file, a row of 16-bit words, low byte first.
 *
 * <p>A word is a move or a mark. The marks: {@code FFFB} begins a start position, {@code FFFC} the
 * moves, {@code FFFF} ends a line, {@code FFFD} after a move says that an alternative to it follows
 * later, {@code FFFA} is a null move. The line that is being read goes on to its end; then comes
 * the alternative that was announced last, played from the position before the move it replaces,
 * and so on until none is left. An alternative announced after the first move of an alternative is
 * one more alternative to the same move.
 *
 * <p>A move is a number in a list of all moves a piece can make on an empty board. The list goes
 * through White's king, queen, knights, bishops and rooks, then Black's; for each through the
 * squares from a1 up the a-file, then the b-file; for each through the squares the piece reaches
 * from there, in a fixed order of directions. Each such move has six words in a row, for what it
 * takes: nothing, a queen, a knight, a bishop, a rook, a pawn. After them come the moves of the
 * pawns, White's and then Black's, square by square the same way: the double step, the step, and
 * for each side it can take to the five pieces it can take there and, from the fifth rank, taking
 * in passing; from the seventh rank the four promotions, and for each side the four pieces taken
 * times the four promotions. Four words for castling close the list, and after them come four
 * more for each of the 960 start positions of Chess960.
 *
 * <p>A start position is the number of the move, a word with the side to move in its lowest bit
 * and the castling rights in bits 8 to 11, a word that was always 0, and one word for each piece:
 * its kind and its square. A start position of Chess960 is its number alone. One game of a database
 * of twelve million had a word more before the number of the move, 1000 - a number no start
 * position of Chess960 has; what it says is not known, and the position is read without it.
 *
 * <p>That the moves are such words, and the values of the marks, is what the MIT-licensed cbvault
 * project says of the format; the rest was worked out from databases, by comparing them with the
 * same games in the classic format. No code of another reader was used. See THIRD-PARTY.md.
 */
final class Cb2Moves {
    static final int START = 0xfffb, MOVES = 0xfffc, ALTERNATIVE = 0xfffd, END = 0xffff, PASS = 0xfffa;
    /** Most alternatives waiting at once; a record that has more is damaged. */
    private static final int MAX_WAITING = 4096;
    /** The first word of a piece of a start position; the kinds follow each other 64 squares apart, then the pawns. */
    private static final int PIECE = 0xc02d, PAWNS = PIECE + 640, PIECES_END = PAWNS + 96;
    private static final int CASTLING = 4;
    /** In {@link #MOVE}: the word of a pawn that takes in passing. */
    private static final int IN_PASSING = 1 << 24;

    private static final int[][] KING = {{-1, -1}, {-1, 0}, {-1, 1}, {0, -1}, {0, 1}, {1, -1}, {1, 0}, {1, 1}};
    private static final int[][] KNIGHT = {{-2, -1}, {-2, 1}, {2, -1}, {2, 1}, {-1, -2}, {-1, 2}, {1, -2}, {1, 2}};
    private static final int[][] BISHOP = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
    private static final int[][] ROOK = {{-1, 0}, {0, -1}, {1, 0}, {0, 1}};
    private static final int[][] QUEEN = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {-1, 0}, {0, -1}, {1, 0}, {0, 1}};
    /** The kinds of pieces in the order of the lists, and what a pawn promotes to in the order of its words. */
    private static final int[] KINDS = {Board.KING, Board.QUEEN, Board.KNIGHT, Board.BISHOP, Board.ROOK};
    private static final int[] PROMOTIONS = {Board.QUEEN, Board.KNIGHT, Board.BISHOP, Board.ROOK};

    /**
     * For each word that is a move: the piece with its colour in bits 16 to 19 and the move in the
     * bits below - or, for castling, {@link #CASTLING} in bits 20 and up, bit 0 for the king's side.
     * 0 for a word that is no move. Filled once, when the class is first used.
     */
    private static final int[] MOVE = new int[0x10000];
    /**
     * The first word after the moves of the pieces and pawns: four words of castling - long and short
     * of White, then of Black - and then the same four for each start position of Chess960, by its number.
     */
    private static final int CASTLE;

    static {
        int word = 1;
        for (int colour = 0; colour <= Board.BLACK; colour += Board.BLACK) {
            for (int kind : KINDS) {
                word = pieceMoves(word, kind | colour);
            }
        }
        word = pawnMoves(word, 0);
        word = pawnMoves(word, Board.BLACK);
        CASTLE = word;
        for (int w = CASTLE; w < PIECE; w++) {
            int which = w - CASTLE & 3;
            MOVE[w] = CASTLING << 20 | (Board.KING | (which < 2 ? 0 : Board.BLACK)) << 16 | which & 1;
        }
    }

    private static int[][] directions(int kind) {
        return switch (kind) {
            case Board.KING -> KING;
            case Board.KNIGHT -> KNIGHT;
            case Board.BISHOP -> BISHOP;
            case Board.ROOK -> ROOK;
            default -> QUEEN;
        };
    }

    /** Gives the moves of a piece their words, from the given one on, and returns the first word after them. */
    private static int pieceMoves(int word, int piece) {
        int kind = piece & 7;
        boolean slides = kind != Board.KING && kind != Board.KNIGHT;
        for (int from = 0; from < 64; from++) {
            int file = from >> 3, rank = from & 7; // the squares go up the a-file first
            for (int[] d : directions(kind)) {
                int f = file + d[0], r = rank + d[1];
                while (onBoard(f, r)) {
                    word = words(word, 6, piece, Move.of(rank * 8 + file, r * 8 + f, 0));
                    if (!slides) {
                        break;
                    }
                    f += d[0];
                    r += d[1];
                }
            }
        }
        return word;
    }

    /** Gives the moves of the pawns of a colour their words, from the given one on, and returns the first word after them. */
    private static int pawnMoves(int word, int colour) {
        int up = colour == 0 ? 1 : -1, first = colour == 0 ? 1 : 6, last = colour == 0 ? 6 : 1, passing = colour == 0 ? 4 : 3;
        int pawn = Board.PAWN | colour;
        for (int file = 0; file < 8; file++) {
            for (int rank = 1; rank < 7; rank++) {
                int from = rank * 8 + file, ahead = (rank + up) * 8;
                boolean promotes = rank == last;
                // straight on: from the seventh rank the four promotions, from the second the double step first
                if (promotes) {
                    word = promotions(word, 1, pawn, from, ahead + file);
                } else {
                    if (rank == first) {
                        word = words(word, 1, pawn, Move.of(from, (rank + 2 * up) * 8 + file, 0));
                    }
                    word = words(word, 1, pawn, Move.of(from, ahead + file, 0));
                }
                // taking, to the lower file first: a word for each piece that can be taken, and for taking in passing
                for (int f = file - 1; f <= file + 1; f += 2) {
                    if (!onBoard(f, rank)) {
                        continue;
                    }
                    if (promotes) {
                        word = promotions(word, 4, pawn, from, ahead + f);
                    } else {
                        word = words(word, 5, pawn, Move.of(from, ahead + f, 0));
                        if (rank == passing) {
                            MOVE[word] = IN_PASSING;
                            word = words(word, 1, pawn, Move.of(from, ahead + f, 0));
                        }
                    }
                }
            }
        }
        return word;
    }

    /** The promotions of a pawn's move: for each of the pieces it can take there, a word for each piece it becomes. */
    private static int promotions(int word, int taken, int pawn, int from, int to) {
        for (int t = 0; t < taken; t++) {
            for (int promotion : PROMOTIONS) {
                word = words(word, 1, pawn, Move.of(from, to, promotion));
            }
        }
        return word;
    }

    /** Gives a move so many words in a row and returns the word after them. */
    private static int words(int word, int count, int piece, int move) {
        for (int w = word; w < word + count; w++) {
            MOVE[w] |= piece << 16 | move; // what was marked about the word before stays
        }
        return word + count;
    }

    private static boolean onBoard(int file, int rank) {
        return file >= 0 && file < 8 && rank >= 0 && rank < 8;
    }

    private final int[] words;
    private final CbhMoves.Tree tree = new CbhMoves.Tree();
    private final int[] legal = new int[Board.MAX_MOVES];
    private Board board;
    private int decoded;

    private Cb2Moves(int[] words) {
        this.words = words;
    }

    /**
     * Decodes the words of a record.
     *
     * @throws CbhException if the record is damaged, holds something that is not known, or a move that is not legal
     */
    static CbhMoves.Tree decode(int[] words) throws CbhException {
        Cb2Moves m = new Cb2Moves(words);
        m.read();
        return m.tree;
    }

    private CbhException fail(String what) {
        return new CbhException("move " + (decoded + 1) + ": " + what);
    }

    private void read() throws CbhException {
        int i = 0;
        if (words.length > 0 && words[0] == START) {
            i = setUp();
        } else {
            board = Board.start();
        }
        if (i >= words.length || words[i] != MOVES) {
            throw new CbhException("the record does not begin as moves do");
        }
        i++;
        // for each alternative that is still to come: the position it is played from and the move before it
        ArrayDeque<Object[]> waiting = new ArrayDeque<>();
        Board before = board.copy();
        CbhMoves.Node current = tree.root;
        boolean afterMove = false;
        while (true) {
            if (i >= words.length) {
                throw fail("the record ends in the middle of a line");
            }
            int w = words[i++];
            if (w == END) {
                Object[] next = waiting.poll();
                if (next == null) {
                    break;
                }
                board = (Board) next[0];
                current = (CbhMoves.Node) next[1];
                afterMove = false;
            } else if (w == ALTERNATIVE) {
                if (!afterMove) {
                    throw fail("an alternative to no move");
                }
                if (waiting.size() >= MAX_WAITING) {
                    throw fail("more than " + MAX_WAITING + " variations waiting");
                }
                waiting.push(new Object[] {before.copy(), current.parent});
                afterMove = false;
            } else {
                before.copyFrom(board);
                CbhMoves.Node node = play(w, current);
                current.children.add(node);
                current = node;
                decoded++;
                afterMove = true;
            }
        }
        if (i != words.length) {
            throw fail("words after the end of the game");
        }
        number(tree.root.children);
    }

    /** Lists the moves the way a game is written - a move, the alternatives to it, what follows it - which is how annotations name them. */
    private void number(List<CbhMoves.Node> line) {
        // without recursion along a line: a game can be long
        while (!line.isEmpty()) {
            CbhMoves.Node move = line.get(0);
            tree.stored.add(move);
            for (int k = 1; k < line.size(); k++) {
                List<CbhMoves.Node> alternative = new ArrayList<>(1);
                alternative.add(line.get(k));
                number(alternative);
            }
            line = move.children;
        }
    }

    private CbhMoves.Node play(int word, CbhMoves.Node current) throws CbhException {
        int ply = current == tree.root ? 0 : current.ply + 1;
        if (word == PASS) {
            if (!board.canPass()) {
                throw fail("null move by a side in check");
            }
            board.make(Move.NULL);
            return new CbhMoves.Node(current, CbhMoves.NULL_MOVE, San.NULL, ply);
        }
        int code = MOVE[word];
        if (code == 0) {
            throw fail(String.format("unknown word %04x", word));
        }
        boolean white = (code >> 16 & Board.BLACK) == 0;
        int move = code & 0xffff;
        if ((code >> 20 & 15) == CASTLING) {
            boolean kingSide = (code & 1) != 0;
            int rook = board.castlingRookSquare((white ? 0 : 2) + (kingSide ? 0 : 1));
            long kings = board.pieces(Board.KING, white);
            if (rook < 0 || kings == 0) {
                throw fail("castling " + (kingSide ? "O-O" : "O-O-O") + " without the right");
            }
            int king = Long.numberOfTrailingZeros(kings);
            move = Move.of(king, board.isChess960() ? rook : (king & 56) + (kingSide ? 6 : 2), 0);
        } else if (board.pieceAt(Move.from(move)) != (code >> 16 & 15)) {
            throw fail("illegal move " + Move.uci(move) + ": the piece is not there");
        }
        if (white != board.whiteToMove()) {
            throw fail("illegal move " + Move.uci(move) + ": the other side is to move");
        }
        int n = board.legalMoves(legal);
        boolean found = false;
        for (int k = 0; k < n && !found; k++) {
            found = legal[k] == move;
        }
        if (!found) {
            throw fail("illegal move " + Move.uci(move));
        }
        String san = San.format(board, move, legal, n);
        board.make(move);
        return new CbhMoves.Node(current, move, san, ply);
    }

    /** Reads the start position and returns the index of the word after it. */
    private int setUp() throws CbhException {
        int end = 1;
        while (end < words.length && words[end] != MOVES) {
            end++;
        }
        if (end == 2) {
            int number = words[1];
            if (number > 959) {
                throw new CbhException("start position of Chess960 number " + number);
            }
            board = Chess960.start(number);
            tree.fen = Chess960.startFen(number);
            tree.chess960 = true;
            return end;
        }
        if (end < 4 || end == words.length) {
            throw new CbhException("the start position is cut short");
        }
        // a word more before the three, where the three are followed by a word that is no piece
        int first = end > 5 && words[1] > 959 && words[4] < PIECE ? 2 : 1;
        int number = Math.max(1, words[first]), flags = words[first + 1];
        boolean black = (flags & 1) != 0;
        int[] at = new int[64];
        for (int i = first + 3; i < end; i++) {
            int w = words[i];
            if (w < PIECE || w >= PIECES_END) {
                throw new CbhException(String.format("unknown word %04x in the start position", w));
            }
            int piece, square;
            if (w < PAWNS) {
                int kind = (w - PIECE) / 64, cb = (w - PIECE) % 64;
                piece = KINDS[kind % 5] | (kind < 5 ? 0 : Board.BLACK);
                square = (cb & 7) * 8 + (cb >> 3);
            } else {
                int index = (w - PAWNS) % 48;
                piece = Board.PAWN | (w - PAWNS < 48 ? 0 : Board.BLACK);
                square = (index % 6 + 1) * 8 + index / 6;
            }
            if (at[square] != 0) {
                throw new CbhException("two pieces on " + Move.square(square) + " in the start position");
            }
            at[square] = piece;
        }
        StringBuilder fen = new StringBuilder();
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
                char c = "PNBRQK".charAt((p & 7) - 1);
                fen.append((p & Board.BLACK) != 0 ? Character.toLowerCase(c) : c);
            }
            if (empty > 0) {
                fen.append(empty);
            }
            if (rank > 0) {
                fen.append('/');
            }
        }
        // a right is kept only where king and rook stand for it: the position decides, not the word.
        // With king and rook on their squares of chess it is a right of chess; with the king elsewhere on
        // its rank and a rook on that side of it, one of Chess960.
        StringBuilder rights = new StringBuilder();
        int[] bit = {9, 8, 11, 10};
        boolean chess960 = false;
        for (int right = 0; right < 4; right++) {
            if ((flags >> bit[right] & 1) == 0) {
                continue;
            }
            int colour = right < 2 ? 0 : Board.BLACK, rank = right < 2 ? 0 : 56;
            boolean kingSide = (right & 1) == 0;
            if (at[rank + 4] == (Board.KING | colour) && at[rank + (kingSide ? 7 : 0)] == (Board.ROOK | colour)) {
                rights.append("KQkq".charAt(right));
                continue;
            }
            int king = -1;
            for (int file = 0; file < 8; file++) {
                king = at[rank + file] == (Board.KING | colour) ? file : king;
            }
            boolean rook = false;
            for (int file = kingSide ? king + 1 : 0; king >= 0 && file < (kingSide ? 8 : king); file++) {
                rook |= at[rank + file] == (Board.ROOK | colour);
            }
            if (rook) {
                rights.append("KQkq".charAt(right));
                chess960 = true;
            }
        }
        // the record has no word for a pawn that can be taken in passing: the first move tells, if it takes one
        String passing = "-";
        if (end + 1 < words.length && (MOVE[words[end + 1]] & IN_PASSING) != 0) {
            passing = Move.square(Move.to(MOVE[words[end + 1]] & 0xffff));
        }
        fen.append(black ? " b " : " w ").append(rights.length() == 0 ? "-" : rights).append(' ').append(passing).append(" 0 ").append(number);
        try {
            board = Board.fromFen(fen.toString(), chess960);
        } catch (IllegalArgumentException e) {
            throw new CbhException("the start position is not one of a game: " + fen);
        }
        tree.fen = chess960 ? board.toFen() : fen.toString();
        tree.chess960 = chess960;
        tree.blackStarts = black;
        tree.firstMoveNumber = number;
        return end;
    }
}

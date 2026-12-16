package cz.technecium.openchessdb.db;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What {@link ChessDatabase#findPattern} looks for in the moves of games: moves played one after the
 * other, a theme, or both. Unlike a search by position, which the index answers, this has every game
 * played through, so it takes as long as the games are many.
 *
 * <p><b>Moves</b> are written as in a game, with spaces between them: {@code Bxh7+ Kxh7 Ng5+}. A
 * move is found wherever it is played, by either side, and the same moves seen from the other side
 * of the board are found too - {@code Bxh2+ Kxh2 Ng4+} by Black here. In a move,
 * <ul>
 * <li>{@code ?} stands for any piece, any file or any rank: {@code ?xh7}, {@code Rd?}, {@code N?5};
 * <li>{@code *} stands for any move at all: {@code Bxh7+ * Ng5+};
 * <li>{@code x} says that the move takes, and without it the move does not take;
 * <li>{@code +} says that the move gives check and {@code #} that it mates; without them it may or may not;
 * <li>{@code O-O} and {@code O-O-O} are castling.
 * </ul>
 * Move numbers and dots are left out, so a line copied from a game can be searched for as it is.
 */
public final class GamePattern {
    /** Something about the positions of a game that is found without being described move by move. */
    public enum Theme {
        /**
         * A side has a pawn on the d-file and none on the c- and the e-file, for {@value #LASTING}
         * plies on end, with pieces enough on the board for a middlegame.
         */
        ISOLATED_QUEEN_PAWN,
        /**
         * A side has pawns on the c- and the d-file, none on the b- and the e-file, and the other
         * side none in front of them, for {@value #LASTING} plies on end in a middlegame.
         */
        HANGING_PAWNS,
        /**
         * Each side has one bishop, on squares of the other colour, no knight, and there is a rook or a queen on
         * the board, for {@value #LASTING} plies on end: the middlegame, as against {@link #OPPOSITE_BISHOPS_ENDGAME}.
         */
        OPPOSITE_BISHOPS,
        /**
         * The game ends in mate by a rook or a queen on the rank the king started on, with the
         * king's own men on the squares in front of it.
         */
        BACK_RANK_MATE,
        /** Each side has its king, one rook and nothing else but pawns, of which there is one at least, for {@value #ENDGAME_LASTING} plies on end. */
        ROOK_ENDGAME,
        /** As {@link #ROOK_ENDGAME}, with two rooks each. */
        DOUBLE_ROOK_ENDGAME,
        /** As {@link #ROOK_ENDGAME}, with a queen each in place of the rook. */
        QUEEN_ENDGAME,
        /** As {@link #ROOK_ENDGAME}, with a bishop each in place of the rook, on squares of the same colour or not. */
        BISHOP_ENDGAME,
        /** As {@link #ROOK_ENDGAME}, with a knight each in place of the rook. */
        KNIGHT_ENDGAME,
        /** One side has its king, a bishop and pawns, the other its king, a knight and pawns, for {@value #ENDGAME_LASTING} plies on end. */
        BISHOP_AGAINST_KNIGHT,
        /**
         * One side has its king, two bishops and pawns, the other its king, pawns and two minor pieces
         * that are no pair of bishops - a bishop and a knight, or two knights -, for {@value #ENDGAME_LASTING} plies on end.
         */
        BISHOP_PAIR_ENDGAME,
        /** Kings and pawns only, for {@value #ENDGAME_LASTING} plies on end. */
        PAWN_ENDGAME,
        /**
         * One side has its king, two minor pieces - bishops, knights or one of each - and pawns, the other
         * its king, a rook and pawns, for {@value #ENDGAME_LASTING} plies on end.
         */
        TWO_MINORS_AGAINST_ROOK,
        /** The game ends in mate by a knight, with the king's own men on every square next to it. */
        SMOTHERED_MATE,
        /**
         * The side that wins the game lets its queen be taken and is three pawns or more down for it some
         * moves later - a queen for a rook and a pawn at most. See {@link #sacrificed}.
         */
        QUEEN_SACRIFICE,
        /** As {@link #QUEEN_SACRIFICE}, of a rook for a pawn or two, or for nothing. */
        ROOK_SACRIFICE,
        /** As {@link #QUEEN_SACRIFICE}, of a rook for a bishop or a knight, with a pawn at most. */
        EXCHANGE_SACRIFICE,
        /** As {@link #QUEEN_SACRIFICE}, of a bishop for a pawn or for nothing. */
        BISHOP_SACRIFICE,
        /** As {@link #QUEEN_SACRIFICE}, of a knight for a pawn or for nothing. */
        KNIGHT_SACRIFICE,
        /** As {@link #BISHOP_ENDGAME}, with the two bishops on squares of different colours. */
        OPPOSITE_BISHOPS_ENDGAME,
        /** One side has its king, a rook and pawns, the other its king, a bishop or a knight and pawns, for {@value #ENDGAME_LASTING} plies on end. */
        ROOK_AGAINST_MINOR,
        /** The game ends in mate. */
        MATE,
        /** The game ends in stalemate. */
        STALEMATE,
        /** A move of the game gives check with two pieces at once. */
        DOUBLE_CHECK,
        /**
         * One side has its king, a rook and a bishop or a knight, the other its king and a rook, and there
         * are no pawns, for {@value #ENDGAME_LASTING} plies on end.
         */
        ROOK_AND_MINOR_AGAINST_ROOK,
        /** A pawn is promoted to a knight, a bishop or a rook. */
        UNDERPROMOTION,
        /**
         * One side has its king and a queen, the other its king and two or more bishops and knights, and
         * nothing else but pawns, if any, for {@value #ENDGAME_LASTING} plies on end.
         */
        QUEEN_AGAINST_MINORS,
        /** As {@link #QUEEN_AGAINST_MINORS}, with two rooks against the queen. */
        QUEEN_AGAINST_TWO_ROOKS;

        /** The piece that is given up, or 0 if the theme is no sacrifice. */
        int sacrificed() {
            return switch (this) {
                case QUEEN_SACRIFICE -> Board.QUEEN;
                case ROOK_SACRIFICE, EXCHANGE_SACRIFICE -> Board.ROOK;
                case BISHOP_SACRIFICE -> Board.BISHOP;
                case KNIGHT_SACRIFICE -> Board.KNIGHT;
                default -> 0;
            };
        }

        /** Whether so much material lost, in pawns, makes the sacrifice of the theme. */
        boolean lost(int pawns) {
            return switch (this) {
                case QUEEN_SACRIFICE, ROOK_SACRIFICE -> pawns >= 3;
                case EXCHANGE_SACRIFICE -> pawns == 1 || pawns == 2;
                default -> pawns >= 2;
            };
        }

        /** Whether the theme is about how the game ends: a mate, or stalemate. */
        boolean mate() {
            return this == BACK_RANK_MATE || this == SMOTHERED_MATE || this == MATE || this == STALEMATE;
        }

        /** How long the theme has to stay on the board to count, in plies; 0 for one that is not a matter of staying. */
        int lasting() {
            return switch (this) {
                case BACK_RANK_MATE, SMOTHERED_MATE, QUEEN_SACRIFICE, ROOK_SACRIFICE, EXCHANGE_SACRIFICE, BISHOP_SACRIFICE,
                        KNIGHT_SACRIFICE, MATE, STALEMATE, DOUBLE_CHECK, UNDERPROMOTION -> 0;
                case ROOK_ENDGAME, DOUBLE_ROOK_ENDGAME, QUEEN_ENDGAME, BISHOP_ENDGAME, KNIGHT_ENDGAME, BISHOP_AGAINST_KNIGHT,
                        BISHOP_PAIR_ENDGAME, PAWN_ENDGAME, TWO_MINORS_AGAINST_ROOK,
                        OPPOSITE_BISHOPS_ENDGAME, ROOK_AGAINST_MINOR,
                        ROOK_AND_MINOR_AGAINST_ROOK, QUEEN_AGAINST_MINORS, QUEEN_AGAINST_TWO_ROOKS -> ENDGAME_LASTING;
                default -> LASTING;
            };
        }
    }

    /** How long a structure has to stay for its theme to count, in plies. */
    public static final int LASTING = 20;
    /** How long an endgame has to stay: long enough not to be the moment between two exchanges. */
    public static final int ENDGAME_LASTING = 6;
    /** The pieces, kings and pawns apart, that make a middlegame. */
    private static final int MIDDLEGAME_PIECES = 6;

    private static final Pattern MOVE =
            Pattern.compile("([KQRBN?])?([a-h])?([1-8])?(x)?([a-h?])([1-8?])(?:=?([QRBN]))?([+#])?");
    /** The plies after a capture by which an exchange is over, so that what is still missing then was given. */
    static final int SETTLED = 4;
    /** In a move of a game: what it took can be taken back. */
    private static final int DEFENDED = 1 << 26;
    /** With so many pawns more than the other side, a piece given is given back and no sacrifice. */
    private static final int AHEAD = 3;
    /** What a pawn, a knight, a bishop, a rook and a queen are worth, in pawns. */
    private static final int[] VALUE = {0, 1, 3, 3, 5, 9};
    private static final long FILE_A = 0x0101010101010101L;
    private static final long LIGHT = 0x55AA55AA55AA55AAL;

    /** One move of the pattern; -1 where anything goes. */
    private record Step(boolean any, int castle, int piece, int fromFile, int fromRank, boolean takes, int toFile, int toRank,
            int promotion, int check) {
        boolean matches(int move, boolean mirrored) {
            if (any) {
                return true;
            }
            if (pieceOf(move) == 0) {
                return false; // a pass
            }
            if (check > checkOf(move) || castle != castleOf(move)) {
                return false;
            }
            if (castle != 0) {
                return true;
            }
            int from = fromOf(move), to = toOf(move);
            return (piece < 0 || piece == pieceOf(move)) && takes == takesOf(move) && promotion == promotionOf(move)
                    && (fromFile < 0 || fromFile == (from & 7)) && (fromRank < 0 || fromRank == rank(from, mirrored))
                    && (toFile < 0 || toFile == (to & 7)) && (toRank < 0 || toRank == rank(to, mirrored));
        }

        private static int rank(int square, boolean mirrored) {
            return mirrored ? 7 - (square >> 3) : square >> 3;
        }
    }

    private final List<Step> steps;
    private final Theme theme;
    private final boolean checks;
    /** Whether the moves are looked for from the other side of the board as well. */
    private final boolean bothSides;

    private GamePattern(List<Step> steps, Theme theme, boolean bothSides) {
        this.bothSides = bothSides;
        this.steps = steps;
        this.theme = theme;
        this.checks = theme != null && theme.mate() || steps.stream().anyMatch(s -> s.check > 0);
    }

    /**
     * A pattern of moves, of a theme, or of both, which then both have to be in the game.
     *
     * @param moves the moves, see the class comment; null or empty for none
     * @param theme the theme, or null for none
     * @throws IllegalArgumentException if a move cannot be read - its message is that move - or if nothing is asked for
     */
    public static GamePattern of(String moves, Theme theme) {
        return of(moves, theme, true);
    }

    /**
     * @param bothSides whether the moves are found from the other side of the board too - Bxh2+ Kxh2 Ng4+
     *                  for Bxh7+ Kxh7 Ng5+; if not, only on the squares they are written with
     */
    public static GamePattern of(String moves, Theme theme, boolean bothSides) {
        List<Step> steps = new ArrayList<>();
        if (moves != null) {
            for (String word : moves.trim().split("\\s+")) {
                String move = word.replaceFirst("^\\d+\\.+", "").replace('0', 'O'); // "12.Bxh7+", "12...Kxh7", "0-0"
                if (move.isEmpty() || move.matches("\\.+")) {
                    continue;
                }
                steps.add(step(move, word));
            }
        }
        if (steps.isEmpty() && theme == null) {
            throw new IllegalArgumentException("");
        }
        return new GamePattern(List.copyOf(steps), theme, bothSides);
    }

    private static Step step(String move, String asWritten) {
        if (move.equals("*")) {
            return new Step(true, 0, -1, -1, -1, false, -1, -1, 0, 0);
        }
        String bare = move.replaceAll("[+#]$", "");
        int check = move.endsWith("#") ? 2 : move.endsWith("+") ? 1 : 0;
        if (bare.equals("O-O") || bare.equals("O-O-O")) {
            return new Step(false, bare.length() == 3 ? 1 : 2, Board.KING, -1, -1, false, -1, -1, 0, check);
        }
        Matcher m = MOVE.matcher(move);
        if (!m.matches()) {
            throw new IllegalArgumentException(asWritten);
        }
        String piece = m.group(1);
        return new Step(false, 0, piece == null ? Board.PAWN : piece.equals("?") ? -1 : " PNBRQK".indexOf(piece.charAt(0)),
                m.group(2) == null ? -1 : m.group(2).charAt(0) - 'a', m.group(3) == null ? -1 : m.group(3).charAt(0) - '1',
                m.group(4) != null, m.group(5).equals("?") ? -1 : m.group(5).charAt(0) - 'a',
                m.group(6).equals("?") ? -1 : m.group(6).charAt(0) - '1',
                m.group(7) == null ? 0 : " PNBRQK".indexOf(m.group(7).charAt(0)), check);
    }

    // --- a move of a game as the pattern sees it, packed into an int ---

    private static int packed(int piece, int from, int to, boolean takes, int promotion, int castle) {
        return piece | from << 3 | to << 9 | (takes ? 1 << 15 : 0) | promotion << 16 | castle << 19;
    }

    private static int pieceOf(int move) {
        return move & 7;
    }

    private static int fromOf(int move) {
        return move >> 3 & 63;
    }

    private static int toOf(int move) {
        return move >> 9 & 63;
    }

    private static boolean takesOf(int move) {
        return (move & 1 << 15) != 0;
    }

    private static int promotionOf(int move) {
        return move >> 16 & 7;
    }

    private static int castleOf(int move) {
        return move >> 19 & 3;
    }

    /** 0 for a quiet move, 1 for a check, 2 for mate. */
    private static int checkOf(int move) {
        return move >> 21 & 3;
    }

    /**
     * Plays games through and says where the pattern is in them. One for a thread: it keeps the
     * board and the moves of the game it is at.
     */
    final class Scan {
        private final Board board = Board.start();
        private final int[] legal = new int[Board.MAX_MOVES];
        private final int[] moves = new int[0x10000];
        /** After so many plies: what White has more than Black, in pawns. Kept for a sacrifice only. */
        private final int[] balance = new int[0x10001];

        /**
         * Where the pattern is in a game: the number of plies before it - before the first of its moves,
         * or before the structure of its theme arose, or all plies for a mate - or -1 if it is not there.
         *
         * @param start the position the game starts from; left as the game's last position
         * @param line  the moves as they are stored: for each the place it has among the legal moves, or 255 for a pass
         * @param plies how many of them
         * @param result the place of the game's {@link Result} among the results
         */
        int find(Board start, byte[] line, int plies, int result) {
            if (plies < steps.size()) {
                return -1;
            }
            board.copyFrom(start);
            int[] since = {-1, -1}; // for White and for Black: the ply the structure of the theme stands from
            int structure = -1;
            int sacrificed = theme == null ? 0 : theme.sacrificed();
            boolean lasting = theme != null && theme.lasting() > 0;
            if (sacrificed != 0) {
                balance[0] = balance();
            }
            if (lasting) { // a game may begin with the structure on the board
                since[0] = stands(true) ? 0 : -1;
                since[1] = stands(false) ? 0 : -1;
            }
            for (int i = 0; i < plies; i++) {
                int count = board.legalMoves(legal);
                int at = line[i] & 0xFF;
                if (at == 0xFF ? !board.canPass() : at >= count) {
                    return -1; // damaged: nothing is found in it
                }
                if (sacrificed != 0 && i > 0 && takesBack(i - 1, count)) {
                    moves[i - 1] |= DEFENDED;
                }
                if (at == 0xFF) {
                    moves[i] = 0;
                    board.make(Move.NULL);
                } else {
                    int move = legal[at], from = Move.from(move), to = Move.to(move), piece = board.pieceAt(from) & 7;
                    boolean castles = board.isCastling(move);
                    boolean takes = !castles && (board.pieceAt(to) != 0 || piece == Board.PAWN && (from & 7) != (to & 7));
                    moves[i] = packed(piece, from, to, takes, Move.promo(move), !castles ? 0 : Board.isKingSide(move) ? 1 : 2);
                    if (takes) {
                        moves[i] |= (board.pieceAt(to) == 0 ? Board.PAWN : board.pieceAt(to) & 7) << 23; // in passing: a pawn
                    }
                    board.make(move);
                    if (checks && board.inCheck()) {
                        moves[i] |= 1 << 21;
                    }
                }
                if (sacrificed != 0) {
                    balance[i + 1] = balance();
                }
                if (structure < 0 && (theme == Theme.DOUBLE_CHECK ? board.checkers() > 1
                        : theme == Theme.UNDERPROMOTION && promotionOf(moves[i]) != 0 && promotionOf(moves[i]) != Board.QUEEN)) {
                    structure = i;
                    if (steps.isEmpty()) {
                        return structure;
                    }
                }
                if (lasting && structure < 0) {
                    for (int side = 0; side < 2; side++) {
                        if (!stands(side == 0)) {
                            since[side] = -1;
                        } else if (since[side] < 0) {
                            since[side] = i + 1;
                        } else if (i + 1 - since[side] >= theme.lasting()) {
                            structure = since[side];
                        }
                    }
                    if (structure >= 0 && steps.isEmpty()) {
                        return structure;
                    }
                }
            }
            boolean mate = false;
            if (checks && plies > 0 && checkOf(moves[plies - 1]) == 1 && board.legalMoves(legal) == 0) {
                moves[plies - 1] += 1 << 21;
                mate = true;
            }
            if (sacrificed != 0) {
                if (plies > 0 && takesBack(plies - 1, board.legalMoves(legal))) {
                    moves[plies - 1] |= DEFENDED;
                }
                structure = sacrifice(start.whiteToMove(), plies, result);
                if (structure < 0) {
                    return -1;
                }
            }
            if (theme != null && (theme.mate() ? !ends(mate) : structure < 0)) {
                return -1;
            }
            if (steps.isEmpty()) {
                return theme.mate() ? plies : structure;
            }
            for (int first = 0; first + steps.size() <= plies; first++) {
                if (played(first, false) || bothSides && played(first, true)) {
                    return first;
                }
            }
            return -1;
        }

        /** Whether the game, played to its last position, ends as the theme has it. */
        private boolean ends(boolean mate) {
            return switch (theme) {
                case MATE -> mate;
                case BACK_RANK_MATE -> mate && onTheBackRank();
                case SMOTHERED_MATE -> mate && smothered();
                case STALEMATE -> !board.inCheck() && board.legalMoves(legal) == 0;
                default -> false;
            };
        }

        /** Whether the move at a ply took something that one of the legal moves now on the board can take back: it was defended. */
        private boolean takesBack(int ply, int count) {
            if (!takesOf(moves[ply])) {
                return false;
            }
            for (int k = 0; k < count; k++) {
                if (Move.to(legal[k]) == toOf(moves[ply])) {
                    return true;
                }
            }
            return false;
        }

        /** What White has more than Black on the board, in pawns. */
        private int balance() {
            int pawns = 0;
            for (int piece = Board.PAWN; piece <= Board.QUEEN; piece++) {
                pawns += VALUE[piece] * (Long.bitCount(board.pieces(piece, true)) - Long.bitCount(board.pieces(piece, false)));
            }
            return pawns;
        }

        /**
         * The plies before the sacrifice of the theme, or -1 if there is none. A sacrifice is a piece taken,
         * for which its side is down in material by as much as the theme asks - measured from before that
         * side's move ahead of the capture, which may have taken something itself, both to the capture and
         * to {@value #SETTLED} plies after it, when what was to be taken back has been - by the side that goes on to win the game.
         * The piece must not have been defended: where its taker can be taken, it was exchanged or lost.
         * Without the condition of the win every blunder would be a sacrifice; and a side that is a piece up
         * already gives nothing when it gives one back.
         */
        private int sacrifice(boolean whiteBegins, int plies, int result) {
            for (int i = 1; i < plies; i++) {
                if ((moves[i] >> 23 & 7) != theme.sacrificed() || (moves[i] & DEFENDED) != 0) {
                    continue; // a piece that was defended is exchanged or lost, not given
                }
                boolean whiteGave = (i % 2 == 0) != whiteBegins; // the other side took at ply i
                if (result != (whiteGave ? Result.WHITE_WINS : Result.BLACK_WINS).ordinal()) {
                    continue;
                }
                // down at once, and still down when the next plies are played: not what is taken back, and not
                // a piece that took more than itself before it fell
                int atOnce = balance[i + 1] - balance[i - 1], then = balance[Math.min(plies, i + 1 + SETTLED)] - balance[i - 1];
                int ahead = whiteGave ? balance[i - 1] : -balance[i - 1];
                if (ahead < AHEAD && theme.lost(whiteGave ? -atOnce : atOnce) && theme.lost(whiteGave ? -then : then)) {
                    return i - 1;
                }
            }
            return -1;
        }

        private boolean played(int first, boolean mirrored) {
            for (int i = 0; i < steps.size(); i++) {
                if (!steps.get(i).matches(moves[first + i], mirrored)) {
                    return false;
                }
            }
            return true;
        }

        /** Whether the structure of the theme stands on the board for one side. */
        private boolean stands(boolean white) {
            long pawns = board.pieces(Board.PAWN, white), theirs = board.pieces(Board.PAWN, !white);
            switch (theme) {
                case ISOLATED_QUEEN_PAWN:
                    return (pawns & file(3)) != 0 && (pawns & (file(2) | file(4))) == 0 && middlegame();
                case HANGING_PAWNS:
                    return (pawns & file(2)) != 0 && (pawns & file(3)) != 0 && (pawns & (file(1) | file(4))) == 0
                            && (theirs & (file(2) | file(3))) == 0 && middlegame();
                case OPPOSITE_BISHOPS: {
                    long mine = board.pieces(Board.BISHOP, white), other = board.pieces(Board.BISHOP, !white);
                    return white && Long.bitCount(mine) == 1 && Long.bitCount(other) == 1
                            && ((mine & LIGHT) != 0) != ((other & LIGHT) != 0)
                            && (board.pieces(Board.KNIGHT, true) | board.pieces(Board.KNIGHT, false)) == 0
                            && (board.pieces(Board.ROOK, true) | board.pieces(Board.ROOK, false) | board.pieces(Board.QUEEN, true)
                                    | board.pieces(Board.QUEEN, false)) != 0;
                }
                case QUEEN_AGAINST_MINORS:
                    return only(white, Board.QUEEN, 1) && count(!white, Board.BISHOP) + count(!white, Board.KNIGHT) >= 2
                            && count(!white, Board.ROOK) + count(!white, Board.QUEEN) == 0;
                case QUEEN_AGAINST_TWO_ROOKS:
                    return only(white, Board.QUEEN, 1) && only(!white, Board.ROOK, 2);
                case ROOK_AND_MINOR_AGAINST_ROOK:
                    return Long.bitCount(board.pieces(Board.BISHOP, white) | board.pieces(Board.KNIGHT, white)) == 1
                            && Long.bitCount(board.pieces(Board.ROOK, white)) == 1 && Long.bitCount(board.pieces(Board.ROOK, !white)) == 1
                            && (board.pieces(Board.QUEEN, true) | board.pieces(Board.QUEEN, false) | board.pieces(Board.PAWN, true)
                                    | board.pieces(Board.PAWN, false) | board.pieces(Board.BISHOP, !white) | board.pieces(Board.KNIGHT, !white)) == 0;
                case ROOK_AGAINST_MINOR:
                    return (minors(white, 1, 0) || minors(white, 0, 1)) && Long.bitCount(board.pieces(Board.ROOK, !white)) == 1
                            && (board.pieces(Board.BISHOP, !white) | board.pieces(Board.KNIGHT, !white) | board.pieces(Board.QUEEN, !white)) == 0;
                case ROOK_ENDGAME:
                    return white && endgame(Board.ROOK, 1);
                case DOUBLE_ROOK_ENDGAME:
                    return white && endgame(Board.ROOK, 2);
                case QUEEN_ENDGAME:
                    return white && endgame(Board.QUEEN, 1);
                case BISHOP_ENDGAME:
                    return white && endgame(Board.BISHOP, 1);
                case KNIGHT_ENDGAME:
                    return white && endgame(Board.KNIGHT, 1);
                case OPPOSITE_BISHOPS_ENDGAME:
                    return white && endgame(Board.BISHOP, 1)
                            && ((board.pieces(Board.BISHOP, true) & LIGHT) != 0) != ((board.pieces(Board.BISHOP, false) & LIGHT) != 0);
                case PAWN_ENDGAME:
                    return white && endgame(0, 0);
                case TWO_MINORS_AGAINST_ROOK:
                    return (minors(white, 2, 0) || minors(white, 1, 1) || minors(white, 0, 2))
                            && Long.bitCount(board.pieces(Board.ROOK, !white)) == 1
                            && (board.pieces(Board.BISHOP, !white) | board.pieces(Board.KNIGHT, !white) | board.pieces(Board.QUEEN, !white)) == 0;
                case BISHOP_AGAINST_KNIGHT:
                    return minors(white, 1, 0) && minors(!white, 0, 1);
                case BISHOP_PAIR_ENDGAME:
                    return minors(white, 2, 0) && (minors(!white, 1, 1) || minors(!white, 0, 2));
                default:
                    return false;
            }
        }

        private int count(boolean white, int piece) {
            return Long.bitCount(board.pieces(piece, white));
        }

        /** Whether a side has so many pieces of one kind and, its king and pawns apart, nothing else. */
        private boolean only(boolean white, int kind, int many) {
            for (int piece = Board.KNIGHT; piece <= Board.QUEEN; piece++) {
                if (count(white, piece) != (piece == kind ? many : 0)) {
                    return false;
                }
            }
            return true;
        }

        /** Whether a side has just so many bishops and knights, no rook and no queen, with a pawn on the board. */
        private boolean minors(boolean white, int bishops, int knights) {
            return Long.bitCount(board.pieces(Board.BISHOP, white)) == bishops && Long.bitCount(board.pieces(Board.KNIGHT, white)) == knights
                    && (board.pieces(Board.ROOK, white) | board.pieces(Board.QUEEN, white)) == 0
                    && (board.pieces(Board.PAWN, true) | board.pieces(Board.PAWN, false)) != 0;
        }

        /** Whether each side has so many pieces of one kind and nothing else but its king and pawns, with a pawn on the board. */
        private boolean endgame(int kind, int each) {
            for (int piece = Board.KNIGHT; piece <= Board.QUEEN; piece++) {
                int wanted = piece == kind ? each : 0;
                if (Long.bitCount(board.pieces(piece, true)) != wanted || Long.bitCount(board.pieces(piece, false)) != wanted) {
                    return false;
                }
            }
            return (board.pieces(Board.PAWN, true) | board.pieces(Board.PAWN, false)) != 0;
        }

        private boolean middlegame() {
            int pieces = 0;
            for (int piece = Board.KNIGHT; piece <= Board.QUEEN; piece++) {
                pieces += Long.bitCount(board.pieces(piece, true) | board.pieces(piece, false));
            }
            return pieces >= MIDDLEGAME_PIECES;
        }

        /** Of a position that is mate: whether a knight gives the check and the king has its own men on every square next to it. */
        private boolean smothered() {
            boolean white = board.whiteToMove();
            int king = Long.numberOfTrailingZeros(board.pieces(Board.KING, white)), file = king & 7, rank = king >> 3;
            long knights = board.pieces(Board.KNIGHT, !white);
            boolean byKnight = false;
            for (int df = -2; df <= 2; df++) {
                for (int dr = -2; dr <= 2; dr++) {
                    int f = file + df, r = rank + dr;
                    if (f < 0 || f > 7 || r < 0 || r > 7 || df == 0 && dr == 0) {
                        continue;
                    }
                    if (Math.abs(df) + Math.abs(dr) == 3) {
                        byKnight |= (knights & 1L << (r * 8 + f)) != 0;
                    } else if (Math.abs(df) <= 1 && Math.abs(dr) <= 1) {
                        int there = board.pieceAt(r * 8 + f);
                        if (there == 0 || (there & Board.BLACK) != 0 == white) {
                            return false;
                        }
                    }
                }
            }
            return byKnight;
        }

        /** Of a position that is mate: whether the king is on its first rank, shut in by its own men, with a rook or a queen on that rank. */
        private boolean onTheBackRank() {
            boolean white = board.whiteToMove();
            int king = Long.numberOfTrailingZeros(board.pieces(Board.KING, white));
            if (king >> 3 != (white ? 0 : 7)) {
                return false;
            }
            for (int file = Math.max(0, (king & 7) - 1); file <= Math.min(7, (king & 7) + 1); file++) {
                int inFront = board.pieceAt((white ? 8 : 48) + file);
                if (inFront == 0 || (inFront & Board.BLACK) != 0 == white) {
                    return false;
                }
            }
            for (int step = -1; step <= 1; step += 2) { // along the rank, both ways, to the first man
                for (int s = king + step; s >> 3 == king >> 3; s += step) {
                    int there = board.pieceAt(s);
                    if (there != 0) {
                        int piece = there & 7;
                        if ((there & Board.BLACK) != 0 == white && (piece == Board.ROOK || piece == Board.QUEEN)) {
                            return true;
                        }
                        break;
                    }
                }
            }
            return false;
        }
    }

    private static long file(int file) {
        return FILE_A << file;
    }
}

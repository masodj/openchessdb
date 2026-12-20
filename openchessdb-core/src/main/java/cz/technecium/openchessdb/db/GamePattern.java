package cz.technecium.openchessdb.db;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What {@link ChessDatabase#findPattern} looks for in the moves of games: moves played one after the
 * other, a theme, the material on the board, or several of them. Unlike a search by position, which the index answers, this has every game
 * played through, so it takes as long as the games are many.
 *
 * <p><b>Moves</b> are written as in a game, with spaces between them: {@code Bxh7+ Kxh7 Ng5+}. A
 * move is found wherever it is played, by either side, and the same moves seen from the other side
 * of the board are found too - {@code Bxh2+ Kxh2 Ng4+} by Black here. In a move,
 * <ul>
 * <li>{@code ?} stands for any piece, any file or any rank: {@code ?xh7}, {@code Rd?}, {@code N?5};
 * <li>{@code *} stands for any move at all: {@code Bxh7+ * Ng5+};
 * <li>the file or the rank a piece comes from is a part of the move as it is written in a game: {@code Nbd7}
 *     is the move that is written so, because another knight could go to d7 as well - a knight that goes there
 *     from the b-file alone is {@code Nd7}, which finds both;
 * <li>{@code x} says that the move takes, and without it the move does not take;
 * <li>{@code +} says that the move gives check, {@code ++} that it gives check with two pieces at once and
 *     {@code #} that it mates; without them it may or may not;
 * <li>{@code =} and a piece say what a pawn is promoted to, and the pawn may be written as {@code P}:
 *     {@code P?8=N}, or {@code e8=N}, is a promotion to a knight - and a move without it is no promotion;
 * <li>{@code ep} after a pawn's capture says that it takes in passing: {@code exd6ep}, or {@code P?x??ep} for any
 *     such capture - and without it the pawn may take in passing or not;
 * <li>square brackets hold what may stand in their place, any of it: squares, files, ranks or pieces -
 *     {@code Q[h5g4]} is the queen to h5 or to g4, {@code [RQ]d8} a rook or the queen to d8,
 *     {@code ?8=[NBR]} a promotion to less than a queen. With commas between them they hold whatever is written
 *     there: {@code [Qh5,Ng5,O-O]};
 * <li>{@code O-O} and {@code O-O-O} are castling.
 * </ul>
 * Move numbers and dots are left out, so a line copied from a game can be searched for as it is.
 *
 * <p><b>Material and pattern</b> is a mask of conditions, with spaces between them, that a position
 * has to meet all at once. The letters of the pieces are {@code Q}, {@code R}, {@code B}, {@code N}
 * and {@code P}, {@code L} for the bishops on light squares and {@code D} for those on dark squares,
 * {@code M} for a minor piece - a bishop or a knight -, {@code K} for the king and {@code A} for any
 * piece; capital letters are White's pieces and small letters Black's.
 * <ul>
 * <li>A number of pieces: the letter, then how few and how many of them the side has -
 *     {@code Q01R12L11D11N00P05} is no or one queen, one or two rooks, a bishop on light squares and one
 *     on dark squares, no knight and up to five pawns. One digit is a number that has to be met:
 *     {@code R1} is {@code R11}. Of a piece the mask does not name there may be any number.
 * <li>A difference: with {@code +} the numbers say how many more of the pieces the side has than the
 *     other - {@code R+1 m+1} is White a rook up and Black a minor piece up, the exchange, whatever else
 *     is on the board; {@code P+0} is as many pawns as the other side has.
 * <li>A zone: after a colon, the squares the pieces are counted on - squares ({@code e7}), rectangles
 *     ({@code c-f2-3}, {@code a-h7} for a rank, {@code f2-7} for a part of a file) and lines from a
 *     square to a square ({@code a2-c4}), with commas between them: {@code R2:a-h7} is two rooks on
 *     the seventh rank, {@code p3:f2-7} three black pawns on the f-file, {@code P0:c2-7,e2-7} no
 *     white pawn on the files beside the d-file. A piece may be named again with another zone.
 * <li>{@code O} says that each side has one bishop and the two are on squares of different colours.
 * <li>Pieces on squares: the letter and the square - {@code Kd3 Pe2 kf2 pe3}; {@code _e4} is a square
 *     with nothing on it. In braces, with {@code H}, {@code V} or both after them, the pieces may stand
 *     shifted as a whole along the ranks, along the files or both, as far as they stay on the board:
 *     {@code {Kd3 Pe2 kf2 pe3}HV}. Of several such patterns each has to be found, each wherever it is.
 * <li>Numbers with zones may stand in braces too, and their zones are shifted with the pattern:
 *     {@code {P3:a2-7}H} is three white pawns on any file. What asks for pieces - a piece on a square,
 *     a zone with at least one piece or with more than the other side - stays on the board; a zone that
 *     may be empty goes along and is cut at the edge, so {@code {P1:d2-7 P0:c2-7,e2-7}H} is an isolated
 *     pawn on any file, the a-file included.
 * </ul>
 * A mask with pieces on squares counts the moment the position is on the board; any other when it
 * stays for {@value #ENDGAME_LASTING} plies on end. Looked for from the other side of the board, the
 * colours of the pieces change, the first rank is the eighth, and the colours of the bishops' squares
 * change with them.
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
        QUEEN_AGAINST_TWO_ROOKS,
        /**
         * A move of the game gives check by a piece other than the one that moved, which was in its way - with a
         * check by the piece that moved as well, a double check, or without. Castling is no such move.
         */
        DISCOVERED_CHECK;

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
                        KNIGHT_SACRIFICE, MATE, STALEMATE, DOUBLE_CHECK, UNDERPROMOTION, DISCOVERED_CHECK -> 0;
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
            Pattern.compile("([KQRBNP?])?([a-h?])?([1-8])?(x)?([a-h?])([1-8?])(?:=?([QRBN]))?(e\\.?p\\.?)?(\\+\\+|[+#])?");
    /** What square brackets hold when nothing is between its parts: squares, or single letters and digits. */
    private static final Pattern PART = Pattern.compile("[a-h][1-8]|.");
    /** The moves one move with brackets may stand for, at most. */
    private static final int CHOICES_AT_MOST = 256;
    /** The plies after a capture by which an exchange is over, so that what is still missing then was given. */
    static final int SETTLED = 4;
    /** In a move of a game: what it took can be taken back. */
    private static final int DEFENDED = 1 << 26;
    /** In a move of a game by a piece: written as it is in a game, it names the file, the rank it comes from. */
    private static final int FROM_FILE = 1 << 27, FROM_RANK = 1 << 28;
    /** In a move of a game: a pawn takes in passing. */
    private static final int IN_PASSING = 1 << 29;
    /** In a move of a game: it gives check with two pieces at once. */
    private static final int DOUBLE_CHECK = 1 << 30;
    /** With so many pawns more than the other side, a piece given is given back and no sacrifice. */
    private static final int AHEAD = 3;
    /** What a pawn, a knight, a bishop, a rook and a queen are worth, in pawns. */
    private static final int[] VALUE = {0, 1, 3, 3, 5, 9};
    private static final long FILE_A = 0x0101010101010101L;
    private static final long LIGHT = 0x55AA55AA55AA55AAL;

    /** One move of the pattern; -1 where anything goes. */
    private record Step(boolean any, int castle, int piece, int fromFile, int fromRank, boolean takes, int toFile, int toRank,
            int promotion, int check, boolean inPassing, boolean twice) {
        boolean matches(int move, boolean mirrored) {
            if (any) {
                return true;
            }
            if (twice && (move & DOUBLE_CHECK) == 0 || inPassing && (move & IN_PASSING) == 0) {
                return false;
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
            if (pieceOf(move) != Board.PAWN
                    && (fromFile >= 0 && (move & FROM_FILE) == 0 || fromRank >= 0 && (move & FROM_RANK) == 0)) {
                return false; // Nbd7 is not the move that a game has as Nd7
            }
            return (piece < 0 || piece == pieceOf(move)) && takes == takesOf(move) && promotion == promotionOf(move)
                    && (fromFile < 0 || fromFile == (from & 7)) && (fromRank < 0 || fromRank == rank(from, mirrored))
                    && (toFile < 0 || toFile == (to & 7)) && (toRank < 0 || toRank == rank(to, mirrored));
        }

        private static int rank(int square, boolean mirrored) {
            return mirrored ? 7 - (square >> 3) : square >> 3;
        }
    }

    /** The letters of the pieces in a mask of material, in the order {@link #reletteredMaterial} takes others in. */
    public static final String MATERIAL_LETTERS = MaterialMask.LETTERS;

    /**
     * A mask of material written with other letters for the pieces - those of another language. Only the
     * letters that stand for pieces are changed, not those of files; what cannot be read stays as it is.
     *
     * @param from   the letters the mask is written with, one for each of {@link #MATERIAL_LETTERS}
     * @param to     the letters to write it with
     * @param strict whether a letter that is no piece of {@code from} is refused
     * @throws IllegalArgumentException if strict, at such a letter; its message is the mask from there on
     */
    public static String reletteredMaterial(String mask, String from, String to, boolean strict) {
        if (from.length() != MATERIAL_LETTERS.length() || to.length() != from.length()) {
            throw new IllegalStateException("letters of a mask: " + from + ", " + to);
        }
        return MaterialMask.relettered(mask, from, to, strict);
    }

    /** For each move of the pattern: the moves it may be, any of them. */
    private final List<Step[]> steps;
    private final Theme theme;
    private final MaterialMask material;
    private final boolean checks;
    /** Whether a move of the pattern says where its piece comes from, so that this has to be known of the moves of the games. */
    private final boolean origins;
    /** Whether the moves are looked for from the other side of the board as well. */
    private final boolean bothSides;

    private GamePattern(List<Step[]> steps, Theme theme, MaterialMask material, boolean bothSides) {
        this.bothSides = bothSides;
        this.material = material;
        this.steps = steps;
        this.theme = theme;
        this.origins = steps.stream().anyMatch(any -> java.util.Arrays.stream(any).anyMatch(s -> s.fromFile >= 0 || s.fromRank >= 0));
        this.checks = theme != null && theme.mate() || steps.stream().anyMatch(any -> java.util.Arrays.stream(any).anyMatch(s -> s.check > 0));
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
        return of(moves, theme, null, bothSides);
    }

    /**
     * A pattern of moves, of a theme, of material, or of several of them, which then all have to be in the game.
     *
     * @param material the mask of the material, see the class comment; null or empty for none
     * @throws IllegalArgumentException if a move or a part of the mask cannot be read - its message is that move
     *                                  or that part - or if nothing is asked for
     */
    public static GamePattern of(String moves, Theme theme, String material, boolean bothSides) {
        MaterialMask mask = material == null || material.isBlank() ? null : MaterialMask.of(material);
        List<Step[]> steps = new ArrayList<>();
        if (moves != null) {
            for (String word : spacesInBracketsAsCommas(moves).trim().split("\\s+")) {
                String move = word.replaceFirst("^\\d+\\.+", "").replace('0', 'O'); // "12.Bxh7+", "12...Kxh7", "0-0"
                if (move.isEmpty() || move.matches("\\.+")) {
                    continue;
                }
                steps.add(choices(move, word).stream().map(choice -> step(choice, word)).toArray(Step[]::new));
            }
        }
        if (steps.isEmpty() && theme == null && mask == null) {
            throw new IllegalArgumentException("");
        }
        return new GamePattern(List.copyOf(steps), theme, mask, bothSides);
    }

    private static String spacesInBracketsAsCommas(String moves) {
        StringBuilder sb = new StringBuilder(moves);
        boolean inside = false;
        for (int i = 0; i < sb.length(); i++) {
            char c = sb.charAt(i);
            inside = c == '[' || inside && c != ']';
            if (inside && Character.isWhitespace(c)) {
                sb.setCharAt(i, ',');
            }
        }
        return sb.toString();
    }

    /** The moves a move with square brackets stands for: one for each way of taking one part from each pair of brackets. */
    private static List<String> choices(String move, String asWritten) {
        List<String> all = List.of("");
        int at = 0;
        while (at < move.length()) {
            int open = move.indexOf('[', at), close = open < 0 ? -1 : move.indexOf(']', open);
            String plain = move.substring(at, open < 0 ? move.length() : open);
            if (plain.indexOf(']') >= 0 || open >= 0 && close < 0) {
                throw new IllegalArgumentException(asWritten);
            }
            List<String> parts = new ArrayList<>();
            if (open >= 0) {
                String held = move.substring(open + 1, close);
                if (held.matches(".*[,;|/].*")) {
                    for (String part : held.split("[,;|/]+")) {
                        if (!part.isEmpty()) {
                            parts.add(part);
                        }
                    }
                } else {
                    Matcher m = PART.matcher(held);
                    while (m.find()) {
                        parts.add(m.group());
                    }
                }
                if (parts.isEmpty() || held.indexOf('[') >= 0) {
                    throw new IllegalArgumentException(asWritten);
                }
            } else {
                parts.add("");
            }
            if (all.size() * parts.size() > CHOICES_AT_MOST) {
                throw new IllegalArgumentException(asWritten);
            }
            List<String> longer = new ArrayList<>();
            for (String begun : all) {
                for (String part : parts) {
                    longer.add(begun + plain + part);
                }
            }
            all = longer;
            at = open < 0 ? move.length() : close + 1;
        }
        return all;
    }

    private static Step step(String move, String asWritten) {
        if (move.equals("*")) {
            return new Step(true, 0, -1, -1, -1, false, -1, -1, 0, 0, false, false);
        }
        String bare = move.replaceAll("[+#]+$", "");
        boolean twice = move.endsWith("++");
        int check = move.endsWith("#") ? 2 : move.endsWith("+") ? 1 : 0;
        if (bare.equals("O-O") || bare.equals("O-O-O")) {
            return new Step(false, bare.length() == 3 ? 1 : 2, Board.KING, -1, -1, false, -1, -1, 0, check, false, twice);
        }
        Matcher m = MOVE.matcher(move);
        if (!m.matches()) {
            throw new IllegalArgumentException(asWritten);
        }
        String piece = m.group(1);
        boolean inPassing = m.group(8) != null;
        if (inPassing && (m.group(4) == null || piece != null && !piece.equals("P") && !piece.equals("?") || m.group(7) != null)) {
            throw new IllegalArgumentException(asWritten); // only a pawn takes so, and it is not promoted by it
        }
        return new Step(false, 0, piece == null ? Board.PAWN : piece.equals("?") ? -1 : " PNBRQK".indexOf(piece.charAt(0)),
                m.group(2) == null || m.group(2).equals("?") ? -1 : m.group(2).charAt(0) - 'a', m.group(3) == null ? -1 : m.group(3).charAt(0) - '1',
                m.group(4) != null, m.group(5).equals("?") ? -1 : m.group(5).charAt(0) - 'a',
                m.group(6).equals("?") ? -1 : m.group(6).charAt(0) - '1',
                m.group(7) == null ? 0 : " PNBRQK".indexOf(m.group(7).charAt(0)), check, inPassing, twice);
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
        /** Of the mask of material: how its pieces stood when it was last asked, and what it said for either side of the board. */
        private final long[] materialSeen = material == null ? null : material.seen();
        private final boolean[] materialOn = new boolean[2];

        /**
         * Where the pattern is in a game: the number of plies before it - before the first of its moves,
         * or before the structure of its theme arose, or all plies for a mate, or before its material was
         * on the board - or -1 if it is not there.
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
            // as written and from the other side: the ply the material is on the board from; then where it stayed
            int[] materialSince = {-1, -1};
            int materialAt = material == null ? 0 : -1;
            int materialLasting = material == null ? 0 : material.lasting();
            boolean allMoves = sacrificed != 0 || origins;
            if (material != null) {
                material.changed(board, materialSeen); // from here on the mask is asked again only when its pieces moved
            }
            for (int side = 0; material != null && side < (bothSides ? 2 : 1); side++) {
                materialOn[side] = material.on(board, side == 1);
                materialSince[side] = materialOn[side] ? 0 : -1;
                if (materialSince[side] == 0 && materialLasting == 0) {
                    materialAt = 0; // a pattern of pieces on squares counts the moment it is there
                }
            }
            if (material != null && materialAt == 0 && steps.isEmpty() && theme == null) {
                return 0;
            }
            for (int i = 0; i < plies; i++) {
                int at = line[i] & 0xFF;
                // how many legal moves there are matters for some of what is looked for; else the move played is enough
                int count = allMoves ? board.legalMoves(legal) : at == 0xFF ? 0 : board.legalMoves(legal, at);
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
                    if (origins && piece != Board.PAWN && piece != Board.KING) {
                        moves[i] |= written(move, piece, count);
                    }
                    if (takes) {
                        moves[i] |= (board.pieceAt(to) == 0 ? Board.PAWN : board.pieceAt(to) & 7) << 23; // in passing: a pawn
                        if (board.pieceAt(to) == 0) {
                            moves[i] |= IN_PASSING;
                        }
                    }
                    board.make(move);
                    if (checks && board.inCheck()) {
                        if (board.checkers() > 1) {
                            moves[i] |= DOUBLE_CHECK;
                        }
                        moves[i] |= 1 << 21;
                    }
                }
                if (sacrificed != 0) {
                    balance[i + 1] = balance();
                }
                if (structure < 0 && (theme == Theme.DISCOVERED_CHECK
                        ? pieceOf(moves[i]) != 0 && castleOf(moves[i]) == 0 && (board.checkerSquares() & ~(1L << toOf(moves[i]))) != 0
                        : theme == Theme.DOUBLE_CHECK ? board.checkers() > 1
                        : theme == Theme.UNDERPROMOTION && promotionOf(moves[i]) != 0 && promotionOf(moves[i]) != Board.QUEEN)) {
                    structure = i;
                    if (steps.isEmpty() && materialAt >= 0) {
                        return structure;
                    }
                }
                boolean moved = materialAt < 0 && material.changed(board, materialSeen);
                for (int side = 0; materialAt < 0 && side < (bothSides ? 2 : 1); side++) {
                    if (moved) {
                        materialOn[side] = material.on(board, side == 1);
                    }
                    if (!materialOn[side]) {
                        materialSince[side] = -1;
                    } else {
                        if (materialSince[side] < 0) {
                            materialSince[side] = i + 1;
                        }
                        if (i + 1 - materialSince[side] < materialLasting) {
                            continue;
                        }
                        materialAt = materialSince[side];
                        if (steps.isEmpty() && (theme == null || structure >= 0 && !theme.mate() && sacrificed == 0)) {
                            return theme == null ? materialAt : structure;
                        }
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
                    if (structure >= 0 && steps.isEmpty() && materialAt >= 0) {
                        return structure;
                    }
                }
            }
            if (materialAt < 0) {
                return -1;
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
                return theme == null ? materialAt : theme.mate() ? plies : structure;
            }
            for (int first = 0; first + steps.size() <= plies; first++) {
                if (played(first, false) || bothSides && played(first, true)) {
                    return first;
                }
            }
            return -1;
        }

        /**
         * What a game writes of the square a piece comes from, the move being one of the legal moves on the
         * board: nothing if no other piece of its kind can go to the same square, else the file if that
         * tells them apart, else the rank, else both.
         */
        private int written(int move, int piece, int count) {
            int from = Move.from(move), to = Move.to(move);
            boolean other = false, onFile = false, onRank = false;
            for (int k = 0; k < count; k++) {
                int there = Move.from(legal[k]);
                if (there != from && Move.to(legal[k]) == to && (board.pieceAt(there) & 7) == piece) {
                    other = true;
                    onFile |= (there & 7) == (from & 7);
                    onRank |= there >> 3 == from >> 3;
                }
            }
            return !other ? 0 : !onFile ? FROM_FILE : !onRank ? FROM_RANK : FROM_FILE | FROM_RANK;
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
                boolean any = false;
                for (Step step : steps.get(i)) {
                    any |= step.matches(moves[first + i], mirrored);
                }
                if (!any) {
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

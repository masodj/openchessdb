package cz.openchessdb.source;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The endgame tablebases of Lichess (Syzygy, up to seven men, and eight men with a pair of pawns that block each other): for a position, who wins it with
 * perfect play, and the same for every move that can be played in it.
 */
public final class Tablebase {
    /** The address of the tablebase server; tests point it at a server of their own. */
    static String site = "https://tablebase.lichess.ovh";
    /** The most men the tables know. */
    public static final int MEN = 7;

    /** How a position ends with perfect play, for the side that is to move in it. */
    public enum Outcome {
        WIN,
        /** A win, unless the fifty-move rule comes first: the tables cannot tell at this point of the game. */
        MAYBE_WIN,
        /** A win on the board, but the fifty-move rule makes it a draw. */
        CURSED_WIN,
        DRAW,
        /** A loss on the board, saved by the fifty-move rule. */
        BLESSED_LOSS,
        MAYBE_LOSS,
        LOSS,
        UNKNOWN;

        /** The same outcome as the other side sees it. */
        public Outcome reversed() {
            return switch (this) {
                case WIN -> LOSS;
                case MAYBE_WIN -> MAYBE_LOSS;
                case CURSED_WIN -> BLESSED_LOSS;
                case BLESSED_LOSS -> CURSED_WIN;
                case MAYBE_LOSS -> MAYBE_WIN;
                case LOSS -> WIN;
                default -> this;
            };
        }

        static Outcome of(String category) {
            return switch (category) {
                case "win" -> WIN;
                case "syzygy-win", "maybe-win" -> MAYBE_WIN;
                case "cursed-win" -> CURSED_WIN;
                case "draw" -> DRAW;
                case "blessed-loss" -> BLESSED_LOSS;
                case "syzygy-loss", "maybe-loss" -> MAYBE_LOSS;
                case "loss" -> LOSS;
                default -> UNKNOWN;
            };
        }
    }

    /**
     * A move that can be played in the position.
     *
     * @param san     the move in English notation
     * @param outcome how the game ends after it, for the side that plays it
     * @param mate    the number of moves to mate after it, counted from this move, or 0 if unknown or no mate comes
     * @param dtz     half-moves, after it, to the next capture or pawn move on the way to the result, or null if unknown
     * @param zeroing whether it is a capture or a pawn move itself
     * @param dtc     moves, after it, to the next capture or promotion on the way to the result, or null if unknown: what
     *                the tables of eight men say instead of the other numbers
     */
    public record Move(String san, Outcome outcome, int mate, Integer dtz, boolean zeroing, boolean checkmate, boolean stalemate,
            Integer dtc) {}

    /**
     * @param outcome for the side to move
     * @param mate    the number of moves to mate, or 0 if unknown or no mate comes
     * @param dtz     half-moves to the next capture or pawn move on the way to the result, or null if unknown
     * @param moves   the legal moves, the best for the side to move first
     * @param dtc     moves to the next capture or promotion on the way to the result, or null if unknown
     */
    public record Position(Outcome outcome, int mate, Integer dtz, boolean checkmate, boolean stalemate, List<Move> moves, Integer dtc) {}

    private Tablebase() {}

    /**
     * Whether the tables can know the position: nobody may castle, and there are at most seven
     * men, or eight with a white pawn and a black one on a file that stand in each other's way
     * (the tables of such positions are called op1).
     */
    public static boolean covers(String fen) {
        String[] fields = fen.trim().split("\\s+");
        if (fields.length < 3 || !fields[2].equals("-")) {
            return false;
        }
        long men = fields[0].chars().filter(Character::isLetter).count();
        return men >= 2 && (men <= MEN || men == MEN + 1 && opposedPawns(fields[0]));
    }

    /** Whether a white pawn has a black one before it on its file. */
    private static boolean opposedPawns(String board) {
        int[] lowestWhite = new int[8], highestBlack = new int[8];
        java.util.Arrays.fill(lowestWhite, 8);
        java.util.Arrays.fill(highestBlack, -1);
        int rank = 7, file = 0;
        for (char c : board.toCharArray()) {
            if (c == '/') {
                rank--;
                file = 0;
            } else if (Character.isDigit(c)) {
                file += c - '0';
            } else {
                if (file < 8 && c == 'P') {
                    lowestWhite[file] = Math.min(lowestWhite[file], rank);
                } else if (file < 8 && c == 'p') {
                    highestBlack[file] = Math.max(highestBlack[file], rank);
                }
                file++;
            }
        }
        for (int f = 0; f < 8; f++) {
            if (lowestWhite[f] < highestBlack[f]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Asks for the position.
     *
     * @param version the application's version, to tell the server who is asking; may be null
     * @throws OpeningExplorer.BusyException if the server wants a pause
     */
    public static Position lookup(String fen, String version) throws IOException {
        String body = OpeningExplorer.get(site + "/standard?fen=" + URLEncoder.encode(fen, StandardCharsets.UTF_8).replace("+", "%20"),
                "application/json", version);
        try {
            return read(Json.parse(body));
        } catch (IllegalArgumentException e) {
            throw new IOException("Lichess: " + e.getMessage());
        }
    }

    static Position read(Object json) {
        if (Json.text(json, "category").isEmpty()) {
            throw new IllegalArgumentException("not an answer of the tablebase");
        }
        List<Move> moves = new ArrayList<>();
        for (Object m : Json.list(json, "moves")) {
            String san = Json.text(m, "san");
            if (!san.isEmpty()) {
                // the server says how the position after the move is for the one who is to move there: the opponent
                Outcome outcome = Outcome.of(Json.text(m, "category")).reversed();
                Integer dtm = decided(outcome) ? whole(m, "dtm") : null; // a draw comes with a zero
                moves.add(new Move(san, outcome, dtm == null ? 0 : Math.abs(dtm) / 2 + 1,
                        whole(m, "dtz"), flag(m, "zeroing"), flag(m, "checkmate"), flag(m, "stalemate"), whole(m, "dtc")));
            }
        }
        Outcome outcome = Outcome.of(Json.text(json, "category"));
        Integer dtm = decided(outcome) ? whole(json, "dtm") : null;
        return new Position(outcome, dtm == null ? 0 : (Math.abs(dtm) + 1) / 2, whole(json, "dtz"),
                flag(json, "checkmate"), flag(json, "stalemate"), moves, whole(json, "dtc"));
    }

    private static boolean decided(Outcome outcome) {
        return outcome != Outcome.DRAW && outcome != Outcome.UNKNOWN;
    }

    private static Integer whole(Object object, String name) {
        return Json.get(object, name) instanceof Double d ? (int) Math.round(d) : null;
    }

    private static boolean flag(Object object, String name) {
        return Boolean.TRUE.equals(Json.get(object, name));
    }
}

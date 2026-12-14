package cz.technecium.openchessdb.db;

import java.util.List;
import java.util.Map;

/**
 * Outcome of an import.
 *
 * @param imported                      games added to the database
 * @param rejected                      games skipped because they could not be read or stored (illegal move in
 *                                      the main line, bad start position)
 * @param gamesWithTruncatedVariations  imported games in which a variation was cut short at a move that is
 *                                      not legal (annotators' null moves, typos); the rest of the game is intact
 * @param errors                        why the first rejected games were rejected, up to {@link #ERRORS_AT_MOST},
 *                                      with their line in the file or their number in the source
 * @param deleted                       records of a ChessBase database that are marked as deleted there, and left out
 * @param texts                         records of a ChessBase database that are texts, not games, and left out
 * @param reasons                       how many games were rejected for which reason, the most frequent first;
 *                                      a reason is the message without what differs from game to game
 * @param nullMoves                     of the games with a line cut short, those where it was cut at a null move
 * @param cutGames                      the games with a line cut short, up to {@link #CUT_GAMES_AT_MOST}: the number
 *                                      of the game in this database, its players, and where and why the line was cut
 */
public record ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors,
        long deleted, long texts, Map<String, Long> reasons, long nullMoves, List<String> cutGames) {
    public ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors) {
        this(imported, rejected, gamesWithTruncatedVariations, errors, 0, 0, Map.of());
    }

    public ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors,
            long deleted, long texts, Map<String, Long> reasons) {
        this(imported, rejected, gamesWithTruncatedVariations, errors, deleted, texts, reasons, 0, List.of());
    }

    /** Of so many rejected games the reason is kept game by game; the rest is only counted by reason. */
    public static final int ERRORS_AT_MOST = 10_000;

    /** So many games with a line cut short are named; the rest is only counted. */
    public static final int CUT_GAMES_AT_MOST = 100_000;

    /**
     * A PGN tag by which a reader of another format tells the import that it had to cut a line of
     * the game short, and where: the tag is not stored, its text is reported with the game.
     */
    public static final String NOTE_TAG = "OpenChessDBImportNote";

    /** What the notes about a line cut at a null move have in common. */
    public static final String NULL_MOVE = "null move";

    /** A half-move the way a game names it: "15." for White's and "15..." for Black's, counted from 0. */
    public static String moveNumber(int halfMove) {
        return halfMove / 2 + 1 + (halfMove % 2 == 0 ? "." : "...");
    }

    /** So many different reasons are counted; what comes after is counted as one. */
    private static final int REASONS_AT_MOST = 40;

    /**
     * What is common to the messages of one kind: the message without the move, the position and
     * the numbers it names, as in "Illegal or ambiguous move" or "move N: the king is left in check".
     */
    public static String reason(String message) {
        String s = String.valueOf(message);
        int quote = s.indexOf('\'');
        if (quote >= 0) {
            s = s.substring(0, quote);
        }
        int colon = s.lastIndexOf(": ");
        if (colon >= 0 && (s.indexOf('/', colon) >= 0 || s.contains("FEN") || s.contains("Side not to move"))) {
            s = s.substring(0, colon); // a position follows
        }
        // the squares and moves named, then the numbers that stand alone (not the one of Chess960)
        return s.replaceAll("\\b[a-h][1-8](?:[a-h][1-8][qrbn]?)?\\b", "…").replaceAll("\\b\\d+\\b", "N").strip();
    }

    /** Counts one more game rejected with the message. */
    public static void count(Map<String, Long> reasons, String message) {
        String reason = reason(message);
        reasons.merge(reasons.containsKey(reason) || reasons.size() < REASONS_AT_MOST ? reason : "…", 1L, Long::sum);
    }

    /** The reasons of two counts as one, the most frequent first. */
    public static Map<String, Long> sorted(Map<String, Long> one, Map<String, Long> other) {
        Map<String, Long> all = new java.util.HashMap<>(one);
        other.forEach((reason, n) -> all.merge(reason, n, Long::sum));
        Map<String, Long> sorted = new java.util.LinkedHashMap<>();
        all.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return java.util.Collections.unmodifiableMap(sorted);
    }
}

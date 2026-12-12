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
 * @param errors                        why the first few rejected games were rejected, with their line in the file
 * @param deleted                       records of a ChessBase database that are marked as deleted there, and left out
 * @param texts                         records of a ChessBase database that are texts, not games, and left out
 * @param reasons                       how many games were rejected for which reason, the most frequent first;
 *                                      a reason is the message without what differs from game to game
 */
public record ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors,
        long deleted, long texts, Map<String, Long> reasons) {
    public ImportResult(long imported, long rejected, long gamesWithTruncatedVariations, List<String> errors) {
        this(imported, rejected, gamesWithTruncatedVariations, errors, 0, 0, Map.of());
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

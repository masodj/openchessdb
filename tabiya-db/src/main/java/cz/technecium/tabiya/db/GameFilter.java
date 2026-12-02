package cz.technecium.tabiya.db;

import cz.technecium.tabiya.db.chess.Board;
import cz.technecium.tabiya.db.store.GameHeader;

/**
 * Search criteria for {@link ChessDatabase#find}. Immutable; every method returns a new filter
 * with one more condition, and all conditions must hold:
 *
 * <pre>
 * GameFilter.all().player("kasparov").years(1990, 2005).result(Result.WHITE_WINS)
 * </pre>
 */
public final class GameFilter {
    final String player, white, black, event, fen;
    final int yearFrom, yearTo, ecoFrom, ecoTo;
    final Result result;

    private GameFilter(String player, String white, String black, String event, String fen,
            int yearFrom, int yearTo, int ecoFrom, int ecoTo, Result result) {
        this.player = player;
        this.white = white;
        this.black = black;
        this.event = event;
        this.fen = fen;
        this.yearFrom = yearFrom;
        this.yearTo = yearTo;
        this.ecoFrom = ecoFrom;
        this.ecoTo = ecoTo;
        this.result = result;
    }

    /** Matches every game. */
    public static GameFilter all() {
        return new GameFilter(null, null, null, null, null, 0, Integer.MAX_VALUE, -1, -1, null);
    }

    /**
     * Either player's name contains every word of the text. Words are separated by commas or spaces
     * and may come in any order; case and diacritics are ignored. So {@code "Novak,Jan"} and
     * {@code "jan novák"} both find {@code "Novák, Jan"}. The other name conditions work the same way.
     */
    public GameFilter player(String text) {
        return new GameFilter(blankToNull(text), white, black, event, fen, yearFrom, yearTo, ecoFrom, ecoTo, result);
    }

    /** White's name matches the text, see {@link #player}. */
    public GameFilter white(String text) {
        return new GameFilter(player, blankToNull(text), black, event, fen, yearFrom, yearTo, ecoFrom, ecoTo, result);
    }

    /** Black's name matches the text, see {@link #player}. */
    public GameFilter black(String text) {
        return new GameFilter(player, white, blankToNull(text), event, fen, yearFrom, yearTo, ecoFrom, ecoTo, result);
    }

    /** The event name matches the text, see {@link #player}. */
    public GameFilter event(String text) {
        return new GameFilter(player, white, black, blankToNull(text), fen, yearFrom, yearTo, ecoFrom, ecoTo, result);
    }

    public GameFilter year(int year) {
        return years(year, year);
    }

    /** Played in a year within the range, both ends included. Games with an unknown year never match. */
    public GameFilter years(int from, int to) {
        return new GameFilter(player, white, black, event, fen, Math.max(from, 1), to, ecoFrom, ecoTo, result);
    }

    public GameFilter result(Result r) {
        return new GameFilter(player, white, black, event, fen, yearFrom, yearTo, ecoFrom, ecoTo, r);
    }

    public GameFilter eco(String code) {
        return eco(code, code);
    }

    /**
     * ECO code within the range, both ends included, e.g. {@code eco("B30", "B39")}.
     *
     * @throws IllegalArgumentException if a code is not a letter A-E followed by two digits
     */
    public GameFilter eco(String from, String to) {
        return new GameFilter(player, white, black, event, fen, yearFrom, yearTo, parseEco(from), parseEco(to), result);
    }

    /**
     * The main line reaches exactly this position: same pieces, side to move, castling rights and
     * en passant possibility. The move counters of the FEN are ignored.
     *
     * @throws IllegalArgumentException if the FEN is not a valid position
     */
    public GameFilter position(String fen) {
        if (fen != null) {
            Board.fromFen(fen);
        }
        return new GameFilter(player, white, black, event, fen, yearFrom, yearTo, ecoFrom, ecoTo, result);
    }

    boolean matchesEverything() {
        return player == null && white == null && black == null && event == null && fen == null
                && yearFrom == 0 && yearTo == Integer.MAX_VALUE && ecoFrom < 0 && result == null;
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private static int parseEco(String code) {
        int eco = GameHeader.parseEco(code);
        if (eco == GameHeader.ECO_UNKNOWN) {
            throw new IllegalArgumentException("Bad ECO code: " + code);
        }
        return eco;
    }
}

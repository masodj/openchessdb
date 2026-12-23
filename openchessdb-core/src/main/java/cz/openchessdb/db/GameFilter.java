package cz.openchessdb.db;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.store.GameHeader;

/**
 * Search criteria for {@link ChessDatabase#find}. Immutable; every method returns a new filter
 * with one more condition, and all conditions must hold:
 *
 * <pre>
 * GameFilter.all().player("kasparov").years(1990, 2005).result(Result.WHITE_WINS)
 * </pre>
 */
public final class GameFilter implements Cloneable {
    /** Which ratings of a game {@link #elo} looks at. */
    public enum EloOf {
        /** Both players are within the range. */
        BOTH,
        /** At least one player is within the range. */
        ONE,
        /** The average of the two ratings is within the range; if only one is known, that one. */
        AVERAGE
    }

    String player, white, black, event, site, fen;
    boolean ignoreColours;
    boolean withDeleted;
    /** Packed like the header's date; 0 and {@code Integer.MAX_VALUE} mean no limit. */
    int dateFrom, dateTo = Integer.MAX_VALUE;
    int ecoFrom = -1, ecoTo = -1;
    int eloFrom, eloTo = Integer.MAX_VALUE;
    EloOf eloOf = EloOf.BOTH;
    /** {@code round << 16 | subround}; 0 and {@code Long.MAX_VALUE} mean no limit. */
    long roundFrom, roundTo = Long.MAX_VALUE;
    int pliesFrom, pliesTo = Integer.MAX_VALUE;
    /** Bit per {@link Result#ordinal()}; 0 means any result. */
    int results;
    /** Header flags a game must have. */
    int flags;
    /** The games it has to be one of, or null. */
    java.util.BitSet among;
    /** A second set of conditions that must hold as well, or null. */
    GameFilter and;

    private GameFilter() {}

    /** Matches every game. */
    public static GameFilter all() {
        return new GameFilter();
    }

    private GameFilter copy() {
        try {
            return (GameFilter) clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    /**
     * Either player's name has the words of the text. Words are separated by commas or spaces; case
     * and diacritics are ignored. A single word is looked for anywhere in the name; of several words
     * each begins a word of the name, in any order. So {@code "Novak,J"} and {@code "jan novák"} both
     * find {@code "Novák, Jan"}, and neither finds {@code "Novák, Petr"}. The other name conditions
     * work the same way.
     */
    public GameFilter player(String text) {
        GameFilter f = copy();
        f.player = blankToNull(text);
        return f;
    }

    /** White's name matches the text, see {@link #player}. */
    public GameFilter white(String text) {
        GameFilter f = copy();
        f.white = blankToNull(text);
        return f;
    }

    /** Black's name matches the text, see {@link #player}. */
    public GameFilter black(String text) {
        GameFilter f = copy();
        f.black = blankToNull(text);
        return f;
    }

    /**
     * Deleted games that meet the conditions are found too, for a list that shows them as deleted
     * (see {@link ChessDatabase#isDeleted}). A search by position does not find them: the index of
     * positions leaves deleted games out.
     */
    public GameFilter withDeleted() {
        GameFilter f = copy();
        f.withDeleted = true;
        return f;
    }

    /**
     * The conditions of {@link #white} and {@link #black} may also hold the other way round: with
     * both given, the two players met with either colours; with one, that player had either colour.
     */
    public GameFilter ignoreColours() {
        GameFilter f = copy();
        f.ignoreColours = true;
        return f;
    }

    /** The event name matches the text, see {@link #player}. */
    public GameFilter event(String text) {
        GameFilter f = copy();
        f.event = blankToNull(text);
        return f;
    }

    /** The site matches the text, see {@link #player}. */
    public GameFilter site(String text) {
        GameFilter f = copy();
        f.site = blankToNull(text);
        return f;
    }

    public GameFilter year(int year) {
        return years(year, year);
    }

    /** Played in a year within the range, both ends included. Games with an unknown year never match. */
    public GameFilter years(int from, int to) {
        GameFilter f = copy();
        f.dateFrom = Math.max(from, 1) << 9;
        f.dateTo = to > 9999 ? Integer.MAX_VALUE : to << 9 | 0x1FF;
        return f;
    }

    /**
     * Played within a range of dates, both ends included. A date is a year, a year and a month, or
     * a full date - {@code "2024"}, {@code "2024.05"}, {@code "2024.05.17"} - and null or an empty
     * text leaves that end open. A shorter date covers its whole year or month:
     * {@code dates("2023.09", "2024")} is September 2023 to the end of 2024. Games with an unknown
     * year never match; a game that only knows its year is taken as played at the year's start.
     *
     * @throws IllegalArgumentException if a date does not have that shape
     */
    public GameFilter dates(String from, String to) {
        GameFilter f = copy();
        int low = parseDate(from), high = parseDate(to);
        f.dateFrom = Math.max(low, 1 << 9);
        if (high == 0) {
            f.dateTo = Integer.MAX_VALUE;
        } else {
            // an end without a month or a day reaches to the end of the year or the month
            f.dateTo = (high & 0x1E0) == 0 ? high | 0x1FF : (high & 0x1F) == 0 ? high | 0x1F : high;
        }
        return f;
    }

    /** One result. */
    public GameFilter result(Result r) {
        return r == null ? results() : results(r);
    }

    /** Any of the results; none given lifts the condition. */
    public GameFilter results(Result... any) {
        GameFilter f = copy();
        f.results = 0;
        for (Result r : any) {
            f.results |= 1 << r.ordinal();
        }
        return f;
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
        GameFilter f = copy();
        f.ecoFrom = parseEco(from);
        f.ecoTo = parseEco(to);
        return f;
    }

    /**
     * Ratings within the range, both ends included; {@code Integer.MAX_VALUE} as the upper end
     * means no limit. A player without a rating is outside every range.
     */
    public GameFilter elo(int from, int to, EloOf of) {
        GameFilter f = copy();
        f.eloFrom = Math.max(from, 1);
        f.eloTo = to;
        f.eloOf = of;
        return f;
    }

    /**
     * Round within the range, both ends included. A round is {@code "3"} or {@code "3.2"}; null or
     * an empty text leaves that end open. A round without the part after the dot covers all its
     * sub-rounds, so {@code rounds("3", "3")} finds 3, 3.1, 3.2 and so on. Games with an unknown
     * round never match.
     *
     * @throws IllegalArgumentException if a round does not start with a number
     */
    public GameFilter rounds(String from, String to) {
        GameFilter f = copy();
        f.roundFrom = Math.max(parseRound(from), 1L << 16);
        long high = parseRound(to);
        f.roundTo = high == 0 ? Long.MAX_VALUE : (high & 0xFFFF) == 0 ? high | 0xFFFF : high;
        return f;
    }

    /** Number of moves (full moves, a last move by White alone counts) within the range, both ends included. */
    public GameFilter moves(int from, int to) {
        GameFilter f = copy();
        f.pliesFrom = Math.max(from, 0) * 2 - 1;
        f.pliesTo = to >= Integer.MAX_VALUE / 2 ? Integer.MAX_VALUE : to * 2;
        return f;
    }

    /** Only games with at least one comment. */
    public GameFilter commented() {
        GameFilter f = copy();
        f.flags |= GameHeader.FLAG_HAS_COMMENTS;
        return f;
    }

    /** Only games of Chess960 (Fischer random chess). */
    public GameFilter chess960() {
        GameFilter f = copy();
        f.flags |= GameHeader.FLAG_CHESS960;
        return f;
    }

    /** Only games with at least one variation. */
    public GameFilter withVariations() {
        GameFilter f = copy();
        f.flags |= GameHeader.FLAG_HAS_VARIATIONS;
        return f;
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
        GameFilter f = copy();
        f.fen = fen;
        return f;
    }

    /** One of the games with these ids - found before, by {@link ChessDatabase#findPattern} for one. */
    public GameFilter among(int[] ids) {
        GameFilter f = copy();
        f.among = new java.util.BitSet();
        for (int id : ids) {
            if (id >= 0) {
                f.among.set(id);
            }
        }
        return f;
    }

    /**
     * Both this filter and the other must hold. This is how two conditions of the same kind are
     * combined, which chaining would overwrite: {@code all().white("carlsen").and(all().player("magnus"))}.
     */
    public GameFilter and(GameFilter other) {
        GameFilter f = copy();
        f.and = and == null ? other : and.and(other);
        return f;
    }

    GameFilter withoutAnd() {
        GameFilter f = copy();
        f.and = null;
        return f;
    }

    boolean hasDates() {
        return dateFrom != 0 || dateTo != Integer.MAX_VALUE;
    }

    boolean hasElo() {
        return eloFrom != 0 || eloTo != Integer.MAX_VALUE;
    }

    boolean hasRounds() {
        return roundFrom != 0 || roundTo != Long.MAX_VALUE;
    }

    boolean hasMoves() {
        return pliesFrom > 0 || pliesTo != Integer.MAX_VALUE;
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

    private static int parseDate(String text) {
        if (blankToNull(text) == null) {
            return 0;
        }
        int date = GameHeader.parseDate(text.trim());
        // a year is needed, and a day only makes sense after a month
        if (date >>> 9 == 0 || ((date & 0x1E0) == 0 && (date & 0x1F) != 0)) {
            throw new IllegalArgumentException("Bad date: " + text);
        }
        return date;
    }

    private static long parseRound(String text) {
        if (blankToNull(text) == null) {
            return 0;
        }
        long round = GameHeader.parseRound(text.trim()) & 0xFFFFFFFFL;
        if (round == 0) {
            throw new IllegalArgumentException("Bad round: " + text);
        }
        return round;
    }
}

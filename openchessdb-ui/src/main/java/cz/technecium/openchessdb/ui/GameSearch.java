package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.GameFilter;
import cz.technecium.openchessdb.db.GamePattern;
import cz.technecium.openchessdb.db.Result;
import java.util.ArrayList;
import java.util.List;

/**
 * What the "Search games" dialog asks for, as the user typed it; an empty text means no condition.
 *
 * @param eloOf    index into {@link GameFilter.EloOf}
 * @param results  one bit per {@link Result#ordinal()}; 0 means any result
 * @param chess960 only games of Chess960
 * @param position FEN of a position the main line has to reach, or null
 * @param played   moves played one after the other in the main line, see {@link GamePattern}, with the letters
 *                 of the application's language or of PGN for the pieces
 * @param bothSides whether the moves played are looked for from the other side of the board as well
 * @param theme    0 for none, else one more than the place of a {@link GamePattern.Theme}
 */
record GameSearch(String white, String black, boolean ignoreColours, String event, String site,
        String dateFrom, String dateTo, String eloFrom, String eloTo, int eloOf,
        String roundFrom, String roundTo, String ecoFrom, String ecoTo, String movesFrom, String movesTo,
        int results, boolean comments, boolean variations, boolean chess960, String position, String played, int theme, boolean bothSides) {

    /** No conditions at all. */
    static final GameSearch NONE = new GameSearch("", "", false, "", "", "", "", "", "", 0,
            "", "", "", "", "", "", 0, false, false, false, null, "", 0, true);

    GameSearch withPosition(String fen) {
        return new GameSearch(white, black, ignoreColours, event, site, dateFrom, dateTo, eloFrom, eloTo, eloOf,
                roundFrom, roundTo, ecoFrom, ecoTo, movesFrom, movesTo, results, comments, variations, chess960, fen, played, theme, bothSides);
    }

    /** True if there is a condition other than the position. */
    boolean hasConditions() {
        return !withPosition(null).equals(NONE.withEloOf(eloOf).withIgnoreColours(ignoreColours).withBothSides(bothSides));
    }

    private GameSearch withEloOf(int of) {
        return new GameSearch(white, black, ignoreColours, event, site, dateFrom, dateTo, eloFrom, eloTo, of,
                roundFrom, roundTo, ecoFrom, ecoTo, movesFrom, movesTo, results, comments, variations, chess960, position, played, theme, bothSides);
    }

    private GameSearch withBothSides(boolean both) {
        return new GameSearch(white, black, ignoreColours, event, site, dateFrom, dateTo, eloFrom, eloTo, eloOf,
                roundFrom, roundTo, ecoFrom, ecoTo, movesFrom, movesTo, results, comments, variations, chess960, position, played, theme, both);
    }

    private GameSearch withIgnoreColours(boolean ignore) {
        return new GameSearch(white, black, ignore, event, site, dateFrom, dateTo, eloFrom, eloTo, eloOf,
                roundFrom, roundTo, ecoFrom, ecoTo, movesFrom, movesTo, results, comments, variations, chess960, position, played, theme, bothSides);
    }

    /** What is wrong with the input, in the user's language, or null. */
    String problem() {
        try {
            GameFilter.all().dates(dateFrom, dateTo);
        } catch (IllegalArgumentException e) {
            return t("find.problem.date");
        }
        if (number(eloFrom) < 0 || number(eloTo) < 0) {
            return t("find.problem.elo");
        }
        try {
            GameFilter.all().rounds(roundFrom, roundTo);
        } catch (IllegalArgumentException e) {
            return t("find.problem.round");
        }
        for (String eco : new String[] {ecoFrom, ecoTo}) {
            if (!eco.isBlank() && !eco.trim().matches("[A-Ea-e]\\d\\d")) {
                return t("find.problem.eco");
            }
        }
        if (number(movesFrom) < 0 || number(movesTo) < 0) {
            return t("find.problem.moves");
        }
        try {
            pattern();
        } catch (IllegalArgumentException e) {
            return t("find.problem.played", e.getMessage());
        }
        return null;
    }

    /** True if the moves of the games have to be looked through: for moves played or for a theme. */
    boolean hasPattern() {
        return !played.isBlank() || theme != 0;
    }

    /**
     * What to look for in the moves of the games, or null for nothing.
     *
     * @throws IllegalArgumentException if a move cannot be read; its message is that move
     */
    GamePattern pattern() {
        return hasPattern() ? GamePattern.of(inPgnLetters(played), theme == 0 ? null : GamePattern.Theme.values()[theme - 1], bothSides) : null;
    }

    /** Moves with the letters of PGN for the pieces, from moves that may have those of the application's language: Czech "Sxh7+" is "Bxh7+". */
    static String inPgnLetters(String moves) {
        String local = t("notation.pieces"), pgn = "KQRBN";
        if (local.equals(pgn) || local.length() != pgn.length()) {
            return moves;
        }
        StringBuilder sb = new StringBuilder(moves);
        for (int i = 0; i < sb.length(); i++) {
            int piece = local.indexOf(sb.charAt(i));
            if (piece >= 0) {
                sb.setCharAt(i, pgn.charAt(piece));
            }
        }
        return sb.toString();
    }

    /**
     * The conditions as a database filter - all but the position, which the list of games keeps
     * track of separately, and the {@link #pattern}, which takes a search of its own.
     *
     * @throws IllegalArgumentException if {@link #problem()} is not null
     */
    GameFilter filter() {
        GameFilter f = GameFilter.all().white(white).black(black).event(event).site(site);
        if (ignoreColours) {
            f = f.ignoreColours();
        }
        if (!dateFrom.isBlank() || !dateTo.isBlank()) {
            f = f.dates(dateFrom, dateTo);
        }
        if (!eloFrom.isBlank() || !eloTo.isBlank()) {
            f = f.elo(Math.max(number(eloFrom), 0), eloTo.isBlank() ? Integer.MAX_VALUE : number(eloTo),
                    GameFilter.EloOf.values()[eloOf]);
        }
        if (!roundFrom.isBlank() || !roundTo.isBlank()) {
            f = f.rounds(roundFrom, roundTo);
        }
        if (!ecoFrom.isBlank() || !ecoTo.isBlank()) {
            f = f.eco(ecoFrom.isBlank() ? "A00" : ecoFrom.trim().toUpperCase(java.util.Locale.ROOT),
                    ecoTo.isBlank() ? "E99" : ecoTo.trim().toUpperCase(java.util.Locale.ROOT));
        }
        if (!movesFrom.isBlank() || !movesTo.isBlank()) {
            f = f.moves(Math.max(number(movesFrom), 0), movesTo.isBlank() ? Integer.MAX_VALUE : number(movesTo));
        }
        if (results != 0) {
            List<Result> any = new ArrayList<>();
            for (Result r : Result.values()) {
                if ((results & 1 << r.ordinal()) != 0) {
                    any.add(r);
                }
            }
            f = f.results(any.toArray(Result[]::new));
        }
        if (comments) {
            f = f.commented();
        }
        if (variations) {
            f = f.withVariations();
        }
        if (chess960) {
            f = f.chess960();
        }
        return f;
    }

    /** The number in a field: 0 for an empty one, -1 for anything that is not a number of up to five digits. */
    private static int number(String text) {
        String s = text.trim();
        return s.isEmpty() ? 0 : s.matches("\\d{1,5}") ? Integer.parseInt(s) : -1;
    }
}

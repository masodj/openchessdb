package cz.openchessdb.analysis;

import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.GameFilter;
import cz.openchessdb.db.GameInfo;
import cz.openchessdb.db.GameList;
import cz.openchessdb.db.Result;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.db.store.GameCodec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * What the games of a database played in a position: every move with how often it was played,
 * how it did, how strong those who played it were, and who the strongest of them are. This is
 * what a database kept for comparing - a reference - says about the position on the board.
 */
public final class ReferenceMoves {
    /** How many of the strongest players of a move are named. */
    private static final int NAMED = 3;
    /** How many of the strongest players of a move their average rating is taken from. */
    public static final int AVERAGED = 20;

    /**
     * @param games   the games in which the move was played
     * @param score   the share of the points the side that played it got, 0 to 1; -1 if no game has a result
     * @param elo     the average rating of the twenty strongest who played it, each at their best; 0 if none has a rating
     * @param best    the strongest who played it, with their ratings, the strongest first
     */
    public record MoveStat(String san, int games, double score, int elo, List<String> best) {}

    /**
     * @param games    the games looked at
     * @param found    the games of the database with the position: more than {@code games} if not all were looked at
     */
    public record Answer(List<MoveStat> moves, int games, int found, long[] reached) {
        /** The same without what it remembers of the games: for keeping many of them. */
        public Answer light() {
            return reached == null ? this : new Answer(moves, games, found, null);
        }
    }

    /**
     * What is known from the position one move before: where its games reached it, and which of
     * its moves leads to the position asked for. A game that went on with that move is at the
     * position asked for one move later, and need not be played through to find that out.
     *
     * <p>A game counts where it is at a position for the first time. It can have been at the
     * position asked for before it was at the one before only by coming back to it, which takes
     * four half-moves without a capture or a pawn move at the least: such games are played through
     * after all, the others are known to be there for the first time.
     *
     * @param reached   for each game of the position before, its id, the half-moves since a capture or pawn move
     *                  there, and the half-moves it had played: {@code id << 32 | quiet << 16 | plies}, ascending -
     *                  {@link Answer#reached()} of that position
     * @param moveIndex the place of the move among the legal moves of the position before, which is how games store it
     * @param quiet     whether the move is neither a capture nor a pawn move
     */
    public record Hint(long[] reached, int moveIndex, boolean quiet) {
        /** What is kept of a game, or -1 if it was not at the position before. */
        long of(int id) {
            int at = java.util.Arrays.binarySearch(reached, (long) id << 32);
            at = at < 0 ? -at - 1 : at;
            return at < reached.length && (int) (reached[at] >>> 32) == id ? reached[at] & 0xFFFFFFFFL : -1;
        }
    }

    /** The most half-moves, and half-moves since a capture or pawn move, that are kept of a game: beyond, it is played through. */
    private static final int KEPT_AT_MOST = 0xFFFF;
    /** A position comes back after so many half-moves without a capture or pawn move at the least. */
    private static final int SHORTEST_WAY_BACK = 4;

    /** The hint a position gives for the one after a move of it, or null if the other is not one move away. */
    public static Hint hint(Board before, long[] reached, Board after) {
        if (reached == null || before.whiteToMove() == after.whiteToMove()) {
            return null;
        }
        int[] legal = new int[Board.MAX_MOVES];
        int count = before.legalMoves(legal);
        long wanted = after.hash();
        for (int i = 0; i < count; i++) {
            Board next = before.copy();
            next.make(legal[i]);
            if (next.hash() == wanted) {
                return new Hint(reached, i, next.halfmoveClock() != 0);
            }
        }
        return null;
    }

    private static final class Tally {
        String san;
        int games, halves, decided;
        final Map<String, Integer> players = new LinkedHashMap<>();
    }

    private ReferenceMoves() {}

    /**
     * @param limit the most games that are looked at: the first ones of the database with the position
     * @param stop  asked now and then; true gives the work up, and null is returned
     */
    public static Answer of(ChessDatabase db, Board position, int limit, BooleanSupplier stop) throws IOException {
        return of(db, position, limit, stop, null);
    }

    /** @param hint what is known from the position one move before, or null: see {@link Hint} */
    public static Answer of(ChessDatabase db, Board position, int limit, BooleanSupplier stop, Hint hint) throws IOException {
        GameList list = db.find(GameFilter.all().position(position.toFen()));
        long target = position.hash();
        boolean white = position.whiteToMove();
        Map<Integer, Tally> tallies = new LinkedHashMap<>();
        int[] legal = new int[Board.MAX_MOVES];
        // every game that is at the position has its legal moves, and stores its next move as a place among them
        int[] here = new int[Board.MAX_MOVES];
        int hereCount = position.legalMoves(here);
        Board board = Board.start();
        int looked = Math.min(list.size(), limit);
        long[] reached = new long[looked];
        int reachedCount = 0;
        for (int row = 0; row < looked; row++) {
            if ((row & 255) == 0 && stop.getAsBoolean()) {
                return null;
            }
            int id = list.id(row);
            try {
                ChessDatabase.StoredLine line = db.storedLine(id);
                byte[] moves = line.moves();
                int at = -1, quiet = KEPT_AT_MOST;
                long known = hint == null ? -1 : hint.of(id);
                int before = known < 0 ? -1 : (int) (known & KEPT_AT_MOST);
                int quietHere = known < 0 ? KEPT_AT_MOST : hint.quiet() ? (int) (known >>> 16) + 1 : 0;
                if (before >= 0 && before < moves.length && before < KEPT_AT_MOST - 1 && (moves[before] & 0xFF) == hint.moveIndex()
                        && quietHere < SHORTEST_WAY_BACK) {
                    at = before + 1; // it went on with the move that leads here, and cannot have been here before
                    quiet = quietHere;
                } else {
                    // played through until it is at the position
                    if (line.startFen() == null) {
                        board.setStart();
                    } else {
                        board.copyFrom(Board.fromStoredFen(line.startFen(), db.info(id).chess960()));
                    }
                    for (int ply = 0; ply <= moves.length; ply++) {
                        if (board.hash() == target) {
                            at = ply;
                            // of a game from a position of its own the count is not known for sure: played through the next time too
                            quiet = line.startFen() != null || ply >= KEPT_AT_MOST ? KEPT_AT_MOST : Math.min(KEPT_AT_MOST, board.halfmoveClock());
                            break;
                        }
                        if (ply == moves.length) {
                            break;
                        }
                        int index = moves[ply] & 0xFF;
                        int count = board.legalMoves(legal);
                        if (index == GameCodec.NULL_MOVE ? !board.canPass() : index >= count) {
                            break; // not moves of this position: a game that cannot be followed
                        }
                        board.make(index == GameCodec.NULL_MOVE ? cz.openchessdb.db.chess.Move.NULL : legal[index]);
                    }
                }
                if (at < 0) {
                    continue;
                }
                reached[reachedCount++] = (long) id << 32 | (long) quiet << 16 | Math.min(at, KEPT_AT_MOST);
                if (at < moves.length) {
                    int index = moves[at] & 0xFF;
                    if (index != GameCodec.NULL_MOVE && index < hereCount) {
                        Tally tally = tallies.computeIfAbsent(here[index], move -> new Tally());
                        if (tally.san == null) {
                            tally.san = San.format(position, here[index], here, hereCount);
                        }
                        count(tally, db.info(id), white);
                    }
                }
            } catch (RuntimeException e) {
                // a game that cannot be read is no game of the position
            }
        }
        reached = java.util.Arrays.copyOf(reached, reachedCount);
        java.util.Arrays.sort(reached);
        List<MoveStat> moves = new ArrayList<>();
        for (Tally t : tallies.values()) {
            List<String> best = t.players.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .limit(NAMED).map(e -> e.getKey() + " (" + e.getValue() + ")").toList();
            double average = t.players.values().stream().sorted(Comparator.reverseOrder()).limit(AVERAGED)
                    .mapToInt(Integer::intValue).average().orElse(0);
            moves.add(new MoveStat(t.san, t.games, t.decided == 0 ? -1 : t.halves / (2.0 * t.decided), (int) Math.round(average), best));
        }
        moves.sort(Comparator.comparingInt((MoveStat m) -> -m.games()).thenComparing(MoveStat::san));
        return new Answer(moves, looked, list.size(), reached);
    }

    private static void count(Tally tally, GameInfo info, boolean white) {
        tally.games++;
        if (info.result() != Result.UNKNOWN) {
            tally.decided++;
            tally.halves += info.result() == Result.DRAW ? 1 : (info.result() == Result.WHITE_WINS) == white ? 2 : 0;
        }
        int elo = white ? info.whiteElo() : info.blackElo();
        String name = white ? info.white() : info.black();
        if (elo > 0 && name != null && !name.isBlank() && !name.equals("?")) {
            // the strongest of the move: every player at their best, and not many more of them kept than count in the end
            tally.players.merge(name, elo, Math::max);
            if (tally.players.size() > AVERAGED * 8) {
                int weakest = tally.players.values().stream().sorted().skip(tally.players.size() - AVERAGED).findFirst().orElse(0);
                tally.players.values().removeIf(rating -> rating < weakest);
            }
        }
    }
}

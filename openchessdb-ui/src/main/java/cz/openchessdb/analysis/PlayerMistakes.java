package cz.openchessdb.analysis;

import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.GameInfo;
import cz.openchessdb.db.Result;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where a player goes wrong: an engine looks at every move of some of the player's games, and the
 * bad moves are counted by the part of the game, by how the player stood, and by what they lost.
 * The same bad move in the same position of several games is a habit worth knowing about.
 */
public final class PlayerMistakes {
    /** The opening lasts so many half-moves. */
    static final int OPENING_PLIES = 24;
    /** With so many pieces or fewer on the board, kings and pawns apart, the endgame has begun. */
    static final int ENDGAME_PIECES = 6;

    /** The player's moves of one kind: how many, how precise, and the bad ones among them. */
    public record Moves(int moves, double accuracy, int inaccuracies, int mistakes, int blunders) {}

    /**
     * A bad move the player made in the same position of several games.
     *
     * @param sans  the moves of the first of these games up to the bad one, which is the last
     * @param white whether the player had White
     * @param grade 0 for an inaccuracy, 1 for a mistake, 2 for a blunder: the worst the engine called it
     * @param loss  how much of the chances to win it gave away, on average
     * @param best  the move the engine prefers, as it is written
     */
    public record Repeated(List<String> sans, boolean white, int grade, double loss, String best, int[] ids) {}

    /**
     * An opening the player leaves in a worse state than it was.
     *
     * @param loss how much of the chances to win the player's first fifteen moves gave away, on average
     */
    public record Weak(String eco, String name, double loss, int[] ids) {}

    /**
     * @param games      how many games were looked at
     * @param all        all the player's moves in them
     * @param phases     the moves of the opening, the middlegame and the endgame
     * @param standings  the moves made in a won position, a better, a level, a worse and a lost one
     * @param kinds      the mistakes and blunders by what they did wrong
     * @param won        the games in which the player had a won position
     * @param thrown     those of them the player did not win
     * @param lost       the games in which the player had a lost position
     * @param saved      those of them the player did not lose
     * @param complete   false if the analysis was stopped before all games were looked at
     */
    public record Mistakes(int games, Moves all, Moves[] phases, Moves[] standings, Map<Annotator.Kind, Integer> kinds, int won,
            int[] thrown, int lost, int[] saved, List<Repeated> repeated, List<Weak> weak, boolean complete) {}

    /** Hears how far the analysis got. */
    public interface Progress {
        void done(int positions, int of, int game, int games);
    }

    private PlayerMistakes() {}

    private static final class Count {
        int moves, inaccuracies, mistakes, blunders;
        double accuracy;

        void add(Annotator.Mark mark) {
            moves++;
            accuracy += mark.accuracy();
            if (mark.grade() == 0) {
                inaccuracies++;
            } else if (mark.grade() == 1) {
                mistakes++;
            } else if (mark.grade() == 2) {
                blunders++;
            }
        }

        Moves moves() {
            return new Moves(moves, moves == 0 ? 0 : accuracy / moves, inaccuracies, mistakes, blunders);
        }
    }

    private static final class Habit {
        List<String> sans;
        boolean white;
        int grade;
        double loss;
        int times;
        String best;
        final Set<Integer> ids = new TreeSet<>();
    }

    private static final class Opening {
        String eco, name;
        double loss;
        final List<Integer> ids = new ArrayList<>();
    }

    private static int[] array(java.util.Collection<Integer> ids) {
        return ids.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * Has the engine look at the games and counts the player's bad moves. A position that comes up
     * in several games - the openings do - is looked at once.
     *
     * @param names the spellings of the player's name
     * @param ids   the games to look at, the most important first: when the thread is interrupted,
     *              what was looked at by then is the result
     * @throws IOException if a game cannot be read or the engine fails
     */
    public static Mistakes of(ChessDatabase db, Set<String> names, int[] ids, Annotator.Evaluator evaluator, Progress progress)
            throws IOException {
        Map<Long, List<EngineLine>> seen = new HashMap<>();
        Annotator.Evaluator once = (position, lines) -> {
            List<EngineLine> known = seen.get(position.hash());
            if (known == null) {
                known = evaluator.evaluate(position, lines);
                seen.put(position.hash(), known);
            }
            return known;
        };
        List<GameInfo> infos = new ArrayList<>();
        int positions = 0;
        for (int id : ids) {
            GameInfo info = db.info(id);
            if (!info.chess960() && info.plyCount() > 0) {
                infos.add(info);
                positions += info.plyCount() + 1;
            }
        }
        Count all = new Count();
        Count[] phases = {new Count(), new Count(), new Count()};
        Count[] standings = {new Count(), new Count(), new Count(), new Count(), new Count()};
        Map<Annotator.Kind, Integer> kinds = new EnumMap<>(Annotator.Kind.class);
        Map<String, Habit> habits = new LinkedHashMap<>();
        Map<String, Opening> openings = new LinkedHashMap<>();
        List<Integer> thrown = new ArrayList<>(), saved = new ArrayList<>();
        int games = 0, won = 0, lost = 0, before = 0;
        boolean complete = true;
        int[] legal = new int[Board.MAX_MOVES];
        for (GameInfo info : infos) {
            boolean white = names.contains(info.white());
            GameTree tree = GameTree.of(db.game(info.id()));
            Annotator.Line line = Annotator.mainLine(tree);
            List<Annotator.Mark> marks;
            int done = before, game = games + 1, total = positions;
            try {
                marks = Annotator.marks(line, Annotator.evaluate(line, once,
                        progress == null ? null : (n, of) -> progress.done(done + n, total, game, infos.size())));
            } catch (InterruptedException e) {
                // not passed on: what was found so far is still made into a report, and that reads the database -
                // a thread marked as interrupted would have the file of the database closed under it
                complete = false;
                break;
            }
            before += line.boards().size();
            games++;
            List<String> sans = new ArrayList<>();
            for (MoveNode n = tree.root().next(); n != null; n = n.next()) {
                sans.add(n.san());
            }
            boolean hadWon = false, hadLost = false;
            double early = 0;
            for (Annotator.Mark mark : marks) {
                if (mark.white() != white) {
                    continue;
                }
                Board board = line.boards().get(mark.ply());
                all.add(mark);
                phases[mark.ply() < OPENING_PLIES ? 0 : pieces(board) <= ENDGAME_PIECES ? 2 : 1].add(mark);
                standings[2 - mark.standingBefore()].add(mark);
                hadWon |= mark.standingBefore() == 2;
                hadLost |= mark.standingBefore() == -2;
                if (mark.ply() < 30) {
                    early += mark.loss();
                }
                if (mark.grade() >= 1) {
                    kinds.merge(mark.kind(), 1, Integer::sum);
                }
                if (mark.grade() >= 0) {
                    Habit habit = habits.computeIfAbsent(board.hash() + ":" + mark.move(), k -> new Habit());
                    if (habit.sans == null) {
                        habit.sans = List.copyOf(sans.subList(0, mark.ply() + 1));
                        habit.white = white;
                        habit.best = San.format(board, mark.best(), legal, board.legalMoves(legal));
                    }
                    habit.grade = Math.max(habit.grade, mark.grade());
                    habit.loss += mark.loss();
                    habit.times++;
                    habit.ids.add(info.id());
                }
            }
            int outcome = info.result() == Result.DRAW ? 0 : info.result() == Result.UNKNOWN ? 2
                    : (info.result() == Result.WHITE_WINS) == white ? 1 : -1;
            if (hadWon && outcome != 2) {
                won++;
                if (outcome < 1) {
                    thrown.add(info.id());
                }
            }
            if (hadLost && outcome != 2) {
                lost++;
                if (outcome > -1) {
                    saved.add(info.id());
                }
            }
            OpeningNames.Opening named = OpeningNames.of(line.boards());
            String eco = named != null ? named.eco() : info.eco(), name = named != null ? named.name() : null;
            if (eco != null || name != null) {
                Opening opening = openings.computeIfAbsent(name != null ? name : eco, k -> new Opening());
                opening.eco = eco;
                opening.name = name;
                opening.loss += early;
                opening.ids.add(info.id());
            }
        }
        List<Repeated> repeated = new ArrayList<>();
        for (Habit habit : habits.values()) {
            if (habit.ids.size() >= 2) {
                repeated.add(new Repeated(habit.sans, habit.white, habit.grade, habit.loss / habit.times, habit.best, array(habit.ids)));
            }
        }
        repeated.sort(Comparator.comparingInt((Repeated r) -> -r.ids().length).thenComparingDouble(r -> -r.loss()));
        List<Weak> weak = new ArrayList<>();
        for (Opening opening : openings.values()) {
            double loss = opening.loss / opening.ids.size();
            if (opening.ids.size() >= 2 && loss >= 5) {
                weak.add(new Weak(opening.eco, opening.name, loss, array(opening.ids)));
            }
        }
        weak.sort(Comparator.comparingDouble((Weak w) -> -w.loss()));
        return new Mistakes(games, all.moves(), new Moves[] {phases[0].moves(), phases[1].moves(), phases[2].moves()},
                new Moves[] {standings[0].moves(), standings[1].moves(), standings[2].moves(), standings[3].moves(), standings[4].moves()},
                kinds, won, array(thrown), lost, array(saved), repeated.subList(0, Math.min(repeated.size(), 10)),
                weak.subList(0, Math.min(weak.size(), 5)), complete);
    }

    /** The pieces on the board, kings and pawns apart. */
    private static int pieces(Board b) {
        int n = 0;
        for (int s = 0; s < 64; s++) {
            int kind = b.pieceAt(s) & 7;
            if (kind != 0 && kind != Board.PAWN && kind != Board.KING) {
                n++;
            }
        }
        return n;
    }
}

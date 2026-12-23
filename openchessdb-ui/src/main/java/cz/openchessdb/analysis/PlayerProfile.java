package cz.openchessdb.analysis;

import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.Game;
import cz.openchessdb.db.GameFilter;
import cz.openchessdb.db.GameInfo;
import cz.openchessdb.db.GameList;
import cz.openchessdb.db.GameMove;
import cz.openchessdb.db.Result;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.model.GameTree;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the games of a database say about one player: how the games ended - by colour, year and
 * strength of the opponent -, whom the player met most often, and which openings the player goes
 * for. Numbers only; {@link ProfileReport} puts them into words.
 */
public final class PlayerProfile {
    /** Which of the player's games count. */
    public enum Side { BOTH, WHITE, BLACK }

    /** The openings are told apart by so many half-moves at most. */
    static final int OPENING_PLIES = 16;
    /** So many lines are shown for a colour at most. */
    static final int LINES_AT_MOST = 12;
    /** A loss in so many moves or fewer is a short one. */
    public static final int SHORT_GAME = 25;

    /** Games won, drawn and lost by the player. */
    public record Score(int wins, int draws, int losses) {
        public int games() {
            return wins + draws + losses;
        }

        /** The share of the points the player made, 0 to 100; 0 without games. */
        public double percent() {
            return games() == 0 ? 0 : 100.0 * (wins + draws / 2.0) / games();
        }
    }

    /**
     * An opening the player goes for.
     *
     * @param sans        its moves
     * @param eco         its code, or null
     * @param name        its name, or null
     * @param opponentElo the average rating of the opponents in these games, or 0 if none is known
     * @param ids         the games
     */
    public record Line(List<String> sans, String eco, String name, Score score, int opponentElo, int[] ids) {}

    public record Year(int year, Score score) {}

    /**
     * The games against opponents of one strength.
     *
     * @param band 0 for opponents rated 200 or more above the player, 1 for 50 to 199 above, 2 for
     *             about the same, 3 for 50 to 199 below, 4 for 200 or more below
     */
    public record Band(int band, Score score, int[] ids) {}

    public record Opponent(String name, Score score, int[] ids) {}

    /**
     * @param wins        the average number of moves of the games won; 0 if there are none
     * @param shortLosses the games lost in {@link #SHORT_GAME} moves or fewer
     */
    public record Length(int wins, int draws, int losses, int[] shortLosses) {}

    /**
     * @param names       the spellings of the player's name
     * @param ids         the games, in the order of the database
     * @param unfinished  how many of them have no result, and count for nothing else
     * @param firstYear   the year of the oldest game, or 0 if no game has a date
     * @param lowestElo   the player's lowest rating in these games, or 0 if none is known
     * @param performance the rating the results against rated opponents are worth, roughly; 0 if there are none
     * @param rated       the games that count for it
     */
    public record Profile(List<String> names, Side side, int[] ids, int unfinished, int firstYear, int lastYear, int lowestElo,
            int highestElo, Score white, int[] whiteIds, Score black, int[] blackIds, int performance, int rated, List<Year> years,
            List<Band> bands, Length length, List<Opponent> opponents, List<Line> whiteLines, List<Line> blackLines) {
        public Score total() {
            return new Score(white.wins + black.wins, white.draws + black.draws, white.losses + black.losses);
        }
    }

    private PlayerProfile() {}

    /** Counts results. */
    private static final class Tally {
        int wins, draws, losses;
        final List<Integer> ids = new ArrayList<>();

        void add(int id, int outcome) {
            ids.add(id);
            if (outcome > 0) {
                wins++;
            } else if (outcome < 0) {
                losses++;
            } else {
                draws++;
            }
        }

        Score score() {
            return new Score(wins, draws, losses);
        }

        int[] ids() {
            return ids.stream().mapToInt(Integer::intValue).toArray();
        }
    }

    /** A position of the opening tree: the games that went through it. */
    private static final class Node {
        final Map<String, Node> next = new LinkedHashMap<>();
        final Tally tally = new Tally();
        final List<String> sans;
        long elo;
        int rated, example = -1;

        Node(List<String> sans) {
            this.sans = sans;
        }
    }

    /**
     * The games of the player in the database: those in which a player has exactly one of the
     * names, with the colour asked for.
     *
     * @param within if not null, only games among these count
     * @return the ids, ascending
     */
    public static int[] games(ChessDatabase db, Set<String> names, Side side, int[] within) throws IOException {
        TreeSet<Integer> found = new TreeSet<>();
        for (String name : names) {
            GameList list = db.find(GameFilter.all().player(name));
            for (int row = 0; row < list.size(); row++) {
                GameInfo info = list.get(row);
                boolean white = names.contains(info.white()), black = names.contains(info.black());
                if (side == Side.WHITE ? white : side == Side.BLACK ? black && !white : white || black) {
                    found.add(info.id());
                }
            }
        }
        if (within != null) {
            TreeSet<Integer> allowed = new TreeSet<>();
            for (int id : within) {
                allowed.add(id);
            }
            found.retainAll(allowed);
        }
        return found.stream().mapToInt(Integer::intValue).toArray();
    }

    /**
     * The newest of the games an engine can look at - those with moves, of chess as it is usually
     * played - by their dates: so many at most, the newest first. A game without a date counts as
     * the oldest, and what is unknown of a date as its earliest.
     */
    public static int[] latest(ChessDatabase db, int[] ids, int atMost) throws IOException {
        List<GameInfo> infos = new ArrayList<>();
        for (int id : ids) {
            GameInfo info = db.info(id);
            if (!info.chess960() && info.plyCount() > 0) {
                infos.add(info);
            }
        }
        infos.sort(Comparator.comparing((GameInfo i) -> i.date() == null ? "" : i.date().replace('?', '0'))
                .thenComparingInt(GameInfo::id).reversed());
        return infos.stream().limit(atMost).mapToInt(GameInfo::id).toArray();
    }

    /**
     * The profile of the player with these names.
     *
     * @throws InterruptedException if the thread was interrupted while the games were read
     */
    public static Profile of(ChessDatabase db, Set<String> names, Side side, int[] within) throws IOException, InterruptedException {
        int[] ids = games(db, names, side, within);
        Tally[] colours = {new Tally(), new Tally()};
        Tally[] bands = {new Tally(), new Tally(), new Tally(), new Tally(), new Tally()};
        Map<Integer, Tally> years = new TreeMap<>();
        Map<String, Tally> opponents = new HashMap<>();
        Node[] roots = {new Node(List.of()), new Node(List.of())};
        long[] moves = new long[3];
        int[] games = new int[3];
        List<Integer> shortLosses = new ArrayList<>();
        int unfinished = 0, firstYear = 0, lastYear = 0, lowest = 0, highest = 0, rated = 0;
        long ratedElo = 0;
        double ratedPoints = 0;
        String start = Board.start().toFen();
        for (int id : ids) {
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            GameInfo info = db.info(id);
            boolean white = names.contains(info.white());
            int mine = white ? info.whiteElo() : info.blackElo(), theirs = white ? info.blackElo() : info.whiteElo();
            if (info.year() > 0) {
                firstYear = firstYear == 0 ? info.year() : Math.min(firstYear, info.year());
                lastYear = Math.max(lastYear, info.year());
            }
            if (mine > 0) {
                lowest = lowest == 0 ? mine : Math.min(lowest, mine);
                highest = Math.max(highest, mine);
            }
            if (info.result() == Result.UNKNOWN) {
                unfinished++;
                continue;
            }
            int outcome = info.result() == Result.DRAW ? 0 : (info.result() == Result.WHITE_WINS) == white ? 1 : -1;
            colours[white ? 0 : 1].add(id, outcome);
            if (info.year() > 0) {
                years.computeIfAbsent(info.year(), y -> new Tally()).add(id, outcome);
            }
            opponents.computeIfAbsent(white ? info.black() : info.white(), n -> new Tally()).add(id, outcome);
            if (theirs > 0) {
                rated++;
                ratedElo += theirs;
                ratedPoints += (outcome + 1) / 2.0;
                if (mine > 0) {
                    int ahead = theirs - mine;
                    bands[ahead >= 200 ? 0 : ahead >= 50 ? 1 : ahead > -50 ? 2 : ahead > -200 ? 3 : 4].add(id, outcome);
                }
            }
            if (info.moveCount() > 0) {
                moves[outcome + 1] += info.moveCount();
                games[outcome + 1]++;
                if (outcome < 0 && info.moveCount() <= SHORT_GAME) {
                    shortLosses.add(id);
                }
            }
            if (info.chess960() || info.plyCount() == 0) {
                continue; // no opening to speak of
            }
            Game game = db.game(id);
            if (!start.equals(game.startFen())) {
                continue;
            }
            Node node = roots[white ? 0 : 1];
            node.tally.add(id, outcome);
            List<GameMove> played = game.moves();
            for (int ply = 0; ply < played.size() && ply < OPENING_PLIES; ply++) {
                String san = played.get(ply).san();
                Node from = node;
                node = from.next.computeIfAbsent(san, s -> {
                    List<String> sans = new ArrayList<>(from.sans);
                    sans.add(s);
                    return new Node(sans);
                });
                node.tally.add(id, outcome);
                if (node.example < 0) {
                    node.example = id;
                }
                if (theirs > 0) {
                    node.elo += theirs;
                    node.rated++;
                }
            }
        }
        List<Year> byYear = new ArrayList<>();
        years.forEach((year, tally) -> byYear.add(new Year(year, tally.score())));
        List<Band> byBand = new ArrayList<>();
        for (int band = 0; band < bands.length; band++) {
            if (!bands[band].ids.isEmpty()) {
                byBand.add(new Band(band, bands[band].score(), bands[band].ids()));
            }
        }
        List<Opponent> met = new ArrayList<>();
        opponents.forEach((name, tally) -> {
            if (tally.ids.size() >= 2) {
                met.add(new Opponent(name, tally.score(), tally.ids()));
            }
        });
        met.sort(Comparator.comparingInt((Opponent o) -> -o.score().games()).thenComparing(Opponent::name));
        // a win against the average opponent is worth 400 points more than that opponent's rating, a loss 400 fewer
        int performance = rated == 0 ? 0 : (int) Math.round(ratedElo / (double) rated + 800 * ratedPoints / rated - 400);
        Length length = new Length(average(moves[2], games[2]), average(moves[1], games[1]), average(moves[0], games[0]),
                shortLosses.stream().mapToInt(Integer::intValue).toArray());
        return new Profile(List.copyOf(new TreeSet<>(names)), side, ids, unfinished, firstYear, lastYear, lowest, highest,
                colours[0].score(), colours[0].ids(), colours[1].score(), colours[1].ids(), performance, rated, byYear, byBand, length,
                met.subList(0, Math.min(met.size(), 8)), lines(db, roots[0], true), lines(db, roots[1], false));
    }

    private static int average(long sum, int count) {
        return count == 0 ? 0 : (int) Math.round(sum / (double) count);
    }

    /**
     * The openings worth a line of their own: the positions deepest in the tree that still have a
     * fair share of the games - one in twenty-five, and two at least - and that the player went
     * for: a line ends with a move of the player, not with what the opponents chose to answer.
     *
     * @param white whether the player has White in these games
     */
    private static List<Line> lines(ChessDatabase db, Node root, boolean white) throws IOException {
        int enough = Math.max(2, (int) Math.ceil(root.tally.ids.size() * 0.04));
        List<Node> chosen = new ArrayList<>();
        collect(root, enough, chosen, white);
        chosen.sort(Comparator.comparingInt((Node n) -> -n.tally.ids.size()).thenComparing(n -> String.join(" ", n.sans)));
        List<Line> lines = new ArrayList<>();
        for (Node node : chosen.subList(0, Math.min(chosen.size(), LINES_AT_MOST))) {
            Game example = db.game(node.example);
            List<Board> boards = Annotator.mainLine(GameTree.of(example)).boards();
            OpeningNames.Opening opening = OpeningNames.of(boards.subList(0, Math.min(boards.size(), node.sans.size() + 1)));
            lines.add(new Line(node.sans, opening == null ? null : opening.eco(), opening == null ? null : opening.name(),
                    node.tally.score(), node.rated == 0 ? 0 : (int) Math.round(node.elo / (double) node.rated), node.tally.ids()));
        }
        return lines;
    }

    private static final int NONE = 0, CHOSEN = 1, LEFT_TO_THE_MOVE_BEFORE = 2;

    /**
     * Whether a line through the node was chosen - the node itself or one deeper - or the node,
     * played often enough, is left to the move before it, having no line of its own.
     */
    private static int collect(Node node, int enough, List<Node> chosen, boolean white) {
        if (node.tally.ids.size() < enough) {
            return NONE;
        }
        boolean deeper = false, left = false;
        for (Node next : node.next.values()) {
            int found = collect(next, enough, chosen, white);
            deeper |= found == CHOSEN;
            left |= found == LEFT_TO_THE_MOVE_BEFORE;
        }
        // White plays the first, third, ... move of a line: a line ends with a move of the player
        boolean own = node.sans.size() % 2 == (white ? 1 : 0);
        if (own) {
            // also beside a deeper line, when an answer of the opponents that is common has none: its games are not lost
            if (!node.sans.isEmpty() && (!deeper || left)) {
                chosen.add(node);
                return CHOSEN;
            }
            return deeper ? CHOSEN : NONE;
        }
        if (deeper) {
            return CHOSEN;
        }
        // what the player answers most, if that is more than a game; else the move before stands for it
        Node most = node.next.values().stream().max(Comparator.comparingInt((Node n) -> n.tally.ids.size())
                .thenComparing(n -> String.join(" ", n.sans), Comparator.reverseOrder())).orElse(null);
        if (most != null && most.tally.ids.size() >= 2) {
            chosen.add(most);
            return CHOSEN;
        }
        return LEFT_TO_THE_MOVE_BEFORE;
    }

    /** The ids as text, for a link. */
    static String join(int[] ids) {
        return String.join(",", Arrays.stream(ids).mapToObj(Integer::toString).toList());
    }
}

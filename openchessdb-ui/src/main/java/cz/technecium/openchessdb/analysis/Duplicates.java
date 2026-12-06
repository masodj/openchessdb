package cz.technecium.openchessdb.analysis;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.GameInfo;
import cz.technecium.openchessdb.db.GameList;
import cz.technecium.openchessdb.db.Result;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * Finds the games that are in a database more than once.
 *
 * <p>Two games are one game twice if they were played by the same players, with the same moves
 * and the same result, on the same day as far as the dates say. The players are compared by
 * surname and the first letter of the first name, without accents and whatever the case, so that
 * "Novák, Jan" and "Novak,J" are one player. On request a game that breaks off is a copy of the
 * game it is the beginning of, too.
 *
 * <p>Of the copies the one that says most is kept: the longest, then the one with comments or
 * variations, then the one that says how it ended, then the one with more of its data filled in,
 * then the oldest in the database. A game with comments or variations is never called a copy of
 * one without, nor a game with a result a copy of one without.
 */
public final class Duplicates {
    /** A game that breaks off is a copy of a longer one only if it has this many half-moves: the first moves of two games are often alike. */
    static final int SHORTEST_BEGINNING = 16;

    /**
     * A game and its copies.
     *
     * @param keep       the id of the game to keep
     * @param duplicates the ids of its copies, ascending
     */
    public record Group(int keep, int[] duplicates) {}

    /**
     * What was found.
     *
     * @param groups   the games that have copies, by the id of the game kept
     * @param examined how many games were looked at
     * @param complete false if the search was stopped; the groups are then those among the games looked at
     */
    public record Found(List<Group> groups, int examined, boolean complete) {
        /** The number of copies, the games kept not counted. */
        public int count() {
            return groups.stream().mapToInt(g -> g.duplicates().length).sum();
        }

        /** The ids of the copies, ascending. */
        public int[] duplicates() {
            return groups.stream().flatMapToInt(g -> Arrays.stream(g.duplicates())).sorted().toArray();
        }

        /** The ids of all games in the groups: each game kept, followed by its copies. */
        public int[] all() {
            return groups.stream().flatMapToInt(g -> java.util.stream.IntStream.concat(
                    java.util.stream.IntStream.of(g.keep()), Arrays.stream(g.duplicates()))).toArray();
        }
    }

    /** How far the search is. */
    public interface Progress {
        void examined(int games, int of);
    }

    /** @param whole the game is a copy only of a game with the very same moves: its players are not known, or it is too short for a beginning */
    private record Entry(int id, String white, String black, boolean whole, byte[] moves, String start, Result result, int[] date,
            boolean annotated, int filled) {}

    private static Entry entry(ChessDatabase db, int id, boolean beginnings) throws IOException {
        GameInfo info = db.info(id);
        ChessDatabase.StoredLine line = db.storedLine(id);
        String white = player(info.white()), black = player(info.black());
        boolean whole = !beginnings || line.moves().length < SHORTEST_BEGINNING || white.isEmpty() || black.isEmpty();
        return new Entry(id, white, black, whole, line.moves(), line.startFen() == null ? "" : line.startFen(), info.result(),
                date(info.date()), info.hasComments() || info.hasVariations(), filled(info));
    }

    /** A number that games which can be copies of each other share; never 0. Other games may share it too. */
    private static long key(Entry e) {
        long h = e.white().hashCode();
        h = h * 1_000_003 + e.black().hashCode();
        h = h * 1_000_003 + e.start().hashCode();
        h = h * 1_000_003 + (e.whole() ? Arrays.hashCode(e.moves()) * 31L + e.moves().length
                : Arrays.hashCode(Arrays.copyOf(e.moves(), SHORTEST_BEGINNING)) ^ 0x5DEECE66DL);
        h ^= h >>> 29;
        return h == 0 ? 1 : h;
    }

    private Duplicates() {}

    /**
     * Looks for copies among the games of the database.
     *
     * @param ids      the games to look at, or null for all
     * @param beginnings whether a game that breaks off is a copy of the game it is the beginning of
     * @param stopped  asked now and then; when it says yes, the search ends with what it has
     */
    public static Found find(ChessDatabase db, int[] ids, boolean beginnings, Progress progress, BooleanSupplier stopped)
            throws IOException {
        if (ids == null) {
            GameList all = db.allGames();
            ids = new int[all.size()];
            for (int row = 0; row < ids.length; row++) {
                ids[row] = all.id(row);
            }
        }
        // First what games can be copies of each other at all - the same players and the same first moves - as a number
        // for each game; then only those that share their number with another are read and compared. So a database of
        // millions of games takes a few bytes a game, not the moves of them all.
        long[] keys = new long[ids.length];
        int examined = 0;
        boolean complete = true;
        for (int i = 0; i < ids.length; i++) {
            if (stopped.getAsBoolean()) {
                complete = false;
                break;
            }
            keys[i] = db.info(ids[i]).plyCount() == 0 ? 0 : key(entry(db, ids[i], beginnings));
            examined++;
            if ((examined & 1023) == 0) {
                progress.examined(examined, ids.length);
            }
        }
        progress.examined(examined, ids.length);
        long[] sorted = Arrays.copyOf(keys, examined);
        Arrays.sort(sorted);
        Map<Long, List<Entry>> alike = new HashMap<>();
        for (int i = 0; i < examined; i++) {
            if (keys[i] == 0) {
                continue; // nothing was played: nothing to tell a copy by
            }
            int at = Arrays.binarySearch(sorted, keys[i]);
            if (at > 0 && sorted[at - 1] == keys[i] || at + 1 < examined && sorted[at + 1] == keys[i]) {
                alike.computeIfAbsent(keys[i], k -> new ArrayList<>(2)).add(entry(db, ids[i], beginnings));
            }
        }
        List<Group> groups = new ArrayList<>();
        for (List<Entry> entries : alike.values()) {
            if (entries.size() < 2) {
                continue;
            }
            // the best first: every game is then a copy of one before it, or the first of its kind
            entries.sort(Comparator.comparingInt((Entry e) -> -e.moves().length).thenComparing(e -> !e.annotated())
                    .thenComparing(e -> e.result() == Result.UNKNOWN).thenComparingInt(e -> -e.filled()).thenComparingInt(Entry::id));
            List<Entry> kept = new ArrayList<>();
            List<List<Integer>> copies = new ArrayList<>();
            for (Entry e : entries) {
                int of = -1;
                for (int k = 0; k < kept.size() && of < 0; k++) {
                    of = copy(e, kept.get(k)) ? k : -1;
                }
                if (of < 0) {
                    kept.add(e);
                    copies.add(new ArrayList<>());
                } else {
                    copies.get(of).add(e.id());
                }
            }
            for (int k = 0; k < kept.size(); k++) {
                if (!copies.get(k).isEmpty()) {
                    groups.add(new Group(kept.get(k).id(), copies.get(k).stream().mapToInt(Integer::intValue).sorted().toArray()));
                }
            }
        }
        groups.sort(Comparator.comparingInt(Group::keep));
        return new Found(List.copyOf(groups), examined, complete);
    }

    /** Whether the game is a copy of the other, which is as long at least and comes before it in the order of what to keep. */
    private static boolean copy(Entry game, Entry of) {
        if (game.annotated() && !of.annotated()) {
            return false; // its comments would be lost
        }
        if (!game.white().equals(of.white()) || !game.black().equals(of.black())
                || (game.whole() || of.whole()) && game.moves().length != of.moves().length) {
            return false;
        }
        if (of.result() == Result.UNKNOWN && game.result() != Result.UNKNOWN) {
            return false; // the game kept would be the one that does not say how it ended
        }
        if (!game.start().equals(of.start())
                || !Arrays.equals(game.moves(), 0, game.moves().length, of.moves(), 0, game.moves().length)) {
            return false;
        }
        if (game.result() != of.result() && game.result() != Result.UNKNOWN && of.result() != Result.UNKNOWN) {
            return false;
        }
        for (int part = 0; part < 3; part++) {
            if (game.date()[part] != 0 && of.date()[part] != 0 && game.date()[part] != of.date()[part]) {
                return false;
            }
        }
        return true;
    }

    /**
     * What a player is told by: the surname and the first letter of the first name, in lower case
     * and without accents - "novak,j" for "Novák, Jan", "Novak,J." and "Novak Jan". Empty for an
     * unknown player.
     */
    static String player(String name) {
        String plain = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replace('ł', 'l').replace('ø', 'o').replace("ß", "ss");
        int comma = plain.indexOf(',');
        String surname, first;
        if (comma >= 0) {
            surname = plain.substring(0, comma);
            first = plain.substring(comma + 1);
        } else {
            String[] words = plain.trim().split("\\s+", 2);
            surname = words[0];
            first = words.length > 1 ? words[1] : "";
        }
        surname = surname.replaceAll("[^\\p{L}\\p{N}]", "");
        first = first.replaceAll("[^\\p{L}\\p{N}]", "");
        return surname.isEmpty() ? "" : first.isEmpty() ? surname : surname + ',' + first.charAt(0);
    }

    /** Year, month and day of a date as "1994.03.??", 0 for a part that is not known. */
    private static int[] date(String date) {
        int[] parts = new int[3];
        String[] written = date == null ? new String[0] : date.split("\\.");
        for (int i = 0; i < 3 && i < written.length; i++) {
            try {
                parts[i] = Integer.parseInt(written[i].trim());
            } catch (NumberFormatException e) {
                // question marks
            }
        }
        return parts;
    }

    /** How much of the game's data is filled in. */
    private static int filled(GameInfo info) {
        int[] date = date(info.date());
        return (info.whiteElo() > 0 ? 1 : 0) + (info.blackElo() > 0 ? 1 : 0) + (date[0] > 0 ? 1 : 0) + (date[1] > 0 ? 1 : 0)
                + (date[2] > 0 ? 1 : 0) + (known(info.event()) ? 1 : 0) + (known(info.site()) ? 1 : 0) + (known(info.round()) ? 1 : 0)
                + (info.eco() != null ? 1 : 0) + (info.result() != Result.UNKNOWN ? 1 : 0);
    }

    private static boolean known(String value) {
        return value != null && !value.isBlank() && !value.equals("?");
    }
}

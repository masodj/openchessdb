package cz.openchessdb.db;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.db.index.PositionIndex;
import cz.openchessdb.db.pgn.PgnGame;
import cz.openchessdb.db.pgn.PgnLine;
import cz.openchessdb.db.pgn.PgnMove;
import cz.openchessdb.db.pgn.PgnReader;
import cz.openchessdb.db.store.GameCodec;
import cz.openchessdb.db.store.GameFormatException;
import cz.openchessdb.db.store.GameHeader;
import cz.openchessdb.db.store.GameStore;
import cz.openchessdb.db.store.HeaderTable;
import cz.openchessdb.db.store.NameDictionary;
import cz.openchessdb.db.store.PgnImporter;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * A OpenChessDB chess game database - the one class an application needs. A database is a directory,
 * by convention named with the extension {@link #FILE_EXTENSION} (e.g. {@code my-games.tby}).
 *
 * <pre>
 * try (ChessDatabase db = ChessDatabase.create(Path.of("my-games.tby"))) {
 *     db.importPgn(Path.of("games.pgn"));
 *
 *     GameList list = db.find(GameFilter.all().player("kasparov").years(1990, 2005))
 *                       .sorted(SortBy.DATE, false);
 *     for (GameInfo row : list.page(0, 50)) { ... }          // fill a table
 *
 *     Game game = db.game(list.id(0));                        // show a game
 *     for (GameMove move : game.moves()) { ... move.san(), move.fenAfter() ... }
 * }
 * </pre>
 *
 * <p>All methods may be called from any thread; calls are serialized. A long import therefore
 * blocks other calls until it finishes, so run it off the UI thread. Only one process may have a
 * database open at a time.
 */
public final class ChessDatabase implements AutoCloseable {
    /**
     * Conventional extension of a database directory, without the dot. For file dialogs and
     * default names; {@link #create} and {@link #open} accept any directory name.
     */
    public static final String FILE_EXTENSION = "tby";

    private final GameStore store;
    private PositionIndex index;
    private int liveGames;
    private boolean closed;
    /** Sort rank of each name, cached per dictionary kind; valid while the dictionary size is unchanged. */
    private final int[][] nameRanks = new int[3][];

    private ChessDatabase(GameStore store) throws IOException {
        this.store = store;
        HeaderTable t = store.headers();
        for (int id = 0; id < t.count(); id++) {
            if (!t.deleted(id)) {
                liveGames++;
            }
        }
    }

    /**
     * Creates a new, empty database.
     *
     * @param dir a directory that does not exist yet or is empty
     * @throws FileAlreadyExistsException if the directory already has something in it
     */
    public static ChessDatabase create(Path dir) throws IOException {
        if (Files.exists(dir)) {
            try (Stream<Path> content = Files.list(dir)) {
                if (content.findAny().isPresent()) {
                    throw new FileAlreadyExistsException(dir.toString(), null, "directory is not empty");
                }
            }
        }
        return new ChessDatabase(GameStore.open(dir));
    }

    /**
     * Opens an existing database.
     *
     * @throws NoSuchFileException if the directory is not a database
     */
    public static ChessDatabase open(Path dir) throws IOException {
        if (!isDatabase(dir)) {
            throw new NoSuchFileException(dir.toString(), null, "not a chess database");
        }
        return new ChessDatabase(GameStore.open(dir));
    }

    /** Whether the directory holds a database, e.g. to decide between {@link #open} and {@link #create}. */
    public static boolean isDatabase(Path dir) {
        return Files.isRegularFile(dir.resolve("manifest")) && Files.isRegularFile(dir.resolve("games.hdr"));
    }

    public synchronized Path path() {
        return store.dir();
    }

    /** Number of games in the database, not counting deleted ones. */
    /** Counts what changes the games: see {@link #changes()}. */
    private volatile long changes;

    /**
     * A number that is another one after anything changed the games of the database - an import,
     * a game added, replaced, deleted or brought back. What was worked out from the games, and is
     * kept, is good for as long as this number stays the same. Answers at once, also while an
     * import is going on: it is asked from the thread of the window.
     */
    public long changes() {
        return changes;
    }

    public synchronized int gameCount() {
        return liveGames;
    }

    // --- adding and removing games ---

    /** Imports a PGN file in UTF-8 without progress reports. */
    public ImportResult importPgn(Path pgnFile) throws IOException {
        return importPgn(pgnFile, StandardCharsets.UTF_8, null);
    }

    /**
     * Imports all games of a PGN file, with their comments and variations, and updates the position
     * index. Games with an illegal move in the main line are skipped and reported in the result.
     *
     * @param charset  encoding of the file; older collections are often ISO-8859-1
     * @param listener progress callbacks, or null
     */
    public synchronized ImportResult importPgn(Path pgnFile, Charset charset, ImportListener listener) throws IOException {
        checkOpen();
        // InputStreamReader replaces undecodable bytes instead of failing, so a stray byte cannot abort an import.
        try (Reader reader = new InputStreamReader(Files.newInputStream(pgnFile), charset)) {
            return importPgn(reader, listener);
        }
    }

    /**
     * Imports all games of a PGN text that is read from the reader, as {@link #importPgn(Path, Charset,
     * ImportListener)} does with a file. The reader is not closed.
     *
     * @param listener progress callbacks, or null
     */
    public synchronized ImportResult importPgn(Reader reader, ImportListener listener) throws IOException {
        checkOpen();
        changes++;
        PgnImporter.Stats s;
        int before = store.count();
        boolean finished = false;
        try {
            s = PgnImporter.run(store, reader, listener == null ? null : listener::gamesProcessed);
            finished = true;
        } finally {
            // Games stored before a failure stay in the database, so they count and get committed.
            liveGames += store.count() - before;
            if (!finished) {
                try {
                    store.commit();
                } catch (IOException | RuntimeException ignored) {
                    // the original failure is the one to report
                }
            }
        }
        if (listener != null) {
            listener.indexingPositions();
        }
        index().refresh(listener == null ? null : listener::indexingProgress);
        return new ImportResult(s.imported, s.rejected, s.truncatedVariations, List.copyOf(s.errors), 0, 0,
                ImportResult.sorted(s.reasons, java.util.Map.of()), List.copyOf(s.cutGames));
    }

    /**
     * Imports all games of a packed ChessBase database, a {@code .cbv} archive: the files of the
     * database are unpacked into a temporary directory, imported as {@link #importCbh} does, and
     * removed again.
     *
     * @throws IOException if the archive cannot be unpacked - one protected by a password cannot - or holds no database in the classic format
     */
    public synchronized ImportResult importCbv(Path cbvFile, Charset codePage, ImportListener listener) throws IOException {
        checkOpen();
        changes++;
        Path directory = Files.createTempDirectory("openchessdb-cbv");
        try {
            return importCbh(cz.openchessdb.db.cbh.CbvArchive.unpackDatabase(cbvFile, directory), codePage, listener);
        } finally {
            // what cannot be removed is left to the system's own cleaning: the import is what counts
            try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
                Files.deleteIfExists(directory);
            } catch (IOException | RuntimeException e) {
                directory.toFile().deleteOnExit();
            }
        }
    }

    /**
     * Imports all games of a database in ChessBase's classic format, given by its {@code .cbh} file:
     * the game data, the moves with their variations, text comments and move symbols. Texts between
     * the games and deleted games are left out; a game that cannot be read is counted as rejected.
     * Null moves, which this format does not have, end the line they stand in; the games that had
     * one are counted among those with variations cut short.
     *
     * @param codePage how to read names and comments that are not UTF-8: the Windows code page of the
     *                 computer the database was written on (windows-1252 in western Europe, windows-1250 for Czech)
     * @param listener progress callbacks, or null
     * @throws IOException if the files of the database cannot be read
     */
    public synchronized ImportResult importCbh(Path cbhFile, Charset codePage, ImportListener listener) throws IOException {
        checkOpen();
        changes++;
        try (cz.openchessdb.db.cbh.CbhDatabase source = cz.openchessdb.db.cbh.CbhDatabase.open(cbhFile, codePage)) {
            cz.openchessdb.db.cbh.CbhDatabase.Progress progress = new cz.openchessdb.db.cbh.CbhDatabase.Progress();
            ImportResult r;
            try (Reader reader = source.pgnReader(progress)) {
                r = importPgn(reader, listener);
            }
            if (listener != null) {
                progress.diagnoses().forEach(listener::diagnosis);
            }
            List<String> errors = new java.util.ArrayList<>(progress.errors());
            errors.addAll(r.errors());
            // games the reader took without a part of them come first among the games cut short
            List<String> cut = new java.util.ArrayList<>(progress.cut());
            cut.addAll(r.cutGames());
            return new ImportResult(r.imported(), r.rejected() + progress.failed(), r.gamesWithTruncatedVariations() + progress.cutCount(),
                    List.copyOf(errors), progress.deleted(), progress.texts(), ImportResult.sorted(progress.reasons(), r.reasons()),
                    List.copyOf(cut));
        }
    }

    /**
     * Adds one game given as PGN text (tags and movetext) and returns its id.
     *
     * @throws InvalidGameException if the text holds no game, or the game has an illegal move or a bad start position
     */
    public synchronized int addGame(String pgn) throws IOException, InvalidGameException {
        checkOpen();
        changes++;
        PgnGame g = new PgnReader(new StringReader(pgn)).next();
        if (g == null) {
            throw new InvalidGameException("No game in the text");
        }
        int id;
        try {
            GameCodec.Encoded e = GameCodec.encode(g, store.names());
            id = store.add(e.header(), e.movesRecord());
        } catch (GameFormatException | IllegalArgumentException e) {
            throw new InvalidGameException(e.getMessage());
        }
        store.commit();
        liveGames++;
        return id;
    }

    /**
     * Replaces a game with an edited version given as PGN text. The game keeps its id, whatever
     * was edited - tags, comments, variations or the moves of the main line - and position search
     * finds it by its new moves from then on.
     *
     * @return the id of the game, which is the one passed in
     * @throws InvalidGameException if the text holds no game, or the game has an illegal move or a bad start position
     */
    public synchronized int replaceGame(int id, String pgn) throws IOException, InvalidGameException {
        checkOpen();
        changes++;
        GameHeader old = store.headers().get(checkId(id));
        if (old.deleted()) {
            throw new IllegalArgumentException("Game " + id + " is deleted");
        }
        PgnGame g = new PgnReader(new StringReader(pgn)).next();
        if (g == null) {
            throw new InvalidGameException("No game in the text");
        }
        GameCodec.Encoded e;
        try {
            e = GameCodec.encode(g, store.names());
        } catch (GameFormatException | IllegalArgumentException ex) {
            throw new InvalidGameException(ex.getMessage());
        }
        byte[] oldRecord = store.movesRecord(old);
        int plies = old.plyCount();
        boolean sameLine = e.header().plyCount() == plies
                && Arrays.equals(oldRecord, 0, plies, e.movesRecord(), 0, plies)
                && java.util.Objects.equals(GameCodec.startFen(oldRecord, plies), GameCodec.startFen(e.movesRecord(), plies));
        if (sameLine) {
            store.replace(id, e.header(), e.movesRecord());
            store.commit();
        } else {
            // other positions under the same id: the position index has to know, before and after
            PositionIndex positions = index();
            positions.gameWillChange(id);
            store.replace(id, e.header(), e.movesRecord());
            store.commit();
            positions.gameChanged(id);
        }
        return id;
    }

    /** Deletes a game. Its id is never given to another game. Deleting a deleted game does nothing. */
    public synchronized void deleteGame(int id) throws IOException {
        checkOpen();
        changes++;
        if (!store.headers().deleted(checkId(id))) {
            store.delete(id);
            store.commit();
            liveGames--;
        }
    }

    /** Deletes several games at once, see {@link #deleteGame}; ids of deleted games are passed over. */
    public synchronized void deleteGames(int[] ids) throws IOException {
        checkOpen();
        changes++;
        for (int id : ids) {
            checkId(id);
        }
        try {
            for (int id : ids) {
                if (!store.headers().deleted(id)) {
                    store.delete(id);
                    liveGames--;
                }
            }
        } finally {
            store.commit();
        }
    }

    /** Whether the game was deleted. */
    public synchronized boolean isDeleted(int id) throws IOException {
        checkOpen();
        return store.headers().deleted(checkId(id));
    }

    /** The ids of the deleted games, for a list that shows many games and has to tell the deleted among them. */
    public synchronized BitSet deletedIds() throws IOException {
        checkOpen();
        HeaderTable t = store.headers();
        BitSet ids = new BitSet();
        for (int id = 0, left = t.count() - liveGames; id < t.count() && left > 0; id++) {
            if (t.deleted(id)) {
                ids.set(id);
                left--;
            }
        }
        return ids;
    }

    /**
     * The deleted games, in id order. A deleted game is only marked: it stays in the database
     * files, can be read like any other, and {@link #restoreGames} brings it back.
     */
    public synchronized GameList deletedGames() throws IOException {
        checkOpen();
        HeaderTable t = store.headers();
        int[] ids = new int[t.count() - liveGames];
        int n = 0;
        for (int id = 0; id < t.count() && n < ids.length; id++) {
            if (t.deleted(id)) {
                ids[n++] = id;
            }
        }
        return new GameList(this, Arrays.copyOf(ids, n));
    }

    /**
     * Brings deleted games back under the ids they had: they are listed and found again, by
     * position too. Ids of games that are not deleted are passed over.
     */
    public synchronized void restoreGames(int[] ids) throws IOException {
        checkOpen();
        changes++;
        for (int id : ids) {
            checkId(id);
        }
        HeaderTable table = store.headers();
        int[] deleted = Arrays.stream(ids).distinct().filter(table::deleted).toArray();
        if (deleted.length == 0) {
            return;
        }
        // The position index left the games out, or will have by its next tidying up. A few are told to
        // it one by one, as games whose moves changed; for many it is cheaper to build it once more.
        boolean one = deleted.length <= 256;
        PositionIndex positions = index();
        try {
            for (int id : deleted) {
                if (one) {
                    positions.gameWillChange(id);
                }
                store.undelete(id);
                liveGames++;
                if (one) {
                    store.commit();
                    positions.gameChanged(id);
                }
            }
        } finally {
            try {
                store.commit();
            } finally {
                if (!one) {
                    positions.rebuild(); // whatever went wrong: the games that did come back have to be found by position
                }
            }
        }
    }

    /**
     * The moves of a game's main line in the form they are stored in, a byte a move, with the
     * start position (null for the usual one). Two games were played alike exactly when both are
     * the same, and one is the beginning of the other when its moves are the beginning of the
     * other's - which is what these are for: comparing games without setting up a single position.
     */
    public record StoredLine(byte[] moves, String startFen) {}

    /** The main line of a game as stored, see {@link StoredLine}. Deleted games can be asked for too. */
    public synchronized StoredLine storedLine(int id) throws IOException {
        checkOpen();
        GameHeader h = store.headers().get(checkId(id));
        byte[] record = store.movesRecord(h);
        return new StoredLine(Arrays.copyOf(record, h.plyCount()), GameCodec.startFen(record, h.plyCount()));
    }

    // --- finding games ---

    /**
     * The games with the given ids as a list, in that order; ids of games that are not in the
     * database, or are deleted, are left out.
     */
    public synchronized GameList games(int[] ids) throws IOException {
        java.util.BitSet there = new java.util.BitSet();
        int[] all = allGames().ids();
        for (int id : all) {
            there.set(id);
        }
        return new GameList(this, Arrays.stream(ids).filter(id -> id >= 0 && there.get(id)).toArray());
    }

    /** All games in id order (the order they were added in). */
    public GameList allGames() throws IOException {
        return find(GameFilter.all());
    }

    /** The games matching the filter, in id order. */
    public synchronized GameList find(GameFilter f) throws IOException {
        checkOpen();
        if (f.and != null) {
            return new GameList(this, inBoth(find(f.withoutAnd()).ids(), find(f.withDeleted ? f.and.withDeleted() : f.and).ids()));
        }
        HeaderTable t = store.headers();
        int[] candidates = f.fen == null ? null : index().lookup(Board.fromFen(f.fen).hash());
        int n = candidates == null ? t.count() : candidates.length;
        BitSet white = matching(NameDictionary.PLAYER, f.white);
        BitSet black = matching(NameDictionary.PLAYER, f.black);
        BitSet either = matching(NameDictionary.PLAYER, f.player);
        BitSet event = matching(NameDictionary.EVENT, f.event);
        BitSet site = matching(NameDictionary.SITE, f.site);
        boolean names = white != null || black != null;
        boolean dates = f.hasDates(), elo = f.hasElo(), rounds = f.hasRounds(), moves = f.hasMoves();

        int[] out = new int[Math.min(n, 1 << 16)];
        int found = 0;
        for (int k = 0; k < n; k++) {
            int id = candidates == null ? k : candidates[k];
            int flags = t.flags(id);
            if ((flags & GameHeader.FLAG_DELETED) != 0 && !f.withDeleted || (flags & f.flags) != f.flags) continue;
            if (f.among != null && !f.among.get(id)) continue;
            if (names) {
                int w = t.whiteId(id), b = t.blackId(id);
                boolean asGiven = (white == null || white.get(w)) && (black == null || black.get(b));
                if (!asGiven && !(f.ignoreColours && (white == null || white.get(b)) && (black == null || black.get(w)))) continue;
            }
            if (either != null && !either.get(t.whiteId(id)) && !either.get(t.blackId(id))) continue;
            if (event != null && !event.get(t.eventId(id))) continue;
            if (site != null && !site.get(t.siteId(id))) continue;
            if (dates) {
                int date = t.date(id);
                if (date < f.dateFrom || date > f.dateTo) continue;
            }
            if (f.ecoFrom >= 0) {
                int eco = t.eco(id);
                if (eco < f.ecoFrom || eco > f.ecoTo) continue;
            }
            if (f.results != 0 && (f.results & 1 << t.result(id)) == 0) continue;
            if (elo && !eloMatches(f, t.whiteElo(id), t.blackElo(id))) continue;
            if (moves) {
                int plies = t.plyCount(id);
                if (plies < f.pliesFrom || plies > f.pliesTo) continue;
            }
            if (rounds) { // last: in databases of earlier versions this may have to read the game
                long round = roundOf(t, id);
                if (round < f.roundFrom || round > f.roundTo) continue;
            }
            if (found == out.length) {
                out = Arrays.copyOf(out, (int) Math.min(n, out.length * 2L));
            }
            out[found++] = id;
        }
        return new GameList(this, found == out.length ? out : Arrays.copyOf(out, found));
    }

    /**
     * Games in which a pattern was found.
     *
     * @param ids   the games, in id order
     * @param plies for each of them, how many plies of its main line come before the pattern
     * @param looked how many games the database had then: those with ids from this on were not looked at,
     *               see {@link ChessDatabase#findPatternInNewGames}
     */
    public record PatternGames(int[] ids, int[] plies, int looked) {
        /** The plies before the pattern in a game, or -1 if the game is not among these. */
        public int pliesBefore(int id) {
            int at = Arrays.binarySearch(ids, id);
            return at < 0 ? -1 : plies[at];
        }
    }

    /** Hears how a search through the moves of games gets on, from the threads that do it, one at a time. */
    public interface PatternListener {
        /**
         * @param done  the games looked at
         * @param of    the games to look at
         * @param found the games the pattern was found in so far
         * @return false to give the search up
         */
        boolean progress(int done, int of, int found);
    }

    /**
     * The games matching the filter in whose main line a pattern of moves or a theme is found. Every
     * game the filter leaves is played through, on as many threads as the machine has to spare, so the
     * filter is worth narrowing; variations are not looked at. The database must not be changed or
     * closed meanwhile.
     *
     * @param listener told of the progress, and asked whether to go on; may be null
     * @return the games, or null if the listener gave the search up
     */
    public PatternGames findPattern(GameFilter within, GamePattern pattern, PatternListener listener) throws IOException {
        return findPattern(within, 0, pattern, listener);
    }

    /**
     * Brings what {@link #findPattern} found up to date with the games added since: they are looked
     * through as well, whatever the filter of that search was.
     *
     * @return the games found before and those found now, or the same object if no game was added
     */
    public PatternGames findPatternInNewGames(PatternGames before, GamePattern pattern) throws IOException {
        PatternGames added = findPattern(GameFilter.all(), before.looked(), pattern, null);
        if (added.looked() == before.looked()) {
            return before;
        }
        int[] ids = Arrays.copyOf(before.ids(), before.ids().length + added.ids().length);
        int[] plies = Arrays.copyOf(before.plies(), ids.length);
        System.arraycopy(added.ids(), 0, ids, before.ids().length, added.ids().length);
        System.arraycopy(added.plies(), 0, plies, before.ids().length, added.ids().length);
        return new PatternGames(ids, plies, added.looked());
    }

    /**
     * Brings what {@link #findPattern} found up to date with one game that was changed since: it is
     * looked through again, and is among the games from then on only if the pattern is in it now.
     */
    public PatternGames findPatternInChangedGame(PatternGames before, GamePattern pattern, int id) throws IOException {
        if (id >= before.looked()) {
            return before; // a new game: findPatternInNewGames looks at it
        }
        PatternGames now = findPattern(GameFilter.all().among(new int[] {id}), 0, pattern, null);
        int at = Arrays.binarySearch(before.ids(), id);
        int[] ids = before.ids().clone(), plies = before.plies().clone();
        if (now.ids().length == 0) {
            if (at < 0) {
                return before;
            }
            System.arraycopy(ids, at + 1, ids, at, ids.length - at - 1);
            System.arraycopy(plies, at + 1, plies, at, plies.length - at - 1);
            ids = Arrays.copyOf(ids, ids.length - 1);
            plies = Arrays.copyOf(plies, plies.length - 1);
        } else if (at >= 0) {
            plies[at] = now.plies()[0];
        } else {
            int to = -at - 1;
            ids = Arrays.copyOf(ids, ids.length + 1);
            plies = Arrays.copyOf(plies, plies.length + 1);
            System.arraycopy(ids, to, ids, to + 1, ids.length - to - 1);
            System.arraycopy(plies, to, plies, to + 1, plies.length - to - 1);
            ids[to] = id;
            plies[to] = now.plies()[0];
        }
        return new PatternGames(ids, plies, before.looked());
    }

    /** @param from the games with ids below this are left out */
    private PatternGames findPattern(GameFilter within, int from0, GamePattern pattern, PatternListener listener) throws IOException {
        int[] candidates;
        HeaderTable t;
        java.lang.foreign.MemorySegment moves;
        synchronized (this) {
            // the games as they are now; they are then read without holding the database up for as long as that takes
            t = store.headers();
            if (from0 >= t.count()) {
                return new PatternGames(new int[0], new int[0], t.count());
            }
            candidates = Arrays.stream(find(within).ids()).filter(id -> id >= from0).toArray();
            moves = store.moves();
        }
        int threads = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), (candidates.length + PATTERN_BATCH - 1) / PATTERN_BATCH));
        java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean stopped = new java.util.concurrent.atomic.AtomicBoolean();
        int[] plies = new int[candidates.length];
        int[] counts = new int[2]; // done and found; guarded by itself
        Thread[] workers = new Thread[threads];
        Throwable[] failed = new Throwable[1];
        for (int w = 0; w < threads; w++) {
            workers[w] = new Thread(() -> {
                GamePattern.Scan scan = pattern.new Scan();
                Board start = Board.start();
                byte[] line = new byte[0xFFFF];
                try {
                    for (int from; !stopped.get() && (from = next.getAndAdd(PATTERN_BATCH)) < candidates.length;) {
                        int to = Math.min(candidates.length, from + PATTERN_BATCH), found = 0;
                        for (int k = from; k < to; k++) {
                            int id = candidates[k], count = t.plyCount(id);
                            long offset = t.movesOffset(id);
                            try {
                            if ((t.flags(id) & GameHeader.FLAG_CUSTOM_START) != 0) {
                                byte[] record = new byte[t.movesLen(id)];
                                java.lang.foreign.MemorySegment.copy(moves, java.lang.foreign.ValueLayout.JAVA_BYTE, offset, record, 0, record.length);
                                start.copyFrom(Board.fromStoredFen(GameCodec.startFen(record, count),
                                        (t.flags(id) & GameHeader.FLAG_CHESS960) != 0));
                            } else {
                                start.setStart();
                            }
                            java.lang.foreign.MemorySegment.copy(moves, java.lang.foreign.ValueLayout.JAVA_BYTE, offset, line, 0, count);
                            plies[k] = scan.find(start, line, count, t.result(id));
                            } catch (RuntimeException e) {
                                plies[k] = -1; // a game that cannot be played through, as one of a damaged start position, is not found
                            }
                            if (plies[k] >= 0) {
                                found++;
                            }
                        }
                        synchronized (counts) {
                            counts[0] += to - from;
                            counts[1] += found;
                            if (listener != null && !stopped.get() && !listener.progress(counts[0], candidates.length, counts[1])) {
                                stopped.set(true);
                            }
                        }
                    }
                } catch (Throwable e) {
                    synchronized (counts) {
                        failed[0] = e;
                    }
                    stopped.set(true);
                }
            }, "pattern-search-" + w);
            workers[w].setDaemon(true);
            workers[w].start();
        }
        boolean interrupted = false;
        for (Thread worker : workers) {
            while (worker.isAlive()) {
                try {
                    worker.join();
                } catch (InterruptedException e) {
                    interrupted = true;
                    stopped.set(true);
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (failed[0] != null) {
            throw new IOException("The search through the games failed", failed[0]);
        }
        if (stopped.get()) {
            return null;
        }
        int n = 0;
        for (int k = 0; k < candidates.length; k++) {
            if (plies[k] >= 0) {
                candidates[n] = candidates[k];
                plies[n++] = plies[k];
            }
        }
        return new PatternGames(Arrays.copyOf(candidates, n), Arrays.copyOf(plies, n), t.count());
    }

    /** The games a thread of {@link #findPattern} takes at a time. */
    private static final int PATTERN_BATCH = 1024;

    /** The ids found in both of two ascending lists. */
    private static int[] inBoth(int[] a, int[] b) {
        int[] out = new int[Math.min(a.length, b.length)];
        int n = 0;
        for (int i = 0, k = 0; i < a.length && k < b.length;) {
            if (a[i] < b[k]) {
                i++;
            } else if (a[i] > b[k]) {
                k++;
            } else {
                out[n++] = a[i++];
                k++;
            }
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    private static boolean eloMatches(GameFilter f, int white, int black) {
        boolean w = white >= f.eloFrom && white <= f.eloTo, b = black >= f.eloFrom && black <= f.eloTo;
        return switch (f.eloOf) {
            case BOTH -> w && b;
            case ONE -> w || b;
            case AVERAGE -> {
                int average = white == 0 ? black : black == 0 ? white : (white + black) / 2;
                yield average >= f.eloFrom && average <= f.eloTo;
            }
        };
    }

    /** Ids of the dictionary entries that match the text (see {@link NameQuery}), or null for "no condition". */
    private BitSet matching(int kind, String text) {
        if (text == null) {
            return null;
        }
        NameDictionary names = store.names();
        // an event or a place is also found by a part of a word: "bundesliga" finds the Schachbundesliga
        NameQuery query = new NameQuery(text, kind != NameDictionary.PLAYER);
        BitSet ids = new BitSet();
        for (int id = 0; id < names.size(kind); id++) {
            if (query.matches(names.get(kind, id))) {
                ids.set(id);
            }
        }
        return ids;
    }

    /**
     * Player names matching the text the way {@link GameFilter#player} does, alphabetically - for a
     * search box with suggestions.
     *
     * @param limit the most names to return
     */
    public synchronized List<String> playerNames(String containing, int limit) {
        checkOpen();
        NameDictionary names = store.names();
        NameQuery query = new NameQuery(containing);
        List<String> found = new ArrayList<>();
        for (int id = 0; id < names.size(NameDictionary.PLAYER); id++) {
            String name = names.get(NameDictionary.PLAYER, id);
            if (query.matches(name)) {
                found.add(name);
            }
        }
        found.sort(String.CASE_INSENSITIVE_ORDER);
        return List.copyOf(found.subList(0, Math.min(Math.max(limit, 0), found.size())));
    }

    synchronized int[] sort(int[] ids, SortBy by, boolean ascending) throws IOException {
        checkOpen();
        HeaderTable t = store.headers();
        int[] rank = switch (by) {
            case WHITE, BLACK -> nameRank(NameDictionary.PLAYER);
            case EVENT -> nameRank(NameDictionary.EVENT);
            default -> null;
        };
        // key in the high half, id in the low half: one primitive sort, ties in id order
        long[] keyed = new long[ids.length];
        for (int i = 0; i < ids.length; i++) {
            int id = ids[i];
            long key = switch (by) {
                case ID -> 0;
                case DATE -> t.date(id);
                case WHITE -> rank[t.whiteId(id)];
                case BLACK -> rank[t.blackId(id)];
                case EVENT -> rank[t.eventId(id)];
                case RESULT -> t.result(id);
                case ECO -> t.eco(id);
                case WHITE_ELO -> t.whiteElo(id);
                case BLACK_ELO -> t.blackElo(id);
                case PLY_COUNT -> t.plyCount(id);
                case ROUND -> {
                    long round = roundOf(t, id);
                    yield Math.min(round >>> 16, 0x7FFF) << 16 | (round & 0xFFFF); // the key has 31 bits
                }
            };
            keyed[i] = (ascending ? key : Integer.MAX_VALUE - key) << 32 | id;
        }
        Arrays.sort(keyed);
        int[] sorted = new int[ids.length];
        for (int i = 0; i < sorted.length; i++) {
            sorted[i] = (int) keyed[i];
        }
        return sorted;
    }

    private int[] nameRank(int kind) {
        NameDictionary names = store.names();
        int n = names.size(kind);
        if (nameRanks[kind] == null || nameRanks[kind].length != n) {
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) {
                order[i] = i;
            }
            Arrays.sort(order, (a, b) -> {
                int c = String.CASE_INSENSITIVE_ORDER.compare(names.get(kind, a), names.get(kind, b));
                return c != 0 ? c : names.get(kind, a).compareTo(names.get(kind, b));
            });
            int[] rank = new int[n];
            for (int i = 0; i < n; i++) {
                rank[order[i]] = i;
            }
            nameRanks[kind] = rank;
        }
        return nameRanks[kind];
    }

    // --- reading games ---

    /** The list row of a game. */
    public synchronized GameInfo info(int id) throws IOException {
        checkOpen();
        return info(id, store.headers().get(checkId(id)));
    }

    /**
     * The round of a game as {@code round << 16 | subround}, 0 if unknown. Databases written
     * before the header had a field for the sub-round hold a round like "3.2" only as a tag in the
     * game's record; it is read from there, so that such databases need not be imported again.
     */
    private long roundOf(HeaderTable t, int id) throws IOException {
        int round = t.round(id);
        if (round != 0) {
            return (long) round << 16 | t.subround(id);
        }
        MemorySegment moves = store.moves();
        long offset = t.movesOffset(id);
        int plies = t.plyCount(id);
        if (!GameCodec.hasExtraTags(moves.get(ValueLayout.JAVA_BYTE, offset + plies))) {
            return 0; // nearly always: no tags, no need to read the record
        }
        byte[] record = new byte[t.movesLen(id)];
        MemorySegment.copy(moves, ValueLayout.JAVA_BYTE, offset, record, 0, record.length);
        return GameHeader.parseRound(GameCodec.extraTag(record, plies, "Round")) & 0xFFFFFFFFL;
    }

    private GameInfo info(int id, GameHeader h) throws IOException {
        NameDictionary names = store.names();
        long round = roundOf(store.headers(), id);
        return new GameInfo(id,
                names.get(NameDictionary.PLAYER, h.whiteId()), names.get(NameDictionary.PLAYER, h.blackId()),
                names.get(NameDictionary.EVENT, h.eventId()), names.get(NameDictionary.SITE, h.siteId()),
                GameHeader.formatDate(h.date()), h.year(), GameHeader.formatRound((int) (round >>> 16), (int) (round & 0xFFFF)),
                Result.values()[h.result() & 3], GameHeader.formatEco(h.eco()),
                h.whiteElo(), h.blackElo(), h.plyCount(),
                (h.flags() & GameHeader.FLAG_HAS_COMMENTS) != 0, (h.flags() & GameHeader.FLAG_HAS_VARIATIONS) != 0,
                (h.flags() & GameHeader.FLAG_CHESS960) != 0, fromPosition(h));
    }

    /** Whether the game starts from a position that is no start position, of chess or of Chess960. */
    private boolean fromPosition(GameHeader h) throws IOException {
        if ((h.flags() & GameHeader.FLAG_CUSTOM_START) == 0) {
            return false;
        }
        // a FEN tag may also give the start position itself, and a Chess960 game has one always
        try {
            boolean chess960 = (h.flags() & GameHeader.FLAG_CHESS960) != 0;
            Board board = Board.fromStoredFen(GameCodec.startFen(store.movesRecord(h), h.plyCount()), chess960);
            return chess960 ? cz.openchessdb.db.chess.Chess960.numberOf(board) < 0
                    : !placementAndRights(board.toFen()).equals(placementAndRights(Board.start().toFen()));
        } catch (RuntimeException e) {
            return true; // not readable as any start position
        }
    }

    /** A FEN without its counters of moves. */
    private static String placementAndRights(String fen) {
        String[] p = fen.split(" ");
        return String.join(" ", java.util.Arrays.copyOf(p, Math.min(4, p.length)));
    }

    /** The complete game: tags, moves with comments and variations, and the positions around every move. */
    public synchronized Game game(int id) throws IOException {
        checkOpen();
        GameHeader h = store.headers().get(checkId(id));
        PgnGame source;
        GameLine main;
        String startFen;
        long[] hashes = new long[h.plyCount() + 1];
        try {
            source = GameCodec.decode(h, store.movesRecord(h), store.names());
            String fen = source.tags.get("FEN");
            Board board = fen != null ? Board.fromStoredFen(fen, (h.flags() & GameHeader.FLAG_CHESS960) != 0) : Board.start();
            startFen = board.toFen();
            main = line(source.main, board, hashes, 1);
        } catch (IllegalStateException | IndexOutOfBoundsException e) {
            throw new IOException("Corrupt data in game " + id + ": " + e.getMessage(), e);
        }
        return new Game(info(id, h), Collections.unmodifiableMap(source.tags), startFen, main, hashes, source);
    }

    /**
     * Plays a decoded line on the board, collecting display moves.
     *
     * @param hashes   filled with the position hashes along the line; only for the main line, else null
     * @param firstPly the ply of the line's first move
     */
    private static GameLine line(PgnLine line, Board board, long[] hashes, int firstPly) {
        List<GameMove> moves = new ArrayList<>(line.moves.size());
        int[] legal = new int[Board.MAX_MOVES];
        String fenBefore = board.toFen();
        if (hashes != null) {
            hashes[0] = board.hash();
        }
        for (PgnMove pm : line.moves) {
            int m = San.parse(board, pm.san, legal, board.legalMoves(legal));
            if (m < 0) {
                throw new IllegalStateException("stored move " + pm.san + " is not legal");
            }
            List<GameLine> variations = new ArrayList<>(pm.variations.size());
            for (PgnLine v : pm.variations) {
                variations.add(line(v, board.copy(), null, firstPly + moves.size()));
            }
            int number = board.fullmove();
            boolean white = board.whiteToMove();
            int promo = Move.promo(m);
            // castling in Chess960 is stored as the king's move onto its rook; a reader wants to know where the king goes
            int to = board.isCastling(m) ? Board.castlingKingTarget(m) : Move.to(m);
            board.make(m);
            String fenAfter = board.toFen();
            moves.add(new GameMove(firstPly + moves.size(), number, white, pm.san,
                    m == Move.NULL ? null : Move.square(Move.from(m)), m == Move.NULL ? null : Move.square(to),
                    promo == 0 ? null : String.valueOf("PNBRQK".charAt(promo - 1)),
                    fenBefore, fenAfter, List.copyOf(pm.nags), pm.commentBefore, pm.commentAfter,
                    List.copyOf(variations)));
            if (hashes != null) {
                hashes[moves.size()] = board.hash();
            }
            fenBefore = fenAfter;
        }
        return new GameLine(List.copyOf(moves), line.trailingComment);
    }

    // --- maintenance ---

    /** Builds the position index again from the games. Never needed in normal use; repairs a damaged index. */
    public synchronized void rebuildPositionIndex() throws IOException {
        checkOpen();
        changes++;
        if (index == null) {
            index = PositionIndex.rebuilt(store);
        } else {
            index.rebuild();
        }
    }

    /**
     * What {@link #compact} did.
     *
     * @param games       the games the database holds now
     * @param removed     the deleted games that were taken out for good
     * @param bytesBefore the size of the database's files before
     * @param bytesAfter  and after
     * @param newIds      for every id of a game before, the id the game has now, or -1 for a game taken out
     */
    public record Compacted(int games, int removed, long bytesBefore, long bytesAfter, int[] newIds) {}

    /** How far {@link #compact} is. */
    public interface CompactListener {
        /** Called now and then with the number of games looked at, of all there were. */
        default void gamesCopied(int done, int of) {}

        /** Called once the games are copied and the position index is built. */
        default void indexingPositions() {}
    }

    /**
     * Writes a database anew without its deleted games, which are gone for good after that, as is
     * the room taken by earlier versions of games that were edited and by names no game uses any
     * more. The games are numbered anew: they keep their order, but ids close up over the gaps.
     *
     * <p>The database must not be open, here or anywhere. The new database is written beside the
     * old one and takes its place only when it is complete: if anything fails before that, the
     * old one is untouched.
     *
     * @param dir the directory of the database
     * @throws IOException if the database cannot be read or the new one not written; the database is then as it was
     */
    public static Compacted compact(Path dir, CompactListener listener) throws IOException {
        if (!isDatabase(dir)) {
            throw new NoSuchFileException(dir.toString(), null, "not a chess database");
        }
        Path real = dir.toAbsolutePath().normalize();
        Path fresh = real.resolveSibling(real.getFileName() + ".compacting");
        Path old = real.resolveSibling(real.getFileName() + ".before-compacting");
        if (Files.exists(old)) {
            // a compaction that was cut short between its last two steps: someone has to look which of the two is the database
            throw new FileAlreadyExistsException(old.toString(), null, "left over from an earlier compaction");
        }
        deleteTree(fresh); // what an earlier attempt left half written
        long before = size(real);
        int[] newIds;
        int games = 0;
        try {
            try (GameStore from = GameStore.open(real)) {
                ChessDatabase to = new ChessDatabase(GameStore.open(fresh));
                try {
                    HeaderTable t = from.headers();
                    NameDictionary names = from.names(), newNames = to.store.names();
                    newIds = new int[t.count()];
                    for (int id = 0; id < newIds.length; id++) {
                        if ((id & 4095) == 0) {
                            listener.gamesCopied(id, newIds.length);
                        }
                        if (t.deleted(id)) {
                            newIds[id] = -1;
                            continue;
                        }
                        // the record goes over as it is, byte for byte; only the names are numbered anew
                        GameHeader h = t.get(id);
                        GameHeader copy = new GameHeader(
                                newNames.intern(NameDictionary.PLAYER, names.get(NameDictionary.PLAYER, h.whiteId())),
                                newNames.intern(NameDictionary.PLAYER, names.get(NameDictionary.PLAYER, h.blackId())),
                                newNames.intern(NameDictionary.EVENT, names.get(NameDictionary.EVENT, h.eventId())),
                                newNames.intern(NameDictionary.SITE, names.get(NameDictionary.SITE, h.siteId())),
                                h.date(), h.round(), h.whiteElo(), h.blackElo(), h.eco(), h.plyCount(), h.result(), h.flags(),
                                0, 0, h.subround());
                        newIds[id] = to.store.add(copy, from.movesRecord(h));
                        games++;
                    }
                    listener.gamesCopied(newIds.length, newIds.length);
                    to.store.commit();
                    to.liveGames = games;
                    listener.indexingPositions();
                    to.index().refresh();
                } finally {
                    to.close();
                }
            }
        } catch (IOException | RuntimeException e) {
            try {
                deleteTree(fresh);
            } catch (IOException left) {
                e.addSuppressed(left);
            }
            throw e;
        }
        long after = size(fresh);
        try {
            Files.move(real, old);
        } catch (IOException | RuntimeException e) {
            try {
                deleteTree(fresh); // the database stays where it is, and nothing beside it
            } catch (IOException left) {
                e.addSuppressed(left);
            }
            throw e;
        }
        try {
            Files.move(fresh, real);
        } catch (IOException | RuntimeException e) {
            try {
                Files.move(old, real); // back to where it was
            } catch (IOException | RuntimeException back) {
                IOException lost = new IOException("The database could not be put back in its place: it is now in " + old, e);
                lost.addSuppressed(back);
                throw lost;
            }
            try {
                deleteTree(fresh);
            } catch (IOException left) {
                e.addSuppressed(left);
            }
            throw e;
        }
        try {
            deleteTree(old);
        } catch (IOException e) {
            // the new database is in place; what is left of the old one is in nobody's way
        }
        return new Compacted(games, newIds.length - games, before, after, newIds);
    }

    private static long size(Path dir) throws IOException {
        try (Stream<Path> files = Files.walk(dir)) {
            return files.filter(Files::isRegularFile).mapToLong(f -> f.toFile().length()).sum();
        }
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path f : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(f);
            }
        }
    }

    private PositionIndex index() throws IOException {
        if (index == null) {
            index = PositionIndex.open(store);
        }
        return index;
    }

    private int checkId(int id) {
        if (id < 0 || id >= store.count()) {
            throw new IndexOutOfBoundsException("No game with id " + id);
        }
        return id;
    }

    private void checkOpen() {
        if (closed) {
            throw new IllegalStateException("Database is closed");
        }
    }

    /** Saves everything and releases the files. Closing twice is harmless. */
    @Override
    public synchronized void close() throws IOException {
        if (!closed) {
            closed = true;
            store.close();
        }
    }
}

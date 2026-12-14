package cz.technecium.openchessdb.db.store;

import cz.technecium.openchessdb.db.pgn.PgnGame;
import cz.technecium.openchessdb.db.pgn.PgnReader;
import cz.technecium.openchessdb.db.pgn.PgnSplitter;
import cz.technecium.openchessdb.db.util.Ordered;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.LongConsumer;

/**
 * Imports games from PGN into a {@link GameStore}; games that fail validation are skipped and reported.
 * The calling thread only cuts the text into chunks of whole games; parsing and move validation
 * run on all cores, and games are stored in file order.
 */
public final class PgnImporter {
    private static final int MAX_ERRORS_KEPT = cz.technecium.openchessdb.db.ImportResult.ERRORS_AT_MOST;

    private PgnImporter() {}

    public static final class Stats {
        public long imported;
        public long rejected;
        /** Imported games in which a variation was cut short at an illegal move. */
        public long truncatedVariations;
        /** Of those, the games where the line was cut at a null move. */
        public long nullMoves;
        /** Which games those are and where they were cut, see {@link cz.technecium.openchessdb.db.ImportResult#cutGames}. */
        public final List<String> cutGames = new ArrayList<>();
        /** The first rejection reasons, each prefixed with the source line of the game. */
        public final List<String> errors = new ArrayList<>();
        /** How many games were rejected for which reason, see {@link cz.technecium.openchessdb.db.ImportResult#reason}. */
        public final java.util.Map<String, Long> reasons = new java.util.HashMap<>();
    }

    /** Per game: a {@link GameCodec.Prepared}, or the rejection message. */
    private record Batch(List<PgnGame> games, Object[] results) {}

    /** Imports from a reader over the PGN text; closing the reader is up to the caller. */
    public static Stats run(GameStore store, Reader pgn, LongConsumer progress) throws IOException {
        return run(store, new PgnSplitter(pgn), progress);
    }

    /**
     * @param progress called with the number of games stored or rejected so far, about every 100 000 games; may be null
     */
    public static Stats run(GameStore store, PgnSplitter splitter, LongConsumer progress) throws IOException {
        Stats stats = new Stats();
        long[] done = {0, 0};
        Iterator<Callable<Batch>> tasks = new Iterator<>() {
            private PgnSplitter.Chunk next;
            private boolean started;

            private PgnSplitter.Chunk read() {
                try {
                    return splitter.next();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }

            @Override
            public boolean hasNext() {
                if (!started) { // not in the constructor: a read error must surface inside run()'s try
                    started = true;
                    next = read();
                }
                return next != null;
            }

            @Override
            public Callable<Batch> next() {
                PgnSplitter.Chunk chunk = next;
                next = read();
                return () -> validate(chunk);
            }
        };
        try {
            Ordered.run(tasks, Ordered.defaultPending(), batch -> {
                for (int i = 0; i < batch.games.size(); i++) {
                    PgnGame g = batch.games.get(i);
                    if (batch.results[i] instanceof GameCodec.Prepared p) {
                        int id = store.add(p.header(store.names()), p.movesRecord());
                        stats.imported++;
                        if (p.cut() != null) {
                            stats.truncatedVariations++;
                            if (p.cutAtNullMove()) {
                                stats.nullMoves++;
                            }
                            if (stats.cutGames.size() < cz.technecium.openchessdb.db.ImportResult.CUT_GAMES_AT_MOST) {
                                stats.cutGames.add("game " + (id + 1) + ": " + p.white() + " \u2013 " + p.black() + ": " + p.cut());
                            }
                        }
                    } else {
                        stats.rejected++;
                        cz.technecium.openchessdb.db.ImportResult.count(stats.reasons, String.valueOf(batch.results[i]));
                        if (stats.errors.size() < MAX_ERRORS_KEPT) {
                            stats.errors.add("line " + g.line + ": " + batch.results[i]);
                        }
                    }
                }
                done[0] += batch.games.size();
                if (progress != null && done[0] / 100_000 != done[1]) {
                    done[1] = done[0] / 100_000;
                    progress.accept(done[0]);
                }
            });
        } catch (UncheckedIOException e) {
            throw e.getCause();
        }
        store.commit();
        return stats;
    }

    private static Batch validate(PgnSplitter.Chunk chunk) throws IOException {
        List<PgnGame> games = new ArrayList<>();
        PgnReader reader = new PgnReader(chunk.text(), chunk.length(), chunk.firstLine());
        for (PgnGame g; (g = reader.next()) != null; ) {
            games.add(g);
        }
        GameCodec.Scratch scratch = new GameCodec.Scratch();
        Object[] results = new Object[games.size()];
        for (int i = 0; i < results.length; i++) {
            try {
                results[i] = GameCodec.prepare(games.get(i), scratch);
            } catch (GameFormatException | IllegalArgumentException e) {
                results[i] = String.valueOf(e.getMessage());
            }
        }
        return new Batch(games, results);
    }
}

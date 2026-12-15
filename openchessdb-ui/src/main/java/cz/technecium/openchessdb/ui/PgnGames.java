package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.db.InvalidGameException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Turns games that come as PGN text into games to show, one after the other, for as long as they
 * keep coming. The database library does that; a database of its own, in the directory for
 * temporary files, is what it does it in.
 */
final class PgnGames implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(PgnGames.class);
    /** The database is begun anew after so many games: nothing in it is needed once it was read. */
    private static final int MOST = 2000;
    private Path dir;
    private ChessDatabase db;
    private int read;
    private boolean closed;

    /** The game the text holds; null if it holds none that can be shown, or this was closed. */
    synchronized Game read(String pgn) {
        if (closed) {
            return null;
        }
        try {
            if (db != null && read >= MOST) {
                discard();
            }
            if (db == null) {
                dir = Files.createTempDirectory("openchessdb-games");
                db = ChessDatabase.create(dir.resolve("games." + ChessDatabase.FILE_EXTENSION));
                read = 0;
            }
            read++;
            return db.game(db.addGame(pgn));
        } catch (InvalidGameException e) {
            LOG.info("A game that came as PGN is not shown: {}", e.getMessage());
            return null;
        } catch (IOException | RuntimeException e) {
            LOG.warn("A game that came as PGN could not be read", e);
            return null;
        }
    }

    @Override
    public synchronized void close() {
        closed = true;
        discard();
    }

    private void discard() {
        try {
            if (db != null) {
                db.close();
            }
        } catch (IOException | RuntimeException e) {
            LOG.warn("The database of the games that came as PGN was not closed", e);
        }
        db = null;
        if (dir != null) {
            try (var files = Files.walk(dir)) {
                for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(p);
                }
            } catch (IOException | RuntimeException e) {
                LOG.warn("{} was not deleted", dir, e);
            }
        }
        dir = null;
    }
}

package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.db.ChessDatabase;
import java.nio.file.Path;

/** One open database: its game list and the search that list shows. */
final class DatabaseTab {
    final ChessDatabase db;
    final GameListPanel games = new GameListPanel();
    /** FEN of the position the game list is restricted to, or null. */
    String searchedPosition;
    /** The conditions of the "Search games" dialog the list is restricted by; its position is {@link #searchedPosition}. */
    GameSearch search = GameSearch.NONE;
    /** The games in which the moves or the theme of {@link #search} were found, when it asks for such; else null. */
    ChessDatabase.PatternGames found;
    /** The games a search was asked to stay within - those listed when it was asked for - or null for all games. */
    int[] within;

    /** Whether the game list is out of the tabs, in a window of its own. */
    boolean detached;
    /** That window; null among the tabs, and where there are no windows (in tests). */
    javax.swing.JFrame window;

    DatabaseTab(ChessDatabase db) {
        this.db = db;
    }

    Path path() {
        return db.path();
    }

    /** What the tab is called, if not by the name of its directory: the database of a source goes by the source. */
    String label;

    String name() {
        return label != null ? label : String.valueOf(db.path().getFileName());
    }

    boolean isAt(Path dir) {
        return same(db.path(), dir);
    }

    /** Whether the two paths lead to one directory. */
    static boolean same(Path a, Path b) {
        return real(a).equals(real(b));
    }

    /** The path with links resolved and in the letter case of the file system, so that one directory has one spelling. */
    private static Path real(Path dir) {
        try {
            return dir.toRealPath();
        } catch (java.io.IOException | RuntimeException e) {
            return dir.toAbsolutePath().normalize(); // it does not exist (any more)
        }
    }
}

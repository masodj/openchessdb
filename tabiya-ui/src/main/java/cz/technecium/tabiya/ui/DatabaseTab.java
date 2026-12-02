package cz.technecium.tabiya.ui;

import cz.technecium.tabiya.db.ChessDatabase;
import java.nio.file.Path;

/** One open database: its game list and the search that list shows. */
final class DatabaseTab {
    final ChessDatabase db;
    final GameListPanel games = new GameListPanel();
    /** FEN of the position the game list is restricted to, or null. */
    String searchedPosition;
    /** The conditions of the "Search games" dialog the list is restricted by; its position is {@link #searchedPosition}. */
    GameSearch search = GameSearch.NONE;

    DatabaseTab(ChessDatabase db) {
        this.db = db;
    }

    Path path() {
        return db.path();
    }

    String name() {
        return String.valueOf(db.path().getFileName());
    }

    boolean isAt(Path dir) {
        return db.path().toAbsolutePath().normalize().equals(dir.toAbsolutePath().normalize());
    }
}

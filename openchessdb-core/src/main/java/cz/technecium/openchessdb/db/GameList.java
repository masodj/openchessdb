package cz.technecium.openchessdb.db;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The result of a search: an ordered list of games, sized for a virtual table. It holds only game
 * ids, so a list of millions of games is cheap; rows are read from the database when asked for.
 *
 * <p>A list is a snapshot. Games added later do not appear in it, and a game deleted later is
 * still listed (and can still be read).
 */
public final class GameList {
    private final ChessDatabase db;
    private final int[] ids;

    GameList(ChessDatabase db, int[] ids) {
        this.db = db;
        this.ids = ids;
    }

    int[] ids() {
        return ids;
    }

    public int size() {
        return ids.length;
    }

    public boolean isEmpty() {
        return ids.length == 0;
    }

    /** The id of the game in the given row. */
    public int id(int row) {
        return ids[row];
    }

    /** The game in the given row. */
    public GameInfo get(int row) throws IOException {
        return db.info(ids[row]);
    }

    /** Up to {@code count} rows starting at {@code firstRow}; fewer at the end of the list. */
    public List<GameInfo> page(int firstRow, int count) throws IOException {
        int end = (int) Math.min(ids.length, (long) firstRow + count);
        List<GameInfo> rows = new ArrayList<>(Math.max(0, end - firstRow));
        for (int row = Math.max(0, firstRow); row < end; row++) {
            rows.add(db.info(ids[row]));
        }
        return rows;
    }

    /** The same games in another order. Names sort case-insensitively; ties keep ascending id order. */
    public GameList sorted(SortBy by, boolean ascending) throws IOException {
        return new GameList(db, db.sort(ids, by, ascending));
    }
}

package cz.technecium.openchessdb.db;

/** Progress of a PGN import. Called on the importing thread; hand over to the UI thread yourself. */
public interface ImportListener {
    /** Called about every 100 000 games with the number of games processed so far. */
    default void gamesProcessed(long count) {}

    /** Called once all games are stored and the position index is being updated. */
    default void indexingPositions() {}

    /** Called while the position index is being updated, with how much of that is done, from 0 to 100. */
    default void indexingProgress(int percent) {}
}

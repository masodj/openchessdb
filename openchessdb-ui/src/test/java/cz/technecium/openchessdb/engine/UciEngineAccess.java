package cz.technecium.openchessdb.engine;

/** Lets tests of other packages reach what {@link UciEngine} keeps to its package. */
public final class UciEngineAccess {
    private UciEngineAccess() {}

    public static boolean isChess960(String fen) {
        return UciEngine.isChess960(fen);
    }
}

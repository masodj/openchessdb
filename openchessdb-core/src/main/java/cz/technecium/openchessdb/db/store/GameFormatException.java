package cz.technecium.openchessdb.db.store;

/** A game that cannot be stored: an illegal or ambiguous move, a bad start position, an oversized field. */
public final class GameFormatException extends Exception {
    public GameFormatException(String message) {
        super(message);
    }
}

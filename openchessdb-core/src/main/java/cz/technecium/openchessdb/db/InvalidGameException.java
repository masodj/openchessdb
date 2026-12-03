package cz.technecium.openchessdb.db;

/** A game that cannot be stored, e.g. because it contains an illegal move. The message says why. */
public final class InvalidGameException extends Exception {
    public InvalidGameException(String message) {
        super(message);
    }
}

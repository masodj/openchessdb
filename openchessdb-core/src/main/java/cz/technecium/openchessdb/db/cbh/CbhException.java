package cz.technecium.openchessdb.db.cbh;

/** A game of a ChessBase database cannot be read: its record is damaged, or uses something this reader does not know. */
public class CbhException extends Exception {
    private static final long serialVersionUID = 1L;

    public CbhException(String message) {
        super(message);
    }
}

package cz.technecium.openchessdb.db;

/** Result of a game as recorded in its PGN Result tag. */
public enum Result {
    UNKNOWN("*"), WHITE_WINS("1-0"), BLACK_WINS("0-1"), DRAW("1/2-1/2");

    private final String pgn;

    Result(String pgn) {
        this.pgn = pgn;
    }

    /** The PGN notation: "1-0", "0-1", "1/2-1/2" or "*". */
    public String pgn() {
        return pgn;
    }

    /** @throws IllegalArgumentException if the text is not one of the four PGN results */
    public static Result fromPgn(String text) {
        for (Result r : values()) {
            if (r.pgn.equals(text)) {
                return r;
            }
        }
        throw new IllegalArgumentException("Unknown result: " + text);
    }

    @Override
    public String toString() {
        return pgn;
    }
}

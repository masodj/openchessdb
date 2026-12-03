package cz.technecium.openchessdb.db.pgn;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One PGN game: tag pairs in file order and the move tree with comments, NAGs and variations. */
public final class PgnGame {
    public final Map<String, String> tags = new LinkedHashMap<>();
    public final PgnLine main = new PgnLine();
    /** Line of the source file where the game starts (1-based), 0 if not read from a file. */
    public int line;

    /** The main line as plain SAN. */
    public List<String> sans() {
        List<String> sans = new ArrayList<>(main.moves.size());
        for (PgnMove m : main.moves) {
            sans.add(m.san);
        }
        return sans;
    }

    /** Appends plain moves to the main line. */
    public void addMoves(String... sans) {
        for (String san : sans) {
            main.moves.add(new PgnMove(san));
        }
    }
}

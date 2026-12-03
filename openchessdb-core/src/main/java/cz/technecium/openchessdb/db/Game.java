package cz.technecium.openchessdb.db;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.pgn.PgnGame;
import cz.technecium.openchessdb.db.pgn.PgnWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/**
 * A complete game, ready to display: its tags and its move tree with comments, variations and the
 * position before and after every move. Immutable.
 */
public final class Game {
    private final GameInfo info;
    private final Map<String, String> tags;
    private final String startFen;
    private final GameLine mainLine;
    private final List<GameMove> moves;
    private final long[] hashes;
    private final PgnGame source;

    Game(GameInfo info, Map<String, String> tags, String startFen, GameLine mainLine, long[] hashes, PgnGame source) {
        this.info = info;
        this.tags = tags;
        this.startFen = startFen;
        this.mainLine = mainLine;
        this.moves = mainLine.moves();
        this.hashes = hashes;
        this.source = source;
    }

    public GameInfo info() {
        return info;
    }

    /** All PGN tags in export order, including those without a column of their own (e.g. "Annotator"). */
    public Map<String, String> tags() {
        return tags;
    }

    /** The position the game starts from; the standard initial position unless the game was set up. */
    public String startFen() {
        return startFen;
    }

    /** The main line with its closing comment; variations hang off its moves. */
    public GameLine mainLine() {
        return mainLine;
    }

    /** The moves of the main line. */
    public List<GameMove> moves() {
        return moves;
    }

    public int plyCount() {
        return moves.size();
    }

    /** The position after the given number of half-moves; 0 is the start position. */
    public String fenAfter(int ply) {
        return ply == 0 ? startFen : moves.get(ply - 1).fenAfter();
    }

    /**
     * After how many half-moves the given position first occurs (0 = the start position), or -1 if
     * it does not. Use it to jump to the position a search was made for.
     *
     * @throws IllegalArgumentException if the FEN is not a valid position
     */
    public int plyOfPosition(String fen) {
        long hash = Board.fromFen(fen).hash();
        for (int ply = 0; ply < hashes.length; ply++) {
            if (hashes[ply] == hash) {
                return ply;
            }
        }
        return -1;
    }

    /** The game as PGN text, with comments, annotation glyphs and variations. */
    public String pgn() {
        StringBuilder sb = new StringBuilder();
        try {
            PgnWriter.write(source, sb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return sb.toString();
    }
}

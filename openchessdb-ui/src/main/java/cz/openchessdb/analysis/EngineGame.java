package cz.openchessdb.analysis;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.engine.EngineLine;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Two engines play a position out against each other: one has White, one Black, and they move
 * in turn until the game is over by the rules, or long enough, or stopped.
 */
public final class EngineGame {
    /** How a game of two engines ended. */
    public enum End { MATE, STALEMATE, REPETITION, FIFTY_MOVES, MATERIAL, LENGTH, STOPPED, WHITE_WINNING, BLACK_WINNING }

    /**
     * Whether the engine that just moved sees the game as decided: an advantage of that many pawns
     * for either side, or a mate.
     *
     * @return 1 if the side that moved is the one winning, -1 if the other one is, 0 if the game is open
     */
    public static int decided(EngineLine line, double pawns) {
        if (line.mate() != null) {
            return line.mate() > 0 ? 1 : -1;
        }
        if (line.cp() == null || Math.abs(line.cp()) < Math.round(pawns * 100)) {
            return 0;
        }
        return line.cp() > 0 ? 1 : -1;
    }

    /** The one who moves for a side: gives the line it would play, its first move being the move. */
    public interface Player {
        EngineLine move(Board position) throws IOException, InterruptedException;
    }

    /** Hears every move as it is played; false from it stops the game. */
    public interface Listener {
        boolean played(int move, EngineLine line);
    }

    private EngineGame() {}

    /**
     * Plays the position out. The thread's interruption stops it, as an {@link InterruptedException}.
     *
     * @param longest the number of half-moves after which the game is given up as long enough
     * @throws IOException if an engine fails, or gives a move that cannot be played
     */
    public static End play(Board start, Player white, Player black, Listener listener, int longest) throws IOException, InterruptedException {
        Board board = start.copy();
        Map<String, Integer> seen = new HashMap<>();
        for (int played = 0;; played++) {
            String[] fen = board.toFen().split(" ");
            if (board.legalMoves(new int[Board.MAX_MOVES]) == 0) {
                return board.inCheck() ? End.MATE : End.STALEMATE;
            }
            if (seen.merge(fen[0] + " " + fen[1] + " " + fen[2] + " " + fen[3], 1, Integer::sum) >= 3) {
                return End.REPETITION;
            }
            if (fen.length > 4 && fen[4].matches("\\d+") && Integer.parseInt(fen[4]) >= 100) {
                return End.FIFTY_MOVES;
            }
            if (bare(fen[0])) {
                return End.MATERIAL;
            }
            if (played >= longest) {
                return End.LENGTH;
            }
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            EngineLine line = (board.whiteToMove() ? white : black).move(board);
            List<Integer> moves = line == null ? List.of() : Annotator.moves(board, line.moves());
            if (moves.isEmpty()) {
                throw new IOException("The engine gave no move that can be played in " + board.toFen());
            }
            board.make(moves.get(0));
            if (!listener.played(moves.get(0), line)) {
                return End.STOPPED;
            }
        }
    }

    /** Whether neither side has what it takes to mate: the kings alone, or with one knight or bishop between them. */
    private static boolean bare(String pieces) {
        int minor = 0;
        for (char c : pieces.toCharArray()) {
            switch (Character.toLowerCase(c)) {
                case 'p', 'r', 'q' -> {
                    return false;
                }
                case 'n', 'b' -> minor++;
                default -> { }
            }
        }
        return minor <= 1;
    }
}

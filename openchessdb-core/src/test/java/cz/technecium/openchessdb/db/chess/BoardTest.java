package cz.technecium.openchessdb.db.chess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BoardTest {

    /** Reference node counts from the Chess Programming Wiki perft results. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1; 4; 197281",
            "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1; 3; 97862",
            "8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1; 4; 43238",
            "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1; 3; 9467",
            "rnbq1k1r/pp1Pbppp/2p5/8/2B5/8/PPP1NnPP/RNBQK2R w KQ - 1 8; 3; 62379",
    })
    void perft(String fen, int depth, long expected) {
        assertEquals(expected, perft(Board.fromFen(fen), depth));
    }

    private static long perft(Board b, int depth) {
        int[] moves = new int[Board.MAX_MOVES];
        int n = b.legalMoves(moves);
        if (depth == 1) {
            return n;
        }
        long total = 0;
        for (int i = 0; i < n; i++) {
            Board c = b.copy();
            c.make(moves[i]);
            total += perft(c, depth - 1);
        }
        return total;
    }

    @Test
    void legalMovesAreInCanonicalOrder() {
        Board b = Board.fromFen("r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq - 0 1");
        int[] moves = new int[Board.MAX_MOVES];
        int n = b.legalMoves(moves);
        assertTrue(n > 1);
        for (int i = 1; i < n; i++) {
            assertTrue(moves[i - 1] < moves[i], "moves must ascend by (from, to, promotion)");
        }
    }

    @Test
    void theMovesUpToOneAreTheFirstOfAllMoves() {
        // a position with promotions, taking in passing, castling, a pinned piece; one in check; a mate
        for (String fen : new String[] {Board.START_FEN, "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq - 0 1",
                "r3k2r/Pppp1ppp/1b3nbN/nP6/BBP1P3/q4N2/Pp1P2PP/R2Q1RK1 w kq - 0 1", "8/2p5/3p4/KP5r/1R3pPk/8/4P3/8 b - g3 0 1",
                "4k3/8/8/8/8/8/4r3/4K2R w K - 0 1", "R5k1/5ppp/8/8/8/8/8/6K1 b - - 0 1"}) {
            Board board = Board.fromFen(fen);
            int[] all = new int[Board.MAX_MOVES], some = new int[Board.MAX_MOVES];
            int count = board.legalMoves(all);
            for (int at = 0; at < count; at++) {
                int written = board.legalMoves(some, at);
                assertTrue(written > at && written <= count, fen + " " + at);
                assertEquals(all[at], some[at], fen + " " + at);
                for (int k = 0; k < written; k++) {
                    assertEquals(all[k], some[k], "the moves before it are the same");
                }
            }
            // a place that no move has: all moves are written, and their number says so
            assertEquals(count, board.legalMoves(some, count), fen);
            assertEquals(count, board.legalMoves(some, 254), fen);
        }
    }

    @Test
    void fenRoundTrip() {
        String fen = "r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R b KQkq e3 0 1";
        assertEquals(fen, Board.fromFen(fen).toFen());
        assertEquals(Board.START_FEN, Board.start().toFen());
    }

    @Test
    void rejectsUnplayableFen() {
        assertThrows(IllegalArgumentException.class, () -> Board.fromFen("8/8/8/8/8/8/8/K7 w - - 0 1"));
        assertThrows(IllegalArgumentException.class, () -> Board.fromFen("k7/8/8/8/8/8/8/K6R x - - 0 1"));
        // black is in check but it is white's move
        assertThrows(IllegalArgumentException.class, () -> Board.fromFen("k6R/8/8/8/8/8/8/K7 w - - 0 1"));
    }
}

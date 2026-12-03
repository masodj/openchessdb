package cz.technecium.openchessdb.db.chess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SanTest {
    private final int[] legal = new int[Board.MAX_MOVES];

    private int parse(Board b, String san) {
        return San.parse(b, san, legal, b.legalMoves(legal));
    }

    private String roundTrip(Board b, String san) {
        int n = b.legalMoves(legal);
        int m = San.parse(b, san, legal, n);
        assertTrue(m >= 0, "not a legal move: " + san);
        return San.format(b, m, legal, n);
    }

    private Board play(String... sans) {
        Board b = Board.start();
        for (String san : sans) {
            int m = parse(b, san);
            assertTrue(m >= 0, "not a legal move: " + san);
            b.make(m);
        }
        return b;
    }

    @Test
    void enPassant() {
        Board b = play("e4", "a6", "e5", "d5");
        assertEquals("exd6", roundTrip(b, "exd6"));
        b.make(parse(b, "exd6"));
        assertEquals(0, b.pieceAt(35), "the captured pawn on d5 is gone");
    }

    @Test
    void castlingBothNotations() {
        Board b = Board.fromFen("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1");
        assertEquals("O-O", roundTrip(b, "0-0"));
        assertEquals("O-O-O", roundTrip(b, "O-O-O"));
    }

    @Test
    void promotionVariantsAndCheck() {
        Board b = Board.fromFen("8/P7/8/8/8/8/k7/7K w - - 0 1");
        assertEquals("a8=Q+", roundTrip(b, "a8=Q"));
        assertEquals("a8=Q+", roundTrip(b, "a8Q+"));
        assertEquals("a8=N", roundTrip(b, "a8=N"));
        assertEquals(-1, parse(b, "a8"), "promotion piece is required");
    }

    @Test
    void disambiguation() {
        // knights on b1 and f3 can both reach d2
        Board b = play("Nf3", "a6", "d3", "a5");
        assertEquals(-1, parse(b, "Nd2"), "ambiguous");
        assertEquals("Nbd2", roundTrip(b, "Nbd2"));
        assertEquals("Nfd2", roundTrip(b, "Nf3d2"));

        // rooks on a1 and a5 share a file: rank is needed
        Board r = Board.fromFen("4k3/8/8/R7/8/8/8/R3K3 w - - 0 1");
        assertEquals("R1a3", roundTrip(r, "R1a3"));

        // a pinned piece does not count as a candidate
        Board p = Board.fromFen("4k3/8/8/8/1b6/2N5/8/4K1N1 w - - 0 1");
        assertEquals("Ne2", roundTrip(p, "Ne2"));
    }

    @Test
    void mate() {
        Board b = play("f3", "e5", "g4");
        assertEquals("Qh4#", roundTrip(b, "Qh4"));
    }

    @Test
    void rejectsGarbage() {
        Board b = Board.start();
        assertEquals(-1, parse(b, "e5"));
        assertEquals(-1, parse(b, "--"));
        assertEquals(-1, parse(b, "Zz9"));
        assertEquals(-1, parse(b, "O-O"));
    }
}

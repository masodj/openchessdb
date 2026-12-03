package cz.technecium.openchessdb.db.chess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class Chess960Test {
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

    /** Reference node counts of the Chess960 perft suite that engines are tested with. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "bqnb1rkr/pp3ppp/3ppn2/2p5/5P2/P2P4/NPP1P1PP/BQ1BNRKR w HFhf - 2 9; 21; 528; 12189; 326672",
            "2nnrbkr/p1qppppp/8/1ppb4/6PP/3PP3/PPP2P2/BQNNRBKR w HEhe - 1 9; 21; 807; 18002; 667366",
            "b1q1rrkb/pppppppp/3nn3/8/P7/1PPP4/4PPPP/BQNNRKRB w GE - 1 9; 20; 479; 10471; 273318",
    })
    void perft(String fen, long d1, long d2, long d3, long d4) {
        Board b = Board.fromFen(fen);
        assertTrue(b.isChess960());
        assertEquals(fen, b.toFen());
        assertEquals(d1, perft(b, 1));
        assertEquals(d2, perft(b, 2));
        assertEquals(d3, perft(b, 3));
        assertEquals(d4, perft(b, 4));
    }

    @Test
    void startPositionsByNumber() {
        assertEquals("RNBQKBNR", Chess960.firstRank(518));
        assertEquals("BBQNNRKR", Chess960.firstRank(0));
        assertEquals("RKRNNQBB", Chess960.firstRank(959));
        assertEquals(Board.START_FEN, Chess960.startFen(Chess960.STANDARD));
        assertFalse(Chess960.start(Chess960.STANDARD).isChess960(), "the standard position is played by the standard rules");
        Set<String> seen = new HashSet<>();
        for (int n = 0; n < Chess960.POSITIONS; n++) {
            String rank = Chess960.firstRank(n);
            assertTrue(seen.add(rank), "twice: " + rank);
            int king = rank.indexOf('K'), b1 = rank.indexOf('B'), b2 = rank.lastIndexOf('B');
            assertTrue(rank.indexOf('R') < king && king < rank.lastIndexOf('R'), "the king between the rooks: " + rank);
            assertTrue((b1 + b2) % 2 == 1, "bishops on squares of both colours: " + rank);
            Board board = Chess960.start(n);
            assertEquals(n, Chess960.numberOf(board), rank);
            // 16 pawn moves, the knights' moves (a knight in the corner has one) and castling at once
            // where king and rook only change places: short with Kf1 and Rg1, long with Rc1 and Kd1
            int knights = 0;
            for (int f = 0; f < 8; f++) {
                knights += rank.charAt(f) != 'N' ? 0 : f == 0 || f == 7 ? 1 : 2;
            }
            assertEquals(16 + knights + (rank.startsWith("KR", 5) ? 1 : 0) + (rank.startsWith("RK", 2) ? 1 : 0), board.legalMoves(new int[Board.MAX_MOVES]), rank);
        }
        assertEquals("bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/BBQNNRKR w HFhf - 0 1", Chess960.startFen(0));
    }

    @Test
    void castlingRightsAreReadInEveryNotation() {
        String placement = "bbqnnrkr/pppppppp/8/8/8/8/PPPPPPPP/BBQNNRKR w ";
        Board byFiles = Board.fromFen(placement + "HFhf - 0 1");
        assertTrue(byFiles.isChess960());
        assertEquals(15, byFiles.castling());
        // KQkq is understood only when told that the game is Chess960 ...
        assertEquals(byFiles.toFen(), Board.fromFen(placement + "KQkq - 0 1", true).toFen());
        assertEquals(byFiles.hash(), Board.fromFen(placement + "KQkq - 0 1", true).hash());
        // ... and by the rules of standard chess these rights do not exist
        assertEquals(0, Board.fromFen(placement + "KQkq - 0 1").castling());
        assertFalse(Board.fromFen(placement + "KQkq - 0 1").isChess960());
        // a standard position stays one, also when told otherwise, and is written as ever
        Board standard = Board.fromFen(Board.START_FEN, true);
        assertFalse(standard.isChess960());
        assertEquals(Board.START_FEN, standard.toFen());
        assertEquals(Board.START_FEN, Board.fromFen("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1").toFen());
    }

    private static int move(Board b, String san) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = b.legalMoves(legal);
        int m = San.parse(b, san, legal, n);
        assertTrue(m >= 0, san + " in " + b.toFen());
        assertEquals(san, San.format(b, m, legal, n));
        return m;
    }

    @Test
    void castlingPutsKingAndRookWhereStandardChessDoes() {
        // the king on b1 and the rooks on a1 and h1: long castling moves the king one square, short five
        Board b = Board.fromFen("4k3/8/8/8/8/8/8/RK5R w HA - 0 1");
        int shortCastle = move(b, "O-O");
        assertTrue(b.isCastling(shortCastle));
        assertEquals("b1h1", Move.uci(shortCastle), "written as the king taking its rook");
        assertEquals(6, Board.castlingKingTarget(shortCastle));
        Board after = b.copy();
        after.make(shortCastle);
        assertEquals("4k3/8/8/8/8/8/8/R4RK1 b - - 1 1", after.toFen());
        after = b.copy();
        after.make(move(b, "O-O-O"));
        assertEquals("4k3/8/8/8/8/8/8/2KR3R b - - 1 1", after.toFen());

        // the king already on g1: only the rook moves
        b = Board.fromFen("4k3/8/8/8/8/8/8/6KR w H - 0 1");
        after = b.copy();
        after.make(move(b, "O-O"));
        assertEquals("4k3/8/8/8/8/8/8/5RK1 b - - 1 1", after.toFen());

        // king and rook change places
        b = Board.fromFen("4k3/8/8/8/8/8/8/5KR1 w G - 0 1");
        after = b.copy();
        after.make(move(b, "O-O"));
        assertEquals("4k3/8/8/8/8/8/8/5RK1 b - - 1 1", after.toFen());
    }

    private static boolean canCastle(String fen, String san) {
        Board b = Board.fromFen(fen);
        int[] legal = new int[Board.MAX_MOVES];
        return San.parse(b, san, legal, b.legalMoves(legal)) >= 0;
    }

    @Test
    void castlingNeedsFreeAndSafeSquares() {
        assertTrue(canCastle("4k3/8/8/8/8/8/8/RK5R w HA - 0 1", "O-O"));
        assertFalse(canCastle("4k3/8/8/8/8/8/8/RK2N2R w HA - 0 1", "O-O"), "a piece in the king's way");
        assertFalse(canCastle("4k3/8/8/8/8/8/8/RKN4R w HA - 0 1", "O-O-O"), "a piece on the king's square to be");
        assertFalse(canCastle("4k3/8/8/8/8/8/8/RK1N3R w HA - 0 1", "O-O-O"), "a piece on the rook's square to be");
        assertFalse(canCastle("4kr2/8/8/8/8/8/8/RK5R w HA - 0 1", "O-O"), "the king would pass an attacked square");
        assertTrue(canCastle("4kr2/8/8/8/8/8/8/RK5R w HA - 0 1", "O-O-O"));
        assertFalse(canCastle("1r2k3/8/8/8/8/8/8/RK5R w HA - 0 1", "O-O"), "in check");
        // the rook that leaves b1 uncovers the king on c1 to the rook on a1
        assertFalse(canCastle("4k3/8/8/8/8/8/8/rR2K3 w B - 0 1", "O-O-O"));
        assertTrue(canCastle("4k3/8/8/8/8/8/8/1R2K3 w B - 0 1", "O-O-O"));

        // the rights go with the king's move and with the move or the capture of the rook they belong to
        Board b = Board.fromFen("1r2k3/8/8/8/8/8/8/1RK3R1 b GB - 0 1");
        b.make(move(b, "Rxb1+"));
        assertEquals("4k3/8/8/8/8/8/8/1rK3R1 w G - 0 2", b.toFen());
        b.make(move(b, "Kxb1"));
        assertEquals("4k3/8/8/8/8/8/8/1K4R1 b - - 0 2", b.toFen());
    }

    @Test
    void variantNames() {
        for (String name : new String[] {"Chess960", "chess 960", "Fischerandom", "Fischer Random", "FRC", "Chess960 (Fischer Random)",
                "Fischer Random Chess", "Freestyle Chess", "960"}) {
            assertTrue(Chess960.isVariant(name), name);
        }
        for (String name : new String[] {null, "", "Standard", "From Position", "Crazyhouse", "Crazyhouse960", "Atomic 960"}) {
            assertFalse(Chess960.isVariant(name), String.valueOf(name));
        }
    }
}

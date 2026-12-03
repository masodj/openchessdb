package cz.technecium.openchessdb.db.chess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HashTest {

    /** Test vectors published with the Polyglot book format. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1; 463b96181691fc9c",
            "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1; 823c9b50fd114196",
            "rnbqkbnr/ppp1pppp/8/3p4/4P3/8/PPPP1PPP/RNBQKBNR w KQkq d6 0 2; 0756b94461c50fb0",
            "rnbqkbnr/ppp1pppp/8/3pP3/8/8/PPPP1PPP/RNBQKBNR b KQkq - 0 2; 662fafb965db29d4",
            "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPP1PPP/RNBQKBNR w KQkq f6 0 3; 22a48b5a8e47ff78",
            "rnbqkbnr/ppp1p1pp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR b kq - 0 3; 652a607ca3f242c1",
            "rnbq1bnr/ppp1pkpp/8/3pPp2/8/8/PPPPKPPP/RNBQ1BNR w - - 0 4; 00fdd303c946bdd9",
            "rnbqkbnr/p1pppppp/8/8/PpP4P/8/1P1PPPP1/RNBQKBNR b KQkq c3 0 3; 3c8123ea7b067637",
            "rnbqkbnr/p1pppppp/8/8/P6P/R1p5/1P1PPPP1/1NBQKBNR b Kkq - 0 4; 5c3f9b829b279560",
    })
    void polyglotKeys(String fen, String key) {
        assertEquals(key, String.format("%016x", Board.fromFen(fen).hash()));
    }

    @Test
    void incrementalHashMatchesHashFromFen() {
        int[] legal = new int[Board.MAX_MOVES];
        java.util.Random random = new java.util.Random(7);
        for (int game = 0; game < 200; game++) {
            Board b = Board.start();
            for (int ply = 0; ply < 150; ply++) {
                int n = b.legalMoves(legal);
                if (n == 0) break;
                b.make(legal[random.nextInt(n)]);
                assertEquals(Board.fromFen(b.toFen()).hash(), b.hash(), b.toFen());
            }
        }
    }

    @Test
    void enPassantCountsOnlyWhenCapturable() {
        Board withRight = Board.fromFen("4k3/8/8/8/3pP3/8/8/4K3 b - e3 0 1");
        Board without = Board.fromFen("4k3/8/8/8/3pP3/8/8/4K3 b - - 0 1");
        assertTrue(withRight.hash() != without.hash());
        // no black pawn next to e4: the e3 square in the FEN makes no difference
        assertEquals(Board.fromFen("4k3/8/8/8/4P3/8/8/4K3 b - - 0 1").hash(),
                Board.fromFen("4k3/8/8/8/4P3/8/8/4K3 b - e3 0 1").hash());
    }
}

package cz.openchessdb.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.engine.FakeEngine;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import org.junit.jupiter.api.Test;

class EngineGameTest {
    private static EngineGame.Player playing(String... moves) {
        Iterator<String> next = List.of(moves).iterator();
        return position -> new EngineLine(1, 10, 0, null, List.of(next.next()), 1, 1);
    }

    @Test
    void twoEnginesMoveInTurnUntilTheGameIsOver() throws Exception {
        List<Boolean> sides = new ArrayList<>();
        Board at = Board.start();
        EngineGame.End end = EngineGame.play(at, playing("f2f3", "g2g4"), playing("e7e5", "d8h4"), (move, line) -> {
            sides.add(at.whiteToMove());
            at.make(move);
            return true;
        }, 100);
        assertEquals(EngineGame.End.MATE, end);
        assertEquals(List.of(true, false, true, false), sides, "White, Black, White, Black");
        assertTrue(at.inCheck());

        // from a position with Black to move, Black begins
        Board black = Board.fromFen("rnbqkbnr/pppp1ppp/8/4p3/6P1/5P2/PPPPP2P/RNBQKBNR b KQkq - 0 2");
        assertEquals(EngineGame.End.MATE, EngineGame.play(black, playing(), playing("d8h4"), (move, line) -> true, 100));
    }

    @Test
    void aGameEndsByTheRulesOfTheDrawOrIsStopped() throws Exception {
        String[] there = {"g1f3", "f3g1", "g1f3", "f3g1", "g1f3"}, back = {"g8f6", "f6g8", "g8f6", "f6g8", "g8f6"};
        assertEquals(EngineGame.End.REPETITION, EngineGame.play(Board.start(), playing(there), playing(back), (move, line) -> true, 100));
        assertEquals(EngineGame.End.MATERIAL,
                EngineGame.play(Board.fromFen("8/8/4k3/8/8/3KB3/8/8 w - - 0 1"), playing(), playing(), (move, line) -> true, 100));
        assertEquals(EngineGame.End.STALEMATE,
                EngineGame.play(Board.fromFen("7k/5Q2/6K1/8/8/8/8/8 b - - 0 1"), playing(), playing(), (move, line) -> true, 100));
        assertEquals(EngineGame.End.FIFTY_MOVES,
                EngineGame.play(Board.fromFen("7k/8/8/8/8/8/R7/K7 w - - 100 80"), playing(), playing(), (move, line) -> true, 100));
        assertEquals(EngineGame.End.LENGTH, EngineGame.play(Board.start(), playing("e2e4"), playing("e7e5"), (move, line) -> true, 2));
        int[] heard = {0};
        assertEquals(EngineGame.End.STOPPED, EngineGame.play(Board.start(), playing("e2e4"), playing("e7e5"), (move, line) -> ++heard[0] < 2, 100));
        assertEquals(2, heard[0]);
        assertThrows(IOException.class, () -> EngineGame.play(Board.start(), playing("e2e5"), playing(), (move, line) -> true, 100),
                "a move that cannot be played");
    }

    @Test
    void aGameIsDecidedByAnAdvantageOfEitherSideOrAMate() {
        assertEquals(0, EngineGame.decided(new EngineLine(1, 20, 499, null, List.of("e2e4"), 1, 1), 5));
        assertEquals(1, EngineGame.decided(new EngineLine(1, 20, 500, null, List.of("e2e4"), 1, 1), 5));
        assertEquals(-1, EngineGame.decided(new EngineLine(1, 20, -730, null, List.of("e2e4"), 1, 1), 5), "the one who moved is losing");
        assertEquals(1, EngineGame.decided(new EngineLine(1, 20, null, 4, List.of("e2e4"), 1, 1), 5));
        assertEquals(-1, EngineGame.decided(new EngineLine(1, 20, null, -2, List.of("e2e4"), 1, 1), 5));
    }

    @Test
    void anEngineIsAskedToADepthRatherThanForATime() throws Exception {
        try (EngineEvaluator engine = EngineEvaluator.start(FakeEngine.command(), 1, 16, 50)) {
            long start = System.currentTimeMillis();
            List<EngineLine> lines = engine.evaluate(Board.start(), 1, 3, 60_000);
            assertTrue(lines.get(0).depth() >= 3 || lines.get(0).mate() != null, lines.toString());
            assertTrue(System.currentTimeMillis() - start < 30_000, "it does not wait for the time when the depth is there");
            engine.pause();
            // and two of them play a few moves against each other
            try (EngineEvaluator other = EngineEvaluator.start(FakeEngine.command(), 1, 16, 50)) {
                int[] moves = {0};
                EngineGame.End end = EngineGame.play(Board.start(), p -> engine.evaluate(p, 1, 2, 60_000).get(0),
                        p -> other.evaluate(p, 1).get(0), (move, line) -> ++moves[0] < 4, 100);
                assertEquals(EngineGame.End.STOPPED, end);
                assertEquals(4, moves[0]);
            }
        }
    }
}

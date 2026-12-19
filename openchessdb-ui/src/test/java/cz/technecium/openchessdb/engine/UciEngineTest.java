package cz.technecium.openchessdb.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;

class UciEngineTest {
    private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";

    /** Everything the engine reported, in order. */
    private static class Recorder implements UciEngine.Listener {
        final List<String> fens = new ArrayList<>();
        final List<EngineLine> lines = new ArrayList<>();
        volatile String died;

        @Override
        public synchronized void line(String fen, EngineLine line) {
            fens.add(fen);
            lines.add(line);
        }

        @Override
        public void died(String reason) {
            died = reason;
        }

        synchronized int count() {
            return lines.size();
        }

        synchronized boolean has(String fen, int rank, int minDepth) {
            for (int i = 0; i < lines.size(); i++) {
                if (fens.get(i).equals(fen) && lines.get(i).rank() == rank && lines.get(i).depth() >= minDepth) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void await(BooleanSupplier condition, String what) throws InterruptedException {
        long end = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            assertTrue(System.currentTimeMillis() < end, "timed out waiting for " + what);
            Thread.sleep(10);
        }
    }

    @Test
    void analysesFollowsThePositionAndNeverMixesSearches() throws Exception {
        Recorder r = new Recorder();
        try (UciEngine engine = UciEngine.start(FakeEngine.command(), r)) {
            assertEquals("FakeFish 1.0", engine.name());

            engine.analyse(Board.START_FEN);
            await(() -> r.has(Board.START_FEN, 1, 5), "depth 5 of the start position");
            synchronized (r) {
                EngineLine first = r.lines.get(0);
                assertEquals(1, first.rank());
                assertEquals(1, first.depth());
                assertEquals(30, first.cp());
                assertNull(first.mate());
                assertEquals(List.of("b1a3"), first.moves(), "the fake engine plays the first legal move");
                assertEquals(123456, first.nps());
                EngineLine mate = r.lines.stream().filter(l -> l.depth() == 4).findFirst().orElseThrow();
                assertEquals(3, mate.mate());
                assertNull(mate.cp());
                assertTrue(r.lines.stream().noneMatch(l -> l.depth() == 2), "bounds are not reported as lines");
                assertTrue(r.lines.stream().allMatch(l -> l.rank() == 1));
            }

            // another position, three lines
            engine.setLines(3);
            engine.analyse(AFTER_E4);
            await(() -> r.has(AFTER_E4, 3, 3), "three lines of the second position");
            synchronized (r) {
                assertTrue(r.lines.stream().noneMatch(l -> l.depth() == 99), "stragglers of a stopped search are dropped");
                int firstNew = r.fens.indexOf(AFTER_E4);
                assertTrue(r.fens.subList(firstNew, r.fens.size()).stream().allMatch(AFTER_E4::equals),
                        "once the new search reports, the old one is silent");
                EngineLine third = r.lines.stream().filter(l -> l.rank() == 3).findFirst().orElseThrow();
                assertEquals(-10, third.cp());
                assertEquals("b7b5", third.moves().get(0), "third legal move of Black");
            }

            // rapid switching (holding an arrow key) ends on the last position asked for
            for (int i = 0; i < 30; i++) {
                engine.analyse(i % 2 == 0 ? Board.START_FEN : AFTER_E4);
            }
            String last = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
            engine.analyse(last);
            await(() -> r.has(last, 1, 2), "the last position asked for");

            // stopping silences the engine
            engine.analyse(null);
            Thread.sleep(150);
            int after = r.count();
            Thread.sleep(150);
            assertEquals(after, r.count());
            assertNull(r.died);
        }
        assertNull(r.died, "closing on purpose is not reported as a failure");
    }

    @Test
    void anEngineThatWillNotGoIsKilledWithWhatItStarted(@org.junit.jupiter.api.io.TempDir java.nio.file.Path tmp) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(System.getProperty("os.name", "").toLowerCase().contains("win"), "a shell script");
        // answers like an engine, then ignores "quit" and being told to end, and has a child that works on
        java.nio.file.Path script = tmp.resolve("stubborn.sh");
        java.nio.file.Files.writeString(script, "#!/bin/sh\ntrap '' TERM\n(trap '' TERM; while :; do sleep 1; done) &\n"
                + "echo $! > \"$0.child\"\necho $$ > \"$0.pid\"\necho 'id name Stubborn'\necho uciok\n"
                + "while read line; do :; done\nwhile :; do sleep 1; done\n");
        assertTrue(script.toFile().setExecutable(true));
        UciEngine engine = UciEngine.start(List.of(script.toString()), new Recorder());
        assertEquals("Stubborn", engine.name());
        engine.analyse(Board.start().toFen());
        long self = Long.parseLong(java.nio.file.Files.readString(tmp.resolve("stubborn.sh.pid")).trim());
        long child = Long.parseLong(java.nio.file.Files.readString(tmp.resolve("stubborn.sh.child")).trim());
        assertTrue(ProcessHandle.of(self).isPresent() && ProcessHandle.of(child).isPresent());
        engine.close();
        await(() -> ProcessHandle.of(self).map(p -> !p.isAlive()).orElse(true) && ProcessHandle.of(child).map(p -> !p.isAlive()).orElse(true),
                "the engine and what it started are gone");
    }

    @Test
    void theEngineIsToldItsOptionsAndWhatItSaysOfThemIsPassedOn() throws Exception {
        List<String> said = java.util.Collections.synchronizedList(new ArrayList<>());
        Recorder r = new Recorder() {
            @Override
            public void said(String text) {
                said.add(text);
            }
        };
        List<String> setup = new EngineConfig("Fake", "x", 1, 16, "/tb/wdl", false, List.of("Nonsense = 1", "quit")).setup();
        try (UciEngine engine = UciEngine.start(FakeEngine.command(), 1, 16, setup, r)) {
            await(() -> said.contains("No such option: Nonsense"), "the answers to the options");
            assertTrue(said.contains("Found 0 tablebase files in /tb/wdl"), said.toString());
            assertTrue(said.contains("fifty-move rule false"), said.toString());

            // "quit" went as the name of an option, so the engine is still there, and what it says once it
            // has found a line is its own business
            engine.analyse(Board.START_FEN);
            await(() -> r.has(Board.START_FEN, 1, 3), "analysis after the options");
            int heard = said.size();
            String shuffled = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w HAha - 0 1";
            engine.analyse(shuffled); // it is told of Chess960 first, and the fake engine has a remark on that
            await(() -> r.has(shuffled, 1, 2), "another position");
            assertEquals(heard, said.size());
        }
    }

    @Test
    void reportsAProgramThatIsNoEngine() {
        Recorder r = new Recorder();
        assertThrows(IOException.class, () -> UciEngine.start(List.of("this-program-does-not-exist-xyz"), r));
        String java = ProcessHandle.current().info().command().orElse("java");
        IOException e = assertThrows(IOException.class, () -> UciEngine.start(List.of(java, "-version"), r));
        assertTrue(e.getMessage().contains("UCI"), e.getMessage());
        assertTrue(e.getMessage().toLowerCase().contains("version"), "what the program wrote instead: " + e.getMessage());
    }

    @Test
    void parsesInfoLines() {
        EngineLine l = UciEngine.parseInfo("info depth 22 seldepth 31 multipv 2 score cp -35 wdl 30 900 70 nodes 1234567 nps 987654 "
                + "hashfull 120 tbhits 0 time 1250 pv e7e5 g1f3 b8c6");
        assertNotNull(l);
        assertEquals(2, l.rank());
        assertEquals(22, l.depth());
        assertEquals(-35, l.cp());
        assertEquals(List.of("e7e5", "g1f3", "b8c6"), l.moves());
        assertEquals(1234567, l.nodes());
        assertEquals(-2, UciEngine.parseInfo("info depth 9 score mate -2 pv h7h8").mate());
        assertNull(UciEngine.parseInfo("info string NNUE evaluation using nn-1111cefa1111.nnue"));
        assertNull(UciEngine.parseInfo("info depth 12 currmove e2e4 currmovenumber 1"));
        assertNull(UciEngine.parseInfo("info depth 12 score cp 20 lowerbound nodes 5 pv e2e4"));
        assertNull(UciEngine.parseInfo("info depth x score cp 20 pv e2e4"));
        assertNull(UciEngine.parseInfo("info depth 3 score cp 20"));
    }
}

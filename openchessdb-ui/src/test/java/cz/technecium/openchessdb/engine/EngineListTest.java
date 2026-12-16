package cz.technecium.openchessdb.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class EngineListTest {
    @Test
    void enginesSurviveSavingAndLoading() {
        List<EngineConfig> engines = List.of(new EngineConfig("Stockfish 17", "/opt/homebrew/bin/stockfish", 4, 256),
                new EngineConfig("Lc0\ttabbed", "C:\\Engines\\lc0 0.31\\lc0.exe", 2, 1024));
        List<EngineConfig> back = EngineList.parse(EngineList.format(engines));
        assertEquals(engines.get(0), back.get(0));
        assertEquals(new EngineConfig("Lc0 tabbed", "C:\\Engines\\lc0 0.31\\lc0.exe", 2, 1024), back.get(1));
        assertEquals(List.of(), EngineList.parse(""));
    }

    @Test
    void tablebasesAndFurtherOptionsSurviveToo() {
        EngineConfig engine = new EngineConfig("Stockfish", "/opt/sf", 4, 256, "F:\\345\\wdl;F:\\345\\dtz", false,
                List.of("SyzygyProbeDepth = 4", "setoption name Move Overhead value 100"));
        EngineConfig plain = new EngineConfig("Plain", "/opt/plain", 1, 16, "", true, List.of("Ponder = false"));
        assertEquals(List.of(engine, plain), EngineList.parse(EngineList.format(List.of(engine, plain))));

        // what an earlier version saved: no tablebases, the fifty-move rule holds, nothing more
        EngineConfig old = EngineList.parse("Old\t/opt/old\t2\t64\n").get(0);
        assertEquals(new EngineConfig("Old", "/opt/old", 2, 64), old);
        assertEquals(List.of(), old.setup());
    }

    @Test
    void anEngineIsToldItsTablebasesAndOptionsAsCommands() {
        assertEquals(List.of("setoption name SyzygyPath value /tb/wdl:/tb/dtz", "setoption name Syzygy50MoveRule value false",
                "setoption name SyzygyProbeDepth value 4", "setoption name Clear Hash", "setoption name Move Overhead value 100"),
                new EngineConfig("S", "/s", 1, 16, " /tb/wdl:/tb/dtz ", false, List.of("SyzygyProbeDepth = 4", "# a remark", "Clear Hash",
                        "SetOption  name Move Overhead value 100", "  ", "= 5")).setup());
        // tablebases that keep to the rule need no word about it, and without tablebases there is nothing to switch off
        assertEquals(List.of("setoption name SyzygyPath value /tb"), new EngineConfig("S", "/s", 1, 16, "/tb", true, List.of()).setup());
        assertEquals(List.of(), new EngineConfig("S", "/s", 1, 16, "", false, List.of()).setup());
        // folders as the engine wants them: it takes a space after the separator for a part of the name
        String between = java.io.File.pathSeparator;
        assertEquals("/tb/wdl" + between + "/tb/dtz", EngineConfig.folders(" /tb/wdl" + between + "  /tb/dtz " + between + between));
        assertEquals("", EngineConfig.folders(between + " " + between));
        assertEquals(List.of("setoption name SyzygyPath value /tb/wdl" + between + "/tb/dtz"),
                new EngineConfig("S", "/s", 1, 16, "/tb/wdl" + between + " /tb/dtz", true, List.of()).setup());
        // a list too long for one value of the preferences is cut into pieces that give it back
        String longList = "x".repeat(EngineList.PIECE * 2 + 5);
        assertEquals(List.of(EngineList.PIECE, EngineList.PIECE, 5), EngineList.pieces(longList).stream().map(String::length).toList());
        assertEquals(longList, String.join("", EngineList.pieces(longList)));
        assertEquals(List.of(""), EngineList.pieces(""));
        // a line cannot be anything but an option: this one does not make the engine quit
        assertEquals("setoption name quit", EngineConfig.command("quit"));
        assertEquals("setoption name UCI_Elo value", EngineConfig.command("UCI_Elo ="));
    }

    @Test
    void damagedLinesAreSkippedOrRepaired() {
        List<EngineConfig> engines = EngineList.parse("only a name\nA\t/a\nB\t/b\tmany\t-5\n");
        assertEquals(2, engines.size());
        assertEquals(new EngineConfig("A", "/a", EngineConfig.defaultThreads(), EngineConfig.DEFAULT_HASH_MB), engines.get(0));
        assertEquals(new EngineConfig("B", "/b", EngineConfig.defaultThreads(), 1), engines.get(1));
    }

    @Test
    void anEngineIsNamedAfterItsProgram() {
        assertEquals("Stockfish", EngineList.nameOf("/usr/bin/stockfish"));
        assertEquals("Lc0", EngineList.nameOf("lc0.exe"));
    }
}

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

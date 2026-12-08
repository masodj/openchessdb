package cz.technecium.openchessdb.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.source.SourceUpdates.Entry;
import cz.technecium.openchessdb.source.SourceUpdates.Interval;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SourceUpdatesTest {
    private static final long HOUR = 60L * 60 * 1000, NOW = 1_000 * HOUR;

    @Test
    void sourcesAreDueByTheirIntervals() {
        GameSource atStart = new GameSource(GameSource.Service.LICHESS, "starter");
        GameSource daily = new GameSource(GameSource.Service.CHESS_COM, "daily");
        GameSource weekly = new GameSource(GameSource.Service.TWIC, "0");
        GameSource byHand = new GameSource(GameSource.Service.CHESS_CZ, "3381");
        List<GameSource> sources = List.of(atStart, daily, weekly, byHand);
        Map<String, Entry> entries = new LinkedHashMap<>();
        entries.put(atStart.fileName(), new Entry(Interval.START, NOW - HOUR));
        entries.put(daily.fileName(), new Entry(Interval.DAILY, NOW - 23 * HOUR));
        entries.put(weekly.fileName(), new Entry(Interval.WEEKLY, NOW - 6 * 24 * HOUR));
        entries.put("lichess-removed", new Entry(Interval.START, 0)); // of a source that is not in the list any more

        assertEquals(List.of(atStart), SourceUpdates.due(sources, entries, true, NOW));
        assertEquals(List.of(), SourceUpdates.due(sources, entries, false, NOW), "one for every start is not due while the application runs");
        assertEquals(List.of(daily), SourceUpdates.due(sources, entries, false, NOW + HOUR));
        assertEquals(List.of(atStart, daily, weekly), SourceUpdates.due(sources, entries, true, NOW + 24 * HOUR));

        entries.put(daily.fileName(), new Entry(Interval.DAILY, 0));
        assertEquals(List.of(daily), SourceUpdates.due(sources, entries, false, NOW), "never downloaded yet");
        entries.put(daily.fileName(), new Entry(Interval.DAILY, NOW + 100 * HOUR));
        assertEquals(List.of(daily), SourceUpdates.due(sources, entries, false, NOW), "the clock was put back");
    }

    @Test
    void whatIsSetIsWrittenAndReadBack() {
        Map<String, Entry> entries = new LinkedHashMap<>();
        entries.put("lichess-tester", new Entry(Interval.DAILY, 123456789L));
        entries.put("twic-0", new Entry(Interval.START, 0));
        entries.put("chesscz-3381", new Entry(Interval.NEVER, 5));
        String text = SourceUpdates.format(entries);
        assertEquals("lichess-tester\tdaily\t123456789\ntwic-0\tstart\t0\n", text);
        entries.remove("chesscz-3381");
        assertEquals(entries, SourceUpdates.parse(text));
        assertTrue(SourceUpdates.parse("").isEmpty());
        assertEquals(Map.of("a-b", new Entry(Interval.WEEKLY, 0)), SourceUpdates.parse("a-b\tweekly\tsoon\nc-d\tsometimes\t5\nrubbish\n"));
    }
}

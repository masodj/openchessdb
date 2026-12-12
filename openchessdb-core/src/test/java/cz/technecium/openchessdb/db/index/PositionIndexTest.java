package cz.technecium.openchessdb.db.index;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.San;
import cz.technecium.openchessdb.db.pgn.PgnGame;
import cz.technecium.openchessdb.db.store.GameCodec;
import cz.technecium.openchessdb.db.store.GameFormatException;
import cz.technecium.openchessdb.db.store.GameStore;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PositionIndexTest {
    /** Small limits so that a few hundred games exercise buckets, several segments and compaction. */
    private static final PositionIndex.Config SMALL = new PositionIndex.Config(2000, 3000, 3);

    @TempDir
    Path dir;

    private final Random random = new Random(1);
    /** Brute-force truth: hash -> ids of games containing it. */
    private final Map<Long, TreeSet<Integer>> truth = new HashMap<>();
    private final List<List<Long>> gameHashes = new ArrayList<>();

    private static PgnGame game(String fen, String... sans) {
        PgnGame g = new PgnGame();
        g.tags.put("White", "W");
        g.tags.put("Black", "B");
        if (fen != null) {
            g.tags.put("FEN", fen);
        }
        g.addMoves(sans);
        return g;
    }

    /** Adds a random game (short, so that openings repeat across games) and records its positions. */
    private int addRandomGame(GameStore store) throws IOException, GameFormatException {
        boolean custom = random.nextInt(10) == 0;
        String fen = custom ? "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 0 1" : null;
        Board b = fen != null ? Board.fromFen(fen) : Board.start();
        int[] legal = new int[Board.MAX_MOVES];
        List<String> sans = new ArrayList<>();
        List<Long> hashes = new ArrayList<>();
        hashes.add(b.hash());
        int plies = random.nextInt(40);
        for (int i = 0; i < plies; i++) {
            int n = b.legalMoves(legal);
            if (n == 0) break;
            // few choices early on, so that many games share positions and transpose
            int m = legal[random.nextInt(i < 6 ? Math.min(n, 3) : n)];
            sans.add(San.format(b, m, legal, n));
            b.make(m);
            hashes.add(b.hash());
        }
        GameCodec.Encoded e = GameCodec.encode(game(fen, sans.toArray(String[]::new)), store.names());
        int id = store.add(e.header(), e.movesRecord());
        gameHashes.add(hashes);
        for (long h : hashes) {
            truth.computeIfAbsent(h, k -> new TreeSet<>()).add(id);
        }
        return id;
    }

    private void assertMatchesTruth(PositionIndex index) throws IOException {
        for (Map.Entry<Long, TreeSet<Integer>> e : truth.entrySet()) {
            int[] expected = e.getValue().stream().mapToInt(Integer::intValue).toArray();
            assertArrayEquals(expected, index.lookup(e.getKey()), "hash " + Long.toHexString(e.getKey()));
        }
        assertEquals(0, index.lookup(0x1234567890ABCDEFL).length);
    }

    private void forget(int id) {
        for (long h : gameHashes.get(id)) {
            truth.get(h).remove(id);
        }
    }

    @Test
    void lookupFindsExactlyTheGamesContainingThePosition() throws Exception {
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL);
            for (int i = 0; i < 20; i++) addRandomGame(store);
            assertMatchesTruth(index); // memtable only
            assertEquals(0, index.segmentCount());

            for (int i = 0; i < 400; i++) addRandomGame(store);
            // a large addition tells how far it is: ever more, up to all of it
            List<Integer> told = new ArrayList<>();
            index.refresh(told::add);
            assertTrue(told.size() > 2 && told.get(told.size() - 1) == 100, told.toString());
            for (int i = 1; i < told.size(); i++) {
                assertTrue(told.get(i) > told.get(i - 1), told.toString());
            }
            assertMatchesTruth(index); // one bulk-built segment (several buckets)
            assertEquals(1, index.segmentCount());
            assertTrue(truth.get(Board.start().hash()).size() > 300, "the start position is a long posting list");

            for (int round = 0; round < 2; round++) {
                for (int i = 0; i < 150; i++) addRandomGame(store);
                index.refresh();
                for (int i = 0; i < 10; i++) addRandomGame(store);
                assertMatchesTruth(index); // segments plus memtable
            }
            assertTrue(index.segmentCount() > 1);

            store.delete(3);
            store.delete(450);
            forget(3);
            forget(450);
            assertMatchesTruth(index); // deleted games are filtered
            index.compact();
            assertEquals(1, index.segmentCount());
            assertMatchesTruth(index);
        }
        // reopened: segments from disk, the tail replayed into the memtable
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL);
            assertMatchesTruth(index);
            index.rebuild();
            assertEquals(1, index.segmentCount());
            assertMatchesTruth(index);
            try (var files = Files.list(dir.resolve("pos"))) {
                assertEquals(2, files.count(), "state file and one segment, no temp files left");
            }
        }
    }

    @Test
    void compactionKicksInWhenSegmentsPileUp() throws Exception {
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL);
            for (int round = 0; round < 6; round++) {
                for (int i = 0; i < 150; i++) addRandomGame(store);
                index.refresh();
                assertTrue(index.segmentCount() <= SMALL.maxSegments());
            }
            assertMatchesTruth(index);
        }
    }

    @Test
    void transpositionsAndPositionDetails() throws Exception {
        try (GameStore store = GameStore.open(dir)) {
            for (PgnGame g : List.of(
                    game(null, "e4", "e5", "Nf3", "Nc6"),
                    game(null, "Nf3", "Nc6", "e4", "e5"), // transposes into game 0
                    game(null, "e4", "c5"),
                    game("r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq - 2 3", "Bb5"))) {
                GameCodec.Encoded e = GameCodec.encode(g, store.names());
                store.add(e.header(), e.movesRecord());
            }
            PositionIndex index = PositionIndex.open(store);
            String afterNc6 = "r1bqkbnr/pppp1ppp/2n5/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R w KQkq -";
            assertArrayEquals(new int[] {0, 1, 3}, index.lookup(Board.fromFen(afterNc6).hash()));
            assertArrayEquals(new int[] {0, 1, 2}, index.lookup(Board.start().hash()));
            // same placement, other side to move / other castling rights: a different position
            assertEquals(0, index.lookup(Board.fromFen(afterNc6.replace(" w ", " b ")).hash()).length);
            assertEquals(0, index.lookup(Board.fromFen(afterNc6.replace("KQkq", "KQk")).hash()).length);
            // after 1.e4 there is no black pawn that could capture: "e3" in the query changes nothing
            assertArrayEquals(new int[] {0, 2}, index.lookup(
                    Board.fromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq e3 0 1").hash()));
        }
    }

    @Test
    void segmentRoundTripWithListsSpanningBlocks() throws Exception {
        Path file = dir.resolve("seg");
        Map<Long, List<Integer>> expected = new java.util.TreeMap<>(Long::compareUnsigned);
        long[] hashes = {0L, 5L, 6L, 0x7FFFFFFFFFFFFFFFL, 0x8000000000000000L, 0xFFFFFFFFFFFFFFF0L, -1L};
        int[] sizes = {1, 4096, 4097, 20000, 3, 9000, 1};
        try (SegmentWriter w = new SegmentWriter(file)) {
            for (int k = 0; k < hashes.length; k++) {
                List<Integer> ids = new ArrayList<>();
                int id = random.nextInt(5);
                for (int i = 0; i < sizes[k]; i++) {
                    ids.add(id);
                    w.add(hashes[k], id);
                    w.add(hashes[k], id); // duplicate is dropped
                    id += 1 + random.nextInt(i % 7 == 0 ? 100000 : 3);
                }
                expected.put(hashes[k], ids);
            }
            w.finish();
        }
        @SuppressWarnings("resource") // closed at the end of the test
        SegmentReader r = new SegmentReader(file);
        long total = 0;
        for (Map.Entry<Long, List<Integer>> e : expected.entrySet()) {
            IntList out = new IntList();
            r.lookup(e.getKey(), out);
            assertArrayEquals(e.getValue().stream().mapToInt(Integer::intValue).toArray(),
                    java.util.Arrays.copyOf(out.a, out.n), "hash " + Long.toHexString(e.getKey()));
            total += e.getValue().size();
        }
        assertEquals(total, r.pairs());
        for (long absent : new long[] {1L, 7L, 0x8000000000000001L, 0xFFFFFFFFFFFFFFFEL}) {
            IntList out = new IntList();
            r.lookup(absent, out);
            assertEquals(0, out.n);
        }
        SegmentReader.Cursor c = r.cursor();
        long seen = 0;
        for (Map.Entry<Long, List<Integer>> e : expected.entrySet()) {
            for (int id : e.getValue()) {
                assertTrue(c.next());
                assertEquals(e.getKey(), c.hash);
                assertEquals(id, c.id);
                seen++;
            }
        }
        assertEquals(total, seen);
        assertTrue(!c.next());
        r.close();
        Files.delete(file); // possible on Windows only once the mapping is gone
    }

    /** Gives the game other random moves under the same id, the way an edited game is saved. */
    private void replaceWithRandomGame(GameStore store, PositionIndex index, int id) throws IOException, GameFormatException {
        Board b = Board.start();
        int[] legal = new int[Board.MAX_MOVES];
        List<String> sans = new ArrayList<>();
        List<Long> hashes = new ArrayList<>();
        hashes.add(b.hash());
        int plies = random.nextInt(40);
        for (int i = 0; i < plies; i++) {
            int n = b.legalMoves(legal);
            if (n == 0) break;
            int m = legal[random.nextInt(i < 6 ? Math.min(n, 3) : n)];
            sans.add(San.format(b, m, legal, n));
            b.make(m);
            hashes.add(b.hash());
        }
        GameCodec.Encoded e = GameCodec.encode(game(null, sans.toArray(String[]::new)), store.names());
        index.gameWillChange(id);
        store.replace(id, e.header(), e.movesRecord());
        index.gameChanged(id);
        forget(id);
        gameHashes.set(id, hashes);
        for (long h : hashes) {
            truth.computeIfAbsent(h, k -> new TreeSet<>()).add(id);
        }
    }

    @Test
    void gamesWhoseMovesAreReplacedKeepTheirIdsAndAreFoundByTheirNewMoves() throws Exception {
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL);
            for (int round = 0; round < 12; round++) {
                for (int i = 0; i < 60; i++) addRandomGame(store);
                index.refresh();
                // games in segments, games still in the memtable, and some of them more than once
                for (int i = 0; i < 5; i++) {
                    replaceWithRandomGame(store, index, random.nextInt(store.count()));
                }
                int twice = random.nextInt(store.count());
                replaceWithRandomGame(store, index, twice);
                replaceWithRandomGame(store, index, twice);
                assertMatchesTruth(index);
                if (round == 5) {
                    int gone = random.nextInt(store.count());
                    replaceWithRandomGame(store, index, gone);
                    store.delete(gone); // replaced and then deleted
                    forget(gone);
                    index.compact();
                    assertMatchesTruth(index);
                }
            }
            assertTrue(index.segmentCount() >= 1);
        }
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL); // what was replaced is remembered across a restart
            assertMatchesTruth(index);
            for (int i = 0; i < 40; i++) addRandomGame(store);
            replaceWithRandomGame(store, index, 3);
            assertMatchesTruth(index);
            index.rebuild();
            assertMatchesTruth(index);
        }
        try (GameStore store = GameStore.open(dir)) {
            assertMatchesTruth(PositionIndex.open(store, SMALL));
        }
    }

    @Test
    void damagedOrMissingSegmentsAreRebuilt() throws Exception {
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.open(store, SMALL);
            for (int i = 0; i < 300; i++) addRandomGame(store);
            index.refresh();
            assertEquals(1, index.segmentCount());
        }
        Path pos = dir.resolve("pos");
        Path segment;
        try (var files = Files.list(pos)) {
            segment = files.filter(f -> f.getFileName().toString().endsWith(".idx")).findFirst().orElseThrow();
        }
        byte[] bytes = Files.readAllBytes(segment);
        Files.write(segment, java.util.Arrays.copyOf(bytes, bytes.length / 2));
        try (GameStore store = GameStore.open(dir)) {
            assertMatchesTruth(PositionIndex.open(store, SMALL)); // truncated segment
        }
        try (var files = Files.list(pos)) {
            for (Path f : files.filter(f -> f.getFileName().toString().endsWith(".idx")).toList()) {
                Files.delete(f);
            }
        }
        try (GameStore store = GameStore.open(dir)) {
            assertMatchesTruth(PositionIndex.open(store, SMALL)); // segment file gone
        }
        Files.writeString(pos.resolve("index"), "indexed=300\nsegment=seg-000099.idx\n");
        Files.writeString(pos.resolve("seg-000099.idx"), "garbage");
        try (GameStore store = GameStore.open(dir)) {
            PositionIndex index = PositionIndex.rebuilt(store); // the explicit repair never reads the old files
            assertEquals(1, index.segmentCount());
            assertMatchesTruth(index);
        }
    }
}

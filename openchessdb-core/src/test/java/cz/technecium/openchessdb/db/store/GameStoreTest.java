package cz.technecium.openchessdb.db.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.pgn.PgnGame;
import cz.technecium.openchessdb.db.pgn.PgnLine;
import cz.technecium.openchessdb.db.pgn.PgnReader;
import cz.technecium.openchessdb.db.pgn.PgnWriter;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameStoreTest {
    private static final String PGN = """
            [Event "Paris"]
            [Site "Paris FRA"]
            [Date "1858.??.??"]
            [Round "?"]
            [White "Morphy, Paul"]
            [Black "Duke Karl / Count Isouard"]
            [Result "1-0"]
            [ECO "C41"]
            [Annotator "nobody \\"quoted\\""]

            1.e4 e5 2.Nf3 d6 3.d4 Bg4 {a weak move} 4.dxe5 Bxf3 5.Qxf3 dxe5 6.Bc4 Nf6 7.Qb3 Qe7
            8.Nc3 c6 9.Bg5 b5 $6 10.Nxb5! cxb5 11.Bxb5+ Nbd7 12.O-O-O Rd8 (12...Qb4 13.Bxf6 (13.Qxb4 {x}) gxf6)
            13.Rxd7 Rxd7 14.Rd1 Qe6 15.Bxd7+ Nxd7 16.Qb8+ Nxb8 17.Rd8# 1-0

            [Event "Study"]
            [Site "?"]
            [Date "1994"]
            [Round "3.1"]
            [White "Karpov, Anatoly"]
            [Black "Kasparov, Garry"]
            [Result "*"]
            [WhiteElo "2780"]
            [BlackElo ""]
            [SetUp "1"]
            [FEN "8/P7/8/8/8/8/k7/7K w - - 0 1"]

            1. a8=Q+ Kb3 2. Qb8+ Kc2 *

            [Event "Broken"]
            [White "A"]
            [Black "B"]
            [Result "0-1"]

            1. e4 e5 2. Ke3 0-1

            [Event "Blitz"]
            [Site "Praha"]
            [Date "2020.05.17"]
            [Round "2"]
            [White "Kasparov, Garry"]
            [Black "Morphy, Paul"]
            [Result "1/2-1/2"]
            [ECO "B33"]

            1. e4 c5 2. Nf3 1/2-1/2
            """;

    @TempDir
    Path dir;

    private PgnImporter.Stats importAll(GameStore store) throws IOException {
        return PgnImporter.run(store, new StringReader(PGN), null);
    }

    private static PgnGame load(GameStore store, int id) throws IOException {
        GameHeader h = store.header(id);
        return GameCodec.decode(h, store.movesRecord(h), store.names());
    }

    @Test
    void importSkipsIllegalGamesAndReportsThem() throws IOException {
        try (GameStore store = GameStore.open(dir)) {
            PgnImporter.Stats s = importAll(store);
            assertEquals(3, s.imported);
            assertEquals(1, s.rejected);
            assertEquals(0, s.truncatedVariations);
            assertEquals(1, s.errors.size());
            assertTrue(s.errors.get(0).contains("'Ke3' at ply 3"), s.errors.get(0));
            assertEquals(3, store.count());
            assertEquals(-1, store.names().find(NameDictionary.PLAYER, "A"), "rejected game must not add names");
        }
    }

    @Test
    void gamesSurviveReopenUnchanged() throws IOException {
        try (GameStore store = GameStore.open(dir)) {
            importAll(store);
        }
        List<PgnGame> source = new ArrayList<>();
        try (PgnReader reader = new PgnReader(new StringReader(PGN))) {
            for (PgnGame g; (g = reader.next()) != null; ) {
                source.add(g);
            }
        }
        source.remove(2); // the rejected one

        try (GameStore store = GameStore.open(dir)) {
            assertEquals(3, store.count());
            for (int id = 0; id < 3; id++) {
                PgnGame expected = source.get(id);
                PgnGame actual = load(store, id);
                assertEquals(expected.sans(), actual.sans(), "moves of game " + id);
                for (Map.Entry<String, String> tag : expected.tags.entrySet()) {
                    if (tag.getKey().equals("BlackElo") && tag.getValue().isEmpty()) {
                        assertFalse(actual.tags.containsKey("BlackElo"), "empty Elo is treated as absent");
                    } else {
                        assertEquals(tag.getValue(), actual.tags.get(tag.getKey()), tag.getKey() + " of game " + id);
                    }
                }
            }
            // annotations of the first game survive storage
            PgnGame annotated = load(store, 0);
            assertEquals("a weak move", annotated.main.moves.get(5).commentAfter);
            assertEquals(List.of(6), annotated.main.moves.get(17).nags, "b5 $6");
            assertEquals(List.of(1), annotated.main.moves.get(18).nags, "Nxb5!");
            PgnLine variation = annotated.main.moves.get(23).variations.get(0);
            assertEquals(List.of("Qb4", "Bxf6", "gxf6"), variation.moves.stream().map(m -> m.san).toList());
            PgnLine nested = variation.moves.get(1).variations.get(0);
            assertEquals("Qxb4", nested.moves.get(0).san);
            assertEquals("x", nested.moves.get(0).commentAfter);
            assertEquals(GameHeader.FLAG_HAS_COMMENTS | GameHeader.FLAG_HAS_VARIATIONS, store.header(0).flags());
            assertEquals(GameHeader.FLAG_CUSTOM_START, store.header(1).flags());

            GameHeader opera = store.header(0);
            assertEquals(1858, opera.year());
            assertEquals(GameHeader.parseEco("C41"), opera.eco());
            assertEquals(GameHeader.RESULT_WHITE, opera.result());
            assertEquals(33, opera.plyCount());
            assertEquals(2780, store.header(1).whiteElo());
            assertEquals(1994, store.header(1).year(), "a bare year is still searchable");

            // exported PGN parses back to the same game
            StringBuilder out = new StringBuilder();
            PgnWriter.write(load(store, 1), out);
            PgnGame again = new PgnReader(new StringReader(out.toString())).next();
            assertEquals(load(store, 1).sans(), again.sans());
            assertEquals(load(store, 1).tags, again.tags);
        }
    }

    @Test
    void editDeleteAndRename() throws IOException {
        try (GameStore store = GameStore.open(dir)) {
            importAll(store);
            GameHeader h = store.header(2);
            store.updateHeader(2, new GameHeader(h.whiteId(), h.blackId(), h.eventId(), h.siteId(), h.date(),
                    h.round(), 2812, h.blackElo(), h.eco(), h.plyCount(), GameHeader.RESULT_WHITE, h.flags(),
                    h.movesOffset(), h.movesLen(), h.subround()));
            store.delete(0);
            NameDictionary names = store.names();
            int kasparov = names.find(NameDictionary.PLAYER, "Kasparov, Garry");
            names.rename(NameDictionary.PLAYER, kasparov, "Kasparov, Garry K.");
            assertThrows(IllegalArgumentException.class,
                    () -> names.rename(NameDictionary.PLAYER, kasparov, "Morphy, Paul"));
        }
        try (GameStore store = GameStore.open(dir)) {
            assertEquals(3, store.count(), "ids are not reused");
            assertTrue(store.header(0).deleted());
            List<Integer> seen = new ArrayList<>();
            store.scan((id, header) -> seen.add(id));
            assertEquals(List.of(1, 2), seen);

            PgnGame edited = load(store, 2);
            assertEquals("2812", edited.tags.get("WhiteElo"));
            assertEquals("1-0", edited.tags.get("Result"));
            assertEquals("Kasparov, Garry K.", edited.tags.get("White"));
            assertEquals("Kasparov, Garry K.", load(store, 1).tags.get("Black"), "rename reaches every game");
            assertEquals(-1, store.names().find(NameDictionary.PLAYER, "Kasparov, Garry"));
        }
    }

    @Test
    void recoversFromTornWrites() throws IOException {
        try (GameStore store = GameStore.open(dir)) {
            importAll(store);
        }
        // a header whose moves never made it to disk, followed by half a header
        Path hdr = dir.resolve("games.hdr");
        Path moves = dir.resolve("moves.dat");
        byte[] h = Files.readAllBytes(hdr);
        byte[] m = Files.readAllBytes(moves);
        Files.write(moves, java.util.Arrays.copyOf(m, m.length - 1));
        Files.write(hdr, java.util.Arrays.copyOf(h, h.length + 20));

        try (GameStore store = GameStore.open(dir)) {
            assertEquals(2, store.count());
            assertEquals("Karpov, Anatoly", load(store, 1).tags.get("White"));
        }
    }

    @Test
    void dropsGamesWhoseNamesNeverReachedTheDisk() throws IOException {
        try (GameStore store = GameStore.open(dir)) {
            importAll(store);
            assertFalse(Files.exists(dir.resolve("dirty")), "a commit clears the marker");
        }
        // as after a crash in mid-import: headers on disk, the last names not, the marker still there
        Path names = dir.resolve("names.dat");
        byte[] n = Files.readAllBytes(names);
        int cut = new String(n, java.nio.charset.StandardCharsets.ISO_8859_1).indexOf("Karpov, Anatoly") - 3;
        Files.write(names, java.util.Arrays.copyOf(n, cut));
        Files.createFile(dir.resolve("dirty"));

        try (GameStore store = GameStore.open(dir)) {
            assertEquals(1, store.count(), "the first game is intact, everything from the second on is dropped");
            assertEquals("Morphy, Paul", load(store, 0).tags.get("White"));
            assertFalse(Files.exists(dir.resolve("dirty")));
            importAll(store); // and the database is usable again
            assertEquals(4, store.count());
            assertEquals("Karpov, Anatoly", load(store, 2).tags.get("White"));
        }
    }

    @Test
    void headersNeverGetAheadOfTheirNames() throws Exception {
        // enough games to make games.hdr flush its buffer several times while names.dat would not on its own
        try (GameStore store = GameStore.open(dir)) {
            for (int i = 0; i < 50_000; i++) {
                PgnGame g = new PgnGame();
                g.tags.put("White", "Player " + i);
                g.tags.put("Black", "Player " + (i + 1));
                g.addMoves("e4", "e5");
                GameCodec.Encoded e = GameCodec.encode(g, store.names());
                store.add(e.header(), e.movesRecord());
            }
            // what another process (or the next session after a kill) would find on disk right now
            long headersOnDisk = Files.size(dir.resolve("games.hdr")) / GameHeader.SIZE - 1;
            assertTrue(headersOnDisk > 20_000, "headers on disk: " + headersOnDisk);
            byte[] names = Files.readAllBytes(dir.resolve("names.dat"));
            String text = new String(names, java.nio.charset.StandardCharsets.ISO_8859_1);
            assertTrue(text.contains("Player " + headersOnDisk), "names of flushed headers are on disk too");
        }
    }
}

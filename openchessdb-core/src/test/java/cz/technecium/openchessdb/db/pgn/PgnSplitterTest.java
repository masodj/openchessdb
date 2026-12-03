package cz.technecium.openchessdb.db.pgn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PgnSplitterTest {
    /** Awkward but legal-looking input: '[' at line starts inside comments, variations and tag values. */
    private static final String TRICKY = """
            [Event "A [not a tag]"]
            [White "x \\"y\\" {z"]
            [Black "b"]

            1. e4 {comment
            [%clk 0:01:00] still the comment} e5 (1... c5
            [Event "inside a variation"] 2. Nf3) 2. Nf3 ; rest of line [Event "c"]
            Nc6 1-0

            [Event "B"]
              [Site "indented tag"]
            [Result "*"]

            1. d4 d5
            % escaped line [Event "no"]
            2. c4 *

            1. c4 c5 1/2-1/2
            1. g3 g6 0-1

            [Event "no result token"]

            1. b3 b6
            [Event "last"]

            1. f4 f5 *
            """;

    private static List<PgnGame> parseWhole(String text) throws IOException {
        List<PgnGame> games = new ArrayList<>();
        PgnReader r = new PgnReader(new StringReader(text));
        for (PgnGame g; (g = r.next()) != null; ) {
            games.add(g);
        }
        return games;
    }

    private static List<PgnGame> parseChunked(String text, int[] chunkCount) throws IOException {
        List<PgnGame> games = new ArrayList<>();
        PgnSplitter splitter = new PgnSplitter(new StringReader(text));
        for (PgnSplitter.Chunk c; (c = splitter.next()) != null; ) {
            chunkCount[0]++;
            PgnReader r = new PgnReader(c.text(), c.length(), c.firstLine());
            for (PgnGame g; (g = r.next()) != null; ) {
                games.add(g);
            }
        }
        return games;
    }

    @Test
    void chunkedParsingEqualsSequentialParsing() throws IOException {
        // repeated until the text spans many chunks, so cuts fall at many different places
        String text = TRICKY.repeat(600);
        List<PgnGame> whole = parseWhole(text);
        int[] chunks = {0};
        List<PgnGame> chunked = parseChunked(text, chunks);

        assertEquals(6 * 600, whole.size());
        assertTrue(chunks[0] > 2, "chunks: " + chunks[0]);
        assertEquals(whole.size(), chunked.size());
        for (int i = 0; i < whole.size(); i++) {
            assertEquals(whole.get(i).tags, chunked.get(i).tags, "tags of game " + i);
            assertEquals(whole.get(i).sans(), chunked.get(i).sans(), "moves of game " + i);
            assertEquals(whole.get(i).line, chunked.get(i).line, "line of game " + i);
        }
        assertEquals(List.of("e4", "e5", "Nf3", "Nc6"), whole.get(0).sans());
        assertEquals("A [not a tag]", whole.get(0).tags.get("Event"));
        assertEquals("indented tag", whole.get(1).tags.get("Site"));
        assertEquals(List.of("b3", "b6"), whole.get(4).sans());
    }

    @Test
    void emptyAndTagless() throws IOException {
        assertEquals(0, parseChunked("  \n\n", new int[1]).size());
        assertEquals(2, parseChunked("1. e4 e5 1-0 1. d4 *", new int[1]).size());
    }

    @Test
    void textAfterTheResultIsNotAGame() throws IOException {
        String text = """
                [White "A"]

                1. e4 e5 1-0 {White won on time} ; and went home

                [White "B"]

                1. d4 * \u001a
                """;
        for (List<PgnGame> games : List.of(parseWhole(text), parseChunked(text, new int[1]))) {
            assertEquals(2, games.size());
            assertEquals("White won on time and went home", games.get(0).main.moves.get(1).commentAfter);
            assertEquals("B", games.get(1).tags.get("White"));
            assertEquals(List.of("d4"), games.get(1).sans());
        }
        assertEquals(0, parseWhole("\u001a").size());
        assertEquals(0, parseWhole("{just a comment} *").size());
    }
}

package cz.technecium.openchessdb.db.book;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PolyglotBookTest {
    @TempDir
    Path tmp;

    private final List<long[]> entries = new ArrayList<>();

    private static int square(String name) {
        return (name.charAt(1) - '1') * 8 + name.charAt(0) - 'a';
    }

    /** An entry: the move as the format has it, from the squares as they are written. */
    private void entry(String fen, String from, String to, int becomes, int weight) {
        int f = square(from), t = square(to);
        entries.add(new long[] {Board.fromFen(fen).hash(), becomes << 12 | (f >> 3) << 9 | (f & 7) << 6 | (t >> 3) << 3 | (t & 7), weight});
    }

    private Path book() throws IOException {
        entries.sort((a, b) -> Long.compareUnsigned(a[0], b[0]));
        ByteBuffer b = ByteBuffer.allocate(entries.size() * 16);
        for (long[] e : entries) {
            b.putLong(e[0]).putShort((short) e[1]).putShort((short) e[2]).putInt(0);
        }
        Path file = tmp.resolve("Book.BIN");
        Files.write(file, b.array());
        return file;
    }

    private static List<String> said(OpeningBook book, String fen) throws IOException {
        List<String> out = new ArrayList<>();
        for (BookMove m : book.moves(Board.fromFen(fen))) {
            out.add(Move.uci(m.move()) + " " + m.weight());
        }
        return out;
    }

    @Test
    void theMovesOfAPositionAreFoundByItsKeyTheHeaviestFirst() throws Exception {
        String castles = "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R w KQkq - 0 1";
        String promotes = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1";
        String passing = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1";
        String blackCastles = "r3k2r/pppppppp/8/8/8/8/PPPPPPPP/R3K2R b KQkq - 0 1";
        entry(Board.START_FEN, "d2", "d4", 0, 300);
        entry(Board.START_FEN, "e2", "e4", 0, 65535);
        entry(Board.START_FEN, "g1", "f3", 0, 20);
        entry(Board.START_FEN, "e2", "e5", 0, 500); // no move of the position
        entry(Board.START_FEN, "g1", "f3", 0, 7); // a second time
        entry(castles, "e1", "h1", 0, 2);
        entry(castles, "e1", "a1", 0, 1);
        entry(castles, "e1", "g1", 0, 3); // as some books have it
        entry(blackCastles, "e8", "a8", 0, 9);
        entry(promotes, "a7", "a8", 4, 5);
        entry(promotes, "a7", "a8", 1, 4);
        entry(passing, "e5", "d6", 0, 8);
        Path file = book();
        assertTrue(OpeningBook.isBook(file));
        assertFalse(OpeningBook.isBook(tmp.resolve("book.pgn")));
        try (OpeningBook book = OpeningBook.open(file)) {
            assertEquals("463b96181691fc9c", String.format("%016x", Board.start().hash()));
            assertEquals(List.of("e2e4 65535", "d2d4 300", "g1f3 20"), said(book, Board.START_FEN));
            BookMove first = book.moves(Board.start()).get(0);
            assertEquals(new BookMove(first.move(), 65535, -1, -1, -1, -1, 0, BookMove.Mark.NONE, ""), first);
            assertEquals(List.of("e1g1 3", "e1c1 1"), said(book, castles), "the king onto its rook is castling, once");
            assertEquals(List.of("e8c8 9"), said(book, blackCastles));
            assertEquals(List.of("a7a8q 5", "a7a8n 4"), said(book, promotes));
            assertEquals(List.of("e5d6 8"), said(book, passing));
            assertEquals(List.of(), said(book, "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1"));
        }
        assertThrows(IOException.class, () -> OpeningBook.open(tmp.resolve("book.pgn")));
        assertThrows(IOException.class, () -> OpeningBook.open(tmp.resolve("missing.bin")));
    }

    @Test
    void anEmptyBookAndOneCutShortHaveWhatIsWhole() throws Exception {
        entry(Board.START_FEN, "e2", "e4", 0, 1);
        Path file = book();
        byte[] whole = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(whole, 23));
        try (OpeningBook book = OpeningBook.open(file)) {
            assertEquals(List.of("e2e4 1"), said(book, Board.START_FEN));
        }
        Files.write(file, new byte[0]);
        try (OpeningBook book = OpeningBook.open(file)) {
            assertEquals(List.of(), said(book, Board.START_FEN));
        }
    }
}

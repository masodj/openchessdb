package cz.technecium.openchessdb.db.book;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A book put together here, as the books of ChessBase are: two pages, found by the sum over the key. */
class CtgBookTest {
    private static final String AFTER_E4 = "rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1";
    private static final String AFTER_E4_C5 = "rnbqkbnr/pp1ppppp/8/2p5/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
    private static final String AFTER_E4_E5 = "rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 0 2";
    private static final String AFTER_D4 = "rnbqkbnr/pppppppp/8/8/3P4/8/PPP1PPPP/RNBQKBNR b KQkq - 0 1";
    private static final String MIRRORED = "4k3/8/8/8/8/8/4P3/3K4 w - - 0 1";
    private static final String CASTLES = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1";
    private static final String PROMOTES = "4k3/P7/8/8/8/8/8/4K3 w - - 0 1";
    private static final String PASSING = "4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1";

    @TempDir
    Path tmp;

    private final List<ByteArrayOutputStream> pages = List.of(new ByteArrayOutputStream(), new ByteArrayOutputStream());
    private final int[] count = new int[2];

    /** The 33 bytes after the moves of a position. */
    private static byte[] tail(int games, int toMoveWon, int otherWon, int drawn, int rated, int ratings, int advice) {
        ByteBuffer b = ByteBuffer.allocate(33);
        put24(b, 0, games);
        put24(b, 3, toMoveWon);
        put24(b, 6, otherWon);
        put24(b, 9, drawn);
        put24(b, 23, rated);
        return b.putInt(26, ratings).put(30, (byte) advice).array();
    }

    private static void put24(ByteBuffer b, int at, int value) {
        b.put(at, (byte) (value >> 16)).put(at + 1, (byte) (value >> 8)).put(at + 2, (byte) value);
    }

    /** A position with its moves, a code and an annotation for each, into the page its key names. */
    private void position(String fen, byte[] tail, int... moves) throws IOException {
        byte[] key = CtgBook.key(Board.fromFen(fen));
        int page = CtgBook.sum(key) & 1;
        pages.get(page).write(key);
        pages.get(page).write(moves.length + 1);
        for (int m : moves) {
            pages.get(page).write(m);
        }
        pages.get(page).write(tail);
        count[page]++;
    }

    private Path book() throws IOException {
        ByteBuffer ctg = ByteBuffer.allocate(3 * 4096);
        for (int p = 0; p < 2; p++) {
            byte[] content = pages.get(p).toByteArray();
            ctg.position(4096 * (p + 1));
            ctg.putShort((short) count[p]).putShort((short) (content.length + 4)).put(content);
        }
        Path file = tmp.resolve("Book.ctg");
        Files.write(file, ctg.array());
        // the places 1 and 2 are the pages; the position is at the place of the lowest bit of its sum, plus one
        Files.write(tmp.resolve("BOOK.CTB"), ByteBuffer.allocate(12).putInt(4, 1).putInt(8, 2).array());
        Files.write(tmp.resolve("Book.cto"), ByteBuffer.allocate(16 + 12).putInt(4, 3).putInt(16, -1).putInt(20, 0).putInt(24, 1).array());
        return file;
    }

    private static List<String> said(OpeningBook book, String fen) throws IOException {
        List<String> out = new ArrayList<>();
        for (BookMove m : book.moves(Board.fromFen(fen))) {
            out.add(Move.uci(m.move()) + m.annotation() + " " + m.games() + " +" + m.white() + " =" + m.draws() + " -" + m.black() + " " + m.rating()
                    + " " + m.mark());
        }
        return out;
    }

    @Test
    void theKeyOfAPositionIsAsTheBooksHaveIt() {
        assertEquals("56b60f7960f3a60f58b078e0c1e1a60f5960f3b60f7f", HexFormat.of().formatHex(CtgBook.key(Board.start())));
        // Black to move: the colours swapped and the board upside down - the start position again but for the pawn
        assertEquals(HexFormat.of().formatHex(CtgBook.key(Board.fromFen("rnbqkbnr/pppp1ppp/8/4p3/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"))),
                HexFormat.of().formatHex(CtgBook.key(Board.fromFen(AFTER_E4))));
        // nobody castles and the king is on the queen's side: mirrored
        assertEquals(HexFormat.of().formatHex(CtgBook.key(Board.fromFen("4k3/8/8/8/8/8/3P4/4K3 w - - 0 1"))),
                HexFormat.of().formatHex(CtgBook.key(Board.fromFen("3k4/8/8/8/8/8/4P3/3K4 w - - 0 1"))));
        // a pawn that can be taken in passing is in the key, one that cannot be taken is not
        byte[] passing = CtgBook.key(Board.fromFen(PASSING));
        assertEquals(0x20, passing[0] & 0xe0);
        assertEquals(3, passing[passing.length - 1] & 7, "the d-file");
        assertEquals(0, CtgBook.key(Board.fromFen("4k3/8/8/3p4/8/8/8/4K3 w - d6 0 1"))[0] & 0xe0);
    }

    @Test
    void theMovesOfAPositionComeWithWhatTheBookSaysOfThePositionAfterThem() throws Exception {
        // e4 (0x5f), d4 (0xe6) with "!", Nf3 (0xf3) whose position the book does not have, a code nobody knows, a move that is none
        position(Board.START_FEN, tail(150, 0, 0, 0, 0, 0, 0), 0x5f, 0, 0xe6, 0xe1, 0xf3, 0, 0x02, 0, 0x0a, 0);
        // after 1. e4, with Black to move: c5 (0x9b), e5 (0x5f) with "?"
        position(AFTER_E4, tail(100, 20, 50, 30, 10, 25000, 0x80), 0x9b, 0, 0x5f, 2);
        position(AFTER_D4, tail(120, 30, 40, 50, 0, 0, 0));
        position(AFTER_E4_C5, tail(60, 7, 3, 50, 4, 9000, 0x40));
        position(AFTER_E4_E5, tail(40, 1, 2, 37, 0, 0, 0x80));
        position(MIRRORED, tail(1, 0, 0, 0, 0, 0, 0), 0xec, 0, 0xbe, 0); // as the book has it: the pawn d2-d3, the king e1-f1
        position(CASTLES, tail(1, 0, 0, 0, 0, 0, 0), 0x6b, 0, 0xf6, 0);
        position(PROMOTES, tail(1, 0, 0, 0, 0, 0, 0), 0xec, 0);
        position(PASSING, tail(1, 0, 0, 0, 0, 0, 0), 0x7c, 0); // a move of the third pawn, and there is one pawn
        Path file = book();
        assertTrue(count[0] > 0 && count[1] > 0, "both pages are used");
        try (OpeningBook book = OpeningBook.open(file)) {
            assertEquals(List.of("d2d4! 120 +40 =50 -30 0 NONE", "e2e4 100 +50 =30 -20 2500 RECOMMENDED", "g1f3 -1 +-1 =-1 --1 0 NONE"),
                    said(book, Board.START_FEN));
            assertEquals(List.of("c7c5 60 +7 =50 -3 2250 AVOID", "e7e5? 40 +1 =37 -2 0 NONE"), said(book, AFTER_E4));
            assertEquals(List.of("d1c1 -1 +-1 =-1 --1 0 NONE", "e2e3 -1 +-1 =-1 --1 0 NONE"), said(book, MIRRORED).stream().sorted().toList());
            assertEquals(List.of("e1c1 -1 +-1 =-1 --1 0 NONE", "e1g1 -1 +-1 =-1 --1 0 NONE"), said(book, CASTLES).stream().sorted().toList());
            assertEquals(List.of("a7a8q -1 +-1 =-1 --1 0 NONE"), said(book, PROMOTES));
            assertEquals(List.of(), said(book, PASSING), "0x7c is the third pawn, and there is one");
            assertEquals(List.of(), said(book, AFTER_D4), "a position without moves");
            assertEquals(List.of(), said(book, "rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1"));
        }
    }

    @Test
    void aPawnTakesInPassingAndABookThatIsDamagedOrNotWholeIsRefused() throws Exception {
        position(PASSING, tail(1, 0, 0, 0, 0, 0, 0), 0x0c, 0); // the first pawn of the side to move: forward and to the left
        Path file = book();
        try (OpeningBook book = OpeningBook.open(file)) {
            assertEquals(List.of("e5d6 -1 +-1 =-1 --1 0 NONE"), said(book, PASSING));
        }
        // a page that says it holds more than it does
        byte[] whole = Files.readAllBytes(file);
        int page = CtgBook.sum(CtgBook.key(Board.fromFen(PASSING))) & 1;
        whole[4096 * (page + 1) + 1] = 9;
        Files.write(file, whole);
        try (OpeningBook book = OpeningBook.open(file)) {
            assertTrue(assertThrows(IOException.class, () -> book.moves(Board.fromFen(PASSING))).getMessage().contains("damaged"));
        }
        Files.write(file, java.util.Arrays.copyOf(whole, 4096));
        try (OpeningBook book = OpeningBook.open(file)) {
            assertTrue(assertThrows(IOException.class, () -> book.moves(Board.fromFen(PASSING))).getMessage().contains("damaged"));
        }
        Files.delete(tmp.resolve("Book.cto"));
        assertTrue(assertThrows(IOException.class, () -> OpeningBook.open(file)).getMessage().contains(".cto"));
    }
}

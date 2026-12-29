package cz.openchessdb.db.cbh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.ImportResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The oldest format of ChessBase (.cbf with .cbi), on databases the test writes itself. */
class CbfDatabaseTest {
    @TempDir
    Path tmp;

    /** 1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 (3... Nf6 4. O-O) 4. Bxc6 dxc6 5. O-O; Bb5 and the O-O of the variation have something in the comments. */
    private static final int[] SPANISH = {11, 11, 24, 6, 144, 2, 255, 27, 149, 128, 12, 9, 14};

    /** A game as the file has it. */
    private static byte[] game(int year, int result, String players, String source, int[] moves, byte[] comments, int whiteElo,
            int blackElo, int eco, int flags, int flags2, int fullMoves, byte[] start) {
        byte[] p = players.getBytes(Charset.forName("IBM850")), s = source.getBytes(Charset.forName("IBM850"));
        int length = moves.length + 1;
        int[] h = {year == 0 ? 127 : year - 1900 & 0xff, result, length >> 8, length & 0xff, p.length | (eco & 0x60) << 1,
                s.length | (eco & 0x180) >> 1, comments.length >> 8, comments.length & 0xff, whiteElo == 0 ? 0 : (whiteElo - 1600) / 5,
                blackElo == 0 ? 0 : (blackElo - 1600) / 5, flags | (start == null ? (eco & 0x1f) << 1 : 1), flags2, fullMoves, 0};
        h[13] = h[0] * 0x25 + h[5] + h[9] & 0xff;
        h[11] ^= 14 + p.length + s.length & 0xff;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] head = new byte[14];
        int key = 101;
        for (int i = 13; i >= 0; i--) {
            head[i] = (byte) (h[i] ^ key);
            key = key * 3 & 0xff;
        }
        out.writeBytes(head);
        byte[] text = new byte[p.length + s.length];
        System.arraycopy(p, 0, text, 0, p.length);
        System.arraycopy(s, 0, text, p.length, s.length);
        key = 3 * text.length & 0xff;
        for (int i = text.length - 1; i >= 0; i--) {
            text[i] ^= (byte) key;
            key = key * 3 & 0xff;
        }
        out.writeBytes(text);
        byte[] m = new byte[moves.length];
        key = 7 * length & 0xff;
        for (int i = moves.length - 1; i >= 0; i--) {
            m[i] = (byte) moves[i];
            if (i >= 1) {
                key = key * 7 & 0xff;
                m[i] ^= (byte) key;
            }
        }
        out.writeBytes(m);
        out.writeBytes(comments);
        if (start != null) {
            out.writeBytes(start);
        }
        return out.toByteArray();
    }

    private static byte[] spanish(int flags) {
        byte[] comments = {(byte) 0xff, 1, 0, 0, 0, '{', 'S', 'p', 'a', 'n', 'i', 's', 'h', '}', (byte) 0xfe, (byte) 0xb3, 'c', '3', (byte) 0xff, 0, 4};
        return game(1858, 2, "Morphy,P-Anderssen,A (3)", "Paris m [L\u00f6wenthal]", SPANISH, comments, 0, 2600, 269, flags, 0, 5, null);
    }

    /** Writes the two files of a database and returns the .cbf. */
    private Path database(String name, byte[]... games) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        ByteBuffer index = ByteBuffer.allocate(8 + 4 * games.length);
        index.putInt(games.length + 1);
        for (int i = 0; i < games.length; i++) {
            index.putInt(all.size() + i + 2);
            all.writeBytes(games[i]);
        }
        index.putInt(all.size() + games.length + 2);
        Files.write(tmp.resolve(name + ".CBI"), index.array());
        return Files.write(tmp.resolve(name + ".CBF"), all.toByteArray());
    }

    @Test
    void aGameIsReadWithItsDataVariationsAndComments() throws Exception {
        try (CbhDatabase db = CbhDatabase.open(database("OLD", spanish(0)))) {
            assertEquals(1, db.records());
            String pgn = db.pgn(1);
            assertTrue(pgn.contains("[White \"Morphy,P\"]"), pgn);
            assertTrue(pgn.contains("[Black \"Anderssen,A\"]"), pgn);
            assertTrue(pgn.contains("[Round \"3\"]"), pgn);
            assertTrue(pgn.contains("[Event \"Paris m\"]"), pgn);
            assertTrue(pgn.contains("[Annotator \"L\u00f6wenthal\"]"), pgn);
            assertTrue(pgn.contains("[Date \"1858.??.??\"]"), pgn);
            assertTrue(pgn.contains("[Result \"1-0\"]"), pgn);
            assertTrue(pgn.contains("[BlackElo \"2600\"]"), pgn);
            assertTrue(!pgn.contains("WhiteElo"), pgn);
            assertTrue(pgn.contains("[ECO \"C68\"]"), pgn);
            String moves = pgn.substring(pgn.indexOf("\n\n")).replaceAll("\\s+", " ");
            assertTrue(moves.contains("1. e4 e5 2. Nf3 Nc6 3. Bb5 $1 {(Spanish) Nc3} 3... a6 ( 3... Nf6 4. O-O $10 ) 4. Bxc6 dxc6 5. O-O 1-0"), moves);
        }
    }

    @Test
    void aGameMayBeginFromAPositionOfItsOwn() throws Exception {
        // 4k3/P7/8/3pP3/8/8/8/4K3 w - d6 0 30, a nibble a square from a1: 1. exd6 Kf7 2. a8=N
        byte[] start = new byte[33];
        start[2] = 0x10; // e1 the white king
        start[4 * 4 + 1] = 0x0e; // d5 a black pawn
        start[4 * 4 + 2] = 0x60; // e5 a white pawn
        start[4 * 6] = 0x60; // a7 a white pawn
        start[4 * 7 + 2] = (byte) 0x90; // e8 the black king
        start[32] = 29;
        byte[] game = game(0, 3, "Study", "", new int[] {11, 4, 4}, new byte[0], 0, 0, 0, 0, 4, 2, start);
        try (CbhDatabase db = CbhDatabase.open(database("study", game))) {
            String pgn = db.pgn(1);
            assertTrue(pgn.contains("[FEN \"4k3/P7/8/3pP3/8/8/8/4K3 w - d6 0 30\"]"), pgn);
            assertTrue(pgn.contains("[White \"Study\"]"), pgn);
            assertTrue(pgn.contains("[Date \"????.??.??\"]"), pgn);
            assertTrue(pgn.replaceAll("\\s+", " ").contains("30. exd6 Kf7 31. a8=N *"), pgn);
        }
    }

    @Test
    void theMovesAreCountedTheWayChessBaseCountedThem() throws Exception {
        // 1. a4 h6 2. a5 h5 3. h3: with a pawn on a5 ChessBase counted a move that is none, so h3 is the 23rd, not the 22nd
        byte[] game = game(1990, 1, "A-B", "", new int[] {1, 20, 3, 17, 23}, new byte[0], 0, 0, 0, 0, 0, 3, null);
        try (CbhDatabase db = CbhDatabase.open(database("count", game))) {
            assertTrue(db.pgn(1).replaceAll("\\s+", " ").contains("1. a4 h6 2. a5 h5 3. h3 1/2-1/2"));
        }
        // and so it did when another pawn has just gone two squares: 1. a4 h6 2. a5 g5 3. h3
        byte[] afterTwoSquares = game(1990, 1, "A-B", "", new int[] {1, 20, 3, 14, 23}, new byte[0], 0, 0, 0, 0, 0, 3, null);
        try (CbhDatabase db = CbhDatabase.open(database("count2", afterTwoSquares))) {
            assertTrue(db.pgn(1).replaceAll("\\s+", " ").contains("1. a4 h6 2. a5 g5 3. h3 1/2-1/2"), db.pgn(1));
        }
        // the earlier ChessBase kept the file of a pawn that went two squares though nothing can take it, and over
        // castling: after 10. e4 O-O it counted a move for the pawn on d5. A game that cannot be read the later
        // way is read the earlier one. (Portisch - Larsen, San Antonio 1972, as an old database has it.)
        int[] early = {0x09, 0x0c, 0x0d, 0x07, 0x12, 0x10, 0x0d, 0x08, 0x05, 0x1c, 0x1a, 0x1b, 0x08, 0x23, 0x0d, 0x09, 0x05, 0x10, 0x17, 0x18,
                0x1a, 0x17, 0x25, 0x05, 0x26, 0x19, 0x2a, 0x1f, 0x21, 0x16, 0x1d, 0x1a, 0x20, 0x01, 0x0f, 0x01, 0x15, 0x01, 0x08, 0x34,
                0x2b, 0x1a, 0x1a, 0x1b, 0x33, 0x2e};
        try (CbhDatabase db = CbhDatabase.open(database("count4", game(1972, 1, "A-B", "", early, new byte[0], 0, 0, 0, 0, 0, 23, null)))) {
            String moves = db.pgn(1).replaceAll("\\s+", " ");
            assertTrue(moves.contains("10. e4 O-O 11. Be2 Nh5 12. Be3") && moves.contains("22. dxe6 d5 23. Bf7+ Kh8"), moves);
        }
        // but not when a pawn stands beside the one that went two squares and may take it: 1. a4 h6 2. a5 b5 3. h3
        byte[] withATaker = game(1990, 1, "A-B", "", new int[] {1, 20, 3, 2, 23}, new byte[0], 0, 0, 0, 0, 0, 3, null);
        try (CbhDatabase db = CbhDatabase.open(database("count3", withATaker))) {
            assertTrue(db.pgn(1).replaceAll("\\s+", " ").contains("1. a4 h6 2. a5 b5 3. h3 1/2-1/2"), db.pgn(1));
        }
    }

    @Test
    void namesWithAHyphenArePartedInTheMiddle() {
        assertArrayEquals(new String[] {"Vachier-Lagrave,M", "Nimzo-Fritz"}, CbfDatabase.players("Vachier-Lagrave,M-Nimzo-Fritz"));
        assertArrayEquals(new String[] {"Philidor Analysis", ""}, CbfDatabase.players("Philidor Analysis"));
    }

    @Test
    void anImportCountsDeletedGamesAndReportsTheOnesItCannotRead() throws Exception {
        byte[] broken = game(1990, 1, "C-D", "", new int[] {11, 99, 11}, new byte[0], 0, 0, 0, 0, 0, 2, null);
        byte[] damaged = spanish(0);
        damaged[13] ^= 0x55;
        Path cbf = database("mixed", spanish(0), spanish(0x80), broken, damaged);
        try (CbhDatabase db = CbhDatabase.open(cbf)) {
            assertNull(db.pgn(2));
            assertTrue(assertThrows(CbhException.class, () -> db.pgn(3)).getMessage().contains("no move number 99"));
            assertTrue(assertThrows(CbhException.class, () -> db.pgn(4)).getMessage().contains("checksum"));
            String report = db.describe(3);
            assertTrue(report.contains("records: 4, record asked for: 3"), report);
            assertTrue(report.contains("checksum right"), report);
            assertTrue(report.contains("moves (3 bytes): 0b630b"), report);
            assertTrue(report.contains("read fails: move 2: the position has no move number 99"), report);
            assertTrue(!report.contains("C-D"), report);
        }
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("target.tby"))) {
            List<String> diagnoses = new ArrayList<>();
            ImportResult result = db.importCbh(cbf, StandardCharsets.UTF_8, new cz.openchessdb.db.ImportListener() {
                @Override
                public void diagnosis(String text) {
                    diagnoses.add(text);
                }
            });
            assertEquals(1, result.imported());
            assertEquals(2, result.rejected());
            assertEquals(1, result.deleted());
            assertTrue(diagnoses.stream().anyMatch(d -> d.contains("the position has no move number 99")), diagnoses.toString());
        }
    }

    @Test
    void aGameWithALastMoveThatIsNoneIsTakenWithoutIt() throws Exception {
        byte[] game = game(1990, 1, "E-F", "", new int[] {11, 11, 99}, new byte[0], 0, 0, 0, 0, 0, 2, null);
        Path cbf = database("cut", game);
        try (CbhDatabase db = CbhDatabase.open(cbf)) {
            String pgn = db.pgn(1).replaceAll("\\s+", " ");
            assertTrue(pgn.contains("1. e4 e5 {The last move of the game could not be read.} 1/2-1/2"), pgn);
            assertTrue(db.describe(1).contains("the last move, 3, is no move of the position"));
        }
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("cut.tby"))) {
            ImportResult result = db.importCbh(cbf, StandardCharsets.UTF_8, null);
            assertEquals(1, result.imported());
            assertEquals(0, result.rejected());
            assertEquals(1, result.gamesWithTruncatedVariations());
            assertTrue(result.errors().isEmpty());
            assertTrue(result.cutGames().get(0).contains("ChessBase game 1: the last move, 3,"), result.cutGames().toString());
        }
    }

    @Test
    void aDatabaseWithoutItsIndexIsRefused() throws Exception {
        Path cbf = database("alone", spanish(0));
        Files.delete(tmp.resolve("alone.CBI"));
        assertTrue(assertThrows(IOException.class, () -> CbhDatabase.open(cbf)).getMessage().contains(".cbi"));
    }
}

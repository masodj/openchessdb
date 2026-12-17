package cz.technecium.openchessdb.db.cbh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.db.GameFilter;
import cz.technecium.openchessdb.db.ImportResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reads a small ChessBase database that the test writes itself, byte by byte, the way the format is
 * described: seven records - two games, a text, a deleted game, a damaged game, one with a null move
 * and one with a null move by a side in check.
 */
class CbhDatabaseTest {
    private static final Charset CZECH = Charset.forName("windows-1250");

    @TempDir
    Path tmp;
    private Path cbh;

    // --- writing the files ---

    /** The bytes that the decoder turns into the given codes, for a table that is applied before or after the shift. */
    private static byte[] stream(int[] table, boolean shiftBefore, int... codes) {
        int[] inverse = new int[256];
        for (int i = 0; i < 256; i++) {
            inverse[table[i]] = i;
        }
        byte[] out = new byte[codes.length];
        int moves = 0;
        for (int i = 0; i < codes.length; i++) {
            int v = codes[i];
            out[i] = (byte) (shiftBefore ? inverse[v] + moves : inverse[(v + moves) & 0xff]);
            if (v == 235) {
                // the two bytes of the move's squares follow, shifted like the mark itself
                for (int k = 1; k <= 2; k++) {
                    int w = codes[i + k];
                    out[i + k] = (byte) (shiftBefore ? inverse[w] + moves : inverse[(w + moves) & 0xff]);
                }
                i += 2;
                moves++;
            } else if (v < 235) {
                moves++;
            }
        }
        return out;
    }

    private static byte[] movesRecord(int flags, byte[] start, byte[] stream) {
        int size = 4 + (start == null ? 0 : start.length) + stream.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        b.put((byte) flags).put((byte) (size >> 16)).put((byte) (size >> 8)).put((byte) size);
        if (start != null) {
            b.put(start);
        }
        return b.put(stream).array();
    }

    /** A start position: who moves, the castling rights, the number of the first move and the pieces as "Ke1 pa7 ..." (lower case for Black). */
    private static byte[] start(boolean black, int rights, int moveNumber, String pieces) {
        int[] at = new int[64];
        for (String p : pieces.split(" ")) {
            char c = p.charAt(0);
            int code = "KQNBRP".indexOf(Character.toUpperCase(c)) + 1;
            at[(p.charAt(1) - 'a') * 8 + p.charAt(2) - '1'] = code | (Character.isLowerCase(c) ? 8 : 0);
        }
        byte[] out = new byte[28];
        out[1] = (byte) (black ? 0x10 : 0);
        out[2] = (byte) rights;
        out[3] = (byte) moveNumber;
        int bit = 32;
        for (int cb = 0; cb < 64; cb++) {
            if (at[cb] == 0) {
                bit++;
                continue;
            }
            int value = 0x10 | (at[cb] & 8) | (at[cb] & 7); // occupied, colour, three bits of the piece
            for (int k = 4; k >= 0; k--, bit++) {
                if ((value >> k & 1) != 0) {
                    out[bit / 8] |= (byte) (0x80 >> bit % 8);
                }
            }
        }
        return out;
    }

    private static byte[] header(int kind, int movesAt, int annotationsAt, int white, int black, int tournament, int annotator,
            int year, int month, int day, int result, int round, int subround, int whiteElo, int blackElo, int eco) {
        ByteBuffer b = ByteBuffer.allocate(46);
        b.put(0, (byte) kind).putInt(1, movesAt).putInt(5, annotationsAt);
        int[] ids = {white, black, tournament, annotator};
        for (int i = 0; i < ids.length; i++) {
            b.put(0x09 + i * 3 + 2, (byte) ids[i]);
        }
        int date = year << 9 | month << 5 | day;
        b.put(0x18, (byte) (date >> 16)).put(0x19, (byte) (date >> 8)).put(0x1a, (byte) date);
        b.put(0x1b, (byte) result).put(0x1d, (byte) round).put(0x1e, (byte) subround);
        b.putShort(0x1f, (short) whiteElo).putShort(0x21, (short) blackElo).putShort(0x23, (short) eco);
        return b.array();
    }

    private static byte[] names(int size, byte[][]... records) {
        ByteBuffer b = ByteBuffer.allocate(28 + records.length * (9 + size)).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x08, 1_234_567_890).putInt(0x0c, size);
        for (int r = 0; r < records.length; r++) {
            int at = 28 + r * (9 + size) + 9;
            for (byte[] field : records[r]) {
                b.put(at, field);
                at += field.length;
            }
        }
        return b.array();
    }

    private static byte[] field(String text, int width, Charset charset) {
        return java.util.Arrays.copyOf(text.getBytes(charset), width);
    }

    private static byte[] item(int position, int type, byte[] content) {
        int size = 6 + content.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        b.put((byte) (position >> 16)).put((byte) (position >> 8)).put((byte) position).put((byte) type).putShort((short) size);
        return b.put(content).array();
    }

    private static byte[] text(String text, Charset charset) {
        byte[] t = text.getBytes(charset);
        byte[] out = new byte[2 + t.length];
        out[1] = 42; // English
        System.arraycopy(t, 0, out, 2, t.length);
        return out;
    }

    @BeforeEach
    void writeDatabase() throws IOException {
        cbh = write(tmp);
    }

    /** Writes the database of the test into the directory and returns its header file. */
    static Path write(Path tmp) throws IOException {
        // 1. e4 e5 2. Nf3 (2. f4 exf4) 2... Nc6 3. Bb5 a6, in the oldest of the compact encodings
        byte[] first = movesRecord(0, null, stream(CbhTables.MODE_0, true, 128, 128, 254, 105, 101, 84, 111, 255, 132, 130, 255));
        // a set-up position without castling rights in which White castles all the same, then a promotion by its squares
        byte[] second = movesRecord(0x40 | 4, start(false, 0, 30, "Ke1 Rh1 Pa7 ke8"),
                stream(CbhTables.MODE_4, false, 9, 5, 235, 0x01, 0xc6, 255));
        byte[] damaged = movesRecord(0, null, stream(CbhTables.MODE_0, true, 128, 128, 128, 255));
        // 1. e4, a null move with a move after it - and 1... e5 as the alternative to the null move
        byte[] withPass = movesRecord(0, null, stream(CbhTables.MODE_0, true, 128, 254, 0, 132, 255, 128, 105, 255));
        // 1. e4 f5 2. Qh5+ and a null move: Black is in check and cannot pass
        byte[] passInCheck = movesRecord(0, null, stream(CbhTables.MODE_0, true, 128, 132, 28, 0, 255));
        ByteArrayOutputStream cbg = new ByteArrayOutputStream();
        cbg.write(new byte[26]);
        int[] movesAt = new int[5];
        byte[][] records = {first, second, damaged, withPass, passInCheck};
        for (int i = 0; i < records.length; i++) {
            movesAt[i] = cbg.size();
            cbg.write(records[i]);
        }

        ByteArrayOutputStream items = new ByteArrayOutputStream();
        items.write(item(-1, 0x02, text("An {old} opening.", StandardCharsets.UTF_8)));
        items.write(item(4, 0x03, new byte[] {1, 14}));
        items.write(item(4, 0x02, text("Ruy Lopez", StandardCharsets.UTF_8)));
        items.write(item(4, 0x04, new byte[] {2, 33})); // a coloured square: not read, and in nobody's way
        // in a comment, some bytes are the pieces and symbols of ChessBase's font: here a knight and "slightly better"
        byte[] czech = text("dobře, ¤c6 ?", CZECH);
        czech[czech.length - 1] = (byte) 0xb2;
        items.write(item(5, 0x02, czech));
        items.write(item(6, 0x82, text("King's gambit", StandardCharsets.UTF_8)));
        items.write(item(99, 0x02, text("and so on", StandardCharsets.UTF_8)));
        ByteBuffer head = ByteBuffer.allocate(14);
        head.put(2, (byte) 1).put(3, (byte) 1).put(5, (byte) 0x0e).put(6, (byte) 0x0e).put(9, (byte) 8).putInt(0x0a, 14 + items.size());
        ByteArrayOutputStream cba = new ByteArrayOutputStream();
        cba.write(new byte[26]);
        cba.write(head.array());
        cba.write(items.toByteArray());

        ByteArrayOutputStream headers = new ByteArrayOutputStream();
        headers.write(new byte[46]);
        headers.write(header(1, movesAt[0], 26, 0, 1, 0, 0, 1999, 5, 17, 2, 3, 0, 2600, 2550, (260 + 1) * 128));
        headers.write(header(1, movesAt[1], 0, 1, 0, 1, 99, 2001, 0, 0, 1, 2, 4, 0, 0, 0));
        headers.write(header(3, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)); // a text
        headers.write(header(0x81, movesAt[0], 0, 0, 1, 0, 0, 1999, 5, 17, 2, 0, 0, 0, 0, 0)); // a deleted game
        headers.write(header(1, movesAt[2], 0, 0, 1, 0, 0, 0, 0, 0, 3, 0, 0, 0, 0, 0));
        headers.write(header(1, movesAt[3], 0, 5, 1, 7, 0, 2010, 1, 2, 0, 0, 0, 0, 0, 0)); // a player and a tournament that do not exist
        headers.write(header(1, movesAt[4], 0, 0, 1, 0, 0, 2011, 0, 0, 2, 0, 0, 0, 0, 0));

        Path cbh = tmp.resolve("Games.cbh");
        Files.write(cbh, headers.toByteArray());
        Files.write(tmp.resolve("Games.CBG"), cbg.toByteArray()); // ChessBase is at home where the case of a name does not matter
        Files.write(tmp.resolve("Games.cba"), cba.toByteArray());
        Files.write(tmp.resolve("Games.cbp"), names(58,
                new byte[][] {field("Dvořák", 30, CZECH), field("Jan", 20, CZECH)},
                new byte[][] {field("Müller", 30, StandardCharsets.UTF_8), field("", 20, CZECH)}));
        Files.write(tmp.resolve("Games.cbt"), names(90,
                new byte[][] {field("Open \"A\"", 40, CZECH), field("Krom\u011b\u0159\u00ed\ue005", 30, StandardCharsets.UTF_8)},
                new byte[][] {field("Study", 40, CZECH), field("", 30, CZECH)}));
        Files.write(tmp.resolve("Games.cbc"), names(45, new byte[][] {field("Sobek", 45, CZECH)}));
        return cbh;
    }

    // --- reading them ---

    @Test
    void gamesAreReadWithTheirDataVariationsCommentsAndSymbols() throws Exception {
        try (CbhDatabase db = CbhDatabase.open(cbh, CZECH)) {
            assertEquals(7, db.records());
            assertEquals("""
                    [Event "Open \\"A\\""]
                    [Site "Krom\u011b\u0159\u00ed\u017e"]
                    [Date "1999.05.17"]
                    [Round "3"]
                    [White "Dvořák, Jan"]
                    [Black "Müller"]
                    [Result "1-0"]
                    [WhiteElo "2600"]
                    [BlackElo "2550"]
                    [ECO "C60"]
                    [Annotator "Sobek"]

                    {An (old) opening.} 1. e4 e5 2. Nf3 ( {King's gambit} 2. f4 exf4 ) 2... Nc6 3. Bb5 $1 $14 {Ruy Lopez} 3... a6 \
                    {dobře, Nc6 ⩲ and so on} 1-0

                    """, db.pgn(1));
            // castling the start position gave no right to, a king's move, and a promotion written by its squares
            assertEquals("""
                    [Event "Study"]
                    [Site "?"]
                    [Date "2001.??.??"]
                    [Round "2.4"]
                    [White "Müller"]
                    [Black "Dvořák, Jan"]
                    [Result "1/2-1/2"]
                    [SetUp "1"]
                    [FEN "4k3/P7/8/8/8/8/8/4K2R w K - 0 30"]

                    30. O-O Ke7 31. a8=Q 1/2-1/2

                    """, db.pgn(2));
            assertNull(db.pgn(3), "a text");
            assertNull(db.pgn(4), "a deleted game");
            CbhException damaged = assertThrows(CbhException.class, () -> db.pgn(5));
            assertEquals("move 3: illegal move e4e6", damaged.getMessage());
            // a null move is a move of its line like any other; names the files do not have are unknown
            String withPass = db.pgn(6);
            assertTrue(withPass.contains("[White \"?\"]") && withPass.contains("[Event \"?\"]"), withPass);
            assertTrue(withPass.endsWith("\n1. e4 -- ( 1... e5 2. Nf3 ) 2. f4 0-1\n\n"), withPass);
            // but not that of a side in check: such a game cannot be read
            assertEquals("move 4: null move by a side in check", assertThrows(CbhException.class, () -> db.pgn(7)).getMessage());
            assertThrows(CbhException.class, () -> db.pgn(8));
        }
        // read as western text, the Czech name comes out wrong - which is what the choice of the code page is for
        try (CbhDatabase db = CbhDatabase.open(cbh)) {
            assertTrue(db.pgn(1).contains("[White \"Dvoøák, Jan\"]"));
        }
    }

    @Test
    void aDatabaseIsImportedAndWhatCannotBeReadIsCounted() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("target.tby"))) {
            java.util.List<String> diagnoses = new java.util.ArrayList<>();
            ImportResult result = db.importCbh(cbh, CZECH, new cz.technecium.openchessdb.db.ImportListener() {
                @Override
                public void diagnosis(String text) {
                    diagnoses.add(text);
                }
            });
            assertEquals(3, result.imported());
            // for each game that cannot be read: what the files hold about it and about the record before it
            assertEquals(2, diagnoses.size());
            assertTrue(diagnoses.get(0).contains("record asked for: 4\n") && diagnoses.get(0).contains("record asked for: 5\n"), diagnoses.get(0));
            assertTrue(diagnoses.get(0).contains("header record: ") && diagnoses.get(0).contains("bytes at the 32 bits: "), diagnoses.get(0));
            assertTrue(diagnoses.get(0).endsWith("read fails: move 3: illegal move e4e6\n"), diagnoses.get(0));
            assertEquals(2, result.rejected());
            assertEquals(0, result.gamesWithTruncatedVariations(), "a null move cuts no line");
            assertEquals(java.util.List.of(), result.cutGames());
            Game withPass = db.game(2);
            assertTrue(withPass.pgn().contains("\n1. e4 -- (1... e5 2. Nf3) 2. f4 0-1\n"), withPass.pgn());
            assertEquals(3, withPass.info().plyCount(), "the null move counts as a move");
            cz.technecium.openchessdb.db.GameList found = db.find(GameFilter.all().position(withPass.fenAfter(2)));
            assertEquals("1 game, number 2", found.size() + " game, number " + found.id(0),
                    "the position after it is one of the game: found, with the other side to move");
            assertEquals(java.util.List.of("ChessBase game 5: move 3: illegal move e4e6",
                    "ChessBase game 7: move 4: null move by a side in check"), result.errors());
            assertEquals(java.util.Map.of("move N: illegal move …", 1L, "move N: null move by a side in check", 1L), result.reasons());
            assertEquals("deleted 1, texts 1", "deleted " + result.deleted() + ", texts " + result.texts(), "what is left out without being an error is counted too");
            assertEquals(3, db.gameCount());
            String pgn = db.game(0).pgn();
            assertTrue(pgn.contains("2. Nf3 ({King's gambit} 2. f4 exf4) 2... Nc6") && pgn.contains("Bb5! $14 {Ruy Lopez}"), pgn);
            assertTrue(pgn.contains("[White \"Dvořák, Jan\"]"), pgn);
            assertTrue(db.game(1).pgn().contains("30. O-O Ke7 31. a8=Q"));
        }
    }

    @Test
    void aGameTheHeaderHasNoPlaceForIsFoundByTheCbjFile() throws Exception {
        // past two gigabytes of the moves ChessBase leaves 0 in the header: the first game is made such a one
        byte[] headers = Files.readAllBytes(cbh);
        int movesAt = ByteBuffer.wrap(headers).getInt(46 + 1);
        ByteBuffer.wrap(headers).putInt(46 + 1, 0);
        Files.write(cbh, headers);
        // the .cbj file: a head of 32 bytes with the size of a record, then a record per game with the place of its moves
        ByteBuffer cbj = ByteBuffer.allocate(32 + 7 * 120);
        cbj.order(ByteOrder.LITTLE_ENDIAN).putInt(4, 120).order(ByteOrder.BIG_ENDIAN);
        cbj.putLong(32 + 0x1e, movesAt);
        Files.write(tmp.resolve("Games.cbj"), cbj.array());
        try (CbhDatabase db = CbhDatabase.open(cbh, CZECH)) {
            assertEquals("the files do not say where the moves are", assertThrows(CbhException.class, () -> db.pgn(1)).getMessage(),
                    "in a small file a header without a place is damage, whatever the .cbj file holds");
        }
        // the same moves once more past two gigabytes, in a file that takes no such room on the disk
        byte[] cbg = Files.readAllBytes(tmp.resolve("Games.CBG"));
        long far = (1L << 31) + 77;
        Files.delete(tmp.resolve("Games.CBG"));
        try (java.nio.channels.SeekableByteChannel out = Files.newByteChannel(tmp.resolve("Games.CBG"),
                java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.SPARSE)) {
            out.write(ByteBuffer.wrap(cbg));
            int size = (cbg[movesAt + 1] & 0xff) << 16 | (cbg[movesAt + 2] & 0xff) << 8 | cbg[movesAt + 3] & 0xff;
            out.position(far).write(ByteBuffer.wrap(cbg, movesAt, size));
        }
        Files.delete(tmp.resolve("Games.cbj"));
        try (CbhDatabase db = CbhDatabase.open(cbh, CZECH)) {
            assertEquals("the moves are past 2 GB of their file and there is no .cbj file to say where",
                    assertThrows(CbhException.class, () -> db.pgn(1)).getMessage(), "and not the head of the file read as a game");
            assertTrue(db.describe(1).contains(".cbj missing\n"), db.describe(1));
        }
        cbj.putLong(32 + 0x1e, far);
        cbj.putLong(32 + 120 + 0x1e, 3).putLong(32 + 120 + 0x0c, 3); // of the second game it says nothing of use
        Files.write(tmp.resolve("Games.cbj"), cbj.array());
        try (CbhDatabase db = CbhDatabase.open(cbh, CZECH)) {
            assertTrue(db.pgn(1).contains("2... Nc6 3. Bb5 $1 $14 {Ruy Lopez} 3... a6"), db.pgn(1));
            assertTrue(db.pgn(2).contains("30. O-O Ke7 31. a8=Q"), "what the header says holds where the .cbj file has nothing better");
            String described = db.describe(1);
            assertTrue(described.contains(".cbj 872 bytes, records of 120 bytes\n") && described.contains("moves at (.cbj): " + far + ", "), described);
        }
        // a .cbj file that cannot be read is in nobody's way, and the report still shows what it holds
        Files.write(tmp.resolve("Games.cbj"), new byte[32 + 7 * 120]);
        try (CbhDatabase db = CbhDatabase.open(cbh, CZECH)) {
            assertThrows(CbhException.class, () -> db.pgn(1));
            assertTrue(db.pgn(2).contains("30. O-O Ke7 31. a8=Q"));
            assertTrue(db.describe(1).contains(".cbj head: 00000000"), db.describe(1));
        }
    }

    @Test
    void lettersOfTheCodePageStayLettersAndSymbolsOfTheFontBecomeSymbols() {
        Charset western = CbhDatabase.WESTERN;
        // a knight, "with the idea" and "slightly better" - but three dots after a word are three dots
        byte[] analysis = {(byte) 0xa4, 'f', '3', ' ', (byte) 0x85, ' ', 'e', '4', ' ', (byte) 0xb2, ',', ' ', 'e', 't', 'c', (byte) 0x85, ' ', (byte) 0xfc};
        assertEquals("Nf3 \u25b3 e4 \u2a72, etc\u2026 \u00fc", CbhDatabase.decode(analysis, 0, analysis.length, true, western));
        assertEquals("\u00a4f3 \u2026 e4 \u00b2, etc\u2026 \u00fc", CbhDatabase.decode(analysis, 0, analysis.length, false, western), "a name is left alone");
        // in a Polish comment the same bytes are letters
        byte[] polish = "by\u0142 w \u0141odzi, \u00a4f3".getBytes(CZECH);
        assertEquals("by\u0142 w \u0141odzi, Nf3", CbhDatabase.decode(polish, 0, polish.length, true, CZECH));
    }

    @Test
    void aDatabaseWithoutItsMovesIsRefusedAndOneWithoutNamesIsRead() throws Exception {
        Files.delete(tmp.resolve("Games.cbp"));
        Files.delete(tmp.resolve("Games.cbt"));
        Files.delete(tmp.resolve("Games.cba"));
        try (CbhDatabase db = CbhDatabase.open(cbh)) {
            assertTrue(db.pgn(1).contains("[White \"?\"]"));
            assertTrue(db.pgn(1).contains("\n1. e4 e5 2. Nf3 ( 2. f4 exf4 ) 2... Nc6 3. Bb5 a6 1-0\n"));
        }
        Files.delete(tmp.resolve("Games.CBG"));
        IOException missing = assertThrows(IOException.class, () -> CbhDatabase.open(cbh));
        assertTrue(missing.getMessage().contains(".cbg"), missing.getMessage());
        assertTrue(CbhDatabase.isCbh(Path.of("My Games.CBH")));
    }
}

package cz.technecium.openchessdb.db.cbh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.ImportResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Reading a database in the newer format of ChessBase. The database is written here byte by byte,
 * the way the reader's description of the format says: six records - a game with variations and
 * annotations, one from a set-up position, one of Chess960, one with a null move, a damaged one
 * and a record that is not a game.
 */
class Cb2DatabaseTest {
    @TempDir
    Path tmp;
    private Path header;

    // the words of some moves, as databases of ChessBase hold them
    private static final int E4 = 0xad3f, E5 = 0xb02d, NF3 = 0x325f, NC6 = 0x836b, BB5 = 0x3c67, D4 = 0xace1, D5 = 0xafcf, G3 = 0xadfc,
            NF6 = 0x8929, EXD6_IN_PASSING = 0xad67, BLACK_KING_B4_A4 = 0x5755, WHITE_KING_A1_B1 = 0x0007;
    private static final int START = 0xfffb, MOVES = 0xfffc, ALTERNATIVE = 0xfffd, END = 0xffff, PASS = 0xfffa;

    private static ByteBuffer little(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    /** A record of the moves or annotations: the eight bytes all of them begin with, the length of the content, and the content 26 bytes in. */
    private static byte[] frame(byte[] content) {
        return little(26 + content.length + 8).putLong(0x1122334455667788L).putInt(content.length).putInt(0).putLong(0).putShort((short) 1)
                .put(content).array();
    }

    private static byte[] moves(int... words) {
        ByteBuffer b = little(words.length * 2);
        for (int w : words) {
            b.putShort((short) w);
        }
        return b.array();
    }

    private static byte[] record(int kind, long movesAt, long annotationsAt, int white, int black, int tournament, int annotator, int result,
            int round, int subround, int whiteElo, int blackElo, int eco, int date) {
        ByteBuffer b = little(192);
        b.put(0, (byte) kind).put(2, (byte) 1).put(3, (byte) 1);
        b.putLong(8, movesAt).putLong(16, annotationsAt).putLong(24, white).putLong(32, black).putLong(40, tournament).putLong(48, annotator);
        b.putShort(0x58, (short) result).putShort(0x5a, (short) round).putShort(0x5c, (short) subround);
        b.putShort(0x60, (short) whiteElo).putShort(0x70, (short) blackElo).putShort(0x80, (short) eco).putInt(0xbc, date);
        return b.array();
    }

    /** An entry of a list of names: its length, and each text behind its own length. */
    private static byte[] entry(int room, String... texts) {
        ByteBuffer b = little(room);
        b.position(4);
        for (String text : texts) {
            byte[] t = text.getBytes(StandardCharsets.UTF_8);
            b.putInt(t.length).put(t);
        }
        return b.putInt(0, b.position() - 4).array();
    }

    private static byte[] group(int position, byte[]... items) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(little(8).putInt(position).putInt(items.length).array());
        for (byte[] item : items) {
            out.write(item);
        }
        return out.toByteArray();
    }

    private static byte[] text(int type, String text) {
        byte[] t = text.getBytes(StandardCharsets.UTF_8);
        return little(10 + t.length).putShort((short) type).putInt(0x00070000).putInt(t.length).put(t).array();
    }

    private static byte[] item(int type, int... content) {
        ByteBuffer b = little(2 + content.length).putShort((short) type);
        for (int c : content) {
            b.put((byte) c);
        }
        return b.array();
    }

    @BeforeEach
    void writeDatabase() throws IOException {
        // 1. e4 e5 2. Nf3 (2. d4 d5) (2. g3) 2... Nc6 3. Bb5: the line goes on to its end, the alternatives come after it
        byte[] first = moves(MOVES, E4, E5, NF3, ALTERNATIVE, NC6, BB5, END, D4, ALTERNATIVE, D5, END, G3, END);
        // kings on a1 and b4 and a pawn on b2, Black to move at move 40
        byte[] second = moves(START, 40, 1, 0, 0xc02d, 0xc02d + 5 * 64 + 11, 0xc02d + 640 + 6, MOVES, BLACK_KING_B4_A4, WHITE_KING_A1_B1, END);
        // the start position of Chess960 number 518 is that of chess; castling has a word of its own there
        byte[] third = moves(START, 518, MOVES, E4, E5, NF3, NC6, BB5, NF6, 0xb12d + 4 * 518 + 1, END);
        byte[] fourth = moves(MOVES, E4, PASS, NF3, END);
        byte[] damaged = moves(MOVES, E5, END);
        ByteArrayOutputStream cbg = new ByteArrayOutputStream();
        cbg.write(new byte[12]);
        // White: Ke1, Pe5; Black: Ke8, Pd5; the first move takes in passing, so the pawn has just come two squares
        byte[] passing = moves(START, 10, 0, 0, 0xc02d + 32, 0xc02d + 5 * 64 + 39, 0xc02d + 640 + 27, 0xc02d + 640 + 48 + 21, MOVES, EXD6_IN_PASSING, END);
        // Chess960 from a position set up piece by piece: Kc1, Rb1, Rg1 with the right to castle short
        byte[] setUp960 = moves(START, 1, 0x200, 0, 0xc02d + 16, 0xc02d + 4 * 64 + 8, 0xc02d + 4 * 64 + 48, 0xc02d + 5 * 64 + 39, MOVES, 0xb12a, END);
        byte[][] games = {first, second, third, fourth, damaged, passing, setUp960};
        long[] movesAt = new long[games.length];
        for (int i = 0; i < games.length; i++) {
            movesAt[i] = cbg.size();
            cbg.write(frame(games[i]));
        }

        // the moves are counted as the game is written: e4 0, e5 1, Nf3 2, d4 3, d5 4, g3 5, Nc6 6, Bb5 7
        ByteArrayOutputStream items = new ByteArrayOutputStream();
        // an item with a length of its own, as some games have before everything else, is passed over
        items.write(group(-1, item(0x26, 1, 2, 0, 0, 0, 9, 9), item(0x24, new int[38]), text(0x02, "An {old} opening.")));
        items.write(group(2, item(0x03, 1, 14, 0)));
        items.write(group(4, text(0x02, "why not")));
        items.write(group(5, item(0x05, 3, 0, 0, 0, 2, 28, 29), item(0x03, 2, 0, 0))); // an arrow, which is passed over
        items.write(group(6, text(0x82, "Kde je král?"), item(0x16, 1, 2, 3, 4)));
        items.write(group(7, item(0x77, 9, 9), text(0x02, "never read"))); // an item that is not known ends the reading
        items.write(little(4).putInt(0x7fffffff).array());
        ByteArrayOutputStream cba = new ByteArrayOutputStream();
        cba.write(new byte[12]);
        long annotationsAt = cba.size();
        cba.write(frame(items.toByteArray()));
        long noAnnotations = cba.size();
        cba.write(frame(little(4).putInt(0x7fffffff).array()));

        // the names: a head with the room each list gives an entry, then for each number the entries of all lists
        ByteBuffer head = ByteBuffer.allocate(48); // this one with the high byte first
        head.putInt(48).putInt(2).putInt(64).putInt(0).putInt(3).putInt(-1).putInt(-1).putInt(96).putInt(0).putInt(2).putInt(-1).putInt(-1);
        ByteArrayOutputStream lid = new ByteArrayOutputStream();
        lid.write(head.array());
        lid.write(entry(64, "Dvořák", "Jan"));
        lid.write(entry(96, "Kroměříž", "Open \"A\""));
        lid.write(entry(64, "Müller", ""));
        lid.write(entry(96, "", "Study"));
        lid.write(entry(64, "Sobek", "Martin"));

        int date = 1999 << 9 | 5 << 5 | 17;
        ByteArrayOutputStream headers = new ByteArrayOutputStream();
        headers.write(new byte[192]);
        headers.write(record(1, movesAt[0], annotationsAt, 0, 1, 0, 2, 2, 3, 0, 2600, 2550, (260 + 1) * 128, date));
        headers.write(record(1, movesAt[1], noAnnotations, 1, 0, 1, 7, 1, 2, 4, 0, 0, 0, 2001 << 9));
        headers.write(record(1, movesAt[2], noAnnotations, 0, 1, 0, 7, 3, 0, 0, 0, 0, 0, 0));
        headers.write(record(1, movesAt[3], 0, 9, 1, 9, 7, 0, 0, 0, 0, 0, 0, 0)); // names the file does not have
        headers.write(record(1, movesAt[4], noAnnotations, 0, 1, 0, 7, 2, 0, 0, 0, 0, 0, 0));
        headers.write(record(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        headers.write(record(1, movesAt[5], noAnnotations, 0, 1, 0, 7, 3, 0, 0, 0, 0, 0, 0));
        headers.write(record(1, movesAt[6], noAnnotations, 0, 1, 0, 7, 3, 0, 0, 0, 0, 0, 0));

        header = tmp.resolve("Games.2cbh");
        Files.write(header, headers.toByteArray());
        Files.write(tmp.resolve("Games.2CBG"), cbg.toByteArray());
        Files.write(tmp.resolve("Games.2cba"), cba.toByteArray());
        Files.write(tmp.resolve("Games.2lid"), lid.toByteArray());
    }

    @Test
    void gamesAreReadWithTheirDataVariationsCommentsAndSymbols() throws Exception {
        assertTrue(CbhDatabase.isCbh(header));
        try (CbhDatabase db = CbhDatabase.open(header)) {
            assertEquals(8, db.records());
            assertEquals("""
                    [Event "Open \\"A\\""]
                    [Site "Kroměříž"]
                    [Date "1999.05.17"]
                    [Round "3"]
                    [White "Dvořák, Jan"]
                    [Black "Müller"]
                    [Result "1-0"]
                    [WhiteElo "2600"]
                    [BlackElo "2550"]
                    [ECO "C60"]
                    [Annotator "Sobek, Martin"]

                    {An (old) opening.} 1. e4 e5 2. Nf3 $1 $14 ( 2. d4 d5 {why not} ) ( 2. g3 $2 ) {Kde je král?} 2... Nc6 3. Bb5 1-0

                    """, db.pgn(1));
            assertEquals("""
                    [Event "Study"]
                    [Site "?"]
                    [Date "2001.??.??"]
                    [Round "2.4"]
                    [White "Müller"]
                    [Black "Dvořák, Jan"]
                    [Result "1/2-1/2"]
                    [SetUp "1"]
                    [FEN "8/8/8/8/1k6/8/1P6/K7 b - - 0 40"]

                    40... Ka4 41. Kb1 1/2-1/2

                    """, db.pgn(2));
            String chess960 = db.pgn(3);
            assertTrue(chess960.contains("[Variant \"Chess960\"]\n[SetUp \"1\"]\n[FEN \"rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w "), chess960);
            assertTrue(chess960.endsWith("\n1. e4 e5 2. Nf3 Nc6 3. Bb5 Nf6 4. O-O *\n\n"), chess960);
            // a null move is a move of its line; names the file does not have are unknown
            String withPass = db.pgn(4);
            assertTrue(withPass.contains("[White \"?\"]") && withPass.contains("[Event \"?\"]"), withPass);
            assertTrue(withPass.endsWith("\n1. e4 -- 2. Nf3 0-1\n\n"), withPass);
            assertEquals("move 1: illegal move e7e5: the other side is to move", assertThrows(CbhException.class, () -> db.pgn(5)).getMessage());
            assertNull(db.pgn(6), "not a game");
            String passing = db.pgn(7);
            assertTrue(passing.contains("[FEN \"4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 10\"]") && passing.endsWith("\n10. exd6 *\n\n"), passing);
            String setUp960 = db.pgn(8);
            assertTrue(setUp960.contains("[Variant \"Chess960\"]") && setUp960.endsWith("\n1. O-O *\n\n"), setUp960);
            assertThrows(CbhException.class, () -> db.pgn(9));
        }
    }

    @Test
    void aDatabaseIsImportedAndWhatCannotBeReadIsDescribed() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("target.tby"))) {
            java.util.List<String> diagnoses = new java.util.ArrayList<>();
            ImportResult result = db.importCbh(header, StandardCharsets.UTF_8, new cz.technecium.openchessdb.db.ImportListener() {
                @Override
                public void diagnosis(String text) {
                    diagnoses.add(text);
                }
            });
            assertEquals(6, result.imported());
            assertEquals(1, result.rejected());
            assertEquals(java.util.List.of("ChessBase game 5: move 1: illegal move e7e5: the other side is to move"), result.errors());
            assertEquals(1, result.texts(), "the record that is not a game");
            // the report: the files, the record of the game that failed and of the one before it, and the words of its moves
            String report = diagnoses.get(0);
            assertTrue(report.contains("record asked for: 4\n") && report.contains("record asked for: 5\n"), report);
            assertTrue(report.contains(".2cbh 1728 bytes, .2cbg ") && report.contains(".2lid 432 bytes, head of 48 bytes, lists of [64, 96] bytes"), report);
            assertTrue(report.contains("header record: 01000101 ") && report.contains("frame of the moves: 88776655 44332211 06000000"), report);
            assertTrue(report.contains("moves (6 bytes): fcff2db0 ffff\n"), report);
            assertTrue(report.endsWith("read fails: move 1: illegal move e7e5: the other side is to move\n"), report);
            assertTrue(db.game(0).pgn().contains("(2. d4 d5 {why not})"), db.game(0).pgn());
        }
    }

    @Test
    void aStartPositionMayHaveAWordBeforeTheNumberOfItsMove() throws Exception {
        // game 12248739 of Mega Database 2027, as its record has it: 1000 before the move number 37
        String record = "fbffe803 25000000 00003dc1 3ec187c2 8cc28dc0 f8c2d2c1 16c1ccc2 00c3d1c2 22c206c3 a4c166c0 d8c20bc3 fcff491b "
                + "c373be1c b69fdb46 ed5ebf48 73a06346 2fa160ae 1cb1fcad 8cb01909 f9889346 a15f5341 4588ed43 7b5e8f41 cb86af42 cf858341 "
                + "195dfb41 21888b3c 9b89d53a eda05341 799fed43 d99c5941 b587933c 1ab0c946 3f9ac307 159a5506 3f9a7906 acafad47 a1af07ae "
                + "1bb1b3ad eb994f06 af9966ae 9f5e1605 eca6d903 e9a7774a 9a5f6505 715f374b 1fa8014b 4198ffff";
        byte[] bytes = java.util.HexFormat.of().parseHex(record.replace(" ", ""));
        int[] words = new int[bytes.length / 2];
        for (int i = 0; i < words.length; i++) {
            words[i] = (bytes[2 * i] & 0xff) | (bytes[2 * i + 1] & 0xff) << 8;
        }
        CbhMoves.Tree tree = Cb2Moves.decode(words);
        assertEquals("3r2k1/5pp1/4q1np/4p3/8/3r1P1P/2R2BPK/2R1Q3 w - - 0 37", tree.fen);
        // without that word it is the same game
        int[] plain = new int[words.length - 1];
        plain[0] = words[0];
        System.arraycopy(words, 2, plain, 1, plain.length - 1);
        assertEquals(tree.fen, Cb2Moves.decode(plain).fen);
        // a word that is no piece is still refused where a piece has to be
        words[6] = 0;
        assertEquals("unknown word 0000 in the start position", assertThrows(CbhException.class, () -> Cb2Moves.decode(words)).getMessage());
    }

    @Test
    void theHeadSaysHowLongTheRecordsAre() throws Exception {
        String[] games = new String[9];
        try (CbhDatabase db = CbhDatabase.open(header)) {
            for (int id = 1; id <= 8; id++) {
                games[id] = id == 5 ? null : db.pgn(id);
            }
        }
        // as ChessBase '27 writes them: records of 208 bytes, 16 more at the end of each, and a head as long
        byte[] short192 = Files.readAllBytes(header);
        ByteBuffer long208 = little(short192.length / 192 * 208);
        for (int k = 0; k < short192.length / 192; k++) {
            long208.put(k * 208, short192, k * 192, 192);
            if (k > 0) {
                long208.putLong(k * 208 + 192, -1).putInt(k * 208 + 200, 0x58);
            }
        }
        long208.putShort(8, (short) 0x26).putShort(10, (short) 208).putInt(16, 9);
        Files.write(header, long208.array());
        try (CbhDatabase db = CbhDatabase.open(header)) {
            assertEquals(8, db.records());
            for (int id = 1; id <= 8; id++) {
                if (id != 5) {
                    assertEquals(games[id], db.pgn(id), "game " + id);
                }
            }
            assertThrows(CbhException.class, () -> db.pgn(9));
            assertTrue(db.describe(2).startsWith("records: 8 of 208 bytes, record asked for: 2\n"), db.describe(2));
        }
        // a length the file is no whole number of is not believed: 9 records of 192 bytes are not records of 256
        Files.write(header, little(short192.length).put(short192).putShort(10, (short) 256).array());
        try (CbhDatabase db = CbhDatabase.open(header)) {
            assertEquals(8, db.records());
            assertEquals(games[8], db.pgn(8));
        }
        // a length that cannot be one is not believed
        Files.write(header, little(short192.length).put(short192).putShort(10, (short) 7).array());
        try (CbhDatabase db = CbhDatabase.open(header)) {
            assertEquals(8, db.records());
            assertEquals(games[1], db.pgn(1));
        }
    }

    @Test
    void aDatabaseWithoutItsNamesIsReadAndOneWithoutItsMovesIsRefused() throws Exception {
        // a file of names that is not understood is closed again all the same: it can be deleted on any system
        Files.write(tmp.resolve("Games.2lid"), new byte[] {0, 0, 0, 1});
        Files.delete(tmp.resolve("Games.2cba"));
        try (CbhDatabase db = CbhDatabase.open(header)) {
            String pgn = db.pgn(1);
            assertTrue(pgn.contains("[White \"?\"]") && pgn.contains("\n1. e4 e5 2. Nf3 ( 2. d4 d5 ) ( 2. g3 ) 2... Nc6 3. Bb5 1-0\n"), pgn);
            assertTrue(db.describe(1).contains(".2cba missing, .2lid missing or not understood\n"), db.describe(1));
        }
        Files.delete(tmp.resolve("Games.2CBG"));
        assertTrue(assertThrows(IOException.class, () -> CbhDatabase.open(header)).getMessage().contains(".2cbg"));
    }
}

package cz.technecium.openchessdb.db.cbh;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.ImportResult;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unpacks ChessBase archives that the test packs itself, block by block, in each of the four ways a block can be packed. */
class CbvArchiveTest {
    @TempDir
    Path tmp;

    // --- packing ---

    /** Writes bits from the highest of a byte down. */
    private static final class Bits {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int current, used;

        void put(int value, int count) {
            for (int k = count - 1; k >= 0; k--) {
                current = current << 1 | value >> k & 1;
                if (++used == 8) {
                    out.write(current);
                    current = used = 0;
                }
            }
        }

        byte[] bytes() {
            if (used > 0) {
                out.write(current << (8 - used));
            }
            return out.toByteArray();
        }
    }

    /** A block: its length, two bytes nobody reads, and the content with the way it is packed in front. */
    private static byte[] block(int mode, byte[] content) {
        ByteBuffer b = ByteBuffer.allocate(5 + content.length).order(ByteOrder.LITTLE_ENDIAN);
        return b.putShort((short) (content.length + 1)).putShort((short) 0x1234).put((byte) mode).put(content).array();
    }

    /** Content with a prefix code in which every byte value has a path of eight bits: itself. */
    private static byte[] prefixCoded(byte[] data) {
        Bits bits = new Bits();
        bits.put(data.length, 16);
        for (int value = 0; value < 256; value++) {
            bits.put(8, 4);
            bits.put(value, 8);
        }
        for (byte b : data) {
            bits.put(b & 0xff, 8);
        }
        return bits.bytes();
    }

    /** Content as groups of sixteen bytes that are all marked "as it is". */
    private static byte[] asItIs(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < data.length; i += 16) {
            out.write(0);
            out.write(0);
            out.write(data, i, Math.min(16, data.length - i));
        }
        return out.toByteArray();
    }

    /** A member packed in blocks of the given ways, one after the other, a few hundred bytes each. */
    private static byte[] pack(byte[] data, int... modes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int size = Math.max(1, Math.min(300, (data.length + modes.length - 1) / modes.length));
        for (int i = 0, k = 0; i < data.length; i += size, k++) {
            byte[] part = java.util.Arrays.copyOfRange(data, i, Math.min(data.length, i + size));
            int mode = modes[k % modes.length];
            byte[] content = switch (mode) {
                case 1 -> asItIs(part);
                case 2 -> prefixCoded(part);
                case 3 -> prefixCoded(asItIs(part));
                default -> part;
            };
            out.writeBytes(block(mode, content));
        }
        return out.toByteArray();
    }

    private static Path archive(Path file, List<String> names, List<byte[]> packed, List<Integer> sizes) throws IOException {
        int record = 173, pool = 8 + names.size() * record;
        ByteBuffer b = ByteBuffer.allocate(pool).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 8).put((byte) 0).putShort((short) names.size()).put((byte) record).put(new byte[] {0, 3, 0});
        long offset = pool;
        for (int i = 0; i < names.size(); i++) {
            int at = 8 + i * record;
            b.put(at, names.get(i).getBytes(StandardCharsets.ISO_8859_1));
            b.putInt(at + 128, (int) offset).putInt(at + 132, packed.get(i).length).putInt(at + 136, sizes.get(i));
            b.putLong(at + 149, offset).putLong(at + 157, packed.get(i).length).putLong(at + 165, sizes.get(i));
            offset += packed.get(i).length;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(b.array());
        packed.forEach(out::writeBytes);
        return Files.write(file, out.toByteArray());
    }

    private static byte[] unpack(Path archive, int member) throws IOException {
        try (FileChannel channel = FileChannel.open(archive)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            CbvArchive.unpack(channel, CbvArchive.members(channel).get(member), out);
            return out.toByteArray();
        }
    }

    // --- unpacking ---

    @Test
    void repeatsAndCopiesAreUnpacked() throws IOException {
        // marks 1 0 1 1 1 1 0 ...: a short repeat, a byte, a long repeat, a copy of three, a long copy that overlaps itself, a copy from too far
        byte[] items = {
                (byte) 0x00, (byte) 0xbc,
                0x02, 'a',             // "aaaaa"
                'b',
                0x11, 0x01, 'c',       // 1 + 16 + 19 = 36 times "c"
                0x30, 0x00,            // three bytes from three back: "ccc"
                0x21, 0x00, 0x04,      // twenty bytes from four back
                0x3f, 0x00, 'z'};      // three bytes from eighteen back, and a byte
        byte[] expected = ("aaaaab" + "c".repeat(36) + "ccc" + "cccc".repeat(5) + "cccz").getBytes(StandardCharsets.US_ASCII);
        Path file = archive(tmp.resolve("a.cbv"), List.of("notes.txt", "coded.txt", "odd.txt"),
                List.of(block(1, items), block(3, prefixCoded(items)), block(1, new byte[] {0, 0, 'x', 'y', 'q'})),
                List.of(expected.length, expected.length, 3));
        assertArrayEquals(expected, unpack(file, 0));
        assertArrayEquals(expected, unpack(file, 1), "the same under a prefix code");
        assertEquals("xyq", new String(unpack(file, 2), StandardCharsets.US_ASCII));

        // a copy from before the block, a way of packing that does not exist, a wrong length: damage, said as such
        byte[][] damaged = {block(1, new byte[] {0x00, (byte) 0x80, 0x30, 0x05}), block(7, new byte[] {1, 2}), block(0, new byte[] {1, 2})};
        for (byte[] bad : damaged) {
            Path broken = archive(tmp.resolve("b.cbv"), List.of("x.txt"), List.of(bad), List.of(3));
            IOException e = assertThrows(IOException.class, () -> unpack(broken, 0));
            assertTrue(e.getMessage().contains("x.txt"), e.getMessage());
        }
    }

    @Test
    void aPackedDatabaseIsImported() throws Exception {
        Path source = Files.createDirectory(tmp.resolve("source"));
        CbhDatabaseTest.write(source);
        List<String> names = new ArrayList<>();
        List<byte[]> packed = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        int[][] ways = {{0}, {1}, {2}, {3}, {3, 0, 1, 2}};
        try (Stream<Path> files = Files.list(source)) {
            for (Path file : files.sorted().toList()) {
                byte[] data = Files.readAllBytes(file);
                names.add(file.getFileName().toString());
                packed.add(pack(data, ways[names.size() % ways.length]));
                sizes.add(data.length);
            }
        }
        // what an archive may also hold: a picture in a folder, and a name that tries to leave the directory
        for (String extra : new String[] {"Games.html\\logo.cbh", "..\\outside.cbh"}) {
            names.add(extra);
            packed.add(block(0, new byte[] {1, 2, 3}));
            sizes.add(3);
        }
        Path cbv = archive(tmp.resolve("Games.cbv"), names, packed, sizes);

        Path unpacked = Files.createDirectory(tmp.resolve("unpacked"));
        Path cbh = CbvArchive.unpackDatabase(cbv, unpacked);
        assertEquals("Games.cbh", cbh.getFileName().toString());
        try (Stream<Path> files = Files.list(source)) {
            for (Path file : files.toList()) {
                assertArrayEquals(Files.readAllBytes(file), Files.readAllBytes(unpacked.resolve(file.getFileName())), file.toString());
            }
        }
        try (Stream<Path> files = Files.list(unpacked)) {
            assertEquals(6, files.count(), "only the files of the database itself");
        }
        assertFalse(Files.exists(tmp.resolve("outside.cbh")));

        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("target.tby"))) {
            ImportResult result = db.importCbv(cbv, Charset.forName("windows-1250"), null);
            assertEquals(3, result.imported());
            assertEquals(2, result.rejected());
            assertTrue(db.game(0).pgn().contains("[White \"Dvořák, Jan\"]"));
        }
    }

    @Test
    void whatIsNoArchiveIsRefused() throws IOException {
        assertTrue(CbvArchive.isCbv(Path.of("League.CBV")));
        Path pgn = Files.writeString(tmp.resolve("games.cbv"), "[Event \"?\"]\n\n1. e4 *\n");
        assertTrue(assertThrows(IOException.class, () -> CbvArchive.unpackDatabase(pgn, tmp)).getMessage().contains("password"));
        Path cut = Files.write(tmp.resolve("cut.cbv"), new byte[] {8, 0, 5, 0, (byte) 173, 0, 3, 0, 1, 2, 3});
        assertThrows(IOException.class, () -> CbvArchive.unpackDatabase(cut, tmp));
        Path modern = archive(tmp.resolve("modern.cbv"), List.of("New.2cbh"), List.of(block(0, new byte[] {1})), List.of(1));
        assertEquals("New.2cbh", CbvArchive.unpackDatabase(modern, tmp).getFileName().toString(), "a database in the newer format");
        Path empty = archive(tmp.resolve("empty.cbv"), List.of("readme.txt"), List.of(block(0, new byte[] {1})), List.of(1));
        assertTrue(assertThrows(IOException.class, () -> CbvArchive.unpackDatabase(empty, tmp)).getMessage().contains(".cbh"));
    }
}

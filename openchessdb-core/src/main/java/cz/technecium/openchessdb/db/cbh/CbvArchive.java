package cz.technecium.openchessdb.db.cbh;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Unpacks a ChessBase archive ({@code .cbv}): one file that holds all files of a database, packed.
 * It is how ChessBase databases are passed on. It is a format of ChessBase's own, not a zip.
 *
 * <p>The archive: a header of 8 bytes ({@code 08 00}, the number of members, the length of a
 * member's record), then a record per member with its name and three numbers - where its packed
 * bytes are, how many they are, and how long the member is unpacked - and then the packed bytes of
 * all members. A member is packed in blocks that are unpacked one by one: a block is
 * {@code [length, 2 bytes][2 bytes that are skipped][content]}, and the first byte of the content
 * says how the rest is packed: not at all (0), with repeats and references back into the block
 * (1), with a prefix code of its own (2), or both, the prefix code outside (3).
 *
 * <p>Archives protected by a password ({@code .cbz}) are not read.
 *
 * <p>Written for OpenChessDB after the description of the container in the MIT-licensed cbvault
 * project; see THIRD-PARTY.md.
 */
public final class CbvArchive {
    private static final Charset NAMES = Charset.forName("windows-1252");
    /** The files of a database that the import reads; pictures, texts and search aids stay in the archive. */
    private static final Set<String> NEEDED = Set.of("cbh", "cbg", "cba", "cbp", "cbt", "cbc", "cbj",
            "2cbh", "2cbg", "2cba", "2lid");

    /**
     * A file in the archive.
     *
     * @param name   its name, with {@code \} between a folder and a file in it
     * @param offset where its packed bytes begin in the archive
     * @param packed how many packed bytes it has
     * @param size   its length once unpacked
     */
    public record Member(String name, long offset, long packed, long size) {}

    private CbvArchive() {}

    /** Whether the file is named like a ChessBase archive. */
    public static boolean isCbv(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".cbv");
    }

    /**
     * The members of the archive.
     *
     * @throws IOException if the file is not an archive, is protected by a password, or is damaged
     */
    public static List<Member> members(FileChannel archive) throws IOException {
        ByteBuffer head = read(archive, 0, 8);
        if (head == null || head.get(0) != 8 || head.get(1) != 0) {
            throw new IOException("Not a ChessBase archive, or one protected by a password");
        }
        int count = head.getShort(2) & 0xffff, length = head.get(4) & 0xff;
        ByteBuffer table = length < 140 ? null : read(archive, 8, count * length);
        if (table == null) {
            throw new IOException("The list of files in the archive is damaged");
        }
        long pool = 8 + (long) count * length, end = archive.size();
        List<Member> members = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int at = i * length, nameEnd = at;
            while (nameEnd < at + 128 && table.get(nameEnd) != 0) {
                nameEnd++;
            }
            String name = new String(table.array(), at, nameEnd - at, NAMES);
            // the numbers are there twice: in 32 bits, and - in the records of today - in 64
            boolean wide = length >= 173;
            long offset = wide ? table.getLong(at + 149) : table.getInt(at + 128) & 0xffffffffL;
            long packed = wide ? table.getLong(at + 157) : table.getInt(at + 132) & 0xffffffffL;
            long size = wide ? table.getLong(at + 165) : table.getInt(at + 136) & 0xffffffffL;
            if (offset < pool || packed < 0 || size < 0 || offset + packed > end || offset + packed < offset) {
                throw new IOException("The archive is damaged: " + name + " is not inside it");
            }
            members.add(new Member(name, offset, packed, size));
        }
        return members;
    }

    /**
     * Unpacks the files of the database that the import reads into a directory, each under the
     * name it has in the archive, and returns the header file among them: {@code .cbh}, or
     * {@code .2cbh} of a database in the newer format.
     *
     * @throws IOException if the archive cannot be read or holds no database
     */
    public static Path unpackDatabase(Path cbv, Path directory) throws IOException {
        Path header = null, modernHeader = null;
        try (FileChannel archive = FileChannel.open(cbv, StandardOpenOption.READ)) {
            for (Member m : members(archive)) {
                String name = m.name();
                int dot = name.lastIndexOf('.');
                String extension = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
                // a file in a folder of the archive is a picture or a text; and no name may lead out of the directory
                if (!NEEDED.contains(extension) || name.contains("\\") || name.contains("/") || name.contains("..")
                        || name.indexOf(':') >= 0) {
                    continue;
                }
                Path file = directory.resolve(name);
                try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(file), 1 << 16)) {
                    unpack(archive, m, out);
                }
                if (extension.equals("cbh") && header == null) {
                    header = file;
                }
                if (extension.equals("2cbh") && modernHeader == null) {
                    modernHeader = file;
                }
            }
            // an archive that holds the database in both formats is read in the classic one
            header = header != null ? header : modernHeader;
            if (header == null) {
                throw new IOException("The archive holds no ChessBase database (.cbh or .2cbh)");
            }
        }
        return header;
    }

    /** Unpacks one member. */
    public static void unpack(FileChannel archive, Member member, OutputStream out) throws IOException {
        long at = member.offset(), end = at + member.packed(), written = 0;
        Block block = new Block();
        while (end - at >= 4) {
            ByteBuffer head = read(archive, at, 4);
            int length = head == null ? -1 : head.getShort(0) & 0xffff;
            ByteBuffer content = length < 1 || at + 4 + length > end ? null : read(archive, at + 4, length);
            if (content == null) {
                throw damaged(member);
            }
            at += 4 + length;
            byte[] b = content.array();
            int mode = b[0];
            try {
                switch (mode) {
                    case 0 -> {
                        out.write(b, 1, length - 1);
                        written += length - 1;
                    }
                    case 1 -> written += block.references(b, 1, length, out);
                    case 2 -> {
                        int n = block.prefixCode(b, length);
                        out.write(block.decoded, 0, n);
                        written += n;
                    }
                    case 3 -> written += block.references(block.decoded, 0, block.prefixCode(b, length), out);
                    default -> throw damaged(member);
                }
            } catch (ArrayIndexOutOfBoundsException | IllegalStateException e) {
                throw damaged(member);
            }
            if (written > member.size()) {
                break; // more than the member has: no point in filling the disk with it
            }
        }
        if (written != member.size()) {
            throw new IOException("The archive is damaged: " + member.name() + " unpacks to " + written + " bytes instead of " + member.size());
        }
    }

    private static IOException damaged(Member member) {
        return new IOException("The archive is damaged: " + member.name() + " cannot be unpacked");
    }

    private static ByteBuffer read(FileChannel channel, long at, int length) throws IOException {
        if (at < 0 || length < 0 || at + length > channel.size()) {
            return null;
        }
        ByteBuffer b = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        while (b.hasRemaining()) {
            if (channel.read(b, at + b.position()) < 0) {
                return null;
            }
        }
        b.flip();
        return b;
    }

    /** Unpacks blocks; its buffers serve one block after the other. */
    private static final class Block {
        /** What the prefix code of a block decoded to. */
        byte[] decoded = new byte[1 << 16];
        private byte[] output = new byte[1 << 17];
        private int produced;
        /** The tree of the prefix code: for each node its two children; a leaf is -1 - the byte it stands for. */
        private final int[] left = new int[512], right = new int[512];

        /**
         * A block with a prefix code: the length it decodes to (two bytes, the high one first), then
         * for each of the 256 byte values the length of its path in four bits and the path itself,
         * then the coded bytes. All bits are read from the highest of a byte down.
         *
         * @return how many bytes of {@link #decoded} were produced
         */
        int prefixCode(byte[] b, int length) {
            int wanted = (b[1] & 0xff) << 8 | b[2] & 0xff;
            long bit = 24, bits = (long) length * 8;
            int nodes = 1;
            left[0] = right[0] = 0;
            for (int value = 0; value < 256; value++) {
                int n = 0;
                for (int k = 0; k < 4; k++) {
                    n = n << 1 | bit(b, bit++, bits);
                }
                int node = 0;
                for (int k = 0; k < n; k++) {
                    int[] side = bit(b, bit++, bits) == 0 ? left : right;
                    if (k == n - 1) {
                        if (side[node] != 0) {
                            throw new IllegalStateException("two values on one path");
                        }
                        side[node] = -1 - value;
                    } else {
                        if (side[node] < 0) {
                            throw new IllegalStateException("a path through a value");
                        }
                        if (side[node] == 0) {
                            if (nodes == left.length) {
                                throw new IllegalStateException("too many paths");
                            }
                            left[nodes] = right[nodes] = 0;
                            side[node] = nodes++;
                        }
                        node = side[node];
                    }
                }
            }
            int n = 0, node = 0;
            while (n < wanted && bit < bits) {
                int next = (b[(int) (bit >> 3)] >> (7 - (bit & 7)) & 1) == 0 ? left[node] : right[node];
                bit++;
                if (next == 0) {
                    throw new IllegalStateException("a path that leads nowhere");
                }
                if (next < 0) {
                    decoded[n++] = (byte) (-1 - next);
                    node = 0;
                } else {
                    node = next;
                }
            }
            return n;
        }

        private static int bit(byte[] b, long bit, long bits) {
            if (bit >= bits) {
                throw new IllegalStateException("the table runs past the block");
            }
            return b[(int) (bit >> 3)] >> (7 - (bit & 7)) & 1;
        }

        /**
         * A block of repeats and references: groups of a word of 16 marks (the low byte first) and up
         * to 16 items, the highest mark first. Mark 0: the next byte as it is. Mark 1: a byte whose
         * high half says what follows - a byte repeated a few times (0) or many times (1), or a copy
         * of what the block produced a while back, long (2) or of 3 to 15 bytes (the half itself).
         *
         * @return how many bytes were written
         */
        int references(byte[] in, int from, int to, OutputStream out) throws IOException {
            produced = 0;
            int i = from;
            while (i < to) {
                if (to - i == 1) {
                    put(in[i++]); // a last byte without marks
                    break;
                }
                int marks = in[i] & 0xff | (in[i + 1] & 0xff) << 8;
                i += 2;
                for (int k = 15; k >= 0 && i < to; k--) {
                    if ((marks >> k & 1) == 0) {
                        put(in[i++]);
                        continue;
                    }
                    int tag = in[i++] & 0xff, high = tag >> 4, low = tag & 15;
                    if (i + (high == 1 || high == 2 ? 2 : 1) > to) {
                        throw new IllegalStateException("an item runs past the block");
                    }
                    if (high == 0) {
                        repeat(in[i++], low + 3);
                    } else if (high == 1) {
                        int n = low + ((in[i] & 0xff) << 4) + 0x13;
                        repeat(in[i + 1], n);
                        i += 2;
                    } else {
                        int back = ((in[i++] & 0xff) << 4) + low + 3;
                        int n = high == 2 ? (in[i++] & 0xff) + 0x10 : high;
                        if (back > produced) {
                            throw new IllegalStateException("a copy from before the block");
                        }
                        room(n);
                        for (int c = 0; c < n; c++, produced++) {
                            output[produced] = output[produced - back];
                        }
                    }
                }
            }
            out.write(output, 0, produced);
            return produced;
        }

        private void room(int more) {
            if (produced + more > output.length) {
                if (produced + more > 64 << 20) {
                    throw new IllegalStateException("a block that unpacks to too much");
                }
                output = java.util.Arrays.copyOf(output, Math.max(output.length * 2, produced + more));
            }
        }

        private void put(byte b) {
            room(1);
            output[produced++] = b;
        }

        private void repeat(byte b, int times) {
            room(times);
            java.util.Arrays.fill(output, produced, produced + times, b);
            produced += times;
        }
    }
}

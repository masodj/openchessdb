package cz.technecium.openchessdb.db.index;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Writes an immutable position index segment from (hash, game id) pairs given in ascending order
 * (hash compared unsigned, then id). Exact duplicates are dropped. File layout, little-endian:
 *
 * <pre>
 * magic "TBY-POS1"
 * blocks        each a run of groups, about 8 kB
 *   first group of a block:  u64 hash, varint count, ids
 *   later groups:            varint (hash delta << 1 | 1) and one id, or
 *                            varint (hash delta << 1), varint count, ids
 *   ids:                     varint first id, varint id deltas
 * block index   per block: u64 first hash, u64 file offset
 * footer        u64 index offset, u64 block count, u64 pair count, magic "TBY-END1"
 * </pre>
 *
 * <p>A hash with more than {@link #MAX_GROUP} ids continues as the first group of the following
 * block(s); only then can two neighbouring blocks start with the same hash.
 */
final class SegmentWriter implements Closeable {
    static final byte[] MAGIC = "TBY-POS1".getBytes(StandardCharsets.US_ASCII);
    static final byte[] END_MAGIC = "TBY-END1".getBytes(StandardCharsets.US_ASCII);
    static final int FOOTER_SIZE = 32;
    static final int MAX_GROUP = 4096;
    private static final int BLOCK_SIZE = 8192;

    private final FileOutputStream file;
    private final OutputStream out;
    private long fileOffset;
    private final byte[] block = new byte[BLOCK_SIZE + MAX_GROUP * 5 + 64];
    private int blockLen;
    private long blockLastHash;
    private long[] indexHash = new long[1024];
    private long[] indexOffset = new long[1024];
    private int blocks;
    private final int[] group = new int[MAX_GROUP];
    private int groupLen;
    private long groupHash;
    private boolean any;
    private long lastHash;
    private int lastId;
    private long pairs;

    SegmentWriter(Path path) throws IOException {
        file = new FileOutputStream(path.toFile());
        out = new BufferedOutputStream(file, 1 << 20);
        out.write(MAGIC);
        fileOffset = MAGIC.length;
    }

    void add(long hash, int id) throws IOException {
        if (any) {
            int cmp = Long.compareUnsigned(hash, lastHash);
            if (cmp < 0 || (cmp == 0 && id < lastId)) {
                throw new IllegalArgumentException("Pairs out of order");
            }
            if (cmp == 0) {
                if (id == lastId) {
                    return;
                }
            } else if (groupLen > 0) {
                flushGroup();
            }
        }
        if (groupLen == 0) {
            groupHash = hash;
        }
        group[groupLen++] = id;
        any = true;
        lastHash = hash;
        lastId = id;
        pairs++;
        if (groupLen == MAX_GROUP) {
            flushGroup();
            endBlock(); // the rest of this hash, if any, must start a block
        }
    }

    private void flushGroup() throws IOException {
        if (blockLen > 0 && groupHash - blockLastHash < 0) {
            endBlock(); // the delta does not fit next to the flag bit
        }
        if (blockLen == 0) {
            if (blocks == indexHash.length) {
                indexHash = Arrays.copyOf(indexHash, blocks * 2);
                indexOffset = Arrays.copyOf(indexOffset, blocks * 2);
            }
            indexHash[blocks] = groupHash;
            indexOffset[blocks] = fileOffset;
            blocks++;
            for (int i = 0; i < 8; i++) {
                block[blockLen++] = (byte) (groupHash >>> (8 * i));
            }
            varint(groupLen);
        } else if (groupLen == 1) {
            varint((groupHash - blockLastHash) << 1 | 1);
        } else {
            varint((groupHash - blockLastHash) << 1);
            varint(groupLen);
        }
        blockLastHash = groupHash;
        varint(group[0]);
        for (int i = 1; i < groupLen; i++) {
            varint(group[i] - group[i - 1]);
        }
        groupLen = 0;
        if (blockLen >= BLOCK_SIZE) {
            endBlock();
        }
    }

    private void varint(long v) {
        while ((v & ~0x7FL) != 0) {
            block[blockLen++] = (byte) (v | 0x80);
            v >>>= 7;
        }
        block[blockLen++] = (byte) v;
    }

    private void endBlock() throws IOException {
        out.write(block, 0, blockLen);
        fileOffset += blockLen;
        blockLen = 0;
    }

    /** Completes the file. Without this call the segment is unusable. */
    void finish() throws IOException {
        if (groupLen > 0) {
            flushGroup();
        }
        endBlock();
        ByteBuffer tail = ByteBuffer.allocate(blocks * 16 + FOOTER_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < blocks; i++) {
            tail.putLong(indexHash[i]).putLong(indexOffset[i]);
        }
        tail.putLong(fileOffset).putLong(blocks).putLong(pairs).put(END_MAGIC);
        out.write(tail.array());
        out.flush();
        file.getFD().sync(); // the state file will name this segment, so it has to be on disk first
        out.close();
    }

    @Override
    public void close() throws IOException {
        out.close();
    }
}

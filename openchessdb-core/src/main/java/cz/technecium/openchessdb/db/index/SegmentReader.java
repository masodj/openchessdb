package cz.technecium.openchessdb.db.index;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Memory-mapped segment written by {@link SegmentWriter}; the block index is held in memory. Thread-safe.
 * It must be closed before its file is deleted or replaced: Windows refuses both for a mapped file.
 */
final class SegmentReader implements AutoCloseable {
    private static final ValueLayout.OfLong I64 = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final Arena arena = Arena.ofShared();
    private boolean closed;
    private final MemorySegment seg;
    private final long[] firstHash;
    /** Block start offsets, plus the end of the last block. */
    private final long[] offset;
    private final long pairs;

    SegmentReader(Path path) throws IOException {
        boolean ok = false;
        try (FileChannel ch = FileChannel.open(path, StandardOpenOption.READ)) {
            long size = ch.size();
            if (size < SegmentWriter.MAGIC.length + SegmentWriter.FOOTER_SIZE) {
                throw new IOException("Truncated index segment: " + path);
            }
            seg = ch.map(FileChannel.MapMode.READ_ONLY, 0, size, arena);
            long footer = size - SegmentWriter.FOOTER_SIZE;
            byte[] magic = seg.asSlice(0, 8).toArray(ValueLayout.JAVA_BYTE);
            byte[] end = seg.asSlice(footer + 24, 8).toArray(ValueLayout.JAVA_BYTE);
            long indexOffset = seg.get(I64, footer);
            long blocks = seg.get(I64, footer + 8);
            if (!Arrays.equals(magic, SegmentWriter.MAGIC) || !Arrays.equals(end, SegmentWriter.END_MAGIC)
                    || blocks < 0 || indexOffset < 8 || indexOffset + blocks * 16 != footer) {
                throw new IOException("Corrupt index segment: " + path);
            }
            pairs = seg.get(I64, footer + 16);
            firstHash = new long[(int) blocks];
            offset = new long[(int) blocks + 1];
            for (int i = 0; i < blocks; i++) {
                firstHash[i] = seg.get(I64, indexOffset + i * 16L);
                offset[i] = seg.get(I64, indexOffset + i * 16L + 8);
            }
            offset[(int) blocks] = indexOffset;
            ok = true;
        } finally {
            if (!ok) {
                close(); // a damaged segment is deleted next, so it must not stay mapped
            }
        }
    }

    /** Releases the mapping; the reader must not be used afterwards. */
    @Override
    public synchronized void close() {
        if (!closed) {
            closed = true;
            arena.close();
        }
    }

    long pairs() {
        return pairs;
    }

    /** Appends the ids stored for the hash, ascending. */
    void lookup(long hash, IntList out) {
        int lo = 0, hi = firstHash.length;
        while (lo < hi) { // first block whose first hash is >= hash
            int mid = (lo + hi) >>> 1;
            if (Long.compareUnsigned(firstHash[mid], hash) < 0) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        // The list may begin inside the block before, and continue as the first group of the following ones.
        if (lo > 0) {
            scanBlock(lo - 1, hash, out);
        }
        for (; lo < firstHash.length && firstHash[lo] == hash; lo++) {
            scanBlock(lo, hash, out);
        }
    }

    private void scanBlock(int block, long hash, IntList out) {
        long pos = offset[block], end = offset[block + 1];
        long h = seg.get(I64, pos);
        pos += 8;
        long count = -1; // -1: a varint count follows
        while (true) {
            int shift;
            byte b;
            if (count < 0) {
                count = 0;
                shift = 0;
                do {
                    b = seg.get(ValueLayout.JAVA_BYTE, pos++);
                    count |= (long) (b & 0x7F) << shift;
                    shift += 7;
                } while (b < 0);
            }
            int cmp = Long.compareUnsigned(h, hash);
            if (cmp > 0) {
                return;
            }
            if (cmp == 0) {
                int id = 0;
                for (long i = 0; i < count; i++) {
                    int delta = 0;
                    shift = 0;
                    do {
                        b = seg.get(ValueLayout.JAVA_BYTE, pos++);
                        delta |= (b & 0x7F) << shift;
                        shift += 7;
                    } while (b < 0);
                    id += delta;
                    out.add(id);
                }
                return;
            }
            while (count > 0) { // skip the ids of another hash
                if (seg.get(ValueLayout.JAVA_BYTE, pos++) >= 0) {
                    count--;
                }
            }
            if (pos >= end) {
                return;
            }
            long v = 0;
            shift = 0;
            do {
                b = seg.get(ValueLayout.JAVA_BYTE, pos++);
                v |= (long) (b & 0x7F) << shift;
                shift += 7;
            } while (b < 0);
            h += v >>> 1;
            count = (v & 1) != 0 ? 1 : -1;
        }
    }

    Cursor cursor() {
        return new Cursor();
    }

    /** Iterates all pairs in file order. */
    final class Cursor {
        long hash;
        int id;
        private long pos, blockEnd;
        private int block = -1;
        private long remaining;

        boolean next() {
            if (remaining == 0) {
                if (pos >= blockEnd) {
                    if (++block >= firstHash.length) {
                        return false;
                    }
                    pos = offset[block];
                    blockEnd = offset[block + 1];
                    hash = seg.get(I64, pos);
                    pos += 8;
                    remaining = varint();
                } else {
                    long v = varint();
                    hash += v >>> 1;
                    remaining = (v & 1) != 0 ? 1 : varint();
                }
                id = 0;
            }
            id += (int) varint();
            remaining--;
            return true;
        }

        private long varint() {
            long v = 0;
            int shift = 0;
            byte b;
            do {
                b = seg.get(ValueLayout.JAVA_BYTE, pos++);
                v |= (long) (b & 0x7F) << shift;
                shift += 7;
            } while (b < 0);
            return v;
        }
    }
}

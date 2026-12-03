package cz.technecium.openchessdb.db.store;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Memory-mapped view of {@code games.hdr} with allocation-free field access by game id.
 * A view is a snapshot: it covers the games that existed when it was obtained from
 * {@link GameStore#headers()}. Reading is thread-safe.
 */
public final class HeaderTable {
    private static final ValueLayout.OfInt I32 = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private static final ValueLayout.OfShort I16 = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    private static final ValueLayout.OfLong I64 = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    private final MemorySegment seg;
    private final int count;

    HeaderTable(MemorySegment seg, int count) {
        this.seg = seg;
        this.count = count;
    }

    private static long at(int id) {
        return (id + 1L) * GameHeader.SIZE;
    }

    public int count() {
        return count;
    }

    public int whiteId(int id) {
        return seg.get(I32, at(id));
    }

    public int blackId(int id) {
        return seg.get(I32, at(id) + 4);
    }

    public int eventId(int id) {
        return seg.get(I32, at(id) + 8);
    }

    public int siteId(int id) {
        return seg.get(I32, at(id) + 12);
    }

    public int date(int id) {
        return seg.get(I32, at(id) + 16);
    }

    public int year(int id) {
        return date(id) >>> 9;
    }

    public int round(int id) {
        return seg.get(I16, at(id) + 20) & 0xFFFF;
    }

    /** The part of the round after the dot, e.g. 2 for round "3.2"; 0 if there is none. */
    public int subround(int id) {
        return seg.get(I16, at(id) + 44) & 0xFFFF;
    }

    public int whiteElo(int id) {
        return seg.get(I16, at(id) + 22) & 0xFFFF;
    }

    public int blackElo(int id) {
        return seg.get(I16, at(id) + 24) & 0xFFFF;
    }

    public int eco(int id) {
        return seg.get(I16, at(id) + 26) & 0xFFFF;
    }

    public int plyCount(int id) {
        return seg.get(I16, at(id) + 28) & 0xFFFF;
    }

    public int result(int id) {
        return seg.get(ValueLayout.JAVA_BYTE, at(id) + 30) & 0xFF;
    }

    public int flags(int id) {
        return seg.get(ValueLayout.JAVA_BYTE, at(id) + 31) & 0xFF;
    }

    public boolean deleted(int id) {
        return (flags(id) & GameHeader.FLAG_DELETED) != 0;
    }

    public long movesOffset(int id) {
        return seg.get(I64, at(id) + 32);
    }

    public int movesLen(int id) {
        return seg.get(I32, at(id) + 40);
    }

    public GameHeader get(int id) {
        return GameHeader.read(seg.asSlice(at(id), GameHeader.SIZE).asByteBuffer().order(ByteOrder.LITTLE_ENDIAN));
    }

    void put(int id, GameHeader h) {
        byte[] rec = new byte[GameHeader.SIZE];
        h.write(ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN));
        MemorySegment.copy(rec, 0, seg, ValueLayout.JAVA_BYTE, at(id), rec.length);
    }

    void force() {
        seg.force();
    }
}

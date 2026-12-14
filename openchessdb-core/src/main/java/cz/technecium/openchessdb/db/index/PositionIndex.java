package cz.technecium.openchessdb.db.index;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.store.GameCodec;
import cz.technecium.openchessdb.db.store.GameHeader;
import cz.technecium.openchessdb.db.store.GameStore;
import cz.technecium.openchessdb.db.store.HeaderTable;
import cz.technecium.openchessdb.db.util.Ordered;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

/**
 * Index from position hash ({@link Board#hash()}) to the games whose main line reaches the position.
 *
 * <p>Lives in {@code <db>/pos} and is fully derived from the game store: it can be deleted and
 * rebuilt at any time. It consists of immutable sorted segments, each covering a contiguous range
 * of game ids, plus an in-memory table for the newest games. Nothing is logged for that table: on
 * open, the games after the last segment are simply replayed. The file {@code pos/index} lists the
 * segments and the number of games they cover.
 *
 * <p>Deleted games stay in the segments until a {@link #compact()} and are filtered out of results.
 */
public final class PositionIndex implements AutoCloseable {
    /** Tuning knobs; the defaults suit real databases, tests shrink them. */
    record Config(int memtablePairs, int bucketPairs, int maxSegments) {
        static final Config DEFAULT = new Config(1 << 20, 4 << 20, 8);
    }

    private static final int BATCH_GAMES = 2048;
    private static final int MAX_BUCKET_BITS = 8;
    private static final int PAIR_BYTES = 12;

    private final GameStore store;
    private final Path dir;
    private final Config config;
    private final List<String> segmentNames = new ArrayList<>();
    private final List<SegmentReader> segments = new ArrayList<>();
    /** Games with id below this are in the segments. */
    private int indexed;
    /** Games with id below this are in the segments or in the memtable. */
    private int covered;
    private long[] memKeys = new long[1024];
    private int[] memIds = new int[1024];
    private int memLen;
    private int nextSeq = 1;
    /**
     * Games whose moves were replaced after they went into a segment. Their entries in the segments
     * describe the old moves and are ignored; the positions of their current moves are kept in the
     * memtable instead. Always ids below {@link #indexed}; emptied by {@link #rebuild()}.
     */
    private final java.util.TreeSet<Integer> replaced = new java.util.TreeSet<>();

    private PositionIndex(GameStore store, Config config) {
        this.store = store;
        this.dir = store.dir().resolve("pos");
        this.config = config;
        store.closeWith(this); // the segments are mapped files and must be released together with the store
    }

    /** Opens the index of a store and brings it up to date, which indexes any games added since last time. */
    public static PositionIndex open(GameStore store) throws IOException {
        return open(store, Config.DEFAULT);
    }

    static PositionIndex open(GameStore store, Config config) throws IOException {
        PositionIndex index = new PositionIndex(store, config);
        index.load();
        index.refresh();
        return index;
    }

    private void load() throws IOException {
        Files.createDirectories(dir);
        Path state = dir.resolve("index");
        if (Files.exists(state)) {
            for (String line : Files.readAllLines(state)) {
                if (line.startsWith("indexed=")) {
                    indexed = Integer.parseInt(line.substring(8));
                } else if (line.startsWith("segment=")) {
                    segmentNames.add(line.substring(8));
                } else if (line.startsWith("replaced=")) {
                    replaced.add(Integer.parseInt(line.substring(9)));
                }
            }
        }
        if (indexed > store.count()) {
            // The store lost games after a crash and their ids may get reused: start over.
            indexed = 0;
            segmentNames.clear();
            replaced.clear();
            saveState();
        }
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                String name = f.getFileName().toString();
                if (name.startsWith("seg-") && name.endsWith(".idx")) {
                    nextSeq = Math.max(nextSeq, Integer.parseInt(name.substring(4, name.length() - 4)) + 1);
                }
                if (!name.equals("index") && !segmentNames.contains(name)) {
                    Files.delete(f); // leftovers of an interrupted build
                }
            }
        }
        try {
            for (String name : segmentNames) {
                segments.add(new SegmentReader(dir.resolve(name)));
            }
        } catch (IOException | RuntimeException e) {
            // A missing or damaged segment. The index is derived data: drop it, refresh() builds it again.
            reset();
        }
        covered = indexed;
        addReplacedToMemtable();
    }

    /**
     * Tells the index that the moves of a game are about to be replaced under the same id. Call it
     * before the store is changed: what it writes down makes the index right whether the change
     * then happens or not.
     */
    public void gameWillChange(int id) throws IOException {
        refresh();
        if (id < indexed && replaced.add(id)) {
            saveState();
        }
    }

    /** Tells the index that the moves of the game were replaced; {@link #gameWillChange} must have been called before. */
    public void gameChanged(int id) throws IOException {
        if (id >= covered) {
            return; // not hashed yet: refresh() will take its moves as they are now
        }
        int kept = 0;
        for (int i = 0; i < memLen; i++) { // the positions of its old moves
            if (memIds[i] != id) {
                memKeys[kept] = memKeys[i];
                memIds[kept++] = memIds[i];
            }
        }
        memLen = kept;
        append(hashGames(store.headers(), store.moves(), id, id + 1));
        // Replaced games stay in the memtable and are hashed at every start. A few thousand are
        // nothing; beyond that it is cheaper to build the index once more, which takes them all in.
        if (replaced.size() > Math.max(8, config.memtablePairs / 256)) {
            rebuild();
        }
    }

    /** The current positions of the replaced games go into the memtable: at a start, and whenever it was emptied. */
    private void addReplacedToMemtable() throws IOException {
        if (replaced.isEmpty()) {
            return;
        }
        HeaderTable t = store.headers();
        MemorySegment moves = store.moves();
        for (int id : replaced) {
            append(hashGames(t, moves, id, id + 1));
        }
    }

    private void append(Pairs p) {
        if (memLen + p.n > memKeys.length) {
            int cap = Math.max(memLen + p.n, memKeys.length * 2);
            memKeys = Arrays.copyOf(memKeys, cap);
            memIds = Arrays.copyOf(memIds, cap);
        }
        System.arraycopy(p.keys, 0, memKeys, memLen, p.n);
        System.arraycopy(p.ids, 0, memIds, memLen, p.n);
        memLen += p.n;
    }

    /** Releases the mapped segment files. The store does this when it is closed. */
    @Override
    public void close() {
        closeSegments();
    }

    /** Unmaps the segments, so that their files can be deleted - Windows refuses that for a mapped file. */
    private void closeSegments() {
        for (SegmentReader s : segments) {
            s.close();
        }
        segments.clear();
    }

    private void reset() throws IOException {
        replaced.clear();
        closeSegments();
        segmentNames.clear();
        indexed = 0;
        saveState();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                if (!f.getFileName().toString().equals("index")) {
                    Files.delete(f);
                }
            }
        }
    }

    /** Builds the index of a store from scratch without reading the existing one, however damaged it is. */
    public static PositionIndex rebuilt(GameStore store) throws IOException {
        PositionIndex index = new PositionIndex(store, Config.DEFAULT);
        Files.createDirectories(index.dir);
        index.reset();
        index.rebuild();
        return index;
    }

    private void saveState() throws IOException {
        StringBuilder sb = new StringBuilder("indexed=" + indexed + "\n");
        for (String name : segmentNames) {
            sb.append("segment=").append(name).append('\n');
        }
        for (int id : replaced) {
            sb.append("replaced=").append(id).append('\n');
        }
        Path tmp = dir.resolve("index.tmp");
        Files.writeString(tmp, sb);
        Files.move(tmp, dir.resolve("index"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public int segmentCount() {
        return segments.size();
    }

    /** Number of (position, game) pairs in the segments. */
    public long pairCount() {
        long n = 0;
        for (SegmentReader s : segments) {
            n += s.pairs();
        }
        return n;
    }

    /**
     * Indexes games added to the store since the last call. {@link #lookup} does this itself; call
     * it directly to pay the cost of a large import at a chosen moment.
     */
    public void refresh() throws IOException {
        refresh(null);
    }

    /** @param percent told how much of the work is done, from 0 to 100, while a large addition is indexed; or null */
    public void refresh(java.util.function.IntConsumer percent) throws IOException {
        int count = store.count();
        if (covered == count) {
            return;
        }
        HeaderTable t = store.headers();
        long pending = memLen + pairs(t, covered, count);
        if (pending > config.memtablePairs) {
            // the last percent is for what follows the segment: merging the segments, if they are too many
            addSegment(buildSegment(indexed, count, percent == null ? null : p -> percent.accept(Math.min(99, p))));
            memLen = 0;
            indexed = covered = count;
            saveState();
            addReplacedToMemtable(); // they are in no segment
            if (segments.size() > config.maxSegments) {
                compact();
            }
            if (percent != null) {
                percent.accept(100);
            }
        } else {
            append(hashGames(t, store.moves(), covered, count));
            covered = count;
        }
    }

    /** Throws the index away and builds it again from the games. */
    public void rebuild() throws IOException {
        List<String> old = new ArrayList<>(segmentNames);
        segmentNames.clear();
        replaced.clear(); // everything is hashed anew from the moves as they are
        closeSegments();
        memLen = 0;
        indexed = covered = 0;
        saveState();
        for (String name : old) {
            Files.deleteIfExists(dir.resolve(name));
        }
        int count = store.count();
        addSegment(buildSegment(0, count, null));
        indexed = covered = count;
        saveState();
    }

    /** Merges all segments into one, dropping the entries of deleted games. */
    public void compact() throws IOException {
        if (segments.isEmpty()) {
            return;
        }
        HeaderTable t = store.headers();
        String name = newSegmentName();
        SegmentReader.Cursor[] cursors = new SegmentReader.Cursor[segments.size()];
        boolean[] live = new boolean[cursors.length];
        for (int i = 0; i < cursors.length; i++) {
            cursors[i] = segments.get(i).cursor();
            live[i] = cursors[i].next();
        }
        try (SegmentWriter w = new SegmentWriter(dir.resolve(name))) {
            while (true) {
                int min = -1;
                for (int i = 0; i < cursors.length; i++) {
                    if (!live[i]) continue;
                    if (min < 0) {
                        min = i;
                        continue;
                    }
                    int cmp = Long.compareUnsigned(cursors[i].hash, cursors[min].hash);
                    if (cmp < 0 || (cmp == 0 && cursors[i].id < cursors[min].id)) {
                        min = i;
                    }
                }
                if (min < 0) {
                    break;
                }
                if (!t.deleted(cursors[min].id) && !replaced.contains(cursors[min].id)) {
                    w.add(cursors[min].hash, cursors[min].id);
                }
                live[min] = cursors[min].next();
            }
            w.finish();
        }
        List<String> old = new ArrayList<>(segmentNames);
        segmentNames.clear();
        closeSegments();
        addSegment(name);
        saveState();
        for (String o : old) {
            Files.deleteIfExists(dir.resolve(o));
        }
    }

    /**
     * Ids of the games (not deleted) whose main line contains the position, ascending.
     * The hash identifies the position only up to a 64-bit collision; replay a game to be certain.
     */
    public int[] lookup(long hash) throws IOException {
        refresh();
        IntList out = new IntList();
        for (SegmentReader s : segments) {
            s.lookup(hash, out);
        }
        if (!replaced.isEmpty()) { // what the segments say about replaced games is about their old moves
            int n = 0;
            for (int i = 0; i < out.n; i++) {
                if (!replaced.contains(out.a[i])) {
                    out.a[n++] = out.a[i];
                }
            }
            out.n = n;
        }
        for (int i = 0; i < memLen; i++) {
            if (memKeys[i] == hash) {
                out.add(memIds[i]);
            }
        }
        // Segments cover ascending id ranges and the memtable follows them, so this is normally sorted already.
        boolean sorted = true;
        for (int i = 1; i < out.n && sorted; i++) {
            sorted = out.a[i - 1] <= out.a[i];
        }
        if (!sorted) {
            Arrays.sort(out.a, 0, out.n);
        }
        HeaderTable t = store.headers();
        int n = 0;
        for (int i = 0; i < out.n; i++) {
            int id = out.a[i];
            if ((n == 0 || out.a[n - 1] != id) && !t.deleted(id)) {
                out.a[n++] = id;
            }
        }
        return Arrays.copyOf(out.a, n);
    }

    private void addSegment(String name) throws IOException {
        segmentNames.add(name);
        segments.add(new SegmentReader(dir.resolve(name)));
    }

    private String newSegmentName() {
        return String.format("seg-%06d.idx", nextSeq++);
    }

    // --- hashing games ---

    private record Pairs(long[] keys, int[] ids, int n) {}

    private static long pairs(HeaderTable t, int from, int to) {
        long n = 0;
        for (int id = from; id < to; id++) {
            if (!t.deleted(id)) {
                n += t.plyCount(id) + 1;
            }
        }
        return n;
    }

    /** Hashes of every main-line position (start position included) of the games in [from, to), in game order. */
    private static Pairs hashGames(HeaderTable t, MemorySegment moves, int from, int to) {
        int total = (int) pairs(t, from, to);
        long[] keys = new long[total];
        int[] ids = new int[total];
        Board board = Board.start();
        int[] legal = new int[Board.MAX_MOVES];
        byte[] line = new byte[0xFFFF];
        int n = 0;
        for (int id = from; id < to; id++) {
            if (t.deleted(id)) {
                continue;
            }
            int plies = t.plyCount(id);
            long offset = t.movesOffset(id);
            if ((t.flags(id) & GameHeader.FLAG_CUSTOM_START) != 0) {
                byte[] record = new byte[t.movesLen(id)];
                MemorySegment.copy(moves, ValueLayout.JAVA_BYTE, offset, record, 0, record.length);
                board.copyFrom(Board.fromStoredFen(GameCodec.startFen(record, plies),
                        (t.flags(id) & GameHeader.FLAG_CHESS960) != 0));
            } else {
                board.setStart();
            }
            MemorySegment.copy(moves, ValueLayout.JAVA_BYTE, offset, line, 0, plies);
            keys[n] = board.hash();
            ids[n++] = id;
            for (int i = 0; i < plies; i++) {
                int count = board.legalMoves(legal);
                int idx = line[i] & 0xFF;
                if (idx == GameCodec.NULL_MOVE ? !board.canPass() : idx >= count) {
                    throw new IllegalStateException("Corrupt move data in game " + id + " at ply " + (i + 1));
                }
                // after a null move the position is that before it with the other side to move: also a position of the game
                board.make(idx == GameCodec.NULL_MOVE ? cz.technecium.openchessdb.db.chess.Move.NULL : legal[idx]);
                keys[n] = board.hash();
                ids[n++] = id;
            }
        }
        return new Pairs(keys, ids, n);
    }

    // --- bulk build: partition by the top hash bits into temp files, sort each bucket, write in bucket order ---

    /** Hashing the games is so much of building a segment, in percent; sorting the buckets is the rest. */
    private static final int HASHING_PERCENT = 60;

    private String buildSegment(int from, int to, java.util.function.IntConsumer percent) throws IOException {
        long[] done = new long[2]; // pairs hashed, and the percentage told last
        HeaderTable t = store.headers();
        MemorySegment moves = store.moves();
        long total = pairs(t, from, to);
        int b0 = 0;
        while (b0 < MAX_BUCKET_BITS && (total >> b0) > config.bucketPairs) {
            b0++;
        }
        final int bits = b0;
        int buckets = 1 << bits;
        int shift = 64 - bits;
        Path[] files = new Path[buckets];
        FileChannel[] channels = new FileChannel[buckets];
        ByteBuffer[] buffers = new ByteBuffer[buckets];
        String name = newSegmentName();
        try {
            for (int b = 0; b < buckets; b++) {
                files[b] = dir.resolve("tmp-" + name + "-" + b);
                channels[b] = FileChannel.open(files[b], StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.READ, StandardOpenOption.WRITE);
                buffers[b] = ByteBuffer.allocate(PAIR_BYTES * 8192).order(ByteOrder.LITTLE_ENDIAN);
            }
            // 1. hash the games on all cores, spread the pairs over the buckets in game order
            Iterator<Callable<Pairs>> hashTasks = new Iterator<>() {
                private int next = from;

                @Override
                public boolean hasNext() {
                    return next < to;
                }

                @Override
                public Callable<Pairs> next() {
                    int a = next, b = Math.min(to, a + BATCH_GAMES);
                    next = b;
                    return () -> hashGames(t, moves, a, b);
                }
            };
            Ordered.run(hashTasks, Ordered.defaultPending(), p -> {
                for (int i = 0; i < p.n; i++) {
                    long key = p.keys[i];
                    int b = bits == 0 ? 0 : (int) (key >>> shift);
                    ByteBuffer buf = buffers[b];
                    if (!buf.hasRemaining()) {
                        drain(buf, channels[b]);
                    }
                    buf.putLong(key).putInt(p.ids[i]);
                }
                done[0] += p.n;
                tell(percent, done, (int) (done[0] * HASHING_PERCENT / Math.max(1, total)));
            });
            for (int b = 0; b < buckets; b++) {
                drain(buffers[b], channels[b]);
            }

            // 2. sort the buckets (a few at a time) and append them in order
            Iterator<Callable<Pairs>> sortTasks = new Iterator<>() {
                private int next;

                @Override
                public boolean hasNext() {
                    return next < buckets;
                }

                @Override
                public Callable<Pairs> next() {
                    FileChannel ch = channels[next++];
                    return () -> sortBucket(ch, shift);
                }
            };
            try (SegmentWriter w = new SegmentWriter(dir.resolve(name))) {
                int[] sorted = new int[1];
                Ordered.run(sortTasks, 3, p -> {
                    for (int i = 0; i < p.n; i++) {
                        w.add(p.keys[i], p.ids[i]);
                    }
                    tell(percent, done, HASHING_PERCENT + ++sorted[0] * (100 - HASHING_PERCENT) / buckets);
                });
                w.finish();
            }
        } finally {
            for (int b = 0; b < buckets; b++) {
                if (channels[b] != null) {
                    channels[b].close();
                    Files.deleteIfExists(files[b]);
                }
            }
        }
        return name;
    }

    /** Passes the percentage on if it is another one than the last. */
    private static void tell(java.util.function.IntConsumer percent, long[] done, int now) {
        now = Math.min(99, now);
        if (percent != null && now != done[1]) {
            done[1] = now;
            percent.accept(now);
        }
    }

    private static void drain(ByteBuffer buf, FileChannel ch) throws IOException {
        buf.flip();
        while (buf.hasRemaining()) {
            ch.write(buf);
        }
        buf.clear();
    }

    private static Pairs sortBucket(FileChannel ch, int keyBits) throws IOException {
        int n = (int) (ch.size() / PAIR_BYTES);
        long[] keys = new long[n];
        int[] ids = new int[n];
        ByteBuffer buf = ByteBuffer.allocate(PAIR_BYTES * 16384).order(ByteOrder.LITTLE_ENDIAN);
        long pos = 0;
        for (int i = 0; i < n; ) {
            buf.clear().limit((int) Math.min(buf.capacity(), (long) (n - i) * PAIR_BYTES));
            while (buf.hasRemaining()) { // a read may return less than asked for
                int read = ch.read(buf, pos);
                if (read <= 0) {
                    throw new IOException("Short read of index bucket");
                }
                pos += read;
            }
            buf.flip();
            while (buf.remaining() >= PAIR_BYTES) {
                keys[i] = buf.getLong();
                ids[i++] = buf.getInt();
            }
        }
        return radixSort(keys, ids, n, keyBits);
    }

    /**
     * Stable LSD radix sort by the low {@code keyBits} bits of the key (unsigned). The ids of equal
     * keys keep their input order, which is ascending because buckets are filled in game order.
     */
    static Pairs radixSort(long[] keys, int[] ids, int n, int keyBits) {
        final int digitBits = 11, radix = 1 << digitBits, mask = radix - 1;
        long[] keys2 = new long[n];
        int[] ids2 = new int[n];
        int[] count = new int[radix];
        for (int shift = 0; shift < keyBits; shift += digitBits) {
            Arrays.fill(count, 0);
            for (int i = 0; i < n; i++) {
                count[(int) (keys[i] >>> shift) & mask]++;
            }
            int sum = 0;
            boolean single = false;
            for (int d = 0; d < radix; d++) {
                int c = count[d];
                single |= c == n;
                count[d] = sum;
                sum += c;
            }
            if (single) {
                continue; // every key has the same digit here
            }
            for (int i = 0; i < n; i++) {
                int p = count[(int) (keys[i] >>> shift) & mask]++;
                keys2[p] = keys[i];
                ids2[p] = ids[i];
            }
            long[] tk = keys;
            keys = keys2;
            keys2 = tk;
            int[] ti = ids;
            ids = ids2;
            ids2 = ti;
        }
        return new Pairs(keys, ids, n);
    }
}

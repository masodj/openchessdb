package cz.technecium.openchessdb.db.store;

import java.io.Closeable;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * The database directory: the source-of-truth files (everything else is derived and rebuildable).
 *
 * <pre>
 * manifest    text, "format=1"
 * games.hdr   48-byte file header, then one {@link GameHeader} per game; game id = record index
 * moves.dat   8-byte magic, then append-only game records (see {@link GameCodec})
 * names.dat   {@link NameDictionary}
 * dirty       empty marker, present only between an append and the next commit
 * </pre>
 *
 * <p>Game ids are never reused or renumbered. One process may have a store open at a time;
 * instances are not thread-safe.
 */
public final class GameStore implements Closeable {
    private static final String MANIFEST = "format=1\n";
    private static final byte[] HDR_MAGIC = "TBY-HDR1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] MOV_MAGIC = "TBY-MOV1".getBytes(StandardCharsets.US_ASCII);

    public interface HeaderVisitor {
        /** @return false to stop the scan */
        boolean visit(int id, GameHeader header);
    }

    private final NameDictionary names;
    private final AppendFile moves;
    private final AppendFile hdr;
    private final Path dir;
    private HeaderTable table;
    private long tableSize;
    private MemorySegment movesMap;
    private final java.util.List<AutoCloseable> dependents = new java.util.ArrayList<>();
    private long movesMapSize;
    /** Something was appended since the last commit; mirrored by the marker file {@code dirty}. */
    private boolean dirty;

    private GameStore(Path dir, NameDictionary names, AppendFile moves, AppendFile hdr) {
        this.dir = dir;
        this.names = names;
        this.moves = moves;
        this.hdr = hdr;
        // A header must never reach the file before the names and moves it points to.
        hdr.beforeFlush(() -> {
            names.flush();
            moves.flush();
        });
    }

    /** Opens the database in {@code dir}, creating it if the directory is missing or empty. */
    public static GameStore open(Path dir) throws IOException {
        Files.createDirectories(dir);
        Path manifest = dir.resolve("manifest");
        if (Files.exists(manifest)) {
            if (!Files.readString(manifest).equals(MANIFEST)) {
                throw new IOException("Unsupported database format in " + manifest);
            }
        } else {
            Files.writeString(manifest, MANIFEST);
        }
        NameDictionary names = new NameDictionary(dir.resolve("names.dat"));
        AppendFile moves = null, hdr = null;
        try {
            moves = openWithMagic(dir.resolve("moves.dat"), MOV_MAGIC, MOV_MAGIC.length);
            hdr = openWithMagic(dir.resolve("games.hdr"), HDR_MAGIC, GameHeader.SIZE);
            GameStore store = new GameStore(dir, names, moves, hdr);
            store.recover();
            return store;
        } catch (IOException | RuntimeException e) {
            names.close();
            if (moves != null) moves.close();
            if (hdr != null) hdr.close();
            throw e;
        }
    }

    private static AppendFile openWithMagic(Path path, byte[] magic, int headerSize) throws IOException {
        AppendFile f = new AppendFile(path);
        if (f.size() == 0) {
            f.write(Arrays.copyOf(magic, headerSize));
            return f;
        }
        ByteBuffer b = ByteBuffer.allocate(magic.length);
        if (f.size() >= headerSize) {
            f.read(0, b);
        }
        if (!Arrays.equals(b.array(), magic)) {
            f.close();
            throw new IOException("Bad file magic: " + path);
        }
        return f;
    }

    /**
     * Drops what a crash left behind: a partial header, or headers whose moves or names never
     * reached the disk. The marker file {@code dirty} exists from the first append after a commit
     * until the next commit; finding it at open means the last session died in between, and only
     * then is every header checked.
     */
    private void recover() throws IOException {
        long size = hdr.size();
        if (size % GameHeader.SIZE != 0) {
            hdr.truncate(size - size % GameHeader.SIZE);
        }
        Path marker = dir.resolve("dirty");
        if (Files.exists(marker)) {
            // Plain reads: the file must not be mapped while it can still be truncated.
            int n = count();
            int players = names.size(NameDictionary.PLAYER), events = names.size(NameDictionary.EVENT),
                    sites = names.size(NameDictionary.SITE);
            ByteBuffer chunk = ByteBuffer.allocate(4096 * GameHeader.SIZE).order(ByteOrder.LITTLE_ENDIAN);
            scan:
            for (int id = 0; id < n; ) {
                int k = Math.min(4096, n - id);
                chunk.clear().limit(k * GameHeader.SIZE);
                hdr.read(position(id), chunk);
                chunk.flip();
                for (int j = 0; j < k; j++, id++) {
                    GameHeader h = GameHeader.read(chunk);
                    // Ids are positional, so everything from the first broken game on has to go.
                    if (h.whiteId() < 0 || h.whiteId() >= players || h.blackId() < 0 || h.blackId() >= players
                            || h.eventId() < 0 || h.eventId() >= events || h.siteId() < 0 || h.siteId() >= sites
                            || h.movesOffset() < 0 || h.movesOffset() + h.movesLen() > moves.size()) {
                        hdr.truncate(position(id));
                        break scan;
                    }
                }
            }
            hdr.force();
            Files.delete(marker);
        }
        // Plain reads here: the file must not be mapped while it can still be truncated.
        ByteBuffer one = ByteBuffer.allocate(GameHeader.SIZE).order(ByteOrder.LITTLE_ENDIAN);
        while (count() > 0) {
            one.clear();
            hdr.read(position(count() - 1), one);
            one.flip();
            GameHeader last = GameHeader.read(one);
            if (last.movesOffset() + last.movesLen() <= moves.size()) {
                break;
            }
            hdr.truncate(hdr.size() - GameHeader.SIZE);
        }
    }

    public NameDictionary names() {
        return names;
    }

    /** Number of game ids in use, including deleted games. */
    public int count() {
        return (int) (hdr.size() / GameHeader.SIZE) - 1;
    }

    /** Appends a game and returns its id; the header's moves offset and length are filled in here. */
    public int add(GameHeader header, byte[] movesRecord) throws IOException {
        markDirty();
        long offset = moves.size();
        moves.write(movesRecord);
        byte[] rec = new byte[GameHeader.SIZE];
        header.withMoves(offset, movesRecord.length).write(ByteBuffer.wrap(rec).order(ByteOrder.LITTLE_ENDIAN));
        hdr.write(rec);
        return count() - 1;
    }

    public Path dir() {
        return dir;
    }

    /** Memory-mapped headers of all games added so far; see {@link HeaderTable}. */
    public HeaderTable headers() throws IOException {
        if (table == null || tableSize != hdr.size()) {
            table = new HeaderTable(hdr.map(FileChannel.MapMode.READ_WRITE), count());
            tableSize = hdr.size();
        }
        return table;
    }

    /** Read-only mapping of {@code moves.dat} as it is now; {@link GameHeader#movesOffset()} indexes into it. */
    public MemorySegment moves() throws IOException {
        if (movesMap == null || movesMapSize != moves.size()) {
            movesMap = moves.map(FileChannel.MapMode.READ_ONLY);
            movesMapSize = moves.size();
        }
        return movesMap;
    }

    public GameHeader header(int id) throws IOException {
        checkId(id);
        return headers().get(id);
    }

    /**
     * Overwrites a game's header in place. Only for changes that keep the main line: metadata, or a
     * new moves record with the same moves. A changed main line is a delete plus {@link #add}.
     */
    public void updateHeader(int id, GameHeader header) throws IOException {
        checkId(id);
        headers().put(id, header);
    }

    /**
     * Gives a game a new moves record and header while keeping its id. Only for edits that keep the
     * main line and start position (tags, comments, variations), because the position index is not
     * told. The old record stays in moves.dat as garbage.
     */
    public void replace(int id, GameHeader header, byte[] movesRecord) throws IOException {
        checkId(id);
        markDirty();
        long offset = moves.size();
        moves.write(movesRecord);
        updateHeader(id, header.withMoves(offset, movesRecord.length));
    }

    /** Marks a game deleted. Its id stays taken and its data stays on disk until a compaction. */
    public void delete(int id) throws IOException {
        GameHeader h = header(id);
        updateHeader(id, h.withFlags(h.flags() | GameHeader.FLAG_DELETED));
    }

    /** Takes the mark of a deleted game away again: its data was on disk all the while. */
    public void undelete(int id) throws IOException {
        GameHeader h = header(id);
        updateHeader(id, h.withFlags(h.flags() & ~GameHeader.FLAG_DELETED));
    }

    public byte[] movesRecord(GameHeader header) throws IOException {
        byte[] rec = new byte[header.movesLen()];
        MemorySegment.copy(moves(), ValueLayout.JAVA_BYTE, header.movesOffset(), rec, 0, rec.length);
        return rec;
    }

    /** Visits the headers of all games that are not deleted, in id order. */
    public void scan(HeaderVisitor visitor) throws IOException {
        HeaderTable t = headers();
        for (int id = 0; id < t.count(); id++) {
            if (!t.deleted(id) && !visitor.visit(id, t.get(id))) {
                return;
            }
        }
    }

    /** Makes everything written so far durable. Moves and names go first, so a header never points at nothing. */
    public void commit() throws IOException {
        names.force();
        moves.force();
        if (table != null) {
            table.force();
        }
        hdr.force();
        if (dirty) {
            Files.deleteIfExists(dir.resolve("dirty"));
            dirty = false;
        }
    }

    private void markDirty() throws IOException {
        if (!dirty) {
            Files.write(dir.resolve("dirty"), new byte[0]);
            dirty = true;
        }
    }

    private static long position(int id) {
        return (id + 1L) * GameHeader.SIZE;
    }

    private void checkId(int id) {
        if (id < 0 || id >= count()) {
            throw new IndexOutOfBoundsException("No game with id " + id);
        }
    }

    /** Registers something that lives on this store's files (the position index) to be closed with the store. */
    public void closeWith(AutoCloseable dependent) {
        dependents.add(dependent);
    }

    @Override
    public void close() throws IOException {
        try {
            commit();
        } finally {
            for (AutoCloseable dependent : dependents) {
                try {
                    dependent.close();
                } catch (Exception e) {
                    // releasing its files is all it does; the store's own files still have to be closed
                }
            }
            dependents.clear();
            table = null;     // their mappings end with the files below
            movesMap = null;
            try {
                names.close();
            } finally {
                try {
                    moves.close();
                } finally {
                    hdr.close();
                }
            }
        }
    }
}

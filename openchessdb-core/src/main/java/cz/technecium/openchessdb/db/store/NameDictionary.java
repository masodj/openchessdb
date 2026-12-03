package cz.technecium.openchessdb.db.store;

import java.io.Closeable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * String dictionaries for players, events and sites ({@code names.dat}), held fully in memory.
 *
 * <p>The file is an append-only log after an 8-byte magic. A name's id is its ordinal among the
 * "add" records of its kind:
 *
 * <pre>
 * add:    u8 kind         u16 len, utf8
 * rename: u8 kind | 0x80  u32 id, u16 len, utf8
 * </pre>
 */
public final class NameDictionary implements Closeable {
    public static final int PLAYER = 0, EVENT = 1, SITE = 2;
    private static final int KINDS = 3;
    private static final int MAX_BYTES = 0xFFFF;
    private static final byte[] MAGIC = "TBY-NAM1".getBytes(StandardCharsets.US_ASCII);

    private final AppendFile file;
    private final List<List<String>> names = new ArrayList<>();
    private final List<Map<String, Integer>> ids = new ArrayList<>();

    NameDictionary(Path path) throws IOException {
        for (int k = 0; k < KINDS; k++) {
            names.add(new ArrayList<>());
            ids.add(new HashMap<>());
        }
        byte[] data = Files.exists(path) ? Files.readAllBytes(path) : new byte[0];
        file = new AppendFile(path);
        if (data.length == 0) {
            file.write(MAGIC);
        } else {
            if (data.length < MAGIC.length || !Arrays.equals(data, 0, MAGIC.length, MAGIC, 0, MAGIC.length)) {
                file.close();
                throw new IOException("Not a name dictionary: " + path);
            }
            int valid = load(data);
            if (valid < data.length) {
                file.truncate(valid); // half-written record after a crash
            }
        }
    }

    private int load(byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        b.position(MAGIC.length);
        int valid = b.position();
        while (b.remaining() >= 3) {
            int kind = b.get() & 0xFF;
            boolean rename = (kind & 0x80) != 0;
            kind &= 0x7F;
            if (kind >= KINDS) {
                throw new IOException("Corrupt name dictionary at offset " + valid);
            }
            int id = -1;
            if (rename) {
                if (b.remaining() < 6) break;
                id = b.getInt();
            }
            int len = b.getShort() & 0xFFFF;
            if (b.remaining() < len) break;
            String name = new String(data, b.position(), len, StandardCharsets.UTF_8);
            b.position(b.position() + len);
            if (rename) {
                if (id < 0 || id >= names.get(kind).size()) {
                    throw new IOException("Corrupt name dictionary at offset " + valid);
                }
                ids.get(kind).remove(names.get(kind).set(id, name));
                ids.get(kind).put(name, id);
            } else {
                ids.get(kind).put(name, names.get(kind).size());
                names.get(kind).add(name);
            }
            valid = b.position();
        }
        return valid;
    }

    public int size(int kind) {
        return names.get(kind).size();
    }

    public String get(int kind, int id) {
        return names.get(kind).get(id);
    }

    /** @return the id of the name, or -1 if it is not in the dictionary */
    public int find(int kind, String name) {
        Integer id = ids.get(kind).get(name);
        return id == null ? -1 : id;
    }

    /** Returns the id of the name, adding it if needed. */
    public int intern(int kind, String name) throws IOException {
        Integer id = ids.get(kind).get(name);
        if (id != null) {
            return id;
        }
        byte[] utf8 = encode(name);
        ByteBuffer b = ByteBuffer.allocate(3 + utf8.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) kind).putShort((short) utf8.length).put(utf8);
        file.write(b.array());
        int newId = names.get(kind).size();
        names.get(kind).add(name);
        ids.get(kind).put(name, newId);
        return newId;
    }

    /**
     * Changes the text of a name; every game referring to the id follows.
     *
     * @throws IllegalArgumentException if another id already has the new name (that is a merge, not a rename)
     */
    public void rename(int kind, int id, String newName) throws IOException {
        String old = names.get(kind).get(id);
        if (old.equals(newName)) {
            return;
        }
        if (ids.get(kind).containsKey(newName)) {
            throw new IllegalArgumentException("Name already exists: " + newName);
        }
        byte[] utf8 = encode(newName);
        ByteBuffer b = ByteBuffer.allocate(7 + utf8.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) (kind | 0x80)).putInt(id).putShort((short) utf8.length).put(utf8);
        file.write(b.array());
        names.get(kind).set(id, newName);
        ids.get(kind).remove(old);
        ids.get(kind).put(newName, id);
    }

    private static byte[] encode(String name) {
        byte[] utf8 = name.getBytes(StandardCharsets.UTF_8);
        if (utf8.length > MAX_BYTES) {
            throw new IllegalArgumentException("Name longer than " + MAX_BYTES + " bytes");
        }
        return utf8;
    }

    void flush() throws IOException {
        file.flush();
    }

    void force() throws IOException {
        file.force();
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}

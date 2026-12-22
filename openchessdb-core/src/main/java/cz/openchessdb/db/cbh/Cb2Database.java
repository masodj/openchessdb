package cz.openchessdb.db.cbh;

import java.io.Closeable;
import java.io.IOException;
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
import java.util.stream.Stream;

/**
 * Reads a database in the newer format of ChessBase, the set of files around a {@code .2cbh} file
 * (ChessBase 17 and later). It is used through {@link CbhDatabase}, which opens either format.
 *
 * <p>The files, all with the low byte first unless said otherwise:
 * <ul>
 * <li>{@code .2cbh}: one record per game, after a head of the same size. The head says how long
 * they are (10, 16 bits): 192 bytes, or 208 in databases written by ChessBase '27, which have 16
 * bytes more at the end of each record. In a record, as
 * numbers of 64 bits: where the moves are (8) and the annotations (16), the numbers of White (24),
 * Black (32), the tournament (40) and the annotator (48, a player). Then the result (0x58: 0 Black
 * won, 1 draw, 2 White won), round and subround (0x5a, 0x5c), the ratings (0x60, 0x70), the ECO
 * code (0x80) and the date (0xbc), the last three as in the classic format.</li>
 * <li>{@code .2cbg} and {@code .2cba}: records that begin with eight bytes that are always the
 * same, then the length of the content and the room left after it, both 32 bits, a checksum of
 * eight bytes and two more bytes; the content begins 26 bytes in. The moves are read by
 * {@link Cb2Moves}.</li>
 * <li>{@code .2lid}: the names. Its head (high byte first) gives its own length, the number of
 * lists and for each list the room of an entry and the number of entries; then, for each number,
 * the entry of every list one after the other: player, tournament, source and so on. A player is
 * the surname and the first name, a tournament the place and the title, each a length and the
 * text.</li>
 * </ul>
 *
 * <p>The annotations of a game are groups: the number of the move (-1 for the game, counted as the
 * game is written, variations included), how many items follow, and the items - each a type of
 * two bytes and a content whose length depends on the type. Text comments and move symbols are
 * read; at an item that is not known the rest of the annotations of the game is left out.
 *
 * <p>The format is not published. The length of a header record and the frame of the other records
 * are as the MIT-licensed cbvault project describes them; the rest was worked out here from
 * databases that exist in both formats. No code of another reader was used. See THIRD-PARTY.md.
 */
final class Cb2Database implements CbhDatabase.Format {
    /** The length of a header record where the head does not say, and the least one has to have for what is read of it. */
    private static final int RECORD = 192, FRAME = 26;
    /** The length of a header record of this database, and of the head before the records. */
    private final int record;
    private static final long MAGIC = 0x1122334455667788L;
    /** No record of moves or annotations is anywhere near this big; a bigger size is damage. */
    private static final int MAX_RECORD = 16 << 20;
    private static final int TEXT = 0x02, TEXT_BEFORE = 0x82, SYMBOLS = 0x03, SQUARES = 0x04, ARROWS = 0x05;
    private static final int CLOCK = 0x16, CLOCK_OTHER = 0x17, GAME_DATA = 0x24, LONG_DATA = 0x26, GAME_END = 0x27;
    private static final int NO_MORE = 0x7fffffff;

    private final FileChannel headers, moves, annotations, names;
    /** The file of names as it was opened, to be closed also when its head was not understood and {@link #names} is null. */
    private final FileChannel namesFile;
    private final int records;
    private final Charset codePage;
    /** Of the file of names: the length of its head, of all entries of one number, and where in them each list begins. */
    private final long namesHead;
    private final int namesSlot;
    private final int[] listAt, listSize;

    private Cb2Database(FileChannel headers, FileChannel moves, FileChannel annotations, FileChannel names, Charset codePage)
            throws IOException {
        this.headers = headers;
        this.moves = moves;
        this.annotations = annotations;
        this.codePage = codePage;
        ByteBuffer top = little(CbhDatabase.read(headers, 0, 12));
        int said = top == null ? 0 : top.getShort(10) & 0xffff;
        // believed only if the file is the head and whole records of that length; else the length of older databases
        this.record = said >= RECORD && said <= 4096 && headers.size() % said == 0 ? said : RECORD;
        this.records = (int) Math.min(Integer.MAX_VALUE, Math.max(0, headers.size() / record - 1));
        long head = 0;
        int slot = 0;
        int[] at = new int[0], size = new int[0];
        ByteBuffer start = names == null ? null : CbhDatabase.read(names, 0, 8);
        if (start != null) {
            head = start.getInt(0) & 0xffffffffL;
            int lists = start.getInt(4);
            ByteBuffer table = lists < 2 || lists > 64 ? null : CbhDatabase.read(names, 8, lists * 20);
            if (table != null && head >= 8 + lists * 20L) {
                at = new int[lists];
                size = new int[lists];
                for (int k = 0; k < lists; k++) {
                    at[k] = slot;
                    size[k] = Math.max(0, Math.min(table.getInt(k * 20), 1 << 16));
                    slot += size[k];
                }
            }
        }
        this.namesFile = names;
        this.names = slot == 0 ? null : names;
        this.namesHead = head;
        this.namesSlot = slot;
        this.listAt = at;
        this.listSize = size;
    }

    static boolean is2cbh(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".2cbh");
    }

    static Cb2Database open(Path header, Charset codePage) throws IOException {
        Path cbg = sibling(header, "2cbg");
        if (cbg == null) {
            throw new IOException("The file with the moves (.2cbg) is missing next to " + header.getFileName());
        }
        List<FileChannel> opened = new ArrayList<>();
        try {
            FileChannel h = channel(header, opened), m = channel(cbg, opened);
            Path cba = sibling(header, "2cba"), lid = sibling(header, "2lid");
            return new Cb2Database(h, m, cba == null ? null : channel(cba, opened), lid == null ? null : channel(lid, opened), codePage);
        } catch (IOException | RuntimeException e) {
            for (FileChannel c : opened) {
                c.close();
            }
            throw e;
        }
    }

    private static FileChannel channel(Path file, List<FileChannel> opened) throws IOException {
        FileChannel c = FileChannel.open(file, StandardOpenOption.READ);
        opened.add(c);
        return c;
    }

    /** The file of the same name with another extension, whatever the case of its letters; null if there is none. */
    private static Path sibling(Path header, String extension) throws IOException {
        String name = header.getFileName().toString();
        String wanted = (name.substring(0, name.lastIndexOf('.') + 1) + extension).toLowerCase(Locale.ROOT);
        try (Stream<Path> files = Files.list(header.toAbsolutePath().getParent())) {
            return files.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).equals(wanted) && Files.isRegularFile(f))
                    .findFirst().orElse(null);
        }
    }

    @Override
    public void close() throws IOException {
        headers.close();
        moves.close();
        if (annotations != null) {
            annotations.close();
        }
        if (namesFile != null) {
            namesFile.close();
        }
    }

    @Override
    public int records() {
        return records;
    }

    private static ByteBuffer little(ByteBuffer b) {
        return b == null ? null : b.order(ByteOrder.LITTLE_ENDIAN);
    }

    private ByteBuffer header(int id) throws IOException {
        return id < 1 || id > records ? null : little(CbhDatabase.read(headers, (long) id * record, record));
    }

    /** The content of a record of the moves or of the annotations. */
    private static ByteBuffer content(FileChannel file, long at, String what) throws IOException, CbhException {
        ByteBuffer frame = at <= 0 ? null : little(CbhDatabase.read(file, at, FRAME));
        if (frame == null) {
            throw new CbhException("the " + what + " are outside their file");
        }
        int length = frame.getInt(8);
        if (frame.getLong(0) != MAGIC || length < 0 || length > MAX_RECORD) {
            throw new CbhException("the record of the " + what + " is damaged");
        }
        ByteBuffer content = little(CbhDatabase.read(file, at + FRAME, length));
        if (content == null) {
            throw new CbhException("the record of the " + what + " is damaged");
        }
        return content;
    }

    /**
     * The game of a record as PGN.
     *
     * @return the PGN, or null if the record is not a game
     */
    @Override
    public String pgn(int id) throws IOException, CbhException {
        ByteBuffer h = header(id);
        if (h == null) {
            throw new CbhException("no record " + id);
        }
        if (h.get(0) != 1) {
            return null; // all games seen begin so; what else there is, is not known to be a game
        }
        ByteBuffer m = content(moves, h.getLong(8), "moves");
        if ((m.limit() & 1) != 0) {
            throw new CbhException("the record of the moves is damaged");
        }
        int[] words = new int[m.limit() / 2];
        for (int i = 0; i < words.length; i++) {
            words[i] = m.getShort(i * 2) & 0xffff;
        }
        CbhMoves.Tree tree = Cb2Moves.decode(words);
        if (annotations != null) {
            annotate(tree, h.getLong(16));
        }
        StringBuilder out = new StringBuilder(1024);
        String[] tournament = entry(1, h.getLong(40));
        CbhDatabase.tag(out, "Event", tournament[1].isEmpty() ? "?" : tournament[1]);
        CbhDatabase.tag(out, "Site", tournament[0].isEmpty() ? "?" : tournament[0]);
        CbhDatabase.tag(out, "Date", CbhDatabase.date(h.getInt(0xbc)));
        int round = h.getShort(0x5a) & 0xffff, subround = h.getShort(0x5c) & 0xffff;
        CbhDatabase.tag(out, "Round", round == 0 ? "?" : subround == 0 ? String.valueOf(round) : round + "." + subround);
        CbhDatabase.tag(out, "White", player(h.getLong(24), "?"));
        CbhDatabase.tag(out, "Black", player(h.getLong(32), "?"));
        String result = switch (h.getShort(0x58) & 0xffff) {
            case 0 -> "0-1";
            case 1 -> "1/2-1/2";
            case 2 -> "1-0";
            default -> "*";
        };
        CbhDatabase.tag(out, "Result", result);
        int whiteElo = h.getShort(0x60) & 0xffff, blackElo = h.getShort(0x70) & 0xffff, eco = h.getShort(0x80) & 0xffff;
        if (whiteElo > 0) {
            CbhDatabase.tag(out, "WhiteElo", String.valueOf(whiteElo));
        }
        if (blackElo > 0) {
            CbhDatabase.tag(out, "BlackElo", String.valueOf(blackElo));
        }
        if (eco >= 128 && eco <= 64127) {
            int code = eco / 128 - 1;
            CbhDatabase.tag(out, "ECO", (char) ('A' + code / 100) + String.format(Locale.ROOT, "%02d", code % 100));
        }
        String annotator = player(h.getLong(48), "");
        if (!annotator.isEmpty()) {
            CbhDatabase.tag(out, "Annotator", annotator);
        }
        CbhDatabase.movetext(out, tree, result);
        return out.toString();
    }

    private String player(long number, String unknown) throws IOException {
        String[] name = entry(0, number);
        return name[0].isEmpty() ? name[1].isEmpty() ? unknown : name[1] : name[1].isEmpty() ? name[0] : name[0] + ", " + name[1];
    }

    /** The first two texts of an entry of a list of names; empty texts if there is no such entry. */
    private String[] entry(int list, long number) throws IOException {
        String[] texts = {"", ""};
        if (names == null || list >= listAt.length || number < 0 || listSize[list] < 8) {
            return texts;
        }
        long at = namesHead + number * namesSlot + listAt[list];
        // the last entry of the file is cut off after its last used byte
        int room = (int) Math.min(listSize[list], names.size() - at);
        ByteBuffer e = room < 8 ? null : little(CbhDatabase.read(names, at, room));
        if (e == null) {
            return texts;
        }
        int end = Math.min(room, 4 + e.getInt(0)), i = 4;
        for (int k = 0; k < 2 && i + 4 <= end; k++) {
            int length = e.getInt(i);
            i += 4;
            if (length < 0 || i + length > end) {
                break;
            }
            texts[k] = CbhDatabase.decode(e.array(), i, i + length, false, codePage).strip();
            i += length;
        }
        return texts;
    }

    /** Puts the text comments and move symbols of a game onto its moves; what cannot be read is left out. */
    private void annotate(CbhMoves.Tree tree, long at) throws IOException {
        ByteBuffer r;
        try {
            r = content(annotations, at, "annotations");
        } catch (CbhException e) {
            return; // the game is worth having without them
        }
        CbhMoves.Node last = tree.root;
        for (List<CbhMoves.Node> next = last.children; !next.isEmpty(); next = last.children) {
            last = next.get(0);
        }
        byte[] bytes = r.array();
        int i = 0, end = r.limit();
        while (i + 8 <= end) {
            int position = r.getInt(i), count = r.getInt(i + 4);
            if (position == NO_MORE) {
                return;
            }
            i += 8;
            CbhMoves.Node node = position < 0 ? tree.root : position < tree.stored.size() ? tree.stored.get(position) : last;
            for (int k = 0; k < count; k++) {
                if (i + 2 > end) {
                    return;
                }
                int type = r.getShort(i) & 0xffff;
                i += 2;
                int length;
                switch (type) {
                    case TEXT, TEXT_BEFORE -> {
                        // four bytes of the language and the like, then the length of the text
                        if (i + 8 > end || r.getInt(i + 4) < 0 || i + 8 + (long) r.getInt(i + 4) > end) {
                            return;
                        }
                        length = 8 + r.getInt(i + 4);
                        String text = text(bytes, i + 8, i + length);
                        if (!text.isEmpty()) {
                            if (type == TEXT_BEFORE && node != tree.root) {
                                node.before = node.before == null ? text : node.before + " " + text;
                            } else {
                                node.after = node.after == null ? text : node.after + " " + text;
                            }
                        }
                    }
                    case SYMBOLS -> {
                        length = 3;
                        if (i + length > end) {
                            return;
                        }
                        if (node != tree.root) {
                            // of the move, of the position, and one that goes before the move
                            int n = 0;
                            int[] symbols = new int[3];
                            for (int s = i; s < i + 3; s++) {
                                if (bytes[s] != 0) {
                                    symbols[n++] = bytes[s] & 0xff;
                                }
                            }
                            node.symbols = java.util.Arrays.copyOf(symbols, n);
                        }
                    }
                    case SQUARES, ARROWS -> {
                        if (i + 4 > end || r.getInt(i) < 0) {
                            return;
                        }
                        length = 4 + r.getInt(i);
                    }
                    case LONG_DATA -> {
                        // one byte, then the length of what follows
                        if (i + 5 > end || r.getInt(i + 1) < 0) {
                            return;
                        }
                        length = 5 + r.getInt(i + 1);
                    }
                    case CLOCK, CLOCK_OTHER -> length = 4;
                    case GAME_DATA -> length = 38;
                    case GAME_END -> length = 2;
                    default -> {
                        return; // how long it is, is not known: nothing after it can be found
                    }
                }
                if (length < 0 || i + (long) length > end) {
                    return;
                }
                i += length;
            }
        }
    }

    /** The text of a comment in a form that can stand inside a PGN comment. */
    private String text(byte[] b, int from, int to) {
        int end = from;
        while (end < to && b[end] != 0) {
            end++;
        }
        String s = CbhDatabase.decode(b, from, end, true, codePage);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c == '{' ? '(' : c == '}' ? ')' : c < ' ' ? ' ' : c);
        }
        return out.toString().strip();
    }

    /**
     * What the files hold about one record, for finding out why a game cannot be read: the sizes of
     * the files, the record of the header in hexadecimal, where it says the moves and annotations
     * are, the bytes there, and what reading the game gives. Nothing of it is the name of a player.
     */
    @Override
    public String describe(int id) throws IOException {
        StringBuilder out = new StringBuilder();
        out.append("records: ").append(records).append(" of ").append(record).append(" bytes, record asked for: ").append(id).append('\n');
        out.append(".2cbh ").append(headers.size()).append(" bytes, .2cbg ").append(moves.size()).append(" bytes, .2cba ")
                .append(annotations == null ? "missing" : annotations.size() + " bytes").append(", .2lid ")
                .append(names == null ? "missing or not understood" : names.size() + " bytes, head of " + namesHead
                        + " bytes, lists of " + java.util.Arrays.toString(listSize) + " bytes").append('\n');
        out.append(".2cbh head: ").append(CbhDatabase.hex(CbhDatabase.read(headers, 0, 32), 32)).append('\n');
        ByteBuffer h = header(id);
        if (h == null) {
            return out.append("no such record\n").toString();
        }
        out.append("header record: ").append(CbhDatabase.hex(h, h.limit())).append('\n');
        long movesAt = h.getLong(8), annotationsAt = h.getLong(16);
        out.append("moves at: ").append(movesAt).append(", annotations at: ").append(annotationsAt).append('\n');
        ByteBuffer frame = little(CbhDatabase.read(moves, movesAt, FRAME));
        out.append("frame of the moves: ").append(CbhDatabase.hex(frame, FRAME)).append('\n');
        if (frame != null) {
            // the words of the moves themselves, as far as a report can hold them
            int length = (int) Math.min(Math.max(0, frame.getInt(8) & 0xffffffffL), 256);
            out.append("moves (").append(frame.getInt(8)).append(" bytes): ")
                    .append(CbhDatabase.hex(CbhDatabase.read(moves, movesAt + FRAME, length), length)).append('\n');
        }
        if (annotations != null) {
            ByteBuffer a = little(CbhDatabase.read(annotations, annotationsAt, FRAME));
            out.append("frame of the annotations: ").append(CbhDatabase.hex(a, FRAME)).append('\n');
            if (a != null) {
                int length = (int) Math.min(Math.max(0, a.getInt(8) & 0xffffffffL), 96);
                out.append("annotations (").append(a.getInt(8)).append(" bytes): ")
                        .append(CbhDatabase.hex(CbhDatabase.read(annotations, annotationsAt + FRAME, length), length)).append('\n');
            }
        }
        try {
            String pgn = pgn(id);
            out.append("read: ").append(pgn == null ? "not a game" : "a game of " + pgn.length() + " characters").append('\n');
        } catch (CbhException e) {
            out.append("read fails: ").append(e.getMessage()).append('\n');
        }
        return out.toString();
    }
}

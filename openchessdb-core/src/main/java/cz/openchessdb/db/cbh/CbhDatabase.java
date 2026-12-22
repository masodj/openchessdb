package cz.openchessdb.db.cbh;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Reads a database in ChessBase's classic format, the set of files around a {@code .cbh} file, and
 * hands out its games as PGN. It only reads; nothing of the database is changed.
 *
 * <p>The files: {@code .cbh} holds one record of 46 bytes per game (after a header of the same
 * size) with the players, the tournament, date, result and where the moves and annotations are;
 * {@code .cbg} the moves; {@code .cba} the annotations; {@code .cbp}, {@code .cbt}, {@code .cbc}
 * the names of players, tournaments and annotators; {@code .cbj} the offsets into {@code .cbg} and
 * {@code .cba} that do not fit the header: past two gigabytes of those files the header says 0.
 *
 * <p>A database in the newer format, the files around a {@code .2cbh} file, is opened the same way
 * and read by {@link Cb2Database}.
 *
 * <p>What is read: the game data, all moves with their variations, text comments and move symbols.
 * What is not: coloured arrows and squares, clock times and engine
 * evaluations, training questions, sounds and pictures, and the texts between the games. A packed
 * database ({@code .cbv}) is unpacked by {@link CbvArchive}.
 *
 * <p>The format is not published; this reader follows the description of it in the MIT-licensed
 * cbvault project, see THIRD-PARTY.md.
 */
public final class CbhDatabase implements Closeable {
    private static final int RECORD = 46;
    /** The files of moves and annotations begin with a head of this size; no record is before its end. */
    private static final int FILE_HEAD = 26;
    /** No record of moves or annotations is anywhere near this big; a bigger size is damage. */
    private static final int MAX_RECORD = 16 << 20;
    /** The code page of text that is not UTF-8, unless the caller knows better. */
    public static final Charset WESTERN = Charset.forName("windows-1252");

    /** What became of the records that {@link #pgnReader} went through. */
    public static final class Progress {
        private long games, texts, deleted, failed;
        private final List<String> errors = new ArrayList<>();
        private final java.util.Map<String, Long> reasons = new java.util.HashMap<>();

        /** Games handed out as PGN. */
        public long games() {
            return games;
        }

        /** Texts between the games, which are left out. */
        public long texts() {
            return texts;
        }

        /** Games marked as deleted, which are left out. */
        public long deleted() {
            return deleted;
        }

        /** Games that could not be read. */
        public long failed() {
            return failed;
        }


        /** How many games could not be read for which reason, see {@link cz.openchessdb.db.ImportResult#reason}. */
        public java.util.Map<String, Long> reasons() {
            return reasons;
        }

        private long cutCount;
        private final List<String> cut = new ArrayList<>();

        /** How many games were taken without a part that could not be read. */
        public long cutCount() {
            return cutCount;
        }

        /** Which games those are and what was left out, the first of them. */
        public List<String> cut() {
            return cut;
        }

        /** Why the first of the failed games could not be read. */
        public List<String> errors() {
            return errors;
        }

        private final List<String> diagnoses = new ArrayList<>();

        /** What the files hold about the first failed games and the game before each, see {@link CbhDatabase#describe}. */
        public List<String> diagnoses() {
            return diagnoses;
        }
    }

    private final Path path;
    private final FileChannel headers, moves, annotations, wide;
    private final int records;
    private final int wideRecord;
    private final Names players, tournaments, annotators;
    private final Charset codePage;
    /** The reader of another format, if the database is in one: then it does the reading and the fields above are unused. */
    private final Format modern;

    /** A reader of a format of ChessBase other than CBH: the newer one (2CBH) or the oldest (CBF). */
    interface Format extends java.io.Closeable {
        /** The number of records, which are numbered from 1. */
        int records();

        /** The game of a record as PGN, or null if the record is not a game or is a deleted one. */
        String pgn(int id) throws IOException, CbhException;

        /** Whether the record is a deleted game. */
        default boolean deleted(int id) throws IOException, CbhException {
            return false;
        }

        /** What was left out of the game that {@link #pgn} gave last, for the report of an import; null if nothing. */
        default String cut() {
            return null;
        }

        /** What the files hold about a record, for a report. */
        String describe(int id) throws IOException;
    }

    private CbhDatabase(Path path, Format modern) {
        this.path = path;
        this.modern = modern;
        this.headers = null;
        this.moves = null;
        this.annotations = null;
        this.wide = null;
        this.wideRecord = 0;
        this.players = null;
        this.tournaments = null;
        this.annotators = null;
        this.codePage = null;
        this.records = modern.records();
    }

    private CbhDatabase(Path path, FileChannel headers, FileChannel moves, FileChannel annotations, FileChannel wide,
            int wideRecord, Names players, Names tournaments, Names annotators, Charset codePage) throws IOException {
        this.path = path;
        this.headers = headers;
        this.moves = moves;
        this.annotations = annotations;
        this.wide = wide;
        this.wideRecord = wideRecord;
        this.players = players;
        this.tournaments = tournaments;
        this.annotators = annotators;
        this.codePage = codePage;
        this.modern = null;
        this.records = (int) Math.min(Integer.MAX_VALUE, Math.max(0, headers.size() / RECORD - 1));
    }

    /** Whether the file looks like the header file of a ChessBase database. */
    public static boolean isCbh(Path file) {
        // also the newer format, whose header file is .2cbh, and the oldest, whose games are in a .cbf
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith("cbh") || CbfDatabase.isCbf(file);
    }

    /**
     * Opens the database the {@code .cbh} file belongs to.
     *
     * @throws IOException if a file cannot be read, or the file with the moves is missing
     */
    public static CbhDatabase open(Path cbh) throws IOException {
        return open(cbh, WESTERN);
    }

    /**
     * Opens the database the {@code .cbh} file belongs to.
     *
     * @param codePage how to read names and comments that are not UTF-8: the Windows code page of
     *                 the computer the database was written on, windows-1250 for Czech
     * @throws IOException if a file cannot be read, or the file with the moves is missing
     */
    public static CbhDatabase open(Path cbh, Charset codePage) throws IOException {
        if (!Files.isRegularFile(cbh)) {
            throw new IOException("No such file: " + cbh);
        }
        if (CbfDatabase.isCbf(cbh)) {
            return new CbhDatabase(cbh, CbfDatabase.open(cbh, codePage));
        }
        if (Cb2Database.is2cbh(cbh)) {
            return new CbhDatabase(cbh, Cb2Database.open(cbh, codePage));
        }
        Path cbg = sibling(cbh, "cbg");
        if (cbg == null) {
            throw new IOException("The file with the moves (.cbg) is missing next to " + cbh.getFileName());
        }
        List<FileChannel> opened = new ArrayList<>();
        try {
            FileChannel headers = channel(cbh, opened), moves = channel(cbg, opened);
            Path cba = sibling(cbh, "cba"), cbj = sibling(cbh, "cbj");
            FileChannel annotations = cba == null ? null : channel(cba, opened);
            // the header records hold an offset of 31 bits; one that does not fit is in the .cbj file
            FileChannel wide = null;
            int wideRecord = 0;
            try {
                wide = cbj == null ? null : channel(cbj, opened);
                ByteBuffer head = wide == null ? null : read(wide, 0, 12);
                if (head != null) {
                    int size = head.getInt(4);
                    wideRecord = usable(Integer.reverseBytes(size)) ? Integer.reverseBytes(size) : usable(size) ? size : 0;
                }
            } catch (IOException e) {
                // locked or not to be read: the games the header has a place for need no .cbj file
                wideRecord = 0;
            }
            return new CbhDatabase(cbh, headers, moves, annotations, wide, wideRecord, Names.read(sibling(cbh, "cbp"), 50, codePage),
                    Names.read(sibling(cbh, "cbt"), 70, codePage), Names.read(sibling(cbh, "cbc"), 45, codePage), codePage);
        } catch (IOException | RuntimeException e) {
            for (FileChannel c : opened) {
                c.close();
            }
            throw e;
        }
    }

    /** Whether records of this size in the .cbj file are long enough to say where a game is. */
    private static boolean usable(int size) {
        return size >= 0x26 && size <= 4096;
    }

    private static FileChannel channel(Path file, List<FileChannel> opened) throws IOException {
        FileChannel c = FileChannel.open(file, StandardOpenOption.READ);
        opened.add(c);
        return c;
    }

    /** The file of the same name with another extension, whatever the case of its letters; null if there is none. */
    private static Path sibling(Path cbh, String extension) throws IOException {
        String name = cbh.getFileName().toString();
        String wanted = (name.substring(0, name.length() - 3) + extension).toLowerCase(Locale.ROOT);
        Path dir = cbh.toAbsolutePath().getParent();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).equals(wanted) && Files.isRegularFile(f))
                    .findFirst().orElse(null);
        }
    }

    @Override
    public void close() throws IOException {
        if (modern != null) {
            modern.close();
            return;
        }
        headers.close();
        moves.close();
        if (annotations != null) {
            annotations.close();
        }
        if (wide != null) {
            wide.close();
        }
    }

    public Path path() {
        return path;
    }

    /** The number of records: games, deleted games and texts. They are numbered from 1. */
    public int records() {
        return records;
    }

    static ByteBuffer read(FileChannel channel, long at, int length) throws IOException {
        if (at < 0 || at + length > channel.size()) {
            return null;
        }
        ByteBuffer b = ByteBuffer.allocate(length);
        while (b.hasRemaining()) {
            if (channel.read(b, at + b.position()) < 0) {
                return null;
            }
        }
        b.flip();
        return b;
    }

    // --- one game ---

    /**
     * The game of a record as PGN.
     *
     * @param id the number of the record, from 1
     * @return the PGN, or null if the record is a text or a deleted game
     * @throws CbhException if the game cannot be read
     */
    public String pgn(int id) throws IOException, CbhException {
        return pgn(id, null);
    }

    /**
     * What the files hold about one record, for finding out why a game cannot be read: the sizes of the
     * files, the record of the header and of the .cbj file in hexadecimal, where they say the moves are,
     * the first bytes there, and what reading the game gives. Nothing of it is the name of a player.
     *
     * @param id the number of the record, from 1
     */
    public String describe(int id) throws IOException {
        if (modern != null) {
            return modern.describe(id);
        }
        StringBuilder out = new StringBuilder();
        out.append("records: ").append(records).append(", record asked for: ").append(id).append('\n');
        out.append(".cbh ").append(headers.size()).append(" bytes, .cbg ").append(moves.size()).append(" bytes, .cba ")
                .append(annotations == null ? "missing" : annotations.size() + " bytes").append(", .cbj ")
                .append(wide == null ? "missing" : wide.size() + " bytes, records of " + wideRecord + " bytes").append('\n');
        ByteBuffer h = id < 1 || id > records ? null : read(headers, (long) id * RECORD, RECORD);
        if (h == null) {
            return out.append("no such record\n").toString();
        }
        out.append("header record: ").append(hex(h, h.limit())).append('\n');
        long movesAt = h.getInt(1) & 0xffffffffL;
        out.append("moves at (32 bits of the header): ").append(movesAt).append('\n');
        if (wide != null) {
            out.append(".cbj head: ").append(hex(read(wide, 0, 32), 32)).append('\n');
            // a record size that cannot be right is still worth 120 bytes from where the record would be
            int size = wideRecord > 0 ? wideRecord : 120;
            ByteBuffer w = read(wide, 32 + (long) size * (id - 1), size);
            out.append(".cbj record: ").append(w == null ? "outside the file" : hex(w, w.limit())).append('\n');
            if (w != null) {
                out.append("moves at (.cbj): ").append(w.getLong(0x1e)).append(", annotations at (.cbj): ").append(w.getLong(0x0c)).append('\n');
                out.append("bytes there: ").append(hex(read(moves, w.getLong(0x1e), 48), 48)).append('\n');
            }
        }
        out.append("bytes at the 32 bits: ").append(hex(read(moves, movesAt, 48), 48)).append('\n');
        for (long more = 1L << 32; movesAt + more < moves.size(); more += 1L << 32) {
            out.append("bytes at the 32 bits + ").append(more >> 32).append(" x 4 GB: ").append(hex(read(moves, movesAt + more, 48), 48)).append('\n');
        }
        try {
            String pgn = pgn(id);
            out.append("read: ").append(pgn == null ? "a text or a deleted game" : "a game of " + pgn.length() + " characters").append('\n');
        } catch (CbhException e) {
            out.append("read fails: ").append(e.getMessage()).append('\n');
        }
        return out.toString();
    }

    static String hex(ByteBuffer bytes, int length) {
        if (bytes == null) {
            return "outside the file";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < Math.min(length, bytes.limit()); i++) {
            out.append(String.format(Locale.ROOT, "%02x", bytes.get(i) & 0xff)).append(i % 4 == 3 ? " " : "");
        }
        return out.toString().trim();
    }

    /** So many failed games are described for a report. */
    private static final int DIAGNOSES_AT_MOST = 3;

    private String pgn(int id, Progress progress) throws IOException, CbhException {
        if (modern != null) {
            String pgn = modern.pgn(id);
            if (pgn != null && progress != null && modern.cut() != null) {
                progress.cutCount++;
                if (progress.cut.size() < cz.openchessdb.db.ImportResult.CUT_GAMES_AT_MOST) {
                    progress.cut.add("ChessBase game " + id + ": " + modern.cut());
                }
            }
            if (pgn == null && progress != null) {
                if (modern.deleted(id)) {
                    progress.deleted++;
                } else {
                    progress.texts++;
                }
            }
            return pgn;
        }
        ByteBuffer h = id < 1 || id > records ? null : read(headers, (long) id * RECORD, RECORD);
        if (h == null) {
            throw new CbhException("no record " + id);
        }
        int kind = h.get(0) & 0xff;
        if ((kind & 0x80) != 0) {
            if (progress != null) {
                progress.deleted++;
            }
            return null;
        }
        if ((kind & 2) != 0 || (kind & 1) == 0) {
            if (progress != null) {
                progress.texts++;
            }
            return null;
        }
        long movesAt = h.getInt(1) & 0xffffffffL, annotationsAt = h.getInt(5) & 0xffffffffL;
        ByteBuffer w = wideRecord == 0 ? null : read(wide, 32 + (long) wideRecord * (id - 1), 0x26);
        // a header of a file past four gigabytes may hold the low 32 bits of a place: the moves of another game
        boolean agreed = movesAt == 0 || moves.size() <= 0xffffffffL;
        if (w != null) {
            // the .cbj file is believed where the header has no say: past two gigabytes, where the header
            // holds 0 or agrees in the bits it has
            long movesWide = w.getLong(0x1e), annotationsWide = w.getLong(0x0c);
            agreed |= movesWide == movesAt;
            if (movesWide > Integer.MAX_VALUE && movesWide < moves.size() && (movesAt == 0 || (int) movesWide == (int) movesAt)) {
                movesAt = movesWide;
                agreed = true;
            }
            if (annotations != null && annotationsWide > Integer.MAX_VALUE && annotationsWide < annotations.size()
                    && (annotationsAt == 0 || (int) annotationsWide == (int) annotationsAt)) {
                annotationsAt = annotationsWide;
            }
        }
        if (!agreed) {
            throw new CbhException("the .cbj file does not say where the game is");
        }
        if (movesAt < FILE_HEAD) {
            // read from there, the head of the file would come out as a game of nonsense
            throw new CbhException(moves.size() > Integer.MAX_VALUE && wideRecord == 0
                    ? "the moves are past 2 GB of their file and there is no .cbj file to say where"
                    : "the files do not say where the moves are");
        }
        CbhMoves.Tree tree = CbhMoves.decode(record(moves, movesAt, 1, "moves"));
        if (annotationsAt != 0 && annotations != null) {
            annotate(tree, id, annotationsAt);
        }
        StringBuilder out = new StringBuilder(1024);
        int date = u24(h, 0x18), round = h.get(0x1d) & 0xff, subround = h.get(0x1e) & 0xff;
        int whiteElo = h.getShort(0x1f) & 0xffff, blackElo = h.getShort(0x21) & 0xffff, eco = h.getShort(0x23) & 0xffff;
        String[] tournament = tournaments.fields(u24(h, 0x0f), 40, 30);
        tag(out, "Event", tournament[0].isEmpty() ? "?" : tournament[0]);
        tag(out, "Site", tournament[1].isEmpty() ? "?" : tournament[1]);
        tag(out, "Date", date(date));
        tag(out, "Round", round == 0 ? "?" : subround == 0 ? String.valueOf(round) : round + "." + subround);
        tag(out, "White", player(u24(h, 0x09)));
        tag(out, "Black", player(u24(h, 0x0c)));
        String result = switch (h.get(0x1b) & 0xff) {
            case 0, 4 -> "0-1";
            case 1, 5 -> "1/2-1/2";
            case 2, 6 -> "1-0";
            default -> "*";
        };
        tag(out, "Result", result);
        if (whiteElo > 0) {
            tag(out, "WhiteElo", String.valueOf(whiteElo));
        }
        if (blackElo > 0) {
            tag(out, "BlackElo", String.valueOf(blackElo));
        }
        if (eco >= 128 && eco <= 64127) {
            int code = eco / 128 - 1;
            tag(out, "ECO", (char) ('A' + code / 100) + String.format(Locale.ROOT, "%02d", code % 100));
        }
        String annotator = annotators.fields(u24(h, 0x12), 45, 0)[0];
        if (!annotator.isEmpty()) {
            tag(out, "Annotator", annotator);
        }
        movetext(out, tree, result);
        return out.toString();
    }

    /** Writes what follows the game data: the tags of a start position, the moves with their comments, the result. */
    static void movetext(StringBuilder out, CbhMoves.Tree tree, String result) {
        if (tree.fen != null) {
            if (tree.chess960) {
                tag(out, "Variant", "Chess960");
            }
            tag(out, "SetUp", "1");
            tag(out, "FEN", tree.fen);
        }
        int start = (tree.firstMoveNumber - 1) * 2 + (tree.blackStarts ? 1 : 0);
        out.append('\n');
        if (tree.root.after != null) {
            comment(out, tree.root.after);
        }
        List<CbhMoves.Node> first = tree.root.children;
        if (!first.isEmpty()) {
            line(out, first.get(0), first.subList(1, first.size()), start);
        }
        out.append(result).append("\n\n");
    }

    private static int u24(ByteBuffer b, int at) {
        return (b.get(at) & 0xff) << 16 | (b.get(at + 1) & 0xff) << 8 | b.get(at + 2) & 0xff;
    }

    /** A record of the moves or annotations file: its size is in it, {@code sizeAt} bytes into a head. */
    private static byte[] record(FileChannel channel, long at, int sizeAt, String what) throws IOException, CbhException {
        boolean ofMoves = sizeAt == 1;
        ByteBuffer head = read(channel, at, ofMoves ? 4 : 14);
        if (head == null) {
            throw new CbhException("the " + what + " are outside their file");
        }
        int size = ofMoves ? u24(head, 1) : head.getInt(0x0a);
        ByteBuffer whole = size < head.limit() || size > MAX_RECORD ? null : read(channel, at, size);
        if (whole == null) {
            throw new CbhException("the record of the " + what + " is damaged");
        }
        return whole.array();
    }

    private String player(int id) {
        String[] name = players.fields(id, 30, 20);
        return name[0].isEmpty() ? "?" : name[1].isEmpty() ? name[0] : name[0] + ", " + name[1];
    }

    static String date(int packed) {
        int day = packed & 31, month = packed >> 5 & 15, year = packed >> 9 & 0xfff;
        return (year == 0 ? "????" : String.format(Locale.ROOT, "%04d", year)) + "."
                + (month == 0 || month > 12 ? "??" : String.format(Locale.ROOT, "%02d", month)) + "."
                + (day == 0 ? "??" : String.format(Locale.ROOT, "%02d", day));
    }

    static void tag(StringBuilder out, String name, String value) {
        out.append('[').append(name).append(" \"");
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"' || c == '\\') {
                out.append('\\');
            }
            out.append(c < ' ' ? ' ' : c);
        }
        out.append("\"]\n");
    }

    private static void comment(StringBuilder out, String text) {
        out.append('{').append(text).append("} ");
    }

    /**
     * Writes a line from the given move on, with the alternatives to each of its moves in brackets.
     * A null move is written as "--".
     */
    private static void line(StringBuilder out, CbhMoves.Node first, List<CbhMoves.Node> alternatives, int start) {
        boolean number = true;
        CbhMoves.Node n = first;
        while (true) {
            int halfMove = start + n.ply;
            if (n.before != null) {
                comment(out, n.before);
                number = true;
            }
            if (halfMove % 2 == 0) {
                out.append(halfMove / 2 + 1).append(". ");
            } else if (number) {
                out.append(halfMove / 2 + 1).append("... ");
            }
            number = false;
            out.append(n.san).append(' ');
            if (n.symbols != null) {
                for (int symbol : n.symbols) {
                    out.append('$').append(symbol).append(' ');
                }
            }
            if (n.after != null) {
                comment(out, n.after);
                number = true;
            }
            for (CbhMoves.Node alternative : alternatives) {
                out.append("( ");
                line(out, alternative, List.of(), start);
                out.append(") ");
                number = true;
            }
            List<CbhMoves.Node> next = n.children;
            if (next.isEmpty()) {
                return;
            }
            n = next.get(0);
            alternatives = next.subList(1, next.size());
        }
    }

    // --- annotations ---

    /**
     * Puts the text comments and move symbols of a game onto its moves. The record of a game in the
     * {@code .cba} file is a head of 14 bytes and then items: the move it belongs to (counted in
     * the order the moves are stored, -1 for the game as a whole), a type, its size, its content.
     */
    private void annotate(CbhMoves.Tree tree, int id, long at) throws IOException {
        byte[] r;
        try {
            r = record(annotations, at, 0x0a, "annotations");
        } catch (CbhException e) {
            return; // the game is worth having without them
        }
        int owner = (r[0] & 0xff) << 16 | (r[1] & 0xff) << 8 | r[2] & 0xff;
        if (owner != id && owner != 0) {
            return; // the annotations of another game; other programs than ChessBase write no number at all
        }
        // the last move of the main line gets what is said about moves the game does not have
        CbhMoves.Node last = tree.root;
        for (List<CbhMoves.Node> next = last.children; !next.isEmpty(); next = last.children) {
            last = next.get(0);
        }
        int i = 14;
        while (i + 6 <= r.length) {
            int position = (r[i] << 16) | (r[i + 1] & 0xff) << 8 | r[i + 2] & 0xff; // signed
            int type = r[i + 3] & 0xff, size = (r[i + 4] & 0xff) << 8 | r[i + 5] & 0xff;
            if (size < 6 || i + size > r.length) {
                break;
            }
            CbhMoves.Node node = position < 0 ? tree.root : position < tree.stored.size() ? tree.stored.get(position) : last;
            int from = i + 6, to = i + size;
            if ((type == 0x02 || type == 0x82) && to - from > 2) {
                String text = text(r, from + 2, to);
                if (!text.isEmpty()) {
                    if (type == 0x82 && node != tree.root) {
                        node.before = node.before == null ? text : node.before + " " + text;
                    } else {
                        node.after = node.after == null ? text : node.after + " " + text;
                    }
                }
            } else if (type == 0x03 && node != tree.root) {
                // up to three symbols: of the move, of the position, and one that goes before the move
                int count = 0;
                int[] symbols = new int[3];
                for (int k = from; k < to && k < from + 3; k++) {
                    if (r[k] != 0) {
                        symbols[count++] = r[k] & 0xff;
                    }
                }
                node.symbols = java.util.Arrays.copyOf(symbols, count);
            }
            i += size;
        }
    }

    /** The text of a comment: what is stored, up to a zero byte, in a form that can stand inside a PGN comment. */
    private String text(byte[] b, int from, int to) {
        int end = from;
        while (end < to && b[end] != 0) {
            end++;
        }
        String s = decode(b, from, end, true, codePage);
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            out.append(c == '{' ? '(' : c == '}' ? ')' : c < ' ' ? ' ' : c);
        }
        return out.toString().strip();
    }

    /**
     * Text as ChessBase stores it: UTF-8 where the bytes are valid UTF-8, else the Windows code
     * page the database was written with. In a comment of a code page, some bytes stand for the
     * pieces and for symbols of chess analysis in ChessBase's own font; they become the letters of
     * the pieces and the usual characters of those symbols. Bytes that are also quotation marks
     * are left as they are, and so are those that are letters in the code page of the database.
     */
    static String decode(byte[] b, int from, int to, boolean comment, Charset codePage) {
        try {
            CharBuffer chars = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b, from, to - from));
            return ownCharacters(chars.toString(), comment);
        } catch (CharacterCodingException e) {
            String s = new String(b, from, to - from, codePage);
            if (!comment || s.length() != to - from) {
                return s;
            }
            StringBuilder out = new StringBuilder(s.length());
            boolean western = codePage.equals(WESTERN);
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                // a byte that is a letter in the code page of the database is that letter, as in Polish;
                // and three dots after a word are three dots, not the sign for "with the idea"
                if (!western && Character.isLetter(c) || c == '\u2026' && i > 0 && Character.isLetterOrDigit(s.charAt(i - 1))) {
                    out.append(c);
                    continue;
                }
                out.append(switch (b[from + i] & 0xff) {
                    case 0xa2 -> 'K';
                    case 0xa3 -> 'Q';
                    case 0xa4 -> 'N';
                    case 0xa5 -> 'B';
                    case 0xa6 -> 'R';
                    case 0xa7 -> 'P';
                    case 0x85 -> '\u25b3'; // with the idea
                    case 0xb2 -> '\u2a72'; // White stands slightly better
                    case 0xb3 -> '\u2a71'; // Black stands slightly better
                    case 0xb5 -> '\u2213'; // Black stands better
                    case 0xf7 -> '\u221e'; // unclear
                    case 0x83 -> '\u2191'; // initiative
                    case 0x99 -> '\u25a1'; // the only move
                    case 0x87 -> '\u2a00'; // zugzwang
                    case 0x86 -> '\u25cb'; // space
                    case 0x9b -> '\u2313'; // better is
                    default -> c;
                });
            }
            return out.toString();
        }
    }

    /**
     * Text that ChessBase turned into UTF-8 holds the pieces and symbols of its font as characters
     * of the private range U+E000 and up. One of them is a casualty: the byte of the letter \u017e
     * was the mark for a diagram in the font, so a \u017e became that mark. Inside a word it is
     * turned back; standing alone it is the mark for a diagram, which has no place in a text here.
     */
    private static String ownCharacters(String s, boolean comment) {
        int first = 0;
        while (first < s.length() && (s.charAt(first) < '\ue000' || s.charAt(first) > '\ue0ff')) {
            first++;
        }
        if (first == s.length()) {
            return s;
        }
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\ue005') {
                boolean inWord = i > 0 && Character.isLetter(s.charAt(i - 1)) || i + 1 < s.length() && Character.isLetter(s.charAt(i + 1));
                out.append(inWord ? '\u017e' : ' ');
            } else if (comment && c >= '\ue000' && c <= '\ue0ff') {
                out.append(switch (c) {
                    case '\ue024' -> 'K';
                    case '\ue025' -> 'Q';
                    case '\ue026' -> 'R';
                    case '\ue027' -> 'B';
                    case '\ue028' -> 'N';
                    case '\ue029' -> 'P';
                    case '\ue00d' -> '\u25b3'; // with the idea
                    case '\ue02f' -> '\u2a72'; // White stands slightly better
                    case '\ue02e' -> '\u2a71'; // Black stands slightly better
                    case '\ue00a' -> '\u00b1'; // White stands better
                    case '\ue01a' -> '\u2213'; // Black stands better
                    case '\ue009' -> '\u221e'; // unclear
                    case '\ue012' -> '\u2191'; // initiative
                    case '\ue013' -> '\u2192'; // attack
                    case '\ue017' -> '\u21c6'; // counterplay
                    case '\ue021' -> '\u25a1'; // the only move
                    case '\ue01d' -> '\u2a00'; // zugzwang
                    case '\ue023' -> '\u25cb'; // space
                    case '\ue00c' -> '\u2313'; // better is
                    default -> c;
                });
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    // --- names ---

    /**
     * A file of names: players, tournaments or annotators. After a header, records of one size; a
     * record is nine bytes of its place in a sorted tree and then its texts in fields of fixed
     * width. The number of a record is what the game headers refer to.
     */
    private static final class Names {
        private final byte[] data;
        private final int header, record, count;

        private final Charset codePage;

        private Names(byte[] data, int header, int record, Charset codePage) {
            this.codePage = codePage;
            this.data = data;
            this.header = header;
            this.record = record;
            this.count = record <= 0 ? 0 : Math.max(0, (data.length - header) / record);
        }

        /** Reads the file; a missing or unreadable one gives no names, and the games are read without them. */
        static Names read(Path file, int needed, Charset codePage) throws IOException {
            if (file == null || Files.size(file) < 28 || Files.size(file) > Integer.MAX_VALUE - 8) {
                return new Names(new byte[0], 0, 0, codePage);
            }
            byte[] data = Files.readAllBytes(file);
            ByteBuffer b = ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int size = b.getInt(0x0c), extra = b.getInt(0x18);
            if (b.getInt(0x08) != 1_234_567_890 || size < needed || size > 65536 || extra != 0 && extra != 4) {
                return new Names(new byte[0], 0, 0, codePage);
            }
            return new Names(data, 28 + extra, 9 + size, codePage);
        }

        /** The two texts of a record, of the given widths; empty texts for a record that does not exist. */
        String[] fields(int id, int first, int second) {
            if (id < 0 || id >= count) {
                return new String[] {"", ""};
            }
            int at = header + id * record + 9;
            return new String[] {field(at, first), second == 0 ? "" : field(at + first, second)};
        }

        private String field(int at, int width) {
            int end = at;
            while (end < at + width && data[end] != 0) {
                end++;
            }
            return decode(data, at, end, false, codePage).strip();
        }
    }

    // --- all games ---

    /**
     * All games of the database as one PGN text, produced game by game while it is read. Texts and
     * deleted games are left out, and so are games that cannot be read; {@code progress} counts them.
     */
    public Reader pgnReader(Progress progress) {
        java.util.Objects.requireNonNull(progress);
        return new Reader() {
            private String game = "";
            private int at, next = 1;

            @Override
            public int read(char[] buffer, int offset, int length) throws IOException {
                while (at == game.length()) {
                    if (next > records) {
                        return -1;
                    }
                    int id = next++;
                    try {
                        String pgn = pgn(id, progress);
                        if (pgn != null) {
                            game = pgn;
                            at = 0;
                            progress.games++;
                        }
                    } catch (CbhException e) {
                        progress.failed++;
                        cz.openchessdb.db.ImportResult.count(progress.reasons, e.getMessage());
                        if (progress.errors.size() < cz.openchessdb.db.ImportResult.ERRORS_AT_MOST) {
                            progress.errors.add("ChessBase game " + id + ": " + e.getMessage());
                        }
                        // the first failures, each with the record before it, which is often the last good one
                        if (progress.diagnoses.size() < DIAGNOSES_AT_MOST) {
                            progress.diagnoses.add((id > 1 ? describe(id - 1) + "\n" : "") + describe(id));
                        }
                    }
                }
                int n = Math.min(length, game.length() - at);
                game.getChars(at, at + n, buffer, offset);
                at += n;
                return n;
            }

            @Override
            public void close() {
                // the database is closed by who opened it
            }
        };
    }
}

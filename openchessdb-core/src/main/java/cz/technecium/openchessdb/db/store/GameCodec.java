package cz.technecium.openchessdb.db.store;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Chess960;
import cz.technecium.openchessdb.db.chess.San;
import cz.technecium.openchessdb.db.pgn.PgnGame;
import cz.technecium.openchessdb.db.pgn.PgnLine;
import cz.technecium.openchessdb.db.pgn.PgnMove;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Converts between a PGN game and its stored form (a {@link GameHeader} plus a record in moves.dat).
 *
 * <p>Moves record, little-endian:
 *
 * <pre>
 * u8[plyCount]   main line, one byte per move: index into Board.legalMoves() of the position before it
 * u8             sections: bit 0 = start position, bit 1 = extra tags, bit 2 = annotations
 * [start]        u16 len, utf8 FEN
 * [tags]         u16 count, then per tag: u16 len, utf8 name, u16 len, utf8 value
 * [annotations]  the annotations of the main line, to the end of the record:
 *
 * line annotations:  varint entry count, entries ordered by move index
 * entry:             varint move index (first entry) or its distance from the previous entry
 *                    u8 kinds: 1 = comment before, 2 = comment after, 4 = NAGs, 8 = variations
 *                    [comment before]  varint len, utf8
 *                    [comment after]   varint len, utf8
 *                    [NAGs]            varint count, varint each
 *                    [variations]      varint count, then per variation:
 *                                      varint move count, u8[move count] moves, line annotations
 * </pre>
 *
 * <p>A variation is played from the position before the move it is attached to, and its moves are
 * encoded like main-line moves. An entry whose move index equals the number of moves of its line
 * carries only a "comment before": the comment that ends the line.
 *
 * <p>The main line comes first so that replaying a game needs only the first {@code plyCount} bytes;
 * comments and variations never touch the position index.
 *
 * <p>Tags are lossless: a tag that has a header field but whose text is not exactly what the field
 * formats back to (e.g. Round "3.1", Date "1994") is also kept verbatim as an extra tag and wins on
 * export. The only exception: WhiteElo, BlackElo and ECO with an empty value are treated as absent.
 */
public final class GameCodec {
    private static final int SECTION_START = 1, SECTION_TAGS = 2, SECTION_ANNOTATIONS = 4;
    private static final int COMMENT_BEFORE = 1, COMMENT_AFTER = 2, NAGS = 4, VARIATIONS = 8;
    private static final int MAX_PLIES = 0xFFFF;
    private static final int MAX_DEPTH = 64;

    private GameCodec() {}

    public record Encoded(GameHeader header, byte[] movesRecord) {}

    /**
     * A validated game whose names are not yet resolved to dictionary ids.
     *
     * @param truncatedVariations a variation had an illegal move (or was nested too deep) and was cut there
     * @param cut                 where and why a line of the game was cut short, here or by who read the game from
     *                            another format; null if the game is whole
     * @param cutAtNullMove       one of the lines cut short ended at a null move
     */
    public record Prepared(String white, String black, String event, String site, int date, int round, int subround,
            int whiteElo, int blackElo, int eco, int plies, int result, int flags, byte[] movesRecord,
            boolean truncatedVariations, String cut, boolean cutAtNullMove) {

        /** Builds the header, adding the names to the dictionary. */
        public GameHeader header(NameDictionary names) throws IOException {
            return new GameHeader(
                    names.intern(NameDictionary.PLAYER, white), names.intern(NameDictionary.PLAYER, black),
                    names.intern(NameDictionary.EVENT, event), names.intern(NameDictionary.SITE, site),
                    date, round, whiteElo, blackElo, eco, plies, result, flags, 0, 0, subround);
        }
    }

    /** Reusable working memory for {@link #prepare}; one per thread. */
    public static final class Scratch {
        final Board board = Board.start();
        final int[] legal = new int[Board.MAX_MOVES];
    }

    /** Growable byte buffer with the primitives of the record format. */
    private static final class Buf {
        byte[] a = new byte[64];
        int n;

        void put(int b) {
            if (n == a.length) {
                a = Arrays.copyOf(a, n * 2);
            }
            a[n++] = (byte) b;
        }

        void bytes(byte[] src, int len) {
            if (n + len > a.length) {
                a = Arrays.copyOf(a, Math.max(n + len, a.length * 2));
            }
            System.arraycopy(src, 0, a, n, len);
            n += len;
        }

        void bytes(Buf other) {
            bytes(other.a, other.n);
        }

        void varint(int v) {
            while ((v & ~0x7F) != 0) {
                put(v | 0x80);
                v >>>= 7;
            }
            put(v);
        }

        void u16(int v) {
            put(v);
            put(v >>> 8);
        }

        void text(String s) {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            varint(utf8.length);
            bytes(utf8, utf8.length);
        }

        void shortText(String s) throws GameFormatException {
            byte[] utf8 = s.getBytes(StandardCharsets.UTF_8);
            if (utf8.length > 0xFFFF) {
                throw new GameFormatException("Tag text longer than 65535 bytes");
            }
            u16(utf8.length);
            bytes(utf8, utf8.length);
        }
    }

    /** What encoding the move tree found out about the game. */
    private static final class Found {
        boolean comments, variations, truncated;
        /** Where and why the first line was cut. */
        String cut;
        /** One of the lines was cut at a null move. */
        boolean nullMove;
    }

    /** Validates and encodes a game; names are added to the dictionary only once the game is valid. */
    public static Encoded encode(PgnGame g, NameDictionary names) throws GameFormatException, IOException {
        Prepared p = prepare(g, new Scratch());
        return new Encoded(p.header(names), p.movesRecord());
    }

    /**
     * Validates the game's moves and encodes everything that does not need the dictionary. Thread-safe.
     *
     * @throws GameFormatException for a bad start position or an illegal move in the main line
     */
    public static Prepared prepare(PgnGame g, Scratch scratch) throws GameFormatException {
        boolean chess960 = Chess960.isVariant(g.tags.get("Variant"));
        String fen = g.tags.get("FEN");
        if (fen == null || chess960) {
            return prepare(g, scratch, chess960);
        }
        // A Chess960 game that does not say so: its castling rights (KQkq with the king or a rook
        // elsewhere than in standard chess) mean nothing by the rules of standard chess. It shows
        // when the game starts from one of the 960 positions, or when a move - castling - is illegal
        // by the standard rules and legal by those of Chess960.
        boolean from960Start = false;
        try {
            int number = Chess960.numberOf(Board.fromFen(fen, true));
            from960Start = number >= 0 && number != Chess960.STANDARD;
        } catch (IllegalArgumentException e) {
            // reported below
        }
        Prepared standard = null;
        GameFormatException failure = null;
        try {
            standard = prepare(g, scratch, false);
            if (!from960Start && !standard.truncatedVariations()) {
                return standard;
            }
        } catch (GameFormatException e) {
            failure = e;
        }
        try {
            Prepared read = prepare(g, scratch, true);
            if ((read.flags() & GameHeader.FLAG_CHESS960) != 0 && (from960Start || !read.truncatedVariations())) {
                return read;
            }
        } catch (GameFormatException e) {
            // not that either: it is the standard game it claims to be, right or wrong
        }
        if (standard == null) {
            throw failure;
        }
        return standard;
    }

    private static Prepared prepare(PgnGame g, Scratch scratch, boolean chess960) throws GameFormatException {
        String fen = g.tags.get("FEN");
        Board board = scratch.board;
        if (fen != null) {
            try {
                board.copyFrom(Board.fromFen(fen, chess960));
            } catch (IllegalArgumentException e) {
                throw new GameFormatException(e.getMessage());
            }
            String[] fields = fen.trim().split("\\s+");
            if (board.isChess960() || fields.length > 2 && !fields[2].matches("[KQkq-]*")) {
                // Rewritten the way the board writes it. A Chess960 position then has its castling
                // rights by the files of the rooks and says by itself what it is; a standard one has
                // KQkq, the only rights a game not marked as Chess960 is read with (fromStoredFen).
                fen = board.toFen();
            }
        } else {
            board.setStart();
        }
        boolean played960 = board.isChess960();
        Buf main = new Buf(), annotations = new Buf();
        Found found = new Found();
        int firstPly = 0; // the number of the first half-move, for naming a move that cuts a line
        if (fen != null) {
            String[] fields = fen.trim().split("\\s+");
            try {
                firstPly = (fields.length > 5 ? Math.max(1, Integer.parseInt(fields[5])) - 1 : 0) * 2 + (board.whiteToMove() ? 0 : 1);
            } catch (NumberFormatException e) {
                firstPly = board.whiteToMove() ? 0 : 1;
            }
        }
        encodeLine(g.main, board, scratch.legal, main, annotations, found, 0, firstPly);
        int plies = main.n;
        boolean annotated = !(annotations.n == 1 && annotations.a[0] == 0);

        String white = "?", black = "?", event = "?", site = "?";
        int date = 0, round = 0, subround = 0, whiteElo = 0, blackElo = 0, eco = GameHeader.ECO_UNKNOWN, result = 0;
        Map<String, String> extra = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : g.tags.entrySet()) {
            if (e.getKey().equals(cz.technecium.openchessdb.db.ImportResult.NOTE_TAG)) {
                continue; // for the report of the import, not for the database
            }
            String v = e.getValue();
            String canonical;
            switch (e.getKey()) {
                case "White" -> canonical = white = v;
                case "Black" -> canonical = black = v;
                case "Event" -> canonical = event = v;
                case "Site" -> canonical = site = v;
                case "Date" -> canonical = GameHeader.formatDate(date = GameHeader.parseDate(v));
                case "Round" -> {
                    int parsed = GameHeader.parseRound(v);
                    round = parsed >>> 16;
                    subround = parsed & 0xFFFF;
                    canonical = GameHeader.formatRound(round, subround);
                }
                case "Result" -> canonical = GameHeader.formatResult(result = GameHeader.parseResult(v));
                case "WhiteElo" -> canonical = v.isEmpty() ? v : formatElo(whiteElo = GameHeader.parseUnsigned(v, 0xFFFF));
                case "BlackElo" -> canonical = v.isEmpty() ? v : formatElo(blackElo = GameHeader.parseUnsigned(v, 0xFFFF));
                case "ECO" -> canonical = v.isEmpty() ? v : GameHeader.formatEco(eco = GameHeader.parseEco(v));
                case "FEN" -> canonical = v; // kept with the moves, see below
                case "SetUp" -> canonical = fen != null ? v : null;
                default -> canonical = null;
            }
            if (!v.equals(canonical)) {
                extra.put(e.getKey(), v);
            }
        }
        if (extra.size() > 0xFFFF) {
            throw new GameFormatException("Too many tags");
        }
        for (String name : new String[] {white, black, event, site}) {
            // 3 bytes per char is the UTF-8 worst case; only measure names that could be too long
            if (name.length() > 0xFFFF / 3 && name.getBytes(StandardCharsets.UTF_8).length > 0xFFFF) {
                throw new GameFormatException("Player, event or site name longer than 65535 bytes");
            }
        }

        Buf rec = main;
        rec.put((fen != null ? SECTION_START : 0) | (extra.isEmpty() ? 0 : SECTION_TAGS) | (annotated ? SECTION_ANNOTATIONS : 0));
        if (fen != null) {
            rec.shortText(fen);
        }
        if (!extra.isEmpty()) {
            rec.u16(extra.size());
            for (Map.Entry<String, String> e : extra.entrySet()) {
                rec.shortText(e.getKey());
                rec.shortText(e.getValue());
            }
        }
        if (annotated) {
            rec.bytes(annotations);
        }
        String note = g.tags.get(cz.technecium.openchessdb.db.ImportResult.NOTE_TAG); // of who read the game from another format
        int flags = (fen != null ? GameHeader.FLAG_CUSTOM_START : 0)
                | (chess960 || played960 ? GameHeader.FLAG_CHESS960 : 0)
                | (found.comments ? GameHeader.FLAG_HAS_COMMENTS : 0)
                | (found.variations ? GameHeader.FLAG_HAS_VARIATIONS : 0);
        return new Prepared(white, black, event, site, date, round, subround, whiteElo, blackElo, eco, plies, result,
                flags, Arrays.copyOf(rec.a, rec.n), found.truncated, note == null ? found.cut : found.cut == null ? note : note + "; " + found.cut,
                found.nullMove || note != null && note.contains(cz.technecium.openchessdb.db.ImportResult.NULL_MOVE));
    }

    /**
     * Encodes one line: its moves into {@code moves}, its annotations into {@code out}. The board is
     * left after the last encoded move. An illegal move fails the game in the main line (depth 0)
     * and cuts the line short in a variation.
     */
    private static void encodeLine(PgnLine line, Board board, int[] legal, Buf moves, Buf out, Found found, int depth, int ply)
            throws GameFormatException {
        Buf entries = new Buf();
        int entryCount = 0, lastIndex = 0, count = 0;
        boolean cut = false;
        for (PgnMove pm : line.moves) {
            int n = board.legalMoves(legal);
            int move = San.parse(board, pm.san, legal, n);
            if (move < 0) {
                if (depth == 0) {
                    throw new GameFormatException("Illegal or ambiguous move '" + pm.san + "' at ply " + (count + 1));
                }
                found.truncated = true;
                boolean pass = pm.san.equals("--") || pm.san.equals("Z0");
                found.nullMove |= pass;
                if (found.cut == null) {
                    String at = cz.technecium.openchessdb.db.ImportResult.moveNumber(ply + count);
                    found.cut = pass ? "variation cut at a " + cz.technecium.openchessdb.db.ImportResult.NULL_MOVE + ", " + at
                            : "variation cut at the illegal move " + at + " " + pm.san;
                }
                cut = true;
                break;
            }
            if (depth == 0 && count == MAX_PLIES) {
                throw new GameFormatException("Game has more than " + MAX_PLIES + " plies");
            }
            Buf variations = null;
            int variationCount = 0;
            for (PgnLine v : pm.variations) {
                if (depth >= MAX_DEPTH) {
                    found.truncated = true;
                    if (found.cut == null) {
                        found.cut = "variations nested deeper than " + MAX_DEPTH + " left out";
                    }
                    continue;
                }
                Buf vMoves = new Buf(), vAnnotations = new Buf();
                encodeLine(v, board.copy(), new int[Board.MAX_MOVES], vMoves, vAnnotations, found, depth + 1, ply + count);
                if (vMoves.n == 0) {
                    continue; // nothing playable in it
                }
                if (variations == null) {
                    variations = new Buf();
                }
                variations.varint(vMoves.n);
                variations.bytes(vMoves);
                variations.bytes(vAnnotations);
                variationCount++;
            }
            int kinds = (pm.commentBefore != null ? COMMENT_BEFORE : 0) | (pm.commentAfter != null ? COMMENT_AFTER : 0)
                    | (pm.nags.isEmpty() ? 0 : NAGS) | (variationCount > 0 ? VARIATIONS : 0);
            if (kinds != 0) {
                entries.varint(count - lastIndex);
                lastIndex = count;
                entries.put(kinds);
                if (pm.commentBefore != null) entries.text(pm.commentBefore);
                if (pm.commentAfter != null) entries.text(pm.commentAfter);
                if (!pm.nags.isEmpty()) {
                    entries.varint(pm.nags.size());
                    for (int nag : pm.nags) {
                        entries.varint(nag);
                    }
                }
                if (variationCount > 0) {
                    entries.varint(variationCount);
                    entries.bytes(variations);
                    found.variations = true;
                }
                found.comments |= (kinds & (COMMENT_BEFORE | COMMENT_AFTER)) != 0;
                entryCount++;
            }
            moves.put(Arrays.binarySearch(legal, 0, n, move));
            board.make(move);
            count++;
        }
        if (!cut && line.trailingComment != null) {
            entries.varint(count - lastIndex);
            entries.put(COMMENT_BEFORE);
            entries.text(line.trailingComment);
            found.comments = true;
            entryCount++;
        }
        out.varint(entryCount);
        out.bytes(entries);
    }

    private static String formatElo(int elo) {
        return elo == 0 ? null : Integer.toString(elo);
    }

    /** Sequential reader over a record. */
    private static final class In {
        final byte[] a;
        int pos;

        In(byte[] a, int pos) {
            this.a = a;
            this.pos = pos;
        }

        int u8() {
            return a[pos++] & 0xFF;
        }

        int u16() {
            return u8() | u8() << 8;
        }

        int varint() {
            int v = 0, shift = 0, b;
            do {
                b = u8();
                v |= (b & 0x7F) << shift;
                shift += 7;
            } while (b >= 0x80);
            return v;
        }

        String text(int len) {
            String s = new String(a, pos, len, StandardCharsets.UTF_8);
            pos += len;
            return s;
        }
    }

    /** The start position stored in a moves record, or null if the game starts from the initial position. */
    public static String startFen(byte[] record, int plyCount) {
        In in = new In(record, plyCount);
        return (in.u8() & SECTION_START) != 0 ? in.text(in.u16()) : null;
    }

    /** Whether a record with this sections byte (the one after the moves of the main line) carries tags of its own. */
    public static boolean hasExtraTags(int sectionsByte) {
        return (sectionsByte & SECTION_TAGS) != 0;
    }

    /**
     * The value of a tag the record keeps verbatim, or null. Those are the tags without a field in
     * the header, and header tags whose value the header could not hold exactly.
     */
    public static String extraTag(byte[] record, int plyCount, String name) {
        In in = new In(record, plyCount);
        int sections = in.u8();
        if ((sections & SECTION_START) != 0) {
            in.text(in.u16());
        }
        if ((sections & SECTION_TAGS) != 0) {
            int count = in.u16();
            for (int i = 0; i < count; i++) {
                String tag = in.text(in.u16());
                String value = in.text(in.u16());
                if (tag.equals(name)) {
                    return value;
                }
            }
        }
        return null;
    }

    /** Rebuilds the PGN game: the tags in export order and the move tree as SAN with its annotations. */
    public static PgnGame decode(GameHeader h, byte[] record, NameDictionary names) {
        PgnGame g = new PgnGame();
        In in = new In(record, h.plyCount());
        int sections = readTags(h, in, names, g.tags);
        String fen = g.tags.get("FEN");
        Board board = fen != null ? Board.fromStoredFen(fen, (h.flags() & GameHeader.FLAG_CHESS960) != 0) : Board.start();
        In annotations = (sections & SECTION_ANNOTATIONS) != 0 ? in : null;
        decodeLine(g.main, board, record, 0, h.plyCount(), annotations);
        return g;
    }

    /** The game's PGN tags in export order; a custom start position appears as the SetUp and FEN tags. */
    public static Map<String, String> decodeTags(GameHeader h, byte[] record, NameDictionary names) {
        Map<String, String> tags = new LinkedHashMap<>();
        readTags(h, new In(record, h.plyCount()), names, tags);
        return tags;
    }

    /** Reads the sections byte, start position and tags; leaves {@code in} at the annotations. */
    private static int readTags(GameHeader h, In in, NameDictionary names, Map<String, String> tags) {
        int sections = in.u8();
        String fen = (sections & SECTION_START) != 0 ? in.text(in.u16()) : null;
        tags.put("Event", names.get(NameDictionary.EVENT, h.eventId()));
        tags.put("Site", names.get(NameDictionary.SITE, h.siteId()));
        tags.put("Date", GameHeader.formatDate(h.date()));
        tags.put("Round", GameHeader.formatRound(h.round(), h.subround()));
        tags.put("White", names.get(NameDictionary.PLAYER, h.whiteId()));
        tags.put("Black", names.get(NameDictionary.PLAYER, h.blackId()));
        tags.put("Result", GameHeader.formatResult(h.result()));
        if (h.whiteElo() != 0) tags.put("WhiteElo", Integer.toString(h.whiteElo()));
        if (h.blackElo() != 0) tags.put("BlackElo", Integer.toString(h.blackElo()));
        if (h.eco() != GameHeader.ECO_UNKNOWN) tags.put("ECO", GameHeader.formatEco(h.eco()));
        if (fen != null) {
            tags.put("SetUp", "1");
            tags.put("FEN", fen);
        }
        if ((sections & SECTION_TAGS) != 0) {
            int count = in.u16();
            for (int i = 0; i < count; i++) {
                String name = in.text(in.u16());
                tags.put(name, in.text(in.u16()));
            }
        }
        if ((h.flags() & GameHeader.FLAG_CHESS960) != 0) {
            tags.putIfAbsent("Variant", "Chess960"); // recognised by its castling rights when it came without the tag
        }
        return sections;
    }

    /**
     * Decodes {@code count} moves starting at {@code moves[offset]} into {@code line}, weaving in the
     * line's annotations read from {@code in} (null: the line has none).
     */
    private static void decodeLine(PgnLine line, Board board, byte[] moves, int offset, int count, In in) {
        int[] legal = new int[Board.MAX_MOVES];
        int entries = in == null ? 0 : in.varint();
        int next = entries > 0 ? in.varint() : -1;
        for (int i = 0; i < count; i++) {
            int n = board.legalMoves(legal);
            int idx = moves[offset + i] & 0xFF;
            if (idx >= n) {
                throw new IllegalStateException("Corrupt move data at ply " + (i + 1));
            }
            PgnMove pm = new PgnMove(San.format(board, legal[idx], legal, n));
            if (next == i) {
                int kinds = in.u8();
                if ((kinds & COMMENT_BEFORE) != 0) pm.commentBefore = in.text(in.varint());
                if ((kinds & COMMENT_AFTER) != 0) pm.commentAfter = in.text(in.varint());
                if ((kinds & NAGS) != 0) {
                    for (int k = in.varint(); k > 0; k--) {
                        pm.nags.add(in.varint());
                    }
                }
                if ((kinds & VARIATIONS) != 0) {
                    for (int k = in.varint(); k > 0; k--) {
                        int vCount = in.varint();
                        int vOffset = in.pos;
                        in.pos += vCount;
                        PgnLine v = new PgnLine();
                        decodeLine(v, board.copy(), in.a, vOffset, vCount, in);
                        pm.variations.add(v);
                    }
                }
                next = --entries > 0 ? i + in.varint() : -1;
            }
            line.moves.add(pm);
            board.make(legal[idx]);
        }
        if (next == count) {
            in.u8();
            line.trailingComment = in.text(in.varint());
        }
    }
}

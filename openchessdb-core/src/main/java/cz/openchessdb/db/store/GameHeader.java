package cz.openchessdb.db.store;

import java.nio.ByteBuffer;

/**
 * Fixed-width game record of {@code games.hdr} (48 bytes, little-endian):
 *
 * <pre>
 * u32 whiteId, blackId, eventId, siteId   ids into the name dictionary
 * u32 date                                year &lt;&lt; 9 | month &lt;&lt; 5 | day, 0 = unknown part
 * u16 round, whiteElo, blackElo           0 = unknown
 * u16 eco                                 letter * 100 + number, 0xFFFF = unknown
 * u16 plyCount
 * u8  result                              0 = *, 1 = 1-0, 2 = 0-1, 3 = 1/2-1/2
 * u8  flags
 * u64 movesOffset                         record in moves.dat
 * u32 movesLen
 * u16 subround                            the "2" of round "3.2", 0 = none
 * u16 reserved
 * </pre>
 */
public record GameHeader(
        int whiteId, int blackId, int eventId, int siteId,
        int date, int round, int whiteElo, int blackElo, int eco, int plyCount,
        int result, int flags, long movesOffset, int movesLen, int subround) {

    public static final int SIZE = 48;
    public static final int ECO_UNKNOWN = 0xFFFF;

    public static final int FLAG_DELETED = 1;
    /** The moves record has comments / variations (anywhere in the move tree). */
    public static final int FLAG_HAS_COMMENTS = 2;
    public static final int FLAG_HAS_VARIATIONS = 4;
    /** The game starts from a position stored in its moves record instead of the initial position. */
    public static final int FLAG_CUSTOM_START = 8;
    /** The game is Chess960: its Variant tag says so, or castling in its start position is not that of standard chess. */
    public static final int FLAG_CHESS960 = 16;

    public static final int RESULT_UNKNOWN = 0, RESULT_WHITE = 1, RESULT_BLACK = 2, RESULT_DRAW = 3;
    private static final String[] RESULTS = {"*", "1-0", "0-1", "1/2-1/2"};

    public boolean deleted() {
        return (flags & FLAG_DELETED) != 0;
    }

    public int year() {
        return date >>> 9;
    }

    public GameHeader withMoves(long offset, int len) {
        return new GameHeader(whiteId, blackId, eventId, siteId, date, round, whiteElo, blackElo, eco,
                plyCount, result, flags, offset, len, subround);
    }

    public GameHeader withFlags(int newFlags) {
        return new GameHeader(whiteId, blackId, eventId, siteId, date, round, whiteElo, blackElo, eco,
                plyCount, result, newFlags, movesOffset, movesLen, subround);
    }

    /** Writes 48 bytes at the buffer's position; the buffer must be little-endian. */
    void write(ByteBuffer b) {
        b.putInt(whiteId).putInt(blackId).putInt(eventId).putInt(siteId).putInt(date);
        b.putShort((short) round).putShort((short) whiteElo).putShort((short) blackElo);
        b.putShort((short) eco).putShort((short) plyCount);
        b.put((byte) result).put((byte) flags);
        b.putLong(movesOffset).putInt(movesLen).putShort((short) subround).putShort((short) 0);
    }

    static GameHeader read(ByteBuffer b) {
        int white = b.getInt(), black = b.getInt(), event = b.getInt(), site = b.getInt(), date = b.getInt();
        int round = b.getShort() & 0xFFFF, whiteElo = b.getShort() & 0xFFFF, blackElo = b.getShort() & 0xFFFF;
        int eco = b.getShort() & 0xFFFF, ply = b.getShort() & 0xFFFF;
        int result = b.get() & 0xFF, flags = b.get() & 0xFF;
        long offset = b.getLong();
        int len = b.getInt();
        int subround = b.getShort() & 0xFFFF;
        b.getShort();
        return new GameHeader(white, black, event, site, date, round, whiteElo, blackElo, eco, ply,
                result, flags, offset, len, subround);
    }

    // --- field codecs (PGN tag value <-> packed field) ---

    /** Parses a PGN date ("1994.03.??"); returns 0 if the value does not have that shape. */
    public static int parseDate(String s) {
        if (s == null) {
            return 0;
        }
        String[] p = s.split("\\.", -1);
        if (p.length > 3) {
            return 0;
        }
        int y = datePart(p[0], 9999);
        int m = p.length > 1 ? datePart(p[1], 12) : 0;
        int d = p.length > 2 ? datePart(p[2], 31) : 0;
        return y < 0 || m < 0 || d < 0 ? 0 : y << 9 | m << 5 | d;
    }

    private static int datePart(String s, int max) {
        if (s.isEmpty() || s.chars().allMatch(c -> c == '?')) {
            return 0;
        }
        int v = parseUnsigned(s, max);
        return v == 0 ? -1 : v;
    }

    public static String formatDate(int date) {
        int y = date >>> 9, m = (date >>> 5) & 15, d = date & 31;
        return (y == 0 ? "????" : String.format("%04d", y)) + "."
                + (m == 0 ? "??" : String.format("%02d", m)) + "."
                + (d == 0 ? "??" : String.format("%02d", d));
    }

    /** Parses a plain decimal number in 1..max; returns 0 for anything else. */
    /**
     * Parses a PGN round: "3", or "3.2" for board, game or sub-round 2 of round 3. Returns
     * {@code round << 16 | subround}, 0 if the value does not start with a number. Anything after
     * a second dot is ignored.
     */
    public static int parseRound(String s) {
        if (s == null) {
            return 0;
        }
        int dot = s.indexOf('.');
        int round = parseUnsigned(dot < 0 ? s : s.substring(0, dot), 0xFFFF);
        if (round == 0 || dot < 0) {
            return round << 16;
        }
        int next = s.indexOf('.', dot + 1);
        return round << 16 | parseUnsigned(s.substring(dot + 1, next < 0 ? s.length() : next), 0xFFFF);
    }

    /** "?" for an unknown round, else "3" or "3.2". */
    public static String formatRound(int round, int subround) {
        return round == 0 ? "?" : subround == 0 ? Integer.toString(round) : round + "." + subround;
    }

    public static int parseUnsigned(String s, int max) {
        if (s == null || s.isEmpty() || s.length() > 9) {
            return 0;
        }
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return 0;
            }
            v = v * 10 + (c - '0');
        }
        return v > max ? 0 : v;
    }

    public static int parseEco(String s) {
        if (s == null || s.length() != 3) {
            return ECO_UNKNOWN;
        }
        char l = s.charAt(0), a = s.charAt(1), b = s.charAt(2);
        if (l < 'A' || l > 'E' || a < '0' || a > '9' || b < '0' || b > '9') {
            return ECO_UNKNOWN;
        }
        return (l - 'A') * 100 + (a - '0') * 10 + (b - '0');
    }

    public static String formatEco(int eco) {
        return eco == ECO_UNKNOWN ? null : "" + (char) ('A' + eco / 100) + (char) ('0' + eco / 10 % 10) + (char) ('0' + eco % 10);
    }

    public static int parseResult(String s) {
        for (int i = 1; i < RESULTS.length; i++) {
            if (RESULTS[i].equals(s)) {
                return i;
            }
        }
        return RESULT_UNKNOWN;
    }

    public static String formatResult(int result) {
        return RESULTS[result & 3];
    }
}

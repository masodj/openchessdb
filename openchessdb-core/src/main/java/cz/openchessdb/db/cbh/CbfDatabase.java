package cz.openchessdb.db.cbh;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.db.chess.San;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Reads a database in the oldest format of ChessBase, the one of its versions for DOS and of
 * Fritz up to 4: a {@code .cbf} file with the games and a {@code .cbi} file that says where each
 * begins. It is used through {@link CbhDatabase}, which opens every format.
 *
 * <p>The {@code .cbi} is numbers of 32 bits, high byte first: the number of games and one, then
 * for each game where it begins in the {@code .cbf}, with its number and one added, and one more
 * for where the last ends.
 *
 * <p>A game is 14 bytes of game data, the players, the source, the moves, the comments and, if
 * it does not begin from the start position, 33 bytes of that position. The first four are made
 * unreadable, each in its way, with a number that is multiplied from byte to byte, from the last
 * byte to the first. The game data: the year less 1900 (127 unknown), the result (0 Black won,
 * 1 draw, 2 White won), the length of the moves and one (16 bits), the lengths of the players
 * and of the source in the low six bits of a byte each, the length of the comments (16 bits),
 * the ratings (1600 and five times the byte), two bytes of flags, the number of moves and a
 * checksum. The high bits of the two lengths and five bits of the first flags are the ECO code;
 * of a game with a start position the flags say who is to move, who may castle and where a pawn
 * can be taken in passing, and the first flag of all that there is such a position. Bit 7 of
 * the first flags is a deleted game.
 *
 * <p>A move is a byte: its place, counted from 1, in the list of the moves of the position as
 * ChessBase made that list, whether they leave the king in check or not - the pieces in the
 * order of their squares from a1 up the file to a8, then b1 and so on, the moves of each in a
 * fixed order of directions. 0xFF begins an alternative to the move before it, 0x80 ends it.
 * Bit 7 of a move says that the comments have something for it: symbols of the move, of the
 * position and one that goes before the move, and a text.
 *
 * <p>The format was never published. What is said here was learned from what two readers under
 * the GPL do, CBUFF (1993) and Scidb; this reader was written anew from those facts and checked
 * against a database of Fritz 3. No code of theirs was used. See THIRD-PARTY.md.
 */
final class CbfDatabase implements CbhDatabase.Format {
    private static final int HEAD = 14, SET_UP = 33;
    /**
     * The characters of the code pages of DOS from 0x80 on: of western Europe (850) and of central Europe (852).
     */
    private static final String WESTERN = "\u00c7\u00fc\u00e9\u00e2\u00e4\u00e0\u00e5\u00e7\u00ea\u00eb\u00e8\u00ef\u00ee\u00ec\u00c4\u00c5\u00c9\u00e6\u00c6\u00f4\u00f6\u00f2\u00fb\u00f9\u00ff\u00d6\u00dc\u00f8\u00a3\u00d8\u00d7\u0192\u00e1\u00ed\u00f3\u00fa\u00f1\u00d1\u00aa\u00ba\u00bf\u00ae\u00ac\u00bd\u00bc\u00a1\u00ab\u00bb\u2591\u2592\u2593\u2502\u2524\u00c1\u00c2\u00c0\u00a9\u2563\u2551\u2557\u255d\u00a2\u00a5\u2510\u2514\u2534\u252c\u251c\u2500\u253c\u00e3\u00c3\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u00a4\u00f0\u00d0\u00ca\u00cb\u00c8\u0131\u00cd\u00ce\u00cf\u2518\u250c\u2588\u2584\u00a6\u00cc\u2580\u00d3\u00df\u00d4\u00d2\u00f5\u00d5\u00b5\u00fe\u00de\u00da\u00db\u00d9\u00fd\u00dd\u00af\u00b4\u00ad\u00b1\u2017\u00be\u00b6\u00a7\u00f7\u00b8\u00b0\u00a8\u00b7\u00b9\u00b3\u00b2\u25a0\u00a0";
    private static final String CENTRAL = "\u00c7\u00fc\u00e9\u00e2\u00e4\u016f\u0107\u00e7\u0142\u00eb\u0150\u0151\u00ee\u0179\u00c4\u0106\u00c9\u0139\u013a\u00f4\u00f6\u013d\u013e\u015a\u015b\u00d6\u00dc\u0164\u0165\u0141\u00d7\u010d\u00e1\u00ed\u00f3\u00fa\u0104\u0105\u017d\u017e\u0118\u0119\u00ac\u017a\u010c\u015f\u00ab\u00bb\u2591\u2592\u2593\u2502\u2524\u00c1\u00c2\u011a\u015e\u2563\u2551\u2557\u255d\u017b\u017c\u2510\u2514\u2534\u252c\u251c\u2500\u253c\u0102\u0103\u255a\u2554\u2569\u2566\u2560\u2550\u256c\u00a4\u0111\u0110\u010e\u00cb\u010f\u0147\u00cd\u00ce\u011b\u2518\u250c\u2588\u2584\u0162\u016e\u2580\u00d3\u00df\u00d4\u0143\u0144\u0148\u0160\u0161\u0154\u00da\u0155\u0170\u00fd\u00dd\u0163\u00b4\u00ad\u02dd\u02db\u02c7\u02d8\u00a7\u00f7\u00b8\u00b0\u00a8\u02d9\u0171\u0158\u0159\u25a0\u00a0";
    private static final int K = 1, Q = 2, R = 3, B = 4, N = 5, P = 6;
    private static final int[][] KING = {{-1, -1}, {-1, 0}, {-1, 1}, {0, -1}, {0, 1}, {1, -1}, {1, 0}, {1, 1}};
    private static final int[][] QUEEN = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}, {-1, 0}, {0, -1}, {1, 0}, {0, 1}};
    private static final int[][] ROOK = {{-1, 0}, {0, -1}, {1, 0}, {0, 1}};
    private static final int[][] BISHOP = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
    private static final int[][] KNIGHT = {{-2, -1}, {-2, 1}, {2, -1}, {2, 1}, {-1, -2}, {-1, 2}, {1, -2}, {1, 2}};
    /**
     * What a move of the list is besides a move of a piece from a square to a square.
     */
    private static final int DOUBLE = 1, PASSING = 2, SHORT = 3, LONG = 4, NOTHING = 5;
    /**
     * Whether the last game was read the way the earlier ChessBase counted moves.
     */
    private volatile boolean earlier;
    /**
     * The symbols of a move and of a position as numbers of PGN; 0 where PGN has none.
     */
    private static final int[] OF_MOVE = {0, 1, 2, 5, 6, 3, 4};
    private static final int[] OF_POSITION = {0, 18, 16, 14, 10, 13, 15, 17, 19, 0, 0, 132, 36, 40, 136, 7};

    private final FileChannel games;
    private final long[] at;
    private final String high;
    private final long indexSize;
    /**
     * What was left out of the game read last, or null.
     */
    private String cut;

    private CbfDatabase(FileChannel games, long[] at, long indexSize, Charset codePage) {
        this.games = games;
        this.at = at;
        this.indexSize = indexSize;
        // the code page of Windows that was asked for tells which one of DOS the database was written with
        this.high = codePage != null && codePage.name().equalsIgnoreCase("windows-1250") ? CENTRAL : WESTERN;
    }

    static boolean isCbf(Path file) {
        return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".cbf");
    }

    static CbfDatabase open(Path cbf, Charset codePage) throws IOException {
        String name = cbf.getFileName().toString();
        String wanted = name.substring(0, name.length() - 1) + "i";
        Path index;
        try (Stream<Path> files = Files.list(cbf.toAbsolutePath().getParent())) {
            index = files.filter(f -> f.getFileName().toString().equalsIgnoreCase(wanted) && Files.isRegularFile(f)).findFirst().orElse(null);
        }
        if (index == null) {
            throw new IOException("The index of the games (.cbi) is missing next to " + name);
        }
        byte[] cbi = Files.readAllBytes(index);
        if (cbi.length < 8) {
            throw new IOException("The index of the games (.cbi) is cut short: " + index.getFileName());
        }
        ByteBuffer b = ByteBuffer.wrap(cbi);
        // as many games as the index says and has room for; the entry after the last says where that one ends
        int count = (int) Math.max(0, Math.min((b.getInt(0) & 0xffffffffL) - 1, cbi.length / 4 - 2));
        long[] at = new long[count + 1];
        for (int i = 0; i <= count; i++) {
            at[i] = (b.getInt(4 + 4 * i) & 0xffffffffL) - (i + 2);
        }
        return new CbfDatabase(FileChannel.open(cbf, StandardOpenOption.READ), at, cbi.length, codePage);
    }

    @Override
    public int records() {
        return at.length - 1;
    }

    @Override
    public void close() throws IOException {
        games.close();
    }

    /**
     * The bytes of a game, as the file has them.
     */
    private byte[] record(int id) throws IOException, CbhException {
        if (id < 1 || id >= at.length) {
            throw new CbhException("no record " + id);
        }
        long from = at[id - 1], to = at[id];
        ByteBuffer b = to - from < HEAD || to - from > 1 << 20 ? null : CbhDatabase.read(games, from, (int) (to - from));
        if (b == null) {
            throw new CbhException("the index names a place for the game that the file does not have");
        }
        return b.array();
    }

    /**
     * The game data, readable.
     */
    private static int[] head(byte[] record) {
        int[] h = new int[HEAD];
        int key = 101;
        for (int i = HEAD - 1; i >= 0; i--) {
            h[i] = (record[i] ^ key) & 0xff;
            key = key * 3 & 0xff;
        }
        // the second flags are stored with the lengths of the two texts mixed in
        h[11] ^= 14 + (h[4] & 63) + (h[5] & 63) & 0xff;
        return h;
    }

    private static boolean sound(int[] h) {
        return (h[0] * 0x25 + h[5] + h[9] & 0xff) == h[13] || (h[3] * 0x1ec1 * (h[8] + 1) * h[0] & 0xff) == h[13];
    }

    /**
     * The parts of a record: where each begins, and after the last where the record should end.
     */
    private static int[] parts(int[] h) {
        int players = h[4] & 63, source = h[5] & 63, moves = Math.max(0, (h[2] << 8 | h[3]) - 1), comments = h[6] << 8 | h[7];
        int text = HEAD, movesAt = text + players + source, commentsAt = movesAt + moves, startAt = commentsAt + comments;
        return new int[]{text, text + players, movesAt, commentsAt, startAt, startAt + ((h[10] & 1) != 0 ? SET_UP : 0)};
    }

    private String text(byte[] bytes, int from, int to, boolean ofComment) {
        StringBuilder out = new StringBuilder(to - from);
        for (int i = from; i < to; i++) {
            int c = bytes[i] & 0xff;
            if (c < 0x20 || c == 0xfe) {
                out.append(' '); // also the end of a line of a comment
            } else if (c == '{' || c == '}') {
                out.append(c == '{' ? '(' : ')'); // a comment of PGN ends at a brace
            } else if (c < 0x80) {
                out.append((char) c);
            } else if (ofComment && c >= 0xb1 && c <= 0xb6) {
                out.append("KQNBRP".charAt(c - 0xb1)); // the pieces of ChessBase's own characters
            } else {
                out.append(high.charAt(c - 0x80));
            }
        }
        return out.toString().strip();
    }

    @Override
    public String cut() {
        return cut;
    }

    @Override
    public boolean deleted(int id) throws IOException, CbhException {
        return (head(record(id))[10] & 0x80) != 0;
    }

    @Override
    public String pgn(int id) throws IOException, CbhException {
        byte[] record = record(id);
        int[] h = head(record);
        if (!sound(h)) {
            throw new CbhException("the data of the game does not agree with its checksum");
        }
        if ((h[10] & 0x80) != 0) {
            return null;
        }
        int[] part = parts(h);
        if (part[5] > record.length) {
            throw new CbhException("the game is longer than its record");
        }
        int players = part[1] - part[0], source = part[2] - part[1];
        byte[] names = java.util.Arrays.copyOfRange(record, part[0], part[2]);
        int key = 3 * names.length & 0xff;
        for (int i = names.length - 1; i >= 0; i--) {
            names[i] ^= (byte) key;
            key = key * 3 & 0xff;
        }
        byte[] moves = java.util.Arrays.copyOfRange(record, part[2], part[3]);
        key = 7 * (moves.length + 1) & 0xff;
        for (int i = moves.length - 1; i >= 1; i--) {
            key = key * 7 & 0xff;
            moves[i] ^= (byte) key;
        }
        boolean setUp = (h[10] & 1) != 0;
        // ChessBase counted the moves in two ways, an earlier and a later one; a database is written in one of them,
        // so the way that read the last game is tried first, and the other where a game cannot be read with it
        CbhMoves.Tree tree;
        boolean way = earlier;
        try {
            cut = null;
            tree = new Reader(setUp ? record : null, part[4], h, moves, record, part[3], part[4], way).read();
        } catch (CbhException first) {
            try {
                cut = null;
                tree = new Reader(setUp ? record : null, part[4], h, moves, record, part[3], part[4], !way).read();
                earlier = !way;
            } catch (CbhException second) {
                cut = null;
                throw first;
            }
        }

        String[] who = players(text(names, 0, players, false));
        String event = text(names, players, players + source, false);
        // the round is in brackets after the players or in the source, the annotator in square brackets in the source
        String round = null, annotator = null;
        for (int k = 0; k < 2; k++) {
            String t = k == 0 ? who[1] : event;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\((\\d{1,3})(?:[./](\\d{1,3}))?\\)").matcher(t);
            if (m.find()) {
                round = round != null ? round : m.group(2) == null ? String.valueOf(Integer.parseInt(m.group(1)))
                        : Integer.parseInt(m.group(1)) + "." + Integer.parseInt(m.group(2));
                t = (t.substring(0, m.start()) + t.substring(m.end())).strip();
                if (k == 0) {
                    who[1] = t;
                } else {
                    event = t;
                }
            }
        }
        java.util.regex.Matcher named = java.util.regex.Pattern.compile("\\[([^\\]]+)\\]\\s*$").matcher(event);
        if (named.find()) {
            annotator = named.group(1).strip();
            event = event.substring(0, named.start()).strip();
        }
        StringBuilder out = new StringBuilder(1024);
        CbhDatabase.tag(out, "Event", event.isEmpty() ? "?" : event);
        CbhDatabase.tag(out, "Site", "?");
        int year = (byte) h[0];
        CbhDatabase.tag(out, "Date", year == 127 || 1900 + year < 1 ? "????.??.??" : String.format(Locale.ROOT, "%04d.??.??", 1900 + year));
        CbhDatabase.tag(out, "Round", round == null ? "?" : round);
        CbhDatabase.tag(out, "White", who[0].isEmpty() ? "?" : who[0]);
        CbhDatabase.tag(out, "Black", who[1].isEmpty() ? "?" : who[1]);
        String result = switch (h[1] & 3) {
            case 0 -> "0-1";
            case 1 -> "1/2-1/2";
            case 2 -> "1-0";
            default -> "*";
        };
        CbhDatabase.tag(out, "Result", result);
        if (h[8] > 0) {
            CbhDatabase.tag(out, "WhiteElo", String.valueOf(1600 + 5 * h[8]));
        }
        if (h[9] > 0) {
            CbhDatabase.tag(out, "BlackElo", String.valueOf(1600 + 5 * h[9]));
        }
        int eco = setUp ? 0 : (h[4] & 0xc0) >> 1 | (h[5] & 0xc0) << 1 | (h[10] & 0x3e) >> 1;
        if (eco > 0 && eco <= 500) {
            CbhDatabase.tag(out, "ECO", (char) ('A' + (eco - 1) / 100) + String.format(Locale.ROOT, "%02d", (eco - 1) % 100));
        }
        if (annotator != null && !annotator.isEmpty()) {
            CbhDatabase.tag(out, "Annotator", annotator);
        }
        CbhDatabase.movetext(out, tree, result);
        return out.toString();
    }

    /**
     * White and Black of the text of the players, which has a hyphen between them. Names have
     * hyphens too: of several, the one that parts the text most evenly is taken.
     */
    static String[] players(String text) {
        int best = -1;
        for (int i = text.indexOf('-'); i >= 0; i = text.indexOf('-', i + 1)) {
            if (best < 0 || Math.abs(2 * i - text.length()) < Math.abs(2 * best - text.length())) {
                best = i;
            }
        }
        return best < 0 ? new String[]{text.strip(), ""} : new String[]{text.substring(0, best).strip(), text.substring(best + 1).strip()};
    }

    /**
     * Reads the moves of a game: the board as ChessBase had it, and the list of moves as it made it.
     */
    private final class Reader {
        /**
         * The pieces by square, a file after another: 8 * file + rank; those of Black negative.
         */
        private int[] board = new int[64];
        private boolean white = true;
        /**
         * The file of the pawn that went two squares with the last move, or -1.
         */
        private int passing = -1;
        private final byte[] moves, comments;
        private int commentAt;
        private final int commentsEnd;
        private final CbhMoves.Tree tree = new CbhMoves.Tree();
        /**
         * The same game on the board of this program, which says what is legal and writes the moves.
         */
        private Board real;
        private final int[] legal = new int[Board.MAX_MOVES];
        private int played;
        /**
         * The earlier ChessBase kept the file of every pawn that went two squares; the later one only where a
         * pawn of the other side stands beside it and may take it.
         */
        private final boolean always;

        Reader(byte[] start, int startAt, int[] h, byte[] moves, byte[] comments, int commentsAt, int commentsEnd, boolean always) throws CbhException {
            this.always = always;
            this.moves = moves;
            this.comments = comments;
            this.commentAt = commentsAt;
            this.commentsEnd = commentsEnd;
            if (start == null) {
                int[] back = {R, N, B, Q, K, B, N, R};
                for (int file = 0; file < 8; file++) {
                    board[file * 8] = back[file];
                    board[file * 8 + 1] = P;
                    board[file * 8 + 6] = -P;
                    board[file * 8 + 7] = -back[file];
                }
                real = Board.start();
                return;
            }
            // a nibble for each square from a1 along the rank: king, queen, knight, bishop, rook, pawn, 8 more for Black
            int[] kinds = {0, K, Q, N, B, R, P};
            for (int i = 0; i < 64; i++) {
                int code = i % 2 == 0 ? start[startAt + i / 2] >> 4 & 15 : start[startAt + i / 2] & 15;
                if ((code & 7) == 7 || code == 8) {
                    throw new CbhException("unknown piece in the start position");
                }
                board[(i & 7) * 8 + (i >> 3)] = (code & 8) != 0 ? -kinds[code & 7] : kinds[code & 7];
            }
            white = (h[10] & 2) == 0;
            passing = (h[11] & 15) >= 1 && (h[11] & 15) <= 8 ? (h[11] & 15) - 1 : -1;
            StringBuilder fen = new StringBuilder();
            for (int rank = 7; rank >= 0; rank--) {
                int empty = 0;
                for (int file = 0; file < 8; file++) {
                    int p = board[file * 8 + rank];
                    if (p == 0) {
                        empty++;
                        continue;
                    }
                    if (empty > 0) {
                        fen.append(empty);
                        empty = 0;
                    }
                    char c = " KQRBNP".charAt(Math.abs(p));
                    fen.append(p < 0 ? Character.toLowerCase(c) : c);
                }
                if (empty > 0) {
                    fen.append(empty);
                }
                fen.append(rank > 0 ? "/" : "");
            }
            // a right to castle counts where king and rook stand for it
            StringBuilder rights = new StringBuilder();
            int[] bits = {8, 4, 32, 16};
            for (int r = 0; r < 4; r++) {
                int rank = r < 2 ? 0 : 7, sign = r < 2 ? 1 : -1;
                if ((h[10] & bits[r]) != 0 && board[4 * 8 + rank] == K * sign && board[(r % 2 == 0 ? 7 : 0) * 8 + rank] == R * sign) {
                    rights.append("KQkq".charAt(r));
                }
            }
            int number = (start[startAt + 32] & 0xff) + 1;
            String square = "-";
            if (passing >= 0) {
                int rank = white ? 5 : 2;
                boolean taker = passing > 0 && board[(passing - 1) * 8 + rank + (white ? -1 : 1)] == (white ? P : -P)
                        || passing < 7 && board[(passing + 1) * 8 + rank + (white ? -1 : 1)] == (white ? P : -P);
                square = taker && board[passing * 8 + rank] == 0 ? "" + (char) ('a' + passing) + (rank + 1) : "-";
            }
            fen.append(white ? " w " : " b ").append(rights.length() == 0 ? "-" : rights).append(' ').append(square).append(" 0 ").append(number);
            try {
                real = Board.fromFen(fen.toString());
            } catch (IllegalArgumentException e) {
                throw new CbhException("the start position is not one of a game: " + fen);
            }
            tree.fen = fen.toString();
            tree.blackStarts = !white;
            tree.firstMoveNumber = number;
        }

        private CbhException fail(String what) {
            return new CbhException("move " + (played + 1) + ": " + what);
        }

        CbhMoves.Tree read() throws CbhException {
            // for each alternative that is open: the game as it was when the alternative began
            ArrayDeque<Object[]> open = new ArrayDeque<>();
            Object[] before = null;
            CbhMoves.Node current = tree.root;
            for (int at = 0; at < moves.length; at++) {
                int x = moves[at] & 0xff;
                if (x == 0xff) {
                    if (before == null) {
                        throw fail("an alternative to no move");
                    }
                    if (open.size() >= 1024) {
                        throw fail("more than 1024 variations inside each other");
                    }
                    open.push(new Object[]{board, white, passing, real, current, before});
                    board = ((int[]) before[0]).clone();
                    white = (Boolean) before[1];
                    passing = (Integer) before[2];
                    real = ((Board) before[3]).copy();
                    current = current.parent;
                    before = null;
                } else if (x == 0x80) {
                    Object[] back = open.poll();
                    if (back == null) {
                        throw fail("the end of an alternative that did not begin");
                    }
                    board = (int[]) back[0];
                    white = (Boolean) back[1];
                    passing = (Integer) back[2];
                    real = (Board) back[3];
                    current = (CbhMoves.Node) back[4];
                    before = (Object[]) back[5];
                } else if ((x & 0x7f) == 0) {
                    break; // what ChessBase wrote at the end of some games
                } else {
                    // some games end with a byte that is no move of the position: they are kept without it
                    if (at == moves.length - 1 && open.isEmpty() && current != tree.root && move(x & 0x7f) == null) {
                        String note = "The last move of the game could not be read.";
                        current.after = current.after == null ? note : current.after + " " + note;
                        cut = "the last move, " + (played + 1) + ", is no move of the position: the game was taken without it";
                        break;
                    }
                    before = new Object[]{board.clone(), white, passing, real.copy()};
                    CbhMoves.Node node = play(x & 0x7f, current);
                    current.children.add(node);
                    current = node;
                    played++;
                    if ((x & 0x80) != 0) {
                        annotate(node);
                    }
                }
            }
            return tree;
        }

        /**
         * Plays the move with a place in the list of ChessBase, on its board and on the one of this program.
         */
        private CbhMoves.Node play(int place, CbhMoves.Node current) throws CbhException {
            int[] m = move(place);
            if (m == null) {
                throw fail("the position has no move number " + place);
            }
            int from = m[0], to = m[1], what = m[3], sign = white ? 1 : -1;
            if (what == NOTHING) {
                throw fail("a move that is none");
            }
            // on the board of this program: squares are a rank after another there
            int realFrom = (from & 7) * 8 + (from >> 3), realTo = (to & 7) * 8 + (to >> 3);
            int promotion = switch (m[2]) {
                case Q -> Board.QUEEN;
                case R -> Board.ROOK;
                case B -> Board.BISHOP;
                case N -> Board.KNIGHT;
                default -> 0;
            };
            int count = real.legalMoves(legal), found = Move.NULL;
            for (int i = 0; i < count; i++) {
                if (Move.from(legal[i]) == realFrom && Move.to(legal[i]) == realTo && Move.promo(legal[i]) == promotion) {
                    found = legal[i];
                }
            }
            if (found == Move.NULL) {
                throw fail("illegal move " + Move.uci(Move.of(realFrom, realTo, promotion)));
            }
            int ply = current == tree.root ? 0 : current.ply + 1;
            CbhMoves.Node node = new CbhMoves.Node(current, found, San.format(real, found, legal, count), ply);
            real.make(found);
            if (what == PASSING) {
                board[(to >> 3) * 8 + (from & 7)] = 0;
            }
            board[to] = m[2] != 0 ? m[2] * sign : board[from];
            board[from] = 0;
            if (what == SHORT || what == LONG) {
                int rank = from & 7, rookFrom = (what == SHORT ? 7 : 0) * 8 + rank, rookTo = (what == SHORT ? 5 : 3) * 8 + rank;
                board[rookTo] = board[rookFrom];
                board[rookFrom] = 0;
            }
            // castling leaves the file of the pawn as it was: ChessBase did, and counted moves by it
            if (what == DOUBLE) {
                int file = to >> 3, rank = to & 7, other = white ? -P : P;
                passing = always || file > 0 && board[(file - 1) * 8 + rank] == other || file < 7 && board[(file + 1) * 8 + rank] == other ? file : -1;
            } else if (what != SHORT && what != LONG) {
                passing = -1;
            }
            white = !white;
            return node;
        }

        /**
         * The move with a place in the list, counted from 1: from, to, what a pawn becomes, and what kind of move; null if the list is shorter.
         */
        private int[] move(int place) {
            int sign = white ? 1 : -1, left = place;
            for (int square = 0; square < 64; square++) {
                int p = board[square] * sign;
                if (p <= 0) {
                    continue;
                }
                int file = square >> 3, rank = square & 7;
                if (p == P) {
                    int forward = white ? 1 : -1, last = white ? 7 : 0;
                    if (rank == (white ? 1 : 6) && board[square + forward] == 0 && board[square + 2 * forward] == 0 && --left == 0) {
                        return new int[]{square, square + 2 * forward, 0, DOUBLE};
                    }
                    int[] targets = {rank + forward >= 0 && rank + forward < 8 && board[square + forward] == 0 ? square + forward : -1,
                            file > 0 && rank != last && board[square - 8 + forward] * sign < 0 ? square - 8 + forward : -1,
                            file < 7 && rank != last && board[square + 8 + forward] * sign < 0 ? square + 8 + forward : -1};
                    for (int to : targets) {
                        if (to < 0) {
                            continue;
                        }
                        if ((to & 7) == last) {
                            for (int becomes : new int[]{Q, R, B, N}) {
                                if (--left == 0) {
                                    return new int[]{square, to, becomes, 0};
                                }
                            }
                        } else if (--left == 0) {
                            return new int[]{square, to, 0, 0};
                        }
                    }
                    if (rank == (white ? 4 : 3)) {
                        if (passing >= 0) {
                            if (file == passing + 1 && --left == 0) {
                                return new int[]{square, square - 8 + forward, 0, PASSING};
                            }
                            if (file == passing - 1 && --left == 0) {
                                return new int[]{square, square + 8 + forward, 0, PASSING};
                            }
                        }
                        // counted by ChessBase for the pawn of the a-file, though it is no move: whenever no pawn is kept as one to take in passing
                        if (file == 0 && passing < 0 && --left == 0) {
                            return new int[]{square, square, 0, NOTHING};
                        }
                    }
                    continue;
                }
                int[][] directions = p == K ? KING : p == Q ? QUEEN : p == R ? ROOK : p == B ? BISHOP : KNIGHT;
                for (int[] d : directions) {
                    int f = file + d[0], r = rank + d[1];
                    while (f >= 0 && f < 8 && r >= 0 && r < 8) {
                        int target = board[f * 8 + r] * sign;
                        if (target > 0) {
                            break;
                        }
                        if (--left == 0) {
                            return new int[]{square, f * 8 + r, 0, 0};
                        }
                        if (target < 0 || p == K || p == N) {
                            break;
                        }
                        f += d[0];
                        r += d[1];
                    }
                }
                int home = white ? 0 : 7;
                if (p == K && square == 4 * 8 + home) {
                    if (board[7 * 8 + home] == R * sign && board[5 * 8 + home] == 0 && board[6 * 8 + home] == 0 && --left == 0) {
                        return new int[]{square, 6 * 8 + home, 0, SHORT};
                    }
                    if (board[home] == R * sign && board[8 + home] == 0 && board[16 + home] == 0 && board[24 + home] == 0 && --left == 0) {
                        return new int[]{square, 2 * 8 + home, 0, LONG};
                    }
                }
            }
            return null;
        }

        /**
         * What the comments have for a move: 0xFF, a symbol of the move, one of the position, one
         * that goes before the move, a byte that is not known, and a text up to the next 0xFF.
         * It may end early, with the 0xFF of the next.
         */
        private void annotate(CbhMoves.Node node) {
            if (commentAt >= commentsEnd || (comments[commentAt] & 0xff) != 0xff) {
                return; // nothing there: the move stays as it is
            }
            int i = commentAt + 1;
            int[] symbols = new int[2];
            int count = 0;
            int[][] tables = {OF_MOVE, OF_POSITION, null};
            int k = 0;
            for (; k < 3 && i < commentsEnd && (comments[i] & 0xff) != 0xff; k++, i++) {
                int value = comments[i] & 0xff;
                if (tables[k] != null && value < tables[k].length && tables[k][value] != 0) {
                    symbols[count++] = tables[k][value];
                }
            }
            if (k == 3 && i < commentsEnd && (comments[i] & 0xff) != 0xff) {
                // the byte that is not known: nothing where the text follows at once, else part of the text
                int from = comments[i] == 0 ? i + 1 : i;
                int to = from;
                while (to < commentsEnd && (comments[to] & 0xff) != 0xff) {
                    to++;
                }
                String text = text(comments, from, to, true);
                if (!text.isEmpty()) {
                    node.after = text;
                }
                i = to;
            }
            if (count > 0) {
                node.symbols = java.util.Arrays.copyOf(symbols, count);
            }
            commentAt = i;
        }
    }

    @Override
    public String describe(int id) throws IOException {
        StringBuilder out = new StringBuilder();
        out.append("records: ").append(records()).append(", record asked for: ").append(id).append('\n');
        out.append(".cbf ").append(games.size()).append(" bytes, .cbi ").append(indexSize).append(" bytes\n");
        if (id < 1 || id >= at.length) {
            return out.append("no such record\n").toString();
        }
        out.append("the game is at: ").append(at[id - 1]).append(", the next at: ").append(at[id]).append('\n');
        try {
            byte[] record = record(id);
            int[] h = head(record);
            StringBuilder data = new StringBuilder();
            for (int i = 0; i < HEAD; i++) {
                data.append(String.format(Locale.ROOT, "%02x", h[i])).append(i % 4 == 3 ? " " : "");
            }
            int[] part = parts(h);
            out.append("game data as stored: ").append(CbhDatabase.hex(ByteBuffer.wrap(record), HEAD)).append('\n');
            out.append("game data: ").append(data.toString().trim()).append(", checksum ").append(sound(h) ? "right" : "wrong").append('\n');
            out.append("lengths: players ").append(part[1] - part[0]).append(", source ").append(part[2] - part[1]).append(", moves ")
                    .append(part[3] - part[2]).append(", comments ").append(part[4] - part[3]).append(", start position ")
                    .append(part[5] - part[4]).append("; together ").append(part[5]).append(" of the ").append(record.length)
                    .append(" bytes of the record\n");
            if (part[3] <= record.length) {
                byte[] moves = java.util.Arrays.copyOfRange(record, part[2], part[3]);
                int key = 7 * (moves.length + 1) & 0xff;
                for (int i = moves.length - 1; i >= 1; i--) {
                    key = key * 7 & 0xff;
                    moves[i] ^= (byte) key;
                }
                out.append("moves (").append(moves.length).append(" bytes): ").append(CbhDatabase.hex(ByteBuffer.wrap(moves), 256)).append('\n');
            }
            if (part[5] <= record.length && part[5] > part[4]) {
                out.append("start position: ").append(CbhDatabase.hex(ByteBuffer.wrap(record, part[4], SET_UP).slice(), SET_UP)).append('\n');
            }
            String pgn = pgn(id);
            out.append("read: ").append(pgn == null ? "a deleted game" : "a game of " + pgn.length() + " characters")
                    .append(cut == null ? "" : "; " + cut).append('\n');
        } catch (CbhException e) {
            out.append("read fails: ").append(e.getMessage()).append('\n');
        }
        return out.toString();
    }
}

package cz.technecium.openchessdb.db.book;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * An opening book of ChessBase: the file {@code .ctg} with its {@code .ctb} and {@code .cto}
 * beside it. All numbers have the high byte first.
 *
 * <p>The {@code .ctg} is pages of 4096 bytes, the first of them a head. A page begins with the
 * number of its positions and of its bytes in use, 16 bits each; the positions follow one after
 * another. A position is its key, the moves of the book - a byte with the length of the list,
 * then a code and an annotation for each move - and 33 bytes: the games (24 bits), those won by
 * the side to move, by the other side, and drawn, a number, two ratings as a count of games and a
 * sum, what the book recommends, a byte that is not known and an assessment.
 *
 * <p>The key is the position with White to move - with Black to move the colours are swapped
 * and the board is turned upside down - and, if nobody may castle and the king of the side to
 * move is on the queen's side, mirrored left to right. Its first byte has its length in the low
 * five bits, 0x20 if a pawn can be taken in passing and 0x40 if somebody may castle; then come
 * the squares from a1 up the file to a8, then b1 and so on, as bits: 0 an empty square, 11 a
 * pawn, 1011 a rook, 1010 a bishop, 1001 a knight, 10001 a queen, 10000 a king, each with a bit
 * more for the colour. The file of the pawn (3 bits) and the rights to castle (4 bits) are the
 * last bits of the last byte.
 *
 * <p>A sum over the key, with a table of 64 numbers, says where the position is: for the masks
 * 0, 1, 3, 7 and so on the place {@code (sum & mask) + mask} of the {@code .cto}, between the
 * two bounds the {@code .ctb} has, names a page that may have it.
 *
 * <p>The code of a move names a piece - the first, second or third of its kind on the way through
 * the squares in the order of the key - and how far it goes forward and to the right, the board
 * taken as going round. What the book says of a move - games, results, recommendation - it says
 * of the position after it, which is looked up for each move.
 *
 * <p>The format was never published. This was written from the public description of it, "The CTG
 * (Chessbase book) format, unofficial specification" (2007), from which the two tables are, and
 * checked against a book. No code of another reader was used. See THIRD-PARTY.md.
 */
final class CtgBook implements OpeningBook {
    private static final int PAGE = 4096, TAIL = 33;
    /** The table of the sum over a key. */
    private static final int[] SUM = {
        0x3100d2bf, 0x3118e3de, 0x34ab1372, 0x2807a847,
        0x1633f566, 0x2143b359, 0x26d56488, 0x3b9e6f59,
        0x37755656, 0x3089ca7b, 0x18e92d85, 0x0cd0e9d8,
        0x1a9e3b54, 0x3eaa902f, 0x0d9bfaae, 0x2f32b45b,
        0x31ed6102, 0x3d3c8398, 0x146660e3, 0x0f8d4b76,
        0x02c77a5f, 0x146c8799, 0x1c47f51f, 0x249f8f36,
        0x24772043, 0x1fbc1e4d, 0x1e86b3fa, 0x37df36a6,
        0x16ed30e4, 0x02c3148e, 0x216e5929, 0x0636b34e,
        0x317f9f56, 0x15f09d70, 0x131026fb, 0x38c784b1,
        0x29ac3305, 0x2b485dc5, 0x3c049ddc, 0x35a9fbcd,
        0x31d5373b, 0x2b246799, 0x0a2923d3, 0x08a96e9d,
        0x30031a9f, 0x08f525b5, 0x33611c06, 0x2409db98,
        0x0ca4feb2, 0x1000b71e, 0x30566e32, 0x39447d31,
        0x194e3752, 0x08233a95, 0x0f38fe36, 0x29c7cd57,
        0x0f7b3a39, 0x328e8a16, 0x1e7d1388, 0x0fba78f5,
        0x274c7e7c, 0x1e8be65c, 0x2fa0b0bb, 0x1eb6c371
    };
    /**
     * The codes of the moves: the code, the piece and which of its kind, how far forward and how
     * far to the right. Castling is {@link #SHORT} and {@link #LONG}.
     */
    private static final String CODES =
            "00P511 01N276 03Q202 04P210 05Q110 06P417 07Q307 08Q204 09B266 0aK170 0bR307 0cP117 0dB133 0eR203 "
            + "0fN176 10R320 12B177 13K110 14P811 15B155 16B366 17Q304 18P710 19N316 1aQ260 1bB117 1dB277 1eQ371 "
            + "21R207 22B226 23Q266 24P817 25Q311 26B171 27P317 28Q155 29Q106 2aN261 2bN327 2cQ353 2dP611 2eB111 "
            + "2fQ101 30N267 31Q103 32B255 33R304 34N121 35Q344 36N112 37Q140 38Q244 39Q105 3aB166 3bQ253 3cB153 "
            + "3dN376 3eB355 3fN312 40R302 41Q255 42Q171 43N372 44K171 45Q133 46Q355 4aP820 4bQ153 4cN221 4dQ210 "
            + "4eQ366 4fB377 50R160 51B371 52R106 54B217 55P310 57Q360 59Q310 5cP711 5dR303 5eR330 5fP520 60N321 "
            + "61Q166 62P220 63Q271 64Q301 65Q320 66B135 67K111 68B344 69R270 6aB144 6cQ362 6dB322 6eR105 6fQ277 "
            + "70Q335 71Q330 72B271 73B311 74Q102 75Q326 76Q350 77Q305 79B262 7aR130 7bR260 7cP311 7dR210 7eQ135 "
            + "7fR101 80Q162 81R110 82P617 83R305 85N127 86R107 87R150 89N361 8aN161 8bP111 8cK177 8eQ226 8fQ107 "
            + "90Q306 92Q211 93B326 94Q130 95R340 96P211 97K107 98R103 99R140 9aQ160 9bP320 9cR350 9dQ120 9eQ303 "
            + "9fB244 a0Q230 a1B317 a2Q122 a3P810 a5R250 a8R310 a9R202 abQ262 acQ377 adR204 aeQ233 b0Q240 b1P620 "
            + "b2B162 b4N367 b5R205 b7Q150 b8B353 b9B233 baQ322 bbP510 bcQ205 bdQ220 beK101 bfR306 c0R360 c1B122 "
            + "c2B222 c3B126 c4R201 c5R240 c6Q250 c7P717 c8P720 c9Q270 caB235 cbP610 ccB253 cdR102 ceQ370 cfP410 "
            + "d1P217 d2N212 d3N216 d4Q302 d5Q317 d6R370 d7Q117 d8R206 d9Q126 daN167 dbP120 dcQ333 deP517 dfK117 "
            + "e0N272 e1R170 e2B335 e3R230 e4B362 e5Q104 e6P420 e7Q144 e8R120 e9N172 eaQ340 ebP411 ecP110 edQ177 "
            + "eeQ217 efR104 f0Q207 f1Q111 f2R301 f3N227 f4R220 f5B211 f7N116 f8Q201 f9Q206 faQ203 fbQ222 fcB333 "
            + "fdQ170 feQ235 ";
    private static final int SHORT = 0x6b, LONG = 0xf6;
    /** For each code: kind, which of its kind (from 0), forward and right, four bits each; -1 for a code that is not known. */
    private static final int[] CODE = new int[256];

    static {
        Arrays.fill(CODE, -1);
        for (String c : CODES.trim().split(" ")) {
            int kind = switch (c.charAt(2)) {
                case 'P' -> Board.PAWN;
                case 'N' -> Board.KNIGHT;
                case 'B' -> Board.BISHOP;
                case 'R' -> Board.ROOK;
                case 'Q' -> Board.QUEEN;
                default -> Board.KING;
            };
            CODE[Integer.parseInt(c.substring(0, 2), 16)] = kind << 12 | (c.charAt(3) - '1') << 8 | (c.charAt(4) - '0') << 4 | (c.charAt(5) - '0');
        }
    }

    private final FileChannel pages;
    private final long pageCount;
    /** The {@code .cto}: for each place the page, or -1. */
    private final int[] places;
    private final long lower, upper;

    CtgBook(Path path) throws IOException {
        byte[] bounds = Files.readAllBytes(beside(path, "ctb"));
        byte[] index = Files.readAllBytes(beside(path, "cto"));
        if (bounds.length < 12 || index.length < 16) {
            throw new IOException("the files beside the book are too short: " + path.getFileName());
        }
        lower = ByteBuffer.wrap(bounds).getInt(4) & 0xffffffffL;
        upper = ByteBuffer.wrap(bounds).getInt(8) & 0xffffffffL;
        ByteBuffer cto = ByteBuffer.wrap(index);
        places = new int[(index.length - 16) / 4];
        for (int i = 0; i < places.length; i++) {
            places[i] = cto.getInt(16 + 4 * i);
        }
        pages = FileChannel.open(path);
        pageCount = pages.size() / PAGE - 1;
    }

    /** The file with another ending beside the book, however its name is written. */
    private static Path beside(Path book, String ending) throws IOException {
        String name = book.getFileName().toString();
        String wanted = name.substring(0, name.length() - 3) + ending;
        Path parent = book.toAbsolutePath().getParent();
        try (Stream<Path> files = Files.list(parent)) {
            return files.filter(f -> f.getFileName().toString().equalsIgnoreCase(wanted)).findFirst()
                    .orElseThrow(() -> new IOException("the book has no file ." + ending + " beside it: " + name));
        }
    }

    /** A position as the book has it: White to move. */
    private static final class Stored {
        /** The pieces by square, those of the side that is not to move with {@link Board#BLACK}. */
        final int[] at = new int[64];
        boolean turned, mirrored;
        /** The rights to castle: bit 3 the other side short, 2 the other side long, 1 the side to move short, 0 long. */
        int rights;
        /** The file of the pawn that can be taken in passing, or -1. */
        int passing = -1;

        /** The square of the board for a square of the stored position, and the other way round. */
        int square(int s) {
            return s ^ (turned ? 56 : 0) ^ (mirrored ? 7 : 0);
        }
    }

    private static Stored stored(Board b) {
        Stored s = new Stored();
        s.turned = !b.whiteToMove();
        int c = b.castling();
        boolean[] can = {(c & Board.WK) != 0, (c & Board.WQ) != 0, (c & Board.BK) != 0, (c & Board.BQ) != 0};
        int own = s.turned ? 2 : 0, other = 2 - own;
        s.rights = (can[other] ? 8 : 0) | (can[other + 1] ? 4 : 0) | (can[own] ? 2 : 0) | (can[own + 1] ? 1 : 0);
        int king = Long.numberOfTrailingZeros(b.pieces(Board.KING, b.whiteToMove()));
        s.mirrored = s.rights == 0 && (king & 7) < 4;
        for (int real = 0; real < 64; real++) {
            int p = b.pieceAt(real);
            if (p != 0) {
                s.at[s.square(real)] = s.turned ? p ^ Board.BLACK : p;
            }
        }
        int ep = b.epSquare();
        if (ep >= 0) {
            // only where a pawn stands beside the one that went two squares
            int to = s.square(ep), file = to & 7;
            boolean left = file > 0 && s.at[to - 9] == Board.PAWN, right = file < 7 && s.at[to - 7] == Board.PAWN;
            s.passing = (to >> 3) == 5 && (left || right) ? file : -1;
        }
        return s;
    }

    /** The key of a position. */
    static byte[] key(Board b) {
        return key(stored(b));
    }

    private static byte[] key(Stored s) {
        byte[] out = new byte[40];
        int bits = 8; // after the first byte
        for (int i = 0; i < 64; i++) {
            int p = s.at[(i & 7) * 8 + (i >> 3)];
            int code, length;
            switch (p & 7) {
                case 0 -> { code = 0; length = 1; }
                case Board.PAWN -> { code = 0b11; length = 2; }
                case Board.ROOK -> { code = 0b1011; length = 4; }
                case Board.BISHOP -> { code = 0b1010; length = 4; }
                case Board.KNIGHT -> { code = 0b1001; length = 4; }
                case Board.QUEEN -> { code = 0b10001; length = 5; }
                default -> { code = 0b10000; length = 5; }
            }
            if (p != 0) {
                code = code << 1 | ((p & Board.BLACK) != 0 ? 1 : 0);
                length++;
            }
            bits = put(out, bits, code, length);
        }
        int flags = (s.passing >= 0 ? 3 : 0) + (s.rights != 0 ? 4 : 0);
        if (flags == 0) {
            bits = bits % 8 == 0 ? bits + 8 : bits + 7 & ~7; // a whole byte of nothing, if the squares fill their bytes
        } else {
            while ((bits + flags) % 8 != 0) {
                bits++;
            }
            if (s.passing >= 0) {
                bits = put(out, bits, s.passing, 3);
            }
            if (s.rights != 0) {
                bits = put(out, bits, s.rights, 4);
            }
        }
        int length = bits / 8;
        out[0] = (byte) (length | (s.passing >= 0 ? 0x20 : 0) | (s.rights != 0 ? 0x40 : 0));
        return Arrays.copyOf(out, length);
    }

    private static int put(byte[] out, int at, int value, int length) {
        for (int i = length - 1; i >= 0; i--, at++) {
            if ((value >> i & 1) != 0) {
                out[at >> 3] |= (byte) (0x80 >> (at & 7));
            }
        }
        return at;
    }

    /** The sum over a key that says where the position is. */
    static int sum(byte[] key) {
        int state = 0, sum = 0;
        for (byte b : key) {
            state += (0x0f - (b & 0x0f)) * 4 + 1;
            sum += SUM[state & 0x3f];
            state += (0x0f - (b >> 4 & 0x0f)) * 4 + 1;
            sum += SUM[state & 0x3f];
        }
        return sum;
    }

    /** The position of a key: its list of moves and the 33 bytes after it, or null if the book does not have it. */
    private byte[] find(byte[] key) throws IOException {
        long sum = sum(key) & 0xffffffffL;
        for (long mask = 0; mask < 0x7fffffffL; mask = 2 * mask + 1) {
            long place = (sum & mask) + mask;
            if (place < lower) {
                continue;
            }
            if (place < places.length && places[(int) place] >= 0) {
                byte[] found = inPage(places[(int) place], key);
                if (found != null) {
                    return found;
                }
            }
            if (place >= upper) {
                break;
            }
        }
        return null;
    }

    private byte[] inPage(int number, byte[] key) throws IOException {
        if (number >= pageCount) {
            throw new IOException("the book is damaged: it has no page " + number);
        }
        ByteBuffer page = ByteBuffer.allocate(PAGE);
        long start = (number + 1L) * PAGE;
        while (page.hasRemaining()) {
            if (pages.read(page, start + page.position()) < 0) {
                throw new IOException("the book is damaged: page " + number + " is cut short");
            }
        }
        byte[] p = page.array();
        int count = (p[0] & 0xff) << 8 | p[1] & 0xff, used = Math.min(PAGE, (p[2] & 0xff) << 8 | p[3] & 0xff);
        int at = 4;
        for (int i = 0; i < count; i++) {
            int length = at < used ? p[at] & 0x1f : 0;
            int moves = length > 0 && at + length < used ? p[at + length] & 0xff : 0;
            int end = at + length + moves + TAIL;
            if (length == 0 || moves == 0 || end > used) {
                throw new IOException("the book is damaged: page " + number + " does not hold what it says");
            }
            if (length == key.length && Arrays.equals(p, at, at + length, key, 0, length)) {
                return Arrays.copyOfRange(p, at + length, end);
            }
            at = end;
        }
        return null;
    }

    private static int number(byte[] b, int at, int bytes) {
        int n = 0;
        for (int i = 0; i < bytes; i++) {
            n = n << 8 | b[at + i] & 0xff;
        }
        return n;
    }

    @Override
    public List<BookMove> moves(Board position) throws IOException {
        Stored s = stored(position);
        byte[] entry = find(key(s));
        if (entry == null) {
            return List.of();
        }
        int[] legal = new int[Board.MAX_MOVES];
        int count = position.legalMoves(legal);
        boolean white = position.whiteToMove();
        List<BookMove> found = new ArrayList<>();
        for (int i = 1; i + 1 < (entry[0] & 0xff); i += 2) {
            int move = move(position, s, entry[i] & 0xff, legal, count);
            if (move == Move.NULL || found.stream().anyMatch(m -> m.move() == move)) {
                continue; // a code that is not known, or no move of the position
            }
            String annotation = switch (entry[i + 1] & 0x1f) {
                case 1 -> "!";
                case 2 -> "?";
                case 3 -> "!!";
                case 4 -> "??";
                case 5 -> "!?";
                case 6 -> "?!";
                default -> "";
            };
            // what the book says of the move, it says of the position after it; there the one who moved is the other side
            Board after = position.copy();
            after.make(move);
            byte[] next = find(key(after));
            if (next == null) {
                found.add(new BookMove(move, -1, -1, -1, -1, -1, 0, BookMove.Mark.NONE, annotation));
                continue;
            }
            int t = next.length - TAIL;
            long games = number(next, t, 3), lost = number(next, t + 3, 3), won = number(next, t + 6, 3), drawn = number(next, t + 9, 3);
            long rated = number(next, t + 23, 3), ratings = number(next, t + 26, 4) & 0xffffffffL;
            int advice = next[t + 30] & 0xff;
            boolean doubtful = annotation.startsWith("?");
            BookMove.Mark mark = (advice & 0x40) != 0 ? BookMove.Mark.AVOID
                    : (advice & 0x80) != 0 && !doubtful ? BookMove.Mark.RECOMMENDED : BookMove.Mark.NONE;
            found.add(new BookMove(move, -1, games, white ? won : lost, drawn, white ? lost : won,
                    rated > 0 ? (int) Math.min(4000, ratings / rated) : 0, mark, annotation));
        }
        found.sort(Comparator.comparingLong(BookMove::games).reversed()); // the order of the book among moves with as many games
        return found;
    }

    /** The move of a code as a legal move of the position, or {@link Move#NULL}. */
    private static int move(Board position, Stored s, int code, int[] legal, int count) {
        if (code == SHORT || code == LONG) {
            for (int i = 0; i < count; i++) {
                if (position.isCastling(legal[i]) && Board.isKingSide(legal[i]) == (code == SHORT)) {
                    return legal[i];
                }
            }
            return Move.NULL;
        }
        int c = CODE[code];
        if (c < 0) {
            return Move.NULL;
        }
        int kind = c >> 12, which = c >> 8 & 15, from = -1;
        for (int i = 0; i < 64 && from < 0; i++) {
            int square = (i & 7) * 8 + (i >> 3);
            if (s.at[square] == kind && which-- == 0) {
                from = square;
            }
        }
        if (from < 0) {
            return Move.NULL;
        }
        int to = ((from >> 3) + (c >> 4 & 15) & 7) * 8 + ((from & 7) + (c & 15) & 7);
        int realFrom = s.square(from), realTo = s.square(to);
        for (int i = 0; i < count; i++) {
            int m = legal[i];
            // a pawn that gets to the last rank becomes a queen: the book has no code for anything else
            if (Move.from(m) == realFrom && Move.to(m) == realTo && (Move.promo(m) == 0 || Move.promo(m) == Board.QUEEN)) {
                return m;
            }
        }
        return Move.NULL;
    }

    @Override
    public void close() throws IOException {
        pages.close();
    }
}

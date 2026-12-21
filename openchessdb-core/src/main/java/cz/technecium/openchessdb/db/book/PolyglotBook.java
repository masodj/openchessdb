package cz.technecium.openchessdb.db.book;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.Move;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * An opening book in the format of Polyglot: entries of 16 bytes, high byte first, sorted by
 * their key - the key of the position (64 bits, {@link Board#hash()}), the move (16 bits: the
 * file and rank of the square it goes to, then of the one it comes from, three bits each, and
 * the piece a pawn becomes, 1 knight to 4 queen), its weight (16 bits) and four bytes for
 * learning that are not read. Castling is the king's move onto its own rook.
 */
final class PolyglotBook implements OpeningBook {
    private static final int ENTRY = 16;
    /** No position has more moves; an entry beyond them is not of the position. */
    private static final int MOST = Board.MAX_MOVES;

    private final FileChannel file;
    private final long entries;

    PolyglotBook(Path path) throws IOException {
        file = FileChannel.open(path);
        entries = file.size() / ENTRY;
    }

    private ByteBuffer entry(long index) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(ENTRY);
        long at = index * ENTRY;
        while (b.hasRemaining()) {
            int n = file.read(b, at + b.position());
            if (n < 0) {
                throw new EOFException("the book ends in the middle of an entry");
            }
        }
        return b.flip();
    }

    @Override
    public List<BookMove> moves(Board position) throws IOException {
        long key = position.hash();
        // the first entry whose key is not below the one asked for; the keys are in order as numbers without sign
        long low = 0, high = entries;
        while (low < high) {
            long middle = (low + high) >>> 1;
            if (Long.compareUnsigned(entry(middle).getLong(0), key) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        int[] legal = new int[Board.MAX_MOVES];
        int count = position.legalMoves(legal);
        List<BookMove> found = new ArrayList<>();
        for (long i = low; i < entries && i < low + MOST; i++) {
            ByteBuffer e = entry(i);
            if (e.getLong(0) != key) {
                break;
            }
            int move = move(position, e.getShort(8) & 0xffff, legal, count);
            int weight = e.getShort(10) & 0xffff;
            if (move == Move.NULL) {
                continue;
            }
            // a move the book has twice counts once, with the greater weight
            int heavier = weight;
            found.removeIf(m -> m.move() == move && m.weight() <= heavier);
            if (found.stream().noneMatch(m -> m.move() == move)) {
                found.add(new BookMove(move, weight, -1, -1, -1, -1, 0, BookMove.Mark.NONE, ""));
            }
        }
        found.sort(Comparator.comparingInt(BookMove::weight).reversed());
        return found;
    }

    /** The move of an entry as a legal move of the position, or {@link Move#NULL} if it is none. */
    private static int move(Board position, int word, int[] legal, int count) {
        int to = (word >> 3 & 7) * 8 + (word & 7), from = (word >> 9 & 7) * 8 + (word >> 6 & 7), becomes = word >> 12 & 7;
        int promotion = becomes == 0 ? 0 : becomes + 1;
        int piece = position.pieceAt(from), target = position.pieceAt(to);
        boolean ownRook = (piece & 7) == Board.KING && (target & 7) == Board.ROOK && ((piece ^ target) & Board.BLACK) == 0;
        for (int i = 0; i < count; i++) {
            int m = legal[i];
            if (Move.from(m) != from || Move.promo(m) != promotion) {
                continue;
            }
            if (Move.to(m) == to) {
                return m;
            }
            // castling: the book has the king go onto its rook, the board of chess two squares towards it
            if (ownRook && position.isCastling(m) && Board.isKingSide(m) == (to > from)) {
                return m;
            }
        }
        return Move.NULL;
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}

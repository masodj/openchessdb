package cz.technecium.openchessdb.db.book;

import cz.technecium.openchessdb.db.chess.Board;
import java.io.Closeable;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** An opening book in a file: the moves it has for a position. It is read, never written. */
public interface OpeningBook extends Closeable {
    /**
     * The moves of the book in a position, the most played first; none if the book does not have it.
     *
     * @throws IOException if the file cannot be read or is damaged
     */
    List<BookMove> moves(Board position) throws IOException;

    /** Whether the name of a file is that of a book that can be opened. */
    static boolean isBook(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".bin") || name.endsWith(".ctg");
    }

    /**
     * Opens a book: a Polyglot book ({@code .bin}) or one of ChessBase ({@code .ctg}, with its
     * {@code .ctb} and {@code .cto} beside it).
     *
     * @throws IOException if the file is no book that is known, or cannot be read
     */
    static OpeningBook open(Path file) throws IOException {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".bin")) {
            return new PolyglotBook(file);
        }
        if (name.endsWith(".ctg")) {
            return new CtgBook(file);
        }
        throw new IOException("not an opening book that is known (.bin, .ctg): " + file.getFileName());
    }
}

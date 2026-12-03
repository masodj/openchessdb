package cz.technecium.openchessdb.db.pgn;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.util.Arrays;

/**
 * Cuts a PGN stream into chunks of whole games without tokenizing them, so that the chunks can be
 * parsed in parallel with {@link PgnReader#PgnReader(char[], int, int)}.
 *
 * <p>A chunk ends only before a '[' that starts a line outside comments and variations, after
 * movetext - exactly where {@link PgnReader} starts a new game - so parsing the chunks one by one
 * yields the same games as parsing the stream.
 */
public final class PgnSplitter implements Closeable {
    private static final int MIN_CHUNK = 1 << 16;
    private static final int TAGS = 0, TAG = 1, TAG_STRING = 2, TAG_TAIL = 3, MOVES = 4, BRACE = 5, LINE = 6, VARIATION = 7;

    public record Chunk(char[] text, int length, int firstLine) {}

    private final Reader in;
    private char[] buf = new char[1 << 20];
    private int start, pos, lim;
    private boolean eof;
    private int line = 1, chunkLine = 1;
    private int mode = TAGS, returnMode;
    private int depth;
    private boolean lineStart = true, escape;

    public PgnSplitter(Reader in) {
        this.in = in;
    }

    /** @return the next chunk, or null at end of input */
    public Chunk next() throws IOException {
        while (true) {
            if (pos == lim && !fill()) {
                if (lim == start) {
                    return null;
                }
                return cut();
            }
            char c = buf[pos];
            switch (mode) {
                case TAGS -> {
                    if (c == '[') {
                        mode = TAG;
                    } else if (c == '%' && lineStart) {
                        returnMode = TAGS;
                        mode = LINE;
                    } else if (!Character.isWhitespace(c) && c != 0xFEFF) {
                        mode = MOVES;
                        continue; // look at the character again as movetext
                    }
                }
                case TAG -> {
                    if (c == '"') {
                        mode = TAG_STRING;
                    } else if (c == ']' || c == '\n') {
                        mode = TAGS;
                    }
                }
                case TAG_STRING -> {
                    if (escape) {
                        escape = false;
                    } else if (c == '\\' && pos + 1 < lim && (buf[pos + 1] == '"' || buf[pos + 1] == '\\')) {
                        escape = true;
                    } else if (c == '"') {
                        mode = TAG_TAIL;
                    } else if (c == '\n') {
                        mode = TAGS;
                    }
                }
                case TAG_TAIL -> {
                    if (c == ']' || c == '\n') {
                        mode = TAGS;
                    }
                }
                case MOVES -> {
                    if (c == '[' && lineStart) {
                        mode = TAGS;
                        if (pos - start >= MIN_CHUNK) {
                            return cut();
                        }
                        continue;
                    } else if (c == '{') {
                        returnMode = MOVES;
                        mode = BRACE;
                    } else if (c == ';' || (c == '%' && lineStart)) {
                        returnMode = MOVES;
                        mode = LINE;
                    } else if (c == '(') {
                        depth = 1;
                        mode = VARIATION;
                    }
                }
                case BRACE -> {
                    if (c == '}') {
                        mode = returnMode;
                    }
                }
                case LINE -> {
                    if (c == '\n') {
                        mode = returnMode;
                    }
                }
                default -> {
                    if (c == '{') {
                        returnMode = VARIATION;
                        mode = BRACE;
                    } else if (c == ';') {
                        returnMode = VARIATION;
                        mode = LINE;
                    } else if (c == '(') {
                        depth++;
                    } else if (c == ')' && --depth == 0) {
                        mode = MOVES;
                    }
                }
            }
            pos++;
            if (c == '\n') {
                line++;
                lineStart = true;
            } else if (c == '\r') {
                lineStart = true;
            } else if (c != ' ' && c != '\t') {
                lineStart = false;
            }
        }
    }

    private Chunk cut() {
        Chunk chunk = new Chunk(Arrays.copyOfRange(buf, start, pos), pos - start, chunkLine);
        start = pos;
        chunkLine = line;
        return chunk;
    }

    /** Makes at least one more character available at {@code pos}; false at end of input. */
    private boolean fill() throws IOException {
        if (eof) {
            return false;
        }
        if (start > 0) {
            System.arraycopy(buf, start, buf, 0, lim - start);
            pos -= start;
            lim -= start;
            start = 0;
        }
        if (lim == buf.length) {
            buf = Arrays.copyOf(buf, buf.length * 2);
        }
        int n = in.read(buf, lim, buf.length - lim);
        if (n <= 0) {
            eof = true;
            return false;
        }
        lim += n;
        return true;
    }

    @Override
    public void close() throws IOException {
        in.close();
    }
}

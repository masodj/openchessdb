package cz.technecium.openchessdb.db.pgn;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayDeque;

/**
 * Streaming PGN parser: tags and the move tree with comments, NAGs and variations.
 * Moves are not validated here.
 *
 * <p>A comment directly after a move belongs to that move; a comment at the start of a line or
 * after a variation belongs in front of the next move (or, with no next move, to the end of the
 * line). Whitespace inside comments is collapsed. Suffixes such as "!?" become NAGs.
 */
public final class PgnReader implements Closeable {
    private static final String[] GLYPHS = {"!", "?", "!!", "??", "!?", "?!"};

    private final Reader in;
    private final char[] buf;
    private int pos, lim;
    private int line = 1;
    /** True when only blanks precede the next character on its line. */
    private boolean lineStart = true;

    public PgnReader(Reader in) {
        this.in = in;
        this.buf = new char[1 << 16];
    }

    /** Parses text that is already in memory, e.g. a chunk from {@link PgnSplitter}. */
    public PgnReader(char[] text, int length, int firstLine) {
        this.in = null;
        this.buf = text;
        this.lim = length;
        this.line = firstLine;
    }

    /** Where the parser is inside the move tree. */
    private static final class Frame {
        final PgnLine line;
        /** Last move of the line so far; comments, NAGs and variations attach to it. */
        PgnMove last;
        /** Comment waiting for the next move of the line. */
        String pending;
        /** A variation was closed since the last move: a comment now goes before the next move. */
        boolean afterVariation;

        Frame(PgnLine line) {
            this.line = line;
        }

        void comment(String text) {
            if (text.isEmpty()) {
                return;
            }
            if (last != null && !afterVariation) {
                last.commentAfter = last.commentAfter == null ? text : last.commentAfter + " " + text;
            } else {
                pending = pending == null ? text : pending + " " + text;
            }
        }

        void end() {
            if (pending != null) {
                line.trailingComment = pending;
                pending = null;
            }
        }
    }

    /** @return the next game, or null at end of input */
    public PgnGame next() throws IOException {
        PgnGame g;
        // Text between games that is neither tags nor moves (a stray character, the DOS end-of-file
        // mark) parses as a game with nothing in it; such "games" are skipped. So is text that reads
        // as nothing but null moves: a line of dashes, a stray word like "null".
        while ((g = parseGame()) != null && !hadTags && onlyNullMoves(g.main)) {
            // keep looking
        }
        return g;
    }

    private static boolean onlyNullMoves(PgnLine line) {
        for (PgnMove m : line.moves) {
            if (!m.san.equals(NULL_MOVE)) {
                return false;
            }
        }
        return true;
    }

    /** How a null move leaves this reader, however the text spelt it. */
    private static final String NULL_MOVE = "--";

    /** Whether the game returned last by {@link #parseGame} had tag pairs in the text. */
    private boolean hadTags;

    private PgnGame parseGame() throws IOException {
        int c;
        while ((c = peek()) >= 0 && (Character.isWhitespace(c) || c == 0xFEFF)) {
            read();
        }
        if (c < 0) {
            return null;
        }
        PgnGame g = new PgnGame();
        g.line = line;

        while (true) {
            skipWhitespace();
            c = peek();
            if (c == '[') {
                readTag(g);
            } else if (c == '%' && lineStart) {
                skipLine();
            } else {
                break;
            }
        }

        hadTags = !g.tags.isEmpty();
        String result = null;
        ArrayDeque<Frame> stack = new ArrayDeque<>();
        Frame f = new Frame(g.main);
        StringBuilder tok = new StringBuilder();
        while ((c = peek()) >= 0) {
            if (c == '[') {
                if (lineStart && stack.isEmpty()) {
                    break; // next game's tags; this one had no result token
                }
                read();
                continue;
            }
            if (Character.isWhitespace(c)) {
                read();
                continue;
            }
            if (c == '{') {
                read();
                f.comment(readText('}'));
                continue;
            }
            if (c == ';') {
                read();
                f.comment(readText('\n'));
                continue;
            }
            if (c == '(') {
                if (f.last == null) {
                    skipVariation(); // nothing it could be an alternative to
                    continue;
                }
                read();
                PgnLine variation = new PgnLine();
                f.last.variations.add(variation);
                stack.push(f);
                f = new Frame(variation);
                continue;
            }
            if (c == ')') {
                read();
                if (!stack.isEmpty()) {
                    f.end();
                    f = stack.pop();
                    f.afterVariation = true;
                }
                continue;
            }
            if (c == '}') {
                read();
                continue;
            }
            if (c == '%' && lineStart) {
                skipLine();
                continue;
            }
            tok.setLength(0);
            while ((c = peek()) >= 0 && !Character.isWhitespace(c) && "{}();".indexOf(c) < 0) {
                tok.append((char) c);
                read();
            }
            String t = tok.toString();
            if (stack.isEmpty()) {
                if (t.equals("1-0") || t.equals("0-1") || t.equals("1/2-1/2") || t.equals("*")) {
                    result = t;
                    break;
                }
                if (t.equals("1/2")) {
                    result = "1/2-1/2";
                    break;
                }
            }
            if (t.charAt(0) == '$') {
                int nag = number(t, 1);
                if (nag > 0 && f.last != null) {
                    f.last.nags.add(nag);
                }
                continue;
            }
            int glyph = glyph(t);
            if (glyph > 0) {
                if (f.last != null) {
                    f.last.nags.add(glyph);
                }
                continue;
            }
            String san = moveToken(t);
            if (san != null) {
                int end = san.length();
                while (end > 0 && (san.charAt(end - 1) == '!' || san.charAt(end - 1) == '?')) {
                    end--;
                }
                PgnMove m = new PgnMove(san.substring(0, end));
                glyph = glyph(san.substring(end));
                if (glyph > 0) {
                    m.nags.add(glyph);
                }
                m.commentBefore = f.pending;
                f.pending = null;
                f.afterVariation = false;
                f.line.moves.add(m);
                f.last = m;
            }
        }
        if (result != null) {
            // A comment right after the result still belongs to this game.
            while (true) {
                skipWhitespace();
                c = peek();
                if (c == '{') {
                    read();
                    f.comment(readText('}'));
                } else if (c == ';') {
                    read();
                    f.comment(readText('\n'));
                } else {
                    break;
                }
            }
        }
        f.end();
        while (!stack.isEmpty()) { // variations left open at the end of the game
            f = stack.pop();
            f.end();
        }
        if (result != null && !g.tags.containsKey("Result")) {
            g.tags.put("Result", result);
        }
        return g;
    }

    /** The NAG for "!", "?", "!!", "??", "!?" or "?!", else 0. */
    private static int glyph(String s) {
        for (int i = 0; i < GLYPHS.length; i++) {
            if (GLYPHS[i].equals(s)) {
                return i + 1;
            }
        }
        return 0;
    }

    private static int number(String s, int from) {
        int v = 0;
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9' || v > 100000) {
                return 0;
            }
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /** Strips a leading move number; returns null for tokens that are not moves (numbers, stray punctuation). */
    private static String moveToken(String t) {
        // a null move may carry a symbol like any move: "--?", "0000!?"
        int bare = t.length();
        while (bare > 0 && "!?+#".indexOf(t.charAt(bare - 1)) >= 0) {
            bare--;
        }
        String symbol = t.substring(bare).replace("+", "").replace("#", "");
        String core = t.substring(0, bare);
        if (core.equals("0000") || core.equals("@@@@") || core.equals("<>")) {
            return NULL_MOVE + symbol; // a null move as engines and some programs write it; not a number, not punctuation
        }
        int n = t.length();
        int i = 0;
        while (i < n && t.charAt(i) >= '0' && t.charAt(i) <= '9') {
            i++;
        }
        if (i > 0 && i < n && t.charAt(i) != '.') {
            i = 0; // "0-0", not a move number
        }
        while (i < n && t.charAt(i) == '.') {
            i++;
        }
        if (i >= n) {
            return null;
        }
        String rest = i == 0 ? t : t.substring(i);
        String move = i >= bare ? "" : t.substring(i, bare);
        if (move.equals("--") || move.equals("Z0") || move.equals("0000") || move.equals("@@@@") || move.equals("<>")
                || move.equalsIgnoreCase("null") || move.equalsIgnoreCase("pass")) {
            return NULL_MOVE + symbol; // null move, however it is spelt
        }
        char c = rest.charAt(0);
        if (rest.equals("e.p.") || !(Character.isLetter(c) || c == '0')) {
            return null;
        }
        return rest;
    }

    private void readTag(PgnGame g) throws IOException {
        read(); // '['
        int c;
        while ((c = peek()) == ' ' || c == '\t') {
            read();
        }
        StringBuilder name = new StringBuilder();
        while ((c = peek()) >= 0 && !Character.isWhitespace(c) && c != '"' && c != ']') {
            name.append((char) c);
            read();
        }
        while ((c = peek()) == ' ' || c == '\t') {
            read();
        }
        StringBuilder value = new StringBuilder();
        if (c == '"') {
            read();
            while ((c = read()) >= 0 && c != '\n' && c != '"') {
                if (c == '\\') {
                    int d = peek();
                    if (d == '"' || d == '\\') {
                        value.append((char) d);
                        read();
                        continue;
                    }
                }
                value.append((char) c);
            }
        }
        if (c != '\n') {
            while ((c = peek()) >= 0 && c != ']' && c != '\n') {
                read();
            }
            if (c == ']') {
                read();
            }
        }
        if (!name.isEmpty()) {
            g.tags.put(name.toString(), value.toString());
        }
    }

    /**
     * Reads up to and including the end character; returns the text with whitespace collapsed.
     * Control characters count as whitespace, so a "comment" made only of them is no comment.
     */
    private String readText(char end) throws IOException {
        StringBuilder sb = new StringBuilder();
        boolean space = false;
        int c;
        while ((c = read()) >= 0 && c != end) {
            if (Character.isWhitespace(c) || c < ' ') {
                space = true;
            } else {
                if (space && !sb.isEmpty()) {
                    sb.append(' ');
                }
                space = false;
                sb.append((char) c);
            }
        }
        return sb.toString();
    }

    private void skipVariation() throws IOException {
        read(); // '('
        int depth = 1;
        int c;
        while (depth > 0 && (c = peek()) >= 0) {
            if (c == '{') {
                skipUntil('}');
            } else if (c == ';') {
                skipLine();
            } else {
                read();
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                }
            }
        }
    }

    private void skipUntil(char end) throws IOException {
        int c;
        do {
            c = read();
        } while (c >= 0 && c != end);
    }

    private void skipLine() throws IOException {
        skipUntil('\n');
    }

    private void skipWhitespace() throws IOException {
        int c;
        while ((c = peek()) >= 0 && Character.isWhitespace(c)) {
            read();
        }
    }

    private int peek() throws IOException {
        if (pos == lim) {
            if (in == null) {
                return -1;
            }
            lim = in.read(buf);
            pos = 0;
            if (lim <= 0) {
                lim = 0;
                return -1;
            }
        }
        return buf[pos];
    }

    private int read() throws IOException {
        int c = peek();
        if (c < 0) {
            return -1;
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
        return c;
    }

    @Override
    public void close() throws IOException {
        if (in != null) {
            in.close();
        }
    }
}

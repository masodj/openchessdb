package cz.technecium.openchessdb.db.pgn;

import cz.technecium.openchessdb.db.chess.Board;
import java.io.IOException;
import java.util.Map;

/** Writes a {@link PgnGame} as PGN export format, with comments, NAGs and variations. */
public final class PgnWriter {
    private static final String[] GLYPHS = {"!", "?", "!!", "??", "!?", "?!"};
    private static final int WIDTH = 80;

    private PgnWriter() {}

    public static void write(PgnGame g, Appendable out) throws IOException {
        for (Map.Entry<String, String> e : g.tags.entrySet()) {
            out.append('[').append(e.getKey()).append(" \"")
                    .append(e.getValue().replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\"]\n");
        }
        out.append('\n');

        int number = 1;
        boolean white = true;
        String fen = g.tags.get("FEN");
        if (fen != null) {
            Board start = Board.fromFen(fen);
            number = start.fullmove();
            white = start.whiteToMove();
        }
        Wrapper w = new Wrapper(out);
        line(w, g.main, number, white);
        w.token(g.tags.getOrDefault("Result", "*"));
        w.finish();
    }

    private static void line(Wrapper w, PgnLine line, int number, boolean white) throws IOException {
        boolean needNumber = true; // a black move needs "12..." at the start of a line and after any interruption
        for (PgnMove m : line.moves) {
            if (comment(w, m.commentBefore)) {
                needNumber = true;
            }
            if (white) {
                w.token(number + ".");
            } else if (needNumber) {
                w.token(number + "...");
            }
            needNumber = false;
            // Only the first NAG may become a suffix: reading it back puts a suffix first, and the
            // order of the NAGs must survive an export and import.
            boolean suffix = !m.nags.isEmpty() && m.nags.get(0) >= 1 && m.nags.get(0) <= GLYPHS.length;
            w.token(suffix ? m.san + GLYPHS[m.nags.get(0) - 1] : m.san);
            for (int i = suffix ? 1 : 0; i < m.nags.size(); i++) {
                w.token("$" + m.nags.get(i));
            }
            if (comment(w, m.commentAfter)) {
                needNumber = true;
            }
            for (PgnLine variation : m.variations) {
                if (variation.moves.isEmpty()) {
                    continue;
                }
                w.open();
                line(w, variation, number, white);
                w.close();
                needNumber = true;
            }
            if (!white) {
                number++;
            }
            white = !white;
        }
        comment(w, line.trailingComment);
    }

    private static boolean comment(Wrapper w, String text) throws IOException {
        if (text == null || text.isBlank()) {
            return false;
        }
        String[] words = text.trim().replace('}', ')').split("\\s+");
        for (int i = 0; i < words.length; i++) {
            w.token((i == 0 ? "{" : "") + words[i] + (i == words.length - 1 ? "}" : ""));
        }
        return true;
    }

    /** Joins tokens with spaces, breaking lines at 80 columns. */
    private static final class Wrapper {
        private final Appendable out;
        private final StringBuilder line = new StringBuilder();
        private String prefix = "";

        Wrapper(Appendable out) {
            this.out = out;
        }

        void token(String t) throws IOException {
            t = prefix + t;
            prefix = "";
            if (!line.isEmpty() && line.length() + 1 + t.length() > WIDTH) {
                out.append(line).append('\n');
                line.setLength(0);
            }
            if (!line.isEmpty()) {
                line.append(' ');
            }
            line.append(t);
        }

        /** The next token starts with an opening parenthesis. */
        void open() {
            prefix += "(";
        }

        /** Closes a parenthesis right after the last token. */
        void close() {
            line.append(')');
        }

        void finish() throws IOException {
            out.append(line).append("\n\n");
        }
    }
}

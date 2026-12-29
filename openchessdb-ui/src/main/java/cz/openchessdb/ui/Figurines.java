package cz.openchessdb.ui;

import cz.openchessdb.Texts;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.InputStream;
import org.slf4j.LoggerFactory;

/**
 * The font the figurines of {@link Texts#san} are drawn with: DejaVu Sans, which comes with the
 * application, so that they look the same on every system. Without it each system would take them
 * from whichever of its fonts has them, in another size and shape - or show boxes.
 *
 * <p>The user can name a font file of their own in its place - a chess font that has the pieces
 * where Unicode has them - and have the pieces on the board drawn with it as well.
 */
final class Figurines {
    /** The fonts draw the chess pieces smaller than their capital letters; beside letters of another font they are set larger. */
    static final float SCALE = 1.3f;

    private static Font font;
    private static boolean loaded;
    private static Font madeFor, made;

    private Figurines() {}

    static boolean is(char c) {
        return c >= '♔' && c <= '♘';
    }

    /** The font in size 1, or null if it could not be read: the figurines then come from the fonts of the system. */
    private static synchronized Font font() {
        if (!loaded) {
            loaded = true;
            userFont = null;
            onBoard = false;
            try {
                java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
                String file = prefs.get(FILE_PREFERENCE, "");
                if (!file.isEmpty()) {
                    userFont = read(java.nio.file.Path.of(file));
                    userFile = java.nio.file.Path.of(file);
                    onBoard = prefs.getBoolean(BOARD_PREFERENCE, false) && hasAll(userFont, PIECES) && drawn(userFont, PIECES);
                }
            } catch (Exception e) { // the file is gone, or no font any more: the font of the application then
                userFont = null;
                userFile = null;
                LoggerFactory.getLogger(Figurines.class).info("The chess font of the user is not used: {}", e.toString());
            }
            if (userFont != null) {
                font = userFont;
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font);
                return font;
            }
            try (InputStream in = Figurines.class.getResourceAsStream("DejaVuSans.ttf")) {
                font = Font.createFont(Font.TRUETYPE_FONT, in);
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font); // for the texts that name fonts by family
            } catch (Exception e) {
                LoggerFactory.getLogger(Figurines.class).warn("The font of the figurines could not be read", e);
            }
        }
        return font;
    }

    // --- a chess font of the user ---

    private static final String FILE_PREFERENCE = "chessFont", BOARD_PREFERENCE = "chessFont.board";
    /** The figurines of the notation, and all twelve pieces as the board needs them. */
    private static final String NOTATION = "\u2654\u2655\u2656\u2657\u2658", PIECES = "\u2654\u2655\u2656\u2657\u2658\u2659\u265a\u265b\u265c\u265d\u265e\u265f";
    private static Font userFont;
    private static java.nio.file.Path userFile;
    private static boolean onBoard;

    private static boolean hasAll(Font f, String glyphs) {
        return f != null && f.canDisplayUpTo(glyphs) < 0;
    }

    /** Reads a font file; fails if it is none, or has not the pieces where Unicode has them. */
    private static Font read(java.nio.file.Path file) throws java.io.IOException {
        Font f;
        try {
            // from its bytes, not from the file: a font made from a file keeps the file open, and on Windows
            // the user could then neither delete nor move it while the application runs
            f = Font.createFont(Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(java.nio.file.Files.readAllBytes(file)));
        } catch (java.awt.FontFormatException e) {
            throw new java.io.IOException(cz.openchessdb.Texts.t("chessFont.noFont", file.getFileName()), e);
        }
        if (!hasAll(f, NOTATION)) {
            // older chess fonts have their pieces on letters: said so, since such a font looks like a good one to its user.
            // They are small; a font of many signs with letters is one for text that happens to have no pieces.
            throw new java.io.IOException(f.canDisplayUpTo("KQRBNPkqrbnp") < 0 && f.getNumGlyphs() < 500 ? cz.openchessdb.Texts.t("chessFont.onLetters", file.getFileName())
                    : cz.openchessdb.Texts.t("chessFont.noPieces", file.getFileName()));
        }
        if (!drawn(f, NOTATION)) {
            throw new java.io.IOException(cz.openchessdb.Texts.t("chessFont.empty", file.getFileName()));
        }
        return f;
    }

    /**
     * Whether a font really draws the glyphs: each of them has an outline of some size, and they are
     * not all one and the same drawing - as the box is that some fonts have for what they do not know.
     */
    static boolean drawn(Font f, String glyphs) {
        java.awt.font.FontRenderContext context = new java.awt.font.FontRenderContext(null, true, true);
        Font sized = f.deriveFont(100f);
        java.util.Set<String> drawings = new java.util.HashSet<>();
        for (int i = 0; i < glyphs.length(); i++) {
            java.awt.geom.Rectangle2D box = sized.createGlyphVector(context, String.valueOf(glyphs.charAt(i))).getOutline().getBounds2D();
            if (box.getWidth() < 10 || box.getHeight() < 10) {
                return false; // nothing, or a speck: no piece
            }
            java.awt.geom.PathIterator path = sized.createGlyphVector(context, String.valueOf(glyphs.charAt(i))).getOutline().getPathIterator(null);
            StringBuilder drawing = new StringBuilder();
            double[] at = new double[6];
            for (; !path.isDone(); path.next()) {
                int kind = path.currentSegment(at);
                drawing.append(kind).append(':').append(Math.round(at[0])).append(',').append(Math.round(at[1])).append(';');
            }
            drawings.add(drawing.toString());
        }
        return drawings.size() > 1 || glyphs.length() == 1;
    }

    private static final String LIST_PREFERENCE = "chessFonts";

    /** The font files the user keeps to choose from, in the order they were added. */
    static java.util.List<java.nio.file.Path> userFonts() {
        java.util.List<java.nio.file.Path> files = new java.util.ArrayList<>();
        try {
            for (String line : java.util.prefs.Preferences.userRoot().node("cz/openchessdb").get(LIST_PREFERENCE, "").split("\n")) {
                if (!line.isBlank()) {
                    files.add(java.nio.file.Path.of(line));
                }
            }
        } catch (RuntimeException e) {
            // none then
        }
        java.nio.file.Path used = userFile(); // the one in use is always among them, also one chosen before there was a list
        if (used != null && !files.contains(used)) {
            files.add(used);
        }
        return files;
    }

    private static void saveUserFonts(java.util.List<java.nio.file.Path> files) {
        try {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").put(LIST_PREFERENCE,
                    String.join("\n", files.stream().map(java.nio.file.Path::toString).toList()));
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(Figurines.class).info("The list of chess fonts is not remembered: {}", e.toString());
        }
    }

    /**
     * Adds a font file to those the user chooses from; one that is there already stays where it is.
     *
     * @throws java.io.IOException if the file is no font or has no chess pieces
     */
    static void addUserFont(java.nio.file.Path file) throws java.io.IOException {
        read(file);
        java.nio.file.Path absolute = file.toAbsolutePath();
        java.util.List<java.nio.file.Path> files = userFonts();
        if (!files.contains(absolute)) {
            files.add(absolute);
            saveUserFonts(files);
        }
    }

    /** Takes a font file out of those the user chooses from; if it is the one in use, the font of the application is used again. */
    static void removeUserFont(java.nio.file.Path file) throws java.io.IOException {
        java.nio.file.Path absolute = file.toAbsolutePath();
        if (absolute.equals(userFile())) {
            setUserFont(null, false);
        }
        java.util.List<java.nio.file.Path> files = userFonts();
        files.remove(absolute);
        saveUserFonts(files);
    }

    /** The font file the user chose, or null while the font of the application is used. */
    static synchronized java.nio.file.Path userFile() {
        font();
        return userFont == null ? null : userFile;
    }

    /** Whether the user asked for the pieces of the board to be drawn with their font. */
    static synchronized boolean userFontOnBoard() {
        font();
        return onBoard;
    }

    /** Whether a font file has all twelve pieces, as the board needs them, and not only those of the notation. */
    static boolean hasBoardPieces(java.nio.file.Path file) throws java.io.IOException {
        Font f = read(file);
        return hasAll(f, PIECES) && drawn(f, PIECES);
    }

    /** The font the pieces of the board are drawn with, in size 1; null for the drawings of the application. */
    static synchronized Font boardFont() {
        font();
        return onBoard ? userFont : null;
    }

    /**
     * Takes a font file of the user for the figurines, and on request for the pieces of the board;
     * null goes back to the font of the application. Remembered for the next start.
     *
     * @throws java.io.IOException if the file is no font or has no chess pieces; nothing changes then
     */
    static synchronized void setUserFont(java.nio.file.Path file, boolean board) throws java.io.IOException {
        if (file != null) {
            read(file); // fails before anything is changed
            file = file.toAbsolutePath();
        }
        java.nio.file.Path chosen = file;
        try {
            java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
            if (file == null) {
                prefs.remove(FILE_PREFERENCE);
                prefs.remove(BOARD_PREFERENCE);
            } else {
                prefs.put(FILE_PREFERENCE, file.toAbsolutePath().toString());
                prefs.putBoolean(BOARD_PREFERENCE, board);
            }
        } catch (RuntimeException e) {
            LoggerFactory.getLogger(Figurines.class).info("The chess font is not remembered: {}", e.toString());
        }
        loaded = false; // read anew, from what was just remembered
        font = null;
        madeFor = null;
        made = null;
        font();
        if (chosen != null) {
            java.util.List<java.nio.file.Path> files = userFonts(); // what is used is one of those kept
            saveUserFonts(files);
        }
    }

    /**
     * Whether the figurines come from a chess font of the user, and so have to be set apart from
     * the letters around them, which stay in the usual font: see {@link #cell} and {@link #mark}.
     */
    static synchronized boolean mixed() {
        return Texts.figurines() && font() != null && userFont != null;
    }

    /**
     * A text of moves for a label or a cell of a table: as it is, or, with a chess font of the
     * user, as HTML that takes the figurines from that font and the rest from the font of the label.
     */
    static String cell(String text) {
        if (text == null || !mixed() || text.chars().noneMatch(c -> is((char) c))) {
            return text;
        }
        StringBuilder html = new StringBuilder("<html><nobr>");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (is(c)) {
                html.append("<font face=\"").append(family()).append("\">").append(c).append("</font>");
            } else {
                html.append(c == '<' ? "&lt;" : c == '>' ? "&gt;" : c == '&' ? "&amp;" : String.valueOf(c));
            }
        }
        return html.append("</nobr></html>").toString();
    }

    /** Sets the figurines of a styled text in the chess font of the user, if there is one; the rest stays as it is. */
    static void mark(javax.swing.text.StyledDocument text) {
        if (!mixed()) {
            return;
        }
        javax.swing.text.SimpleAttributeSet pieces = new javax.swing.text.SimpleAttributeSet();
        javax.swing.text.StyleConstants.setFontFamily(pieces, family());
        try {
            String all = text.getText(0, text.getLength());
            for (int i = 0; i < all.length(); i++) {
                if (is(all.charAt(i))) {
                    text.setCharacterAttributes(i, 1, pieces, false);
                }
            }
        } catch (javax.swing.text.BadLocationException e) {
            // no text, no figurines
        }
    }

    /** The family to name for a figurine in a styled text; null if the font is not there. */
    static String family() {
        Font f = font();
        return f == null ? null : f.getFamily();
    }

    /** The font for one figurine among letters of the given font: larger, and never bold - a bold figurine is a blot. */
    static Font beside(Font letters) {
        Font f = font();
        return f == null ? letters.deriveFont(Font.PLAIN) : f.deriveFont(letters.getSize2D() * SCALE);
    }

    /**
     * The font for a text made of moves, like a line of an engine or a cell of a table: the font of
     * the figurines in the size and style of the usual one while figurines are on, else the usual one.
     */
    static Font forMoves(Font usual) {
        Font f = Texts.figurines() ? font() : null;
        if (f == null || mixed()) {
            return usual; // a chess font of the user is for the figurines alone: its letters may be small, or not there at all
        }
        synchronized (Figurines.class) { // asked for at every painting of a cell: the font made last is mostly the one wanted
            if (!usual.equals(madeFor)) {
                madeFor = usual;
                made = f.deriveFont(usual.getStyle(), usual.getSize2D());
            }
            return made;
        }
    }
}

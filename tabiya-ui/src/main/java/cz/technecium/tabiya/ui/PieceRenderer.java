package cz.technecium.tabiya.ui;

import cz.technecium.tabiya.db.chess.Board;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

/**
 * Draws chess pieces from the outlines of the Unicode chess symbols of a font found on the system,
 * so that no piece images have to be shipped. Without such a font it falls back to letters.
 */
final class PieceRenderer {
    private static final String SYMBOLS = "♟♞♝♜♛♚"; // pawn .. king, filled
    private static final String[] PREFERRED = {"DejaVu Sans", "Apple Symbols", "Segoe UI Symbol",
            "Arial Unicode MS", "Noto Sans Symbols2", "Noto Sans Symbols", "FreeSerif", "Symbola"};
    private static final Color WHITE_FILL = new Color(0xFDFDFD), WHITE_EDGE = new Color(0x202020);
    private static final Color BLACK_FILL = new Color(0x242424), BLACK_EDGE = new Color(0xE8E8E8);

    /** Outline per piece type (index = type), fitted into the unit square; null without a usable font. */
    private final Shape[] shapes;

    PieceRenderer() {
        Shape[] s = null;
        try {
            Font font = findFont();
            if (font != null) {
                s = outlines(font);
            }
        } catch (RuntimeException | Error e) {
            // no font system at all: letters below
        }
        shapes = s;
    }

    private static Font findFont() {
        for (String name : PREFERRED) {
            Font f = new Font(name, Font.PLAIN, 100);
            if (f.getFamily().equalsIgnoreCase(name) && f.canDisplayUpTo(SYMBOLS) < 0) {
                return f;
            }
        }
        Font logical = new Font(Font.SANS_SERIF, Font.PLAIN, 100);
        if (logical.canDisplayUpTo(SYMBOLS) < 0) {
            return logical;
        }
        for (Font f : GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts()) {
            if (f.canDisplayUpTo(SYMBOLS) < 0) {
                return f.deriveFont(100f);
            }
        }
        return null;
    }

    private static Shape[] outlines(Font font) {
        FontRenderContext frc = new FontRenderContext(null, true, true);
        Shape[] raw = new Shape[7];
        double biggest = 0;
        for (int type = Board.PAWN; type <= Board.KING; type++) {
            raw[type] = font.createGlyphVector(frc, String.valueOf(SYMBOLS.charAt(type - 1))).getOutline();
            Rectangle2D b = raw[type].getBounds2D();
            biggest = Math.max(biggest, Math.max(b.getWidth(), b.getHeight()));
        }
        // One scale for all pieces keeps their relative sizes; each is centred and stands on a common base line.
        double scale = 0.84 / biggest;
        Shape[] fitted = new Shape[7];
        for (int type = Board.PAWN; type <= Board.KING; type++) {
            Rectangle2D b = raw[type].getBounds2D();
            AffineTransform t = new AffineTransform();
            t.translate(0.5 - b.getCenterX() * scale, 0.92 - b.getMaxY() * scale);
            t.scale(scale, scale);
            fitted[type] = t.createTransformedShape(raw[type]);
        }
        return fitted;
    }

    /** Paints a piece into the square with the given top-left corner and size. */
    void paint(Graphics2D g, int piece, double x, double y, double size) {
        int type = piece & 7;
        boolean black = (piece & Board.BLACK) != 0;
        if (shapes != null) {
            AffineTransform t = AffineTransform.getTranslateInstance(x, y);
            t.scale(size, size);
            Shape s = t.createTransformedShape(shapes[type]);
            g.setColor(black ? BLACK_FILL : WHITE_FILL);
            g.fill(s);
            g.setStroke(new BasicStroke((float) Math.max(1, size / (black ? 70 : 38)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(black ? BLACK_EDGE : WHITE_EDGE);
            g.draw(s);
            return;
        }
        try {
            String letter = String.valueOf("PNBRQK".charAt(type - 1));
            double d = size * 0.7;
            g.setColor(black ? BLACK_FILL : WHITE_FILL);
            g.fillOval((int) (x + (size - d) / 2), (int) (y + (size - d) / 2), (int) d, (int) d);
            g.setColor(black ? BLACK_EDGE : WHITE_EDGE);
            g.drawOval((int) (x + (size - d) / 2), (int) (y + (size - d) / 2), (int) d, (int) d);
            g.setFont(g.getFont().deriveFont(Font.BOLD, (float) (size * 0.4)));
            int w = g.getFontMetrics().stringWidth(letter);
            g.drawString(letter, (float) (x + (size - w) / 2), (float) (y + size * 0.64));
        } catch (RuntimeException | Error e) {
            // nothing can draw text here
        }
    }
}

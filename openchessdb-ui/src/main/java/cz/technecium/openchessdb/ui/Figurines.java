package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.Texts;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.io.InputStream;
import org.slf4j.LoggerFactory;

/**
 * The font the figurines of {@link Texts#san} are drawn with: DejaVu Sans, which comes with the
 * application, so that they look the same on every system. Without it each system would take them
 * from whichever of its fonts has them, in another size and shape - or show boxes.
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
            try (InputStream in = Figurines.class.getResourceAsStream("DejaVuSans.ttf")) {
                font = Font.createFont(Font.TRUETYPE_FONT, in);
                GraphicsEnvironment.getLocalGraphicsEnvironment().registerFont(font); // for the texts that name fonts by family
            } catch (Exception e) {
                LoggerFactory.getLogger(Figurines.class).warn("The font of the figurines could not be read", e);
            }
        }
        return font;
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
        if (f == null) {
            return usual;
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

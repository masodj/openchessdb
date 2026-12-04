package cz.technecium.openchessdb;

import java.awt.Font;
import java.util.prefs.Preferences;
import javax.swing.UIManager;

/**
 * The size of the letters in the application: the one the look and feel takes from the system,
 * or one of a few smaller and larger ones. The look and feel sizes rows, buttons and spacing by
 * its font, so they follow.
 */
public enum FontSize {
    SMALL(0.88), NORMAL(1), LARGE(1.15), LARGER(1.3), LARGEST(1.5);

    private static final String PREFERENCE = "fontSize";
    private static volatile FontSize current = NORMAL;
    private final double factor;

    FontSize(double factor) {
        this.factor = factor;
    }

    public static FontSize current() {
        return current;
    }

    /**
     * Makes the size the one of components created from now on. Those that exist keep fonts they
     * derived for themselves, so the window is to be built again; see {@link Theme#apply}, which
     * brings the look and feel in line.
     */
    public static void apply(FontSize size) {
        current = size;
        install();
    }

    /** Puts the font of the current size where the look and feel looks for it; after every change of look and feel. */
    static void install() {
        Font own = UIManager.getLookAndFeelDefaults().getFont("defaultFont"); // the look and feel's, whatever was put over it
        if (own == null) {
            return; // not a look and feel that has one font for all
        }
        UIManager.put("defaultFont", current == NORMAL ? null : own.deriveFont((float) Math.round(own.getSize2D() * current.factor)));
    }

    /** Remembers the size for the next start. */
    public static void save(FontSize size) {
        try {
            preferences().put(PREFERENCE, size.name());
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    /** The size chosen earlier, or the normal one. */
    public static FontSize load() {
        try {
            return valueOf(preferences().get(PREFERENCE, NORMAL.name()));
        } catch (RuntimeException e) {
            return NORMAL; // no preferences, or a value from another version
        }
    }

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }
}

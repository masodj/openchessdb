package cz.technecium.openchessdb;

import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;
import java.util.prefs.Preferences;
import javax.swing.UIManager;

/**
 * All texts the application shows, in the language the user chose. The texts live in
 * {@code messages.properties} (English) and {@code messages_<language>.properties} next to this
 * class; to add a language, add such a file and list the language in {@link #LANGUAGES}.
 *
 * <p>A text with parameters is a {@link MessageFormat} pattern: {@code {0}}, {@code {1,number,integer}};
 * such a text must write an apostrophe twice.
 */
public final class Texts {
    /** The languages on offer, English first. */
    public static final List<Locale> LANGUAGES = List.of(Locale.ENGLISH, Locale.forLanguageTag("cs"));

    private static final String BUNDLE = "cz.technecium.openchessdb.messages";
    private static final String PREFERENCE = "language";
    /** Without this an English request on a Czech system would silently fall back to the Czech file. */
    private static final ResourceBundle.Control NO_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private static volatile Locale language;
    private static volatile ResourceBundle bundle;

    static {
        setLanguage(initialLanguage());
    }

    private Texts() {}

    /** The saved choice; without one the system language if it is on offer, else English. */
    private static Locale initialLanguage() {
        String saved = null;
        try {
            saved = preferences().get(PREFERENCE, null);
        } catch (RuntimeException e) {
            // no preferences: decide by the system language
        }
        String wanted = saved != null ? saved : Locale.getDefault().getLanguage();
        for (Locale l : LANGUAGES) {
            if (l.getLanguage().equals(wanted)) {
                return l;
            }
        }
        return Locale.ENGLISH;
    }

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }

    public static Locale language() {
        return language;
    }

    /** The language's own name, e.g. "English", "Čeština". */
    public static String nameOf(Locale l) {
        String name = l.getDisplayLanguage(l);
        return name.isEmpty() ? l.toLanguageTag() : name.substring(0, 1).toUpperCase(l) + name.substring(1);
    }

    /**
     * Switches the language for texts requested from now on, and for the standard buttons of Swing
     * dialogs. Components that already exist keep their texts; the application rebuilds its window.
     */
    public static void setLanguage(Locale l) {
        language = l;
        bundle = ResourceBundle.getBundle(BUNDLE, l, NO_FALLBACK);
        String[][] swing = {
                {"OptionPane.okButtonText", "swing.ok"}, {"OptionPane.cancelButtonText", "swing.cancel"},
                {"OptionPane.yesButtonText", "swing.yes"}, {"OptionPane.noButtonText", "swing.no"},
                {"FileChooser.openButtonText", "swing.open"}, {"FileChooser.saveButtonText", "swing.save"},
                {"FileChooser.cancelButtonText", "swing.cancel"}, {"FileChooser.lookInLabelText", "swing.lookIn"},
                {"FileChooser.saveInLabelText", "swing.saveIn"}, {"FileChooser.fileNameLabelText", "swing.fileName"},
                {"FileChooser.folderNameLabelText", "swing.folderName"},
                {"FileChooser.filesOfTypeLabelText", "swing.filesOfType"},
                {"FileChooser.acceptAllFileFilterText", "swing.allFiles"}};
        for (String[] pair : swing) {
            UIManager.put(pair[0], t(pair[1]));
        }
    }

    /** Like {@link #setLanguage} and remembered for the next start. */
    public static void saveLanguage(Locale l) {
        setLanguage(l);
        try {
            preferences().put(PREFERENCE, l.getLanguage());
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    /**
     * The text for a key, with the arguments filled in. A key that is missing from a translation is
     * taken from the English texts; one missing there too is shown as "!key!" rather than failing.
     */
    public static String t(String key, Object... args) {
        return text(key, args);
    }

    /** The letters of king, queen, rook, bishop and knight in PGN - and in English. */
    private static final String PGN_PIECES = "KQRBN";

    /** The figurines of king, queen, rook, bishop and knight; the white ones, for both sides, as chess books print them. */
    private static final String FIGURINES = "\u2654\u2655\u2656\u2657\u2658";
    private static final String FIGURINES_PREFERENCE = "figurines";
    private static volatile boolean figurines;

    /** True if moves are shown with figurines in place of the letters of the pieces. */
    public static boolean figurines() {
        return figurines;
    }

    /** For moves shown from now on; what is on the screen already is to be shown again. */
    public static void setFigurines(boolean on) {
        figurines = on;
    }

    /** Like {@link #setFigurines} and remembered for the next start. */
    public static void saveFigurines(boolean on) {
        setFigurines(on);
        try {
            preferences().putBoolean(FIGURINES_PREFERENCE, on);
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    /** The choice made earlier; letters without one. */
    public static boolean loadFigurines() {
        try {
            return preferences().getBoolean(FIGURINES_PREFERENCE, false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * A move as the application shows it: with figurines for the pieces if the user chose them, as in
     * "\u2658f3", else with the letters of the application's language, see {@link #sanInLetters}.
     * Only for showing moves - games are stored and exchanged in the English notation of PGN.
     */
    public static String san(String san) {
        return figurines ? withPieces(san, FIGURINES) : sanInLetters(san);
    }

    /**
     * A move with the letters of the application's language for the pieces, e.g. Czech "Jf3" and
     * "Dxd8+" for "Nf3" and "Qxd8+": for a text that is kept, like a comment, and may be read where
     * figurines cannot be shown.
     */
    public static String sanInLetters(String san) {
        return withPieces(san, t("notation.pieces"));
    }

    private static String withPieces(String san, String pieces) {
        if (pieces.equals(PGN_PIECES) || pieces.length() != PGN_PIECES.length()) {
            return san;
        }
        StringBuilder sb = new StringBuilder(san);
        for (int i = 0; i < sb.length(); i++) {
            int piece = PGN_PIECES.indexOf(sb.charAt(i)); // files are lower case, castling is "O-O": neither is touched
            if (piece >= 0) {
                sb.setCharAt(i, pieces.charAt(piece));
            }
        }
        return sb.toString();
    }

    private static String text(String key, Object... args) {
        String pattern;
        try {
            pattern = bundle.getString(key);
        } catch (MissingResourceException e) {
            return "!" + key + "!";
        }
        return args.length == 0 ? pattern : new MessageFormat(pattern, language).format(args);
    }
}

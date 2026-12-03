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

    /**
     * A move as it is written in the language of the application: with that language's letters
     * for the pieces, e.g. Czech "Jf3" and "Dxd8+" for "Nf3" and "Qxd8+". Only for showing moves -
     * games are stored and exchanged in the English notation of PGN.
     */
    public static String san(String san) {
        String pieces = t("notation.pieces");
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

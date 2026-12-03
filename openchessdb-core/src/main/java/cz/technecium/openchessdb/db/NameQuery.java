package cz.technecium.openchessdb.db;

import java.text.Normalizer;
import java.util.Locale;

/**
 * What a user types to find a name. The text is split into words at commas and spaces, and a name
 * matches if it contains every word - in any order, ignoring case and diacritics. So
 * {@code "Novak,Jan"}, {@code "novák jan"} and {@code "Jan Novak"} all find {@code "Novák, Jan"}.
 */
final class NameQuery {
    private final String[] words;

    NameQuery(String text) {
        String folded = fold(text == null ? "" : text).trim();
        words = folded.isEmpty() ? new String[0] : folded.split("[,\\s]+");
    }

    boolean matches(String name) {
        String folded = fold(name);
        for (String word : words) {
            if (!word.isEmpty() && !folded.contains(word)) {
                return false;
            }
        }
        return true;
    }

    /** Lower case, without accents. */
    private static String fold(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) {
            ascii = s.charAt(i) < 128;
        }
        if (!ascii) { // most names need no normalizing, and it is slow
            s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        }
        return s.toLowerCase(Locale.ROOT);
    }
}

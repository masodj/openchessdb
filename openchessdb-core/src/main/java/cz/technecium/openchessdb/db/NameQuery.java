package cz.technecium.openchessdb.db;

import java.text.Normalizer;
import java.util.Locale;

/**
 * What a user types to find a name. The text is split into words at commas and spaces; case and
 * diacritics are ignored. A single word is looked for anywhere in the name: {@code "ová"} finds
 * {@code "Novák, Jan"}. Of several words, each has to begin a word of the name of its own, in any
 * order: {@code "Novak,Jan"}, {@code "novák j"} and {@code "Jan Novak"} find {@code "Novák, Jan"}, and
 * {@code "novak,j"} does not find {@code "Novák, Petr"} for the j of another name inside it. A capital
 * letter inside a name begins a word too ({@code "shane luke"} finds {@code "McShane, Luke"}), and a
 * number is found anywhere ({@code "open 19"} finds {@code "Prague Open 2019"}).
 */
final class NameQuery {
    private final String[] words;

    NameQuery(String text) {
        String folded = fold(text == null ? "" : text).replaceAll("^[,\\s]+", "");
        words = folded.isEmpty() ? new String[0] : folded.split("[,\\s]+");
    }

    boolean matches(String name) {
        String plain = plain(name), folded = plain.toLowerCase(Locale.ROOT);
        if (words.length < 2) {
            return words.length == 0 || folded.contains(words[0]);
        }
        // where a word begins is seen in the name as it is written: in the lower case McShane is one word
        return begins(folded, folded.length() == plain.length() ? plain : folded, 0, new boolean[folded.length()]);
    }

    /**
     * Whether a word of the name begins at the place: at its start, after what is neither a letter
     * nor a digit, at a capital letter after a small one (McShane) and where letters and digits meet.
     */
    private static boolean wordBegins(String written, int at) {
        if (at == 0) {
            return true;
        }
        char before = written.charAt(at - 1), here = written.charAt(at);
        return !Character.isLetterOrDigit(before) || Character.isLowerCase(before) && Character.isUpperCase(here)
                || Character.isDigit(before) != Character.isDigit(here);
    }

    /** Whether the words from the given one on each begin a word of the name that no other of them has taken. */
    private boolean begins(String name, String written, int word, boolean[] taken) {
        if (word == words.length) {
            return true;
        }
        // a number is looked for anywhere: 19 finds the Open of 2019
        boolean anywhere = Character.isDigit(words[word].charAt(0));
        for (int at = name.indexOf(words[word]); at >= 0; at = name.indexOf(words[word], at + 1)) {
            if (!taken[at] && (anywhere || wordBegins(written, at))) {
                taken[at] = true;
                if (begins(name, written, word + 1, taken)) {
                    return true;
                }
                taken[at] = false;
            }
        }
        return false;
    }

    /** Lower case, without accents. */
    private static String fold(String s) {
        return plain(s).toLowerCase(Locale.ROOT);
    }

    /** Without accents. */
    private static String plain(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) {
            ascii = s.charAt(i) < 128;
        }
        if (!ascii) { // most names need no normalizing, and it is slow
            s = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        }
        return s;
    }
}

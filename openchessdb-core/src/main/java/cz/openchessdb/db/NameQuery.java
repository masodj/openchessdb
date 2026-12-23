package cz.openchessdb.db;

import java.text.Normalizer;
import java.util.Locale;

/**
 * What a user types to find a name. The text is split into words at commas and spaces; case and
 * diacritics are ignored. Each word has to begin a word of the name, each a word of its own, in
 * any order: {@code "Novak,Jan"}, {@code "novák j"} and {@code "Jan Novak"} find {@code "Novák, Jan"},
 * {@code "navar"} finds {@code "Navara, David"} and not {@code "Kanavaris"}, and {@code "novak,j"}
 * does not find {@code "Novák, Petr"} for the j of another name inside it. A capital letter inside
 * a name begins a word too ({@code "shane luke"} finds {@code "McShane, Luke"}), and a number is
 * found anywhere ({@code "open 19"} finds {@code "Prague Open 2019"}).
 *
 * <p>{@code *} stands for any letters of a word and {@code ?} for one: {@code "*ová"} finds a
 * word anywhere in a name, {@code "Kor*no?"} finds Kortschnoj. A word in quotation marks has to be
 * a whole word of the name: {@code "\"Navara\""} does not find Navaratham.
 */
final class NameQuery {
    private final String[] words;
    /** For each word: whether it has to be a whole word of the name, and whether it may begin anywhere in one. */
    private final boolean[] whole, inside;

    NameQuery(String text) {
        this(text, false);
    }

    /** @param anywhere whether a single plain word may be anywhere in the name, as in the name of an event; of a player it begins a word */
    NameQuery(String text, boolean anywhere) {
        String folded = fold(text == null ? "" : text);
        java.util.List<String> found = new java.util.ArrayList<>();
        java.util.List<Boolean> quoted = new java.util.ArrayList<>();
        StringBuilder word = new StringBuilder();
        boolean quote = false, wordQuoted = false;
        for (int i = 0; i <= folded.length(); i++) {
            char c = i < folded.length() ? folded.charAt(i) : ' ';
            boolean separator = c == ',' || Character.isWhitespace(c);
            // an apostrophe is a quotation mark at an end of a word only: O'Brien has one inside
            boolean mark = "\"\u201c\u201d\u201e".indexOf(c) >= 0 || "'\u2018\u2019\u201a".indexOf(c) >= 0
                    && (word.length() == 0 || i + 1 >= folded.length() || folded.charAt(i + 1) == ',' || Character.isWhitespace(folded.charAt(i + 1)));
            if (mark) {
                quote = !quote;
                wordQuoted |= quote;
            } else if (!separator) {
                word.append(c);
                wordQuoted |= quote;
            }
            if (separator || mark && !quote) {
                if (word.length() > 0 && !word.toString().replace("*", "").isEmpty()) {
                    found.add(word.toString());
                    quoted.add(wordQuoted);
                }
                word.setLength(0);
                wordQuoted = quote;
            }
        }
        words = new String[found.size()];
        whole = new boolean[words.length];
        inside = new boolean[words.length];
        for (int i = 0; i < words.length; i++) {
            String w = found.get(i);
            whole[i] = quoted.get(i);
            // a number is looked for anywhere: 19 finds the Open of 2019
            inside[i] = w.startsWith("*") || Character.isDigit(w.charAt(0));
            words[i] = w.replaceAll("^\\*+", "").replaceAll("\\*+", "*");
        }
        if (anywhere && words.length == 1 && !whole[0] && words[0].indexOf('*') < 0 && words[0].indexOf('?') < 0) {
            inside[0] = true;
        }
    }

    boolean matches(String name) {
        if (words.length == 0) {
            return true;
        }
        String plain = plain(name), folded = plain.toLowerCase(Locale.ROOT);
        // where a word begins is seen in the name as it is written: in the lower case McShane is one word
        return begins(folded, folded.length() == plain.length() ? plain : folded, 0, new boolean[folded.length() + 1]);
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

    /** Whether the word, from the given character of it on, is in the name at the place. */
    private boolean fits(String name, int at, int word, int from) {
        String w = words[word];
        if (from == w.length()) {
            return !whole[word] || at == name.length() || !Character.isLetterOrDigit(name.charAt(at));
        }
        char c = w.charAt(from);
        if (c == '*') {
            for (int k = at; k <= name.length(); k++) {
                if (fits(name, k, word, from + 1)) {
                    return true;
                }
                if (k == name.length() || name.charAt(k) == ',' || name.charAt(k) == ' ') {
                    break; // the letters of one word of the name
                }
            }
            return false;
        }
        return at < name.length() && (c == '?' ? name.charAt(at) != ',' && name.charAt(at) != ' ' : name.charAt(at) == c)
                && fits(name, at + 1, word, from + 1);
    }

    /** Whether the words from the given one on each begin a word of the name that no other of them has taken. */
    private boolean begins(String name, String written, int word, boolean[] taken) {
        if (word == words.length) {
            return true;
        }
        for (int at = 0; at < name.length(); at++) {
            if (!taken[at] && (inside[word] || wordBegins(written, at)) && fits(name, at, word, 0)) {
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

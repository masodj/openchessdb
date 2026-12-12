package cz.technecium.openchessdb.source;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The pages of chess-results.com, the server most tournaments and leagues publish their results on,
 * read for the games of one tournament. The site has no interface for programs: the games come
 * from its page <i>Game search</i>, whose form sends them as a PGN file, round by round - what a
 * visitor gets with the button <i>Download as PGN-File</i>.
 *
 * <p>The site's terms allow no publishing of its tournament data and games elsewhere; the games are
 * downloaded for the user's own database.
 */
public final class ChessResults {
    /** The address of the web; tests point it at a server of their own. */
    static String site = "https://chess-results.com";

    /** The fields of the form: the first and the last round wanted, and the button that asks for the file. */
    static final String FROM = "ctl00$P1$txt_rdvon", TO = "ctl00$P1$txt_rdbis", DOWNLOAD = "ctl00$P1$cb_DownLoadPGN";

    private static final Pattern NUMBER = Pattern.compile("(?i)tnr=?(\\d{1,9})(?!\\d)");
    private static final Pattern HEADING = Pattern.compile("(?is)<h2[^>]*>(.*?)</h2>");
    private static final Pattern INPUT = Pattern.compile("(?is)<input\\b[^>]*>");
    private static final Pattern SELECT = Pattern.compile("(?is)<select\\b([^>]*)>(.*?)</select>");
    private static final Pattern OPTION = Pattern.compile("(?is)<option\\b[^>]*>");

    private ChessResults() {}

    /**
     * The number of the tournament in what the user gave: the number itself, or the address of any
     * of the tournament's pages, as in {@code https://chess-results.com/tnr1452291.aspx?lan=4}.
     */
    public static String number(String text) {
        Matcher m = NUMBER.matcher(text);
        return m.find() ? m.group(1) : text.trim();
    }

    /** The page of the tournament, in English. */
    static String tournamentPage(String number) {
        return site + "/tnr" + number + ".aspx?lan=1";
    }

    /** The page with the tournament's games and the form that sends them. */
    static String gamesPage(String number) {
        return site + "/PartieSuche.aspx?lan=1&id=50023&tnr=" + number + "&art=3";
    }

    /** The name of the tournament on its page, or an empty text. */
    static String title(String tournamentPage) {
        Matcher m = HEADING.matcher(tournamentPage);
        return m.find() ? ChessCz.text(m.group(1)) : "";
    }

    /** The rounds that have games, in the order of the page, and how many each has. */
    static Map<Integer, Integer> rounds(String gamesPage, String number) {
        Map<Integer, Integer> rounds = new LinkedHashMap<>();
        String cell = "\\s*<td[^>]*>\\s*";
        // a row of the table: the tournament's number, its name, the round, the number of games
        Matcher m = Pattern.compile("(?is)<tr[^>]*>" + cell + number + "\\s*</td>" + cell + "(?:(?!</tr>).)*?</td>"
                + cell + "(\\d{1,4})\\s*</td>" + cell + "(\\d{1,6})\\s*</td>").matcher(gamesPage);
        while (m.find()) {
            rounds.merge(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer::sum);
        }
        return rounds;
    }

    /**
     * What a browser would send for the form of the page when the button for the PGN file is
     * pressed, but for the rounds; null if the page has no such button.
     */
    static Map<String, String> form(String gamesPage) {
        Map<String, String> fields = new LinkedHashMap<>();
        String button = null;
        Matcher m = INPUT.matcher(gamesPage);
        while (m.find()) {
            String name = attribute(m.group(), "name"), type = attribute(m.group(), "type"), value = attribute(m.group(), "value");
            if (name == null) {
                continue;
            }
            if (name.equals(DOWNLOAD)) {
                button = value == null ? "" : value; // the server tells the buttons apart by their texts too
            } else if (type != null && type.matches("(?i)checkbox|radio")) {
                if (m.group().matches("(?is).*\\schecked\\b.*")) {
                    fields.put(name, value == null ? "on" : value); // what is ticked goes along, as from a browser
                }
            } else if (type == null || !type.matches("(?i)submit|button|image|reset|file")) {
                fields.put(name, value == null ? "" : value);
            }
        }
        m = SELECT.matcher(gamesPage);
        while (m.find()) {
            String name = attribute("<select " + m.group(1) + ">", "name");
            if (name == null) {
                continue;
            }
            String first = null, selected = null;
            Matcher o = OPTION.matcher(m.group(2));
            while (o.find()) {
                String value = attribute(o.group(), "value");
                first = first == null ? value : first;
                if (selected == null && o.group().matches("(?is).*\\sselected\\b.*")) {
                    selected = value;
                }
            }
            fields.put(name, selected != null ? selected : first != null ? first : "");
        }
        if (button == null) {
            return null;
        }
        fields.put(DOWNLOAD, button);
        return fields;
    }

    private static String attribute(String tag, String name) {
        Matcher m = Pattern.compile("(?is)\\s" + name + "\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))").matcher(tag);
        return m.find() ? ChessCz.unescape(m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3)) : null;
    }

    /** The fields as the body of a request. */
    static byte[] encode(Map<String, String> fields) {
        StringBuilder sb = new StringBuilder();
        fields.forEach((name, value) -> sb.append(sb.length() == 0 ? "" : "&")
                .append(URLEncoder.encode(name, StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(value, StandardCharsets.UTF_8)));
        return sb.toString().getBytes(StandardCharsets.US_ASCII);
    }
}

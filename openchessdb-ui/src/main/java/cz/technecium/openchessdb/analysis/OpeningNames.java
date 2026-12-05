package cz.technecium.openchessdb.analysis;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.San;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The names of the openings: which position is called what. The table is the one Lichess keeps
 * (github.com/lichess-org/chess-openings, in the public domain); its names are English. For Czech
 * there is a second, shorter table that gives the main openings and their best-known lines the
 * names Czech players know them by.
 */
public final class OpeningNames {
    /**
     * @param eco  the code of the opening in the Encyclopaedia of Chess Openings, as "C65"
     * @param name its name, as "Ruy Lopez: Berlin Defense"
     */
    public record Opening(String eco, String name) {}

    private static Map<Long, Opening> table;

    private OpeningNames() {}

    /** The positions that have a name, by their hash. */
    private static synchronized Map<Long, Opening> table() {
        if (table == null) {
            Map<Long, Opening> read = new HashMap<>();
            try (InputStream in = OpeningNames.class.getResourceAsStream("openings.tsv")) {
                if (in != null) {
                    BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                    int[] legal = new int[Board.MAX_MOVES];
                    for (String line; (line = lines.readLine()) != null;) {
                        String[] f = line.split("\t");
                        if (f.length < 3) {
                            continue;
                        }
                        Board b = Board.start();
                        boolean played = true;
                        for (String token : f[2].trim().split("\\s+")) {
                            if (token.endsWith(".")) {
                                continue; // a move number
                            }
                            int move = San.parse(b, token, legal, b.legalMoves(legal));
                            if (move < 0) {
                                played = false;
                                break;
                            }
                            b.make(move);
                        }
                        if (played) {
                            read.putIfAbsent(b.hash(), new Opening(f[0], f[1]));
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                // without the table, or with a part of it, openings have fewer names
            }
            table = read;
        }
        return table;
    }

    private static Map<String, String> czech;

    /** The Czech names, by the English name - of an opening, or of an opening and a line of it. */
    private static synchronized Map<String, String> czech() {
        if (czech == null) {
            Map<String, String> read = new HashMap<>();
            try (InputStream in = OpeningNames.class.getResourceAsStream("openings_cs.tsv")) {
                if (in != null) {
                    BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                    for (String line; (line = lines.readLine()) != null;) {
                        String[] f = line.split("\t");
                        if (f.length == 2) {
                            read.put(f[0], f[1]);
                        }
                    }
                }
            } catch (IOException | RuntimeException e) {
                // without the table the names stay English
            }
            czech = read;
        }
        return czech;
    }

    /**
     * The name of an opening in the language of the application. A Czech name is that of the
     * longest part of the English one that has one - "Sicilian Defense: Najdorf Variation, English
     * Attack" is called as the Najdorf is -, so it may say less; an opening without a Czech name
     * keeps the English one.
     */
    public static String localized(String name) {
        if (name == null || !"cs".equals(cz.technecium.openchessdb.Texts.language().getLanguage())) {
            return name;
        }
        Map<String, String> names = czech();
        for (String part = name; !part.isEmpty();) {
            String known = names.get(part);
            if (known != null) {
                return known;
            }
            int cut = Math.max(part.lastIndexOf(", "), part.lastIndexOf(": "));
            if (cut < 0) {
                break;
            }
            part = part.substring(0, cut);
        }
        return name;
    }

    /** How many positions have a name. */
    static int size() {
        return table().size();
    }

    /**
     * The opening of a game: the name of the last of its positions that has one.
     *
     * @param boards the positions of the game from its start; only the first forty are looked at
     * @return the opening, or null if no position of the game has a name
     */
    public static Opening of(List<Board> boards) {
        Map<Long, Opening> names = table();
        Opening found = null;
        for (int i = 0; i < boards.size() && i <= 40; i++) {
            Opening here = names.get(boards.get(i).hash());
            if (here != null) {
                found = here;
            }
        }
        return found;
    }
}

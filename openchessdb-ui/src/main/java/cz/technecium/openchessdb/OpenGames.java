package cz.technecium.openchessdb;

import cz.technecium.openchessdb.ui.MainView.OpenGame;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * The saved games that were open when the application was left - each in its tab, or side by side
 * with others in a multiboard, at the move it was at - so that they are open again at the next
 * start as they were.
 */
final class OpenGames {
    /** Preferences: the games that were open, as {@link #text}. */
    private static final String KEY = "games";
    /** A line with this in front names a database; the lines of the games name it by its number. */
    private static final char DATABASE = '=';

    private OpenGames() {}

    /**
     * The games as a text of at most {@code most} characters: the databases first, a line each,
     * then a line for each game - the number of its database, its number there, whether it was the
     * one in front, the number of its multiboard (-1 for a tab of its own) and the name the user
     * gave that multiboard; a game that was not at its start, or whose board was turned, has two
     * more: where in the game it was, and whether it was seen from Black's side. Games that do not
     * fit are left out.
     */
    static String text(List<OpenGame> games, int most) {
        List<Path> databases = new ArrayList<>();
        StringBuilder head = new StringBuilder();
        for (OpenGame game : games) {
            if (!databases.contains(game.database())) {
                databases.add(game.database());
                head.append(DATABASE).append(game.database().toAbsolutePath()).append('\n');
            }
        }
        StringBuilder text = new StringBuilder(head);
        for (OpenGame game : games) {
            String name = game.multiboardName() == null ? "" : game.multiboardName().replaceAll("\\s+", " ");
            String line = databases.indexOf(game.database()) + "\t" + game.id() + "\t" + (game.chosen() ? 1 : 0) + "\t"
                    + game.multiboard() + "\t" + name
                    + (game.place().isEmpty() && !game.flipped() ? "" : "\t" + game.place() + "\t" + (game.flipped() ? 1 : 0)) + "\n";
            if (text.length() + line.length() > most) {
                break;
            }
            text.append(line);
        }
        return text.length() == head.length() ? "" : text.toString();
    }

    /**
     * Reads what {@link #text} wrote; lines that are not of it are passed over. A game that had a
     * window of its own comes back in a tab: where its window was is not kept.
     */
    static List<OpenGame> parse(String text) {
        List<Path> databases = new ArrayList<>();
        List<OpenGame> games = new ArrayList<>();
        if (text == null) {
            return games;
        }
        for (String line : text.split("\n")) {
            try {
                if (!line.isEmpty() && line.charAt(0) == DATABASE) {
                    databases.add(Path.of(line.substring(1)));
                    continue;
                }
                String[] parts = line.split("\t", -1);
                if (parts.length < 4) {
                    continue;
                }
                int database = Integer.parseInt(parts[0]), id = Integer.parseInt(parts[1]), multiboard = Integer.parseInt(parts[3]);
                if (database < 0 || database >= databases.size() || id < 0 || multiboard < -1) {
                    continue;
                }
                String name = parts.length < 5 || parts[4].isBlank() ? null : parts[4];
                String place = parts.length > 5 && parts[5].matches("[0-9v.]*") ? parts[5] : "";
                games.add(new OpenGame(databases.get(database), id, false, parts[2].equals("1"), multiboard,
                        multiboard < 0 ? null : name, place, parts.length > 6 && parts[6].equals("1")));
            } catch (NumberFormatException | InvalidPathException e) {
                // not a line of ours
            }
        }
        return games;
    }

    static List<OpenGame> remembered() {
        try {
            return parse(Preferences.userNodeForPackage(OpenChessDB.class).get(KEY, null));
        } catch (RuntimeException e) {
            return List.of(); // preferences are a convenience only
        }
    }

    static void remember(List<OpenGame> games) {
        try {
            Preferences prefs = Preferences.userNodeForPackage(OpenChessDB.class);
            String text = text(games, Preferences.MAX_VALUE_LENGTH);
            if (text.isEmpty()) {
                prefs.remove(KEY);
            } else {
                prefs.put(KEY, text);
            }
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
    }
}

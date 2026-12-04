package cz.technecium.openchessdb.source;

import java.util.Locale;

/**
 * A place on the internet games are downloaded from: a player on a chess server, or a competition
 * of the Czech chess federation.
 *
 * @param service the server
 * @param user    the player's user name there; for a competition its number
 * @param title   what to call the source, for one whose {@code user} says little; may be empty
 */
public record GameSource(Service service, String user, String title) {
    /** The servers games can be downloaded from. */
    public enum Service {
        LICHESS("Lichess", "lichess"), CHESS_COM("Chess.com", "chesscom"), CHESS_CZ("Chess.cz", "chesscz");

        private final String title;
        private final String key;

        Service(String title, String key) {
            this.title = title;
            this.key = key;
        }

        /** The name of the server as its users know it. */
        public String title() {
            return title;
        }

        /** True if the games are those of a player; false if they are those of a competition. */
        public boolean ofPlayer() {
            return this != CHESS_CZ;
        }

        /** A short name for file names and settings. */
        String key() {
            return key;
        }

        static Service ofKey(String key) {
            for (Service s : values()) {
                if (s.key.equals(key)) {
                    return s;
                }
            }
            return null;
        }
    }

    /** True if the text can be a user name: the servers allow letters, digits, hyphens and underscores only. */
    public static boolean isUserName(String text) {
        return text != null && text.matches("[A-Za-z0-9_-]{2,40}");
    }

    /** True if the text can be the number of a competition. */
    public static boolean isCompetition(String text) {
        return text != null && text.matches("[0-9]{1,9}");
    }

    /** True if the text names something the service can be asked for. */
    public static boolean isValid(Service service, String user) {
        return service != null && (service.ofPlayer() ? isUserName(user) : isCompetition(user));
    }

    public GameSource {
        if (!isValid(service, user)) {
            throw new IllegalArgumentException("Not a source: " + user);
        }
        title = title == null ? "" : title.replaceAll("\\s+", " ").strip();
    }

    /** A player's games. */
    public GameSource(Service service, String user) {
        this(service, user, "");
    }

    /** The name of the source's files: the same for every spelling of the user name, which the servers do not tell apart. */
    public String fileName() {
        return service.key() + "-" + user.toLowerCase(Locale.ROOT);
    }

    /** True if the other source means the same player on the same server. */
    public boolean sameAs(GameSource other) {
        return fileName().equals(other.fileName());
    }

    @Override
    public String toString() {
        return service.title() + ": " + (title.isEmpty() ? (service.ofPlayer() ? "" : "#") + user : title);
    }
}

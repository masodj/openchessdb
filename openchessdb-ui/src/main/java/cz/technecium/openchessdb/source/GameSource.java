package cz.technecium.openchessdb.source;

import java.util.Locale;

/**
 * A place on the internet games are downloaded from: a player on a chess server, a competition
 * of the Czech chess federation, a tournament on chess-results.com, the weekly issues of The Week
 * in Chess, or a file of games at an address of the user's own.
 *
 * @param service the server
 * @param user    the player's user name there; for a competition its number; for The Week in Chess
 *                the number of the first issue wanted, or 0 for the latest few; for a file its address
 * @param title   what to call the source, for one whose {@code user} says little; may be empty
 * @param encoding for a file at an address: the name of the encoding of its texts that are not
 *                UTF-8, one of {@link #ENCODINGS}; empty for the first of them
 */
public record GameSource(Service service, String user, String title, String encoding) {
    /** The encodings a file's texts can be in when they are not UTF-8: of western Europe, and of Czech. */
    public static final java.util.List<String> ENCODINGS = java.util.List.of("windows-1252", "windows-1250");

    /** The servers games can be downloaded from. */
    public enum Service {
        LICHESS("Lichess", "lichess"), CHESS_COM("Chess.com", "chesscom"), CHESS_CZ("Chess.cz", "chesscz"),
        CHESS_RESULTS("Chess-Results", "chessresults"),
        TWIC("The Week in Chess", "twic"), URL("URL", "url");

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

        /** True if the games are those of a player; false if they are those of a competition or a magazine. */
        public boolean ofPlayer() {
            return this == LICHESS || this == CHESS_COM;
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

    /** The oldest issue of The Week in Chess its site has as a file of games. */
    public static final int FIRST_ISSUE = 920;

    /** True if the text can say where to start with The Week in Chess: the number of an issue, or 0 for the latest few. */
    public static boolean isIssue(String text) {
        return text != null && (text.equals("0") || text.matches("[1-9][0-9]{2,4}") && Integer.parseInt(text) >= FIRST_ISSUE);
    }

    /** True if the text is the address of something on the web: http or https, with a server, and nothing that needs escaping first. */
    public static boolean isAddress(String text) {
        if (text == null || text.length() > 2000 || !text.matches("(?i)https?://[\\x21-\\x7e]+")) {
            return false;
        }
        try {
            return new java.net.URI(text).getHost() != null;
        } catch (java.net.URISyntaxException e) {
            return false;
        }
    }

    /** True if the text names something the service can be asked for. */
    public static boolean isValid(Service service, String user) {
        return service != null && switch (service) {
            case LICHESS, CHESS_COM -> isUserName(user);
            case CHESS_CZ, CHESS_RESULTS -> isCompetition(user);
            case TWIC -> isIssue(user);
            case URL -> isAddress(user);
        };
    }

    public GameSource {
        if (!isValid(service, user)) {
            throw new IllegalArgumentException("Not a source: " + user);
        }
        title = title == null ? "" : title.replaceAll("\\s+", " ").strip();
        encoding = service == Service.URL && encoding != null && ENCODINGS.indexOf(encoding) > 0 ? encoding : "";
    }

    public GameSource(Service service, String user, String title) {
        this(service, user, title, "");
    }

    /** How the texts of the source's file are read when they are not UTF-8. */
    public java.nio.charset.Charset charset() {
        return java.nio.charset.Charset.forName(encoding.isEmpty() ? ENCODINGS.get(0) : encoding);
    }

    /** A player's games. */
    public GameSource(Service service, String user) {
        this(service, user, "");
    }

    /** The name of the source's files: the same for every spelling of the user name, which the servers do not tell apart. */
    public String fileName() {
        if (service == Service.URL) {
            // an address is no file name: a number made of it stands for it
            try {
                byte[] hash = java.security.MessageDigest.getInstance("SHA-256").digest(user.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return service.key() + "-" + java.util.HexFormat.of().formatHex(hash, 0, 8);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e); // every Java has SHA-256
            }
        }
        return service.key() + "-" + user.toLowerCase(Locale.ROOT);
    }

    /** True if the other source means the same player on the same server. */
    public boolean sameAs(GameSource other) {
        return fileName().equals(other.fileName());
    }

    @Override
    public String toString() {
        if (service == Service.TWIC) {
            return service.title() + (user.equals("0") ? "" : " " + user + "+");
        }
        if (service == Service.URL) {
            return title.isEmpty() ? user : title;
        }
        return service.title() + ": " + (title.isEmpty() ? (service.ofPlayer() ? "" : "#") + user : title);
    }
}

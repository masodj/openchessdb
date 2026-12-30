package cz.openchessdb.source;

import cz.openchessdb.db.ChessDatabase;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/** The sources of games the user has set up, kept in the user's preferences, and where their games are stored. */
public final class SourceList {
    private static final String SOURCES = "sources";
    /** A system property that names the directory of the downloaded games, instead of the usual one. */
    public static final String DIRECTORY_PROPERTY = "openchessdb.sources.dir";

    private SourceList() {}

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/openchessdb");
    }

    public static List<GameSource> load() {
        try {
            return parse(preferences().get(SOURCES, ""));
        } catch (RuntimeException e) {
            return new ArrayList<>(); // no preferences: as if nothing was ever saved
        }
    }

    public static void save(List<GameSource> sources) {
        try {
            preferences().put(SOURCES, format(sources));
        } catch (RuntimeException e) {
            // they will have to be set up again next time
        }
    }

    /** One source per line: the server, the user name and, if there are any, the title and the encoding, separated by tabs. */
    static String format(List<GameSource> sources) {
        StringBuilder sb = new StringBuilder();
        for (GameSource s : sources) {
            sb.append(s.service().key()).append('\t').append(s.user());
            if (!s.title().isEmpty() || !s.encoding().isEmpty()) {
                sb.append('\t').append(s.title());
            }
            if (!s.encoding().isEmpty()) {
                sb.append('\t').append(s.encoding());
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    static List<GameSource> parse(String text) {
        List<GameSource> sources = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t");
            GameSource.Service service = f.length >= 2 ? GameSource.Service.ofKey(f[0]) : null;
            if (GameSource.isValid(service, f[1 < f.length ? 1 : 0])) {
                sources.add(new GameSource(service, f[1], f.length > 2 ? f[2] : "", f.length > 3 ? f[3] : ""));
            }
        }
        return sources;
    }

    /** The directory the downloaded games of all sources are kept in. */
    public static Path directory() {
        String given = System.getProperty(DIRECTORY_PROPERTY);
        if (given != null) {
            return Path.of(given);
        }
        return defaultDirectory(System.getProperty("os.name", ""), System.getProperty("user.home", "."),
                System.getenv("LOCALAPPDATA"), System.getenv("XDG_DATA_HOME"));
    }

    /** Where the system keeps the games of the sources, whatever folder the program was told to use. */
    public static Path systemDirectory() {
        return defaultDirectory(System.getProperty("os.name", ""), System.getProperty("user.home", "."),
                System.getenv("LOCALAPPDATA"), System.getenv("XDG_DATA_HOME"));
    }

    /** Where an application's own data belongs on each system. */
    static Path defaultDirectory(String os, String home, String localAppData, String xdgDataHome) {
        String system = os.toLowerCase();
        if (system.contains("mac")) {
            return Path.of(home, "Library", "Application Support", "OpenChessDB", "sources");
        }
        if (system.contains("win")) {
            Path base = localAppData != null && !localAppData.isBlank() ? Path.of(localAppData) : Path.of(home, "AppData", "Local");
            return base.resolve("OpenChessDB").resolve("sources");
        }
        Path base = xdgDataHome != null && !xdgDataHome.isBlank() ? Path.of(xdgDataHome) : Path.of(home, ".local", "share");
        return base.resolve("openchessdb").resolve("sources");
    }

    /** The source whose games are kept in the database, or null if it is not the database of a source set up. */
    public static GameSource ofDatabase(Path dir) {
        Path name = dir.getFileName();
        if (name == null || !dir.toAbsolutePath().normalize().startsWith(directory().toAbsolutePath().normalize())) {
            return null;
        }
        for (GameSource s : load()) {
            if (database(s).getFileName().equals(name)) {
                return s;
            }
        }
        return null;
    }

    /** The database the games of the source are downloaded into. */
    public static Path database(GameSource source) {
        return directory().resolve(source.fileName() + "." + ChessDatabase.FILE_EXTENSION);
    }

    /** Deletes the database of the source and what is remembered about its download. */
    public static void delete(GameSource source) throws java.io.IOException {
        Path dir = database(source);
        if (java.nio.file.Files.isDirectory(dir)) {
            try (var files = java.nio.file.Files.walk(dir)) {
                for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    java.nio.file.Files.delete(p);
                }
            }
        }
        java.nio.file.Files.deleteIfExists(stateFile(source));
        java.nio.file.Files.deleteIfExists(knownGamesFile(source));
    }

    /** The file that remembers how far the download of the source got. */
    static Path stateFile(GameSource source) {
        return directory().resolve(source.fileName() + ".state");
    }

    /** The file with the server's names of the games downloaded already, one per line. */
    static Path knownGamesFile(GameSource source) {
        return directory().resolve(source.fileName() + ".games");
    }
}

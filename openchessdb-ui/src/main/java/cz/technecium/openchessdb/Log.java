package cz.technecium.openchessdb;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where the application writes its log, and what happens to errors nobody caught. The log is a
 * file a user can send along when reporting a problem: it tells what the application was doing
 * and, after a crash, where it went wrong.
 *
 * <p>The files are {@code openchessdb.log} and up to three older ones, 2 MB each, see {@code logback.xml}.
 */
public final class Log {
    /** The system property {@code logback.xml} takes the directory from. */
    static final String DIRECTORY_PROPERTY = "openchessdb.log.dir";

    /** How many uncaught errors a minute are logged and reported. */
    static final int UNCAUGHT_PER_MINUTE = 10;
    private static long uncaughtMinute;
    private static int uncaughtInMinute;

    private Log() {}

    /**
     * Decides where the log goes and creates that directory. Must run before the first logger is
     * asked for, since that is when the logging library reads its configuration.
     */
    public static void init() {
        if (System.getProperty(DIRECTORY_PROPERTY) != null) {
            return; // given on the command line
        }
        Path dir = defaultDirectory(System.getProperty("os.name", ""), System.getProperty("user.home", "."),
                System.getenv("LOCALAPPDATA"), System.getenv("XDG_STATE_HOME"));
        try {
            Files.createDirectories(dir);
        } catch (IOException | RuntimeException e) {
            dir = Path.of(System.getProperty("java.io.tmpdir"), "openchessdb-logs"); // better a log there than none
        }
        System.setProperty(DIRECTORY_PROPERTY, dir.toString());
    }

    /** The directory with the log files. */
    public static Path directory() {
        String dir = System.getProperty(DIRECTORY_PROPERTY);
        return dir != null ? Path.of(dir) : Path.of(System.getProperty("java.io.tmpdir"), "openchessdb-logs");
    }

    /** The file the application is writing its log to. */
    public static Path file() {
        return directory().resolve("openchessdb.log");
    }

    /** Where logs belong on each system: where the system's own tools and other applications put theirs. */
    static Path defaultDirectory(String os, String home, String localAppData, String xdgStateHome) {
        String system = os.toLowerCase();
        if (system.contains("mac")) {
            return Path.of(home, "Library", "Logs", "OpenChessDB");
        }
        if (system.contains("win")) {
            return Path.of(localAppData != null && !localAppData.isBlank() ? localAppData : home, "OpenChessDB", "logs");
        }
        return xdgStateHome != null && !xdgStateHome.isBlank() ? Path.of(xdgStateHome, "openchessdb")
                : Path.of(home, ".local", "state", "openchessdb");
    }

    /** Writes what the log of every start should begin with: versions and settings that explain behaviour. */
    public static void logStart(String version) {
        Logger log = LoggerFactory.getLogger(Log.class);
        log.info("OpenChessDB {} starting; Java {} ({}), {} {} {}, language {}, {} theme, log in {}",
                version == null ? "(not from a jar)" : version, System.getProperty("java.version"),
                System.getProperty("java.vendor"), System.getProperty("os.name"), System.getProperty("os.version"),
                System.getProperty("os.arch"), Texts.language().getLanguage(), Theme.current().name().toLowerCase(),
                directory());
    }

    /**
     * From now on an error that nothing catches - in any thread, including the one that handles
     * the user's actions - is written to the log and handed to {@code tell}, which informs the user.
     */
    public static void catchUncaught(Consumer<Throwable> tell) {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            // An error that happens again and again - on every repaint, say - must not flood the log
            // or bury the user in dialogs: after the first few of a minute the rest is only counted.
            long minute = System.currentTimeMillis() / 60_000;
            int count;
            synchronized (Log.class) {
                if (minute != uncaughtMinute) {
                    uncaughtMinute = minute;
                    uncaughtInMinute = 0;
                }
                count = ++uncaughtInMinute;
            }
            if (count > UNCAUGHT_PER_MINUTE) {
                return;
            }
            try {
                if (count == UNCAUGHT_PER_MINUTE) {
                    LoggerFactory.getLogger(Log.class).error("Too many uncaught errors; further ones are not logged for the rest of this minute");
                }
                LoggerFactory.getLogger(Log.class).error("Uncaught error in thread {}", thread.getName(), error);
            } catch (Throwable e) {
                error.printStackTrace(); // the log itself is in trouble
            }
            try {
                tell.accept(error);
            } catch (Throwable e) {
                // telling failed too; the log has it
            }
        });
    }
}

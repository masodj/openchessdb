package cz.openchessdb;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The portable way of running: with a file named {@code portable} beside the program, everything
 * the program keeps - its settings, its log, the games and engines it downloads - stays in the
 * folder {@code data} beside it, and nothing is written to the registry or the folders of the user.
 * The folder can then be carried on a stick from one computer to another.
 */
public final class Portable {
    static final String MARKER = "portable";
    private static Path data;
    private static Path home;

    /** The folder of the program that runs the portable way; null when it does not. */
    static Path home() {
        return data == null ? null : home;
    }
    /** How many settings the first start took over from the system; -1 if they could not be reached. */
    private static int adopted;
    /** The file of the settings could not be read. */
    private static boolean unread;
    /** The settings the program has are those of its folder; false would be an error of the program. */
    private static boolean mine;

    /** This start took the settings of the computer over. */
    static boolean adoptedNow() {
        return adopted > 0;
    }

    /** The settings of the computer were to be taken over and could not be reached. */
    static boolean withoutItsSettings() {
        return adopted < 0;
    }

    /** Says in the log, once there is one, that the program runs the portable way and what it took over. */
    static void report(org.slf4j.Logger log) {
        if (data != null) {
            log.info("Portable: everything is kept in {}", data);
            if (!mine) {
                log.error("Portable: the settings are NOT kept in the folder of the program but where the system has them");
            }
            if (unread) {
                log.warn("Portable: the file of the settings could not be read; they hold for this run only");
            }
            if (adopted < 0) {
                log.warn("Portable: why the settings of this computer could not be read", PortablePreferences.unreachable);
            }
            if (adopted != 0) {
                log.info(adopted > 0 ? "Portable: {} settings taken over from this computer" : "Portable: the settings of this computer could not be read ({})", adopted);
            }
        }
    }

    private Portable() {}

    /** The folder everything is kept in, or null when the program does not run the portable way. */
    public static Path data() {
        return data;
    }

    /**
     * Looks for the marker and, if it is there, sends settings, log and downloads into the folder
     * beside the program. Must run before anything reads a setting or writes to the log.
     */
    public static void init() {
        Path jar = null;
        try {
            jar = Path.of(Portable.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException | RuntimeException e) {
            // not started from a file: not portable
        }
        Path home = home(System.getProperty("jpackage.app-path"), jar);
        if ((home == null || !Files.exists(home.resolve(MARKER))) && jar != null && jar.toString().endsWith(".jar")) {
            home = jar.toAbsolutePath().normalize().getParent(); // a jar on its own, in whatever folder
        }
        if (home == null || !Files.exists(home.resolve(MARKER))) {
            return;
        }
        Path folder = home.resolve("data"), settings = folder.resolve("settings.properties");
        try {
            Files.createDirectories(folder.resolve("logs"));
            if (!Files.exists(settings)) {
                Files.writeString(settings, "");
            }
            if (!Files.isWritable(settings)) {
                return;
            }
        } catch (IOException | RuntimeException e) {
            return; // a folder that cannot be written to, a disc that is read only: the usual places
        }
        data = folder;
        Portable.home = home.toAbsolutePath().normalize();
        // Before anything else touches a class of the settings - PortablePreferences is one: the
        // first to do so decides, once and for the whole run, whose settings the program has.
        System.setProperty("java.util.prefs.PreferencesFactory", "cz.openchessdb.PortablePreferences");
        try {
            PortablePreferences.use(settings, home);
        } catch (IOException | RuntimeException e) {
            unread = true; // a file that cannot be read: the settings hold for this run only, the file stays as it is
        }
        mine = PortablePreferences.inUse();
        if (PortablePreferences.toAdopt()) {
            // the first start in this folder - or the first that can reach them: the settings the program had on this computer come along
            try {
                java.util.prefs.Preferences earlier = PortablePreferences.ofTheSystem(System.getProperty("os.name", ""));
                adopted = earlier == null ? -1 : PortablePreferences.adopt(earlier);
            } catch (java.util.prefs.BackingStoreException | RuntimeException e) {
                PortablePreferences.unreachable = e;
                adopted = -1;
            }
        }
        if (System.getProperty(Log.DIRECTORY_PROPERTY) == null) {
            System.setProperty(Log.DIRECTORY_PROPERTY, folder.resolve("logs").toString());
        }
        if (System.getProperty(cz.openchessdb.source.SourceList.DIRECTORY_PROPERTY) == null) {
            System.setProperty(cz.openchessdb.source.SourceList.DIRECTORY_PROPERTY, folder.resolve("sources").toString());
        }
    }

    /**
     * The folder of the program: the one of its launcher - or the one above, where the launcher
     * is in {@code bin} -, and for a program run as a jar the folder of the jar, or the folder of
     * the package the jar is in ({@code app}, {@code lib/app}). Null if neither.
     */
    static Path home(String launcher, Path jar) {
        Path file = launcher != null && !launcher.isBlank() ? Path.of(launcher)
                : jar != null && jar.toString().endsWith(".jar") ? jar : null;
        if (file == null) {
            return null;
        }
        Path folder = file.toAbsolutePath().normalize().getParent();
        if (folder != null && launcher != null && !launcher.isBlank() && folder.getFileName() != null
                && folder.getFileName().toString().equals("bin") && folder.getParent() != null) {
            folder = folder.getParent();
        }
        if (folder != null && (launcher == null || launcher.isBlank()) && folder.getFileName() != null
                && folder.getFileName().toString().equals("app") && folder.getParent() != null) {
            folder = folder.getParent(); // the jars of a package: app beside the launcher of Windows, lib/app on Linux
            if (folder.getFileName() != null && folder.getFileName().toString().equals("lib") && folder.getParent() != null) {
                folder = folder.getParent();
            }
        }
        return folder;
    }
}

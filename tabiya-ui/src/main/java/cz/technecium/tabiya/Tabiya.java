package cz.technecium.tabiya;

import cz.technecium.tabiya.db.ChessDatabase;
import static cz.technecium.tabiya.Texts.t;

import cz.technecium.tabiya.ui.AboutDialog;
import cz.technecium.tabiya.ui.AppIcon;
import cz.technecium.tabiya.ui.MainView;
import cz.technecium.tabiya.ui.Splash;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Starts the Tabiya application. An optional argument is the database to open. */
public final class Tabiya {
    /** Preferences: the databases that were open (one path per line) and the one whose tab was chosen. */
    private static final String DATABASES = "databases", LAST_DATABASE = "lastDatabase";
    /** The splash screen stays at least this long, so that it does not merely flash by. */
    private static final int SPLASH_MILLIS = 1200;

    private static JFrame frame;
    /** The window's content; replaced by a new one when the language changes. */
    private static MainView view;
    private static final java.util.concurrent.atomic.AtomicBoolean crashShowing = new java.util.concurrent.atomic.AtomicBoolean();

    private Tabiya() {}

    public static void main(String[] args) {
        if (MacLauncher.relaunchedWithDockName(args)) {
            return;
        }
        System.setProperty("apple.awt.application.name", "Tabiya"); // the name in the menu bar of a Mac
        Log.init(); // only here: the process that merely waits for the relaunched one writes no log
        Log.catchUncaught(Tabiya::reportCrash);
        SwingUtilities.invokeLater(() -> start(args));
    }

    /** Tells the user about an error nothing caught - once at a time, however many errors follow one another. */
    private static void reportCrash(Throwable error) {
        if (!crashShowing.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                cz.technecium.tabiya.ui.CrashDialog.show(frame, error);
            } catch (Throwable e) {
                // The dialog itself failed. Nothing more to do: letting this out would report it as
                // the next crash, and that one's dialog would fail the same way.
                org.slf4j.LoggerFactory.getLogger(Tabiya.class).error("The error could not be shown to the user", e);
            } finally {
                crashShowing.set(false);
            }
        });
    }

    private static void start(String[] args) {
        Theme.apply(Theme.load());
        Texts.setLanguage(Texts.language()); // again, now that the look and feel is in place: dialog button texts
        Log.logStart(AboutDialog.version());
        // the databases of the last session again, and the one named on the command line in front
        List<Path> databases = new ArrayList<>(rememberedDatabases());
        Path chosen = args.length > 0 ? Path.of(args[0]) : lastDatabase();
        if (chosen != null && databases.stream().noneMatch(chosen::equals)) {
            databases.add(chosen);
        }
        databases.removeIf(dir -> !ChessDatabase.isDatabase(dir));
        Path database = databases.contains(chosen) ? chosen : databases.isEmpty() ? null : databases.get(0);
        Splash splash = showSplash(database);
        long shown = System.currentTimeMillis();
        // in a later event, so that the splash screen is on the screen before the work starts
        SwingUtilities.invokeLater(() -> {
            buildWindow(databases, database);
            int rest = splash == null ? 0 : (int) Math.max(0, SPLASH_MILLIS - (System.currentTimeMillis() - shown));
            Timer timer = new Timer(rest, e -> {
                if (splash != null) {
                    splash.close();
                }
                frame.setVisible(true);
                view.focusBoard(); // otherwise the search field takes the focus and with it the arrow keys
            });
            timer.setRepeats(false);
            timer.start();
        });
    }

    private static Splash showSplash(Path database) {
        try {
            String status = database == null ? t("splash.starting") : t("splash.opening", database.getFileName());
            return Splash.show(status, AboutDialog.version());
        } catch (RuntimeException e) {
            return null; // the application starts without it just as well
        }
    }

    private static void buildWindow(List<Path> databases, Path chosen) {
        frame = new JFrame("Tabiya");
        frame.setIconImages(AppIcon.images());
        try {
            java.awt.Taskbar.getTaskbar().setIconImage(AppIcon.image(512)); // the Dock on a Mac
        } catch (RuntimeException e) {
            // this platform takes the icon from the window
        }
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (view.confirmLeavingGame()) {
                    quit();
                    frame.dispose();
                    System.exit(0);
                }
            }
        });
        try {
            // Cmd+Q on a Mac must ask about unsaved changes just like closing the window does
            java.awt.Desktop.getDesktop().setQuitHandler((event, response) -> {
                if (view.confirmLeavingGame()) {
                    quit();
                    response.performQuit();
                } else {
                    response.cancelQuit();
                }
            });
        } catch (RuntimeException e) {
            // not a platform with an application menu
        }
        try {
            // "About Tabiya" in the application menu of a Mac
            java.awt.Desktop.getDesktop().setAboutHandler(event -> AboutDialog.show(frame));
        } catch (RuntimeException e) {
            // not a platform with an application menu; the ribbon has the button
        }
        frame.setSize(1280, 900);
        frame.setLocationRelativeTo(null);
        showView(databases, chosen, null, -1);
    }

    /**
     * Builds the window's content (in the current language) with the given databases open, the tab of
     * {@code chosen} in front and - if {@code gameId} is not negative - that game of {@code gameDatabase} loaded.
     */
    private static void showView(List<Path> databases, Path chosen, Path gameDatabase, int gameId) {
        MainView fresh = new MainView();
        fresh.onTitle(frame::setTitle);
        fresh.onLanguageChange(Tabiya::rebuild);
        view = fresh;
        frame.setContentPane(fresh);
        frame.revalidate();
        for (Path database : databases) {
            fresh.openDatabase(database);
        }
        if (gameId >= 0 && gameDatabase != null && fresh.select(gameDatabase)) {
            fresh.openGame(gameId);
        }
        if (chosen != null) {
            fresh.select(chosen);
        }
    }

    /** After a change of language: the same databases and game in a window built anew. */
    private static void rebuild() {
        List<Path> databases = view.databasePaths();
        Path chosen = view.databasePath();
        Path gameDatabase = view.gameDatabasePath();
        int gameId = view.openGameId();
        view.closeDatabase();
        view.shutdown();
        showView(databases, chosen, gameDatabase, gameId);
        view.focusBoard();
    }

    private static void quit() {
        org.slf4j.LoggerFactory.getLogger(Tabiya.class).info("Tabiya quits");
        remember(view.databasePaths(), view.databasePath());
        view.closeDatabase();
        view.shutdown();
    }

    private static List<Path> rememberedDatabases() {
        List<Path> paths = new ArrayList<>();
        try {
            String list = Preferences.userNodeForPackage(Tabiya.class).get(DATABASES, "");
            for (String line : list.split("\n")) {
                if (!line.isBlank()) {
                    paths.add(Path.of(line));
                }
            }
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
        return paths;
    }

    private static Path lastDatabase() {
        try {
            String path = Preferences.userNodeForPackage(Tabiya.class).get(LAST_DATABASE, null);
            return path == null ? null : Path.of(path);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void remember(List<Path> databases, Path chosen) {
        try {
            Preferences prefs = Preferences.userNodeForPackage(Tabiya.class);
            StringBuilder list = new StringBuilder();
            for (Path database : databases) {
                list.append(database.toAbsolutePath()).append('\n');
            }
            // a value may hold 8192 characters; with more than that the list is not kept
            if (list.length() > 0 && list.length() <= Preferences.MAX_VALUE_LENGTH) {
                prefs.put(DATABASES, list.toString());
            } else {
                prefs.remove(DATABASES);
            }
            if (chosen == null) {
                prefs.remove(LAST_DATABASE);
            } else {
                prefs.put(LAST_DATABASE, chosen.toAbsolutePath().toString());
            }
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
    }
}

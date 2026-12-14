package cz.technecium.openchessdb;

import cz.technecium.openchessdb.db.ChessDatabase;
import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.ui.AboutDialog;
import cz.technecium.openchessdb.ui.AppIcon;
import cz.technecium.openchessdb.ui.MainView;
import cz.technecium.openchessdb.ui.Splash;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Starts the OpenChessDB application. An optional argument is the database to open. */
public final class OpenChessDB {
    /** Preferences: the databases that were open (one path per line) and the one whose tab was chosen. */
    private static final String DATABASES = "databases", LAST_DATABASE = "lastDatabase";
    /** The splash screen stays at least this long, so that it does not merely flash by. */
    private static final int SPLASH_MILLIS = 1200;

    private static JFrame frame;
    /** Where the main window is while it is not maximized: what is remembered for the next start. */
    private static java.awt.Rectangle normalBounds;
    /** Where it was before that: the place to remember if the latest one turns out to be that of the maximized window. */
    private static java.awt.Rectangle earlierBounds;
    /** The window's content; replaced by a new one when the language changes. */
    private static MainView view;
    private static final java.util.concurrent.atomic.AtomicBoolean crashShowing = new java.util.concurrent.atomic.AtomicBoolean();

    private OpenChessDB() {}

    public static void main(String[] args) {
        if (MacLauncher.relaunchedWithDockName(args)) {
            return;
        }
        System.setProperty("apple.awt.application.name", "OpenChessDB"); // the name in the menu bar of a Mac
        adoptEarlierSettings();
        Log.init(); // only here: the process that merely waits for the relaunched one writes no log
        Log.catchUncaught(OpenChessDB::reportCrash);
        SwingUtilities.invokeLater(() -> start(args));
    }

    /**
     * The application used to have another name, and its settings - language, theme, engines, the
     * databases that were open - are kept under that name. The first start under the new name takes
     * them over; the old ones stay where they are.
     */
    static void adoptEarlierSettings() {
        try {
            Preferences root = Preferences.userRoot();
            String earlier = "cz/technecium/" + "tab" + "iya";
            Preferences mine = Preferences.userNodeForPackage(OpenChessDB.class);
            if (mine.keys().length > 0 || !root.nodeExists(earlier)) {
                return;
            }
            Preferences old = root.node(earlier);
            for (String key : old.keys()) {
                String value = old.get(key, null);
                if (value != null) {
                    mine.put(key, value);
                }
            }
            mine.flush();
        } catch (java.util.prefs.BackingStoreException | RuntimeException e) {
            // preferences are a convenience only
        }
    }

    /** Tells the user about an error nothing caught - once at a time, however many errors follow one another. */
    private static void reportCrash(Throwable error) {
        if (!crashShowing.compareAndSet(false, true)) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            try {
                cz.technecium.openchessdb.ui.CrashDialog.show(frame, error);
            } catch (Throwable e) {
                // The dialog itself failed. Nothing more to do: letting this out would report it as
                // the next crash, and that one's dialog would fail the same way.
                org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).error("The error could not be shown to the user", e);
            } finally {
                crashShowing.set(false);
            }
        });
    }

    private static void start(String[] args) {
        FontSize.apply(FontSize.load());
        Theme.apply(Theme.load());
        Texts.setLanguage(Texts.language()); // again, now that the look and feel is in place: dialog button texts
        Texts.setFigurines(Texts.loadFigurines());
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
            // the games of the last session again, in their tabs and multiboards
            view.reopen(OpenGames.remembered());
            if (database != null) {
                view.select(database); // opening the games went through their databases
            }
            int rest = splash == null ? 0 : (int) Math.max(0, SPLASH_MILLIS - (System.currentTimeMillis() - shown));
            Timer timer = new Timer(rest, e -> {
                if (splash != null) {
                    splash.close();
                }
                frame.setVisible(true);
                view.focusBoard(); // otherwise the search field takes the focus and with it the arrow keys
                view.checkForUpdate(false);
                view.updateSources(true);
                // and while the application runs: a source downloaded once a day becomes due in a long session too
                new Timer(30 * 60 * 1000, tick -> view.updateSources(false)).start();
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
        frame = new JFrame("OpenChessDB");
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
            // "About OpenChessDB" in the application menu of a Mac
            java.awt.Desktop.getDesktop().setAboutHandler(event -> AboutDialog.show(frame));
        } catch (RuntimeException e) {
            // not a platform with an application menu; the ribbon has the button
        }
        placeWindow();
        showView(databases, chosen);
    }

    /**
     * Builds the window's content (in the current language) with the given databases open and the tab of
     * {@code chosen} in front.
     */
    private static void showView(List<Path> databases, Path chosen) {
        MainView fresh = new MainView();
        fresh.onTitle(frame::setTitle);
        fresh.onLanguageChange(OpenChessDB::rebuild);
        view = fresh;
        frame.setContentPane(fresh);
        frame.revalidate();
        for (Path database : databases) {
            fresh.openDatabase(database);
        }
        if (chosen != null) {
            fresh.select(chosen);
        }
    }

    /** After a change of language: the same databases and game in a window built anew. */
    private static void rebuild() {
        List<Path> databases = view.databasePaths();
        Path chosen = view.databasePath();
        var games = view.openGames(); // every saved game that is open, in its tab or its window
        List<Path> inWindows = databases.stream().filter(view::isDetached).toList();
        var updates = view.pendingUpdates(); // the downloads the application had started or planned by itself go on
        view.closeDatabase();
        view.shutdown();
        showView(databases, chosen);
        view.reopen(games);
        for (Path database : inWindows) {
            view.detach(database); // the game lists that had windows of their own have them again
        }
        if (chosen != null) {
            view.select(chosen);
        }
        view.focusBoard();
        view.queueUpdates(updates);
    }

    /** Puts the main window where it was when the application was left, or - the first time - in the middle of the screen. */
    private static void placeWindow() {
        WindowPlace place = WindowPlace.remembered();
        java.awt.Rectangle bounds = null;
        if (place != null) {
            List<java.awt.Rectangle> screens = new ArrayList<>();
            try {
                for (java.awt.GraphicsDevice screen : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                    // what of the screen is free: without the taskbar, the Dock and the menu bar
                    java.awt.GraphicsConfiguration configuration = screen.getDefaultConfiguration();
                    java.awt.Rectangle free = configuration.getBounds();
                    java.awt.Insets taken = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(configuration);
                    screens.add(new java.awt.Rectangle(free.x + taken.left, free.y + taken.top,
                            free.width - taken.left - taken.right, free.height - taken.top - taken.bottom));
                }
            } catch (RuntimeException e) {
                // no screens to ask about: the window is placed anew
            }
            bounds = WindowPlace.fit(place.bounds(), screens);
        }
        if (bounds != null) {
            frame.setBounds(bounds);
        } else {
            frame.setSize(1280, 900);
            frame.setLocationRelativeTo(null);
        }
        normalBounds = frame.getBounds();
        if (place != null && place.maximized()) {
            frame.setExtendedState(JFrame.MAXIMIZED_BOTH);
        }
        frame.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentMoved(java.awt.event.ComponentEvent e) {
                noteBounds();
            }

            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                noteBounds();
            }
        });
    }

    /** Notes where the window is, unless it is maximized or minimized: then its place is that of before. */
    private static void noteBounds() {
        // later: where maximizing is told by the new size first, the state is the new one by then
        SwingUtilities.invokeLater(() -> {
            if (frame.getExtendedState() == JFrame.NORMAL && frame.isShowing() && !frame.getBounds().equals(normalBounds)) {
                earlierBounds = normalBounds;
                normalBounds = frame.getBounds();
            }
        });
    }

    private static void quit() {
        org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("OpenChessDB quits");
        if (normalBounds != null) {
            boolean maximized = (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
            // where maximizing is told by the new size before the new state, that size was noted as the usual one
            boolean mistaken = maximized && earlierBounds != null && normalBounds.equals(frame.getBounds());
            new WindowPlace(mistaken ? earlierBounds : normalBounds, maximized).remember();
        }
        remember(view.databasePaths(), view.databasePath());
        OpenGames.remember(view.openGames());
        view.closeDatabase();
        view.shutdown();
    }

    private static List<Path> rememberedDatabases() {
        List<Path> paths = new ArrayList<>();
        try {
            String list = Preferences.userNodeForPackage(OpenChessDB.class).get(DATABASES, "");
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
            String path = Preferences.userNodeForPackage(OpenChessDB.class).get(LAST_DATABASE, null);
            return path == null ? null : Path.of(path);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void remember(List<Path> databases, Path chosen) {
        try {
            Preferences prefs = Preferences.userNodeForPackage(OpenChessDB.class);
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

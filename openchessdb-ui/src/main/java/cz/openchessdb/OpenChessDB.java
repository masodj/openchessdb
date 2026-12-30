package cz.openchessdb;

import cz.openchessdb.db.ChessDatabase;
import static cz.openchessdb.Texts.t;

import cz.openchessdb.ui.AboutDialog;
import cz.openchessdb.ui.AppIcon;
import cz.openchessdb.ui.MainView;
import cz.openchessdb.ui.Splash;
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
    /** Preferences: the opening books of the opening tree, a line for each, the one shown marked. */
    private static final String BOOKS = "openingBooks";

    /** A list of lines as preferences can hold it: without the lines that are too many. */
    private static String cut(String lines) {
        String text = lines;
        while (text.length() > Preferences.MAX_VALUE_LENGTH) {
            text = text.substring(0, text.lastIndexOf('\n', text.length() - 2) + 1);
        }
        return text;
    }
    /** The splash screen stays at least this long, so that it does not merely flash by. */
    private static final int SPLASH_MILLIS = 1200;

    private static JFrame frame;
    /** Where the main window is while it is not maximized: what is remembered for the next start. */
    private static java.awt.Rectangle normalBounds;
    /** The place of the window that was written to the preferences last. */
    private static WindowPlace placeRemembered;
    /** Whether the window was over the whole screen when the application was left, and is to be so again once it shows. */
    private static boolean fullScreenWanted;
    /**
     * While the window is over the whole screen as it was when the application was left: the
     * bounds it gets once that is left. Until then it has the size of its screen - see
     * {@link #placeWindow} - which is not a size to note or to come back to.
     */
    private static java.awt.Rectangle afterFullScreen;
    /** Looks at the place of the window once more, a while after the last word of it. */
    private static Timer atRest;
    /** What {@link #logPlace} wrote last. */
    private static String placeLogged;
    /** Where the window was put before it was shown, if that was a remembered place of an ordinary window. */
    private static java.awt.Rectangle placedBounds;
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
        Portable.init(); // before the first setting is read
        adoptEarlierSettings();
        Log.init(); // only here: the process that merely waits for the relaunched one writes no log
        Log.catchUncaught(OpenChessDB::reportCrash);
        Portable.report(org.slf4j.LoggerFactory.getLogger(Portable.class));
        SwingUtilities.invokeLater(() -> start(args));
    }

    /**
     * The settings - language, theme, engines, the databases that were open - used to be kept
     * elsewhere: the packages of the application had another name, and before that the application
     * itself had. The first start that finds none where they are kept now takes them over from the
     * latest of those places; the old ones stay where they are.
     */
    /** Where the settings are kept. */
    static final String SETTINGS = "cz/openchessdb";
    /** Where they were kept before, the latest first; named only here, to take them over. */
    static final List<String> EARLIER_SETTINGS = List.of("cz/technecium/openchessdb", "cz/technecium/tabiya");

    static void adoptEarlierSettings() {
        try {
            Preferences root = Preferences.userRoot();
            Preferences mine = Preferences.userNodeForPackage(OpenChessDB.class);
            if (mine.keys().length > 0) {
                return;
            }
            for (String earlier : EARLIER_SETTINGS) {
                if (!root.nodeExists(earlier)) {
                    continue;
                }
                Preferences old = root.node(earlier);
                for (String key : old.keys()) {
                    String value = old.get(key, null);
                    if (value != null) {
                        mine.put(key, value);
                    }
                }
                mine.flush();
                return;
            }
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
                cz.openchessdb.ui.CrashDialog.show(frame, error);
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
        Path named = args.length > 0 ? Path.of(args[0]) : null;
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            // once: the databases open elsewhere can come into the folder of the portable program
            named = PortableDatabases.offer(databases, named);
        }
        Path chosen = named != null ? named : lastDatabase();
        if (chosen != null && databases.stream().noneMatch(chosen::equals)) {
            databases.add(chosen);
        }
        databases.removeIf(dir -> !ChessDatabase.isDatabase(dir));
        Path database = databases.contains(chosen) ? chosen : databases.isEmpty() ? null : databases.get(0);
        Splash splash = showSplash(database);
        long shown = System.currentTimeMillis();
        // in a later event, so that the splash screen is on the screen before the work starts
        SwingUtilities.invokeLater(() -> {
            try {
                cz.openchessdb.ui.MainView.books(Preferences.userNodeForPackage(OpenChessDB.class).get(BOOKS, ""));
            } catch (RuntimeException e) {
                // preferences are a convenience only
            }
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
                logPlace("shown,");
                // not where it was put: nobody has had the time to move it, so that was the system - once now, once a moment later
                SwingUtilities.invokeLater(OpenChessDB::putBack);
                Timer again = new Timer(400, tick -> putBack());
                again.setRepeats(false);
                again.start();
                if (fullScreenWanted) {
                    SwingUtilities.invokeLater(OpenChessDB::enterFullScreen); // only a window that shows can be asked to
                }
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
        var rounds = view.followedRounds(); // the broadcasts that are followed are followed again: their games come anew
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
        view.followRounds(rounds);
    }

    /** Puts the main window where it was when the application was left, or - the first time - in the middle of the screen. */
    private static void placeWindow() {
        WindowPlace place = WindowPlace.remembered();
        java.awt.Rectangle bounds = null;
        java.awt.Rectangle whole = null; // the screen of a window that was over the whole of it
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
            if (bounds != null && place.fullScreen() && fullScreenKnown()) {
                // the screen most of the window is on: it may hang over an edge of it
                long most = 0;
                for (java.awt.Rectangle screen : screens) {
                    java.awt.Rectangle seen = screen.intersection(bounds);
                    long area = seen.isEmpty() ? 0 : (long) seen.width * seen.height;
                    if (area > most) {
                        most = area;
                        whole = screen;
                    }
                }
            }
        }
        if (bounds != null) {
            frame.setBounds(bounds);
            placedBounds = place.maximized() ? null : bounds;
        } else {
            frame.setSize(1280, 900);
            frame.setLocationRelativeTo(null);
        }
        normalBounds = frame.getBounds();
        if (whole != null) {
            // A Mac lets a window go over the whole screen only once it shows, and animates the way
            // there. From the size of the screen that is a small step; from the size the window had
            // before, it is a small window that jumps to a large one.
            afterFullScreen = normalBounds;
            frame.setBounds(whole);
        }
        org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("Window: remembered {}, placed at {}",
                place == null ? "nothing" : place.text(), bounds == null ? "the middle of the screen" : new WindowPlace(bounds, false).text());
        fullScreenWanted = whole != null;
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
        frame.addWindowStateListener(e -> SwingUtilities.invokeLater(OpenChessDB::rememberPlace)); // maximized, or not any more
    }

    /** Notes where the window is, unless it is maximized or minimized: then its place is that of before. */
    private static void noteBounds() {
        // later: where maximizing is told by the new size first, the state is the new one by then
        SwingUtilities.invokeLater(OpenChessDB::rememberPlace);
        // And once more when the window is at rest. A Mac tells of the size a window gets back on
        // leaving the whole screen while it still calls it a window over the whole screen: that
        // size was not noted, and nothing tells of it again.
        if (atRest == null) {
            atRest = new Timer(1500, e -> {
                rememberPlace();
                logPlace("at rest");
            });
            atRest.setRepeats(false);
        }
        atRest.restart();
    }

    /** Puts the window that has just been shown where it was placed, if showing it took it elsewhere. */
    private static void putBack() {
        java.awt.Rectangle placed = fullScreenWanted ? null : placedBounds;
        if (placed == null || frame.getExtendedState() != JFrame.NORMAL || fullScreen() || frame.getBounds().equals(placed)) {
            return;
        }
        logPlace("after showing");
        org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("Window: put back to {}", new WindowPlace(placed, false).text());
        frame.setBounds(placed);
    }

    /** Writes into the log where the window is, if that is not where the log has it: what moved it and when is told by the lines around. */
    private static void logPlace(String when) {
        java.awt.Rectangle now = frame.getBounds();
        String place = now.x + "," + now.y + "," + now.width + "," + now.height + ", state " + frame.getExtendedState()
                + ", over the whole screen: " + fullScreen();
        if (!place.equals(placeLogged)) {
            placeLogged = place;
            org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("Window: {} it is at {}", when, place);
        }
    }

    /**
     * Remembers where the window is. That is done as its place changes and not only when the
     * application is left: one that is stopped from outside - the stop button of an IDE, a signal -
     * is not asked to quit, and would come back where it was the time before.
     */
    private static void rememberPlace() {
        if (normalBounds == null || !frame.isShowing()) {
            return;
        }
        boolean fullScreen = fullScreen() || afterFullScreen != null; // on its way there, or just back
        // the place of the window as it is now, unless it is maximized, minimized or over the whole screen:
        // then its place is that of before
        if (!fullScreen && frame.getExtendedState() == JFrame.NORMAL && !frame.getBounds().equals(normalBounds)) {
            earlierBounds = normalBounds;
            normalBounds = frame.getBounds();
        }
        boolean maximized = !fullScreen && (frame.getExtendedState() & JFrame.MAXIMIZED_BOTH) == JFrame.MAXIMIZED_BOTH;
        // where maximizing is told by the new size before the new state, that size was noted as the usual one
        boolean mistaken = (maximized || fullScreen) && earlierBounds != null && normalBounds.equals(frame.getBounds());
        WindowPlace place = new WindowPlace(mistaken ? earlierBounds : normalBounds, maximized, fullScreen);
        if (!place.equals(placeRemembered)) {
            place.remember();
            placeRemembered = place;
        }
    }

    /**
     * Whether the window is over the whole screen, as the green button of a Mac makes it: a state
     * of its own there, which Java does not call maximized - and the size of the screen is not the
     * size to come back to.
     */
    private static boolean fullScreen() {
        try {
            return System.getProperty("os.name", "").toLowerCase().contains("mac") && frame != null && frame.isDisplayable()
                    && com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded()
                    && com.formdev.flatlaf.ui.FlatNativeMacLibrary.isWindowFullScreen(frame);
        } catch (LinkageError | RuntimeException e) {
            return false; // not to be told: the window is taken for an ordinary one
        }
    }

    /** Whether {@link #fullScreen} can tell at all, and the window can be put over the whole screen. */
    private static boolean fullScreenKnown() {
        try {
            return System.getProperty("os.name", "").toLowerCase().contains("mac") && com.formdev.flatlaf.ui.FlatNativeMacLibrary.isLoaded();
        } catch (LinkageError | RuntimeException e) {
            return false;
        }
    }

    /**
     * Puts the window, which shows by now in the size of its screen, over the whole screen, and
     * watches for that being left: the window then gets the size it had before - the system would
     * leave it as large as the screen.
     */
    private static void enterFullScreen() {
        java.awt.Rectangle large = frame.getBounds();
        askForFullScreen();
        boolean[] reached = {false};
        int[] out = {0};
        Timer watch = new Timer(500, null);
        watch.addActionListener(e -> {
            if (afterFullScreen == null || !frame.isDisplayable()) {
                watch.stop();
                return;
            }
            if (fullScreen()) {
                reached[0] = true;
                out[0] = 0;
                return;
            }
            // the way out is animated: not before it is over; and a window that never got there is given up after a while
            if (++out[0] < (reached[0] ? 3 : 20)) {
                // The system does not always do as it is asked right after the window shows - seen on a
                // second screen, where the window stayed as it was. Asked again once a first way there
                // would be over, and once more later.
                if (!reached[0] && (out[0] == 3 || out[0] == 8)) {
                    frame.toFront();
                    askForFullScreen();
                }
                return;
            }
            watch.stop();
            java.awt.Rectangle before = afterFullScreen;
            afterFullScreen = null;
            // also from what the system calls maximized: a window of the size of its screen is that to it;
            // not if the user gave it another size meanwhile
            if ((frame.getExtendedState() & JFrame.ICONIFIED) == 0 && frame.getBounds().equals(large)) {
                frame.setBounds(before);
            }
            noteBounds();
        });
        watch.start();
    }

    private static void askForFullScreen() {
        try {
            if (!fullScreen()) {
                boolean asked = com.formdev.flatlaf.ui.FlatNativeMacLibrary.toggleWindowFullScreen(frame);
                org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("Window: asked to go over the whole screen: {}", asked);
            }
        } catch (LinkageError | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).warn("The window did not go over the whole screen", e);
        }
    }

    private static void quit() {
        org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("OpenChessDB quits");
        rememberPlace();
        java.awt.Rectangle now = frame.getBounds();
        org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).info("Window: left at {}; it is at {},{},{},{}, state {}, over the whole screen: {}",
                placeRemembered == null ? "nothing" : placeRemembered.text(), now.x, now.y, now.width, now.height,
                frame.getExtendedState(), fullScreen());
        remember(view.databasePaths(), view.databasePath());
        OpenGames.remember(view.openGames());
        try {
            Preferences.userNodeForPackage(OpenChessDB.class).put(BOOKS, cut(cz.openchessdb.ui.MainView.books()));
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
        try {
            Preferences.userNodeForPackage(OpenChessDB.class).flush(); // now, and not when the Java machine gets to it on its way out
        } catch (java.util.prefs.BackingStoreException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(OpenChessDB.class).warn("The settings were not written", e);
        }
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

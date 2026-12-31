package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import cz.openchessdb.Theme;
import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.source.GameSource;
import cz.openchessdb.source.SourceDownload;
import cz.openchessdb.source.SourceList;
import cz.openchessdb.source.UpdateCheck;
import cz.openchessdb.db.Game;
import cz.openchessdb.db.GameFilter;
import cz.openchessdb.db.ImportListener;
import cz.openchessdb.db.ImportResult;
import cz.openchessdb.db.InvalidGameException;
import cz.openchessdb.analysis.Duplicates;
import cz.openchessdb.analysis.Annotator;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileFilter;
import javax.swing.text.JTextComponent;

/**
 * The whole content of the main window and the logic behind it: the open databases (one tab each),
 * the games being edited (one {@link GamePane} each, in a tab or in a window of its own), and the
 * actions on them. A game stays where it is when another database's tab is chosen; it belongs to
 * the database it was loaded from or first saved into. The window frame only hosts all this.
 */
public final class MainView extends JPanel {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MainView.class);
    /** One tab per open database; each tab's component is the {@link DatabaseTab#games} of its entry in {@link #open}. */
    private final JTabbedPane databases = new JTabbedPane();
    private final List<DatabaseTab> open = new ArrayList<>();
    private final CardLayout listCards = new CardLayout();
    private final JPanel listArea = new JPanel(listCards);
    private final JLabel status = new JLabel(t("status.noDatabase"));
    /** Says that a lesson is on, in the bar at the bottom. */
    private final JLabel lessonBadge = new JLabel();
    /** At the right of the status bar while a newer version is known of: a click opens the page to get it from. */
    private final JLabel updateLink = new JLabel();
    /** The newer version found, if any; it outlives the view, which is built anew when the language changes. */
    private static UpdateCheck.Release newer;
    /** The view that is showing: the one to tell of a newer version, also if another one asked. */
    private static MainView showing;
    private Consumer<String> titleListener = title -> {};
    private Runnable languageListener = () -> {};

    /** What the games ask of this window. */
    /** The lesson that is on, as its trainer or as one who follows; null if there is none. */
    private LessonSession lesson;

    LessonSession lesson() {
        return lesson;
    }

    private static java.util.prefs.Preferences lessonPrefs() {
        return java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
    }

    /** Where the service of the lessons is: what the settings say, the one of OpenChessDB otherwise. */
    static String lessonService() {
        String service = lessonPrefs().get("lesson.server", "").strip();
        return service.isEmpty() ? cz.openchessdb.source.Lesson.SERVICE : service;
    }

    /** Sets where the service of the lessons is; an empty address, or one that is none, means the one of OpenChessDB. */
    static void setLessonService(String address) {
        String service = address == null ? "" : address.strip();
        if (!service.matches("(?i)https?://[^\\s?#]+") || service.equals(cz.openchessdb.source.Lesson.SERVICE)) {
            lessonPrefs().remove("lesson.server");
        } else {
            lessonPrefs().put("lesson.server", service.endsWith("/") ? service : service + "/");
        }
    }

    private final LessonSession.Outside lessonOutside = new LessonSession.Outside() {
        @Override
        public void openPage(String address, String what, String title) {
            MainView.this.openPage(address, what, title);
        }

        @Override
        public void status(String message) {
            status.setText(message);
        }

        @Override
        public void changed() {
            showLesson();
        }

        @Override
        public void lessonOver(LessonSession which, String message) {
            if (lesson == which) {
                lesson = null;
            }
            showLesson();
            nameGame(which.pane);
            status.setText(message);
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                JOptionPane.showMessageDialog(window(), message, t("action.lesson"), JOptionPane.INFORMATION_MESSAGE);
            }
        }
    };

    /** What the button of the lessons offers: to begin one or join one, or - in one - its link, its video and its end. */
    private JPopupMenu lessonMenu() {
        JPopupMenu menu = new JPopupMenu();
        if (lesson == null) {
            menu.add(item(t("lesson.start"), this::askAndStartLesson));
            menu.add(item(t("lesson.join"), this::askAndJoinLesson));
        } else {
            if (canShowInLesson(game())) {
                menu.add(item(t("lesson.here"), () -> showInLesson(game())));
            }
            menu.add(item(t("lesson.copy"), lesson::copyLink));
            menu.add(item(t("lesson.video"), lesson::openVideo));
            menu.addSeparator();
            menu.add(item(lesson.trainer ? t("lesson.end") : t("lesson.leave"), this::endLesson));
        }
        return menu;
    }

    private void askAndStartLesson() {
        javax.swing.JTextField name = new javax.swing.JTextField(lessonPrefs().get("lesson.name", ""), 20);
        javax.swing.JTextField service = new javax.swing.JTextField(lessonService(), 28);
        if (JOptionPane.showConfirmDialog(window(), new Object[] {t("lesson.start.about"), t("lesson.name"), name, t("lesson.service"), service},
                t("lesson.start"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            lessonPrefs().put("lesson.name", name.getText().strip());
            setLessonService(service.getText());
            startLesson(name.getText());
        }
    }

    private void askAndJoinLesson() {
        javax.swing.JTextField code = new javax.swing.JTextField(10), name = new javax.swing.JTextField(lessonPrefs().get("lesson.name", ""), 20);
        javax.swing.JTextField service = new javax.swing.JTextField(lessonService(), 28);
        if (JOptionPane.showConfirmDialog(window(), new Object[] {t("lesson.code"), code, t("lesson.name"), name, t("lesson.service"), service},
                t("lesson.join"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION && !code.getText().isBlank()) {
            lessonPrefs().put("lesson.name", name.getText().strip());
            // a link may have been pasted in place of the code: the code is what follows its question mark,
            // and the service is what stands before it
            String text = code.getText().strip();
            if (text.matches("(?i)https?://.+\\?.+")) {
                service.setText(text.substring(0, text.lastIndexOf('?')));
            }
            setLessonService(service.getText());
            joinLesson(text.substring(text.lastIndexOf('?') + 1), name.getText());
        }
    }

    /** Begins a lesson about the game in front, as its trainer. */
    LessonSession startLesson(String name) {
        if (lesson == null) {
            lesson = LessonSession.lead(lessonOutside, game(), lessonService(), name);
        }
        return lesson;
    }

    /** Joins the lesson with the code: its game comes into a tab of its own. */
    LessonSession joinLesson(String code, String name) {
        if (lesson == null) {
            lesson = LessonSession.join(lessonOutside, newGameTab(), lessonService(), code, name);
        }
        return lesson;
    }

    /**
     * Shows that a lesson is on, wherever one is in the program: a badge in the bar at the bottom,
     * which leads to the game of the lesson, and a mark on the tab of that game.
     */
    private void showLesson() {
        boolean live = lesson != null && lesson.live();
        lessonBadge.setVisible(live);
        for (MultiBoard several : multiboards()) {
            several.lessonAt(live && lesson.pane.multiboard == several ? lesson.pane : null);
        }
        if (live) {
            // what waits for the one of the lesson: hands that are up, for the trainer, and what was said unseen
            int hands = lesson.trainer ? lesson.hands() : 0, unread = lesson.unread();
            lessonBadge.setText((lesson.trainer ? t("lesson.badge.trainer", lesson.code(), lesson.count())
                    : t("lesson.badge", lesson.code(), lesson.count()))
                    + (hands > 0 ? " \u00b7 " + t("lesson.badge.hands", hands) : "")
                    + (unread > 0 ? " \u00b7 " + t("lesson.badge.unread", unread) : ""));
            lessonBadge.setBackground(new java.awt.Color(hands > 0 || unread > 0 ? 0xB3261E : 0xC8571B));
            nameGame(lesson.pane);
        }
    }

    /** What the badge of the lesson says; empty when no lesson is on. */
    String lessonBadge() {
        return lessonBadge.isVisible() ? lessonBadge.getText() : "";
    }

    /** Whether the trainer of the lesson that is on could go on with the game: it is another than the lesson's. */
    private boolean canShowInLesson(GamePane pane) {
        return lesson != null && lesson.trainer && lesson.live() && pane != null && pane != lesson.pane;
    }

    /** The trainer goes on with another game, made ready in a tab of its own: the lesson is about it from now on. */
    void showInLesson(GamePane pane) {
        if (canShowInLesson(pane)) {
            GamePane before = lesson.pane;
            lesson.moveTo(pane);
            nameGame(before);
            showLesson();
            status.setText(t("lesson.here.done", pane.title()));
        }
    }

    /** A game went from one pane into another - into a multiboard, or out of one: a lesson about it stays with it. */
    private void lessonGoesWith(GamePane from, GamePane to) {
        if (lesson != null && lesson.pane == from) {
            lesson.rehome(to);
            SwingUtilities.invokeLater(this::showLesson); // when the game has its new place
        }
    }

    /** Ends the lesson, for everybody if this is its trainer; one who follows leaves it. */
    void endLesson() {
        if (lesson != null) {
            LessonSession ending = lesson;
            lesson = null;
            ending.end();
            showLesson();
            nameGame(ending.pane);
            status.setText(ending.trainer ? t("lesson.ended") : t("lesson.left"));
        }
    }

    /** Keeps the divider between the games and the list where the user put it. */
    SplitMemory listSplit;

    private final GamePane.Host host = new GamePane.Host() {
        @Override
        public void boardSplitMoved(GamePane moved) {
            for (GamePane other : games) {
                if (other != moved && other.boardSplit != null) {
                    other.boardSplit.place();
                }
            }
        }

        @Override
        public void panesChanged(GamePane changed) {
            // those that show now - in a window of their own, among the boards of a multiboard; the others follow when they are shown
            for (GamePane other : games) {
                if (other != changed && other.inSight()) {
                    other.arrangePanes();
                }
            }
        }

        @Override
        public Window windowOf(GamePane pane) {
            return pane.window != null ? pane.window : window();
        }

        @Override
        public void error(GamePane pane, String what, Throwable e) {
            MainView.this.error(windowOf(pane), what, e);
        }

        private final long[] treePause = new long[1], tablebasePause = new long[1];

        @Override
        public long[] serverPause(boolean tablebase) {
            return tablebase ? tablebasePause : treePause;
        }

        @Override
        public ChessDatabase referenceDatabase() {
            return reference == null ? null : reference.db;
        }

        @Override
        public void chooseReference(java.awt.Component below) {
            javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
            for (DatabaseTab tab : open) {
                menu.add(new javax.swing.JMenuItem(tab.name())).addActionListener(e -> setReference(tab, true));
            }
            if (!open.isEmpty()) {
                menu.addSeparator();
            }
            // one that is not open yet: opened, and the main one if it is the one that came
            menu.add(new javax.swing.JMenuItem(t("reference.choose.open"))).addActionListener(e -> {
                // the one that came, or the one that was open already and is in front now
                DatabaseTab was = activeTab();
                List<DatabaseTab> before = List.copyOf(open);
                openDatabase();
                DatabaseTab now = activeTab();
                if (now != null && (now != was || !before.contains(now))) {
                    setReference(now, true);
                }
            });
            menu.show(below, 0, below.getHeight());
        }

        @Override
        public String referenceName() {
            return reference == null ? null : reference.name();
        }

        @Override
        public boolean nextGame(GamePane pane) {
            if (pane.multiboard != null) {
                // in a multiboard the game beside it is the next one: that board takes the playing over, from its first move
                List<GamePane> boards = pane.multiboard.members();
                int at = boards.indexOf(pane);
                if (at >= 0 && at + 1 < boards.size()) {
                    GamePane next = boards.get(at + 1);
                    pane.stopAutoplay();
                    if (pane == game()) {
                        choose(next);
                    }
                    if (!next.autoplaying() && next.tree.root().next() != null) {
                        next.goToStart();
                        next.toggleAutoplay();
                    }
                }
                return false; // this board has played its game
            }
            if (pane != game() || pane.dirty) {
                return false; // only the game in front goes through the list, and never over what was not saved
            }
            int before = pane.gameId;
            MainView.this.nextGame();
            return game() == pane && pane.gameId != before;
        }

        @Override
        public void status(String message) {
            if (message == null) {
                showStatus();
            } else {
                status.setText(message);
            }
        }

        @Override
        public boolean save(GamePane pane) {
            return saveGame(pane);
        }

        @Override
        public void positionShown(GamePane pane) {
            if (lesson != null) {
                lesson.changed(pane);
            }
            if (pane.multiboard != null) {
                pane.multiboard.refresh(pane); // a board of a broadcast that is not at the last move has a way back there
            }
            if (pane == game()) {
                followBoard();
            }
        }

        @Override
        public void newGame(GamePane from, GameTree game) {
            beginGame(from, game);
        }

        @Override
        public void gameChanged(GamePane pane) {
            if (lesson != null) {
                lesson.changed(pane);
            }
            pane.updateSaveState();
            nameGame(pane);
            if (!pane.dirty && following.stream().anyMatch(live -> live.behind.contains(pane))) {
                SwingUtilities.invokeLater(() -> catchUp(pane)); // what the user did was taken back: the game goes on from where it is now
            }
            if (pane == game()) {
                updateTitle();
            }
        }

        @Override
        public Map<String, java.util.function.Consumer<List<String>>> masterGameTargets(GamePane pane) {
            Map<String, java.util.function.Consumer<List<String>>> targets = new java.util.LinkedHashMap<>();
            for (DatabaseTab tab : open) {
                boolean twin = open.stream().anyMatch(o -> o != tab && o.name().equals(tab.name()));
                targets.put(twin ? tab.path().toAbsolutePath().toString() : tab.name(), ids -> pane.masterGames(ids, pgn -> {
                    if (!open.contains(tab)) {
                        return; // closed while the games were on their way
                    }
                    try {
                        ImportResult result = tab.db.importPgn(new java.io.StringReader(pgn), null);
                        reloadList(tab, true);
                        status.setText(t("paste.done", result.imported(), tab.name()));
                        if (result.rejected() > 0 || result.gamesWithTruncatedVariations() > 0) {
                            showImportResult(t("tab.tree"), t("action.copy"), result);
                        }
                    } catch (IOException | RuntimeException e) {
                        MainView.this.error(t("error.paste"), e);
                    }
                }));
            }
            return targets;
        }
    };
    /** The games being edited, in the order they were begun in; there is always at least one. */
    private final List<GamePane> games = new ArrayList<>();
    /** One tab per game that has no window of its own; the tab's component is the game. */
    private final JTabbedPane boards = new JTabbedPane() {
        private static final long serialVersionUID = 1L;

        @Override
        public void paint(java.awt.Graphics g) {
            super.paint(g);
            paintTabDrag(g); // over the tabs and over the game under them
        }
    };

    /**
     * A tab on its way to another place, as the tabs paint it until it is dropped.
     *
     * @param title  what the tab says
     * @param ghost  where the outline of the tab is: under the pointer
     * @param marker the line at the place among the tabs it would take, or null
     * @param into   the tab of the multiboard the game would go into, or null
     */
    record TabDrag(String title, java.awt.Rectangle ghost, java.awt.Rectangle marker, java.awt.Rectangle into) {}

    private TabDrag tabDrag;

    /** The tab that is being dragged, or null. */
    TabDrag tabDrag() {
        return tabDrag;
    }

    private void paintTabDrag(java.awt.Graphics g) {
        TabDrag drag = tabDrag;
        if (drag == null) {
            return;
        }
        java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
        try {
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING, java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            java.awt.Color accent = javax.swing.UIManager.getColor("TabbedPane.underlineColor");
            if (accent == null) {
                accent = new java.awt.Color(0x2675BF);
            }
            java.awt.Color tint = new java.awt.Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 50);
            if (drag.into() != null) {
                // the game goes into this multiboard
                java.awt.Rectangle r = drag.into();
                g2.setColor(tint);
                g2.fillRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, 8, 8);
                g2.setColor(accent);
                g2.setStroke(new java.awt.BasicStroke(2f));
                g2.drawRoundRect(r.x + 1, r.y + 1, r.width - 3, r.height - 3, 8, 8);
            }
            java.awt.Rectangle r = drag.ghost();
            java.awt.Color paper = boards.getBackground();
            g2.setColor(new java.awt.Color(paper.getRed(), paper.getGreen(), paper.getBlue(), 215));
            g2.fillRoundRect(r.x, r.y + 1, r.width - 1, r.height - 3, 8, 8);
            g2.setColor(tint);
            g2.fillRoundRect(r.x, r.y + 1, r.width - 1, r.height - 3, 8, 8);
            g2.setColor(accent);
            g2.setStroke(new java.awt.BasicStroke(1.5f));
            g2.drawRoundRect(r.x, r.y + 1, r.width - 1, r.height - 3, 8, 8);
            java.awt.Shape all = g2.getClip();
            g2.clipRect(r.x + 6, r.y, r.width - 12, r.height);
            g2.setColor(boards.getForeground());
            g2.setFont(boards.getFont());
            java.awt.FontMetrics fm = g2.getFontMetrics();
            g2.drawString(drag.title(), r.x + 12, r.y + (r.height - fm.getHeight()) / 2 + fm.getAscent());
            g2.setClip(all);
            if (drag.marker() != null) {
                // the tab goes here: over the outline, which is right at that place
                java.awt.Rectangle m = drag.marker();
                g2.setColor(accent);
                g2.fillRoundRect(m.x, m.y, m.width, m.height, 4, 4);
            }
        } finally {
            g2.dispose();
        }
    }
    private final CardLayout boardCards = new CardLayout();
    private final JPanel boardArea = new JPanel(boardCards);
    /** The game that commands act on: the one whose tab was chosen or whose window was worked in last. */
    private GamePane chosen;
    /** Set while the tabs of the games are changed by the program: the choice of a tab is then not the user's. */
    private boolean arrangingGames;

    /** The game that commands act on. */
    GamePane game() {
        return chosen;
    }

    /** All games that are open, in the order they were begun in. */
    List<GamePane> gamePanes() {
        return List.copyOf(games);
    }

    JTabbedPane gameTabs() {
        return boards;
    }

    /** What is among the tabs for a game: the game itself, or the multiboard it is one of. */
    private static Component tabOf(GamePane pane) {
        return pane.multiboard != null ? pane.multiboard : pane;
    }

    /** The game of the tab in front: the one there, or of the games of a multiboard the one with the focus. */
    private GamePane inFront() {
        return boards.getSelectedComponent() instanceof GamePane pane ? pane
                : boards.getSelectedComponent() instanceof MultiBoard several ? several.focused() : null;
    }

    private List<MultiBoard> multiboards() {
        return games.stream().map(g -> g.multiboard).filter(java.util.Objects::nonNull).distinct().toList();
    }

    /**
     * Opens games of the database in front side by side in one tab, a board each. Left out are
     * those that are open already - one game is not edited in two places - and those beyond
     * {@link MultiBoard#MOST}.
     */
    MultiBoard openMultiboard(int[] ids) {
        DatabaseTab tab = active();
        if (tab == null) {
            return null;
        }
        MultiBoard several = newMultiboard();
        int leftOut = 0;
        for (int id : ids) {
            if (several.members().size() >= MultiBoard.MOST || paneHolding(tab, id) != null || !addTo(several, tab, id)) {
                leftOut++;
            }
        }
        int opened = several.members().size();
        if (opened > 0) {
            chosen = null;
            choose(several.focused());
            several.focused().focusBoard();
        }
        status.setText(leftOut == 0 ? t("multiboard.opened", opened) : t("multiboard.leftOut", opened, leftOut, MultiBoard.MOST));
        return opened > 0 ? several : null;
    }

    /**
     * Adds games of the database in front to a multiboard and gives the first of them the focus.
     * Left out are, as when a multiboard is opened, the games that are open already and those
     * beyond {@link MultiBoard#MOST}.
     */
    void addToMultiboard(MultiBoard several, int[] ids) {
        DatabaseTab tab = active();
        if (tab == null || !multiboards().contains(several) || roundOf(several) != null) {
            return; // the boards of a broadcast are for its games only
        }
        GamePane first = null;
        int added = 0;
        for (int id : ids) {
            if (several.members().size() < MultiBoard.MOST && paneHolding(tab, id) == null && addTo(several, tab, id)) {
                added++;
                first = first != null ? first : several.members().get(several.members().size() - 1);
            }
        }
        if (first != null) {
            chosen = null;
            choose(first);
            first.focusBoard();
        }
        int leftOut = ids.length - added;
        status.setText(leftOut == 0 ? t("multiboard.added", several.name(), added)
                : t("multiboard.added.leftOut", several.name(), added, leftOut, MultiBoard.MOST));
    }

    /** What a right click on the tab of a game or of a multiboard offers. */
    JPopupMenu tabMenu(Component tab) {
        String shortcut = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+";
        JPopupMenu menu = new JPopupMenu();
        if (tab instanceof GamePane pane) {
            Runnable back = backToBroadcast(pane);
            if (back != null) {
                menu.add(item(t("broadcast.back"), back)); // a game of a broadcast in a tab of its own, not at its last move
            }
            if (canShowInLesson(pane)) {
                menu.add(item(t("lesson.here"), () -> showInLesson(pane)));
            }
            menu.add(item(t("game.tab.window"), () -> detachGame(pane, null)));
            // the game goes out of its tab to the boards of a multiboard that is open - but no game
            // to the boards of a broadcast, and a game of a broadcast, which has its board there, to none
            List<MultiBoard> fitting = roundOf(pane) != null ? List.of()
                    : multiboards().stream().filter(several -> roundOf(several) == null).toList();
            if (!fitting.isEmpty()) {
                javax.swing.JMenu into = new javax.swing.JMenu(t("list.multiboard.add"));
                for (MultiBoard several : fitting) {
                    JMenuItem one = item(several.label(), () -> toMultiboard(pane, several));
                    one.setEnabled(several.members().size() < MultiBoard.MOST);
                    into.add(one);
                }
                menu.add(into);
            }
            // the games that have tabs of their own, joined: this one with another, or all of them
            List<GamePane> others = games.stream().filter(g -> g != pane && g.multiboard == null && !g.detached && roundOf(g) == null).toList();
            if (!others.isEmpty() && roundOf(pane) == null) {
                javax.swing.JMenu with = new javax.swing.JMenu(t("game.tab.join"));
                for (GamePane other : others) {
                    with.add(item(other.title(), () -> joinTabs(List.of(pane, other))));
                }
                if (others.size() > 1) {
                    with.addSeparator();
                    List<GamePane> all = new ArrayList<>(List.of(pane));
                    others.stream().filter(g -> !g.untouched()).forEach(all::add); // an empty new game is no board to look at
                    with.add(item(t("game.tab.join.all"), () -> joinTabs(all)));
                }
                menu.add(with);
            }
        }
        if (tab instanceof MultiBoard several) {
            // the lesson goes on with the multiboard: with the game of it that has the focus
            GamePane front = several.focused() != null ? several.focused() : several.members().isEmpty() ? null : several.members().get(0);
            if (canShowInLesson(front) && lesson.pane.multiboard != several) {
                menu.add(item(t("lesson.here"), () -> showInLesson(front)));
            }
            menu.add(item(t("multiboard.rename"), () -> askMultiboardName(several)));
            Live live = roundOf(several);
            if (live != null && active() != null) {
                menu.add(item(t("broadcast.save", active().name()), () -> saveBroadcast(live)));
            }
        }
        menu.add(item(tab instanceof MultiBoard ? t("multiboard.close", shortcut) : t("game.tab.close.tip", shortcut),
                () -> closeTab(tab)));
        // and the other tabs: all of them, or those on one side of this one
        int index = boards.indexOfComponent(tab), count = boards.getTabCount();
        List<Component> all = java.util.stream.IntStream.range(0, count).mapToObj(boards::getComponentAt).toList();
        menu.addSeparator();
        menu.add(item(t("game.tab.closeAll"), () -> closeTabs(all)));
        JMenuItem left = item(t("game.tab.closeLeft"), () -> closeTabs(all.subList(0, Math.max(0, index))));
        left.setEnabled(index > 0);
        menu.add(left);
        JMenuItem right = item(t("game.tab.closeRight"), () -> closeTabs(all.subList(Math.min(count, index + 1), count)));
        right.setEnabled(index >= 0 && index < count - 1);
        menu.add(right);
        return menu;
    }

    /** Closes tabs one after the other, each asking about its unsaved changes; a tab that is kept ends it. */
    void closeTabs(List<Component> tabs) {
        for (Component tab : List.copyOf(tabs)) {
            if (boards.indexOfComponent(tab) < 0) {
                continue;
            }
            closeTab(tab);
            if (boards.indexOfComponent(tab) >= 0) {
                return; // the user stays with that game: the rest stay as well
            }
        }
    }

    /**
     * Moves the tab of a game or of a multiboard to another place among the tabs. The games are
     * then in the order of their tabs: that is the order they come back in when the window is
     * built anew and at the next start.
     */
    void moveTab(Component tab, int to) {
        int from = boards.indexOfComponent(tab);
        if (from < 0 || to < 0 || to >= boards.getTabCount() || from == to) {
            return;
        }
        Component selected = boards.getSelectedComponent();
        Component owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        boolean focused = owner != null && SwingUtilities.isDescendingFrom(owner, tab);
        arrangingGames = true;
        try {
            boards.remove(tab);
            boards.insertTab(titleOf(tab), null, tab, null, to);
            boards.setIconAt(to, iconOf(tab));
            boards.setToolTipTextAt(to, tab instanceof MultiBoard several && several.live() ? t("broadcast.live.tip") : null);
            boards.setSelectedComponent(selected);
        } finally {
            arrangingGames = false;
        }
        orderGamesAsTabs();
        gamesShown();
        if (focused) {
            // its board was taken out of the window with the tab and lost the keys
            GamePane pane = tab instanceof MultiBoard several ? several.focused() : (GamePane) tab;
            if (pane != null) {
                SwingUtilities.invokeLater(pane::focusBoard); // once the tab is laid out again
            }
        }
    }

    /**
     * Puts the games in the order of their tabs, and those of a multiboard in the order of its
     * boards: the order they are opened in again. A game in a window of its own keeps its place.
     */
    private void orderGamesAsTabs() {
        List<GamePane> inTabs = games.stream().filter(g -> !g.detached)
                .sorted(java.util.Comparator.<GamePane>comparingInt(g -> boards.indexOfComponent(tabOf(g)))
                        .thenComparingInt(g -> g.multiboard == null ? 0 : g.multiboard.members().indexOf(g))).toList();
        java.util.Iterator<GamePane> next = inTabs.iterator();
        for (int i = 0; i < games.size(); i++) {
            if (!games.get(i).detached) {
                games.set(i, next.next());
            }
        }
    }

    /**
     * Moves a game out of its tab into a multiboard as it is, with its changes and what can be
     * taken back: the reverse of {@link #toOwnTab}. Null if the multiboard has no room for it.
     */
    GamePane toMultiboard(GamePane pane, MultiBoard several) {
        if (pane.multiboard != null || pane.detached || !games.contains(pane) || !multiboards().contains(several)
                || several.members().size() >= MultiBoard.MOST || roundOf(pane) != null || roundOf(several) != null) {
            return null; // a game of a broadcast has its board among those of its round, and no other game goes there
        }
        GamePane member = moveInto(pane, several, -1);
        orderGamesAsTabs();
        chosen = null;
        choose(member);
        member.focusBoard();
        status.setText(t("multiboard.added", several.name(), 1));
        return member;
    }

    /**
     * Joins games that have tabs of their own into a new multiboard, which takes the place of the
     * tab of the first of them. Every game goes as it is, with its changes and what can be taken
     * back; games beyond {@link MultiBoard#MOST} keep their tabs. Null if there are not two to join.
     */
    MultiBoard joinTabs(List<GamePane> panes) {
        // a game of a broadcast goes among the boards of its round only
        List<GamePane> tabs = panes.stream().filter(g -> games.contains(g) && g.multiboard == null && !g.detached && roundOf(g) == null)
                .distinct().toList();
        if (tabs.size() < 2) {
            return null;
        }
        MultiBoard several = newMultiboard();
        int at = boards.indexOfComponent(tabs.get(0));
        GamePane first = null;
        for (GamePane pane : tabs.subList(0, Math.min(tabs.size(), MultiBoard.MOST))) {
            GamePane member = moveInto(pane, several, at);
            first = first != null ? first : member;
        }
        orderGamesAsTabs();
        chosen = null;
        choose(first);
        first.focusBoard();
        int joined = several.members().size(), leftOut = tabs.size() - joined;
        status.setText(leftOut == 0 ? t("multiboard.opened", joined) : t("multiboard.leftOut", joined, leftOut, MultiBoard.MOST));
        return several;
    }

    /** Puts a game that has a tab of its own among the boards of a multiboard, whose tab is made at that place if it has none. */
    private GamePane moveInto(GamePane pane, MultiBoard several, int at) {
        GamePane member = new GamePane(host, several);
        member.loadingGame = true; // not a new position for a list that follows the board
        try {
            member.takeOver(pane);
        } finally {
            member.loadingGame = false;
        }
        lessonGoesWith(pane, member);
        pane.shutdown();
        games.set(games.indexOf(pane), member);
        several.add(member);
        arrangingGames = true;
        try {
            boards.remove(pane);
            tabOf(several, at);
        } finally {
            arrangingGames = false;
        }
        return member;
    }

    /** Calls a multiboard as the user says; with an empty name it goes by "Multiboard" again. */
    void renameMultiboard(MultiBoard several, String name) {
        several.rename(name);
        int index = boards.indexOfComponent(several);
        if (index >= 0) {
            boards.setTitleAt(index, titleOf(several));
        }
    }

    private void askMultiboardName(MultiBoard several) {
        Object name = JOptionPane.showInputDialog(window(), t("multiboard.rename.prompt"), t("multiboard.rename"),
                JOptionPane.PLAIN_MESSAGE, null, null, several.givenName() == null ? "" : several.givenName());
        if (name != null) {
            renameMultiboard(several, name.toString());
        }
    }

    private MultiBoard newMultiboard() {
        MultiBoard several = new MultiBoard();
        java.util.Set<Integer> taken = multiboards().stream().map(MultiBoard::number).collect(java.util.stream.Collectors.toSet());
        int number = 1;
        while (taken.contains(number)) {
            number++; // the first one is "Multiboard"; one opened beside it is told from it by a number
        }
        several.setNumber(number);
        several.onGame(this::toOwnTab, this::removeFromMultiboard);
        several.onBack(this::backToBroadcast);
        return several;
    }

    /** Takes a game out of its multiboard, after asking about its unsaved changes; with its last game the multiboard goes too. */
    void removeFromMultiboard(GamePane pane) {
        if (pane.multiboard == null || !games.contains(pane)) {
            return;
        }
        if (pane.dirty) {
            choose(pane); // the question is about the game the user sees
            if (!pane.confirmLeavingGame()) {
                return;
            }
        }
        leaveMultiboard(pane, null);
    }

    /**
     * Moves a game of a multiboard into a tab of its own as it is, with its changes and what can be
     * taken back. A game of a broadcast stays among the boards of its round, and the tab gets
     * another board of it, which moves on with the game as well.
     */
    GamePane toOwnTab(GamePane pane) {
        if (pane.multiboard == null || !games.contains(pane)) {
            return null;
        }
        Live live = roundOf(pane);
        if (live != null && holds(live, pane)) {
            return besideItsRound(live, pane);
        }
        GamePane own = addGame();
        own.loadingGame = true; // not a new position for a list that follows the board
        try {
            own.takeOver(pane);
        } finally {
            own.loadingGame = false;
        }
        lessonGoesWith(pane, own);
        leaveMultiboard(pane, own);
        own.focusBoard();
        return own;
    }

    /** A game of a round in a tab of its own, as it is on its board in the multiboard - which it keeps: at the same move, with what was played there. */
    private GamePane besideItsRound(Live live, GamePane pane) {
        Game game;
        try (PgnGames once = new PgnGames()) {
            game = once.read(pane.tree.toPgn());
        }
        if (game == null) {
            return null;
        }
        GamePane own = addGame();
        own.loadingGame = true; // not a new position for a list that follows the board
        try {
            own.setGame(GameTree.of(game), -1, null);
            put(live, own);
            own.goTo(pane.place()); // the move the board is at
            if (pane.dirty) {
                own.markChanged(); // what was played or written on the board is in the tab too, and is not saved
            }
            own.board.setFlipped(pane.board.isFlipped());
        } finally {
            own.loadingGame = false;
        }
        if (live.behind.contains(pane)) {
            live.behind.add(own); // as its board, it has not all the moves that were played
        }
        live.copies.put(own, keyOf(live, pane));
        chosen = null;
        choose(own);
        nameGame(own);
        own.focusBoard();
        return own;
    }

    /** Takes the game out of its multiboard and chooses the game given, or one of those that stay. */
    private void leaveMultiboard(GamePane pane, GamePane next) {
        MultiBoard several = pane.multiboard;
        pane.shutdown();
        several.remove(pane);
        games.remove(pane);
        arrangingGames = true;
        try {
            if (several.members().isEmpty()) {
                several.shutdown();
                boards.remove(several);
            } else {
                boards.setTitleAt(boards.indexOfComponent(several), titleOf(several));
            }
        } finally {
            arrangingGames = false;
        }
        if (games.isEmpty()) {
            addGame();
        }
        chosen = null;
        choose(next != null ? next : several.focused() != null ? several.focused()
                : inFront() != null ? inFront() : games.get(games.size() - 1));
    }

    /** Loads a game into a multiboard, whose tab is made with its first game; false if the game could not be read. */
    private boolean addTo(MultiBoard several, DatabaseTab tab, int id) {
        GamePane pane = new GamePane(host, several);
        try {
            load(pane, tab, id);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Game {} of {} was not opened in the multiboard", id, tab.path(), e);
            return false;
        }
        games.add(pane);
        several.add(pane);
        arrangingGames = true;
        try {
            tabOf(several, -1);
        } finally {
            arrangingGames = false;
        }
        return true;
    }

    /** Gives a multiboard its tab, at that place among the tabs or after them all, or writes its name on the tab it has. */
    private void tabOf(MultiBoard several, int at) {
        int index = boards.indexOfComponent(several);
        if (index < 0) {
            String shortcut = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+";
            several.putClientProperty("JTabbedPane.tabCloseToolTipText", t("multiboard.close", shortcut)); // all its games go
            boards.insertTab(titleOf(several), null, several, null, at < 0 ? boards.getTabCount() : Math.min(at, boards.getTabCount()));
            index = boards.indexOfComponent(several);
        } else {
            boards.setTitleAt(index, titleOf(several));
        }
        boards.setIconAt(index, iconOf(several));
        boards.setToolTipTextAt(index, several.live() ? t("broadcast.live.tip") : null);
    }

    private GamePane addGame() {
        GamePane pane = new GamePane(host);
        games.add(pane);
        arrangingGames = true;
        try {
            boards.addTab(titleOf(pane), pane);
        } finally {
            arrangingGames = false;
        }
        return pane;
    }

    /**
     * What the tab of a game, or of several, or the window of a game says: its name, marked where
     * the lesson that is on is about it - wherever the tab is moved to.
     */
    private String titleOf(Component tab) {
        boolean inLesson = lesson != null && lesson.live()
                && (tab == lesson.pane || tab instanceof MultiBoard && tab == lesson.pane.multiboard);
        return (inLesson ? t("lesson.mark") + " " : "") + (tab instanceof MultiBoard several ? several.title() : ((GamePane) tab).title());
    }

    /** Writes the name of the game on its tab or on its window. */
    private void nameGame(GamePane pane) {
        int index = boards.indexOfComponent(tabOf(pane));
        if (index >= 0) {
            boards.setTitleAt(index, titleOf(tabOf(pane)));
            boards.setIconAt(index, iconOf(tabOf(pane)));
        }
        if (pane.multiboard != null) {
            pane.multiboard.refresh(pane);
        }
        if (pane.window != null) {
            pane.window.setTitle(titleOf(pane) + " \u2013 OpenChessDB");
        }
    }

    /** Makes the game the one that commands act on, and brings its tab to the front. */
    void choose(GamePane pane) {
        choose(pane, true);
    }

    /** @param follow whether a list that follows the board is to show the games of the position of this game at once */
    private void choose(GamePane pane, boolean follow) {
        if (pane == null || !games.contains(pane)) {
            return;
        }
        boolean other = chosen != pane;
        chosen = pane;
        // a lesson about a game of a multiboard goes with the trainer from board to board of it;
        // not while everybody is asked for a move, which is about the position of the question
        if (other && canShowInLesson(pane) && pane.multiboard != null && pane.multiboard == lesson.pane.multiboard && !lesson.asking()) {
            showInLesson(pane);
        }
        if (pane.multiboard != null) {
            pane.multiboard.focus(pane); // of the games of a multiboard, the one that is chosen has the focus
        }
        if (!pane.detached && boards.getSelectedComponent() != tabOf(pane)) {
            arrangingGames = true;
            try {
                boards.setSelectedComponent(tabOf(pane));
            } finally {
                arrangingGames = false;
            }
        }
        gamesShown();
        if (other) {
            updateTitle();
            if (follow) {
                followBoard();
            }
        }
    }

    /** Tells every game whether it can be seen and whether it is the chosen one, and shows the tabs or the note that none is left. */
    private void gamesShown() {
        // of the games of a multiboard, the one with the focus is the one that is worked with: the others are boards only
        java.util.function.Predicate<GamePane> seen = g -> g.detached || boards.getSelectedComponent() == tabOf(g)
                && (g.multiboard == null || g.multiboard.focused() == g);
        long inSight = games.stream().filter(seen).count();
        for (MultiBoard several : multiboards()) {
            several.setShowing(boards.getSelectedComponent() == several); // first the kibitzers, then the game they think about
        }
        for (GamePane g : games) {
            g.setShowing(seen.test(g));
            g.setChosen(g == chosen || inSight < 2);
        }
        boardCards.show(boardArea, boards.getTabCount() == 0 ? "windows" : "tabs");
        // a broadcast is followed for as long as its multiboard is open
        for (Live live : List.copyOf(following)) {
            // ... or one of its games has a tab or a window of its own
            if (!live.boards.isEmpty() && live.shown.values().stream().noneMatch(games::contains)
                    && live.copies.keySet().stream().noneMatch(games::contains)) {
                stopFollowing(live);
            }
        }
    }

    /**
     * A round of a broadcast of Lichess that is followed: its games side by side in a multiboard -
     * in several, if it has more games than one holds - every board moving on with its game.
     */
    final class Live {
        final String round;
        final String name;
        final PgnGames reader = new PgnGames();
        /** The multiboards of the round, in the order they were opened in; none until its first game has come. */
        final List<MultiBoard> boards = new ArrayList<>();
        /** The board of every game that is shown, by what tells the games of the round apart. */
        final Map<String, GamePane> shown = new java.util.LinkedHashMap<>();
        /** Every game of the round as it came last, as PGN: also those that have no board. */
        final Map<String, String> pgn = new java.util.LinkedHashMap<>();
        /** Games of the round opened in tabs of their own beside their boards: the pane, and which game it is. */
        final Map<GamePane, String> copies = new java.util.IdentityHashMap<>();
        /** For every pane of the round, how many games had been put into it when its game of the round was: see {@link #holds}. */
        final Map<GamePane, Integer> ours = new java.util.IdentityHashMap<>();
        /** The panes that did not get moves that were played, because they had what the user did to the game. */
        final java.util.Set<GamePane> behind = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        /** How many times in a row Lichess could not be reached before a single game came. */
        int failures;
        /** Whether the round is followed still: false once all its games are over. */
        boolean on = true;
        /** Games whose board the user closed: they are not put on a board again. */
        final java.util.Set<String> gone = new java.util.HashSet<>();
        cz.openchessdb.source.BroadcastFollower follower;

        Live(String round, String name) {
            this.round = round;
            this.name = name;
        }
    }

    /** On the tab of a multiboard whose games are being played and followed: a red dot, as on the air. */
    private static final javax.swing.Icon LIVE = new javax.swing.Icon() {
        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
            g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new java.awt.Color(0xE5484D));
            g2.fillOval(x + 1, y + 1, 9, 9);
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return 11;
        }

        @Override
        public int getIconHeight() {
            return 11;
        }
    };

    /** The mark of a tab whose games - or game - are those of a round that is followed, or null. */
    private javax.swing.Icon iconOf(Component tab) {
        boolean live = tab instanceof MultiBoard several ? several.live() : tab instanceof GamePane pane && followed(pane) != null;
        return live ? LIVE : null;
    }

    /** The round a game is followed for, wherever its board is: in a multiboard or in a tab or window of its own; null if for none. */
    private Live followed(GamePane pane) {
        for (Live live : following) {
            if (live.on && (live.shown.containsValue(pane) || live.copies.containsKey(pane)) && holds(live, pane)) {
                return live;
            }
        }
        return null;
    }

    /**
     * The round whose multiboard this is, or null. The games of a broadcast and other games are
     * not mixed: a multiboard of a round takes the games of that round only, and they go into no other.
     */
    private Live roundOf(MultiBoard several) {
        return following.stream().filter(live -> live.boards.contains(several)).findFirst().orElse(null);
    }

    /** The round a game came with, followed still or over; null for a game that is no broadcast. */
    private Live roundOf(GamePane pane) {
        // a board of the round, whatever is on it; a tab of its own as long as it has the game of the round
        return following.stream().filter(live -> live.shown.containsValue(pane) || live.copies.containsKey(pane) && holds(live, pane))
                .findFirst().orElse(null);
    }

    /**
     * Whether the pane still has the game of its round that was put there: not one that was loaded
     * into it since - a master game, a new game - and not one the user saved into a database.
     */
    private static boolean holds(Live live, GamePane pane) {
        Integer put = live.ours.get(pane);
        return put != null && put == pane.loaded() && pane.gameId < 0;
    }

    /** The game of the round was just put into the pane. */
    private static void put(Live live, GamePane pane) {
        live.ours.put(pane, pane.loaded());
    }

    /** Gives a pane of a round the moves it did not get while it had changes of the user's, now that it has none. */
    private void catchUp(GamePane pane) {
        Live live = roundOf(pane);
        if (live == null || !games.contains(pane) || pane.dirty || !live.behind.contains(pane) || !holds(live, pane)) {
            return;
        }
        Game game;
        try (PgnGames once = new PgnGames()) { // not the one of the round: that is closed when the round is over
            game = once.read(live.pgn.get(keyOf(live, pane)));
        }
        if (game != null) {
            moveOn(live, pane, game);
        }
        live.behind.remove(pane);
        nameGame(pane);
    }

    /** Which game of its round a pane shows, by what tells the games of the round apart. */
    private static String keyOf(Live live, GamePane pane) {
        String key = live.copies.get(pane);
        if (key == null) {
            for (Map.Entry<String, GamePane> shown : live.shown.entrySet()) {
                if (shown.getValue() == pane) {
                    key = shown.getKey();
                }
            }
        }
        return key;
    }

    /** Marks the tabs of a round as followed, or not any more: its multiboards, and its games that have tabs of their own. */
    private void markLive(Live live, boolean on) {
        live.on = on;
        for (MultiBoard several : live.boards) {
            several.setLive(on);
            if (boards.indexOfComponent(several) >= 0) {
                tabOf(several, -1);
            }
        }
        for (GamePane pane : live.copies.keySet()) {
            if (games.contains(pane)) {
                nameGame(pane);
            }
        }
    }

    /** A round none of whose games has come is given up when Lichess could not be reached this many times in a row. */
    static final int FAILURES_BEFORE_A_GAME = 5;

    /** How many multiboards a round gets at most: beyond that its games have no board, and are there to be saved. */
    static final int MULTIBOARDS_OF_A_ROUND = 8;

    /** The rounds that are followed, and those that were until all their games were over: their multiboards are open. */
    private final List<Live> following = new ArrayList<>();

    List<Live> following() {
        return List.copyOf(following);
    }

    /** Asks which round of a broadcast to follow, and for the access token of Lichess if there is none yet. */
    void openBroadcast() {
        if (cz.openchessdb.source.Broadcasts.token().isEmpty() && !askLichessToken()) {
            return;
        }
        BroadcastDialog.Choice choice = BroadcastDialog.ask(window(), this::askLichessToken);
        if (choice == null) {
            return;
        }
        if (choice.round() != null) {
            followBroadcast(choice.round(), choice.name());
        } else if (!followBroadcastAt(choice.address())) {
            JOptionPane.showMessageDialog(window(), t("broadcast.address.wrong"), t("action.broadcast"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** Asks for the access token of a Lichess account, which reads the rounds of broadcasts; false if there is none afterwards. */
    boolean askLichessToken() {
        javax.swing.JPasswordField token = new javax.swing.JPasswordField(cz.openchessdb.source.Broadcasts.token(), 32);
        JButton page = new JButton(t("broadcast.token.page"));
        page.addActionListener(e -> openPage(cz.openchessdb.source.Broadcasts.tokenPage(),
                t("broadcast.token.address"), t("action.lichessToken")));
        JPanel link = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        link.add(page);
        int answer = JOptionPane.showConfirmDialog(window(), new Object[] {t("broadcast.token.prompt"), link, token},
                t("action.lichessToken"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (answer == JOptionPane.OK_OPTION) {
            cz.openchessdb.source.Broadcasts.setToken(new String(token.getPassword()));
        }
        return !cz.openchessdb.source.Broadcasts.token().isEmpty();
    }

    /**
     * Follows the round at an address as the browser has it: of a round, of one of its games, or
     * of a tournament - then its round that is being played, or the last one.
     *
     * @return false if the text is no address of a broadcast
     */
    boolean followBroadcastAt(String text) {
        cz.openchessdb.source.Broadcasts.Address address = cz.openchessdb.source.Broadcasts.parse(text);
        if (address == null) {
            return false;
        }
        String token = cz.openchessdb.source.Broadcasts.token();
        status.setText(t("broadcast.opening", text.strip()));
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() throws Exception {
                if (address.round() == null) {
                    var broadcast = cz.openchessdb.source.Broadcasts.tournament(address.tournament(), token, AboutDialog.version());
                    var round = broadcast.round();
                    return new String[] {round.id(), cz.openchessdb.source.Broadcasts.name(broadcast.name(), round.name())};
                }
                return new String[] {address.round(),
                        cz.openchessdb.source.Broadcasts.roundName(address.round(), token, AboutDialog.version())};
            }

            @Override
            protected void done() {
                try {
                    String[] round = get();
                    followBroadcast(round[0], round[1].isBlank() ? t("broadcast.unnamed") : round[1]);
                } catch (Exception e) {
                    broadcastFailed(text.strip(), e.getCause() != null ? e.getCause() : e);
                }
            }
        }.execute();
        return true;
    }

    /**
     * Follows a round: its games come one by one and get a board each in a multiboard called as
     * the round - {@link MultiBoard#MOST} of them, the next ones in another multiboard, and so on up to
     * {@link #MULTIBOARDS_OF_A_ROUND}; a round that is followed already is brought to the front.
     */
    Live followBroadcast(String round, String name) {
        for (Live live : following) {
            GamePane open = !live.round.equals(round) ? null
                    : java.util.stream.Stream.concat(live.shown.values().stream(), live.copies.keySet().stream())
                            .filter(games::contains).findFirst().orElse(null);
            if (open != null) {
                choose(open.multiboard != null ? open.multiboard.focused() : open);
                return live;
            }
            if (live.round.equals(round) && live.boards.isEmpty()) {
                // asked for already, and its games have not come yet: the only place to say "do not wait any more"
                if (JOptionPane.showConfirmDialog(window(), t("broadcast.waiting.stop", live.name), t("action.broadcast"),
                        JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) == JOptionPane.YES_OPTION) {
                    stopWaiting(live);
                } else {
                    status.setText(t("broadcast.notYet", live.name));
                }
                return live;
            }
        }
        Live live = new Live(round, name);
        following.add(live);
        status.setText(t("broadcast.opening", name));
        live.follower = new cz.openchessdb.source.BroadcastFollower(round, cz.openchessdb.source.Broadcasts.token(),
                AboutDialog.version(), new cz.openchessdb.source.BroadcastFollower.Listener() {
                    @Override
                    public void game(String pgn) {
                        Game game = cz.openchessdb.source.Broadcasts.placeholder(pgn) ? null
                                : live.reader.read(pgn); // here, in the thread of the follower
                        SwingUtilities.invokeLater(() -> broadcastGame(live, pgn, game));
                    }

                    @Override
                    public void waiting(int seconds, IOException why) {
                        SwingUtilities.invokeLater(() -> {
                            if (!following.contains(live)) {
                                return;
                            }
                            if (why != null && live.boards.isEmpty() && ++live.failures >= FAILURES_BEFORE_A_GAME) {
                                stopFollowing(live); // nothing of the round is open: not asked for without end
                                broadcastFailed(name, why);
                                return;
                            }
                            status.setText(why == null ? t("broadcast.again", name, seconds) : t("broadcast.lost", name, seconds));
                        });
                    }

                    @Override
                    public void stopped(IOException why) {
                        SwingUtilities.invokeLater(() -> {
                            if (!following.contains(live)) {
                                return;
                            }
                            if (why == null) {
                                markLive(live, false);
                                live.reader.close(); // its games stay on the boards, and can be saved
                                status.setText(t("broadcast.over", name));
                            } else {
                                stopFollowing(live);
                                broadcastFailed(name, why);
                            }
                        });
                    }
                });
        live.follower.start();
        return live;
    }

    /** Ends the waiting for a round none of whose games has come. */
    void stopWaiting(Live live) {
        if (following.contains(live) && live.boards.isEmpty()) {
            stopFollowing(live);
            status.setText(t("broadcast.waiting.stopped", live.name));
        }
    }

    /** The rounds that are followed or waited for, to follow them again in a view that takes the place of this one. */
    public List<String[]> followedRounds() {
        return following.stream().map(live -> new String[] {live.round, live.name}).toList();
    }

    /** Follows the rounds another view followed: see {@link #followedRounds}. */
    public void followRounds(List<String[]> rounds) {
        for (String[] round : rounds) {
            followBroadcast(round[0], round[1]);
        }
    }

    private void stopFollowing(Live live) {
        following.remove(live);
        markLive(live, false);
        live.follower.stop();
        live.reader.close();
    }

    private void broadcastFailed(String name, Throwable why) {
        String what = why instanceof cz.openchessdb.source.Broadcasts.TokenException ? t("broadcast.token.refused")
                : why instanceof cz.openchessdb.source.Broadcasts.MissingException ? t("broadcast.missing")
                : t("broadcast.failed", name);
        status.setText(what);
        if (why instanceof cz.openchessdb.source.Broadcasts.TokenException
                || why instanceof cz.openchessdb.source.Broadcasts.MissingException) {
            LOG.info("Broadcast {}: {}", name, why.toString());
            JOptionPane.showMessageDialog(window(), what, t("action.broadcast"), JOptionPane.WARNING_MESSAGE);
        } else {
            error(what, why);
        }
    }

    /** A game of a round that is followed has come: a new one gets a board, a known one moves on. */
    private void broadcastGame(Live live, String pgn, Game game) {
        if (!following.contains(live)) {
            return;
        }
        if (cz.openchessdb.source.Broadcasts.placeholder(pgn)) {
            // the empty chapter a round of Lichess has before its games come: no game to show or to save
            LOG.info("Broadcast {}: a chapter without players and moves is left out", live.name);
            if (live.shown.isEmpty() && live.gone.isEmpty()) {
                status.setText(t("broadcast.notYet", live.name));
            }
            return;
        }
        live.failures = 0;
        String key = cz.openchessdb.source.Broadcasts.key(pgn);
        live.pgn.put(key, pgn);
        if (game == null) {
            return;
        }
        // the tabs the user opened the game in, beside its board
        for (java.util.Iterator<Map.Entry<GamePane, String>> all = live.copies.entrySet().iterator(); all.hasNext();) {
            Map.Entry<GamePane, String> copy = all.next();
            if (!games.contains(copy.getKey())) {
                live.ours.remove(copy.getKey());
                all.remove();
            } else if (copy.getValue().equals(key)) {
                moveOn(live, copy.getKey(), game);
            }
        }
        if (live.gone.contains(key)) {
            return;
        }
        GamePane pane = live.shown.get(key);
        if (pane != null && !games.contains(pane)) {
            live.shown.remove(key); // the user closed its board
            live.ours.remove(pane);
            live.gone.add(key);
            return;
        }
        if (pane != null) {
            moveOn(live, pane, game);
            return;
        }
        // into the multiboard of the round that has room; a round with more games than one holds gets another
        MultiBoard into = live.boards.stream().filter(m -> multiboards().contains(m) && m.members().size() < MultiBoard.MOST)
                .findFirst().orElse(null);
        if (into == null) {
            if (live.boards.size() >= MULTIBOARDS_OF_A_ROUND) {
                status.setText(t("broadcast.leftOut", live.name, live.shown.size(), live.pgn.size()));
                return;
            }
            into = newMultiboard();
            into.setLive(true);
            into.rename(live.boards.isEmpty() ? live.name : t("broadcast.part", live.name, live.boards.size() + 1));
            live.boards.add(into);
        }
        boolean first = live.shown.isEmpty() && live.gone.isEmpty();
        pane = new GamePane(host, into);
        pane.loadingGame = true;
        try {
            pane.setGame(GameTree.of(game), -1, null);
            pane.goToEnd();
        } finally {
            pane.loadingGame = false;
        }
        put(live, pane);
        games.add(pane);
        into.add(pane);
        arrangingGames = true;
        try {
            tabOf(into, -1);
        } finally {
            arrangingGames = false;
        }
        orderGamesAsTabs();
        live.shown.put(key, pane);
        if (first) {
            chosen = null;
            choose(pane);
            pane.focusBoard();
        } else {
            gamesShown();
        }
        status.setText(t("broadcast.following", live.name, live.shown.size()));
    }

    /**
     * Puts a game that came again with more moves, or its result, on its board. Who is at its last
     * move sees the new one; who went back in it stays where they are. A game the user wrote into
     * is left as it is: it is theirs now - and so is a pane that has another game by now.
     */
    private void moveOn(Live live, GamePane pane, Game game) {
        if (!holds(live, pane)) {
            return;
        }
        if (pane.dirty) {
            live.behind.add(pane); // it has what the user did to it: the moves come when that is taken back, or given up
            return;
        }
        GameTree fresh = GameTree.of(game);
        if (mainLine(fresh).equals(mainLine(pane.tree))
                && fresh.tags().getOrDefault("Result", "*").equals(pane.tree.tags().getOrDefault("Result", "*"))) {
            return;
        }
        int at = 0;
        boolean onMainLine = false;
        for (MoveNode n = pane.tree.root(); n != null; n = n.next(), at++) {
            if (n == pane.current) {
                onMainLine = true;
                break;
            }
        }
        boolean atEnd = !onMainLine || pane.current.next() == null;
        boolean longer = mainLine(fresh).size() > mainLine(pane.tree).size(); // not only a result
        pane.loadingGame = true;
        try {
            pane.setGame(fresh, -1, null);
            put(live, pane); // before the position is shown: the board knows by it whether it is at the game as it is played
            MoveNode to = fresh.root();
            for (int ply = atEnd ? Integer.MAX_VALUE : at; ply > 0 && to.next() != null; ply--) {
                to = to.next();
            }
            pane.select(to);
        } finally {
            pane.loadingGame = false;
        }
        // a move that came is heard on every board of the multiboard in front, and on the board in front
        if (atEnd && longer && !pane.current.isRoot() && (pane == game() || pane.multiboard != null && pane.multiboard == game().multiboard
                || pane.isShowing())) {
            Sounds.play(Sounds.of(pane.current.san()));
        }
        live.behind.remove(pane);
        if (pane == game()) {
            followBoard();
        }
    }

    /**
     * For a board of a round that is followed: what takes it back to the game as it is played -
     * to its last move, without what the user played or wrote there, and moving on with the game
     * again. Null for any other board, and for one that is there.
     */
    private Runnable backToBroadcast(GamePane pane) {
        Live live = roundOf(pane);
        if (live == null || pane.gameId >= 0
                || holds(live, pane) && !pane.dirty && !live.behind.contains(pane) && pane.current.next() == null) {
            return null; // a game that was saved is the database's
        }
        String key = keyOf(live, pane);
        return () -> returnToBroadcast(live, key, pane);
    }

    private void returnToBroadcast(Live live, String key, GamePane pane) {
        if (!games.contains(pane)) {
            return;
        }
        boolean holds = holds(live, pane);
        if (holds && !pane.dirty && !live.behind.contains(pane)) {
            pane.goToEnd(); // the game is as it came: only the place in it was another
            return;
        }
        if (!holds && !pane.confirmLeavingGame()) {
            return; // another game was put on the board since: it is not thrown away without a word
        }
        Game game;
        try (PgnGames once = new PgnGames()) { // not the one of the round: that is closed when the round is over
            game = once.read(live.pgn.get(key));
        }
        if (game == null) {
            return;
        }
        pane.loadingGame = true;
        try {
            pane.setGame(GameTree.of(game), -1, null);
            put(live, pane);
            pane.goToEnd();
        } finally {
            pane.loadingGame = false;
        }
        live.behind.remove(pane);
        if (pane == game()) {
            followBoard();
        }
        nameGame(pane);
    }

    private static List<String> mainLine(GameTree tree) {
        List<String> moves = new ArrayList<>();
        for (MoveNode n = tree.root().next(); n != null; n = n.next()) {
            moves.add(n.san());
        }
        return moves;
    }

    /** Copies the games of a round - all of them, also those that have no board - into the database in front. */
    void saveBroadcast(Live live) {
        DatabaseTab tab = active();
        if (tab == null || live.pgn.isEmpty()) {
            return;
        }
        try {
            ImportResult result = tab.db.importPgn(new java.io.StringReader(String.join("\n", live.pgn.values())), null);
            reloadList(tab, true);
            status.setText(t("paste.done", result.imported(), tab.name()));
            if (result.rejected() > 0 || result.gamesWithTruncatedVariations() > 0) {
                showImportResult(t("action.broadcast"), t("action.save"), result);
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.paste"), e);
        }
    }

    /** Begins a new game in a tab of its own, beside the games that are open. */
    GamePane newGameTab() {
        GamePane pane = addGame();
        choose(pane);
        pane.focusBoard();
        return pane;
    }

    /** Closes a game, after asking about its unsaved changes; the last game left is replaced by a new one. */
    void closeGame(GamePane pane) {
        if (pane == null || !games.contains(pane)) {
            return;
        }
        GamePane front = chosen;
        // a multiboard is closed as a whole, with all its games
        List<GamePane> closing = pane.multiboard != null ? pane.multiboard.members() : List.of(pane);
        for (GamePane one : List.copyOf(closing)) {
            if (one.dirty) {
                choose(one); // the question is about the game the user sees
                if (!one.confirmLeavingGame()) {
                    return;
                }
            }
        }
        if (!games.contains(pane)) {
            return; // gone while the user was asked
        }
        if (pane.multiboard != null) {
            closing = pane.multiboard.members(); // with a game of a broadcast that came while the user was asked
        }
        for (GamePane one : closing) {
            if (lesson != null && lesson.pane == one) {
                endLesson(); // a lesson is over with its game
            }
            one.shutdown();
            if (one.detached) {
                leaveWindow(one);
            }
        }
        if (pane.multiboard != null) {
            pane.multiboard.shutdown();
        }
        arrangingGames = true;
        try {
            boards.remove(tabOf(pane));
        } finally {
            arrangingGames = false;
        }
        games.removeAll(closing);
        if (games.isEmpty()) {
            addGame();
        }
        chosen = null;
        // who closes a tab behind the one in front stays where they are
        GamePane next = !closing.contains(front) && games.contains(front) ? front
                : inFront() != null ? inFront() : games.get(games.size() - 1);
        choose(next);
    }

    /** Closes what is in a tab: a game, or a multiboard with all its games. */
    private void closeTab(Component tab) {
        closeGame(tab instanceof MultiBoard several ? several.focused() : tab instanceof GamePane pane ? pane : null);
    }

    /** The game of that id in the database, if it is open already. */
    private GamePane paneHolding(DatabaseTab tab, int id) {
        return games.stream().filter(g -> g.holds(tab, id)).findFirst().orElse(null);
    }

    /** Opens a game of the database in front in a tab of its own; a game that is open already is brought to the front. */
    void openGameInTab(int id) {
        openGameInTab(id, false);
    }

    /** @param quiet whether a game that cannot be read is only logged: for the games of a whole list, which are counted */
    private void openGameInTab(int id, boolean quiet) {
        DatabaseTab tab = active();
        if (tab == null) {
            return;
        }
        GamePane there = paneHolding(tab, id);
        if (there != null) {
            show(there);
            return;
        }
        // a new game nothing was done to is as good as a new tab
        GamePane before = game(), fresh = null;
        if (before.multiboard != null || before.detached || before.gameId >= 0 || before.dirty || before.tree.root().next() != null
                || roundOf(before) != null) {
            fresh = addGame();
            fresh.loadingGame = true; // the empty board of the new tab is not a position for the list to follow
            try {
                choose(fresh);
            } finally {
                fresh.loadingGame = false;
            }
        }
        openGame(id, quiet);
        if (fresh != null && !fresh.holds(tab, id)) {
            closeGame(fresh); // the game did not open, which was said: no empty tab is left behind
            choose(before);
        }
    }

    /** How many games one command opens in tabs of their own: every one is a board, a notation and engines. */
    static final int TABS_AT_ONCE = 16;

    /**
     * Opens games of the database in front in a tab each and brings the first of them to the
     * front. A game that is open already keeps its tab; left out are the games that cannot be
     * read and those beyond {@link #TABS_AT_ONCE} new tabs.
     */
    void openGamesInTabs(int[] ids) {
        DatabaseTab tab = active();
        if (tab == null || ids.length == 0) {
            return;
        }
        if (ids.length == 1) {
            openGameInTab(ids[0]);
            return;
        }
        GamePane first = null;
        int inTabs = 0, added = 0;
        for (int id : ids) {
            GamePane there = paneHolding(tab, id);
            if (there == null && added < TABS_AT_ONCE) {
                openGameInTab(id, true); // what cannot be read is counted below, not said game by game
                there = paneHolding(tab, id);
                added += there == null ? 0 : 1;
            }
            if (there != null) {
                inTabs++;
                first = first == null ? there : first;
            }
        }
        if (first != null) {
            show(first);
        }
        int leftOut = ids.length - inTabs;
        status.setText(leftOut == 0 ? t("tabs.opened", inTabs) : t("tabs.leftOut", inTabs, leftOut, TABS_AT_ONCE));
    }

    /** Brings a game to the front: its tab, or its window. */
    private void show(GamePane pane) {
        choose(pane);
        if (pane.window != null) {
            pane.window.toFront();
        }
        pane.focusBoard();
    }

    /** Whether the game has a window of its own. */
    boolean isDetached(GamePane pane) {
        return pane.detached;
    }

    /**
     * Moves a game out of the tabs into a window of its own.
     *
     * @param where the place on the screen for the middle of the window's title, or null for one by the main window
     */
    void detachGame(GamePane pane, java.awt.Point where) {
        if (pane.detached || pane.multiboard != null || !games.contains(pane)) {
            return; // a multiboard stays among the tabs
        }
        Dimension size = new Dimension(Math.max(900, pane.getWidth()), Math.max(560, pane.getHeight() + 40) + 110); // with a ribbon
        Window main = SwingUtilities.getWindowAncestor(this);
        arrangingGames = true;
        try {
            boards.remove(pane);
        } finally {
            arrangingGames = false;
        }
        pane.detached = true;
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            javax.swing.JFrame frame = new javax.swing.JFrame(titleOf(pane) + " \u2013 OpenChessDB");
            if (main != null) {
                frame.setIconImages(main.getIconImages());
            }
            frame.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e) {
                    attachGame(pane); // closing the window does not close the game
                }

                @Override
                public void windowActivated(java.awt.event.WindowEvent e) {
                    if (pane.detached) {
                        choose(pane);
                    }
                }
            });
            JPanel content = new JPanel(new BorderLayout());
            Ribbon ribbon = gameRibbon(pane);
            content.add(ribbon, BorderLayout.NORTH);
            content.add(pane, BorderLayout.CENTER);
            frame.setContentPane(content);
            size.width = Math.max(size.width, ribbon.getPreferredSize().width + 24); // wide enough for all buttons of its widest tab
            frame.setSize(size);
            if (where != null) {
                frame.setLocation(where.x - size.width / 2, where.y - 12);
            } else {
                frame.setLocationRelativeTo(main);
            }
            pane.window = frame;
            frame.setVisible(true);
        }
        chosen = null;
        choose(pane);
    }

    /** Brings a game that has a window of its own back among the tabs, and chooses its tab. */
    void attachGame(GamePane pane) {
        if (!pane.detached) {
            return;
        }
        leaveWindow(pane);
        java.util.Set<Component> before = new java.util.HashSet<>(); // among the tabs in the order the games were begun in
        for (GamePane other : games) {
            if (other == pane) {
                break;
            }
            if (!other.detached) {
                before.add(tabOf(other));
            }
        }
        int at = Math.min(before.size(), boards.getTabCount());
        arrangingGames = true;
        try {
            boards.insertTab(titleOf(pane), null, pane, null, at);
            boards.setIconAt(at, iconOf(pane));
        } finally {
            arrangingGames = false;
        }
        chosen = null;
        choose(pane);
    }

    /** Takes the game out of its window and closes the window. */
    private void leaveWindow(GamePane pane) {
        pane.detached = false;
        if (pane.window != null) {
            pane.window.setContentPane(new JPanel());
            pane.window.dispose();
            pane.window = null;
        }
    }

    /** Whether the database has a game of that number; a deleted one counts, for it can be looked at. */
    private static boolean has(DatabaseTab tab, int id) {
        try {
            if (tab == null || id < 0) {
                return false;
            }
            tab.db.isDeleted(id);
            return true;
        } catch (IOException | RuntimeException e) {
            return false; // no game of that number
        }
    }

    /** The saved games that are open, for a window that is built anew and for the next start of the application. */
    /**
     * @param place   where in the game its board was: see {@link GamePane#place}
     * @param flipped whether its board was seen from Black's side
     */
    public record OpenGame(Path database, int id, boolean detached, boolean chosen, int multiboard, String multiboardName, String place,
            boolean flipped) {
        public OpenGame {
            place = place == null ? "" : place;
        }

        /** A game at its start, seen from White's side. */
        public OpenGame(Path database, int id, boolean detached, boolean chosen, int multiboard, String multiboardName) {
            this(database, id, detached, chosen, multiboard, multiboardName, "", false);
        }
    }

    /** Puts a game that is open again where it was left: at its move, the board turned as it was. */
    private static void putBack(GamePane pane, OpenGame game) {
        pane.loadingGame = true; // not a new position for a list that follows the board
        try {
            pane.goTo(game.place());
        } finally {
            pane.loadingGame = false;
        }
        pane.board.setFlipped(game.flipped());
    }

    public List<OpenGame> openGames() {
        orderGamesAsTabs();
        List<OpenGame> saved = new ArrayList<>();
        for (GamePane g : games) {
            if (g.gameId >= 0 && g.gameTab != null) {
                saved.add(new OpenGame(g.gameTab.path(), g.gameId, g.detached, g == chosen, multiboards().indexOf(g.multiboard),
                        g.multiboard == null ? null : g.multiboard.givenName(), g.place(), g.board.isFlipped()));
            }
        }
        return saved;
    }

    /**
     * Opens the games again, each in a tab or a window as it was, at the move it was at, and in
     * the order they are given in; the databases have to be open. A game that is not there any more - its database is not
     * open, or has no game of that number - or that cannot be read is passed over without a word.
     */
    public void reopen(List<OpenGame> saved) {
        GamePane initial = games.size() == 1 && games.get(0).untouched() ? games.get(0) : null; // the game the view begins with
        GamePane front = null;
        Map<Integer, MultiBoard> several = new java.util.HashMap<>();
        for (OpenGame game : saved) {
            if (!select(game.database()) || !has(active(), game.id())) {
                continue;
            }
            if (game.multiboard() >= 0) {
                // the games of a multiboard are side by side again
                MultiBoard into = several.computeIfAbsent(game.multiboard(), n -> {
                    MultiBoard made = newMultiboard();
                    made.rename(game.multiboardName()); // called as the user called it
                    return made;
                });
                if (paneHolding(active(), game.id()) == null && addTo(into, active(), game.id())) {
                    GamePane pane = into.members().get(into.members().size() - 1);
                    putBack(pane, game);
                    if (game.chosen()) {
                        front = pane;
                    }
                }
                continue;
            }
            openGameInTab(game.id(), true); // the first one goes into the game the view begins with
            GamePane pane = game();
            if (!pane.holds(active(), game.id())) {
                continue; // it did not open
            }
            putBack(pane, game);
            // after what is open already - also where it went into the empty game, whose tab is before a multiboard
            if (pane.multiboard == null && !pane.detached && boards.indexOfComponent(pane) != boards.getTabCount() - 1) {
                moveTab(pane, boards.getTabCount() - 1);
            }
            if (game.chosen()) {
                front = pane;
            }
            if (game.detached()) {
                detachGame(pane, null);
            }
        }
        if (initial != null && games.size() > 1 && games.contains(initial) && initial.untouched()) {
            closeGame(initial); // only multiboards came back: the empty game is not what was open
        }
        if (front != null) {
            choose(front);
        }
    }

    public MainView() {
        super(new BorderLayout());
        showing = this;
        String shortcut = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+";
        JLabel away = new JLabel(t("games.inWindows"), JLabel.CENTER);
        away.setEnabled(false);
        boardArea.add(boards, "tabs");
        boardArea.add(away, "windows");
        boards.setFocusable(false);
        boards.putClientProperty("JTabbedPane.tabClosable", true);
        boards.putClientProperty("JTabbedPane.tabCloseToolTipText", t("game.tab.close.tip", shortcut));
        boards.putClientProperty("JTabbedPane.tabCloseCallback",
                (java.util.function.IntConsumer) index -> closeTab(boards.getComponentAt(index)));
        JButton more = button("+", t("game.tab.new.tip", shortcut), this::newGameTab);
        JPanel afterTabs = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0)); // the button as small as it is, not as wide as the room
        afterTabs.setOpaque(false);
        afterTabs.add(more);
        boards.putClientProperty("JTabbedPane.trailingComponent", afterTabs);
        boards.addChangeListener(e -> {
            if (!arrangingGames && inFront() != null) {
                choose(inFront());
            }
        });
        java.awt.event.MouseAdapter tabMouse = new java.awt.event.MouseAdapter() {
            /** The tab that is dragged: of a game, or of a multiboard. */
            private Component pressed;
            private java.awt.Point pressedAt;
            /** Where in the tab it was taken, from its corner. */
            private java.awt.Point grab = new java.awt.Point();

            /** What the tabs paint for the tab on its way: its outline under the pointer, and where it would go. */
            private TabDrag shown(java.awt.event.MouseEvent e) {
                int from = pressed == null ? -1 : boards.indexOfComponent(pressed);
                java.awt.Rectangle own = from < 0 ? null : boards.getBoundsAt(from), strip = strip();
                if (!dragged(e) || own == null || strip == null) {
                    return null;
                }
                int index = boards.indexAtLocation(e.getX(), e.getY()), last = boards.getTabCount() - 1;
                java.awt.Rectangle marker = null, into = null;
                if (over(e) != null) {
                    into = boards.getBoundsAt(index);
                } else if (index >= 0 ? index != from : strip.contains(e.getPoint()) && from != last) {
                    // moved to the right it comes after the tab it is dropped on, moved to the left before it
                    java.awt.Rectangle target = boards.getBoundsAt(index >= 0 ? index : last);
                    boolean after = index < 0 || index > from;
                    marker = new java.awt.Rectangle((after ? target.x + target.width : target.x) - 2, target.y, 4, target.height);
                }
                java.awt.Rectangle near = new java.awt.Rectangle(strip);
                near.grow(30, 30);
                if (pressed instanceof MultiBoard && !near.contains(e.getPoint())) {
                    return null; // a multiboard gets no window of its own: out of the tabs it goes nowhere
                }
                // among the tabs the outline slides along them - under the tab of a multiboard that would take the
                // game, so that its name stays in sight; taken out of the tabs it follows the pointer
                int y = into != null ? into.y + into.height + 2 : near.contains(e.getPoint()) ? own.y : e.getY() - grab.y;
                return new TabDrag(boards.getTitleAt(from), new java.awt.Rectangle(e.getX() - grab.x, y, own.width, own.height), marker, into);
            }

            private boolean dragged(java.awt.event.MouseEvent e) {
                return pressed != null && pressedAt != null && pressedAt.distance(e.getPoint()) >= 12;
            }

            /**
             * The multiboard on whose tab the dragged tab of a game would be dropped into it, or
             * null: the middle of the tab takes the game in, its ends are places among the tabs.
             */
            private MultiBoard over(java.awt.event.MouseEvent e) {
                int index = boards.indexAtLocation(e.getX(), e.getY());
                if (!dragged(e) || !(pressed instanceof GamePane) || index < 0 || !(boards.getComponentAt(index) instanceof MultiBoard several)) {
                    return null;
                }
                java.awt.Rectangle tab = boards.getBoundsAt(index);
                return tab != null && e.getX() >= tab.x + tab.width / 4 && e.getX() <= tab.x + tab.width * 3 / 4 ? several : null;
            }

            /** All rows of the tabs, as wide as the tabs' place. */
            private java.awt.Rectangle strip() {
                java.awt.Rectangle strip = null;
                for (int i = 0; i < boards.getTabCount(); i++) {
                    java.awt.Rectangle tab = boards.getBoundsAt(i);
                    if (tab != null) {
                        strip = strip == null ? new java.awt.Rectangle(tab) : strip.union(tab);
                    }
                }
                return strip == null ? null : new java.awt.Rectangle(0, strip.y, boards.getWidth(), strip.height);
            }

            @Override
            public void mouseDragged(java.awt.event.MouseEvent e) {
                // over the tab of a multiboard the pointer says that the game can be dropped there
                boards.setCursor(over(e) != null ? java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.MOVE_CURSOR) : null);
                tabDrag = shown(e);
                boards.repaint();
            }

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                int index = boards.indexAtLocation(e.getX(), e.getY());
                pressed = index >= 0 && SwingUtilities.isLeftMouseButton(e) ? boards.getComponentAt(index) : null; // the left button moves a tab
                pressedAt = e.getPoint();
                java.awt.Rectangle own = index >= 0 ? boards.getBoundsAt(index) : null;
                grab = own == null ? new java.awt.Point() : new java.awt.Point(e.getX() - own.x, e.getY() - own.y);
                menu(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                Component tab = pressed;
                boolean moved = dragged(e);
                MultiBoard onto = over(e);
                pressed = null;
                boards.setCursor(null);
                tabDrag = null;
                boards.repaint();
                // a click closes or chooses the tab; only a tab that was dragged goes anywhere
                if (menu(e) || tab == null || !moved || !SwingUtilities.isLeftMouseButton(e) || boards.indexOfComponent(tab) < 0) {
                    return;
                }
                // the tab of a game dropped on the tab of a multiboard: the game goes to its boards
                if (onto != null && tab instanceof GamePane pane) {
                    if (roundOf(pane) != null && roundOf(pane) == roundOf(onto)) {
                        return; // it has its board there
                    }
                    if (roundOf(pane) != null || roundOf(onto) != null) {
                        status.setText(t("broadcast.apart"));
                    } else if (toMultiboard(pane, onto) == null) {
                        status.setText(t("multiboard.full", onto.name(), MultiBoard.MOST));
                    }
                    return;
                }
                java.awt.Rectangle strip = strip();
                if (strip == null) {
                    return;
                }
                // dropped on another tab it takes that tab's place, dropped after the last one it is the last
                int index = boards.indexAtLocation(e.getX(), e.getY());
                if (index >= 0) {
                    moveTab(tab, index);
                    return;
                }
                if (strip.contains(e.getPoint())) {
                    moveTab(tab, boards.getTabCount() - 1);
                    return;
                }
                // a tab of a game dragged out of the tabs becomes a window where it was dropped
                strip.grow(30, 30);
                if (!strip.contains(e.getPoint()) && tab instanceof GamePane pane) {
                    detachGame(pane, e.getLocationOnScreen());
                }
            }

            private boolean menu(java.awt.event.MouseEvent e) {
                int index = boards.indexAtLocation(e.getX(), e.getY());
                if (!e.isPopupTrigger() || index < 0) {
                    return false;
                }
                tabMenu(boards.getComponentAt(index)).show(boards, e.getX(), e.getY());
                pressed = null;
                return true;
            }
        };
        boards.addMouseListener(tabMouse);
        boards.addMouseMotionListener(tabMouse);
        chosen = addGame();
        gamesShown();
        JLabel none = new JLabel(t("list.noDatabase"), JLabel.CENTER);
        none.setEnabled(false);
        listArea.add(none, "none");
        listArea.add(databases, "tabs");
        JLabel elsewhere = new JLabel(t("list.inWindows"), JLabel.CENTER);
        elsewhere.setEnabled(false);
        listArea.add(elsewhere, "windows");
        listArea.setPreferredSize(new Dimension(1100, 260));
        databases.putClientProperty("JTabbedPane.tabClosable", true);
        databases.putClientProperty("JTabbedPane.tabCloseToolTipText", t("action.db.close.tip"));
        databases.putClientProperty("JTabbedPane.tabCloseCallback",
                (java.util.function.IntConsumer) index -> closeDatabase(tabAt(index)));
        databases.addChangeListener(e -> activeChanged());
        databases.addMouseListener(new java.awt.event.MouseAdapter() {
            private DatabaseTab pressed;

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                int index = databases.indexAtLocation(e.getX(), e.getY());
                pressed = index < 0 ? null : tabAt(index);
                menu(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                DatabaseTab tab = pressed;
                pressed = null;
                if (menu(e) || tab == null || !SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                // a tab dragged out of the tabs becomes a window where it was dropped
                java.awt.Rectangle tabs = new java.awt.Rectangle(0, 0, databases.getWidth(), databases.getHeight());
                tabs.grow(30, 30);
                if (!tabs.contains(e.getPoint()) && open.contains(tab) && !tab.detached) {
                    detach(tab, e.getLocationOnScreen());
                }
            }

            private boolean menu(java.awt.event.MouseEvent e) {
                int index = databases.indexAtLocation(e.getX(), e.getY());
                if (!e.isPopupTrigger() || index < 0) {
                    return false;
                }
                DatabaseTab tab = tabAt(index);
                javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
                javax.swing.JMenuItem own = new javax.swing.JMenuItem(t("action.db.window"));
                own.addActionListener(a -> detach(tab, null));
                menu.add(own);
                javax.swing.JCheckBoxMenuItem compare = new javax.swing.JCheckBoxMenuItem(t("action.db.reference"), tab == reference);
                compare.setToolTipText(t("action.db.reference.tip"));
                compare.addActionListener(a -> setReference(tab == reference ? null : tab, true));
                menu.add(compare);
                javax.swing.JMenuItem close = new javax.swing.JMenuItem(t("action.db.close.tip"));
                close.addActionListener(a -> closeDatabase(tab));
                menu.add(close);
                menu.addSeparator();
                javax.swing.JMenuItem delete = new javax.swing.JMenuItem(t("action.db.delete.disk"));
                delete.setToolTipText(mayBeDeleted(tab) ? t("action.db.delete.tip") : t("dbdelete.main", tab.name()));
                delete.setEnabled(mayBeDeleted(tab));
                delete.addActionListener(a -> askAndDeleteDatabase(tab)); // asks before anything goes
                menu.add(delete);
                menu.show(databases, e.getX(), e.getY());
                pressed = null;
                return true;
            }
        });
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, boardArea, listArea);
        split.setResizeWeight(0.72);
        split.setBorder(null);
        listSplit = SplitMemory.keep(split, "split.list", null); // as much of the list as the user made room for
        add(createRibbon(), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.add(status, BorderLayout.CENTER);
        lessonBadge.setOpaque(true);
        lessonBadge.setBackground(new java.awt.Color(0xC8571B));
        lessonBadge.setForeground(java.awt.Color.WHITE);
        lessonBadge.setFont(lessonBadge.getFont().deriveFont(java.awt.Font.BOLD));
        lessonBadge.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
        lessonBadge.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        lessonBadge.setToolTipText(t("lesson.badge.tip"));
        lessonBadge.setVisible(false);
        lessonBadge.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (lesson != null) {
                    if (lesson.pane.window != null) {
                        lesson.pane.window.toFront();
                    } else if (boards.indexOfComponent(tabOf(lesson.pane)) >= 0) {
                        boards.setSelectedComponent(tabOf(lesson.pane));
                    }
                    lesson.showTab();
                }
            }
        });
        statusBar.add(lessonBadge, BorderLayout.WEST);
        updateLink.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 10));
        updateLink.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        updateLink.setToolTipText(t("update.available.tip"));
        updateLink.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (newer != null) {
                    openPage(newer.page());
                }
            }
        });
        statusBar.add(updateLink, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);
        showNewer();

    }

    /**
     * Arrow keys replay the game wherever the keyboard focus is - the game list and the buttons
     * would otherwise keep them for themselves. Only a text field being typed into, an open menu
     * and other windows (dialogs) are left alone.
     */
    private final KeyEventDispatcher replayKeys = this::replayKey;

    /** The arrow to the right is held down: what comes of it now is the key repeating itself. */
    private boolean rightHeld;

    boolean replayKey(KeyEvent e) {
        Component target = e.getComponent();
        boolean right = e.getKeyCode() == KeyEvent.VK_RIGHT && e.getModifiersEx() == 0;
        // a key that repeats itself goes through the game and stops at its end: it does not play moves of the opening tree
        boolean repeated = right && e.getID() == KeyEvent.KEY_PRESSED && rightHeld;
        if (e.getID() != KeyEvent.KEY_TYPED) {
            rightHeld = right && e.getID() == KeyEvent.KEY_PRESSED;
        }
        if (e.getID() != KeyEvent.KEY_PRESSED || target == null
                || MenuSelectionManager.defaultManager().getSelectedPath().length > 0) {
            return false;
        }
        Window mine = SwingUtilities.getWindowAncestor(this);
        Window its = target instanceof Window w ? w : SwingUtilities.getWindowAncestor(target);
        // the main window, or a game list in a window of its own
        GamePane inWindow = its == null ? null : games.stream().filter(g -> g.window == its).findFirst().orElse(null);
        boolean inThisWindow = mine != null
                ? its == mine || inWindow != null || open.stream().anyMatch(tab -> tab.window != null && tab.window == its)
                : SwingUtilities.isDescendingFrom(target, this);
        if (!inThisWindow) {
            return false;
        }
        if (inWindow != null && inWindow != chosen) {
            choose(inWindow); // the keys are for the game of the window they are pressed in
        }
        if (e.getModifiersEx() == shortcutMask()) {
            // the ribbon has no menu accelerators, so its keyboard shortcuts live here
            Runnable command = switch (e.getKeyCode()) {
                case KeyEvent.VK_N -> () -> game().newGame();
                case KeyEvent.VK_S -> this::saveGame;
                case KeyEvent.VK_D -> () -> game().editGameData();
                case KeyEvent.VK_O -> this::openDatabase;
                case KeyEvent.VK_I -> this::importPgn;
                case KeyEvent.VK_F -> this::searchPosition;
                case KeyEvent.VK_G -> this::searchGames;
                case KeyEvent.VK_P -> () -> print(false);
                case KeyEvent.VK_K -> () -> game().editComment(game().current);
                case KeyEvent.VK_U -> target instanceof JTextComponent text && text.isEditable() ? null : () -> game().nullMove();
                // in a list the key copies the games selected, in a text what is selected; elsewhere the game on the board
                case KeyEvent.VK_C -> target instanceof JTable || target instanceof JList
                        || target instanceof JTextComponent text && (text.isEditable() || text.getSelectedText() != null)
                        ? null : this::copyBoardGame;
                // in a field one types into, these keys are about the typing
                case KeyEvent.VK_Z -> target instanceof JTextComponent text && text.isEditable() ? null : () -> game().undo();
                case KeyEvent.VK_Y -> target instanceof JTextComponent text && text.isEditable() ? null : () -> game().redo();
                case KeyEvent.VK_E -> () -> game().toggleKibitzers();
                case KeyEvent.VK_B -> () -> game().flipBoard();
                case KeyEvent.VK_T -> this::newGameTab;
                case KeyEvent.VK_W -> () -> closeGame(game());
                case KeyEvent.VK_ENTER -> active() != null && target == active().games.table() && active().games.selectedGames().length > 0
                        ? () -> openFromList(true) : null; // each in a tab of its own
                // not from a field one types into: there the keys move the caret, and the board would take the focus
                case KeyEvent.VK_DOWN -> target instanceof JTextComponent || target instanceof JComboBox ? null : this::nextGame;
                case KeyEvent.VK_UP, KeyEvent.VK_F10 -> target instanceof JTextComponent || target instanceof JComboBox
                        ? null : this::previousGame; // Ctrl+F10 as in ChessBase
                default -> null;
            };
            if (command != null) {
                SwingUtilities.invokeLater(command); // may open a dialog: not from inside key dispatching
            }
            return command != null;
        }
        if (e.getModifiersEx() != 0 || target instanceof JTextComponent) {
            return false;
        }
        // Up and Down belong to a list that has the focus; elsewhere they switch between variations.
        boolean list = target instanceof JTable || target instanceof JList || target instanceof JComboBox;
        Runnable action = switch (e.getKeyCode()) {
            case KeyEvent.VK_LEFT -> () -> game().goBack();
            // where the game branches a window asks which way: not for a key that is held down, which stops there
            case KeyEvent.VK_RIGHT -> game().branches() ? repeated ? () -> {} : () -> SwingUtilities.invokeLater(() -> game().goForwardAsking())
                    : repeated ? () -> game().goForward() : () -> game().goForwardOrPlay();
            case KeyEvent.VK_P -> list ? null : () -> game().toggleAutoplay();
            case KeyEvent.VK_HOME -> () -> game().goToStart();
            case KeyEvent.VK_END -> () -> game().goToEnd();
            case KeyEvent.VK_UP -> list ? null : () -> game().previousVariation();
            case KeyEvent.VK_DOWN -> list ? null : () -> game().nextVariation();
            case KeyEvent.VK_F10 -> () -> SwingUtilities.invokeLater(this::nextGame); // may ask about unsaved changes
            // Enter in the game list opens what is selected there
            case KeyEvent.VK_ENTER -> active() != null && target == active().games.table() && active().games.selectedGames().length > 0
                    ? () -> SwingUtilities.invokeLater(() -> openFromList(false)) : null;
            default -> null;
        };
        if (action == null) {
            return false;
        }
        action.run();
        return true;
    }

    /** Ctrl, or Command on a Mac. */
    private static int shortcutMask() {
        try {
            return Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        } catch (RuntimeException e) {
            return KeyEvent.CTRL_DOWN_MASK; // no screen: there is no platform to ask
        }
    }

    /** A click into a game makes it the one that commands act on: the main window does not do that by coming to the front. */
    private final java.awt.event.AWTEventListener gameClicks = event -> {
        if ((event.getID() == java.awt.event.MouseEvent.MOUSE_PRESSED || event.getID() == java.awt.event.MouseEvent.MOUSE_WHEEL)
                && event.getSource() instanceof Component c) {
            GamePane pane = GamePane.of(c);
            if (pane != null && pane != chosen && games.contains(pane)) {
                choose(pane);
            }
        }
    };

    @Override
    public void addNotify() {
        super.addNotify();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(replayKeys);
        try {
            Toolkit.getDefaultToolkit().addAWTEventListener(gameClicks,
                    java.awt.AWTEvent.MOUSE_EVENT_MASK | java.awt.AWTEvent.MOUSE_WHEEL_EVENT_MASK);
        } catch (RuntimeException e) {
            // no screen: nobody clicks
        }
        listenedTo = SwingUtilities.getWindowAncestor(this);
        if (listenedTo != null) {
            listenedTo.addWindowListener(mainWindow);
        }
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(replayKeys);
        try {
            Toolkit.getDefaultToolkit().removeAWTEventListener(gameClicks);
        } catch (RuntimeException e) {
            // it was not added either
        }
        if (listenedTo != null) {
            listenedTo.removeWindowListener(mainWindow);
            listenedTo = null;
        }
        super.removeNotify();
    }

    /** Puts the keyboard focus on the board, away from the search field. */
    public void focusBoard() {
        game().board.requestFocusInWindow();
    }

    private static JButton button(String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Receives the window title whenever it changes. */
    public void onTitle(Consumer<String> listener) {
        titleListener = listener;
        updateTitle();
    }

    /**
     * What a button does to a game: to the given one, which becomes the game that commands act on,
     * or - with none given, in the ribbon of the main window - to the one that is that already.
     */
    private Runnable on(GamePane pane, Consumer<GamePane> action) {
        return () -> {
            if (pane != null) {
                choose(pane);
            }
            action.accept(game());
        };
    }

    /** The tab with comments, symbols and variations, for the game given or for the chosen one. */
    private void annotateTab(Ribbon ribbon, GamePane pane) {
        String key = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "⌘" : "Ctrl+";
        Ribbon.Tab annotate = ribbon.tab(t("ribbon.annotate"));
        annotate.group(t("group.text"))
                .button(t("action.comment"), Ribbon.Glyph.COMMENT, t("action.comment.tip", key), on(pane, g -> g.editComment(g.current)))
                .button(t("action.diagram"), Ribbon.Glyph.DIAGRAM, t("action.diagram.tip"), on(pane, g -> g.toggleDiagram(g.current)))
                .button(t("action.uncomment"), Ribbon.Glyph.UNCOMMENT, t("action.uncomment.tip"), on(pane, g -> g.removeComments()));
        Ribbon.Group symbols = annotate.group(t("group.symbol"));
        for (int nag = 1; nag < GamePane.GLYPHS.length; nag++) {
            int n = nag;
            symbols.button(t("symbol." + nag + ".label"), GamePane.GLYPHS[nag],
                    t("symbol.tip", t("symbol." + nag + ".meaning"), GamePane.GLYPHS[nag]), on(pane, g -> g.setSymbol(g.current, n)));
        }
        symbols.button(t("symbol.none"), "\u2013", t("symbol.none.tip"), on(pane, g -> g.setSymbol(g.current, 0)));
        // the symbols for the position share one button: eight more would not fit into a window of ordinary width
        symbols.menuButton(t("action.evaluation"), "\u00b1", t("action.evaluation.tip"), () -> {
            if (pane != null) {
                choose(pane);
            }
            JPopupMenu menu = new JPopupMenu();
            game().evaluationItems(game().current).forEach(menu::add);
            return menu;
        });
        annotate.group(t("group.variation"))
                .button(t("action.nullMove"), cz.openchessdb.db.chess.San.NULL, t("action.nullMove.tip", key), on(pane, GamePane::nullMove))
                .button(t("action.promote"), Ribbon.Glyph.PROMOTE, t("action.promote.tip"), on(pane, g -> g.promote(g.current)))
                .button(t("action.deleteMove"), Ribbon.Glyph.CUT, t("action.deleteMove.tip"), on(pane, g -> g.deleteMove(g.current)));
    }

    /** The tab with the engines and the engine's comments, for the game given or for the chosen one. */
    private Ribbon.Tab analysisTab(Ribbon ribbon, GamePane pane, String key) {
        Ribbon.Tab analysis = ribbon.tab(t("ribbon.analysis"));
        analysis.group(t("group.engine"))
                .button(t("action.kibitzer"), Ribbon.Glyph.ENGINE, t("action.kibitzer.tip"), on(pane, GamePane::addKibitzer))
                .button(t("action.kibitzer.toggle"), Ribbon.Glyph.START_STOP, t("action.kibitzer.toggle.tip", key),
                        on(pane, GamePane::toggleKibitzers))
                .button(t("action.engines"), Ribbon.Glyph.ENGINES, t("action.engines.tip"), on(pane, g -> manageEngines()));
        analysis.group(t("group.game"))
                .button(t("action.annotate"), Ribbon.Glyph.ANNOTATE, t("action.annotate.tip"), on(pane, GamePane::annotateGame))
                .button(t("action.playout"), Ribbon.Glyph.MATCH, t("action.playout.tip"), on(pane, GamePane::playOut));
        return analysis;
    }

    /**
     * The ribbon of a game in a window of its own: what is done to the game itself - the game,
     * its comments and the engines. What is about databases stays in the main window.
     */
    Ribbon gameRibbon(GamePane pane) {
        String key = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "⌘" : "Ctrl+";
        Ribbon ribbon = new Ribbon();
        Ribbon.Tab game = ribbon.tab(t("group.game"));
        game.group(t("group.game"))
                .menuButton(t("action.game.new"), Ribbon.Glyph.GAME_NEW, t("action.game.new.tip", key), () -> {
                    choose(pane);
                    return newGameMenu();
                })
                .button(t("action.save"), Ribbon.Glyph.SAVE, t("action.save.tip", key), on(pane, g -> saveGame(g)))
                .button(t("action.gameData"), Ribbon.Glyph.GAME_DATA, t("action.gameData.tip", key), on(pane, GamePane::editGameData));
        game.group(t("group.clipboard"))
                .menuButton(t("action.copy"), Ribbon.Glyph.COPY, t("action.copy.tip", key), () -> {
                    JPopupMenu menu = new JPopupMenu();
                    menu.add(item(t("menu.copyGame"), pane::copyBoardGame));
                    menu.add(item(t("menu.copyFen"), pane::copyFen));
                    menu.add(item(t("menu.copyPicture"), pane::copyPicture));
                    return menu;
                });
        game.group(t("group.board"))
                .button(t("action.flip"), Ribbon.Glyph.FLIP, t("action.flip.tip", key), on(pane, GamePane::flipBoard))
                .button(t("action.play"), Ribbon.Glyph.PLAY, t("action.play.tip"), on(pane, GamePane::toggleAutoplay));
        game.group(t("group.engine"))
                .button(t("action.kibitzer.toggle"), Ribbon.Glyph.START_STOP, t("action.kibitzer.toggle.tip", key),
                        on(pane, GamePane::toggleKibitzers));
        annotateTab(ribbon, pane);
        analysisTab(ribbon, pane, key);
        return ribbon;
    }

    private Ribbon createRibbon() {
        String key = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "⌘" : "Ctrl+";
        Ribbon ribbon = new Ribbon();
        Ribbon.Tab home = ribbon.tab(t("ribbon.home"));
        home.group(t("group.database"))
                .button(t("action.db.new"), Ribbon.Glyph.DATABASE_NEW, t("action.db.new.tip"), this::newDatabase)
                .button(t("action.db.open"), Ribbon.Glyph.DATABASE_OPEN, t("action.db.open.tip", key), this::openDatabase)
                .menuButton(t("action.db.recent"), "\u21BA", t("action.db.recent.tip"), this::recentMenu)
                .button(t("action.db.close"), Ribbon.Glyph.DATABASE_CLOSE, t("action.db.close.tip"), this::closeActiveDatabase)
                .button(t("action.import"), Ribbon.Glyph.IMPORT, t("action.import.tip", key), this::importPgn)
                .button(t("action.export"), Ribbon.Glyph.EXPORT, t("action.export.tip"), this::exportPgn)
                .button(t("action.sources"), Ribbon.Glyph.SOURCES, t("action.sources.tip"), this::manageSources)
                .button(t("action.broadcast"), Ribbon.Glyph.BROADCAST, t("action.broadcast.tip"), this::openBroadcast)
                .menuButton(t("action.lesson"), Ribbon.Glyph.LESSON, t("action.lesson.tip"), this::lessonMenu)
                .button(t("action.print"), Ribbon.Glyph.PRINT, t("action.print.tip", key), () -> print(false));
        home.group(t("group.clipboard"))
                .menuButton(t("action.copy"), Ribbon.Glyph.COPY, t("action.copy.tip", key), this::copyMenu)
                .button(t("action.paste"), Ribbon.Glyph.PASTE, t("action.paste.tip", key), this::pasteGames);
        home.group(t("group.game"))
                .menuButton(t("action.game.new"), Ribbon.Glyph.GAME_NEW, t("action.game.new.tip", key), this::newGameMenu)
                .button(t("action.save"), Ribbon.Glyph.SAVE, t("action.save.tip", key), this::saveGame)
                .button(t("action.gameData"), Ribbon.Glyph.GAME_DATA, t("action.gameData.tip", key), () -> game().editGameData())
                .button(t("action.delete"), Ribbon.Glyph.DELETE, t("action.delete.tip"), this::deleteGame);
        home.group(t("group.search"))
                // one button: its dialog asks for a position too; the position alone is asked for with its key and from the list
                .button(t("action.find"), Ribbon.Glyph.SEARCH, t("action.find.tip", key), this::searchGames);
        home.group(t("group.board"))
                .button(t("action.flip"), Ribbon.Glyph.FLIP, t("action.flip.tip", key), () -> game().flipBoard())
                .button(t("action.play"), Ribbon.Glyph.PLAY, t("action.play.tip"), () -> game().toggleAutoplay());
        // the engine at hand where most of the work is done; all that is done with engines is on the Analysis tab
        home.group(t("group.engine"))
                .button(t("action.kibitzer.toggle"), Ribbon.Glyph.START_STOP, t("action.kibitzer.toggle.tip", key),
                        () -> game().toggleKibitzers());
        annotateTab(ribbon, null);
        analysisTab(ribbon, null, key).group(t("group.player"))
                .button(t("action.profile"), Ribbon.Glyph.PROFILE, t("action.profile.tip"), this::playerProfile);
        Ribbon.Tab maintenance = ribbon.tab(t("ribbon.maintenance"));
        maintenance.group(t("group.database"))
                .button(t("action.duplicates"), Ribbon.Glyph.DUPLICATES, t("action.duplicates.tip"), this::findDuplicates)
                .button(t("action.deleted"), Ribbon.Glyph.RESTORE, t("action.deleted.tip"), this::showDeleted)
                .button(t("action.clean"), Ribbon.Glyph.CLEAN, t("action.clean.tip"), () -> cleanGames(false))
                .button(t("action.compact"), Ribbon.Glyph.COMPACT, t("action.compact.tip"), this::compactDatabase)
                .button(t("action.db.delete"), Ribbon.Glyph.DELETE, t("action.db.delete.tip"), this::deleteDatabase);
        // a tab of its own: the Home tab has no room left for it in a window of ordinary width
        Ribbon.Tab settings = ribbon.tab(t("ribbon.settings"));
        settings.group(t("group.appearance"))
                .button(t("action.language"), Ribbon.Glyph.LANGUAGE, t("action.language.tip"), this::chooseLanguage)
                .button(t("action.theme"), Ribbon.Glyph.THEME, t("action.theme.tip"), this::toggleTheme)
                .button(t("action.font"), Ribbon.Glyph.FONT, t("action.font.tip"), this::chooseFont)
                .button(t("action.sounds"), Ribbon.Glyph.SOUND, t("action.sounds.tip"), this::soundSettings);
        settings.group(t("group.application"))
                .button(t("action.lichessToken"), Ribbon.Glyph.BROADCAST, t("action.lichessToken.tip"), this::askLichessToken)
                .button(t("action.update"), Ribbon.Glyph.UPDATE, t("action.update.tip"), () -> checkForUpdate(true))
                .button(t("action.log"), Ribbon.Glyph.LOG, t("action.log.tip"), () -> CrashDialog.showLogFolder(window()))
                .button(t("action.about"), Ribbon.Glyph.ABOUT, t("action.about.tip"), () -> AboutDialog.show(window()));
        return ribbon;
    }

    private static JMenuItem item(String text, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** Shows the games with the position on the board in the list of the chosen database, if the user asked for that. */
    private void followBoard() {
        DatabaseTab chosen = active();
        for (DatabaseTab tab : List.copyOf(open)) {
            // a list in a window of its own is to be seen all the time, one in a tab only when chosen
            if ((tab != chosen && !tab.detached) || game().loadingGame || !tab.games.followsBoard()) {
                continue;
            }
            String fen = game().current.board().toFen();
            if (!samePosition(fen, tab.searchedPosition)) {
                tab.searchedPosition = fen;
                reloadList(tab);
            }
        }
    }

    /** True if the two FENs (or nulls) mean the same position, whatever their move counters say. */
    private static boolean samePosition(String a, String b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        String[] x = a.trim().split("\\s+");
        String[] y = b.trim().split("\\s+");
        return java.util.Arrays.equals(x, 0, Math.min(4, x.length), y, 0, Math.min(4, y.length));
    }

    /** What {@link #saveState} shows: the state of the game in the editor with respect to its database. */
    enum SaveState { NEW, NEVER_SAVED, UNSAVED_CHANGES, SAVED }
    private void updateTitle() {
        game().updateSaveState();
        String game = game().gameId < 0 ? t("title.newGame") : t("title.game", game().gameId + 1);
        DatabaseTab of = game().gameTab != null ? game().gameTab : active(); // a saved game names its own database
        titleListener.accept("OpenChessDB \u2013 " + (of == null ? t("title.noDatabase") : of.name()) + " \u2013 " + game
                + (game().dirty ? " *" : ""));
    }

    // --- the game that commands act on, for the window frame and for tests in this package ---

    /** Asks what to do with unsaved changes; false means "stay here". */
    public boolean confirmLeavingGame() {
        for (GamePane pane : List.copyOf(games)) {
            if (pane.dirty) {
                choose(pane); // the question is about the game the user sees
                if (!pane.confirmLeavingGame()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Asks about the unsaved changes of those games of a database that are open; false means "stay here". */
    private boolean confirmLeavingGames(DatabaseTab of, int[] ids) {
        for (GamePane pane : List.copyOf(games)) {
            if (pane.gameTab == of && pane.dirty && java.util.Arrays.stream(ids).anyMatch(id -> id == pane.gameId)) {
                choose(pane);
                if (!pane.confirmLeavingGame()) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Asks about the unsaved changes of the games of a database; false means "stay here". */
    private boolean confirmLeavingGames(DatabaseTab of) {
        for (GamePane pane : List.copyOf(games)) {
            if (pane.gameTab == of && pane.dirty) {
                choose(pane);
                if (!pane.confirmLeavingGame()) {
                    return false;
                }
            }
        }
        return true;
    }

    BoardPanel board() {
        return game().board;
    }

    GameTree tree() {
        return game().tree;
    }

    NotationPane notation() {
        return game().notation;
    }

    KibitzerArea kibitzers() {
        return game().kibitzers;
    }

    OpeningTreePanel openingTree() {
        return game().openingTree;
    }

    /** The tab of an opening book in the game in front, or null. */
    OpeningTreePanel bookTree(Path file) {
        return game().bookTree(file);
    }

    OpeningTreePanel tablebase() {
        return game().tablebase;
    }

    MoveNode current() {
        return game().current;
    }

    boolean isDirty() {
        return game().dirty;
    }

    int gameId() {
        return game().gameId;
    }

    String detailsText() {
        return game().detailsText();
    }

    SaveState saveState() {
        return game().saveState();
    }

    String saveStateText() {
        return game().saveStateText();
    }

    boolean tablebaseShowing() {
        return game().tablebaseShowing();
    }

    void showTablebase() {
        game().showTablebase();
    }

    void showOpeningTree(boolean tree) {
        game().showOpeningTree(tree);
    }

    boolean fetchingMasterGames() {
        return game().fetchingMasterGames();
    }

    void select(MoveNode node) {
        game().select(node);
    }

    void goToStart() {
        game().goToStart();
    }

    void goBack() {
        game().goBack();
    }

    void goForward() {
        game().goForward();
    }

    void goToEnd() {
        game().goToEnd();
    }

    void undo() {
        game().undo();
    }

    void redo() {
        game().redo();
    }

    void flipBoard() {
        game().flipBoard();
    }

    GamePane startGame(GameTree game) {
        return beginGame(game(), game);
    }

    /**
     * Begins a new game. It never takes the place of a game that is open: asked for from a game
     * of a multiboard it is another board there, as long as the multiboard has room, and
     * otherwise it gets a tab of its own. Only an empty new game nothing was done to gives way.
     */
    private GamePane beginGame(GamePane from, GameTree game) {
        GamePane pane;
        if (games.contains(from) && from.untouched() && roundOf(from) == null) { // not a game of a broadcast that has not begun
            pane = from;
        } else if (games.contains(from) && from.multiboard != null && from.multiboard.members().size() < MultiBoard.MOST
                && roundOf(from.multiboard) == null) { // the boards of a broadcast are for its games only
            MultiBoard several = from.multiboard;
            pane = new GamePane(host, several);
            games.add(pane);
            several.add(pane);
            arrangingGames = true;
            try {
                tabOf(several, -1);
            } finally {
                arrangingGames = false;
            }
            orderGamesAsTabs();
        } else {
            pane = addGame();
        }
        pane.setGame(game, -1, null);
        chosen = null;
        choose(pane);
        pane.focusBoard();
        return pane;
    }

    void setSymbol(MoveNode node, int nag) {
        game().setSymbol(node, nag);
    }

    void setEvaluation(MoveNode node, int nag) {
        game().setEvaluation(node, nag);
    }

    void promote(MoveNode node) {
        game().promote(node);
    }

    void deleteMove(MoveNode node) {
        game().deleteMove(node);
    }

    void removeComments(boolean variations) {
        game().removeComments(variations);
    }

    void annotated(Annotator.Result result, boolean clear) {
        game().annotated(result, clear);
    }

    // --- for tests in this package ---

    /** The game list of the database whose tab is chosen, or null without a database. */
    GameListPanel games() {
        DatabaseTab tab = active();
        return tab == null ? null : tab.games;
    }

    JTabbedPane databaseTabs() {
        return databases;
    }

    /** The database whose tab is chosen, or null when none is open. */
    private DatabaseTab active() {
        if (front != null) {
            return front;
        }
        int i = databases.getSelectedIndex();
        if (i >= 0) {
            return tabAt(i);
        }
        // no tabs are left: the commands of the main window act on a database in a window, the first of them
        return open.stream().filter(tab -> tab.detached).findFirst().orElse(null);
    }

    /**
     * The database in a window of its own that the user works in, or null while they work in the
     * main window: there the database of the chosen tab is the one that commands act on.
     */
    private DatabaseTab front;

    private DatabaseTab tabAt(int index) {
        Component list = databases.getComponentAt(index);
        for (DatabaseTab tab : open) {
            if (tab.games == list) {
                return tab;
            }
        }
        throw new IllegalStateException("a tab without a database");
    }

    /** Which of the three faces the place of the game lists shows: no database, the tabs, or a note that all are in windows. */
    private void showListArea() {
        listCards.show(listArea, open.isEmpty() ? "none" : databases.getTabCount() == 0 ? "windows" : "tabs");
    }

    /** Whether the database in the directory has a window of its own. */
    public boolean isDetached(Path dir) {
        return open.stream().anyMatch(tab -> tab.isAt(dir) && tab.detached);
    }

    /** Moves the game list of the database in the directory into a window of its own; false if it is not open. */
    public boolean detach(Path dir) {
        for (DatabaseTab tab : open) {
            if (tab.isAt(dir)) {
                detach(tab, null);
                return true;
            }
        }
        return false;
    }

    /** Brings the game list of the database in the directory back among the tabs; false if it is not open. */
    boolean attach(Path dir) {
        for (DatabaseTab tab : open) {
            if (tab.isAt(dir)) {
                attach(tab);
                return true;
            }
        }
        return false;
    }

    /**
     * Moves the game list of a database out of the tabs into a window of its own. The board stays
     * the one of the main window: a game opened from the list is shown there.
     *
     * @param where the place on the screen for the middle of the window's title, or null for one by the main window
     */
    private void detach(DatabaseTab tab, java.awt.Point where) {
        if (tab.detached || !open.contains(tab)) {
            return;
        }
        Dimension size = new Dimension(Math.max(700, tab.games.getWidth()), Math.max(320, tab.games.getHeight() + 40));
        databases.remove(tab.games);
        tab.detached = true;
        front = tab; // as if its window had come to the front, which it does where there are windows
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            Window main = window();
            javax.swing.JFrame frame = new javax.swing.JFrame(tab.name() + " \u2013 OpenChessDB");
            if (main != null) {
                frame.setIconImages(main.getIconImages());
            }
            frame.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosing(java.awt.event.WindowEvent e) {
                    attach(tab); // closing the window does not close the database
                }

                @Override
                public void windowActivated(java.awt.event.WindowEvent e) {
                    if (tab.detached && front != tab) {
                        front = tab;
                        activeChanged();
                    }
                }
            });
            frame.setContentPane(tab.games);
            frame.setSize(size);
            if (where != null) {
                frame.setLocation(where.x - size.width / 2, where.y - 12);
            } else {
                frame.setLocationRelativeTo(main);
            }
            tab.window = frame;
            frame.setVisible(true);
        }
        showListArea();
        activeChanged();
    }

    /** Brings a game list that has a window of its own back among the tabs, and chooses its tab. */
    private void attach(DatabaseTab tab) {
        if (!tab.detached) {
            return;
        }
        leaveWindow(tab);
        int at = 0; // among the tabs in the order the databases were opened in
        for (DatabaseTab other : open) {
            if (other == tab) {
                break;
            }
            if (!other.detached) {
                at++;
            }
        }
        databases.insertTab(tab.name(), null, tab.games, tab.path().toAbsolutePath().toString(), at);
        markReference();
        front = null; // the list that came back is the one to work with, until another window comes to the front
        databases.setSelectedIndex(at);
        showListArea();
        activeChanged();
    }

    /** Takes the game list out of its window and closes the window. */
    private void leaveWindow(DatabaseTab tab) {
        tab.detached = false;
        if (front == tab) {
            front = null;
        }
        if (tab.window != null) {
            tab.window.setContentPane(new JPanel());
            tab.window.dispose();
            tab.window = null;
        }
    }

    /** The main window came to the front: commands act on the database of the chosen tab again. */
    private final java.awt.event.WindowListener mainWindow = new java.awt.event.WindowAdapter() {
        @Override
        public void windowActivated(java.awt.event.WindowEvent e) {
            if (front != null) {
                front = null;
                activeChanged();
            }
            // the ribbon and the keys of the main window are for the game of the tab in front there; the
            // games in windows have ribbons of their own
            // - but a list that follows the board stays as it is until the game moves: the click that
            // brought the window to the front may be one on a row of that list
            if (inFront() != null) {
                choose(inFront(), false);
            }
        }
    };
    private Window listenedTo;

    private void manageEngines() {
        EngineDialog.show(window());
    }

    /** Opens the game listed below the one on the board. */
    void nextGame() {
        stepGame(1);
    }

    /** Opens the game listed above the one on the board. */
    void previousGame() {
        stepGame(-1);
    }

    private void stepGame(int step) {
        DatabaseTab tab = active();
        if (tab == null) {
            return;
        }
        int id = tab.games.neighbour(game().gameTab == tab ? game().gameId : -1, step);
        // a game that is open in another tab is passed over: the keys go through the list in the tab they are pressed in
        // and so is a deleted game, which the list shows crossed out
        while (id >= 0 && (paneHolding(tab, id) != null && paneHolding(tab, id) != game() || tab.games.passedOver(id))) {
            id = tab.games.neighbour(id, step);
        }
        if (id < 0) {
            return;
        }
        openGame(id);
        if (game().gameTab == tab && game().gameId == id) { // not if the user chose to stay with an unsaved game
            tab.games.select(id);
        }
    }

    /** What the New game button offers: the kinds of a new game. */
    private JPopupMenu newGameMenu() {
        return game().newGameMenu();
    }

    /**
     * Enter in the list of games: every selected game gets a tab of its own, and the list keeps
     * the focus - so that the keys go on to the next game there, not to the board.
     */
    /** Opens the game in place of the one in front; a board of a multiboard and a game in a window of its own keep theirs. */
    private void openHere(int id) {
        if (game().multiboard != null || game().detached) {
            openGameInTab(id);
        } else {
            openGame(id);
        }
    }

    private void openFromList(boolean inTabs) {
        DatabaseTab tab = active();
        int[] ids = tab == null ? new int[0] : tab.games.selectedGames();
        if (ids.length > 0) {
            if (inTabs || ids.length > 1) {
                openGamesInTabs(ids);
            } else {
                openHere(ids[0]);
            }
            tab.games.table().requestFocusInWindow();
        }
    }

    /** Asks whose profile is wanted, makes it from the games of the database in front, and shows the report. */
    private void playerProfile() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("action.profile"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            PlayerProfileDialog.Request request = PlayerProfileDialog.ask(window(), tab.db, profileName(tab),
                    tab.games.listedGames().length < tab.db.gameCount());
            if (request == null) {
                return;
            }
            PlayerProfileDialog.Outcome outcome = PlayerProfileDialog.run(window(), tab.db, request,
                    request.listed() ? tab.games.listedGames() : null);
            if (outcome != null) {
                PlayerProfileDialog.show(window(), outcome, ids -> showGames(tab, ids));
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.profile"), e);
        }
    }

    /** The name the question for a profile starts with: a player of the selected game, or what the list is filtered by. */
    private static String profileName(DatabaseTab tab) throws IOException {
        String filter = tab.games.filterText() == null ? "" : tab.games.filterText().trim();
        int[] selected = tab.games.selectedGames();
        if (selected.length == 0) {
            return filter;
        }
        cz.openchessdb.db.GameInfo info = tab.db.info(selected[0]);
        String wanted = filter.toLowerCase(java.util.Locale.ROOT);
        boolean black = !filter.isEmpty() && info.black().toLowerCase(java.util.Locale.ROOT).contains(wanted)
                && !info.white().toLowerCase(java.util.Locale.ROOT).contains(wanted);
        return black ? info.black() : info.white();
    }

    /** The ids of the games the list of the database in front shows. */
    int[] listedGames() {
        return active().games.listedGames();
    }

    void showGames(int[] ids) {
        showGames(active(), ids);
    }

    /** Lists the games with these ids in the tab: those behind a number of a player's profile. */
    void showGames(DatabaseTab tab, int[] ids) {
        if (!open.contains(tab)) {
            return; // the database was closed while its profile was showing
        }
        try {
            showGames(tab, tab.db.games(ids), "profile.shown");
        } catch (IOException | RuntimeException e) {
            error(t("error.list"), e);
        }
    }

    /** Lists just these games in the tab, and says so in the status line with the text of the key. */
    private void showGames(DatabaseTab tab, cz.openchessdb.db.GameList games, String said) {
        {
            // the list shows these games now, not what was searched for: a position searched before is not jumped to,
            // and the mark of a filter offers the way back to all games
            tab.searchedPosition = null;
            tab.found = null; // nor the place where moves or a theme searched before were found
            tab.within = null;
            tab.games.setPositionSearchActive(false);
            tab.games.setFilterActive(true);
            tab.games.setGames(games);
            status.setText(switch (said) {
                case "duplicates.shown" -> t("duplicates.shown", games.size());
                case "deleted.shown" -> t("deleted.shown", games.size());
                default -> t("profile.shown", games.size());
            });
        }
    }

    // --- maintenance of the database ---

    /**
     * Writes the database in front anew without its deleted games, after a warning that this cannot
     * be taken back. The database is closed for it and opened again when it is done.
     */
    private void compactDatabase() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("compact.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (downloads.containsKey(tab.db)) {
            JOptionPane.showMessageDialog(window(), t("compact.busy"), t("compact.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int deleted, games = tab.db.gameCount();
        try {
            deleted = tab.db.deletedGames().size();
        } catch (IOException | RuntimeException e) {
            error(t("error.compact"), e);
            return;
        }
        Object[] choices = {t("compact.go"), t("compact.cancel")};
        if (JOptionPane.showOptionDialog(window(), t("compact.ask", tab.name(), deleted), t("compact.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, choices, choices[1]) != 0) {
            return;
        }
        if (!confirmLeavingGames(tab)) {
            return;
        }
        // the games of the database that are open, each with the id it has there now
        Map<GamePane, Integer> editorsGames = new java.util.LinkedHashMap<>();
        for (GamePane pane : this.games) {
            if (pane.gameTab == tab && pane.gameId >= 0) {
                editorsGames.put(pane, pane.gameId);
            }
        }
        Path path = tab.path();
        java.awt.Point window = tab.detached && tab.window != null ? tab.window.getLocation() : null;
        compacting = true; // nothing may open the database meanwhile, see update()
        close(tab);

        JDialog progress = new JDialog(window(), t("compact.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JLabel label = new JLabel(t("compact.progress", 0, games + deleted));
        JProgressBar bar = new JProgressBar(0, Math.max(1, games + deleted));
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        progress.setContentPane(p);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.pack();
        progress.setSize(Math.max(420, progress.getWidth()), progress.getHeight());
        progress.setLocationRelativeTo(window());
        SwingWorker<ChessDatabase.Compacted, Integer> worker = new SwingWorker<>() {
            @Override
            protected ChessDatabase.Compacted doInBackground() throws IOException {
                return ChessDatabase.compact(path, new ChessDatabase.CompactListener() {
                    @Override
                    public void gamesCopied(int done, int of) {
                        publish(done);
                    }

                    @Override
                    public void indexingPositions() {
                        publish(-1);
                    }
                });
            }

            @Override
            protected void process(List<Integer> copied) {
                int n = copied.get(copied.size() - 1);
                if (n < 0) {
                    bar.setIndeterminate(true);
                    label.setText(t("compact.indexing"));
                } else {
                    bar.setValue(n);
                    label.setText(t("compact.progress", n, games + deleted));
                }
            }

            @Override
            protected void done() {
                progress.dispose();
                ChessDatabase.Compacted compacted = null;
                try {
                    compacted = get();
                } catch (Exception e) {
                    error(t("error.compact"), e.getCause() != null ? e.getCause() : e);
                }
                try {
                    compacted(path, compacted, editorsGames);
                } finally {
                    compacting = false;
                }
                DatabaseTab again = active();
                if (window != null && again != null && again.isAt(path) && !again.detached) {
                    detach(again, window); // it had a window of its own: there it is again
                }
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    /**
     * Opens a database again after its compaction, and the game that was in the editor with it.
     *
     * @param compacted   what the compaction did, or null if it failed and the database is as it was
     * @param editorsGame the id the game in the editor had in the database before, -1 if it was not of this database
     */
    void compacted(Path path, ChessDatabase.Compacted compacted, int editorsGame) {
        compacted(path, compacted, editorsGame < 0 ? Map.of() : Map.of(game(), editorsGame));
    }

    /** @param editorsGames the games of the database that were open, each with the id it had there before */
    private void compacted(Path path, ChessDatabase.Compacted compacted, Map<GamePane, Integer> editorsGames) {
        openDatabase(path);
        DatabaseTab tab = active();
        if (tab == null || !tab.isAt(path)) {
            return; // it did not open: that was said already
        }
        GamePane front = game();
        editorsGames.forEach((pane, editorsGame) -> {
            int id = compacted != null && editorsGame >= compacted.newIds().length ? -1
                    : compacted == null ? editorsGame : compacted.newIds()[editorsGame];
            if (id >= 0 && games.contains(pane)) {
                choose(pane);
                openGame(id);
            }
        });
        choose(front);
        if (compacted != null) {
            LOG.info("Compacted {}: {} deleted games removed, {} -> {} bytes", path, compacted.removed(), compacted.bytesBefore(), compacted.bytesAfter());
            status.setText(compactedText(compacted));
        }
    }

    /**
     * What a compaction did, for the status line. The database may have grown: the positions of
     * the games added last are kept in memory until they are enough for the index on the disk,
     * and a compaction writes that index whole - which is said then, lest the sizes look swapped.
     */
    static String compactedText(ChessDatabase.Compacted compacted) {
        double before = compacted.bytesBefore() / 1048576.0, after = compacted.bytesAfter() / 1048576.0;
        return compacted.bytesAfter() > compacted.bytesBefore() ? t("compact.done.larger", compacted.removed(), before, after)
                : t("compact.done", compacted.removed(), before, after);
    }

    /** Deletes the database in front from the disk - its folder with all that is in it - after a warning that this cannot be taken back. */
    private void deleteDatabase() {
        askAndDeleteDatabase(active());
    }

    /** The same for a database that was pointed at, like the one whose tab was clicked with the right button. */
    private void askAndDeleteDatabase(DatabaseTab tab) {
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("dbdelete.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!mayBeDeleted(tab)) {
            // the main database is not one to lose by a slip: it has to stop being the main one first
            JOptionPane.showMessageDialog(window(), t("dbdelete.main", tab.name()), t("dbdelete.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        GameSource source = SourceList.ofDatabase(tab.path());
        if (downloads.containsKey(tab.db) || source != null) {
            // games are downloaded into it, now or the next time: it would only come back
            JOptionPane.showMessageDialog(window(), t("dbdelete.source", source == null ? tab.name() : source.toString()),
                    t("dbdelete.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] choices = {t("dbdelete.go"), t("compact.cancel")};
        if (JOptionPane.showOptionDialog(window(), t("dbdelete.ask", tab.path().toString(), tab.db.gameCount()), t("dbdelete.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, choices, choices[1]) != 0) {
            return;
        }
        if (!confirmLeavingGames(tab)) {
            return;
        }
        try {
            deleteDatabase(tab);
        } catch (IOException | RuntimeException e) {
            error(t("error.dbDelete"), e);
        }
    }

    /** Whether a database may be deleted from the disk at all: the main database may not. */
    boolean mayBeDeleted(DatabaseTab tab) {
        return tab != reference;
    }

    /** Closes the database and deletes its folder. */
    void deleteDatabase(DatabaseTab tab) throws IOException {
        if (!mayBeDeleted(tab)) {
            throw new IOException("The main database is not deleted: " + tab.path());
        }
        Path dir = tab.path();
        if (!ChessDatabase.isDatabase(dir)) {
            throw new IOException("Not a database: " + dir); // never a folder of something else
        }
        if (!close(tab)) {
            throw new IOException("The database could not be closed, and so it was not deleted: " + dir);
        }
        List<Path> files;
        try (java.util.stream.Stream<Path> walk = Files.walk(dir)) {
            // what is in a folder before the folder; the two files that make it a database last of them, so that
            // a deletion that stops half way leaves a database that can be opened and deleted once more
            java.util.Set<Path> last = java.util.Set.of(dir.resolve("manifest"), dir.resolve("games.hdr"));
            files = walk.sorted(java.util.Comparator.comparing((Path p) -> p.equals(dir) ? 2 : last.contains(p) ? 1 : 0)
                    .thenComparing(java.util.Comparator.reverseOrder())).toList();
        }
        for (Path file : files) {
            Files.delete(file);
        }
        LOG.info("Deleted the database {} from the disk", dir);
        status.setText(t("dbdelete.done", dir.toString()));
    }

    /**
     * Takes out of the games what the user ticks - clock times, evaluations, comments, variations,
     * symbols, extra tags: out of those selected in the list, or out of all games of the database
     * in front. Asks first; the moves of the games stay as they are.
     */
    private void cleanGames(boolean selected) {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("clean.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int[] ids;
        if (selected) {
            ids = tab.games.selectedLiveGames();
        } else {
            try {
                java.util.BitSet deleted = tab.db.deletedIds();
                ids = java.util.stream.IntStream.range(0, tab.db.gameCount()).filter(id -> !deleted.get(id)).toArray();
            } catch (IOException | RuntimeException e) {
                error(t("error.clean"), e);
                return;
            }
        }
        if (ids.length == 0) {
            JOptionPane.showMessageDialog(window(), t("clean.nothing"), t("clean.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        GameTree.Cleaning what = GamePane.askCleaning(window(), selected ? t("clean.askGames", ids.length) : t("clean.askDatabase", ids.length),
                t("clean.warning"));
        if (what == null || !confirmLeavingGames(tab, ids)) {
            return;
        }
        JDialog progress = new JDialog(window(), t("clean.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JLabel label = new JLabel(t("clean.progress", 0, ids.length));
        JProgressBar bar = new JProgressBar(0, ids.length);
        JButton cancel = new JButton(t("clean.cancel"));
        java.util.concurrent.atomic.AtomicBoolean stopped = new java.util.concurrent.atomic.AtomicBoolean();
        cancel.addActionListener(e -> stopped.set(true));
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        south.add(cancel);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 14, 20));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(south, BorderLayout.SOUTH);
        progress.setContentPane(p);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.pack();
        progress.setSize(Math.max(420, progress.getWidth()), progress.getHeight());
        progress.setLocationRelativeTo(window());
        SwingWorker<int[], Integer> worker = new SwingWorker<>() {
            @Override
            protected int[] doInBackground() throws IOException {
                return clean(tab, ids, what, done -> {
                    publish(done);
                    return !stopped.get();
                });
            }

            @Override
            protected void process(List<Integer> chunks) {
                int done = chunks.get(chunks.size() - 1);
                bar.setValue(done);
                label.setText(t("clean.progress", done, ids.length));
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    int[] result = get();
                    cleaned(tab, ids);
                    LOG.info("Cleaned {} of {} games of {} ({}); {} could not be read", result[0], ids.length, tab.path(), what, result[1]);
                    status.setText(result[1] > 0 ? t("clean.doneSkipped", result[0], result[1]) : t("clean.done", result[0]));
                } catch (Exception e) {
                    cleaned(tab, ids);
                    error(t("error.clean"), e.getCause() instanceof Exception cause ? cause : e);
                }
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    /**
     * Cleans the games of a database one after another; a game that is as it was is not written.
     *
     * @param goOn told how many games are seen to, now and then; false from it stops the work
     * @return how many games were changed, and how many could not be read and were left as they are
     */
    static int[] clean(DatabaseTab tab, int[] ids, GameTree.Cleaning what, java.util.function.IntPredicate goOn) throws IOException {
        int changed = 0, skipped = 0;
        for (int i = 0; i < ids.length; i++) {
            if (i % 64 == 0 && !goOn.test(i)) {
                break;
            }
            try {
                if (tab.db.isDeleted(ids[i])) {
                    continue;
                }
                GameTree tree = GameTree.of(tab.db.game(ids[i]));
                if (tree.clean(what)) {
                    tab.db.replaceGame(ids[i], tree.toPgn());
                    changed++;
                }
            } catch (RuntimeException | cz.openchessdb.db.InvalidGameException e) {
                skipped++;
                LOG.info("Game {} of {} was not cleaned: {}", ids[i] + 1, tab.path(), e.toString());
            }
        }
        goOn.test(ids.length);
        return new int[] {changed, skipped};
    }

    /** After a cleaning: the list says what the games are like now, and so do the boards that show them unchanged. */
    private void cleaned(DatabaseTab tab, int[] ids) {
        if (!open.contains(tab)) {
            return;
        }
        reloadList(tab);
        java.util.BitSet seen = new java.util.BitSet();
        for (int id : ids) {
            seen.set(id);
        }
        for (GamePane pane : List.copyOf(games)) {
            if (pane.gameTab == tab && pane.gameId >= 0 && seen.get(pane.gameId) && !pane.dirty) {
                try {
                    pane.setGame(GameTree.of(tab.db.game(pane.gameId)), pane.gameId, tab);
                } catch (IOException | RuntimeException e) {
                    LOG.info("Game {} was not shown anew after the cleaning: {}", pane.gameId + 1, e.toString());
                }
            }
        }
    }

    /** Lists the deleted games of the database in front; the list's menu brings them back. */
    void showDeleted() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("action.deleted"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        try {
            cz.openchessdb.db.GameList deleted = tab.db.deletedGames();
            if (deleted.isEmpty()) {
                JOptionPane.showMessageDialog(window(), t("deleted.none"), t("action.deleted"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            showGames(tab, deleted, "deleted.shown");
            tab.games.setDeletedOnly();
        } catch (IOException | RuntimeException e) {
            error(t("error.list"), e);
        }
    }

    /** Brings back the deleted games among those selected in the list. */
    void restoreGames() {
        DatabaseTab tab = active();
        if (tab == null) {
            return;
        }
        try {
            List<Integer> deleted = new ArrayList<>();
            for (int id : tab.games.selectedGames()) {
                if (tab.db.isDeleted(id)) {
                    deleted.add(id);
                }
            }
            int[] ids = deleted.stream().mapToInt(Integer::intValue).toArray();
            if (ids.length <= 256) {
                tab.db.restoreGames(ids);
                restored(tab, ids.length, null);
                return;
            }
            // many: the index of positions is built anew, which takes its time in a large database
            JDialog progress = new JDialog(window(), t("action.deleted"), Dialog.ModalityType.APPLICATION_MODAL);
            JProgressBar bar = new JProgressBar();
            bar.setIndeterminate(true);
            JPanel p = new JPanel(new BorderLayout(0, 10));
            p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
            p.add(new JLabel(t("restore.progress", ids.length)), BorderLayout.NORTH);
            p.add(bar, BorderLayout.CENTER);
            progress.setContentPane(p);
            progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
            progress.pack();
            progress.setSize(Math.max(420, progress.getWidth()), progress.getHeight());
            progress.setLocationRelativeTo(window());
            SwingWorker<Void, Void> worker = new SwingWorker<>() {
                @Override
                protected Void doInBackground() throws IOException {
                    tab.db.restoreGames(ids);
                    return null;
                }

                @Override
                protected void done() {
                    progress.dispose();
                    Exception failed = null;
                    try {
                        get();
                    } catch (Exception e) {
                        failed = e.getCause() instanceof Exception cause ? cause : e;
                    }
                    restored(tab, ids.length, failed);
                }
            };
            worker.execute();
            progress.setVisible(true);
        } catch (IOException | RuntimeException e) {
            restored(tab, 0, e);
        }
    }

    private void restored(DatabaseTab tab, int games, Exception failed) {
        if (!open.contains(tab)) {
            return;
        }
        reloadList(tab);
        if (failed != null) {
            error(t("error.restore"), failed);
        } else {
            LOG.info("Restored {} deleted games of {}", games, tab.path());
            status.setText(t("restore.done", games));
        }
    }

    /** Looks for the games that are in the database in front more than once, and offers to list or delete the copies. */
    private void findDuplicates() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("duplicates.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        javax.swing.JCheckBox beginnings = new javax.swing.JCheckBox(t("duplicates.beginnings"), true);
        if (JOptionPane.showConfirmDialog(window(), new Object[] {t("duplicates.ask", tab.db.gameCount()), beginnings},
                t("duplicates.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        int games = tab.db.gameCount();
        JDialog progress = new JDialog(window(), t("duplicates.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JLabel label = new JLabel(t("duplicates.progress", 0, games));
        JProgressBar bar = new JProgressBar(0, Math.max(1, games));
        JButton cancel = new JButton(t("duplicates.cancel"));
        java.util.concurrent.atomic.AtomicBoolean stopped = new java.util.concurrent.atomic.AtomicBoolean();
        cancel.addActionListener(e -> stopped.set(true));
        JPanel south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        south.add(cancel);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 14, 20));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(south, BorderLayout.SOUTH);
        progress.setContentPane(p);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.pack();
        progress.setSize(Math.max(420, progress.getWidth()), progress.getHeight());
        progress.setLocationRelativeTo(window());
        boolean shorter = beginnings.isSelected();
        SwingWorker<Duplicates.Found, Integer> worker = new SwingWorker<>() {
            @Override
            protected Duplicates.Found doInBackground() throws IOException {
                return Duplicates.find(tab.db, null, shorter, (done, of) -> publish(done), stopped::get);
            }

            @Override
            protected void process(List<Integer> examined) {
                int n = examined.get(examined.size() - 1);
                bar.setValue(n);
                label.setText(t("duplicates.progress", n, games));
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    duplicatesFound(tab, get());
                } catch (Exception e) {
                    error(t("error.duplicates"), e.getCause() != null ? e.getCause() : e);
                }
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    /** Says what the search for copies found, and lists or deletes them as the user chooses. */
    private void duplicatesFound(DatabaseTab tab, Duplicates.Found found) {
        if (!open.contains(tab)) {
            return;
        }
        LOG.info("Duplicates in {}: {} copies of {} games, {} games examined", tab.path(), found.count(), found.groups().size(), found.examined());
        String stopped = found.complete() ? "" : "\n" + t("duplicates.stopped");
        if (found.groups().isEmpty()) {
            JOptionPane.showMessageDialog(window(), t("duplicates.none", found.examined()) + stopped, t("duplicates.title"),
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object[] choices = {t("duplicates.show"), t("duplicates.delete"), t("duplicates.close")};
        int choice = JOptionPane.showOptionDialog(window(), t("duplicates.found", found.count(), found.groups().size(), found.examined()) + stopped,
                t("duplicates.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
        try {
            if (choice == 0) {
                showGames(tab, tab.db.games(found.all()), "duplicates.shown");
            } else if (choice == 1) {
                int[] copies = found.duplicates();
                // the game in the editor may be one of them: what was done to it since it was saved is not thrown away unasked
                if (!confirmLeavingGames(tab, copies)) {
                    return;
                }
                deleteGames(tab, copies);
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.gameDelete"), e);
            reloadList(tab);
        }
    }

    /**
     * Has an engine look at every position of the line and turns what it finds into notes.
     *
     * @param command the engine: the program and its arguments
     * @param millis  how long the engine looks at each position
     */
    static Annotator.Result annotations(Annotator.Line line, List<String> command, int threads, int hashMb, long millis,
            boolean white, boolean black, Annotator.Show show, Annotator.Progress progress) throws IOException, InterruptedException {
        return annotations(line, command, threads, hashMb, List.of(), millis, white, black, show, progress);
    }

    /** As above, for an engine that is told more when it starts: its tablebases and further options. */
    static Annotator.Result annotations(Annotator.Line line, List<String> command, int threads, int hashMb, List<String> setup,
            long millis, boolean white, boolean black, Annotator.Show show, Annotator.Progress progress)
            throws IOException, InterruptedException {
        return annotations(line, command, threads, hashMb, setup, millis, white, black, show, 1, progress);
    }

    /** As above, from the move of a number on: the moves before it are not looked at and get no notes. */
    static Annotator.Result annotations(Annotator.Line line, List<String> command, int threads, int hashMb, List<String> setup,
            long millis, boolean white, boolean black, Annotator.Show show, int fromMove, Annotator.Progress progress)
            throws IOException, InterruptedException {
        try (cz.openchessdb.analysis.EngineEvaluator evaluator =
                cz.openchessdb.analysis.EngineEvaluator.start(command, threads, hashMb, setup, millis)) {
            return Annotator.comment(line, Annotator.evaluate(line, evaluator, progress, Annotator.fromPly(line, fromMove)),
                    new Annotator.Options(white, black, evaluator.name(), millis / 1000.0, show));
        }
    }

    /** Hears how far the commenting of several games got. */
    interface AnnotatingGames {
        void at(int game, int of, int position, int positions);
    }

    /**
     * Has an engine comment games of a database one after another and writes each back with its notes.
     *
     * @return how many games were commented, and how many were left as they are: without moves, or not to be read
     */
    static int[] annotateGames(DatabaseTab tab, int[] ids, Annotator.Evaluator evaluator, String engine, GamePane.Annotation how,
            AnnotatingGames progress) throws IOException, InterruptedException {
        int done = 0, skipped = 0;
        for (int i = 0; i < ids.length; i++) {
            int at = i;
            progress.at(at, ids.length, 0, 0);
            try {
                if (tab.db.isDeleted(ids[i])) {
                    continue;
                }
                GameTree tree = GameTree.of(tab.db.game(ids[i]));
                Annotator.Line line = Annotator.mainLine(tree);
                int from = Annotator.fromPly(line, how.fromMove());
                if (from >= line.moves().size()) {
                    skipped++; // no moves, or none from that move on
                    continue;
                }
                if (tree.isChess960() && evaluator instanceof cz.openchessdb.analysis.EngineEvaluator engineOf && !engineOf.knowsChess960()) {
                    skipped++; // a game this engine cannot be asked about: the others are commented all the same
                    LOG.info("Game {} of {} was not commented: the engine does not know Chess960", ids[i] + 1, tab.path());
                    continue;
                }
                Annotator.Result result = Annotator.comment(line, Annotator.evaluate(line, evaluator,
                        (position, of) -> progress.at(at, ids.length, position, of), from),
                        new Annotator.Options(how.white(), how.black(), engine, how.perMove(), how.show()));
                if (how.clear()) {
                    tree.strip();
                }
                Annotator.apply(tree, result);
                tab.db.replaceGame(ids[i], tree.toPgn());
                done++;
            } catch (RuntimeException | cz.openchessdb.db.InvalidGameException e) {
                skipped++;
                LOG.info("Game {} of {} was not commented: {}", ids[i] + 1, tab.path(), e.toString());
            }
        }
        return new int[] {done, skipped};
    }

    // --- the database kept for comparing ---

    /** The database kept for comparing: a tab beside the opening tree shows what its games played in the position on the board. */
    private DatabaseTab reference;
    /** The colour of the tab of that database. */
    private static final java.awt.Color REFERENCE = new java.awt.Color(0xC2571A);

    private static String rememberedReference() {
        try {
            return java.util.prefs.Preferences.userRoot().node("cz/openchessdb").get("reference.db", "");
        } catch (RuntimeException e) {
            return "";
        }
    }

    DatabaseTab reference() {
        return reference;
    }

    /**
     * Makes a database the one kept for comparing, in place of any other, or none with null.
     *
     * @param remember whether that is what the user asked for, to be so at the next start too
     */
    void setReference(DatabaseTab tab, boolean remember) {
        reference = tab;
        if (remember) {
            try {
                java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
                if (tab == null) {
                    prefs.remove("reference.db");
                } else {
                    prefs.put("reference.db", tab.path().toAbsolutePath().toString());
                }
            } catch (RuntimeException e) {
                // for this session only
            }
            status.setText(tab == null ? t("reference.off") : t("reference.on", tab.name()));
        }
        markReference();
        for (GamePane pane : games) {
            pane.showReference(tab == null ? null : tab.db, tab == null ? null : tab.name());
        }
    }

    /** The tab of the database kept for comparing in a colour of its own, the others as usual. */
    private void markReference() {
        for (int i = 0; i < databases.getTabCount(); i++) {
            boolean marked = reference != null && databases.getComponentAt(i) == reference.games;
            databases.setForegroundAt(i, marked ? REFERENCE : null);
            databases.setBackgroundAt(i, marked ? new java.awt.Color(REFERENCE.getRed(), REFERENCE.getGreen(), REFERENCE.getBlue(), 40) : null);
        }
    }

    /** More games than this are merged into one only after the user said so: they make a game that is hard to read. */
    static final int MERGED_AT_MOST = 200;

    /**
     * Merges the games selected in the list of the database in front into one game, as a
     * repertoire is kept, and opens it as a new game that is not saved yet. The games themselves
     * stay as they are.
     */
    private void mergeGames() {
        DatabaseTab tab = active();
        int[] ids = tab == null ? new int[0] : tab.games.selectedLiveGames();
        if (ids.length < 2) {
            JOptionPane.showMessageDialog(window(), t("merge.few"), t("merge.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // any number goes, but many make a game that is hard to read: that many are merged only when the user says so
        if (ids.length > MERGED_AT_MOST && JOptionPane.showConfirmDialog(window(), t("merge.many", ids.length), t("merge.title"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            GameTree.Merged merged = merged(tab, ids);
            GamePane pane = startGame(merged.tree());
            pane.dirty = true; // a game that is nowhere yet: closing it asks
            host.gameChanged(pane);
            status.setText(merged.leftOut() > 0 ? t("merge.doneLeftOut", ids.length - merged.leftOut(), merged.leftOut())
                    : t("merge.done", ids.length));
        } catch (IOException | RuntimeException e) {
            error(t("merge.failed"), e);
        }
    }

    /** The games of a database as one game; see {@link GameTree#merge}. */
    static GameTree.Merged merged(DatabaseTab tab, int[] ids) throws IOException {
        List<GameTree> games = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        for (int id : ids) {
            GameTree game = GameTree.of(tab.db.game(id));
            games.add(game);
            Map<String, String> tags = game.tags();
            StringBuilder label = new StringBuilder(known(tags.get("White"), "?")).append(" \u2013 ").append(known(tags.get("Black"), "?"));
            String event = known(tags.get("Event"), ""), date = known(tags.get("Date"), "");
            String year = date.length() >= 4 && date.substring(0, 4).matches("\\d{4}") ? date.substring(0, 4) : "";
            if (!(event + year).isEmpty()) {
                label.append(", ").append((event + " " + year).trim());
            }
            String result = known(tags.get("Result"), "");
            if (!result.isEmpty() && !result.equals("*")) {
                label.append(", ").append(result);
            }
            labels.add(label.toString());
        }
        return GameTree.merge(games, labels, t("merge.event", ids.length));
    }

    private static String known(String value, String otherwise) {
        return value == null || value.isBlank() || value.equals("?") ? otherwise : value;
    }

    /** Has an engine comment the games selected in the list of the database in front, and saves them with its notes. */
    private void annotateGames() {
        DatabaseTab tab = active();
        int[] ids = tab == null ? new int[0] : tab.games.selectedLiveGames();
        if (ids.length == 0) {
            return;
        }
        GamePane.Annotation how = GamePane.askAnnotation(window(), null);
        if (how == null || !confirmLeavingGames(tab, ids)) {
            return;
        }
        JDialog dialog = new JDialog(window(), t("annotate.games.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JProgressBar bar = new JProgressBar(0, ids.length * 100);
        JLabel state = new JLabel(t("annotate.starting", how.config().name()));
        JButton cancel = new JButton(t("annotate.cancel"));
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        content.add(state, BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(460, 140);
        dialog.setLocationRelativeTo(window());
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        Object[] outcome = new Object[1]; // the numbers, or what went wrong; null if the user gave up
        boolean[] cancelled = {false};
        int[] reached = {0}; // the games seen to, also when the work was stopped
        Thread worker = new Thread(() -> {
            Object result;
            try (cz.openchessdb.analysis.EngineEvaluator evaluator = cz.openchessdb.analysis.EngineEvaluator.start(
                    List.of(how.config().path()), how.config().threads(), how.config().hashMb(), how.config().setup(),
                    Math.round(how.perMove() * 1000))) {
                result = annotateGames(tab, ids, evaluator, evaluator.name(), how, (game, of, position, positions) -> {
                    reached[0] = game;
                    javax.swing.SwingUtilities.invokeLater(() -> {
                        bar.setValue(game * 100 + (positions == 0 ? 0 : position * 100 / positions));
                        state.setText(t("annotate.games.progress", game + 1, of, position, positions));
                    });
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result = null;
            } catch (Throwable e) { // whatever it is, the dialog has to close
                result = cancelled[0] ? null : e;
            }
            Object found = result;
            javax.swing.SwingUtilities.invokeLater(() -> {
                outcome[0] = found;
                dialog.dispose();
            });
        }, "annotator");
        worker.setDaemon(true);
        Runnable stop = () -> {
            cancelled[0] = true;
            worker.interrupt();
        };
        cancel.addActionListener(e -> stop.run());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                stop.run();
            }
        });
        worker.start();
        dialog.setVisible(true); // until the worker is done
        cleaned(tab, ids); // the list and the boards show the games as they are now
        if (outcome[0] instanceof int[] result) {
            LOG.info("An engine commented {} of {} games of {}; {} were left as they are", result[0], ids.length, tab.path(), result[1]);
            status.setText(result[1] > 0 ? t("annotate.games.doneSkipped", result[0], result[1]) : t("annotate.games.done", result[0]));
        } else if (outcome[0] instanceof Throwable e) {
            error(t("annotate.failed"), e instanceof Exception known ? known : new RuntimeException(e));
        } else {
            status.setText(t("annotate.games.stopped", reached[0]));
        }
    }

    /** Loads a game of the database whose tab is chosen into the editor (after asking about unsaved changes). */
    public void openGame(int id) {
        openGame(id, false);
    }

    private void openGame(int id, boolean quiet) {
        DatabaseTab tab = active();
        if (tab == null) {
            return;
        }
        GamePane there = paneHolding(tab, id);
        if (there != null && there != game()) {
            show(there); // it is open already: one game is not edited in two places
            return;
        }
        if (roundOf(game()) != null) {
            openGameInTab(id, quiet); // the board of a broadcast keeps its game: this one gets a tab of its own
            return;
        }
        if (!game().confirmLeavingGame()) {
            return;
        }
        try {
            load(game(), tab, id);
            followBoard();
            if (game().window != null) {
                game().window.toFront(); // the game went into a window of its own: that is where to look
            }
            focusBoard();
        } catch (IOException | RuntimeException e) {
            if (quiet) {
                LOG.warn("Game {} of {} was not opened", id, tab.path(), e);
            } else {
                error(t("error.gameOpen"), e);
            }
        }
    }

    /** Reads a game of a database into a game pane; a game from a position search is shown at that position. */
    private void load(GamePane pane, DatabaseTab tab, int id) throws IOException {
        Game game = tab.db.game(id);
        pane.loadingGame = true;
        try {
            pane.setGame(GameTree.of(game), id, tab);
            if (tab.searchedPosition != null) {
                MoveNode at = pane.tree.root();
                for (int ply = game.plyOfPosition(tab.searchedPosition); ply > 0 && at.next() != null; ply--) {
                    at = at.next();
                }
                pane.select(at);
            } else if (tab.found != null && tab.found.pliesBefore(id) > 0) {
                // found by moves played or by a theme: shown where those begin
                MoveNode at = pane.tree.root();
                for (int ply = tab.found.pliesBefore(id); ply > 0 && at.next() != null; ply--) {
                    at = at.next();
                }
                pane.select(at);
            }
        } finally {
            pane.loadingGame = false;
        }
    }

    /**
     * Saves the game: back into the database it comes from, or - a game that was never saved - into
     * the database whose tab is chosen. Returns false if it was not saved.
     */
    boolean saveGame() {
        return saveGame(game());
    }

    private boolean saveGame(GamePane pane) {
        DatabaseTab target = pane.gameId >= 0 ? pane.gameTab : active();
        if (target == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("save.title"), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        try {
            String pgn = pane.tree.toPgn();
            // a deleted game opened from a list of the deleted stays deleted: what is saved is a game of its own
            int id = pane.gameId < 0 || target.db.isDeleted(pane.gameId) ? target.db.addGame(pgn) : target.db.replaceGame(pane.gameId, pgn);
            pane.saved(target, id);
            if (target.found != null) { // the game may have, or lack, the moves or the theme of the search now
                target.found = target.db.findPatternInChangedGame(target.found, target.search.pattern(), id);
            }
            reloadList(target);
            pane.updateTitle();
            return true;
        } catch (InvalidGameException | IOException | RuntimeException e) {
            error(t("error.gameSave"), e);
            return false;
        }
    }

    /**
     * Deletes the games selected in the list of the tab that is chosen; without a selection, the
     * game in the editor. Asks first.
     */
    private void deleteGame() {
        DatabaseTab tab = active();
        boolean selection = tab != null && tab.games.selectedGames().length > 0;
        int[] selected = selection ? tab.games.selectedLiveGames() : new int[0]; // not those deleted already
        DatabaseTab from = selection ? tab : game().gameTab;
        int[] ids = selection ? selected : game().gameId >= 0 ? new int[] {game().gameId} : new int[0];
        if (from == null || ids.length == 0) {
            JOptionPane.showMessageDialog(window(), t("delete.nothing"), t("delete.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String question = ids.length == 1 ? t("delete.confirm", ids[0] + 1) : t("delete.confirmMany", ids.length);
        if (JOptionPane.showConfirmDialog(window(), question, t("delete.title"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        if (!confirmLeavingGames(from, ids)) {
            return; // one of them is open with changes that the user does not want to lose
        }
        try {
            deleteGames(from, ids);
        } catch (IOException | RuntimeException e) {
            error(t("error.gameDelete"), e);
            reloadList(from); // some may be gone already
        }
    }

    /** Deletes the games from the tab's database; if the game in the editor is among them, the editor starts a new one. */
    void deleteGames(DatabaseTab from, int[] ids) throws IOException {
        from.db.deleteGames(ids);
        LOG.info("Deleted {} games from {}", ids.length, from.path());
        for (GamePane pane : games) {
            if (pane.gameTab == from && java.util.Arrays.stream(ids).anyMatch(id -> id == pane.gameId)) {
                pane.setGame(GameTree.newGame(), -1, null);
            }
        }
        reloadList(from);
        status.setText(t("delete.done", ids.length));
    }

    // --- the database ---

    private void newDatabase() {
        JFileChooser chooser = new JFileChooser(startDirectory());
        chooser.setDialogTitle(t("db.new.title"));
        chooser.setSelectedFile(new File(t("db.new.defaultName") + "." + ChessDatabase.FILE_EXTENSION));
        if (chooser.showSaveDialog(window()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path dir = chooser.getSelectedFile().toPath();
        if (!dir.getFileName().toString().endsWith("." + ChessDatabase.FILE_EXTENSION)) {
            dir = dir.resolveSibling(dir.getFileName() + "." + ChessDatabase.FILE_EXTENSION);
        }
        if (select(dir)) {
            return; // an open database was picked as the name of the new one
        }
        try {
            useDatabase(ChessDatabase.create(dir));
        } catch (IOException | RuntimeException e) {
            error(t("error.dbCreate"), e);
        }
    }

    private void openDatabase() {
        JFileChooser chooser = new JFileChooser(startDirectory());
        chooser.setDialogTitle(t("db.open.title"));
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setFileFilter(new FileFilter() {
            @Override
            public boolean accept(File f) {
                return f.isDirectory();
            }

            @Override
            public String getDescription() {
                return t("db.filter", ChessDatabase.FILE_EXTENSION);
            }
        });
        if (chooser.showOpenDialog(window()) == JFileChooser.APPROVE_OPTION) {
            openDatabase(chooser.getSelectedFile().toPath());
        }
    }

    /**
     * Opens the database in the directory in a tab of its own and shows its games; a database that
     * is open already only gets its tab chosen. Reports a failure to the user.
     */
    public void openDatabase(Path dir) {
        if (select(dir)) {
            return;
        }
        try {
            useDatabase(openOrAdopt(dir));
        } catch (IOException | RuntimeException e) {
            error(t("error.dbOpen"), e);
        }
    }

    // --- sources: games of a player downloaded from a chess server ---

    /**
     * A download that is running.
     *
     * @param said  what it said last of how it is getting on, for a tab that comes to show it later
     * @param quiet whether the application started it by itself
     */
    private record Running(GameSource source, SourceDownload download, String[] said, boolean quiet) {}

    /** True while a database is being compacted: its files are being replaced, so none is opened for a download. */
    private boolean compacting;
    /** When a download the application started by itself last failed or was stopped, by the source's files; not tried again for a while. */
    private final Map<String, Long> failed = new java.util.HashMap<>();
    /** How long a source whose download failed is left alone. */
    private static final long RETRY_MILLIS = 3 * 60 * 60 * 1000L;

    /**
     * The downloads that are running, by the database they fill. The database of one the user asked
     * for is in a tab; that of one the application started by itself may be in none.
     */
    private final Map<ChessDatabase, Running> downloads = new java.util.IdentityHashMap<>();
    /** The sources waiting to be downloaded by the application itself; they are taken one after the other. */
    private final java.util.ArrayDeque<GameSource> due = new java.util.ArrayDeque<>();
    /** True while a download the application started by itself is running. */
    private boolean updating;

    private void manageSources() {
        SourcesDialog.show(window(), new SourcesDialog.Actions() {
            @Override
            public void download(GameSource source) {
                MainView.this.download(source);
            }

            @Override
            public boolean delete(GameSource source) {
                return deleteSource(source);
            }
        });
    }

    String statusText() {
        return status.getText();
    }

    /** True while games of some source are being downloaded. */
    boolean downloading() {
        return !downloads.isEmpty();
    }

    /** The tab that shows the database, or null if none does. */
    private DatabaseTab tabOf(ChessDatabase db) {
        for (DatabaseTab tab : open) {
            if (tab.db == db) {
                return tab;
            }
        }
        return null;
    }

    /** Opens the database in the directory; one that is being downloaded into without a tab is open already. */
    private ChessDatabase openOrAdopt(Path dir) throws IOException {
        for (ChessDatabase db : downloads.keySet()) {
            if (DatabaseTab.same(db.path(), dir)) {
                return db;
            }
        }
        return ChessDatabase.open(dir);
    }

    /**
     * Shows the database of the source in a tab, creating it if this is the first time, and downloads
     * the games it does not have yet in the background. The list of the tab grows as they arrive.
     */
    void download(GameSource source) {
        Path dir = SourceList.database(source);
        if (!select(dir)) {
            try {
                Files.createDirectories(dir.getParent());
                useDatabase(ChessDatabase.isDatabase(dir) ? openOrAdopt(dir) : ChessDatabase.create(dir));
            } catch (IOException | RuntimeException e) {
                error(t("error.dbOpen"), e);
                return;
            }
        }
        DatabaseTab tab = active();
        if (tab == null || !tab.isAt(dir) || downloads.containsKey(tab.db)) {
            return; // not open after all, or its download is running already
        }
        start(source, tab.db, false);
    }

    /**
     * Downloads the sources that are due to be downloaded without the user asking, one after the
     * other and without showing their databases: a database that is not in a tab is opened for the
     * download only.
     *
     * @param atStart true when the application has just started
     */
    public void updateSources(boolean atStart) {
        long now = System.currentTimeMillis();
        List<GameSource> wanted = new ArrayList<>();
        for (GameSource s : cz.openchessdb.source.SourceUpdates.due(atStart)) {
            Long last = failed.get(s.fileName());
            if (atStart || last == null || now - last >= RETRY_MILLIS || last > now) {
                wanted.add(s);
            }
        }
        queueUpdates(wanted);
    }

    /** Puts the sources in the queue of those downloaded by the application itself, unless they are in it or being downloaded. */
    public void queueUpdates(List<GameSource> sources) {
        for (GameSource s : sources) {
            if (due.stream().noneMatch(s::sameAs) && downloads.values().stream().noneMatch(r -> r.source().sameAs(s))) {
                due.add(s);
            }
        }
        if (!updating) {
            nextUpdate();
        }
    }

    /**
     * The sources the application was about to download by itself or is downloading now: for a view
     * that takes this one's place, so that a change of language does not make them wait for the next start.
     */
    public List<GameSource> pendingUpdates() {
        List<GameSource> pending = new ArrayList<>();
        for (Running r : downloads.values()) {
            if (r.quiet()) {
                pending.add(r.source());
            }
        }
        pending.addAll(due);
        return pending;
    }

    private void nextUpdate() {
        updating = false;
        GameSource source;
        while (!updating && (source = due.poll()) != null) {
            updating = update(source);
        }
    }

    /** Downloads the new games of the source without showing its database; false if the download did not start. */
    boolean update(GameSource source) {
        if (compacting) {
            return false; // it is still due at the next look
        }
        Path dir = SourceList.database(source);
        ChessDatabase db = null;
        for (DatabaseTab tab : open) {
            if (tab.isAt(dir)) {
                db = tab.db;
            }
        }
        try {
            if (db == null) {
                Files.createDirectories(dir.getParent());
                db = ChessDatabase.isDatabase(dir) ? openOrAdopt(dir) : ChessDatabase.create(dir);
            }
        } catch (IOException | RuntimeException e) {
            LOG.info("Could not open the database of {} to download its games", source, e);
            return false;
        }
        if (downloads.containsKey(db)) {
            return false; // the user was faster
        }
        start(source, db, true);
        return true;
    }

    /**
     * Downloads the new games of the source into its database in the background.
     *
     * @param quiet true for a download the user did not ask for: it says little, and nothing in a dialog
     */
    private void start(GameSource source, ChessDatabase db, boolean quiet) {
        SourceDownload[] download = new SourceDownload[1];
        download[0] = new SourceDownload(source, db, AboutDialog.version(), new SourceDownload.Listener() {
            @Override
            public void received(int games) {
                activity(t("sources.progress", source.toString(), games));
            }

            @Override
            public void stored() {
                SwingUtilities.invokeLater(() -> {
                    DatabaseTab tab = tabOf(db);
                    if (tab != null) {
                        reloadList(tab, true);
                    }
                });
            }

            @Override
            public void waiting(int seconds) {
                activity(t("sources.waiting", source.toString(), seconds));
            }

            private void activity(String text) {
                SwingUtilities.invokeLater(() -> {
                    Running running = downloads.get(db);
                    if (running != null && running.download() == download[0]) {
                        running.said()[0] = text;
                        DatabaseTab tab = tabOf(db);
                        if (tab != null) {
                            tab.games.setActivity(text, download[0]::cancel);
                        }
                    }
                });
            }
        });
        Running running = new Running(source, download[0], new String[] {t("sources.connecting", source.toString())}, quiet);
        downloads.put(db, running);
        DatabaseTab shownIn = tabOf(db);
        if (shownIn != null) {
            shownIn.games.setActivity(running.said()[0], download[0]::cancel);
        }
        LOG.info("Downloading the games of {}{}", source, quiet ? ", by itself" : "");
        new SwingWorker<SourceDownload.Result, Void>() {
            @Override
            protected SourceDownload.Result doInBackground() throws IOException {
                return download[0].run();
            }

            @Override
            protected void done() {
                boolean ended = downloads.remove(db, running); // false: its database was closed meanwhile
                DatabaseTab tab = tabOf(db);
                boolean shown = tab != null;
                if (shown) {
                    tab.games.setActivity(null, null);
                }
                if (source.title().isEmpty() && !download[0].title().isEmpty()) {
                    // a competition given by its number: now it has a name
                    GameSource named = new GameSource(source.service(), source.user(), download[0].title(), source.encoding());
                    List<GameSource> sources = new ArrayList<>(SourceList.load());
                    sources.replaceAll(s -> s.sameAs(named) ? named : s);
                    SourceList.save(sources);
                    if (shown) {
                        tab.label = named.toString();
                        if (tab.detached) {
                            if (tab.window != null) {
                                tab.window.setTitle(tab.name() + " \u2013 OpenChessDB");
                            }
                        } else {
                            databases.setTitleAt(databases.indexOfComponent(tab.games), tab.name());
                        }
                    }
                }
                if (shown) {
                    reloadList(tab, true);
                } else {
                    try {
                        db.close(); // it was open for the download only, or its tab was closed and it with it
                    } catch (IOException | RuntimeException e) {
                        LOG.info("Could not close the database of {}", source, e);
                    }
                }
                try {
                    SourceDownload.Result r = get();
                    LOG.info("Downloaded the games of {}: {} added, {} of other variants, {} rejected{}", source,
                            r.added(), r.variants(), r.rejected(), r.cancelled() ? ", cancelled" : "");
                    if (!r.cancelled()) {
                        cz.openchessdb.source.SourceUpdates.downloaded(source);
                        failed.remove(source.fileName());
                    } else if (quiet && ended) {
                        failed.put(source.fileName(), System.currentTimeMillis()); // the user stopped it: not started again at once
                    }
                    // a download nobody asked for speaks up only when it brought something
                    if (quiet ? ended && r.added() > 0 : shown) {
                        status.setText(downloadSummary(source, r)
                                + (download[0].missingFiles() > 0 ? " " + t("sources.done.missing", download[0].missingFiles()) : ""));
                    }
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (quiet) {
                        failed.put(source.fileName(), System.currentTimeMillis());
                        LOG.info("The download of {} failed", source, cause);
                        if (ended) {
                            status.setText(t("sources.auto.failed", source.toString()));
                        }
                    } else if (!shown) {
                        LOG.info("The download of {} ended with its database closed", source, cause);
                    } else if (cause instanceof SourceDownload.UnknownPlayerException) {
                        LOG.info("{} knows no {}", source.service().title(), source.user());
                        JOptionPane.showMessageDialog(window(), source.service() == GameSource.Service.URL
                                ? t("sources.unknown.address", source.user())
                                : source.service().ofPlayer()
                                ? t("sources.unknown", source.service().title(), source.user())
                                : t("sources.unknown.competition", source.service().title(), source.user()),
                                t("sources.title"), JOptionPane.WARNING_MESSAGE);
                    } else {
                        error(t("error.download", source.toString()), cause);
                    }
                }
                if (quiet) {
                    nextUpdate();
                }
            }
        }.execute();
    }

    static String downloadSummary(GameSource source, SourceDownload.Result r) {
        StringBuilder sb = new StringBuilder(r.cancelled()
                ? t("sources.done.cancelled", source.toString(), r.added()) : t("sources.done", source.toString(), r.added()));
        if (r.variants() > 0) {
            sb.append(' ').append(t("sources.done.variants", r.variants()));
        }
        if (r.rejected() > 0) {
            sb.append(' ').append(t("sources.done.rejected", r.rejected()));
        }
        return sb.toString();
    }

    /** Closes the database of the source and deletes it; false if the user or a running download is in the way. */
    private boolean deleteSource(GameSource source) {
        Path dir = SourceList.database(source);
        if (downloads.keySet().stream().anyMatch(db -> DatabaseTab.same(db.path(), dir))) {
            JOptionPane.showMessageDialog(window(), t("sources.busy"), t("sources.title"), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        for (DatabaseTab tab : List.copyOf(open)) {
            if (tab.isAt(dir)) {
                if (downloads.containsKey(tab.db)) {
                    JOptionPane.showMessageDialog(window(), t("sources.busy"), t("sources.title"), JOptionPane.INFORMATION_MESSAGE);
                    return false;
                }
                closeDatabase(tab);
                if (open.contains(tab)) {
                    return false; // the user kept its game
                }
            }
        }
        try {
            due.removeIf(source::sameAs);
            cz.openchessdb.source.SourceUpdates.forget(source);
            SourceList.delete(source);
            LOG.info("Deleted the downloaded games of {}", source);
            return true;
        } catch (IOException | RuntimeException e) {
            error(t("error.sourceDelete"), e);
            return false;
        }
    }

    /** The opening books that are tabs beside the opening tree, as they are remembered between runs. */
    public static String books() {
        return Books.shared().text();
    }

    /** Puts back the opening books that were remembered. */
    public static void books(String remembered) {
        Books.shared().restore(remembered);
    }

    private File startDirectory() {
        DatabaseTab tab = active();
        return tab != null && tab.path().getParent() != null ? tab.path().getParent().toFile() : null;
    }

    /** Chooses the tab of the database in the directory; false if that database is not open. */
    public boolean select(Path dir) {
        for (DatabaseTab tab : open) {
            if (tab.isAt(dir)) {
                if (tab.detached) {
                    front = tab;
                    if (tab.window != null) {
                        tab.window.toFront();
                    }
                    activeChanged();
                } else {
                    front = null;
                    if (databases.getSelectedComponent() == tab.games) {
                        activeChanged();
                    } else {
                        databases.setSelectedComponent(tab.games);
                    }
                }
                return true;
            }
        }
        return false;
    }

    /** The databases that were open lately and are not now, the latest first; one click opens one again. */
    javax.swing.JPopupMenu recentMenu() {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        for (Path database : RecentDatabases.list()) {
            boolean open = this.open.stream().anyMatch(tab -> tab.db.path().toAbsolutePath().normalize().equals(database));
            if (!open && ChessDatabase.isDatabase(database)) {
                javax.swing.JMenuItem item = new javax.swing.JMenuItem(String.valueOf(database.getFileName()));
                item.setToolTipText(database.toString());
                item.addActionListener(e -> openDatabase(database));
                menu.add(item);
            }
        }
        if (menu.getComponentCount() == 0) {
            menu.add(new javax.swing.JMenuItem(t("action.db.recent.none"))).setEnabled(false);
        }
        return menu;
    }

    private void useDatabase(ChessDatabase opened) {
        RecentDatabases.add(opened.path());
        DatabaseTab tab = new DatabaseTab(opened);
        GameSource source = SourceList.ofDatabase(opened.path());
        tab.label = source == null ? null : source.toString();
        Running running = downloads.get(opened);
        if (running != null) {
            // it was being downloaded into by itself: from now on the tab shows how that gets on
            tab.games.setActivity(running.said()[0], running.download()::cancel);
        }
        tab.games.onFilter(text -> reloadList(tab));
        tab.games.onPosition(this::searchPosition);
        tab.games.onSearch(this::searchGames);
        tab.games.onFollow(on -> {
            if (on) {
                followBoard();
            } else {
                tab.searchedPosition = null;
                reloadList(tab);
            }
        });
        tab.games.onShowAll(() -> {
            tab.searchedPosition = null;
            tab.search = GameSearch.NONE;
            tab.found = null;
            tab.within = null;
            reloadList(tab);
        });
        tab.games.onOpen(this::openGame);
        tab.games.onActivate(id -> {
            openHere(id);
            tab.games.table().requestFocusInWindow(); // a double click, like Enter, leaves the keys with the list
        });
        tab.games.onOpenInTab(id -> {
            openGameInTab(id);
            tab.games.table().requestFocusInWindow();
        });
        tab.games.onOpenInTabs(this::openGamesInTabs);
        tab.games.onStep(this::nextGame, this::previousGame);
        tab.games.openAlready(id -> paneHolding(tab, id) != null);
        tab.games.multiboards(() -> multiboards().stream().filter(several -> roundOf(several) == null)
                .map(several -> new GameListPanel.Target(several.label(), several.members().size() < MultiBoard.MOST,
                        ids -> addToMultiboard(several, ids))).toList());
        tab.games.onMultiboard(this::openMultiboard);
        tab.games.onCopy(this::copyGames);
        tab.games.onPaste(this::pasteGames);
        tab.games.copyTargets(() -> {
            Map<String, Runnable> targets = new java.util.LinkedHashMap<>();
            for (DatabaseTab other : open) {
                if (other != tab) {
                    // two databases of one name are told apart by where they are
                    boolean twin = open.stream().anyMatch(o -> o != other && o != tab && o.name().equals(other.name()));
                    targets.put(twin ? other.path().toAbsolutePath().toString() : other.name(), () -> copyGames(tab, other));
                }
            }
            return targets;
        });
        tab.games.onExport(this::exportPgn);
        tab.games.onClean(() -> cleanGames(true));
        tab.games.onAnnotate(this::annotateGames);
        tab.games.onMerge(this::mergeGames);
        tab.games.onPrint(() -> print(true));
        tab.games.onProfile(this::playerProfile);
        tab.games.onDelete(this::deleteGame);
        tab.games.onRestore(this::restoreGames, () -> {
            try {
                return tab.db.deletedIds();
            } catch (IOException | RuntimeException e) {
                return new java.util.BitSet();
            }
        });
        open.add(tab);
        LOG.info("Opened database {} with {} games", tab.path(), tab.db.gameCount());
        databases.addTab(tab.name(), null, tab.games, tab.path().toAbsolutePath().toString());
        if (reference == null && tab.path().toAbsolutePath().toString().equals(rememberedReference())) {
            setReference(tab, false); // the one that was kept for comparing the last time
        }
        front = null;
        databases.setSelectedComponent(tab.games);
        showListArea();
        reloadList(tab);
        activeChanged();
    }

    /** Another tab was chosen, or the tabs changed. */
    private void activeChanged() {
        followBoard(); // the list of this database may have missed moves made while another was shown
        showStatus();
        updateTitle();
    }

    /** The directory of the database whose tab is chosen, or null. */
    public Path databasePath() {
        DatabaseTab tab = active();
        return tab == null ? null : tab.path();
    }

    /** The directories of all open databases, in the order of their tabs. */
    public List<Path> databasePaths() {
        return open.stream().map(DatabaseTab::path).toList();
    }

    /** The directory of the database the game in the editor is stored in, or null for a game never saved. */
    Path gameDatabasePath() {
        return game().gameTab == null ? null : game().gameTab.path();
    }

    void closeActiveDatabase() {
        DatabaseTab tab = active();
        if (tab != null) {
            closeDatabase(tab);
        }
    }

    /** Closes one database on the user's request: asks first if the game in the editor would go with it. */
    private void closeDatabase(DatabaseTab tab) {
        if (!confirmLeavingGames(tab)) {
            return;
        }
        close(tab);
    }

    private boolean close(DatabaseTab tab) {
        int index = open.indexOf(tab);
        if (index < 0) {
            return true;
        }
        for (GamePane pane : games) {
            if (pane.gameTab == tab) {
                pane.setGame(GameTree.newGame(), -1, null); // its game cannot be saved back any more
            }
        }
        open.remove(index);
        Running running = downloads.remove(tab.db); // at once: the database is no longer one to download into
        if (running != null) {
            running.download().cancel(); // it finds the database closed and ends
        }
        LOG.info("Closing database {}", tab.path());
        if (tab == reference) {
            setReference(null, false); // remembered all the same: opened again, it is the one for comparing again
        }
        if (tab.detached) {
            leaveWindow(tab);
        } else {
            databases.remove(tab.games);
        }
        boolean closed = true;
        try {
            tab.db.close();
        } catch (IOException | RuntimeException e) {
            closed = false;
            error(t("error.dbClose"), e);
        }
        showListArea();
        activeChanged();
        return closed;
    }

    /** Stops what runs in the background (the engine); call when the application ends. */
    public void shutdown() {
        Books.shared().close();
        endLesson();
        List.copyOf(following).forEach(this::stopFollowing);
        multiboards().forEach(MultiBoard::shutdown);
        for (GamePane pane : games) {
            pane.shutdown();
            if (pane.window != null) {
                pane.window.setContentPane(new JPanel()); // the window of a game ends with the view it belongs to
                pane.window.dispose();
                pane.window = null;
            }
        }
    }

    /** Closes all open databases, without asking about the game in the editor. */
    public void closeDatabase() {
        while (!open.isEmpty()) {
            close(open.get(open.size() - 1));
        }
        // what the application was downloading by itself, into databases that are in no tab
        due.clear();
        for (Map.Entry<ChessDatabase, Running> e : List.copyOf(downloads.entrySet())) {
            e.getValue().download().cancel();
            try {
                e.getKey().close();
            } catch (IOException | RuntimeException ex) {
                LOG.info("Could not close the database of {}", e.getValue().source(), ex);
            }
        }
        downloads.clear();
    }

    /** Called after the user chose another language: the window's content has to be built again. */
    public void onLanguageChange(Runnable listener) {
        languageListener = listener;
    }

    /** The id of the game that commands act on, or -1 if it is not in a database; for tests. */
    int openGameId() {
        return game().gameId;
    }

    /** Switches between the light and the dark look; nothing else changes, the game and the kibitzers stay. */
    // --- new versions ---

    /**
     * Looks whether a newer version was released and says so in the status bar.
     *
     * @param asked true when the user asked for it: then the answer is shown in any case. Otherwise
     *              it is the look at the start, which is taken once a day and only if the user did
     *              not switch it off - and not by a build that does not know its own version
     */
    public void checkForUpdate(boolean asked) {
        if (asked) {
            status.setText(t("update.checking"));
            lookForUpdate((latest, failure) -> {
                if (latest != null) {
                    UpdateCheck.looked();
                }
                showStatus();
                updateAnswer(latest, failure);
            });
        } else if (AboutDialog.version() != null && UpdateCheck.due()) {
            lookForUpdate((latest, failure) -> {
                if (latest != null) {
                    UpdateCheck.looked(); // a look that failed is taken again at the next start
                }
            });
        }
    }

    /** Asks for the latest release in the background; {@code then} gets it, or what went wrong. */
    void lookForUpdate(java.util.function.BiConsumer<UpdateCheck.Release, Throwable> then) {
        String version = AboutDialog.version();
        new SwingWorker<UpdateCheck.Release, Void>() {
            @Override
            protected UpdateCheck.Release doInBackground() throws Exception {
                return UpdateCheck.latest(version);
            }

            @Override
            protected void done() {
                UpdateCheck.Release latest = null;
                Throwable failure = null;
                try {
                    latest = get();
                    newer = UpdateCheck.isNewer(latest.version(), version) ? latest : null;
                    LOG.info("The latest release is {}{}", latest.version(), newer == null ? "" : ", newer than this one");
                    showing.showNewer(); // the view may have been built anew meanwhile, for another language
                } catch (Exception e) {
                    failure = e.getCause() != null ? e.getCause() : e;
                    LOG.info("Could not look for a new version: {}", failure.toString());
                }
                then.accept(latest, failure);
            }
        }.execute();
    }

    private void showNewer() {
        updateLink.setText(newer == null ? "" : "<html><a href=''>" + t("update.available", newer.version()) + "</a></html>");
        updateLink.setVisible(newer != null);
    }

    /** What the status bar says of a newer version, or an empty text. */
    String updateText() {
        return newer == null ? "" : t("update.available", newer.version());
    }

    /** Forgets the newer version that was found; for tests. */
    static void forgetUpdate() {
        newer = null;
    }

    /** Tells the user what the look for a new version found, and lets them say whether to look at every start. */
    private void updateAnswer(UpdateCheck.Release latest, Throwable failure) {
        String current = AboutDialog.version();
        String message;
        if (latest == null) {
            message = failure instanceof java.net.ConnectException || failure instanceof java.net.http.HttpTimeoutException
                    ? t("update.offline")
                    : t("update.failed", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
        } else if (newer != null) {
            message = current == null ? t("update.newer.unknown", latest.version()) : t("update.newer", latest.version(), current);
        } else {
            message = t("update.latest", current);
        }
        javax.swing.JCheckBox atStart = new javax.swing.JCheckBox(t("update.atStart"), UpdateCheck.enabled());
        Object[] options = latest != null && newer != null ? new Object[] {t("update.download"), t("update.close")}
                : new Object[] {t("update.close")};
        int choice = JOptionPane.showOptionDialog(window(), new Object[] {message, " ", atStart}, t("action.update"),
                JOptionPane.DEFAULT_OPTION, latest == null ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE,
                null, options, options[0]);
        UpdateCheck.setEnabled(atStart.isSelected());
        if (choice == 0 && options.length == 2) {
            openPage(latest.page());
        }
    }

    /** Opens a page in the browser; where there is none to open, the address is shown to be copied. */
    private void openPage(String address) {
        openPage(address, t("update.page"), t("action.update"));
    }

    /** Opens a page in the browser; where there is none to open it, a dialog gives its address under what it is. */
    private void openPage(String address, String what, String title) {
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(address));
        } catch (Exception | Error e) {
            LOG.info("Could not open {}: {}", address, e.toString());
            javax.swing.JTextField field = new javax.swing.JTextField(address);
            field.setEditable(false);
            JOptionPane.showMessageDialog(window(), new Object[] {what, field}, title, JOptionPane.INFORMATION_MESSAGE);
        }
    }

    void toggleTheme() {
        Theme.save(Theme.isDark() ? Theme.LIGHT : Theme.DARK);
        themeChanged();
    }

    /** Brings the parts with colours of their own in line with the theme that is on now. */
    public void themeChanged() {
        if (window() == null) {
            SwingUtilities.updateComponentTreeUI(this); // not in a window: the look and feel does not know of it
        }
        for (DatabaseTab tab : open) {
            SwingUtilities.updateComponentTreeUI(tab.games); // also the lists of the tabs that are not showing
            SwingUtilities.updateComponentTreeUI(tab.games.menu()); // and their menus, which are part of no window
        }
        for (GamePane pane : games) {
            if (pane.getParent() == null) {
                SwingUtilities.updateComponentTreeUI(pane);
            }
            pane.themeChanged();
        }
        multiboards().forEach(MultiBoard::frame); // the frame of the game with the focus has the colour of the theme
        repaint();
    }

    /**
     * The sounds, in one window: those of the board, and which of the voices of the system says the
     * moves of a game that plays by itself - whether it does is set in the menu of its speeds. What is chosen
     * can be heard at once; giving up leaves everything as it was.
     */
    void soundSettings() {
        String language = Texts.language().getLanguage();
        boolean boardBefore = Sounds.on();
        String voiceBefore = Speech.chosenVoice(language);

        javax.swing.JCheckBox board = new javax.swing.JCheckBox(t("sounds.board"), boardBefore);
        JButton knock = new JButton(t("sounds.try"));
        board.addActionListener(e -> {
            Sounds.save(board.isSelected());
            Sounds.play(Sounds.Kind.MOVE); // turned on, one is heard at once
        });
        knock.addActionListener(e -> {
            if (!Sounds.on()) {
                board.doClick();
            } else {
                Sounds.play(Sounds.Kind.CAPTURE);
            }
        });
        boolean lessonBefore = Sounds.lessonOn();
        javax.swing.JCheckBox lessonSounds = new javax.swing.JCheckBox(t("sounds.lesson"), lessonBefore);
        JButton chime = new JButton(t("sounds.try"));
        lessonSounds.addActionListener(e -> {
            Sounds.saveLesson(lessonSounds.isSelected());
            Sounds.play(Sounds.Kind.MESSAGE);
        });
        chime.addActionListener(e -> {
            if (!Sounds.lessonOn()) {
                lessonSounds.doClick();
            } else {
                Sounds.play(Sounds.Kind.HAND);
            }
        });
        JLabel speak = new JLabel(t("sounds.voice"));
        speak.setToolTipText(t("sounds.voice.tip"));
        JComboBox<String> voices = new JComboBox<>(new String[] {t("voice.loading")});
        // as wide from the start as its longest text will be: the window keeps its size when the voices have come
        String widest = t("voice.loading");
        for (String text : new String[] {t("voice.auto"), t("voice.none")}) {
            widest = text.length() > widest.length() ? text : widest;
        }
        voices.setPrototypeDisplayValue(widest + "  ");
        voices.setEnabled(false);
        JButton hear = new JButton(t("sounds.try"));
        hear.setEnabled(false);
        boolean[] loaded = {false};
        voices.addActionListener(e -> {
            if (loaded[0]) {
                Speech.setVoice(language, voices.getSelectedIndex() <= 0 ? null : (String) voices.getSelectedItem());
            }
        });
        hear.addActionListener(e -> Speech.say("Nf3", null));
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() {
                return Speech.voices(language); // asks the system: not in the thread of the window
            }

            @Override
            protected void done() {
                List<String> names;
                try {
                    names = get();
                } catch (Exception e) {
                    names = List.of();
                }
                voices.removeAllItems();
                voices.addItem(names.isEmpty() ? t("voice.none") : t("voice.auto"));
                names.forEach(voices::addItem);
                voices.setSelectedItem(voiceBefore != null && names.contains(voiceBefore) ? voiceBefore : voices.getItemAt(0));
                voices.setEnabled(!names.isEmpty());
                hear.setEnabled(true);
                loaded[0] = true;
            }
        }.execute();

        JPanel p = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.anchor = java.awt.GridBagConstraints.WEST;
        c.insets = new java.awt.Insets(4, 0, 4, 8);
        c.gridy = 0;
        c.gridx = 0;
        c.gridwidth = 2;
        p.add(board, c);
        c.gridwidth = 1;
        c.gridx = 2;
        p.add(knock, c);
        c.gridy = 1;
        c.gridx = 0;
        c.gridwidth = 2;
        p.add(lessonSounds, c);
        c.gridwidth = 1;
        c.gridx = 2;
        p.add(chime, c);
        c.gridy = 2;
        c.gridx = 0;
        c.gridwidth = 3;
        c.insets = new java.awt.Insets(14, 0, 4, 8);
        p.add(speak, c);
        c.insets = new java.awt.Insets(4, 22, 4, 8);
        c.gridy = 3;
        c.gridwidth = 1;
        p.add(new JLabel(t("voice.label")), c);
        c.insets = new java.awt.Insets(4, 0, 4, 8);
        c.gridx = 1;
        p.add(voices, c);
        c.gridx = 2;
        p.add(hear, c);
        if (JOptionPane.showConfirmDialog(window(), p, t("sounds.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION) {
            Sounds.save(boardBefore); // as it was
            Sounds.saveLesson(lessonBefore);
            Speech.setVoice(language, voiceBefore);
        }
    }

    /** Figurines in place of the letters of the pieces, or back: in the notation, the opening tree, the kibitzers' lines and on paper. */
    /**
     * Asks for a chess font of the user's own - a font file with the pieces where Unicode has them -
     * for the figurines of the notation and, if wanted, for the pieces on the board; or goes back
     * to what comes with the application.
     */
    private void chooseFont() {
        javax.swing.DefaultListModel<Object> model = new javax.swing.DefaultListModel<>();
        JList<Object> list = new JList<>(model);
        list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        list.setVisibleRowCount(6);
        String usual = t("chessFont.usual");
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                if (value instanceof Path file) { // the name of the file; where it is, in the tooltip
                    setText(file.getFileName().toString());
                    setToolTipText(file.toString());
                } else {
                    setToolTipText(null);
                }
                return this;
            }
        });
        Runnable fill = () -> {
            model.clear();
            model.addElement(usual);
            Figurines.userFonts().forEach(model::addElement);
            Path used = Figurines.userFile();
            list.setSelectedValue(used == null ? usual : used, true);
        };
        fill.run();
        javax.swing.JCheckBox board = new javax.swing.JCheckBox(t("chessFont.board"), Figurines.userFile() == null || Figurines.userFontOnBoard());
        JButton add = new JButton(t("chessFont.add")), remove = new JButton(t("chessFont.remove"));
        remove.setEnabled(list.getSelectedValue() instanceof Path);
        list.addListSelectionListener(e -> remove.setEnabled(list.getSelectedValue() instanceof Path));
        add.addActionListener(e -> {
            Path last = Figurines.userFile();
            JFileChooser chooser = new JFileChooser(last == null ? null : last.getParent().toFile());
            chooser.setMultiSelectionEnabled(true);
            chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(t("chessFont.files"), "ttf", "otf", "ttc"));
            if (chooser.showOpenDialog(list) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            Path added = null;
            for (java.io.File file : chooser.getSelectedFiles()) {
                try {
                    Figurines.addUserFont(file.toPath());
                    added = file.toPath().toAbsolutePath();
                } catch (IOException | RuntimeException failed) {
                    // why exactly: no font, no pieces, pieces on letters, or places that draw nothing
                    String why = failed instanceof IOException && failed.getMessage() != null ? failed.getMessage() : file.getName();
                    javax.swing.JTextArea text = new javax.swing.JTextArea(t("chessFont.failed") + ": " + why + "\n\n" + t("chessFont.hint"), 0, 44);
                    text.setEditable(false);
                    text.setOpaque(false);
                    text.setLineWrap(true);
                    text.setWrapStyleWord(true);
                    text.setFont(javax.swing.UIManager.getFont("Label.font"));
                    JOptionPane.showMessageDialog(list, text, t("action.font"), JOptionPane.WARNING_MESSAGE);
                }
            }
            fill.run();
            if (added != null) {
                list.setSelectedValue(added, true); // the one just added is the one wanted
            }
        });
        remove.addActionListener(e -> {
            if (list.getSelectedValue() instanceof Path file) {
                try {
                    Figurines.removeUserFont(file);
                    showFigurinesAnew(); // it may have been the one in use
                } catch (IOException | RuntimeException failed) {
                    error(t("chessFont.failed"), failed);
                }
                fill.run();
            }
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        buttons.add(add);
        buttons.add(remove);
        // all that is about letters in one place: their size, the figurines of the moves, and the chess font
        cz.openchessdb.FontSize[] sizes = cz.openchessdb.FontSize.values();
        JComboBox<String> size = new JComboBox<>(java.util.Arrays.stream(sizes).map(MainView::nameOf).toArray(String[]::new));
        size.setSelectedIndex(cz.openchessdb.FontSize.current().ordinal());
        javax.swing.JCheckBox figurines = new javax.swing.JCheckBox(t("font.figurines"), Texts.figurines());
        JPanel sizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        sizeRow.add(new JLabel(t("font.choose")));
        sizeRow.add(size);
        JPanel top = new JPanel();
        top.setLayout(new javax.swing.BoxLayout(top, javax.swing.BoxLayout.Y_AXIS));
        for (javax.swing.JComponent c : new javax.swing.JComponent[] {sizeRow, figurines, new JLabel(" "), new JLabel(t("font.chess")),
                new JLabel(t("chessFont.hint"))}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(c);
            top.add(javax.swing.Box.createVerticalStrut(4));
        }
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(list), BorderLayout.CENTER);
        JPanel south = new JPanel(new BorderLayout(0, 6));
        south.add(buttons, BorderLayout.NORTH);
        south.add(board, BorderLayout.SOUTH);
        p.add(south, BorderLayout.SOUTH);
        Object[] options = {t("chessFont.use"), t("chessFont.cancel")};
        if (JOptionPane.showOptionDialog(window(), p, t("action.font"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]) != 0) {
            return;
        }
        Path file = list.getSelectedValue() instanceof Path chosen ? chosen : null;
        try {
            boolean onBoard = file != null && board.isSelected();
            if (onBoard && !Figurines.hasBoardPieces(file)) {
                onBoard = false;
                JOptionPane.showMessageDialog(window(), t("chessFont.notAll"), t("action.font"), JOptionPane.INFORMATION_MESSAGE);
            }
            if (figurines.isSelected() != Texts.figurines()) {
                Texts.saveFigurines(figurines.isSelected());
            }
            if (!java.util.Objects.equals(file, Figurines.userFile()) || onBoard != Figurines.userFontOnBoard()) {
                setChessFont(file, onBoard);
            } else {
                showFigurinesAnew();
            }
        } catch (IOException | RuntimeException e) {
            error(t("chessFont.failed"), e);
        }
        // last: existing components keep the fonts and sizes they worked out, so the window is rebuilt - and the game reloaded
        cz.openchessdb.FontSize picked = sizes[size.getSelectedIndex()];
        if (picked != cz.openchessdb.FontSize.current() && confirmLeavingGame()) {
            cz.openchessdb.FontSize.save(picked);
            cz.openchessdb.FontSize.apply(picked);
            Theme.apply(Theme.current());
            languageListener.run();
        }
    }

    /** Takes a font file for the figurines and, on request, the pieces of the board; null for those of the application. */
    void setChessFont(Path file, boolean board) throws IOException {
        Figurines.setUserFont(file, board);
        LOG.info("Chess font: {}{}", file == null ? "the one of the application" : file, board ? ", on the board too" : "");
        showFigurinesAnew();
        status.setText(file == null ? t("chessFont.usualNow") : t("chessFont.done", file.getFileName().toString()));
    }

    void toggleFigurines() {
        Texts.saveFigurines(!Texts.figurines());
        showFigurinesAnew();
    }

    private void showFigurinesAnew() {
        for (GamePane pane : games) {
            pane.notation.showGame(pane.tree, pane.current);
            pane.kibitzers.rewrite();
            pane.repaint();
        }
        repaint();
    }

    private void chooseLanguage() {
        String[] names = Texts.LANGUAGES.stream().map(Texts::nameOf).toArray(String[]::new);
        Object chosen = JOptionPane.showInputDialog(window(), t("language.choose"), t("action.language"),
                JOptionPane.PLAIN_MESSAGE, null, names, Texts.nameOf(Texts.language()));
        if (chosen == null) {
            return;
        }
        java.util.Locale picked = Texts.LANGUAGES.get(java.util.Arrays.asList(names).indexOf(chosen));
        // Existing components keep their texts, so the window is rebuilt - and the game reloaded.
        if (!picked.equals(Texts.language()) && confirmLeavingGame()) {
            Texts.saveLanguage(picked);
            languageListener.run();
        }
    }

    static String nameOf(cz.openchessdb.FontSize size) {
        return switch (size) {
            case SMALL -> t("font.small");
            case NORMAL -> t("font.normal");
            case LARGE -> t("font.large");
            case LARGER -> t("font.larger");
            case LARGEST -> t("font.largest");
        };
    }

    /** Asks for a position (starting from the one on the main board) and lists the games that reach it. */
    private void searchPosition() {
        if (active() == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("search.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String fen = PositionSearchDialog.ask(window(), game().current.board());
        if (fen != null) {
            searchPosition(fen);
        }
    }

    /** Asks for search conditions of all kinds, starting from those in effect, and lists the games that meet them. */
    private void searchGames() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("find.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        boolean[] within = new boolean[1];
        GameSearch search = GameSearchDialog.ask(window(), tab.search.withPosition(tab.searchedPosition), game().current.board(), within);
        if (search != null) {
            searchGames(search, within[0]);
        }
    }

    /** Restricts the game list of the chosen database to the games meeting the conditions, position included. */
    void searchGames(GameSearch search) {
        searchGames(search, false);
    }

    /**
     * @param within whether only the games the list shows now are searched: a search in what was found before.
     *               What that search asked for is not kept, only the games it left.
     */
    void searchGames(GameSearch search, boolean within) {
        DatabaseTab tab = active();
        if (tab != null) {
            int[] among = within ? tab.games.listedGames() : null;
            ChessDatabase.PatternGames found = null;
            if (search.hasPattern()) {
                found = findPattern(tab, search, among);
                if (found == null) {
                    return; // given up, or it failed and that was said: the list stays as it is
                }
            }
            tab.within = among;
            tab.found = found;
            tab.search = search.withPosition(null);
            if (!samePosition(search.position(), tab.searchedPosition)) {
                tab.games.setFollowsBoard(false); // the user chose another position, or none
            }
            tab.searchedPosition = search.position();
            reloadList(tab);
        }
    }

    /**
     * Looks through the moves of the games that meet the other conditions of a search for the moves or
     * the theme it asks for. That takes as long as those games are many, so it is done once, when the
     * search is asked for, behind a dialog that shows how far it is and lets the user give it up.
     *
     * @return the games, or null if the user gave up or the search failed
     */
    private ChessDatabase.PatternGames findPattern(DatabaseTab tab, GameSearch search, int[] within) {
        // the position is not one of them: the list may change it, or follow the board, without a new search
        GameFilter among = within == null ? search.filter() : search.filter().among(within);
        cz.openchessdb.db.GamePattern pattern = search.pattern();
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            try {
                return tab.db.findPattern(among, pattern, null);
            } catch (IOException | RuntimeException e) {
                error(t("error.list"), e);
                return null;
            }
        }
        JDialog dialog = new JDialog(window(), t("find.title"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        javax.swing.JProgressBar bar = new javax.swing.JProgressBar();
        bar.setIndeterminate(true);
        JLabel state = new JLabel(t("find.pattern.starting"));
        JButton cancel = new JButton(t("swing.cancel"));
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        content.add(state, BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(420, 140);
        dialog.setLocationRelativeTo(window());
        dialog.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);

        Object[] outcome = new Object[1]; // the games, or what went wrong; null if the user gave up
        java.util.concurrent.atomic.AtomicBoolean cancelled = new java.util.concurrent.atomic.AtomicBoolean();
        Thread worker = new Thread(() -> {
            Object result;
            try {
                result = tab.db.findPattern(among, pattern, (done, of, found) -> {
                    SwingUtilities.invokeLater(() -> {
                        bar.setIndeterminate(false);
                        bar.setMaximum(of);
                        bar.setValue(done);
                        state.setText(t("find.pattern.progress", done, of, found));
                    });
                    return !cancelled.get();
                });
            } catch (Throwable e) { // whatever it is, the dialog has to close
                result = e;
            }
            Object got = result;
            SwingUtilities.invokeLater(() -> {
                outcome[0] = got;
                dialog.dispose();
            });
        }, "pattern-search");
        worker.setDaemon(true);
        cancel.addActionListener(e -> cancelled.set(true));
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cancelled.set(true);
            }
        });
        worker.start();
        dialog.setVisible(true); // until the worker is done
        if (outcome[0] instanceof Throwable e) {
            error(t("error.list"), e);
            return null;
        }
        return (ChessDatabase.PatternGames) outcome[0];
    }

    /** Restricts the game list to the games whose main line reaches the position; null lifts the restriction. */
    void searchPosition(String fen) {
        DatabaseTab tab = active();
        if (tab != null) {
            tab.games.setFollowsBoard(false); // the user chose a position: it stays until they say otherwise
            tab.searchedPosition = fen;
            reloadList(tab);
        }
    }

    /** Runs the tab's search again and shows the result in its list. */
    private void reloadList(DatabaseTab tab) {
        reloadList(tab, false);
    }

    /** @param keep true to keep the order and the selection of the list, for a reload the user did not ask for */
    private void reloadList(DatabaseTab tab, boolean keep) {
        if (tab == reference) {
            // its games may be others now: the tabs that show what it has for a position look anew
            for (GamePane pane : games) {
                pane.reference.refresh();
            }
        }
        tab.games.setPositionSearchActive(tab.searchedPosition != null);
        tab.games.setFilterActive(tab.search.hasConditions() || tab.within != null);
        try {
            String name = tab.games.filterText();
            GameFilter filter = switch (tab.games.playerSide()) {
                case WHITE -> GameFilter.all().white(name);
                case BLACK -> GameFilter.all().black(name);
                case ANY -> GameFilter.all().player(name);
            };
            if (tab.search.hasConditions()) { // the quick filter narrows the dialog's search further
                filter = filter.and(tab.search.filter());
            }
            if (tab.searchedPosition != null) {
                filter = filter.position(tab.searchedPosition);
            }
            if (tab.found != null) { // the moves or the theme of the search: looked for when it was asked for,
                // and now in the games added since
                tab.found = tab.db.findPatternInNewGames(tab.found, tab.search.pattern());
                int[] found = tab.found.ids();
                if (tab.within != null) { // a game added or changed since is not one of those the search stayed within
                    java.util.BitSet within = new java.util.BitSet();
                    for (int id : tab.within) {
                        within.set(id);
                    }
                    found = java.util.Arrays.stream(found).filter(within::get).toArray();
                }
                filter = filter.among(found);
            } else if (tab.within != null) {
                filter = filter.among(tab.within);
            }
            // deleted games stay in the list, crossed out, until the database is compacted
            filter = filter.withDeleted();
            if (keep) {
                tab.games.updateGames(tab.db.find(filter));
            } else {
                tab.games.setGames(tab.db.find(filter));
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.list"), e);
        }
        showStatus();
    }

    private void showStatus() {
        DatabaseTab tab = active();
        status.setText(tab == null ? t("status.noDatabase")
                : t("status.games", tab.path().toString(), tab.db.gameCount()));
    }

    // --- games through the clipboard ---

    /** Above this many games the user is asked before they are all put on the clipboard. */
    private static final int COPY_WITHOUT_ASKING = 20_000;

    /** Puts the games selected in the list on the clipboard as PGN; without a selection, the game in the editor. */
    /** What the Copy button offers: the game on the board as it is now, saved or not, or the games selected in the list. */
    private JPopupMenu copyMenu() {
        JPopupMenu menu = new JPopupMenu();
        menu.add(item(t("menu.copyGame"), this::copyBoardGame));
        menu.add(item(t("menu.copyFen"), () -> game().copyFen()));
        menu.add(item(t("menu.copyPicture"), () -> game().copyPicture()));
        DatabaseTab tab = active();
        int selected = tab == null ? 0 : tab.games.selectedLiveGames().length;
        JMenuItem listed = item(t("menu.copySelected", selected), this::copyGames);
        listed.setEnabled(selected > 0);
        menu.add(listed);
        return menu;
    }

    /** Puts the game on the board on the clipboard as PGN, with all that was done to it since it was saved. */
    void copyBoardGame() {
        game().copyBoardGame();
    }

    private void copyGames() {
        DatabaseTab tab = active();
        int count = tab == null ? 0 : tab.games.selectedLiveGames().length;
        if (count == 0 && tab != null && tab.games.selectedGames().length > 0) {
            status.setText(t("export.nothing")); // deleted games only are selected
            return;
        }
        if (count > COPY_WITHOUT_ASKING && JOptionPane.showConfirmDialog(window(), t("copy.many", count), t("action.copy"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            String pgn = selectionAsPgn();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pgn), null);
            status.setText(count == 0 ? t("copy.done.game") : t("copy.done", count));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            error(t("error.copy"), e);
        } finally {
            setCursor(null);
        }
    }

    /** Adds the games selected in the list of one database to another, which need not be shown. */
    void copyGames(DatabaseTab from, DatabaseTab target) {
        int[] ids = from.games.selectedLiveGames();
        if (ids.length == 0 || ids.length > COPY_WITHOUT_ASKING && JOptionPane.showConfirmDialog(window(),
                t("copy.many", ids.length), t("action.copy"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE)
                != JOptionPane.OK_OPTION) {
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            StringBuilder pgn = new StringBuilder();
            for (int id : ids) {
                pgn.append(from.db.game(id).pgn().strip()).append("\n\n");
            }
            ImportResult result = target.db.importPgn(new java.io.StringReader(pgn.toString()), null);
            reloadList(target);
            status.setText(t("paste.done", result.imported(), target.name()));
            if (result.rejected() > 0 || result.gamesWithTruncatedVariations() > 0) {
                showImportResult(from.name(), t("action.copy"), result);
            }
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            error(t("error.copy"), e);
        } finally {
            setCursor(null);
        }
    }

    /** The games selected in the chosen tab's list as PGN text; without a selection, the game in the editor. */
    String selectionAsPgn() throws IOException {
        DatabaseTab tab = active();
        int[] ids = tab == null ? new int[0] : tab.games.selectedLiveGames();
        if (ids.length == 0) {
            // deleted games only are selected: nothing to copy, rather than the game on the board
            return tab != null && tab.games.selectedGames().length > 0 ? "" : game().tree.toPgn();
        }
        StringBuilder sb = new StringBuilder();
        for (int id : ids) {
            sb.append(tab.db.game(id).pgn().strip()).append("\n\n");
        }
        return sb.toString();
    }

    /** Adds the games on the clipboard (PGN text) to the database whose tab is chosen. */
    private void pasteGames() {
        if (active() == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("action.paste"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String text;
        try {
            text = (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (UnsupportedFlavorException | IOException | RuntimeException e) {
            text = null; // the clipboard is empty or holds something else than text
        }
        if (text == null || text.isBlank()) {
            status.setText(t("paste.nothing"));
            return;
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        try {
            ImportResult result = pasteGames(text);
            if (result.rejected() > 0 || result.gamesWithTruncatedVariations() > 0) {
                showImportResult(t("paste.source"), t("action.paste"), result);
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.paste"), e);
        } finally {
            setCursor(null);
        }
    }

    /** Adds the games in the PGN text to the database whose tab is chosen. */
    ImportResult pasteGames(String pgn) throws IOException {
        DatabaseTab tab = active();
        // through a file: the import reads files, and does so in parallel
        Path file = Files.createTempFile("openchessdb-paste", ".pgn");
        try {
            Files.writeString(file, pgn, StandardCharsets.UTF_8);
            ImportResult result = tab.db.importPgn(file, StandardCharsets.UTF_8, null);
            reloadList(tab);
            status.setText(t("paste.done", result.imported(), tab.name()));
            return result;
        } finally {
            Files.deleteIfExists(file);
        }
    }

    /** What the last export wrote of the games; offered again at the next. */
    private boolean exportComments = true, exportVariations = true;

    /** Writes the games selected in the list - without a selection, all games listed - into a PGN file the user names. */
    private void exportPgn() {
        DatabaseTab tab = active();
        if (tab == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"), t("export.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        int[] ids = gamesToExport(tab);
        if (ids.length == 0) {
            JOptionPane.showMessageDialog(window(), t("export.nothing"), t("export.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser(startDirectory());
        chooser.setDialogTitle(t("export.choose", ids.length));
        String name = tab.name().replaceFirst("\\." + ChessDatabase.FILE_EXTENSION + "$", "");
        chooser.setFileFilter(PGN_FILES);
        chooser.setSelectedFile(new File(name + ".pgn"));
        // what of the games is written: all, the bare moves, or the moves with the comments or the variations only
        javax.swing.JCheckBox comments = new javax.swing.JCheckBox(t("export.comments"), exportComments);
        javax.swing.JCheckBox variations = new javax.swing.JCheckBox(t("export.variations"), exportVariations);
        JPanel what = new JPanel();
        what.setLayout(new javax.swing.BoxLayout(what, javax.swing.BoxLayout.Y_AXIS));
        what.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        what.add(new JLabel(t("export.what")));
        what.add(javax.swing.Box.createVerticalStrut(6));
        what.add(comments);
        what.add(variations);
        chooser.setAccessory(what);
        if (chooser.showSaveDialog(window()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        exportComments = comments.isSelected();
        exportVariations = variations.isSelected();
        boolean withComments = exportComments, withVariations = exportVariations;
        Path chosen = chooser.getSelectedFile().toPath();
        Path file = chosen.getFileName().toString().contains(".") ? chosen : chosen.resolveSibling(chosen.getFileName() + ".pgn");
        if (Files.exists(file) && JOptionPane.showConfirmDialog(window(), t("export.overwrite", file.getFileName().toString()),
                t("export.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }

        JDialog progress = new JDialog(window(), t("export.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JLabel label = new JLabel(t("export.games", 0, ids.length));
        JProgressBar bar = new JProgressBar(0, ids.length);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        progress.setContentPane(p);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.setSize(380, 120);
        progress.setLocationRelativeTo(window());

        SwingWorker<Void, Integer> worker = new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws IOException {
                writePgn(tab, ids, file, withComments, withVariations, this::publish);
                return null;
            }

            @Override
            protected void process(List<Integer> written) {
                int n = written.get(written.size() - 1);
                bar.setValue(n);
                label.setText(t("export.games", n, ids.length));
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    get();
                    LOG.info("Exported {} games from {} to {}", ids.length, tab.path(), file);
                    status.setText(t("export.done", ids.length, file.getFileName().toString()));
                } catch (Exception e) {
                    error(t("error.export"), e.getCause() != null ? e.getCause() : e);
                }
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    /**
     * Opens the print dialog: for the game in the editor, or - asked for from the game list - for
     * the games selected there. The dialog lets the user switch between the two.
     */
    private void print(boolean fromList) {
        DatabaseTab tab = active();
        int[] ids = tab == null ? new int[0] : gamesToExport(tab);
        boolean selection = tab != null && tab.games.selectedLiveGames().length > 0;
        PrintDialog.show(window(), game().tree, tab == null ? null : tab.db, ids, selection, fromList && ids.length > 0);
    }

    /** The games an export takes: those selected in the tab's list, or - without a selection - all that are listed. */
    int[] gamesToExport(DatabaseTab tab) {
        // a selection of deleted games only is a selection of no games, not a wish for all of them
        return tab.games.selectedGames().length > 0 ? tab.games.selectedLiveGames() : tab.games.listedGames();
    }

    /** Writes the games as PGN in UTF-8, replacing the file; reports the number written so far now and then. */
    static void writePgn(DatabaseTab tab, int[] ids, Path file, boolean comments, boolean variations,
            java.util.function.IntConsumer written) throws IOException {
        try (java.io.BufferedWriter out = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (int i = 0; i < ids.length; i++) {
                Game game = tab.db.game(ids[i]);
                String pgn;
                if (comments && variations) {
                    pgn = game.pgn(); // as it is in the database
                } else {
                    try {
                        GameTree bare = GameTree.of(game);
                        if (!comments && !variations) {
                            bare.strip();
                        } else if (!comments) {
                            bare.clearComments();
                        } else {
                            bare.removeVariations();
                        }
                        pgn = bare.toPgn();
                    } catch (RuntimeException e) {
                        // a game the editor cannot take apart is better written whole than not at all
                        LOG.warn("Game {} of {} is exported as it is", ids[i] + 1, tab.path(), e);
                        pgn = game.pgn();
                    }
                }
                out.write(pgn.strip());
                out.write("\n\n");
                if ((i + 1) % 500 == 0 || i + 1 == ids.length) {
                    written.accept(i + 1);
                }
            }
        }
    }

    DatabaseTab activeTab() {
        return active();
    }

    /** For file choosers: folders and files whose name ends in .pgn, whatever the case. */
    static final FileFilter PGN_FILES = new FileFilter() {
        @Override
        public boolean accept(File f) {
            return f.isDirectory() || f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pgn");
        }

        @Override
        public String getDescription() {
            return t("pgn.filter");
        }
    };

    /** What the import reads: PGN files, the header files of ChessBase databases and ChessBase archives. */
    static final FileFilter IMPORT_FILES = new FileFilter() {
        @Override
        public boolean accept(File f) {
            String name = f.getName().toLowerCase(java.util.Locale.ROOT);
            return f.isDirectory() || name.endsWith(".pgn") || name.endsWith(".cbh") || name.endsWith(".2cbh") || name.endsWith(".cbf") || name.endsWith(".cbv");
        }

        @Override
        public String getDescription() {
            return t("import.filter");
        }
    };

    /**
     * Imports a file of games into a database: a PGN file, or a ChessBase database - given its
     * {@code .cbh} file, or packed as a {@code .cbv} archive. The encoding is that of the PGN text; of a ChessBase database it says how
     * to read what is not UTF-8, and UTF-8 itself and ISO-8859-1 stand for the code page of western Europe.
     */
    static ImportResult importFile(ChessDatabase db, Path file, Charset charset, ImportListener listener) throws IOException {
        // windows-1252 is ISO-8859-1 with characters where that has none, and what ChessBase writes in western Europe
        Charset codePage = charset.equals(StandardCharsets.UTF_8) || charset.equals(StandardCharsets.ISO_8859_1)
                ? cz.openchessdb.db.cbh.CbhDatabase.WESTERN : charset;
        if (cz.openchessdb.db.cbh.CbhDatabase.isCbh(file)) {
            return db.importCbh(file, codePage, listener);
        }
        if (cz.openchessdb.db.cbh.CbvArchive.isCbv(file)) {
            return db.importCbv(file, codePage, listener);
        }
        return db.importPgn(file, charset, listener);
    }

    private void importPgn() {
        DatabaseTab shown = active();
        if (shown == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("import.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser(startDirectory());
        chooser.setDialogTitle(t("import.title"));
        chooser.setFileFilter(IMPORT_FILES); // "All files" stays on offer for PGN under another name
        JComboBox<String> encoding = new JComboBox<>(new String[] {"UTF-8", "windows-1250", "ISO-8859-1"});
        JPanel coding = new JPanel(new FlowLayout(FlowLayout.LEFT));
        coding.add(new JLabel(t("import.encoding")));
        coding.add(encoding);
        // into the main database instead of the one showing: only on request, and only while there is a main one
        javax.swing.JCheckBox intoMain = new javax.swing.JCheckBox(t("import.intoMain"));
        intoMain.setEnabled(reference != null && reference != shown);
        intoMain.setToolTipText(reference == null ? t("import.intoMain.none")
                : reference == shown ? t("import.intoMain.same", reference.name()) : t("import.intoMain.tip", reference.name(), shown.name()));
        JPanel accessory = new JPanel(new BorderLayout());
        JPanel rows = new JPanel(new java.awt.GridLayout(0, 1));
        rows.add(coding);
        rows.add(intoMain);
        accessory.add(rows, BorderLayout.NORTH);
        chooser.setAccessory(accessory);
        if (chooser.showOpenDialog(window()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        DatabaseTab target = importTarget(shown, intoMain.isSelected());
        Path file = chooser.getSelectedFile().toPath();
        Charset charset = Charset.forName((String) encoding.getSelectedItem());

        JDialog progress = new JDialog(window(), t("import.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JLabel label = new JLabel(t("import.reading", file.getFileName().toString()));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JPanel p = new JPanel(new BorderLayout(0, 10));
        p.setBorder(BorderFactory.createEmptyBorder(16, 20, 16, 20));
        p.add(label, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        progress.setContentPane(p);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.setSize(380, 120);
        progress.setLocationRelativeTo(window());

        // what a ChessBase database holds about the first games that could not be read: it goes into the report
        List<String> diagnoses = java.util.Collections.synchronizedList(new ArrayList<>());
        SwingWorker<ImportResult, String> worker = new SwingWorker<>() {
            @Override
            protected ImportResult doInBackground() throws IOException {
                return importFile(target.db, file, charset, new ImportListener() {
                    @Override
                    public void gamesProcessed(long n) {
                        publish(t("import.games", n));
                    }

                    @Override
                    public void indexingPositions() {
                        publish(t("import.indexing"));
                    }

                    @Override
                    public void indexingProgress(int percent) {
                        publish("%" + percent);
                    }

                    @Override
                    public void diagnosis(String text) {
                        diagnoses.add(text);
                    }
                });
            }

            @Override
            protected void process(List<String> messages) {
                String last = messages.get(messages.size() - 1);
                if (last.startsWith("%")) { // how far the indexing is: the bar shows it from here on
                    int percent = Integer.parseInt(last.substring(1));
                    bar.setIndeterminate(false);
                    bar.setValue(percent);
                    label.setText(t("import.indexing.percent", percent));
                } else {
                    label.setText(last);
                }
            }

            @Override
            protected void done() {
                progress.dispose();
                try {
                    ImportResult result = get();
                    Path report = writeImportReport(file, target.path(), result, List.copyOf(diagnoses));
                    LOG.info("Imported {} into {}: {} games, {} rejected, {} deleted and {} texts left out, lines cut short in {} games; {};"
                            + " report: {}", file, target.path(), result.imported(), result.rejected(),
                            result.deleted(), result.texts(), result.gamesWithTruncatedVariations(),
                            result.reasons(), report == null ? "none" : report);
                    showImportResult(file.getFileName().toString(), t("import.title"), result, report);
                } catch (Exception e) {
                    error(t("error.import"), e.getCause() != null ? e.getCause() : e);
                }
                reloadList(target);
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    /** Where an import goes: into the main database if that was asked for and there still is one, else into the one showing. */
    DatabaseTab importTarget(DatabaseTab shown, boolean intoMain) {
        return intoMain && reference != null && open.contains(reference) ? reference : shown;
    }

    /** So many of the games with a line cut short, and of those not imported, are named in the window; the report has more. */
    private static final int CUT_GAMES_SHOWN = 10, ERRORS_SHOWN = 20;
    /** Without a report - games copied or pasted - the window is all there is, and it names so many of each. */
    private static final int SHOWN_WITHOUT_REPORT = 500;
    /** So many reports of imports are kept beside the log; older ones go when a new one is written. */
    private static final int REPORTS_KEPT = 20;

    /**
     * Writes down what an import left out or cut short, game by game, beside the log - where the
     * games are too many for a window. Null if there is nothing to write down, or it could not be written.
     */
    static Path writeImportReport(Path source, Path target, ImportResult r, List<String> diagnoses) {
        if (r.cutGames().isEmpty() && r.errors().isEmpty()) {
            return null;
        }
        try {
            Path dir = cz.openchessdb.Log.directory();
            java.nio.file.Files.createDirectories(dir);
            Path file = dir.resolve("import-" + java.time.LocalDateTime.now()
                    .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".txt");
            StringBuilder text = new StringBuilder();
            text.append(source).append("\n-> ").append(target).append("\n\n").append(importSummary(r, Integer.MAX_VALUE, Integer.MAX_VALUE));
            if (!diagnoses.isEmpty()) {
                // for whoever looks into it: not for the user to read, so in one language
                text.append("\n\nFor the developers - what the source holds about the first games that could not be read:\n");
                for (String diagnosis : diagnoses) {
                    text.append('\n').append(diagnosis);
                }
            }
            java.nio.file.Files.writeString(file, text.toString(), java.nio.charset.StandardCharsets.UTF_8);
            try (java.util.stream.Stream<Path> files = java.nio.file.Files.list(dir)) {
                // the names sort by time; the oldest reports make room
                List<Path> reports = files.filter(f -> f.getFileName().toString().matches("import-\\d{8}-\\d{6}\\.txt")).sorted().toList();
                for (Path old : reports.subList(0, Math.max(0, reports.size() - REPORTS_KEPT))) {
                    java.nio.file.Files.deleteIfExists(old);
                }
            }
            return file;
        } catch (IOException | RuntimeException e) {
            LOG.warn("The report of the import could not be written", e);
            return null;
        }
    }

    private void showImportResult(String source, String title, ImportResult r) {
        showImportResult(source, title, r, null);
    }

    private void showImportResult(String source, String title, ImportResult r, Path report) {
        String text = source + "\n\n" + importSummary(r, report == null ? SHOWN_WITHOUT_REPORT : CUT_GAMES_SHOWN,
                report == null ? SHOWN_WITHOUT_REPORT : ERRORS_SHOWN) + (report == null ? "" : "\n" + t("import.result.report", report) + "\n");
        JTextArea area = new JTextArea(text, Math.min(18, (int) text.lines().count() + 1), 60);
        area.setEditable(false);
        JOptionPane.showMessageDialog(window(), new JScrollPane(area), title,
                r.rejected() > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    /** What an import did, in words; of the games with a line cut short and of those not imported, as many as asked for are named. */
    static String importSummary(ImportResult r, int cutGames, int errors) {
        StringBuilder sb = new StringBuilder(t("import.result.imported", r.imported()) + "\n");
        if (r.gamesWithTruncatedVariations() > 0) {
            sb.append(t("import.result.truncated", r.gamesWithTruncatedVariations())).append('\n');
            r.cutGames().stream().limit(cutGames).forEach(game -> sb.append("  ").append(game).append('\n'));
            if (r.gamesWithTruncatedVariations() > Math.min(cutGames, r.cutGames().size())) {
                sb.append("  …\n");
            }
        }
        if (r.deleted() > 0) {
            sb.append(t("import.result.deleted", r.deleted())).append('\n');
        }
        if (r.texts() > 0) {
            sb.append(t("import.result.texts", r.texts())).append('\n');
        }
        if (r.rejected() > 0) {
            sb.append('\n').append(t("import.result.rejected", r.rejected())).append('\n');
            r.reasons().forEach((reason, games) -> sb.append("  ").append(t("import.result.reason", games, reason)).append('\n'));
            if (!r.reasons().isEmpty() && !r.errors().isEmpty()) {
                sb.append('\n').append(t("import.result.examples")).append('\n');
            }
            r.errors().stream().limit(errors).forEach(e -> sb.append("  ").append(e).append('\n'));
            if (r.rejected() > Math.min(errors, r.errors().size())) {
                sb.append("  …\n");
            }
        }
        return sb.toString();
    }

    private Window window() {
        if (chosen != null && chosen.window != null && chosen.window.isActive()) {
            return chosen.window; // a question asked from a game in a window of its own belongs to that window
        }
        // a question asked from a game list in a window of its own belongs to that window
        return front != null && front.window != null && front.window.isActive() ? front.window : SwingUtilities.getWindowAncestor(this);
    }

    private void error(String what, Throwable e) {
        error(window(), what, e);
    }

    private void error(Window over, String what, Throwable e) {
        LOG.error("{}", what, e); // the user sees only the message; the log keeps where it came from
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        JOptionPane.showMessageDialog(over, what + ":\n" + message, "OpenChessDB", JOptionPane.ERROR_MESSAGE);
    }
}

package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Texts;
import cz.technecium.openchessdb.Theme;
import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.source.GameSource;
import cz.technecium.openchessdb.source.SourceDownload;
import cz.technecium.openchessdb.source.SourceList;
import cz.technecium.openchessdb.source.UpdateCheck;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.db.GameFilter;
import cz.technecium.openchessdb.db.ImportListener;
import cz.technecium.openchessdb.db.ImportResult;
import cz.technecium.openchessdb.db.InvalidGameException;
import cz.technecium.openchessdb.analysis.Duplicates;
import cz.technecium.openchessdb.analysis.Annotator;
import cz.technecium.openchessdb.engine.EngineConfig;
import cz.technecium.openchessdb.engine.EngineList;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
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
import javax.swing.JMenu;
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
 * one game being edited, and the actions on them. The game in the editor stays there when another
 * database's tab is chosen; it belongs to the database it was loaded from or first saved into. The window frame only hosts it and its menu bar.
 */
public final class MainView extends JPanel {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(MainView.class);
    /** The move symbols by NAG number; index 0 stands for "no symbol". */
    private static final String[] GLYPHS = {"", "!", "?", "!!", "??", "!?", "?!"};

    private final BoardPanel board = new BoardPanel();
    private final NotationPane notation = new NotationPane();
    /** The notation and, on a second tab, the opening tree of the position on the board. */
    private final JTabbedPane gameTabs = new JTabbedPane();
    private final OpeningTreePanel openingTree = new OpeningTreePanel();
    /** The tab of the endgame tablebase; it is among the tabs only while the tables know the position on the board. */
    private final OpeningTreePanel tablebase = new OpeningTreePanel(true);
    /** The user was looking at the tablebase when its tab went away: it is shown again when it comes back. */
    private boolean tablebaseWanted;
    /** Set while the tabs beside the board are changed by the program rather than by the user. */
    private boolean arrangingTabs;
    /** One tab per open database; each tab's component is the {@link DatabaseTab#games} of its entry in {@link #open}. */
    private final JTabbedPane databases = new JTabbedPane();
    private final List<DatabaseTab> open = new ArrayList<>();
    private final CardLayout listCards = new CardLayout();
    private final JPanel listArea = new JPanel(listCards);
    private final KibitzerArea kibitzers = new KibitzerArea();
    private JSplitPane analysis;
    private final JLabel header = new JLabel(" ");
    private final JLabel details = new JLabel(" ");
    private final JLabel status = new JLabel(t("status.noDatabase"));
    /** At the right of the status bar while a newer version is known of: a click opens the page to get it from. */
    private final JLabel updateLink = new JLabel();
    /** The newer version found, if any; it outlives the view, which is built anew when the language changes. */
    private static UpdateCheck.Release newer;
    /** The view that is showing: the one to tell of a newer version, also if another one asked. */
    private static MainView showing;
    /** Says whether the game in the editor is saved: red while it has changes that are not in a database. */
    private final JLabel saveState = Theme.label(" ", this::saveStateColour);
    private Consumer<String> titleListener = title -> {};
    private Runnable languageListener = () -> {};

    /** The database the edited game is stored in; null for a game that was never saved. */
    private DatabaseTab gameTab;
    private GameTree tree = GameTree.newGame();
    private MoveNode current = tree.root();
    /** Id of the edited game in the database, or -1 for a game that was never saved. */
    private int gameId = -1;
    private boolean dirty;
    /** The game as it was after one of the changes made to it. */
    private record Step(GameTree game, long number) {}

    /** The states of the game before the changes made, the latest first, and those taken back. */
    private final java.util.ArrayDeque<Step> undone = new java.util.ArrayDeque<>(), redone = new java.util.ArrayDeque<>();
    private long steps;
    private Step last = new Step(tree.copy(), 0);
    /** The number of the state that is in the database, or that the game began with. */
    private long savedStep;
    private JButton undoButton, redoButton;

    public MainView() {
        super(new BorderLayout());
        showing = this;
        header.setFont(header.getFont().deriveFont(Font.BOLD, header.getFont().getSize2D() + 3f));

        JPanel navigation = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 4));
        navigation.add(button("|<", t("nav.start.tip"), this::goToStart));
        // the wheel over the board plays the game: towards the user a move on, away a move back
        board.addMouseWheelListener(e -> {
            if ((e.getModifiersEx() & java.awt.event.InputEvent.BUTTON1_DOWN_MASK) != 0) {
                return; // a piece is in the hand
            }
            for (int i = Math.abs(e.getWheelRotation()); i > 0; i--) {
                if (e.getWheelRotation() > 0) {
                    goForward();
                } else {
                    goBack();
                }
            }
        });
        navigation.add(button("<", t("nav.back.tip"), this::goBack));
        navigation.add(button(">", t("nav.forward.tip"), this::goForward));
        navigation.add(button(">|", t("nav.end.tip"), this::goToEnd));
        navigation.add(Box.createHorizontalStrut(12));
        navigation.add(button(t("nav.flip"), t("nav.flip.tip"), this::flipBoard));
        navigation.add(Box.createHorizontalStrut(12));
        String shortcut = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+";
        undoButton = button("\u21b6", t("nav.undo.tip", shortcut), this::undo);
        redoButton = button("\u21b7", t("nav.redo.tip", shortcut), this::redo);
        undoButton.setEnabled(false);
        redoButton.setEnabled(false);
        navigation.add(undoButton);
        navigation.add(redoButton);
        JPanel boardArea = new JPanel(new BorderLayout());
        boardArea.setBorder(BorderFactory.createEmptyBorder(8, 8, 0, 8));
        boardArea.add(board, BorderLayout.CENTER);
        boardArea.add(navigation, BorderLayout.SOUTH);

        JPanel headerPanel = new JPanel(new BorderLayout(8, 2));
        headerPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 6, 8));
        headerPanel.add(header, BorderLayout.CENTER);
        JPanel underHeader = new JPanel(new BorderLayout(12, 0));
        underHeader.add(details, BorderLayout.CENTER);
        underHeader.add(saveState, BorderLayout.EAST);
        saveState.setIcon(new javax.swing.Icon() { // a dot in the colour of the state
            @Override
            public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
                java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(saveState.getForeground());
                g2.fillOval(x, y + 1, 8, 8);
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return 8;
            }

            @Override
            public int getIconHeight() {
                return 10;
            }
        });
        headerPanel.add(underHeader, BorderLayout.SOUTH);
        headerPanel.add(button(t("header.gameData"), t("header.gameData.tip"), this::editGameData), BorderLayout.EAST);
        JScrollPane notationScroll = new JScrollPane(notation);
        notationScroll.setBorder(BorderFactory.createEmptyBorder());
        notation.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        JPanel gameArea = new JPanel(new BorderLayout());
        kibitzers.setMinimumSize(new Dimension(0, 0));
        kibitzers.onCountChange(this::fitKibitzers);
        kibitzers.onLine(this::addEngineLine);
        gameTabs.addTab(t("tab.notation"), notationScroll);
        gameTabs.addTab(t("tab.tree"), null, openingTree, t("tab.tree.tip"));
        gameTabs.setFocusable(false);
        gameTabs.addChangeListener(e -> {
            openingTree.setActive(gameTabs.getSelectedComponent() == openingTree);
            tablebase.setActive(gameTabs.getSelectedComponent() == tablebase);
            if (!arrangingTabs) {
                tablebaseWanted = false; // the user chose a tab
            }
        });
        tablebase.onMove(this::playTreeMove);
        openingTree.onMove(this::playTreeMove);
        openingTree.onGame(this::openMasterGame);
        openingTree.onCopy(ids -> masterGames(ids, pgn -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pgn), null);
            status.setText(t("copy.done", ids.size()));
        }));
        openingTree.copyTargets(() -> {
            Map<String, java.util.function.Consumer<List<String>>> targets = new java.util.LinkedHashMap<>();
            for (DatabaseTab tab : open) {
                boolean twin = open.stream().anyMatch(o -> o != tab && o.name().equals(tab.name()));
                targets.put(twin ? tab.path().toAbsolutePath().toString() : tab.name(), ids -> masterGames(ids, pgn -> {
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
                        error(t("error.paste"), e);
                    }
                }));
            }
            return targets;
        });
        analysis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, gameTabs, kibitzers);
        analysis.setResizeWeight(1.0); // extra height goes to the notation
        analysis.setBorder(null);
        gameArea.add(headerPanel, BorderLayout.NORTH);
        gameArea.add(analysis, BorderLayout.CENTER);
        gameArea.setPreferredSize(new Dimension(560, 520));

        JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, boardArea, gameArea);
        top.setResizeWeight(0.5);
        top.setBorder(null);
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
                javax.swing.JMenuItem close = new javax.swing.JMenuItem(t("action.db.close.tip"));
                close.addActionListener(a -> closeDatabase(tab));
                menu.add(close);
                menu.show(databases, e.getX(), e.getY());
                pressed = null;
                return true;
            }
        });
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, top, listArea);
        split.setResizeWeight(0.72);
        split.setBorder(null);
        add(createRibbon(), BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
        status.setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.add(status, BorderLayout.CENTER);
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

        board.setListener(this::movePlayed);
        board.setMarkListener(marks -> {
            tree.setMarks(current, marks);
            changed();
        });
        notation.setListener(new NotationPane.Listener() {
            @Override
            public void moveSelected(MoveNode node) {
                select(node);
            }

            @Override
            public void menuRequested(MoveNode node, Component on, int x, int y) {
                moveMenu(node).show(on, x, y);
            }

            @Override
            public void commentClicked(MoveNode node) {
                SwingUtilities.invokeLater(() -> editComment(node)); // a dialog: not from inside the mouse event
            }
        });

        showGame();
    }

    /**
     * Arrow keys replay the game wherever the keyboard focus is - the game list and the buttons
     * would otherwise keep them for themselves. Only a text field being typed into, an open menu
     * and other windows (dialogs) are left alone.
     */
    private final KeyEventDispatcher replayKeys = this::replayKey;

    boolean replayKey(KeyEvent e) {
        Component target = e.getComponent();
        if (e.getID() != KeyEvent.KEY_PRESSED || target == null
                || MenuSelectionManager.defaultManager().getSelectedPath().length > 0) {
            return false;
        }
        Window mine = SwingUtilities.getWindowAncestor(this);
        Window its = target instanceof Window w ? w : SwingUtilities.getWindowAncestor(target);
        // the main window, or a game list in a window of its own
        boolean inThisWindow = mine != null
                ? its == mine || open.stream().anyMatch(tab -> tab.window != null && tab.window == its)
                : SwingUtilities.isDescendingFrom(target, this);
        if (!inThisWindow) {
            return false;
        }
        if (e.getModifiersEx() == shortcutMask()) {
            // the ribbon has no menu accelerators, so its keyboard shortcuts live here
            Runnable command = switch (e.getKeyCode()) {
                case KeyEvent.VK_N -> this::newGame;
                case KeyEvent.VK_S -> this::saveGame;
                case KeyEvent.VK_D -> this::editGameData;
                case KeyEvent.VK_O -> this::openDatabase;
                case KeyEvent.VK_I -> this::importPgn;
                case KeyEvent.VK_F -> this::searchPosition;
                case KeyEvent.VK_G -> this::searchGames;
                case KeyEvent.VK_P -> () -> print(false);
                case KeyEvent.VK_K -> () -> editComment(current);
                // in a list the key copies the games selected, in a text what is selected; elsewhere the game on the board
                case KeyEvent.VK_C -> target instanceof JTable || target instanceof JList
                        || target instanceof JTextComponent text && (text.isEditable() || text.getSelectedText() != null)
                        ? null : this::copyBoardGame;
                // in a field one types into, these keys are about the typing
                case KeyEvent.VK_Z -> target instanceof JTextComponent text && text.isEditable() ? null : this::undo;
                case KeyEvent.VK_Y -> target instanceof JTextComponent text && text.isEditable() ? null : this::redo;
                case KeyEvent.VK_E -> this::toggleKibitzers;
                case KeyEvent.VK_B -> this::flipBoard;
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
            case KeyEvent.VK_LEFT -> this::goBack;
            case KeyEvent.VK_RIGHT -> this::goForward;
            case KeyEvent.VK_HOME -> this::goToStart;
            case KeyEvent.VK_END -> this::goToEnd;
            case KeyEvent.VK_UP -> list ? null : this::previousVariation;
            case KeyEvent.VK_DOWN -> list ? null : this::nextVariation;
            case KeyEvent.VK_F10 -> () -> SwingUtilities.invokeLater(this::nextGame); // may ask about unsaved changes
            // Enter in the game list opens the game selected there
            case KeyEvent.VK_ENTER -> active() != null && target == active().games.table() && active().games.selectedGame() >= 0
                    ? () -> SwingUtilities.invokeLater(this::openSelectedGame) : null;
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

    @Override
    public void addNotify() {
        super.addNotify();
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(replayKeys);
        listenedTo = SwingUtilities.getWindowAncestor(this);
        if (listenedTo != null) {
            listenedTo.addWindowListener(mainWindow);
        }
    }

    @Override
    public void removeNotify() {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(replayKeys);
        if (listenedTo != null) {
            listenedTo.removeWindowListener(mainWindow);
            listenedTo = null;
        }
        super.removeNotify();
    }

    /** Puts the keyboard focus on the board, away from the search field. */
    public void focusBoard() {
        board.requestFocusInWindow();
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

    private Ribbon createRibbon() {
        String key = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "⌘" : "Ctrl+";
        Ribbon ribbon = new Ribbon();
        Ribbon.Tab home = ribbon.tab(t("ribbon.home"));
        home.group(t("group.database"))
                .button(t("action.db.new"), Ribbon.Glyph.DATABASE_NEW, t("action.db.new.tip"), this::newDatabase)
                .button(t("action.db.open"), Ribbon.Glyph.DATABASE_OPEN, t("action.db.open.tip", key), this::openDatabase)
                .button(t("action.db.close"), Ribbon.Glyph.DATABASE_CLOSE, t("action.db.close.tip"), this::closeActiveDatabase)
                .button(t("action.import"), Ribbon.Glyph.IMPORT, t("action.import.tip", key), this::importPgn)
                .button(t("action.export"), Ribbon.Glyph.EXPORT, t("action.export.tip"), this::exportPgn)
                .button(t("action.sources"), Ribbon.Glyph.SOURCES, t("action.sources.tip"), this::manageSources)
                .button(t("action.print"), Ribbon.Glyph.PRINT, t("action.print.tip", key), () -> print(false));
        home.group(t("group.clipboard"))
                .menuButton(t("action.copy"), Ribbon.Glyph.COPY, t("action.copy.tip", key), this::copyMenu)
                .button(t("action.paste"), Ribbon.Glyph.PASTE, t("action.paste.tip", key), this::pasteGames);
        home.group(t("group.game"))
                .menuButton(t("action.game.new"), Ribbon.Glyph.GAME_NEW, t("action.game.new.tip", key), this::newGameMenu)
                .button(t("action.save"), Ribbon.Glyph.SAVE, t("action.save.tip", key), this::saveGame)
                .button(t("action.gameData"), Ribbon.Glyph.GAME_DATA, t("action.gameData.tip", key), this::editGameData)
                .button(t("action.delete"), Ribbon.Glyph.DELETE, t("action.delete.tip"), this::deleteGame);
        home.group(t("group.search"))
                .button(t("action.find"), Ribbon.Glyph.FILTER, t("action.find.tip", key), this::searchGames)
                .button(t("action.position"), Ribbon.Glyph.SEARCH, t("action.position.tip", key), this::searchPosition);
        home.group(t("group.board"))
                .button(t("action.flip"), Ribbon.Glyph.FLIP, t("action.flip.tip", key), this::flipBoard);
        // the engine at hand where most of the work is done; all that is done with engines is on the Analysis tab
        home.group(t("group.engine"))
                .button(t("action.kibitzer.toggle"), Ribbon.Glyph.START_STOP, t("action.kibitzer.toggle.tip", key),
                        this::toggleKibitzers);
        Ribbon.Tab annotate = ribbon.tab(t("ribbon.annotate"));
        annotate.group(t("group.text"))
                .button(t("action.comment"), Ribbon.Glyph.COMMENT, t("action.comment.tip", key), () -> editComment(current))
                .button(t("action.diagram"), Ribbon.Glyph.DIAGRAM, t("action.diagram.tip"), () -> toggleDiagram(current))
                .button(t("action.uncomment"), Ribbon.Glyph.UNCOMMENT, t("action.uncomment.tip"), this::removeComments);
        Ribbon.Group symbols = annotate.group(t("group.symbol"));
        for (int nag = 1; nag < GLYPHS.length; nag++) {
            int n = nag;
            symbols.button(t("symbol." + nag + ".label"), GLYPHS[nag],
                    t("symbol.tip", t("symbol." + nag + ".meaning"), GLYPHS[nag]), () -> setSymbol(current, n));
        }
        symbols.button(t("symbol.none"), "\u2013", t("symbol.none.tip"), () -> setSymbol(current, 0));
        // the symbols for the position share one button: eight more would not fit into a window of ordinary width
        symbols.menuButton(t("action.evaluation"), "\u00b1", t("action.evaluation.tip"), () -> {
            JPopupMenu menu = new JPopupMenu();
            evaluationItems(current).forEach(menu::add);
            return menu;
        });
        annotate.group(t("group.variation"))
                .button(t("action.promote"), Ribbon.Glyph.PROMOTE, t("action.promote.tip"), () -> promote(current))
                .button(t("action.deleteMove"), Ribbon.Glyph.CUT, t("action.deleteMove.tip"), () -> deleteMove(current));
        Ribbon.Tab analysis = ribbon.tab(t("ribbon.analysis"));
        analysis.group(t("group.engine"))
                .button(t("action.kibitzer"), Ribbon.Glyph.ENGINE, t("action.kibitzer.tip"), this::addKibitzer)
                .button(t("action.kibitzer.toggle"), Ribbon.Glyph.START_STOP, t("action.kibitzer.toggle.tip", key),
                        this::toggleKibitzers)
                .button(t("action.engines"), Ribbon.Glyph.ENGINES, t("action.engines.tip"), this::manageEngines);
        analysis.group(t("group.game"))
                .button(t("action.annotate"), Ribbon.Glyph.ANNOTATE, t("action.annotate.tip"), this::annotateGame);
        analysis.group(t("group.player"))
                .button(t("action.profile"), Ribbon.Glyph.PROFILE, t("action.profile.tip"), this::playerProfile);
        Ribbon.Tab maintenance = ribbon.tab(t("ribbon.maintenance"));
        maintenance.group(t("group.database"))
                .button(t("action.duplicates"), Ribbon.Glyph.DUPLICATES, t("action.duplicates.tip"), this::findDuplicates)
                .button(t("action.deleted"), Ribbon.Glyph.RESTORE, t("action.deleted.tip"), this::showDeleted)
                .button(t("action.compact"), Ribbon.Glyph.COMPACT, t("action.compact.tip"), this::compactDatabase);
        // a tab of its own: the Home tab has no room left for it in a window of ordinary width
        Ribbon.Tab settings = ribbon.tab(t("ribbon.settings"));
        settings.group(t("group.appearance"))
                .button(t("action.language"), Ribbon.Glyph.LANGUAGE, t("action.language.tip"), this::chooseLanguage)
                .button(t("action.theme"), Ribbon.Glyph.THEME, t("action.theme.tip"), this::toggleTheme)
                .button(t("action.font"), Ribbon.Glyph.FONT, t("action.font.tip"), this::chooseFontSize)
                .button(t("action.figurines"), Ribbon.Glyph.FIGURINES, t("action.figurines.tip"), this::toggleFigurines);
        settings.group(t("group.application"))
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

    private JPopupMenu moveMenu(MoveNode node) {
        JPopupMenu menu = new JPopupMenu();
        menu.add(item(t("menu.comment"), () -> editComment(node)));
        JMenu symbols = new JMenu(t("menu.symbol"));
        for (int nag = 0; nag < GLYPHS.length; nag++) {
            int n = nag;
            String label = nag == 0 ? t("symbol.menuNone") : GLYPHS[nag] + "  " + t("symbol." + nag + ".meaning");
            symbols.add(item(label, () -> setSymbol(node, n)));
        }
        menu.add(symbols);
        JMenu evaluations = new JMenu(t("menu.evaluation"));
        evaluationItems(node).forEach(evaluations::add);
        menu.add(evaluations);
        javax.swing.JCheckBoxMenuItem diagram = new javax.swing.JCheckBoxMenuItem(t("menu.diagram"), node.diagram());
        diagram.addActionListener(e -> toggleDiagram(node));
        menu.add(diagram);
        menu.add(item(t("menu.copyGame"), this::copyBoardGame));
        JMenuItem promote = item(t("menu.promote"), () -> promote(node));
        promote.setEnabled(!tree.isMainLine(node));
        menu.add(promote);
        menu.addSeparator();
        menu.add(item(t("menu.deleteMove"), () -> deleteMove(node)));
        return menu;
    }

    // --- the game being edited ---

    /** Shows the whole current game again: header, notation and board. */
    private void showGame() {
        Map<String, String> tags = tree.tags();
        header.setText(player(tags, "White", "WhiteElo", t("header.white")) + "  \u2013  "
                + player(tags, "Black", "BlackElo", t("header.black")) + "    " + tags.getOrDefault("Result", "*"));
        StringBuilder d = new StringBuilder();
        for (String tag : new String[] {"Event", "Site", "Round", "Date", "ECO"}) {
            String v = tags.get(tag);
            if (v != null && !v.isEmpty() && !v.equals("?") && !v.equals("????.??.??")) {
                d.append(d.isEmpty() ? "" : "  ·  ")
                        .append(tag.equals("Round") ? t("header.round", v) : tag.equals("Date") ? v.replace(".??", "") : v);
            }
        }
        if (tree.isChess960()) {
            int number = cz.technecium.openchessdb.db.chess.Chess960.numberOf(tree.root().board());
            d.append(d.isEmpty() ? "" : "  ·  ").append(number < 0 ? t("header.chess960") : t("header.chess960.number", number));
        }
        details.setText(d.isEmpty() ? " " : d.toString());
        notation.showGame(tree, current);
        showPosition();
        updateTitle();
        if (undoButton != null) {
            undoButton.setEnabled(!undone.isEmpty());
            redoButton.setEnabled(!redone.isEmpty());
        }
    }

    private static String player(Map<String, String> tags, String name, String elo, String unknown) {
        String n = tags.getOrDefault(name, "?");
        String e = tags.get(elo);
        return (n.equals("?") ? unknown : n) + (e == null || e.isEmpty() ? "" : " (" + e + ")");
    }

    private void showPosition() {
        board.setPosition(current.board(), current.fromSquare(), current.toSquare());
        board.setMarks(current.marks());
        kibitzers.setPosition(current.board());
        openingTree.setPosition(current.board());
        tablebase.setPosition(current.board());
        offerTablebase(cz.technecium.openchessdb.source.Tablebase.covers(current.board().toFen()));
        followBoard();
    }

    /**
     * Puts the tab of the endgame tablebase among the tabs beside the board, or takes it away: it
     * is there only for positions the tables know. Who was looking at it when it went gets the
     * notation, and the tablebase again as soon as it is back.
     */
    private void offerTablebase(boolean offer) {
        boolean there = gameTabs.indexOfComponent(tablebase) >= 0;
        if (offer == there) {
            return;
        }
        arrangingTabs = true;
        try {
            if (offer) {
                gameTabs.addTab(t("tab.tablebase"), null, tablebase, t("tab.tablebase.tip"));
                if (tablebaseWanted) {
                    gameTabs.setSelectedComponent(tablebase);
                }
                tablebaseWanted = false;
            } else {
                tablebaseWanted = gameTabs.getSelectedComponent() == tablebase;
                if (tablebaseWanted) {
                    gameTabs.setSelectedIndex(0);
                }
                gameTabs.remove(tablebase);
            }
        } finally {
            arrangingTabs = false;
        }
    }

    OpeningTreePanel tablebase() {
        return tablebase;
    }

    /** Whether the tab of the endgame tablebase is offered, and whether it is the one showing. */
    boolean tablebaseOffered() {
        return gameTabs.indexOfComponent(tablebase) >= 0;
    }

    boolean tablebaseShowing() {
        return gameTabs.getSelectedComponent() == tablebase;
    }

    void showTablebase() {
        gameTabs.setSelectedComponent(tablebase);
    }

    // --- the opening tree ---

    OpeningTreePanel openingTree() {
        return openingTree;
    }

    /** Shows the opening tree (true) or the notation in the tabs beside the board. */
    void showOpeningTree(boolean tree) {
        gameTabs.setSelectedComponent(tree ? openingTree : gameTabs.getComponentAt(0));
    }

    /** Plays a move picked in the opening tree, given in English notation, as if it was made on the board. */
    private void playTreeMove(String san) {
        int[] legal = new int[cz.technecium.openchessdb.db.chess.Board.MAX_MOVES];
        int n = current.board().legalMoves(legal);
        int move = cz.technecium.openchessdb.db.chess.San.parse(current.board(), san, legal, n);
        if (move != -1) {
            movePlayed(move);
        }
    }

    /** True while master games picked in the opening tree are being downloaded. */
    boolean fetchingMasterGames() {
        return fetchingMasterGames > 0;
    }

    private int fetchingMasterGames;

    /**
     * Downloads the master games of the given names, one after another as Lichess wants it, and
     * passes them on as one PGN text.
     */
    private void masterGames(List<String> ids, java.util.function.Consumer<String> then) {
        if (fetchingMasterGames > 0) {
            return; // one download at a time
        }
        fetchingMasterGames++;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        status.setText(t("tree.fetching", ids.size()));
        int[] fetched = new int[1];
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                StringBuilder pgn = new StringBuilder();
                for (String id : ids) {
                    if (fetched[0] > 0) {
                        Thread.sleep(300); // not in a burst: the server limits how often it is asked
                    }
                    try {
                        pgn.append(cz.technecium.openchessdb.source.OpeningExplorer.pgn(id, AboutDialog.version()).strip()).append("\n\n");
                    } catch (cz.technecium.openchessdb.source.OpeningExplorer.BusyException e) {
                        if (fetched[0] == 0) {
                            throw e;
                        }
                        break; // what arrived is worth having
                    }
                    fetched[0]++;
                }
                return pgn.toString();
            }

            @Override
            protected void done() {
                fetchingMasterGames--;
                setCursor(null);
                try {
                    then.accept(get());
                    if (fetched[0] < ids.size()) {
                        openingTree.pause();
                        JOptionPane.showMessageDialog(window(), t("tree.partial", fetched[0], ids.size()),
                                t("tab.tree"), JOptionPane.WARNING_MESSAGE);
                    }
                } catch (Exception e) {
                    showStatus();
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (cause instanceof cz.technecium.openchessdb.source.OpeningExplorer.BusyException) {
                        openingTree.pause();
                        JOptionPane.showMessageDialog(window(), t("tree.busy"), t("tab.tree"), JOptionPane.WARNING_MESSAGE);
                    } else {
                        error(t("error.masterGame"), cause);
                    }
                }
            }
        }.execute();
    }

    /** Downloads a master game picked in the opening tree and puts it into the editor, at the position of the tree. */
    private void openMasterGame(String id) {
        if (fetchingMasterGames > 0 || !confirmLeavingGame()) {
            return; // one download at a time
        }
        fetchingMasterGames++;
        String position = current.board().toFen();
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Game, Void>() {
            @Override
            protected Game doInBackground() throws Exception {
                String pgn = cz.technecium.openchessdb.source.OpeningExplorer.pgn(id, AboutDialog.version());
                // the database library turns PGN into a game; a database of a moment does that here
                Path dir = Files.createTempDirectory("openchessdb-game");
                try (ChessDatabase db = ChessDatabase.create(dir.resolve("game." + ChessDatabase.FILE_EXTENSION))) {
                    return db.game(db.addGame(pgn));
                } finally {
                    try (var files = Files.walk(dir)) {
                        for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                            Files.deleteIfExists(p);
                        }
                    }
                }
            }

            @Override
            protected void done() {
                fetchingMasterGames--;
                setCursor(null);
                Game game;
                try {
                    game = get();
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (cause instanceof cz.technecium.openchessdb.source.OpeningExplorer.BusyException) {
                        openingTree.pause();
                    }
                    error(t("error.masterGame"), cause);
                    return;
                }
                if (!confirmLeavingGame()) {
                    return; // the game in the editor was changed while this one was on its way
                }
                loadingGame = true;
                try {
                    setGame(GameTree.of(game), -1, null);
                    MoveNode at = tree.root();
                    for (int ply = game.plyOfPosition(position); ply > 0 && at.next() != null; ply--) {
                        at = at.next();
                    }
                    select(at);
                } finally {
                    loadingGame = false;
                }
                followBoard();
                focusBoard();
            }
        }.execute();
    }

    /** While a game is being loaded the list does not follow the board: only the position it is opened at counts. */
    private boolean loadingGame;

    /** Shows the games with the position on the board in the list of the chosen database, if the user asked for that. */
    private void followBoard() {
        DatabaseTab chosen = active();
        for (DatabaseTab tab : List.copyOf(open)) {
            // a list in a window of its own is to be seen all the time, one in a tab only when chosen
            if ((tab != chosen && !tab.detached) || loadingGame || !tab.games.followsBoard()) {
                continue;
            }
            String fen = current.board().toFen();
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

    SaveState saveState() {
        if (dirty) {
            return gameId < 0 ? SaveState.NEVER_SAVED : SaveState.UNSAVED_CHANGES;
        }
        return gameId < 0 ? SaveState.NEW : SaveState.SAVED;
    }

    private java.awt.Color saveStateColour() {
        return switch (saveState()) {
            case NEVER_SAVED, UNSAVED_CHANGES -> Theme.warning();
            case SAVED -> Theme.accent();
            case NEW -> javax.swing.UIManager.getColor("Label.disabledForeground");
        };
    }

    String saveStateText() {
        return saveState.getText();
    }

    private void updateSaveState() {
        String key = System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+";
        switch (saveState()) {
            case NEW -> {
                saveState.setText(t("state.new"));
                saveState.setToolTipText(null);
            }
            case NEVER_SAVED -> {
                saveState.setText(t("state.neverSaved"));
                saveState.setToolTipText(t("state.unsaved.tip", key));
            }
            case UNSAVED_CHANGES -> {
                saveState.setText(t("state.unsaved"));
                saveState.setToolTipText(t("state.unsaved.tip", key));
            }
            case SAVED -> {
                saveState.setText(t("state.saved", gameTab == null ? "" : gameTab.name(), gameId + 1));
                saveState.setToolTipText(gameTab == null ? null : gameTab.path().toAbsolutePath().toString());
            }
        }
        saveState.repaint();
    }

    private void updateTitle() {
        updateSaveState();
        String game = gameId < 0 ? t("title.newGame") : t("title.game", gameId + 1);
        DatabaseTab of = gameTab != null ? gameTab : active(); // a saved game names its own database
        titleListener.accept("OpenChessDB \u2013 " + (of == null ? t("title.noDatabase") : of.name()) + " \u2013 " + game
                + (dirty ? " *" : ""));
    }

    void select(MoveNode node) {
        current = node;
        notation.setCurrent(node);
        showPosition();
    }

    private void changed() {
        undone.push(last);
        if (undone.size() > 200) {
            undone.removeLast();
        }
        redone.clear();
        last = new Step(tree.copy(), ++steps);
        dirty = true;
        showGame();
    }

    /** Takes back the last change to the game: a move entered, a comment, a variation promoted or deleted, the game data. */
    void undo() {
        if (!undone.isEmpty()) {
            redone.push(last);
            last = undone.pop();
            restore();
        }
    }

    /** Makes the change again that was taken back last. */
    void redo() {
        if (!redone.isEmpty()) {
            undone.push(last);
            last = redone.pop();
            restore();
        }
    }

    /** Shows the game of the step that is the last now, at the move the game was at - as far as that move is in it. */
    private void restore() {
        List<Integer> path = new ArrayList<>();
        for (MoveNode node = current; !node.isRoot(); node = node.parent()) {
            path.add(0, node.move());
        }
        tree = last.game().copy(); // the step stays as it is, whatever is done to the game next
        current = tree.root();
        for (int move : path) {
            MoveNode next = tree.childPlaying(current, move);
            if (next == null) {
                break;
            }
            current = next;
        }
        dirty = last.number() != savedStep;
        showGame();
    }

    /** A move entered on the board: follow it if it is already in the game, otherwise add it. */
    private void movePlayed(int move) {
        boolean existed = tree.childPlaying(current, move) != null;
        current = tree.play(current, move);
        if (existed) {
            select(current);
        } else {
            changed();
        }
    }

    /**
     * A line of a kibitzer that was clicked: its moves go into the game from the move on the board,
     * as moves entered there would - on at the end of a line, as a variation elsewhere. The board
     * stays where it is, so the kibitzer goes on with the same position.
     */
    private void addEngineLine(cz.technecium.openchessdb.db.chess.Board from, List<Integer> moves) {
        if (!from.toFen().equals(current.board().toFen())) {
            return; // a line of a position that was left meanwhile
        }
        boolean added = false;
        MoveNode at = current;
        for (int move : moves) {
            added |= tree.childPlaying(at, move) == null;
            at = tree.play(at, move);
        }
        if (added) {
            changed();
        }
    }

    // --- for tests in this package ---

    BoardPanel board() {
        return board;
    }

    GameTree tree() {
        return tree;
    }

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
        }
    };
    private Window listenedTo;

    NotationPane notation() {
        return notation;
    }

    KibitzerArea kibitzers() {
        return kibitzers;
    }

    // --- kibitzers ---

    /** Opens one more kibitzer and starts it; asks which engine if several are set up, and for one if none is. */
    private void addKibitzer() {
        List<EngineConfig> engines = EngineList.load();
        if (engines.isEmpty()) {
            JOptionPane.showMessageDialog(window(), t("engines.none"), t("action.kibitzer"), JOptionPane.INFORMATION_MESSAGE);
            EngineDialog.show(window());
            engines = EngineList.load();
            if (engines.isEmpty()) {
                return;
            }
        }
        EngineConfig engine = engines.get(0);
        if (engines.size() > 1) {
            // offer first an engine that is not running yet
            List<String> open = kibitzers.kibitzers().stream().map(k -> k.config().name()).toList();
            EngineConfig suggested = engines.stream().filter(e -> !open.contains(e.name())).findFirst().orElse(engine);
            engine = (EngineConfig) JOptionPane.showInputDialog(window(), t("engines.choose"), t("action.kibitzer"),
                    JOptionPane.PLAIN_MESSAGE, null, engines.toArray(), suggested);
            if (engine == null) {
                return;
            }
        }
        kibitzers.add(engine).setRunning(true);
    }

    /** Starts all kibitzers, or stops them if any is running; without a kibitzer, opens one. */
    private void toggleKibitzers() {
        if (kibitzers.kibitzers().isEmpty()) {
            addKibitzer();
        } else {
            kibitzers.setAllRunning(!kibitzers.anyRunning());
        }
    }

    private void manageEngines() {
        EngineDialog.show(window());
    }

    /** Gives the kibitzers the room they want, up to half of the height they share with the notation. */
    private void fitKibitzers() {
        int height = analysis.getHeight();
        if (height > 0) {
            int wanted = Math.min(kibitzers.wantedHeight(), height / 2);
            analysis.setDividerLocation(height - wanted - analysis.getDividerSize());
        }
        kibitzers.setPreferredSize(new Dimension(560, kibitzers.wantedHeight()));
    }

    /** The line under the players: event, site, round, date, opening, variant; for tests. */
    String detailsText() {
        return details.getText();
    }

    MoveNode current() {
        return current;
    }

    boolean isDirty() {
        return dirty;
    }

    int gameId() {
        return gameId;
    }

    /** Turns the board around: Black's side at the bottom, or White's again. */
    void flipBoard() {
        board.setFlipped(!board.isFlipped());
    }

    void goToStart() {
        select(tree.root());
    }

    void goBack() {
        if (!current.isRoot()) {
            select(current.parent());
        }
    }

    void goForward() {
        if (current.next() != null) {
            select(current.next());
        }
    }

    void goToEnd() {
        MoveNode n = current;
        while (n.next() != null) {
            n = n.next();
        }
        select(n);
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
        int id = tab.games.neighbour(gameTab == tab ? gameId : -1, step);
        if (id < 0) {
            return;
        }
        openGame(id);
        if (gameTab == tab && gameId == id) { // not if the user chose to stay with an unsaved game
            tab.games.select(id);
        }
    }

    private void openSelectedGame() {
        DatabaseTab tab = active();
        int id = tab == null ? -1 : tab.games.selectedGame();
        if (id >= 0) {
            openGame(id);
        }
    }

    /** Switches to the alternative listed before the current move (towards the main move). */
    void previousVariation() {
        switchVariation(-1);
    }

    /** Switches to the next alternative to the current move, i.e. into the next variation. */
    void nextVariation() {
        switchVariation(1);
    }

    private void switchVariation(int step) {
        if (current.isRoot()) {
            return;
        }
        List<MoveNode> alternatives = current.parent().children();
        int i = alternatives.indexOf(current) + step;
        if (i >= 0 && i < alternatives.size()) {
            select(alternatives.get(i));
        }
    }

    /** Asks, and then takes all comments and symbols out of the game - and the variations, if the user says so. */
    private void removeComments() {
        javax.swing.JCheckBox variations = new javax.swing.JCheckBox(t("uncomment.variations"));
        if (JOptionPane.showConfirmDialog(window(), new Object[] {t("uncomment.ask"), variations}, t("action.uncomment"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION) {
            removeComments(variations.isSelected());
        }
    }

    void removeComments(boolean variations) {
        if (variations) {
            while (!tree.isMainLine(current)) {
                current = current.parent();
            }
            tree.strip();
        } else {
            tree.clearComments();
        }
        changed();
    }

    // --- comments by an engine ---

    /** Asks which engine is to comment the game and how, has it look at every move, and writes its notes into the game. */
    private void annotateGame() {
        if (tree.root().next() == null) {
            JOptionPane.showMessageDialog(window(), t("annotate.noMoves"), t("action.annotate"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<EngineConfig> engines = EngineList.load();
        if (engines.isEmpty()) {
            JOptionPane.showMessageDialog(window(), t("engines.none"), t("action.annotate"), JOptionPane.INFORMATION_MESSAGE);
            EngineDialog.show(window());
            engines = EngineList.load();
            if (engines.isEmpty()) {
                return;
            }
        }
        JComboBox<EngineConfig> engine = new JComboBox<>(engines.toArray(EngineConfig[]::new));
        javax.swing.JSpinner seconds = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(annotationSeconds(), 0.1, 120.0, 0.5));
        javax.swing.JCheckBox white = new javax.swing.JCheckBox(t("annotate.white"), true);
        javax.swing.JCheckBox black = new javax.swing.JCheckBox(t("annotate.black"), true);
        javax.swing.JCheckBox clear = new javax.swing.JCheckBox(t("annotate.clear"));
        // what of the engine's findings goes into the game; remembered from the last time
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/technecium/openchessdb");
        Annotator.Show usual = Annotator.Show.USUAL, last = usual;
        try {
            int lines = prefs.getInt("annotate.lines", usual.lines().ordinal());
            last = new Annotator.Show(prefs.getBoolean("annotate.symbols", usual.symbols()), prefs.getBoolean("annotate.words", usual.words()),
                    prefs.getBoolean("annotate.scores", usual.scores()),
                    Annotator.Lines.values()[lines >= 0 && lines < Annotator.Lines.values().length ? lines : usual.lines().ordinal()]);
        } catch (RuntimeException e) {
            // as usual then
        }
        javax.swing.JCheckBox symbols = new javax.swing.JCheckBox(t("annotate.symbols"), last.symbols());
        javax.swing.JCheckBox words = new javax.swing.JCheckBox(t("annotate.words"), last.words());
        javax.swing.JCheckBox scores = new javax.swing.JCheckBox(t("annotate.scores"), last.scores());
        JComboBox<String> lines = new JComboBox<>(new String[] {t("annotate.lines.none"), t("annotate.lines.mistakes"), t("annotate.lines.every")});
        lines.setSelectedIndex(last.lines().ordinal());
        JPanel variations = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        variations.add(new JLabel(t("annotate.lines")));
        variations.add(lines);
        JLabel write = new JLabel(t("annotate.show"));
        int positions = Annotator.mainLine(tree).boards().size();
        JLabel takes = new JLabel(" ");
        Runnable estimate = () -> takes.setText(t("annotate.takes", Math.max(1, Math.round(positions * (Double) seconds.getValue() / 60))));
        seconds.addChangeListener(e -> estimate.run());
        estimate.run();
        JPanel time = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        time.add(new JLabel(t("annotate.seconds")));
        time.add(seconds);
        JPanel which = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        which.add(new JLabel(t("annotate.engine")));
        which.add(engine);
        JPanel p = new JPanel();
        p.setLayout(new javax.swing.BoxLayout(p, javax.swing.BoxLayout.Y_AXIS));
        for (javax.swing.JComponent c : new javax.swing.JComponent[] {which, time, takes, white, black, write, symbols, words, scores,
                variations, clear}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
            p.add(javax.swing.Box.createVerticalStrut(6));
        }
        if (JOptionPane.showConfirmDialog(window(), p, t("action.annotate"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION || !(white.isSelected() || black.isSelected())) {
            return;
        }
        EngineConfig config = (EngineConfig) engine.getSelectedItem();
        double perMove = (Double) seconds.getValue();
        Annotator.Show show = new Annotator.Show(symbols.isSelected(), words.isSelected(), scores.isSelected(),
                Annotator.Lines.values()[lines.getSelectedIndex()]);
        try {
            prefs.putDouble("annotate.seconds", perMove);
            prefs.putBoolean("annotate.symbols", show.symbols());
            prefs.putBoolean("annotate.words", show.words());
            prefs.putBoolean("annotate.scores", show.scores());
            prefs.putInt("annotate.lines", show.lines().ordinal());
        } catch (RuntimeException e) {
            // asked again next time
        }
        Annotator.Line line = Annotator.mainLine(tree);

        JDialog dialog = new JDialog(window(), t("action.annotate"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JProgressBar bar = new JProgressBar(0, line.boards().size());
        JLabel state = new JLabel(t("annotate.starting", config.name()));
        JButton cancel = new JButton(t("annotate.cancel"));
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

        Object[] outcome = new Object[1]; // the notes, or what went wrong; null if the user gave up
        boolean[] cancelled = {false};
        Thread worker = new Thread(() -> {
            Object result;
            try {
                result = annotations(line, List.of(config.path()), config.threads(), config.hashMb(), Math.round(perMove * 1000),
                        white.isSelected(), black.isSelected(), show, (done, of) -> SwingUtilities.invokeLater(() -> {
                            bar.setValue(done);
                            state.setText(t("annotate.progress", done, of));
                        }));
            } catch (InterruptedException e) {
                result = null;
            } catch (Throwable e) { // whatever it is, the dialog has to close
                result = cancelled[0] ? null : e; // an engine stopped while starting says so with an error
            }
            Object found = result;
            SwingUtilities.invokeLater(() -> {
                outcome[0] = found;
                dialog.dispose();
            });
        }, "annotator");
        worker.setDaemon(true);
        cancel.addActionListener(e -> {
            cancelled[0] = true;
            worker.interrupt();
        });
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                cancelled[0] = true;
                worker.interrupt();
            }
        });
        worker.start();
        dialog.setVisible(true); // until the worker is done

        if (outcome[0] instanceof Annotator.Result result) {
            annotated(result, clear.isSelected());
        } else if (outcome[0] instanceof Throwable e) {
            error(t("annotate.failed"), e);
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
        cz.technecium.openchessdb.db.GameInfo info = tab.db.info(selected[0]);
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
    private void showGames(DatabaseTab tab, cz.technecium.openchessdb.db.GameList games, String said) {
        {
            // the list shows these games now, not what was searched for: a position searched before is not jumped to,
            // and the mark of a filter offers the way back to all games
            tab.searchedPosition = null;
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
        if (tab == gameTab && !confirmLeavingGame()) {
            return;
        }
        int editorsGame = tab == gameTab ? gameId : -1;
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
                    compacted(path, compacted, editorsGame);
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
        openDatabase(path);
        DatabaseTab tab = active();
        if (tab == null || !tab.isAt(path)) {
            return; // it did not open: that was said already
        }
        int id = editorsGame < 0 || compacted != null && editorsGame >= compacted.newIds().length ? -1
                : compacted == null ? editorsGame : compacted.newIds()[editorsGame];
        if (id >= 0) {
            openGame(id);
        }
        if (compacted != null) {
            LOG.info("Compacted {}: {} deleted games removed, {} -> {} bytes", path, compacted.removed(), compacted.bytesBefore(), compacted.bytesAfter());
            status.setText(t("compact.done", compacted.removed(), compacted.bytesBefore() / 1048576.0, compacted.bytesAfter() / 1048576.0));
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
            cz.technecium.openchessdb.db.GameList deleted = tab.db.deletedGames();
            if (deleted.isEmpty()) {
                JOptionPane.showMessageDialog(window(), t("deleted.none"), t("action.deleted"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            showGames(tab, deleted, "deleted.shown");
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
                if (tab == gameTab && java.util.Arrays.stream(copies).anyMatch(id -> id == gameId) && !confirmLeavingGame()) {
                    return;
                }
                deleteGames(tab, copies);
            }
        } catch (IOException | RuntimeException e) {
            error(t("error.gameDelete"), e);
            reloadList(tab);
        }
    }

    private static double annotationSeconds() {
        try {
            double seconds = java.util.prefs.Preferences.userRoot().node("cz/technecium/openchessdb").getDouble("annotate.seconds", 1.0);
            return seconds >= 0.1 && seconds <= 120 ? seconds : 1.0;
        } catch (RuntimeException e) {
            return 1.0;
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
        try (cz.technecium.openchessdb.analysis.EngineEvaluator evaluator =
                cz.technecium.openchessdb.analysis.EngineEvaluator.start(command, threads, hashMb, millis)) {
            return Annotator.comment(line, Annotator.evaluate(line, evaluator, progress),
                    new Annotator.Options(white, black, evaluator.name(), millis / 1000.0, show));
        }
    }

    /** Writes an engine's notes into the game in the editor. */
    void annotated(Annotator.Result result, boolean clear) {
        while (!tree.isMainLine(current)) {
            current = current.parent(); // the variations may go, and the notes are about the main line
        }
        if (clear) {
            tree.strip();
        }
        Annotator.apply(tree, result);
        changed();
        status.setText(t("annotate.done", result.notes().size()));
    }

    private void editComment(MoveNode node) {
        JTextArea after = new JTextArea(node.commentText() == null ? "" : node.commentText(), 6, 44);
        JTextArea before = new JTextArea(node.commentBefore() == null ? "" : node.commentBefore(), 3, 44);
        for (JTextArea a : new JTextArea[] {after, before}) {
            a.setLineWrap(true);
            a.setWrapStyleWord(true);
        }
        JPanel p = new JPanel(new BorderLayout(0, 6));
        String heading = node.isRoot() ? t("comment.afterStart")
                : t("comment.after", node.moveNumber() + (node.white() ? ". " : "... ") + Texts.sanInLetters(node.san()));
        JPanel top = new JPanel(new BorderLayout(0, 3));
        top.add(new JLabel(heading), BorderLayout.NORTH);
        top.add(new JScrollPane(after), BorderLayout.CENTER);
        p.add(top, BorderLayout.CENTER);
        if (!node.isRoot()) {
            JPanel bottom = new JPanel(new BorderLayout(0, 3));
            bottom.add(new JLabel(t("comment.before")), BorderLayout.NORTH);
            bottom.add(new JScrollPane(before), BorderLayout.CENTER);
            p.add(bottom, BorderLayout.SOUTH);
        }
        if (JOptionPane.showConfirmDialog(window(), p, t("comment.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                == JOptionPane.OK_OPTION) {
            tree.setComments(node, node.isRoot() ? null : before.getText(), after.getText());
            changed();
        }
    }

    /** The symbols for a position that are on offer: equal, unclear, and an advantage of each side in three sizes. */
    private static final int[] EVALUATIONS = {10, 13, 14, 15, 16, 17, 18, 19};

    /** The symbols for the position after the move, as items of a menu; the last takes the symbol away. */
    private List<JMenuItem> evaluationItems(MoveNode node) {
        List<JMenuItem> items = new ArrayList<>();
        for (int nag : EVALUATIONS) {
            String meaning = switch (nag) {
                case 10 -> t("evaluation.equal");
                case 13 -> t("evaluation.unclear");
                case 14 -> t("evaluation.whiteSlightly");
                case 15 -> t("evaluation.blackSlightly");
                case 16 -> t("evaluation.whiteBetter");
                case 17 -> t("evaluation.blackBetter");
                case 18 -> t("evaluation.whiteWinning");
                default -> t("evaluation.blackWinning");
            };
            items.add(item(NotationPane.evaluation(nag) + "  " + meaning, () -> setEvaluation(node, nag)));
        }
        items.add(item(t("symbol.menuNone"), () -> setEvaluation(node, 0)));
        return items;
    }

    /** Sets the symbol for the position after the move, as "±"; 0 takes it away. */
    void setEvaluation(MoveNode node, int nag) {
        if (!node.isRoot()) {
            tree.setEvaluation(node, nag);
            changed();
        }
    }

    void setSymbol(MoveNode node, int nag) {
        if (!node.isRoot()) {
            tree.setSymbol(node, nag);
            changed();
        }
    }

    /** Asks for a diagram after the move when the game is printed, or - if one is asked for already - takes it back. */
    void toggleDiagram(MoveNode node) {
        tree.setDiagram(node, !node.diagram());
        changed();
    }

    void promote(MoveNode node) {
        if (!tree.isMainLine(node)) {
            tree.promote(node);
            changed();
        }
    }

    void deleteMove(MoveNode node) {
        if (node.isRoot()) {
            return;
        }
        // stay where we are unless the current move is among the deleted ones
        boolean currentDeleted = false;
        for (MoveNode n = current; n != null; n = n.parent()) {
            currentDeleted |= n == node;
        }
        MoveNode before = tree.delete(node);
        if (currentDeleted) {
            current = before;
        }
        changed();
    }

    private void editGameData() {
        if (GameDataDialog.edit(window(), tree.tags())) {
            changed();
        }
    }

    private void newGame() {
        startGame(GameTree.newGame());
    }

    /** Puts a new game into the editor, after asking about unsaved changes of the one that is there. */
    void startGame(GameTree game) {
        if (confirmLeavingGame()) {
            setGame(game, -1, null);
        }
    }

    /** What the New game button offers: a standard game, a Chess960 game or a game from any position. */
    private JPopupMenu newGameMenu() {
        JPopupMenu menu = new JPopupMenu();
        menu.add(item(t("menu.newGame.standard"), this::newGame));
        menu.add(item(t("menu.newGame.chess960"), () -> {
            Integer number = Chess960Dialog.ask(window());
            if (number != null) {
                startGame(GameTree.newGame(cz.technecium.openchessdb.db.chess.Chess960.start(number), true));
            }
        }));
        menu.add(item(t("menu.newGame.position"), () -> {
            String fen = PositionSearchDialog.ask(window(), current.board(), t("newGame.start"), t("newGame.position.title"));
            if (fen != null) {
                startGame(GameTree.newGame(cz.technecium.openchessdb.db.chess.Board.fromFen(fen), false));
            }
        }));
        return menu;
    }

    private void setGame(GameTree newTree, int id, DatabaseTab from) {
        tablebaseWanted = false; // that was about the game that is left
        gameTab = from;
        tree = newTree;
        current = tree.root();
        gameId = id;
        dirty = false;
        undone.clear();
        redone.clear();
        last = new Step(tree.copy(), ++steps);
        savedStep = last.number();
        showGame();
    }

    /** Loads a game of the database whose tab is chosen into the editor (after asking about unsaved changes). */
    public void openGame(int id) {
        DatabaseTab tab = active();
        if (tab == null || !confirmLeavingGame()) {
            return;
        }
        try {
            Game game = tab.db.game(id);
            loadingGame = true;
            try {
                setGame(GameTree.of(game), id, tab);
                if (tab.searchedPosition != null) {
                    // opened from a position search: go straight to that position
                    MoveNode at = tree.root();
                    for (int ply = game.plyOfPosition(tab.searchedPosition); ply > 0 && at.next() != null; ply--) {
                        at = at.next();
                    }
                    select(at);
                }
            } finally {
                loadingGame = false;
            }
            followBoard();
            focusBoard();
        } catch (IOException | RuntimeException e) {
            error(t("error.gameOpen"), e);
        }
    }

    /**
     * Saves the game: back into the database it comes from, or - a game that was never saved - into
     * the database whose tab is chosen. Returns false if it was not saved.
     */
    boolean saveGame() {
        DatabaseTab target = gameId >= 0 ? gameTab : active();
        if (target == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("save.title"), JOptionPane.INFORMATION_MESSAGE);
            return false;
        }
        try {
            String pgn = tree.toPgn();
            // a deleted game opened from a list of the deleted stays deleted: what is saved is a game of its own
            gameId = gameId < 0 || target.db.isDeleted(gameId) ? target.db.addGame(pgn) : target.db.replaceGame(gameId, pgn);
            gameTab = target;
            dirty = false;
            savedStep = last.number();
            reloadList(target);
            updateTitle();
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
        int[] selected = tab == null ? new int[0] : tab.games.selectedGames();
        DatabaseTab from = selected.length > 0 ? tab : gameTab;
        int[] ids = selected.length > 0 ? selected : gameId >= 0 ? new int[] {gameId} : new int[0];
        if (from == null || ids.length == 0) {
            JOptionPane.showMessageDialog(window(), t("delete.nothing"), t("delete.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String question = ids.length == 1 ? t("delete.confirm", ids[0] + 1) : t("delete.confirmMany", ids.length);
        if (JOptionPane.showConfirmDialog(window(), question, t("delete.title"),
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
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
        boolean editorsGame = false;
        for (int id : ids) {
            editorsGame |= from == gameTab && id == gameId;
        }
        from.db.deleteGames(ids);
        LOG.info("Deleted {} games from {}", ids.length, from.path());
        if (editorsGame) {
            setGame(GameTree.newGame(), -1, null);
        }
        reloadList(from);
        status.setText(t("delete.done", ids.length));
    }

    /** Asks what to do with unsaved changes; false means "stay here". */
    public boolean confirmLeavingGame() {
        if (!dirty) {
            return true;
        }
        int answer = JOptionPane.showConfirmDialog(window(), t("unsaved"), "OpenChessDB",
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            return saveGame();
        }
        return answer == JOptionPane.NO_OPTION;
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
        for (GameSource s : cz.technecium.openchessdb.source.SourceUpdates.due(atStart)) {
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
                        cz.technecium.openchessdb.source.SourceUpdates.downloaded(source);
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
            cz.technecium.openchessdb.source.SourceUpdates.forget(source);
            SourceList.delete(source);
            LOG.info("Deleted the downloaded games of {}", source);
            return true;
        } catch (IOException | RuntimeException e) {
            error(t("error.sourceDelete"), e);
            return false;
        }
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

    private void useDatabase(ChessDatabase opened) {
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
            reloadList(tab);
        });
        tab.games.onOpen(this::openGame);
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
        tab.games.onPrint(() -> print(true));
        tab.games.onProfile(this::playerProfile);
        tab.games.onDelete(this::deleteGame);
        tab.games.onRestore(this::restoreGames, id -> {
            try {
                return tab.db.isDeleted(id);
            } catch (IOException | RuntimeException e) {
                return false;
            }
        });
        open.add(tab);
        LOG.info("Opened database {} with {} games", tab.path(), tab.db.gameCount());
        databases.addTab(tab.name(), null, tab.games, tab.path().toAbsolutePath().toString());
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
    public Path gameDatabasePath() {
        return gameTab == null ? null : gameTab.path();
    }

    void closeActiveDatabase() {
        DatabaseTab tab = active();
        if (tab != null) {
            closeDatabase(tab);
        }
    }

    /** Closes one database on the user's request: asks first if the game in the editor would go with it. */
    private void closeDatabase(DatabaseTab tab) {
        if (tab == gameTab && !confirmLeavingGame()) {
            return;
        }
        close(tab);
    }

    private void close(DatabaseTab tab) {
        int index = open.indexOf(tab);
        if (index < 0) {
            return;
        }
        if (tab == gameTab) {
            setGame(GameTree.newGame(), -1, null); // its game cannot be saved back any more
        }
        open.remove(index);
        Running running = downloads.remove(tab.db); // at once: the database is no longer one to download into
        if (running != null) {
            running.download().cancel(); // it finds the database closed and ends
        }
        LOG.info("Closing database {}", tab.path());
        if (tab.detached) {
            leaveWindow(tab);
        } else {
            databases.remove(tab.games);
        }
        try {
            tab.db.close();
        } catch (IOException | RuntimeException e) {
            error(t("error.dbClose"), e);
        }
        showListArea();
        activeChanged();
    }

    /** Stops what runs in the background (the engine); call when the application ends. */
    public void shutdown() {
        kibitzers.shutdown();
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

    /** The id of the game in the editor, or -1 if it is not in the database. */
    public int openGameId() {
        return gameId;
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
        try {
            java.awt.Desktop.getDesktop().browse(java.net.URI.create(address));
        } catch (Exception | Error e) {
            LOG.info("Could not open {}: {}", address, e.toString());
            javax.swing.JTextField field = new javax.swing.JTextField(address);
            field.setEditable(false);
            JOptionPane.showMessageDialog(window(), new Object[] {t("update.page"), field}, t("action.update"),
                    JOptionPane.INFORMATION_MESSAGE);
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
        SwingUtilities.updateComponentTreeUI(openingTree.gameMenu());
        if (gameTabs.getSelectedComponent() != openingTree) {
            SwingUtilities.updateComponentTreeUI(openingTree); // the tab that is not showing
        }
        notation.themeChanged();
        notation.showGame(tree, current);
        repaint();
    }

    /** Figurines in place of the letters of the pieces, or back: in the notation, the opening tree, the kibitzers' lines and on paper. */
    void toggleFigurines() {
        Texts.saveFigurines(!Texts.figurines());
        notation.showGame(tree, current);
        kibitzers.rewrite();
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

    static String nameOf(cz.technecium.openchessdb.FontSize size) {
        return switch (size) {
            case SMALL -> t("font.small");
            case NORMAL -> t("font.normal");
            case LARGE -> t("font.large");
            case LARGER -> t("font.larger");
            case LARGEST -> t("font.largest");
        };
    }

    private void chooseFontSize() {
        cz.technecium.openchessdb.FontSize[] sizes = cz.technecium.openchessdb.FontSize.values();
        String[] names = java.util.Arrays.stream(sizes).map(MainView::nameOf).toArray(String[]::new);
        Object chosen = JOptionPane.showInputDialog(window(), t("font.choose"), t("action.font"),
                JOptionPane.PLAIN_MESSAGE, null, names, nameOf(cz.technecium.openchessdb.FontSize.current()));
        if (chosen == null) {
            return;
        }
        cz.technecium.openchessdb.FontSize picked = sizes[java.util.Arrays.asList(names).indexOf(chosen)];
        // Existing components keep the fonts and sizes they worked out, so the window is rebuilt - and the game reloaded.
        if (picked != cz.technecium.openchessdb.FontSize.current() && confirmLeavingGame()) {
            cz.technecium.openchessdb.FontSize.save(picked);
            cz.technecium.openchessdb.FontSize.apply(picked);
            Theme.apply(Theme.current());
            languageListener.run();
        }
    }

    /** Asks for a position (starting from the one on the main board) and lists the games that reach it. */
    private void searchPosition() {
        if (active() == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("search.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        String fen = PositionSearchDialog.ask(window(), current.board());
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
        GameSearch search = GameSearchDialog.ask(window(), tab.search.withPosition(tab.searchedPosition), current.board());
        if (search != null) {
            searchGames(search);
        }
    }

    /** Restricts the game list of the chosen database to the games meeting the conditions, position included. */
    void searchGames(GameSearch search) {
        DatabaseTab tab = active();
        if (tab != null) {
            tab.search = search.withPosition(null);
            if (!samePosition(search.position(), tab.searchedPosition)) {
                tab.games.setFollowsBoard(false); // the user chose another position, or none
            }
            tab.searchedPosition = search.position();
            reloadList(tab);
        }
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
        tab.games.setPositionSearchActive(tab.searchedPosition != null);
        tab.games.setFilterActive(tab.search.hasConditions());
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
        DatabaseTab tab = active();
        int selected = tab == null ? 0 : tab.games.selectedGames().length;
        JMenuItem listed = item(t("menu.copySelected", selected), this::copyGames);
        listed.setEnabled(selected > 0);
        menu.add(listed);
        return menu;
    }

    /** Puts the game on the board on the clipboard as PGN, with all that was done to it since it was saved. */
    void copyBoardGame() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(tree.toPgn()), null);
            status.setText(t("copy.done.game"));
        } catch (RuntimeException e) {
            error(t("error.copy"), e);
        }
    }

    private void copyGames() {
        DatabaseTab tab = active();
        int count = tab == null ? 0 : tab.games.selectedGames().length;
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
        int[] ids = from.games.selectedGames();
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
        int[] ids = tab == null ? new int[0] : tab.games.selectedGames();
        if (ids.length == 0) {
            return tree.toPgn();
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
        boolean selection = tab != null && tab.games.selectedGames().length > 0;
        PrintDialog.show(window(), tree, tab == null ? null : tab.db, ids, selection, fromList && ids.length > 0);
    }

    /** The games an export takes: those selected in the tab's list, or - without a selection - all that are listed. */
    int[] gamesToExport(DatabaseTab tab) {
        int[] selected = tab.games.selectedGames();
        return selected.length > 0 ? selected : tab.games.listedGames();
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
            return f.isDirectory() || name.endsWith(".pgn") || name.endsWith(".cbh") || name.endsWith(".cbv");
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
                ? cz.technecium.openchessdb.db.cbh.CbhDatabase.WESTERN : charset;
        if (cz.technecium.openchessdb.db.cbh.CbhDatabase.isCbh(file)) {
            return db.importCbh(file, codePage, listener);
        }
        if (cz.technecium.openchessdb.db.cbh.CbvArchive.isCbv(file)) {
            return db.importCbv(file, codePage, listener);
        }
        return db.importPgn(file, charset, listener);
    }

    private void importPgn() {
        DatabaseTab target = active();
        if (target == null) {
            JOptionPane.showMessageDialog(window(), t("needDatabase"),
                    t("import.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser(startDirectory());
        chooser.setDialogTitle(t("import.title"));
        chooser.setFileFilter(IMPORT_FILES); // "All files" stays on offer for PGN under another name
        JComboBox<String> encoding = new JComboBox<>(new String[] {"UTF-8", "windows-1250", "ISO-8859-1"});
        JPanel accessory = new JPanel(new FlowLayout(FlowLayout.LEFT));
        accessory.add(new JLabel(t("import.encoding")));
        accessory.add(encoding);
        chooser.setAccessory(accessory);
        if (chooser.showOpenDialog(window()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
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
                    LOG.info("Imported {} into {}: {} games, {} rejected, {} deleted and {} texts left out; {}", file, target.path(),
                            result.imported(), result.rejected(), result.deleted(), result.texts(), result.reasons());
                    showImportResult(file.getFileName().toString(), t("import.title"), result);
                } catch (Exception e) {
                    error(t("error.import"), e.getCause() != null ? e.getCause() : e);
                }
                reloadList(target);
            }
        };
        worker.execute();
        progress.setVisible(true);
    }

    private void showImportResult(String source, String title, ImportResult r) {
        StringBuilder sb = new StringBuilder(source + "\n\n" + t("import.result.imported", r.imported()) + "\n");
        if (r.gamesWithTruncatedVariations() > 0) {
            sb.append(t("import.result.truncated", r.gamesWithTruncatedVariations())).append('\n');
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
            for (String e : r.errors()) {
                sb.append("  ").append(e).append('\n');
            }
            if (r.rejected() > r.errors().size()) {
                sb.append("  …\n");
            }
        }
        JTextArea text = new JTextArea(sb.toString(), Math.min(18, 8 + r.errors().size() + r.reasons().size()), 60);
        text.setEditable(false);
        JOptionPane.showMessageDialog(window(), new JScrollPane(text), title,
                r.rejected() > 0 ? JOptionPane.WARNING_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }

    private Window window() {
        // a question asked from a game list in a window of its own belongs to that window
        return front != null && front.window != null && front.window.isActive() ? front.window : SwingUtilities.getWindowAncestor(this);
    }

    private void error(String what, Throwable e) {
        LOG.error("{}", what, e); // the user sees only the message; the log keeps where it came from
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        JOptionPane.showMessageDialog(window(), what + ":\n" + message, "OpenChessDB", JOptionPane.ERROR_MESSAGE);
    }
}

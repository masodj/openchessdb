package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import cz.openchessdb.Theme;
import cz.openchessdb.analysis.Annotator;
import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.Game;
import cz.openchessdb.engine.EngineConfig;
import cz.openchessdb.engine.EngineList;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import cz.openchessdb.ui.MainView.SaveState;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * One game being edited and all that shows it: the board, the notation with the opening tree and
 * the tablebase beside it, and the kibitzers. The databases are not its business: what it needs
 * of them, and of the window it is in, it asks of its {@link Host}.
 */
final class GamePane extends JPanel {
    /** What a game needs of the window around it and of the databases open there. */
    interface Host {
        /** The user moved the divider between the board and the notation of the game: the other games take it over. */
        default void boardSplitMoved(GamePane game) {
        }

        /** The user took a tab out into a pane of its own, put one back or moved one among the tabs: the other games that show follow now. */
        default void panesChanged(GamePane game) {
        }

        /** The window that dialogs about the game belong to. */
        Window windowOf(GamePane game);

        /** Tells the user of something that went wrong with the game. */
        void error(GamePane game, String what, Throwable e);

        /** Until when the server of the opening tree, or of the tablebase, is left alone: one holder for all games. */
        long[] serverPause(boolean tablebase);

        /** Shows a message in the status line; null puts back what the line says of the database. */
        void status(String message);

        /** Saves the game into its database, or one that was never saved into the database in front; false if it was not saved. */
        boolean save(GamePane game);

        /** Another position is on the board of the game. */
        void positionShown(GamePane game);

        /** The game, its data or its state of being saved changed: titles are to say so. */
        void gameChanged(GamePane game);

        /** The database kept for comparing, whose moves for the position a tab beside the opening tree shows; null if there is none. */
        cz.openchessdb.db.ChessDatabase referenceDatabase();

        /** What that database is called. */
        String referenceName();

        /** Lets the user pick the database for comparing, in a menu shown below the given component. */
        void chooseReference(java.awt.Component below);

        /** Opens in the place of the game the one listed below it, for a game that plays by itself; false if there is none or the user stays. */
        boolean nextGame(GamePane game);

        /** Begins a new game beside the one that asks for it: a game that is open is never given up for a new one. */
        void newGame(GamePane from, GameTree game);

        /** Where master games picked in the opening tree can be copied to: what to call each place, and how to copy there. */
        Map<String, java.util.function.Consumer<List<String>>> masterGameTargets(GamePane game);
    }

    /** The move symbols by NAG number; index 0 stands for "no symbol". */
    static final String[] GLYPHS = {"", "!", "?", "!!", "??", "!?", "?!"};

    private final Host host;
    final BoardPanel board = new BoardPanel();
    final NotationPane notation = new NotationPane();
    /** The notation and, on a second tab, the opening tree of the position on the board. */
    final JTabbedPane gameTabs = new JTabbedPane() {
        private static final long serialVersionUID = 1L;

        @Override
        public void paint(java.awt.Graphics g) {
            super.paint(g);
            java.awt.Rectangle marker = tabMarker;
            if (marker != null) {
                // where the tab that is dragged would go
                java.awt.Color accent = javax.swing.UIManager.getColor("TabbedPane.underlineColor");
                g.setColor(accent == null ? new java.awt.Color(0x2675BF) : accent);
                g.fillRect(marker.x, marker.y, marker.width, marker.height);
            }
        }
    };
    /** The line at the place a tab that is being dragged would take among the tabs, or null. */
    private java.awt.Rectangle tabMarker;
    /** Under this the order the user gave the tabs is kept: their names, one a line. */
    static final String TABS_ORDER = "tabs.order";
    /** Holds the tabs and, to their right, the panes the user took out of them. */
    private final JPanel tabsArea = new JPanel(new BorderLayout());
    private JScrollPane notationScroll;
    /** Under this the user's choice of what shows in a pane of its own is kept: names of tabs, one a line, in the order they were taken out. */
    static final String PANES_APART = "panes.apart";
    /** What is out of the tabs in this game, each in what holds it with its title. */
    private final java.util.Map<java.awt.Component, JPanel> apart = new java.util.LinkedHashMap<>();
    /** What the row beside the board is made of now, from the left. */
    private List<java.awt.Component> row = List.of();
    final OpeningTreePanel openingTree;
    /** The tab of the endgame tablebase; it is among the tabs only while the tables know the position on the board. */
    final OpeningTreePanel tablebase;
    /** The tabs of the opening books the user added, by their files; see {@link Books}. */
    private final java.util.Map<java.nio.file.Path, OpeningTreePanel> bookTabs = new java.util.LinkedHashMap<>();
    /** Told by {@link Books} when a book is added or removed; a field, for the list holds it weakly. */
    private final Runnable booksChanged = () -> SwingUtilities.invokeLater(this::showBooks);
    /** Set while the tabs beside the board are changed by the program rather than by the user. */
    private boolean arrangingTabs;
    /** The kibitzers of the game; the games of a multiboard share those of their tab. */
    final KibitzerArea kibitzers;
    /** The tab of several boards this game is one of, or null for a game with a tab or a window of its own. */
    final MultiBoard multiboard;

    private JSplitPane analysis;
    /** Keeps the divider between the board and the notation where the user put it; null for a game of a multiboard. */
    SplitMemory boardSplit;
    private final JLabel header = new JLabel(" ");
    private final JLabel details = new JLabel(" ");
    /** Says whether the game is saved: red while it has changes that are not in a database. */
    private final JLabel saveState = Theme.label(" ", this::saveStateColour);

    /** The database the game is stored in; null for a game that was never saved. */
    DatabaseTab gameTab;
    GameTree tree = GameTree.newGame();
    MoveNode current = tree.root();
    /** Id of the game in the database, or -1 for a game that was never saved. */
    int gameId = -1;
    boolean dirty;
    /** The game as it was after one of the changes made to it. */
    record Step(GameTree game, long number) {}

    /** The states of the game before the changes made, the latest first, and those taken back. */
    private final java.util.ArrayDeque<Step> undone = new java.util.ArrayDeque<>(), redone = new java.util.ArrayDeque<>();
    private long steps;
    private Step last = new Step(tree.copy(), 0);
    /** The number of the state that is in the database, or that the game began with. */
    private long savedStep;
    private JButton undoButton, redoButton;
    /** Counts the games put here, so that what was asked for one game is not done to the next. */
    private int loaded;
    /** The game has a window of its own, which is null where there are no windows (in tests). */
    boolean detached;
    javax.swing.JFrame window;
    /** Whether the game can be seen: in a window of its own, or as the tab that is chosen. */
    private boolean showing = true;
    /** The kibitzers that were running when the game went out of sight; they run again when it is back. */
    private List<KibitzerPanel> paused = List.of();

    GamePane(Host host) {
        this(host, null);
    }

    /** @param multiboard the tab of several boards the game is made for, or null for a game on its own */
    GamePane(Host host, MultiBoard multiboard) {
        super(new BorderLayout());
        this.host = host;
        this.multiboard = multiboard;
        kibitzers = multiboard == null ? new KibitzerArea() : multiboard.kibitzers;
        showing = multiboard == null; // in a multiboard the game with the focus is told so
        openingTree = new OpeningTreePanel(false, host.serverPause(false));
        tablebase = new OpeningTreePanel(true, host.serverPause(true));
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
        navigation.add(button(">", t("nav.forward.tip"), this::goForwardAsking));
        navigation.add(button(">|", t("nav.end.tip"), this::goToEnd));
        playButton = button(PLAY, t("nav.play.tip"), this::toggleAutoplay);
        navigation.add(playButton);
        JButton speed = new JButton("\u25be");
        speed.setToolTipText(t("nav.speed.tip"));
        speed.setFocusable(false);
        speed.addActionListener(e -> autoplayMenu().show(speed, 0, speed.getHeight()));
        navigation.add(speed);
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
        notationScroll = new JScrollPane(notation);
        notationScroll.setBorder(BorderFactory.createEmptyBorder());
        notation.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        JPanel gameArea = new JPanel(new BorderLayout());
        if (multiboard == null) {
            kibitzers.setMinimumSize(new Dimension(0, 0));
            kibitzers.onCountChange(this::fitKibitzers);
            kibitzers.onLine(this::addEngineLine);
        }
        gameTabs.addTab(t("tab.tree"), null, openingTree, t("tab.tree.tip"));
        // always there, also for a position the tables do not know: a tab, or a pane, that comes and goes makes the others jump
        gameTabs.addTab(t("tab.tablebase"), null, tablebase, t("tab.tablebase.tip"));
        gameTabs.setFocusable(false);
        gameTabs.addChangeListener(e -> {
            activateTrees(showing);
        });
        tablebase.onMove(this::playTreeMove);
        openingTree.onMove(this::playTreeMove);
        openingTree.onGame(this::openMasterGame);
        openingTree.onCopy(ids -> masterGames(ids, pgn -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pgn), null);
            host.status(t("copy.done", ids.size()));
        }));
        openingTree.copyTargets(() -> host.masterGameTargets(this));
        // a right click on the tabs: an opening book is added as a tab of its own, and removed on its tab;
        // a tab that is dragged along the tabs takes the place it is dropped at
        java.awt.event.MouseAdapter tabMouse = new java.awt.event.MouseAdapter() {
            private java.awt.Component pressed;
            private java.awt.Point pressedAt;

            /** Where the tab that is dragged would go: the tab it is over, the last one after the tabs; -1 if nowhere else. */
            private int target(java.awt.event.MouseEvent e) {
                int from = pressed == null ? -1 : gameTabs.indexOfComponent(pressed);
                if (from < 0 || pressedAt == null || pressedAt.distance(e.getPoint()) < 12) {
                    return -1;
                }
                int index = gameTabs.indexAtLocation(e.getX(), e.getY()), last = gameTabs.getTabCount() - 1;
                if (index < 0) {
                    java.awt.Rectangle end = gameTabs.getBoundsAt(last);
                    index = end != null && e.getY() >= end.y && e.getY() <= end.y + end.height && e.getX() > end.x ? last : -1;
                }
                return index == from ? -1 : index;
            }

            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                int index = gameTabs.indexAtLocation(e.getX(), e.getY());
                pressed = index >= 0 && SwingUtilities.isLeftMouseButton(e) ? gameTabs.getComponentAt(index) : null;
                pressedAt = e.getPoint();
                popup(e);
            }

            @Override
            public void mouseDragged(java.awt.event.MouseEvent e) {
                int to = target(e);
                java.awt.Rectangle at = to < 0 ? null : gameTabs.getBoundsAt(to);
                // moved to the right it comes after the tab it is dropped on, moved to the left before it
                tabMarker = at == null ? null
                        : new java.awt.Rectangle((to > gameTabs.indexOfComponent(pressed) ? at.x + at.width : at.x) - 2, at.y, 4, at.height);
                gameTabs.repaint();
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                int to = target(e);
                java.awt.Component tab = pressed;
                pressed = null;
                tabMarker = null;
                gameTabs.repaint();
                if (to >= 0 && SwingUtilities.isLeftMouseButton(e)) {
                    moveGameTab(tab, to);
                }
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                int tab = gameTabs.indexAtLocation(e.getX(), e.getY());
                if (e.isPopupTrigger() && tab >= 0) {
                    tabMenu(tab).show(gameTabs, e.getX(), e.getY());
                }
            }
        };
        gameTabs.addMouseListener(tabMouse);
        gameTabs.addMouseMotionListener(tabMouse);
        Books.shared().listen(booksChanged);
        showBooks();
        reference.onMove(this::playTreeMove);
        // a click into the notation brings the keyboard back to the game, wherever it was: the notation itself takes no focus
        notation.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                focusBoard();
            }
        });
        reference.onChoose(() -> host.chooseReference(reference.chooser()));
        showReference(host.referenceDatabase(), host.referenceName());
        gameArea.add(headerPanel, BorderLayout.NORTH);
        tabsArea.setMinimumSize(new Dimension(0, 0));
        gameTabs.insertTab(t("tab.notation"), null, notationScroll, null, 0);
        gameTabs.setSelectedIndex(0);
        arrangePanes();
        gameArea.setPreferredSize(new Dimension(560, 520));
        // the header of a game - long names, a long tournament - does not say how narrow the side may be made
        gameArea.setMinimumSize(new Dimension(240, 120));
        if (multiboard != null) {
            // the board is among the boards of the tab; what else shows the game is beside them while it has the focus
            gameArea.add(tabsArea, BorderLayout.CENTER);
            gameArea.add(navigation, BorderLayout.SOUTH);
            add(gameArea, BorderLayout.CENTER);
            board.putClientProperty(MultiBoard.GAME, this);
        } else {
            analysis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, tabsArea, kibitzers);
            analysis.setResizeWeight(1.0); // extra height goes to the notation
            SplitMemory.onUserMove(analysis, this::kibitzersResized);
            analysis.setBorder(null);
            gameArea.add(analysis, BorderLayout.CENTER);
            JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, boardArea, gameArea);
            top.setResizeWeight(0.5);
            top.setBorder(null);
            add(top, BorderLayout.CENTER);
            // the board is as big as the user made it, in every game
            boardSplit = SplitMemory.keep(top, "split.board", () -> host.boardSplitMoved(this));
        }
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

    Window window() {
        return host.windowOf(this);
    }

    void error(String what, Throwable e) {
        host.error(this, what, e);
    }

    /** Puts the keyboard focus on the board. */
    void focusBoard() {
        board.requestFocusInWindow();
    }

    static JButton button(String text, String tip, Runnable action) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    static JMenuItem item(String text, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** The game was saved as it is, under the id in the database. */
    void saved(DatabaseTab into, int id) {
        gameTab = into;
        gameId = id;
        dirty = false;
        savedStep = last.number();
    }

    /** Titles and the note on whether the game is saved say what is true now. */
    void updateTitle() {
        host.gameChanged(this);
    }

    /** Copies the game to the clipboard as PGN. */
    /** Puts the position on the board on the clipboard as its FEN. */
    void copyFen() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(current.board().toFen()), null);
            host.status(t("copy.done.fen"));
        } catch (RuntimeException e) {
            error(t("error.copy"), e);
        }
    }

    /** Puts a picture of the board as it is shown on the clipboard. */
    void copyPicture() {
        try {
            java.awt.image.BufferedImage picture = board.picture();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new PictureOnClipboard(picture), null);
            host.status(t("copy.done.picture"));
        } catch (RuntimeException e) {
            error(t("error.copy"), e);
        }
    }

    /** A picture as it goes on the clipboard. */
    record PictureOnClipboard(java.awt.image.BufferedImage picture) implements java.awt.datatransfer.Transferable {
        @Override
        public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
            return new java.awt.datatransfer.DataFlavor[] {java.awt.datatransfer.DataFlavor.imageFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor flavor) {
            return java.awt.datatransfer.DataFlavor.imageFlavor.equals(flavor);
        }

        @Override
        public Object getTransferData(java.awt.datatransfer.DataFlavor flavor) throws java.awt.datatransfer.UnsupportedFlavorException {
            if (!isDataFlavorSupported(flavor)) {
                throw new java.awt.datatransfer.UnsupportedFlavorException(flavor);
            }
            return picture;
        }
    }

    void copyBoardGame() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(tree.toPgn()), null);
            host.status(t("copy.done.game"));
        } catch (RuntimeException e) {
            error(t("error.copy"), e);
        }
    }

    /** The colours changed: what is part of no window, or of a tab that is not showing, is told as well. */
    void themeChanged() {
        if (gameTabs.getParent() == null) {
            SwingUtilities.updateComponentTreeUI(gameTabs); // every tab is in a pane of its own: the tabs are in no window now
        }
        SwingUtilities.updateComponentTreeUI(openingTree.gameMenu());
        if (gameTabs.getSelectedComponent() != openingTree) {
            SwingUtilities.updateComponentTreeUI(openingTree); // the tab that is not showing
        }
        if (gameTabs.getSelectedComponent() != tablebase) {
            SwingUtilities.updateComponentTreeUI(tablebase);
        }
        for (OpeningTreePanel book : bookTabs.values()) {
            if (gameTabs.getSelectedComponent() != book) {
                SwingUtilities.updateComponentTreeUI(book);
            }
        }
        notation.themeChanged();
        notation.showGame(tree, current);
    }

    /**
     * Tells the game whether it can be seen. Out of sight its kibitzers stop thinking and the
     * opening tree stops asking; back in sight they go on where the game is now.
     */
    void setShowing(boolean on) {
        if (on == showing) {
            return;
        }
        if (on) {
            arrangePanes(); // the user may have changed it in another game
        }
        showing = on;
        if (multiboard != null) {
            // the kibitzers are those of the tab, and they think about the game that has the focus
            if (on) {
                kibitzers.setPosition(current.board());
            }
            activateTrees(on);
            return;
        }
        if (on) {
            for (KibitzerPanel kibitzer : paused) {
                if (kibitzers.kibitzers().contains(kibitzer)) {
                    kibitzer.setRunning(true);
                }
            }
            paused = List.of();
        } else {
            paused = kibitzers.kibitzers().stream().filter(KibitzerPanel::isRunning).toList();
            paused.forEach(kibitzer -> kibitzer.setRunning(false));
        }
        activateTrees(on);
    }

    boolean inSight() {
        return showing;
    }

    /** Marks the game as the one that commands act on, where several can be seen: the others have their players greyed. */
    void setChosen(boolean chosen) {
        header.setEnabled(chosen);
    }

    /**
     * What the tab or the window of the game is called: the players, or which game it is; a star
     * says it has unsaved changes. Among several games a surname may be there twice, so the first
     * letter of the first name is with it, as in "Sobek,M".
     */
    String title() {
        String white = surname(tree.tags().get("White"), true), black = surname(tree.tags().get("Black"), true);
        String name = white == null && black == null ? (gameId < 0 ? t("title.newGame") : t("title.game", gameId + 1))
                : (white == null ? "?" : white) + " \u2013 " + (black == null ? "?" : black);
        return name + (dirty ? " *" : "");
    }

    /** What stands under the board of the game in a multiboard: the players as in its title, and the result. */
    String caption() {
        String result = tree.tags().getOrDefault("Result", "*");
        return title() + (result.equals("*") ? "" : "   " + result.replace("1/2-1/2", "\u00bd-\u00bd"));
    }

    /** The game a component shows or is part of, or null. */
    static GamePane of(Component c) {
        for (Component at = c; at != null; at = at.getParent()) {
            if (at instanceof GamePane pane) {
                return pane;
            }
            if (at instanceof javax.swing.JComponent part && part.getClientProperty(MultiBoard.GAME) instanceof GamePane pane) {
                return pane;
            }
        }
        return null;
    }

    /** The surname of "Surname, First name", with the first letter of the first name if that is asked for and known. */
    static String surname(String name, boolean initial) {
        if (name == null || name.isBlank() || name.equals("?")) {
            return null;
        }
        int comma = name.indexOf(',');
        if (comma <= 0) {
            return name.strip();
        }
        String surname = name.substring(0, comma).strip(), first = name.substring(comma + 1).strip();
        if (!initial || first.isEmpty() || !Character.isLetter(first.codePointAt(0))) {
            return surname;
        }
        return surname + "," + new String(Character.toChars(first.codePointAt(0)));
    }

    /** Whether this is a new game nothing was done to: not of a database, without a move and without a change. */
    /**
     * Where in the game the board is, as the way there from its start: "12.v1.3" is twelve moves
     * on, then the second of the moves that can follow, then three more on. Empty at the start.
     */
    String place() {
        java.util.Deque<Integer> way = new java.util.ArrayDeque<>();
        for (MoveNode n = current; !n.isRoot(); n = n.parent()) {
            way.push(n.parent().children().indexOf(n));
        }
        StringBuilder text = new StringBuilder();
        int on = 0;
        for (int child : way) {
            if (child == 0) {
                on++;
                continue;
            }
            if (on > 0) {
                text.append(on).append('.');
                on = 0;
            }
            text.append('v').append(child).append('.');
        }
        if (on > 0) {
            text.append(on).append('.');
        }
        return text.isEmpty() ? "" : text.substring(0, text.length() - 1);
    }

    /** Goes where {@link #place} said - as far as the game goes that way, if it is not the game it was. */
    void goTo(String place) {
        MoveNode to = tree.root();
        try {
            way:
            for (String step : place.split("\\.")) {
                if (step.isEmpty()) {
                    continue;
                }
                if (step.charAt(0) == 'v') {
                    int child = Integer.parseInt(step.substring(1));
                    if (child < 0 || child >= to.children().size()) {
                        break;
                    }
                    to = to.children().get(child);
                    continue;
                }
                for (int on = Integer.parseInt(step); on > 0; on--) {
                    if (to.next() == null) {
                        break way;
                    }
                    to = to.next();
                }
            }
        } catch (NumberFormatException e) {
            // not a way of ours: as far as it was read
        }
        select(to);
    }

    /** How many games were put into the pane so far: who put one there knows by it whether it is still the one. */
    int loaded() {
        return loaded;
    }

    /** The game has changes that are not saved, whatever is done and taken back from here on. */
    void markChanged() {
        dirty = true;
        savedStep = -1;
    }

    boolean untouched() {
        return gameId < 0 && !dirty && tree.root().next() == null;
    }

    /** Whether this is the game of that id in the database. */
    boolean holds(DatabaseTab tab, int id) {
        return tab != null && gameTab == tab && gameId == id;
    }

    /** Ends the engines of the game. */
    void shutdown() {
        stopAutoplay();
        reference.setActive(false);
        paused = List.of();
        if (multiboard == null) {
            kibitzers.shutdown(); // those of a multiboard end with their tab
        }
        openingTree.setActive(false); // nothing asks a server for a game that is closed
        tablebase.setActive(false);
        bookTabs.values().forEach(book -> book.setActive(false));
    }

    String detailsText() {
        return details.getText();
    }

    JPopupMenu moveMenu(MoveNode node) {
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
        menu.add(item(t("menu.cleanGame"), this::cleanGame));
        menu.addSeparator();
        menu.add(item(t("menu.deleteMove"), () -> deleteMove(node)));
        return menu;
    }

    // --- the game being edited ---

    /** Shows the whole current game again: header, notation and board. */
    void showGame() {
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
            int number = cz.openchessdb.db.chess.Chess960.numberOf(tree.root().board());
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

    static String player(Map<String, String> tags, String name, String elo, String unknown) {
        String n = tags.getOrDefault(name, "?");
        String e = tags.get(elo);
        return (n.equals("?") ? unknown : n) + (e == null || e.isEmpty() ? "" : " (" + e + ")");
    }

    void showPosition() {
        board.setPosition(current.board(), current.fromSquare(), current.toSquare());
        board.setMarks(current.marks());
        if (multiboard == null || showing) {
            kibitzers.setPosition(current.board()); // of the games of a multiboard, only the one with the focus
        }
        // the trees pick out the move the game goes on with
        String next = current.next() == null ? null : current.next().san();
        openingTree.setPosition(current.board(), next);
        tablebase.setPosition(current.board());
        bookTabs.values().forEach(book -> book.setPosition(current.board(), next));
        reference.setPosition(current.board(), next);
        if (multiboard != null) {
            multiboard.positionChanged();
        }
        host.positionShown(GamePane.this);
    }

    OpeningTreePanel tablebase() {
        return tablebase;
    }

    /** Whether the endgame tablebase is to be seen: its tab is the one showing, or it is in a pane of its own. */
    boolean tablebaseShowing() {
        return inSight(tablebase);
    }

    void showTablebase() {
        front(tablebase);
    }

    // --- the opening tree ---

    /** The tree, the tablebase and the books look their position up only while their tab is the one showing. */
    private void activateTrees(boolean on) {
        openingTree.setActive(on && inSight(openingTree));
        tablebase.setActive(on && inSight(tablebase));
        bookTabs.forEach((file, book) -> book.setActive(on && inSight(book)));
        reference.setActive(on && inSight(reference));
    }

    /** The tab of the database kept for comparing: what its games played in the position on the board. */
    final ReferencePanel reference = new ReferencePanel();

    /**
     * Shows the tab of the database kept for comparing, after the opening tree and the books, or
     * takes it away: null when no database is kept for that any more.
     */
    void showReference(cz.openchessdb.db.ChessDatabase db, String name) {
        arrangingTabs = true;
        try {
            int at = gameTabs.indexOfComponent(reference);
            // the tab is always there: without a database it offers to choose one
            String title = db == null ? t("tab.reference.unset") : t("tab.reference", name);
            String tip = db == null ? t("tab.reference.unset.tip") : t("tab.reference.tip", name);
            if (apart.containsKey(reference)) {
                title(reference, title, tip);
            } else if (at < 0) {
                insertTab(title, reference, tip);
            } else {
                gameTabs.setTitleAt(at, title);
                gameTabs.setToolTipTextAt(at, tip);
            }
        } finally {
            arrangingTabs = false;
        }
        arrangePanes();
        reference.setDatabase(db);
        if (current != null) {
            reference.setPosition(current.board(), current.next() == null ? null : current.next().san());
        }
        activateTrees(showing);
    }

    /** Makes the tabs of the opening books those of the list: after the opening tree, in the order they were added. */
    private void showBooks() {
        List<java.nio.file.Path> files = Books.shared().files();
        arrangingTabs = true;
        try {
            for (var gone = bookTabs.entrySet().iterator(); gone.hasNext();) {
                var tab = gone.next();
                if (!files.contains(tab.getKey())) {
                    if (gameTabs.getSelectedComponent() == tab.getValue()) {
                        front(openingTree);
                    }
                    tab.getValue().setActive(false);
                    take(tab.getValue());
                    gone.remove();
                }
            }
            for (java.nio.file.Path file : files) {
                if (!bookTabs.containsKey(file)) {
                    OpeningTreePanel book = new OpeningTreePanel(file);
                    book.onMove(this::playTreeMove);
                    if (current != null) {
                        book.setPosition(current.board(), current.next() == null ? null : current.next().san());
                    }
                    bookTabs.put(file, book);
                    insertTab(file.getFileName().toString(), book, t("tab.book.tip", file));
                }
            }
        } finally {
            arrangingTabs = false;
        }
        arrangePanes();
        activateTrees(showing);
    }

    /** The menu of a right click on a tab: adds an opening book, and on the tab of a book removes it. */
    javax.swing.JPopupMenu tabMenu(int tab) {
        return paneMenu(gameTabs.getComponentAt(tab));
    }

    /**
     * The menu of a tab, or of a pane that was taken out of the tabs: adds an opening book, removes
     * the one it is of, and takes it out of the tabs into a pane of its own - or puts it back.
     */
    javax.swing.JPopupMenu paneMenu(java.awt.Component pane) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        menu.add(t("tab.book.add")).addActionListener(e -> chooseBook());
        bookTabs.forEach((file, book) -> {
            if (pane == book) {
                menu.add(t("tab.book.remove", file.getFileName())).addActionListener(e -> Books.shared().remove(file));
            }
        });
        String name = nameOf(pane);
        // the only tab left stays one: alone in a pane of its own it would be where it is
        if (name != null && (apart.containsKey(pane) || gameTabs.getTabCount() > 1)) {
            javax.swing.JCheckBoxMenuItem own = new javax.swing.JCheckBoxMenuItem(t("tab.apart"), panesApart().contains(name));
            own.addActionListener(e -> paneApart(pane, own.isSelected()));
            menu.add(own);
        }
        return menu;
    }

    private void chooseBook() {
        javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
        chooser.setDialogTitle(t("tab.book.add.title"));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(t("tab.book.add.filter"), "bin", "ctg"));
        if (chooser.showOpenDialog(host.windowOf(this)) == javax.swing.JFileChooser.APPROVE_OPTION) {
            addBook(chooser.getSelectedFile().toPath());
        }
    }

    /** Adds an opening book as a tab of every game, and shows its tab in this one. */
    void addBook(java.nio.file.Path file) {
        java.nio.file.Path book = Books.shared().add(file);
        showBooks(); // now, and not when this game is told of the list
        front(bookTabs.get(book));
    }

    /** The tab of an opening book, or null if the book is not among the tabs. */
    OpeningTreePanel bookTree(java.nio.file.Path file) {
        return bookTabs.get(file.toAbsolutePath().normalize());
    }

    /** The titles of the tabs beside the board, the one showing with a star; for tests. */
    List<String> tabTitles() {
        List<String> titles = new java.util.ArrayList<>();
        for (int i = 0; i < gameTabs.getTabCount(); i++) {
            titles.add((gameTabs.getSelectedIndex() == i ? "*" : "") + gameTabs.getTitleAt(i));
        }
        return titles;
    }

    OpeningTreePanel openingTree() {
        return openingTree;
    }

    /** Shows the opening tree (true) or the notation in the tabs beside the board. */
    void showOpeningTree(boolean tree) {
        front(tree ? openingTree : notationScroll);
    }

    // --- tabs taken out into panes of their own ---

    /** What a tab is called where the user's choice is kept; null for one that stays among the tabs whatever the user wants. */
    private String nameOf(java.awt.Component pane) {
        if (pane == notationScroll) {
            return "notation";
        } else if (pane == openingTree) {
            return "tree";
        } else if (pane == reference) {
            return "reference";
        } else if (pane == tablebase) {
            return "tablebase";
        }
        for (var book : bookTabs.entrySet()) {
            if (book.getValue() == pane) {
                return "book:" + book.getKey();
            }
        }
        // one that was put among the tabs from outside, under the name it was given
        return pane instanceof javax.swing.JComponent given && given.getClientProperty(PANE_NAME) instanceof String name ? name : null;
    }

    private static final String PANE_NAME = "cz.openchessdb.pane";

    /** Whether the user wants it in a pane of its own; a tab without a name is wanted nowhere but among the tabs. */
    private boolean wanted(List<String> apartNames, java.awt.Component pane) {
        String name = nameOf(pane);
        return name != null && apartNames.contains(name);
    }

    // --- a tab from outside: that of a lesson ---

    /** Puts a tab of another's among the tabs - or into a pane of its own, if that is where the user wants the one of the name. */
    void addPane(String name, String title, javax.swing.JComponent pane, String tip) {
        pane.putClientProperty(PANE_NAME, name);
        arrangingTabs = true;
        try {
            take(pane);
            insertTab(title, pane, tip);
        } finally {
            arrangingTabs = false;
        }
        arrangePanes();
    }

    /** Takes it away, wherever it is. */
    void removePane(java.awt.Component pane) {
        arrangingTabs = true;
        try {
            take(pane);
        } finally {
            arrangingTabs = false;
        }
        arrangePanes();
    }

    /** Whether it is there: among the tabs, or in a pane of its own. */
    boolean hasPane(java.awt.Component pane) {
        return offered(pane);
    }

    /** Whether the user sees it: the tab that shows, or a pane of its own. */
    boolean paneInSight(java.awt.Component pane) {
        return inSight(pane);
    }

    /** Brings it to the front of the tabs; in a pane of its own it shows anyway. */
    void frontPane(java.awt.Component pane) {
        front(pane);
    }

    /** What its tab, or its pane, is called. */
    void retitlePane(java.awt.Component pane, String title) {
        int tab = gameTabs.indexOfComponent(pane);
        if (tab >= 0) {
            gameTabs.setTitleAt(tab, title);
        } else if (apart.containsKey(pane)) {
            ((JLabel) apart.get(pane).getClientProperty("title")).setText(title);
        }
    }

    /**
     * Where a tab is among the others: where the user put it by dragging; and one the user never
     * moved after those, in the order of the program - the notation, the opening tree, the books,
     * the main database, the tablebase, the rest.
     */
    private int rank(java.awt.Component pane) {
        List<String> order = tabsOrder();
        String name = nameOf(pane);
        int at = name == null ? -1 : order.indexOf(name);
        if (at >= 0) {
            return at;
        }
        return order.size()
                + (pane == notationScroll ? 0 : pane == openingTree ? 1 : bookTabs.containsValue(pane) ? 2 : pane == reference ? 3 : pane == tablebase ? 4 : 5);
    }

    /** The order the user gave the tabs, by name; empty if they are as the program puts them. */
    static List<String> tabsOrder() {
        String kept = java.util.prefs.Preferences.userRoot().node("cz/openchessdb").get(TABS_ORDER, "");
        return kept.isEmpty() ? List.of() : List.of(kept.split("\n"));
    }

    /**
     * Moves a tab to another place among the tabs, as the user drags it: the tabs of every game
     * are in that order from then on - the other games when they are shown.
     */
    void moveGameTab(java.awt.Component pane, int to) {
        int from = gameTabs.indexOfComponent(pane);
        if (from < 0 || to < 0 || to >= gameTabs.getTabCount() || from == to) {
            return;
        }
        java.awt.Component selected = gameTabs.getSelectedComponent();
        String title = gameTabs.getTitleAt(from), tip = gameTabs.getToolTipTextAt(from);
        // all of them as they were ordered, those in panes of their own too: they keep their places among the tabs
        List<java.awt.Component> all = new java.util.ArrayList<>(apart.keySet());
        for (int i = 0; i < gameTabs.getTabCount(); i++) {
            all.add(gameTabs.getComponentAt(i));
        }
        all.sort(java.util.Comparator.comparingInt(this::rank));
        arrangingTabs = true;
        try {
            gameTabs.removeTabAt(from);
            gameTabs.insertTab(title, null, pane, tip, to);
            gameTabs.setSelectedComponent(selected);
        } finally {
            arrangingTabs = false;
        }
        List<String> order = new java.util.ArrayList<>();
        int tab = 0;
        for (java.awt.Component one : all) {
            String name = nameOf(apart.containsKey(one) ? one : gameTabs.getComponentAt(tab++)); // a tab's place has the tab that is there now
            if (name != null) {
                order.add(name);
            }
        }
        // and what the user ordered before and is not offered now
        for (String name : tabsOrder()) {
            if (!order.contains(name)) {
                order.add(name);
            }
        }
        keep(TABS_ORDER, order);
        host.panesChanged(this);
    }

    /** Keeps names of tabs under the key - without the books that are no more, and no more of them than can be kept. */
    private static void keep(String key, List<String> names) {
        List<String> kept = new java.util.ArrayList<>();
        List<java.nio.file.Path> books = Books.shared().files();
        int length = 0;
        for (String name : names) {
            boolean gone = name.startsWith("book:") && books.stream().noneMatch(book -> name.equals("book:" + book));
            if (!gone && length + name.length() + 1 <= java.util.prefs.Preferences.MAX_VALUE_LENGTH) {
                kept.add(name);
                length += name.length() + 1;
            }
        }
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        if (kept.isEmpty()) {
            prefs.remove(key);
        } else {
            prefs.put(key, String.join("\n", kept));
        }
    }

    /** Puts the tabs in their order, if they are not: the user changed it in another game. */
    private void orderTabs() {
        boolean inOrder = true;
        for (int i = 1; i < gameTabs.getTabCount(); i++) {
            inOrder &= rank(gameTabs.getComponentAt(i - 1)) <= rank(gameTabs.getComponentAt(i));
        }
        if (inOrder) {
            return;
        }
        java.awt.Component selected = gameTabs.getSelectedComponent();
        record Tab(String title, String tip, java.awt.Component pane) {
        }
        List<Tab> tabs = new java.util.ArrayList<>();
        for (int i = 0; i < gameTabs.getTabCount(); i++) {
            tabs.add(new Tab(gameTabs.getTitleAt(i), gameTabs.getToolTipTextAt(i), gameTabs.getComponentAt(i)));
        }
        tabs.sort(java.util.Comparator.comparingInt(tab -> rank(tab.pane()))); // those of one rank stay as they were
        gameTabs.removeAll();
        for (Tab tab : tabs) {
            gameTabs.addTab(tab.title(), null, tab.pane(), tab.tip());
        }
        gameTabs.setSelectedComponent(selected);
    }

    /** Puts a tab among the tabs, where it belongs among those that are there. */
    private void insertTab(String title, java.awt.Component pane, String tip) {
        int at = 0;
        while (at < gameTabs.getTabCount() && rank(gameTabs.getComponentAt(at)) <= rank(pane)) {
            at++;
        }
        gameTabs.insertTab(title, null, pane, tip, at);
    }

    /** Whether it is there for the user: among the tabs, or in a pane of its own. */
    private boolean offered(java.awt.Component pane) {
        return apart.containsKey(pane) || gameTabs.indexOfComponent(pane) >= 0;
    }

    /** Whether the user sees it: the tab that shows, or a pane of its own. */
    private boolean inSight(java.awt.Component pane) {
        return apart.containsKey(pane) || gameTabs.getSelectedComponent() == pane;
    }

    /** Brings it to the front of the tabs; in a pane of its own it shows anyway. */
    private void front(java.awt.Component pane) {
        if (gameTabs.indexOfComponent(pane) >= 0) {
            gameTabs.setSelectedComponent(pane);
        }
    }

    /** Takes it away, from the tabs or from its pane. The user's choice stays: when it is back, it is where it was. */
    private void take(java.awt.Component pane) {
        if (apart.remove(pane) == null) {
            gameTabs.remove(pane);
        }
    }

    /** The title of a pane of its own. */
    private void title(java.awt.Component pane, String title, String tip) {
        JLabel label = (JLabel) apart.get(pane).getClientProperty("title");
        label.setText(title);
        label.setToolTipText(tip);
    }

    /** The tabs the user wants in panes of their own, by name, in the order they were taken out. */
    static List<String> panesApart() {
        String kept = java.util.prefs.Preferences.userRoot().node("cz/openchessdb").get(PANES_APART, "");
        return kept.isEmpty() ? List.of() : List.of(kept.split("\n"));
    }

    /** The user takes a tab out into a pane of its own, or puts it back; the other games follow when they are shown. */
    void paneApart(java.awt.Component pane, boolean own) {
        String name = nameOf(pane);
        if (name == null) {
            return;
        }
        List<String> names = new java.util.ArrayList<>(panesApart());
        names.remove(name);
        if (own) {
            names.add(name);
        }
        keep(PANES_APART, names);
        arrangePanes();
        host.panesChanged(this);
    }

    /** What is in panes of its own, from the left as it is laid out. */
    private List<java.awt.Component> apartInRow() {
        List<String> wanted = panesApart();
        List<java.awt.Component> panes = new java.util.ArrayList<>(apart.keySet());
        // the first that was taken out is at the right edge, each later one left of it
        panes.sort(java.util.Comparator.comparingInt((java.awt.Component pane) -> wanted.indexOf(nameOf(pane))).reversed());
        return panes;
    }

    /**
     * Lays the tabs and the panes out as the user wants them: what was taken out of the tabs is to
     * their right, the first that was taken out at the right edge and each later one left of it.
     */
    void arrangePanes() {
        List<String> wanted = panesApart();
        arrangingTabs = true;
        try {
            orderTabs();
            // into panes of their own
            for (int i = gameTabs.getTabCount() - 1; i >= 0; i--) {
                java.awt.Component pane = gameTabs.getComponentAt(i);
                if (wanted(wanted, pane)) {
                    String title = gameTabs.getTitleAt(i), tip = gameTabs.getToolTipTextAt(i);
                    boolean showed = gameTabs.getSelectedIndex() == i;
                    gameTabs.removeTabAt(i);
                    if (showed && gameTabs.getTabCount() > 0) {
                        gameTabs.setSelectedIndex(0);
                    }
                    pane.setVisible(true); // a tab that was not showing is hidden
                    apart.put(pane, holder(pane, title, tip));
                }
            }
            // and back among the tabs
            for (var held = apart.entrySet().iterator(); held.hasNext();) {
                var one = held.next();
                if (!wanted(wanted, one.getKey())) {
                    JLabel label = (JLabel) one.getValue().getClientProperty("title");
                    held.remove();
                    insertTab(label.getText(), one.getKey(), label.getToolTipText()); // the tab that shows goes on showing
                }
            }
        } finally {
            arrangingTabs = false;
        }
        List<java.awt.Component> now = new java.util.ArrayList<>();
        if (gameTabs.getTabCount() > 0) {
            now.add(gameTabs);
        }
        for (java.awt.Component pane : apartInRow()) {
            now.add(apart.get(pane));
        }
        if (!now.equals(row)) {
            row = List.copyOf(now);
            tabsArea.removeAll();
            gameTabs.setMinimumSize(new Dimension(0, 0));
            java.awt.Component all = null;
            // from the right: each split has one of them on its left and the rest on its right
            for (int i = row.size() - 1; i >= 0; i--) {
                if (all == null) {
                    all = row.get(i);
                    continue;
                }
                JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, row.get(i), all);
                split.setResizeWeight(1.0 / (row.size() - i));
                split.setBorder(null);
                split.setMinimumSize(new Dimension(0, 0));
                SplitMemory.keep(split, "split.panes." + row.size() + "." + i, null);
                all = split;
            }
            if (all != null) {
                tabsArea.add(all, BorderLayout.CENTER);
            }
            tabsArea.revalidate();
            tabsArea.repaint();
        }
        activateTrees(showing);
    }

    /** What holds a pane of its own: its title above it, with the menu of its tab on a right click. */
    private JPanel holder(java.awt.Component pane, String title, String tip) {
        JPanel holder = new JPanel(new BorderLayout());
        JLabel label = new JLabel(title);
        label.setToolTipText(tip);
        label.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD));
        label.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    paneMenu(pane).show(label, e.getX(), e.getY());
                }
            }
        });
        holder.putClientProperty("title", label);
        holder.add(label, BorderLayout.NORTH);
        holder.add(pane, BorderLayout.CENTER);
        holder.setMinimumSize(new Dimension(0, 0));
        return holder;
    }

    /** The panes that are out of the tabs, from the left as they are laid out, by their titles; for tests. */
    List<String> paneTitles() {
        List<String> titles = new java.util.ArrayList<>();
        for (java.awt.Component pane : apartInRow()) {
            titles.add(((JLabel) apart.get(pane).getClientProperty("title")).getText());
        }
        return titles;
    }

    /** Plays a move picked in the opening tree, given in English notation, as if it was made on the board. */
    void playTreeMove(String san) {
        int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
        int n = current.board().legalMoves(legal);
        int move = cz.openchessdb.db.chess.San.parse(current.board(), san, legal, n);
        if (move != -1) {
            movePlayed(move);
        }
    }

    /** True while master games picked in the opening tree are being downloaded. */
    boolean fetchingMasterGames() {
        return fetchingMasterGames > 0;
    }

    /** One for all games: the server wants to be asked by one at a time. */
    private static int fetchingMasterGames;

    /**
     * Downloads the master games of the given names, one after another as Lichess wants it, and
     * passes them on as one PGN text.
     */
    void masterGames(List<String> ids, java.util.function.Consumer<String> then) {
        if (fetchingMasterGames > 0) {
            host.status(t("tree.fetching.already")); // one download at a time, and it may be one of another game
            return;
        }
        fetchingMasterGames++;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        host.status(t("tree.fetching", ids.size()));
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
                        pgn.append(cz.openchessdb.source.OpeningExplorer.pgn(id, AboutDialog.version()).strip()).append("\n\n");
                    } catch (cz.openchessdb.source.OpeningExplorer.BusyException e) {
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
                    host.status(null);
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    if (cause instanceof cz.openchessdb.source.OpeningExplorer.BusyException) {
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
    void openMasterGame(String id) {
        if (fetchingMasterGames > 0) {
            host.status(t("tree.fetching.already")); // one download at a time, and it may be one of another game
            return;
        }
        if (!confirmLeavingGame()) {
            return;
        }
        fetchingMasterGames++;
        String position = current.board().toFen();
        int asked = loaded;
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Game, Void>() {
            @Override
            protected Game doInBackground() throws Exception {
                String pgn = cz.openchessdb.source.OpeningExplorer.pgn(id, AboutDialog.version());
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
                    if (cause instanceof cz.openchessdb.source.OpeningExplorer.BusyException) {
                        openingTree.pause();
                    }
                    error(t("error.masterGame"), cause);
                    return;
                }
                if (asked != loaded || !confirmLeavingGame()) {
                    return; // another game was opened here, or this one changed, while the master game was on its way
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
                host.positionShown(GamePane.this);
                focusBoard();
            }
        }.execute();
    }

    /** While a game is being loaded the list does not follow the board: only the position it is opened at counts. */
    boolean loadingGame;

    SaveState saveState() {
        if (dirty) {
            return gameId < 0 ? SaveState.NEVER_SAVED : SaveState.UNSAVED_CHANGES;
        }
        return gameId < 0 ? SaveState.NEW : SaveState.SAVED;
    }

    java.awt.Color saveStateColour() {
        return switch (saveState()) {
            case NEVER_SAVED, UNSAVED_CHANGES -> Theme.warning();
            case SAVED -> Theme.accent();
            case NEW -> javax.swing.UIManager.getColor("Label.disabledForeground");
        };
    }

    String saveStateText() {
        return saveState.getText();
    }

    void updateSaveState() {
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

    // --- the game playing by itself ---

    private static final String PLAY = "\u25b6", PAUSE = "\u23f8";
    /** The seconds a move can stay on the board while the game plays by itself. */
    static final double[] SPEEDS = {0.5, 1, 2, 3, 5, 10};
    private final JButton playButton;
    private final javax.swing.Timer autoplay = new javax.swing.Timer(1000, e -> autoplayStep());
    /** True while the game itself makes a step: any other step is the user's and stops the playing. */
    private boolean autoStep;

    static java.util.prefs.Preferences autoplayPrefs() {
        return java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
    }

    /** How long a move stays on the board, in milliseconds: what the user chose last, two seconds otherwise. */
    static int autoplayMillis() {
        try {
            int millis = autoplayPrefs().getInt("autoplay.millis", 2000);
            return millis >= 100 && millis <= 60_000 ? millis : 2000;
        } catch (RuntimeException e) {
            return 2000;
        }
    }

    /** Whether the next game of the list follows when one is played to its end. */
    static boolean autoplayGoesOn() {
        try {
            return autoplayPrefs().getBoolean("autoplay.next", false);
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean autoplaying() {
        return autoplay.isRunning();
    }

    /** Starts the game playing by itself from where it is - from its start, if it is at its end - or stops it. */
    void toggleAutoplay() {
        if (autoplay.isRunning()) {
            stopAutoplay();
            return;
        }
        if (current.next() == null) {
            if (tree.root().next() == null) {
                return; // no moves to play
            }
            select(tree.root());
        }
        autoplay.setInitialDelay(Math.min(400, autoplayMillis())); // the first move soon: the key was a wish for it
        autoplay.setDelay(autoplayMillis());
        autoplay.start();
        playButton.setText(PAUSE);
        playButton.setToolTipText(t("nav.pause.tip"));
    }

    /** The move that is being said, if moves are said; and whether the next step came due meanwhile. */
    private java.util.concurrent.CompletableFuture<Void> said;
    private boolean stepDue;

    void stopAutoplay() {
        stepDue = false;
        if (said != null && !said.isDone()) {
            Speech.stop();
        }
        said = null;
        if (autoplay.isRunning()) {
            autoplay.stop();
            playButton.setText(PLAY);
            playButton.setToolTipText(t("nav.play.tip"));
        }
    }

    /** One step of a game that plays by itself: the next move, or at the end the next game of the list, or the stop. */
    void autoplayStep() {
        if (said != null && !said.isDone()) {
            stepDue = true; // the last move is still being said: this one comes when it has been
            return;
        }
        autoStep = true;
        try {
            if (current.next() != null) {
                goForward(); // always the main line: a game that plays by itself asks nothing
                if (Speech.on()) {
                    java.util.concurrent.CompletableFuture<Void> saying = Speech.say(current.san(),
                            current.next() == null ? tree.tags().get("Result") : null);
                    said = saying;
                    saying.thenRun(() -> SwingUtilities.invokeLater(() -> {
                        if (Speech.tellNoVoice()) {
                            host.status(t("speech.noVoice"));
                        }
                        if (said == saying && stepDue && autoplay.isRunning()) {
                            stepDue = false;
                            autoplay.restart();
                            autoplayStep();
                        }
                    }));
                }
            } else if (!autoplayGoesOn() || !host.nextGame(this) || tree.root().next() == null) {
                autoStep = false;
                stopAutoplay();
            }
        } finally {
            autoStep = false;
        }
    }

    /** The speeds to choose from, and whether the next game follows. */
    JPopupMenu autoplayMenu() {
        JPopupMenu menu = new JPopupMenu();
        javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
        for (double seconds : SPEEDS) {
            int millis = (int) Math.round(seconds * 1000);
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(t("nav.speed", seconds), millis == autoplayMillis());
            item.addActionListener(e -> {
                try {
                    autoplayPrefs().putInt("autoplay.millis", millis);
                } catch (RuntimeException failed) {
                    // the speed holds for nothing then
                }
                autoplay.setDelay(millis); // also of a game that is playing
                autoplay.setInitialDelay(Math.min(400, millis));
            });
            group.add(item);
            menu.add(item);
        }
        menu.addSeparator();
        javax.swing.JCheckBoxMenuItem next = new javax.swing.JCheckBoxMenuItem(t("nav.playNext"), autoplayGoesOn());
        next.addActionListener(e -> {
            try {
                autoplayPrefs().putBoolean("autoplay.next", next.isSelected());
            } catch (RuntimeException failed) {
                // asked again
            }
        });
        menu.add(next);
        // whether the moves are said; with which voice is a matter of the window of the sounds
        javax.swing.JCheckBoxMenuItem speak = new javax.swing.JCheckBoxMenuItem(t("nav.speak"), Speech.on());
        speak.setToolTipText(t("nav.speak.tip"));
        speak.addActionListener(e -> Speech.setOn(speak.isSelected()));
        menu.add(speak);
        return menu;
    }

    void select(MoveNode node) {
        if (!autoStep) {
            stopAutoplay(); // the user went somewhere in the game
        }
        current = node;
        notation.setCurrent(node);
        showPosition();
    }

    void changed() {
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
    void restore() {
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

    /** Plays a null move in the position on the board: the side to move passes. Not in check, where there is no passing. */
    void nullMove() {
        if (!current.board().canPass()) {
            host.status(t("nullMove.inCheck"));
            return;
        }
        movePlayed(cz.openchessdb.db.chess.Move.NULL);
    }

    /** A move entered on the board: follow it if it is already in the game, otherwise add it. */
    void movePlayed(int move) {
        stopAutoplay();
        boolean existed = tree.childPlaying(current, move) != null;
        current = tree.play(current, move);
        Sounds.play(Sounds.of(current.san()));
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
    void addEngineLine(cz.openchessdb.db.chess.Board from, List<Integer> moves) {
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

    // --- two engines play the position out ---

    /**
     * Asks what a cleaning is to take out of a game, or of games; null if the user gave up or ticked nothing.
     *
     * @param question what is asked, above the boxes to tick
     * @param note     what is said below them
     */
    static GameTree.Cleaning askCleaning(java.awt.Window window, String question, String note) {
        javax.swing.JCheckBox clocks = new javax.swing.JCheckBox(t("clean.clocks"), true), evals = new javax.swing.JCheckBox(t("clean.evals"), true),
                comments = new javax.swing.JCheckBox(t("clean.comments")), variations = new javax.swing.JCheckBox(t("clean.variations")),
                symbols = new javax.swing.JCheckBox(t("clean.symbols")), tags = new javax.swing.JCheckBox(t("clean.tags"));
        tags.setToolTipText(t("clean.tags.tip"));
        Object[] options = {t("clean.ok"), t("clean.cancel")};
        if (JOptionPane.showOptionDialog(window, new Object[] {question, clocks, evals, comments, variations, symbols, tags, note},
                t("clean.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]) != 0) {
            return null;
        }
        GameTree.Cleaning what = new GameTree.Cleaning(clocks.isSelected(), evals.isSelected(), comments.isSelected(),
                variations.isSelected(), symbols.isSelected(), tags.isSelected());
        return what.nothing() ? null : what;
    }

    /** Asks what to take out of the game in the editor - clock times, comments and the like - and takes it out; the game is not saved by that. */
    void cleanGame() {
        GameTree.Cleaning what = askCleaning(window(), t("clean.askGame"), t("clean.noteGame"));
        if (what != null) {
            cleaned(what);
        }
    }

    /** Takes out of the game in the editor what a cleaning asks for; a change like any other, which can be taken back. */
    void cleaned(GameTree.Cleaning what) {
        while (what.variations() && !tree.isMainLine(current)) {
            current = current.parent(); // its variation goes
        }
        if (tree.clean(what)) {
            changed();
            host.status(t("clean.doneGame"));
        } else {
            host.status(t("clean.nothingGame"));
        }
    }

    /** Takes what was typed into the fields as their values; what is no number of theirs is left out, and the value before it holds. */
    static void typed(javax.swing.JSpinner... fields) {
        for (javax.swing.JSpinner field : fields) {
            try {
                field.commitEdit();
            } catch (java.text.ParseException e) {
                // a number beyond what the field takes becomes the nearest it takes; what is no number leaves the value it had
                try {
                    String text = ((javax.swing.JSpinner.DefaultEditor) field.getEditor()).getTextField().getText().trim().replace(',', '.');
                    javax.swing.SpinnerNumberModel model = (javax.swing.SpinnerNumberModel) field.getModel();
                    double wanted = Math.max(((Number) model.getMinimum()).doubleValue(),
                            Math.min(((Number) model.getMaximum()).doubleValue(), Double.parseDouble(text)));
                    if (model.getValue() instanceof Integer) {
                        model.setValue((int) Math.round(wanted));
                    } else {
                        model.setValue(wanted);
                    }
                } catch (RuntimeException notANumber) {
                    // the value the field had
                }
            }
        }
    }

    /** How two engines play a position out: who has which side, and for how long, or how deep, each move is thought about. */
    /** @param evaluations whether the evaluation of the engine is written to each of its moves */
    record EngineMatch(EngineConfig white, EngineConfig black, double seconds, int depth, double advantage, boolean evaluations) {
        /** In words: "1 s per move", or "depth 20". */
        String pace() {
            return depth > 0 ? t("playout.pace.depth", depth) : t("playout.pace.seconds", seconds);
        }
    }

    /** The longest an engine is given for a move when it is to reach a depth, in milliseconds. */
    private static final long DEPTH_PATIENCE = 600_000;
    /** The deepest an engine can be asked to look, in half-moves. */
    private static final int DEEPEST = 245;
    /** The half-moves after which engines that neither win nor draw are stopped. */
    private static final int LONGEST_PLAYOUT = 600;

    /** Asks which engines play and how; null if the user gave up, or has no engine. */
    private EngineMatch askEngineMatch() {
        List<EngineConfig> engines = EngineList.load();
        if (engines.isEmpty()) {
            JOptionPane.showMessageDialog(window(), t("engines.none"), t("action.playout"), JOptionPane.INFORMATION_MESSAGE);
            EngineDialog.show(window());
            engines = EngineList.load();
            if (engines.isEmpty()) {
                return null;
            }
        }
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        JComboBox<EngineConfig> white = new JComboBox<>(engines.toArray(EngineConfig[]::new));
        JComboBox<EngineConfig> black = new JComboBox<>(engines.toArray(EngineConfig[]::new));
        double lastSeconds = 1;
        int lastDepth = 20;
        boolean byDepth = false;
        try {
            for (EngineConfig e : engines) { // the engines of the last time, if they are there still
                if (e.name().equals(prefs.get("playout.white", ""))) {
                    white.setSelectedItem(e);
                }
                if (e.name().equals(prefs.get("playout.black", ""))) {
                    black.setSelectedItem(e);
                }
            }
            lastSeconds = Math.max(0.1, Math.min(600, prefs.getDouble("playout.seconds", 1)));
            lastDepth = Math.max(1, Math.min(DEEPEST, prefs.getInt("playout.depth", 20)));
            byDepth = prefs.getBoolean("playout.byDepth", false);
        } catch (RuntimeException e) {
            // as usual then
        }
        javax.swing.JRadioButton time = new javax.swing.JRadioButton(t("playout.seconds"), !byDepth);
        javax.swing.JRadioButton deep = new javax.swing.JRadioButton(t("playout.depth"), byDepth);
        javax.swing.ButtonGroup group = new javax.swing.ButtonGroup();
        group.add(time);
        group.add(deep);
        javax.swing.JSpinner seconds = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(lastSeconds, 0.1, 600.0, 0.5));
        javax.swing.JSpinner depth = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(lastDepth, 1, DEEPEST, 1));
        double lastAdvantage = 5;
        boolean toAdvantage = false;
        try {
            lastAdvantage = Math.max(0.5, Math.min(99, prefs.getDouble("playout.advantage", 5)));
            toAdvantage = prefs.getBoolean("playout.toAdvantage", false);
        } catch (RuntimeException e) {
            // as usual then
        }
        boolean lastEvaluations = false;
        try {
            lastEvaluations = prefs.getBoolean("playout.evaluations", false);
        } catch (RuntimeException e) {
            // as usual then
        }
        javax.swing.JCheckBox evaluations = new javax.swing.JCheckBox(t("playout.evaluations"), lastEvaluations);
        evaluations.setToolTipText(t("playout.evaluations.tip"));
        javax.swing.JCheckBox decided = new javax.swing.JCheckBox(t("playout.advantage"), toAdvantage);
        decided.setToolTipText(t("playout.advantage.tip"));
        javax.swing.JSpinner advantage = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(lastAdvantage, 0.5, 99.0, 0.5));
        advantage.setEditor(new javax.swing.JSpinner.NumberEditor(advantage, "0.00"));
        Runnable enable = () -> {
            seconds.setEnabled(time.isSelected());
            depth.setEnabled(deep.isSelected());
            advantage.setEnabled(decided.isSelected());
        };
        time.addActionListener(e -> enable.run());
        deep.addActionListener(e -> enable.run());
        decided.addActionListener(e -> enable.run());
        enable.run();
        JPanel p = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
        c.anchor = java.awt.GridBagConstraints.WEST;
        c.insets = new java.awt.Insets(3, 0, 3, 8);
        Object[][] rows = {{new JLabel(t("playout.white")), white}, {new JLabel(t("playout.black")), black}, {time, seconds}, {deep, depth}, {decided, advantage}};
        for (int row = 0; row < rows.length; row++) {
            c.gridy = row;
            c.gridx = 0;
            p.add((Component) rows[row][0], c);
            c.gridx = 1;
            p.add((Component) rows[row][1], c);
        }
        c.gridy = rows.length;
        c.gridx = 0;
        c.gridwidth = 2;
        p.add(evaluations, c);
        c.gridy++;
        p.add(new JLabel(t("playout.hint")), c);
        Object[] options = {t("playout.start"), t("playout.cancel")};
        if (JOptionPane.showOptionDialog(window(), p, t("action.playout"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE,
                null, options, options[0]) != 0) {
            return null;
        }
        typed(seconds, depth, advantage); // a number typed and not confirmed with Enter counts too
        EngineMatch match = new EngineMatch((EngineConfig) white.getSelectedItem(), (EngineConfig) black.getSelectedItem(),
                (Double) seconds.getValue(), deep.isSelected() ? (Integer) depth.getValue() : 0,
                decided.isSelected() ? (Double) advantage.getValue() : 0, evaluations.isSelected());
        try {
            prefs.put("playout.white", match.white().name());
            prefs.put("playout.black", match.black().name());
            prefs.putDouble("playout.seconds", match.seconds());
            prefs.putInt("playout.depth", (Integer) depth.getValue());
            prefs.putBoolean("playout.byDepth", match.depth() > 0);
            prefs.putDouble("playout.advantage", (Double) advantage.getValue());
            prefs.putBoolean("playout.toAdvantage", match.advantage() > 0);
            prefs.putBoolean("playout.evaluations", match.evaluations());
        } catch (RuntimeException e) {
            // asked again next time
        }
        return match;
    }

    private static cz.openchessdb.analysis.EngineEvaluator start(EngineConfig config, EngineMatch match) throws java.io.IOException {
        return cz.openchessdb.analysis.EngineEvaluator.start(List.of(config.path()), config.threads(), config.hashMb(), config.setup(),
                Math.round(match.seconds() * 1000));
    }

    private static cz.openchessdb.analysis.EngineGame.Player player(cz.openchessdb.analysis.EngineEvaluator engine, EngineMatch match) {
        return position -> {
            try {
                return (match.depth() > 0 ? engine.evaluate(position, 1, match.depth(), DEPTH_PATIENCE) : engine.evaluate(position, 1)).get(0);
            } finally {
                engine.pause(); // while the other one thinks
            }
        };
    }

    /**
     * Two engines play the position on the board out: asks which and how, then lets them move in
     * turn, every move going into the game and onto the board as it is played, until the game is
     * over or the user stops it. At the end of a line the moves go on with it; elsewhere they are
     * a variation.
     */
    void playOut() {
        if (current.board().legalMoves(new int[cz.openchessdb.db.chess.Board.MAX_MOVES]) == 0) {
            JOptionPane.showMessageDialog(window(), t("playout.over"), t("action.playout"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        EngineMatch match = askEngineMatch();
        if (match == null) {
            return;
        }
        stopAutoplay();
        JDialog dialog = new JDialog(window(), t("action.playout"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JLabel who = new JLabel(t("playout.who", match.white().name(), match.black().name(), match.pace()));
        JLabel state = new JLabel(t("annotate.starting", match.white().name()));
        JButton stop = new JButton(t("playout.stop"));
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        content.add(who, BorderLayout.NORTH);
        content.add(state, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        buttons.add(stop);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.pack();
        dialog.setSize(Math.max(420, dialog.getWidth()), dialog.getHeight());
        // in the lower right corner of the window, off the board: the game is there to be watched
        java.awt.Rectangle w = window().getBounds();
        dialog.setLocation(w.x + w.width - dialog.getWidth() - 24, w.y + w.height - dialog.getHeight() - 48);
        dialog.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);

        MoveNode from = current;
        Object[] outcome = new Object[1]; // how it ended, or what went wrong
        boolean[] stopped = {false};
        int[] winning = {0, 0}; // for whom the last move's engine saw the game decided: 1 White, -1 Black; and the same of the move before
        Thread worker = new Thread(() -> {
            Object result;
            try (cz.openchessdb.analysis.EngineEvaluator white = start(match.white(), match);
                    cz.openchessdb.analysis.EngineEvaluator black = start(match.black(), match)) {
                result = cz.openchessdb.analysis.EngineGame.play(from.board(), player(white, match), player(black, match), (move, line) -> {
                    try {
                        SwingUtilities.invokeAndWait(() -> {
                            enginePlayed(move);
                            if (match.evaluations()) {
                                engineEvaluated(score(line, current.white()), line.depth());
                            }
                            state.setText(t("playout.move", current.moveNumber() + (current.white() ? ". " : "... ")
                                    + Texts.sanInLetters(current.san()), line.depth(), score(line, current.white())));
                        });
                    } catch (InterruptedException | java.lang.reflect.InvocationTargetException e) {
                        if (e instanceof InterruptedException) {
                            Thread.currentThread().interrupt();
                        }
                        return false;
                    }
                    if (match.advantage() > 0) {
                        // decided when both engines say so, one after the other: one of them alone may be seeing things
                        winning[1] = winning[0];
                        winning[0] = cz.openchessdb.analysis.EngineGame.decided(line, match.advantage()) * (current.white() ? 1 : -1);
                        if (winning[0] != 0 && winning[0] == winning[1]) {
                            return false;
                        }
                    }
                    return !stopped[0];
                }, LONGEST_PLAYOUT);
                if (result == cz.openchessdb.analysis.EngineGame.End.STOPPED && !stopped[0] && winning[0] != 0 && winning[0] == winning[1]) {
                    result = winning[0] > 0 ? cz.openchessdb.analysis.EngineGame.End.WHITE_WINNING
                            : cz.openchessdb.analysis.EngineGame.End.BLACK_WINNING;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                result = cz.openchessdb.analysis.EngineGame.End.STOPPED;
            } catch (Throwable e) { // whatever it is, the dialog has to close
                result = stopped[0] ? cz.openchessdb.analysis.EngineGame.End.STOPPED : e;
            }
            Object found = result;
            SwingUtilities.invokeLater(() -> {
                outcome[0] = found;
                dialog.dispose();
            });
        }, "engine game");
        worker.setDaemon(true);
        Runnable halt = () -> {
            stopped[0] = true;
            worker.interrupt();
        };
        stop.addActionListener(e -> halt.run());
        dialog.getRootPane().registerKeyboardAction(e -> halt.run(), javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
                javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                halt.run();
            }
        });
        worker.start();
        dialog.setVisible(true); // until the engines are done, or stopped

        enginesDone(from, outcome[0] instanceof cz.openchessdb.analysis.EngineGame.End end ? end : cz.openchessdb.analysis.EngineGame.End.STOPPED,
                match.white().name(), match.black().name(), match.pace());
        if (outcome[0] instanceof Throwable e) {
            error(t("playout.failed"), e);
        }
    }

    /** The engine's evaluation as White sees it, for a move that was just played by the side given. */
    private static String score(cz.openchessdb.engine.EngineLine line, boolean byWhite) {
        int sign = byWhite ? 1 : -1;
        if (line.mate() != null) {
            return (line.mate() * sign > 0 ? "+" : "-") + "M" + Math.abs(line.mate());
        }
        return line.cp() == null ? "" : String.format(java.util.Locale.ROOT, "%+.2f", line.cp() * sign / 100.0);
    }

    /** A move of an engine that plays the position out: into the game, onto the board, and heard. */
    void enginePlayed(int move) {
        current = tree.play(current, move);
        dirty = true;
        Sounds.play(Sounds.of(current.san()));
        showGame();
    }

    /** Writes to the move an engine just played what it thought of it: the evaluation as White sees it, and the depth, like "+0.35/20". */
    void engineEvaluated(String score, int depth) {
        if (!score.isEmpty()) {
            // a move that was in the game already keeps what was written to it
            String note = score + "/" + depth, had = current.commentText();
            tree.setComments(current, current.commentBefore(), had == null || had.isBlank() ? note : had + " " + note);
            showGame();
        }
    }

    /**
     * The engines have played, or were stopped: the last move says who played and how it ended,
     * and all their moves are one change to the game, taken back in one step.
     */
    void enginesDone(MoveNode from, cz.openchessdb.analysis.EngineGame.End end, String white, String black, String pace) {
        if (current == from) {
            return; // not a move was played
        }
        String how = switch (end) {
            case MATE -> t("playout.end.mate");
            case STALEMATE -> t("playout.end.stalemate");
            case REPETITION -> t("playout.end.repetition");
            case FIFTY_MOVES -> t("playout.end.fifty");
            case MATERIAL -> t("playout.end.material");
            case LENGTH -> t("playout.end.length");
            case STOPPED -> t("playout.end.stopped");
            case WHITE_WINNING -> t("playout.end.white");
            case BLACK_WINNING -> t("playout.end.black");
        };
        String note = t("playout.note", white, black, pace, how);
        tree.setComments(current, current.commentBefore(), current.commentText() == null ? note : current.commentText() + " " + note);
        changed();
        host.status(t("playout.done", how));
    }

    // --- kibitzers ---

    /** Opens one more kibitzer and starts it; asks which engine if several are set up, and for one if none is. */
    void addKibitzer() {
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
    void toggleKibitzers() {
        if (kibitzers.kibitzers().isEmpty()) {
            addKibitzer();
        } else {
            kibitzers.setAllRunning(!kibitzers.anyRunning());
        }
    }

    /** The user moved the divider above the kibitzers: they are as high from now on, here and in the other games. */
    void kibitzersResized() {
        kibitzers.userGave(analysis.getHeight() - analysis.getDividerLocation() - analysis.getDividerSize());
        kibitzers.setPreferredSize(new Dimension(560, kibitzers.wantedHeight()));
    }

    /** Gives the kibitzers the room they want - as high as the user made them, if they did - of the height they share with the notation. */
    void fitKibitzers() {
        if (analysis == null) {
            return; // the kibitzers of a multiboard have their room there
        }
        int height = analysis.getHeight();
        if (height > 0) {
            analysis.setDividerLocation(height - kibitzers.roomIn(height) - analysis.getDividerSize());
        }
        kibitzers.setPreferredSize(new Dimension(560, kibitzers.wantedHeight()));
    }

    /** Turns the board around: Black's side at the bottom, or White's again. */
    void flipBoard() {
        board.setFlipped(!board.isFlipped());
        if (multiboard != null) {
            multiboard.positionChanged(); // the bar beside the board turns with it
        }
        host.positionShown(GamePane.this); // a lesson shows the board the way its trainer has it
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
            Sounds.play(Sounds.of(current.san())); // a step through the game is heard; a jump is not
        }
    }

    /** Whether the game goes on from here in more than one way: a main move and alternatives to it. */
    boolean branches() {
        return current.children().size() > 1;
    }

    /**
     * A move on as the user asks for it with the key or the button: where the game branches, a
     * window asks which line to go on with, the main one picked out; elsewhere as {@link #goForwardOrPlay}.
     */
    void goForwardAsking() {
        if (!branches()) {
            goForwardOrPlay();
            return;
        }
        stopAutoplay(); // the user steps in: a game that plays by itself does not go on behind the question
        MoveNode way = variationChooser.apply(current.children());
        if (way != null) {
            select(way);
            Sounds.play(Sounds.of(current.san()));
        }
    }

    /** What asks which of the lines to go on with; null if the user gave up. The window, unless a test puts something in its place. */
    java.util.function.Function<List<MoveNode>, MoveNode> variationChooser = this::chooseVariation;

    /** How many half-moves of a line the window that asks for one shows. */
    private static final int LINE_SHOWN = 6;

    /** A line as the window that asks for one names it: its first moves, numbered, like "12. Nf3 d5 13. c4". */
    static String lineLabel(MoveNode first) {
        StringBuilder text = new StringBuilder();
        MoveNode move = first;
        for (int i = 0; i < LINE_SHOWN && move != null; i++, move = move.next()) {
            if (move.white()) {
                text.append(move.moveNumber()).append(". ");
            } else if (i == 0) {
                text.append(move.moveNumber()).append("... ");
            }
            text.append(Texts.san(move.san())).append(' ');
        }
        return text.toString().trim() + (move != null ? " \u2026" : "");
    }

    /**
     * Asks which of the lines to go on with: a list, the main line picked out. Up and Down pick,
     * Enter, the arrow to the right or a click take, Escape or the arrow to the left give up.
     */
    private MoveNode chooseVariation(List<MoveNode> lines) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return lines.get(0);
        }
        javax.swing.JDialog dialog = new javax.swing.JDialog(window(), t("variation.choose"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        javax.swing.DefaultListModel<String> model = new javax.swing.DefaultListModel<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lineLabel(lines.get(i));
            model.addElement(Figurines.cell(i == 0 ? t("variation.main", line) : line));
        }
        javax.swing.JList<String> list = new javax.swing.JList<>(model);
        list.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        list.setSelectedIndex(0);
        list.setVisibleRowCount(Math.min(12, lines.size()));
        list.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        MoveNode[] chosen = new MoveNode[1];
        Runnable take = () -> {
            if (list.getSelectedIndex() >= 0) {
                chosen[0] = lines.get(list.getSelectedIndex());
            }
            dialog.dispose();
        };
        javax.swing.InputMap keys = list.getInputMap(javax.swing.JComponent.WHEN_FOCUSED);
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ENTER, 0), "take");
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_RIGHT, 0), "take");
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), "leave");
        keys.put(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_LEFT, 0), "leave");
        list.getActionMap().put("take", new javax.swing.AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                take.run();
            }
        });
        list.getActionMap().put("leave", new javax.swing.AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                dialog.dispose();
            }
        });
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                int row = list.locationToIndex(e.getPoint());
                if (SwingUtilities.isLeftMouseButton(e) && row >= 0 && list.getCellBounds(row, row).contains(e.getPoint())) {
                    list.setSelectedIndex(row);
                    take.run();
                }
            }
        });
        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        content.add(new JLabel(t("variation.hint")), BorderLayout.NORTH);
        content.add(new JScrollPane(list), BorderLayout.CENTER);
        dialog.setContentPane(content);
        dialog.pack();
        dialog.setSize(Math.max(dialog.getWidth(), 360), dialog.getHeight());
        // beside the board rather than over it: the position is what the lines are chosen by
        try {
            java.awt.Point at = gameTabs.getLocationOnScreen();
            dialog.setLocation(at.x + 24, at.y + 60);
        } catch (java.awt.IllegalComponentStateException e) {
            dialog.setLocationRelativeTo(window());
        }
        list.requestFocusInWindow();
        dialog.setVisible(true);
        return chosen[0];
    }

    /**
     * A move on, as the arrow to the right asks for it: the next move of the game - or, at the end
     * of its line, while the opening tree or an opening book is showing, the move picked out there
     * is played. Only the key does that: the wheel and the button stop at the end of the game.
     */
    void goForwardOrPlay() {
        if (current.next() != null) {
            goForward();
        } else if (gameTabs.getSelectedComponent() instanceof OpeningTreePanel tree && tree.pickedMove() != null) {
            playTreeMove(tree.pickedMove());
        } else if (gameTabs.getSelectedComponent() == reference && reference.pickedMove() != null) {
            playTreeMove(reference.pickedMove()); // the main database is a tree of its own
        } else {
            // none among the tabs: a tree in a pane of its own, the one nearest to the tabs first
            for (java.awt.Component pane : apartInRow()) {
                String picked = pane instanceof OpeningTreePanel tree ? tree.pickedMove() : pane == reference ? reference.pickedMove() : null;
                if (picked != null) {
                    playTreeMove(picked);
                    return;
                }
            }
        }
    }

    void goToEnd() {
        MoveNode n = current;
        while (n.next() != null) {
            n = n.next();
        }
        select(n);
    }

    /** Switches to the alternative listed before the current move (towards the main move). */
    void previousVariation() {
        switchVariation(-1);
    }

    /** Switches to the next alternative to the current move, i.e. into the next variation. */
    void nextVariation() {
        switchVariation(1);
    }

    void switchVariation(int step) {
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
    void removeComments() {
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
    void annotateGame() {
        if (tree.root().next() == null) {
            JOptionPane.showMessageDialog(window(), t("annotate.noMoves"), t("action.annotate"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Annotator.Line line = Annotator.mainLine(tree);
        Annotation how = askAnnotation(window(), move -> line.boards().size() - Annotator.fromPly(line, move));
        if (how == null) {
            return;
        }
        EngineConfig config = how.config();
        double perMove = how.perMove();
        Annotator.Show show = how.show();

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
                result = MainView.annotations(line, List.of(config.path()), config.threads(), config.hashMb(), config.setup(), Math.round(perMove * 1000),
                        how.white(), how.black(), show, how.fromMove(), (done, of) -> SwingUtilities.invokeLater(() -> {
                            bar.setMaximum(of); // fewer than the game has, when it is looked at from a later move on
                            bar.setValue(done);
                            state.setText(t("annotate.progress", done, of));
                        }));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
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
            annotated(result, how.clear());
        } else if (outcome[0] instanceof Throwable e) {
            error(t("annotate.failed"), e);
        }
    }

    /** How a game, or several, are to be commented by an engine: what the user chose in the dialog. */
    record Annotation(EngineConfig config, double perMove, boolean white, boolean black, Annotator.Show show, boolean clear, int fromMove) {}

    /**
     * Asks which engine is to comment and how; null if the user gave up, or has no engine.
     *
     * @param positions how many positions there are to look at from a move number on; null for several games
     */
    static Annotation askAnnotation(java.awt.Window window, java.util.function.IntUnaryOperator positions) {
        List<EngineConfig> engines = EngineList.load();
        if (engines.isEmpty()) {
            JOptionPane.showMessageDialog(window, t("engines.none"), t("action.annotate"), JOptionPane.INFORMATION_MESSAGE);
            EngineDialog.show(window);
            engines = EngineList.load();
            if (engines.isEmpty()) {
                return null;
            }
        }
        JComboBox<EngineConfig> engine = new JComboBox<>(engines.toArray(EngineConfig[]::new));
        javax.swing.JSpinner seconds = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(annotationSeconds(), 0.1, 120.0, 0.5));
        javax.swing.JCheckBox white = new javax.swing.JCheckBox(t("annotate.white"), true);
        javax.swing.JCheckBox black = new javax.swing.JCheckBox(t("annotate.black"), true);
        javax.swing.JCheckBox clear = new javax.swing.JCheckBox(t("annotate.clear"));
        javax.swing.JSpinner from = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(1, 1, 500, 1));
        // what of the engine's findings goes into the game; remembered from the last time
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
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
        JLabel takes = new JLabel(" ");
        // of several games the time cannot be said before they are read
        Runnable estimate = () -> takes.setText(positions == null ? t("annotate.takesEach") : t("annotate.takes",
                Math.max(1, Math.round(positions.applyAsInt((Integer) from.getValue()) * (Double) seconds.getValue() / 60))));
        seconds.addChangeListener(e -> estimate.run());
        from.addChangeListener(e -> estimate.run());
        estimate.run();
        JPanel since = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        since.add(new JLabel(t("annotate.from")));
        since.add(from);
        JPanel time = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        time.add(new JLabel(t("annotate.seconds")));
        time.add(seconds);
        JPanel which = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 6, 0));
        which.add(new JLabel(t("annotate.engine")));
        which.add(engine);
        JPanel p = new JPanel();
        p.setLayout(new javax.swing.BoxLayout(p, javax.swing.BoxLayout.Y_AXIS));
        for (javax.swing.JComponent c : new javax.swing.JComponent[] {which, time, since, takes, white, black, write, symbols, words, scores,
                variations, clear}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
            p.add(javax.swing.Box.createVerticalStrut(6));
        }
        if (JOptionPane.showConfirmDialog(window, p, t("action.annotate"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                != JOptionPane.OK_OPTION || !(white.isSelected() || black.isSelected())) {
            return null;
        }
        typed(seconds, from);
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
        return new Annotation(config, perMove, white.isSelected(), black.isSelected(), show, clear.isSelected(), (Integer) from.getValue());
    }

    static double annotationSeconds() {
        try {
            double seconds = java.util.prefs.Preferences.userRoot().node("cz/openchessdb").getDouble("annotate.seconds", 1.0);
            return seconds >= 0.1 && seconds <= 120 ? seconds : 1.0;
        } catch (RuntimeException e) {
            return 1.0;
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
        host.status(t("annotate.done", result.notes().size()));
    }

    void editComment(MoveNode node) {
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
    List<JMenuItem> evaluationItems(MoveNode node) {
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

    void editGameData() {
        if (GameDataDialog.edit(window(), tree.tags())) {
            changed();
        }
    }

    void newGame() {
        startGame(GameTree.newGame());
    }

    /** Begins a new game - beside this one, which stays as it is: in a tab of its own, or as another board of its multiboard. */
    void startGame(GameTree game) {
        host.newGame(this, game);
    }

    /** What the New game button offers: a standard game, a Chess960 game or a game from any position. */
    JPopupMenu newGameMenu() {
        JPopupMenu menu = new JPopupMenu();
        menu.add(item(t("menu.newGame.standard"), this::newGame));
        menu.add(item(t("menu.newGame.chess960"), () -> {
            Integer number = Chess960Dialog.ask(window());
            if (number != null) {
                startGame(GameTree.newGame(cz.openchessdb.db.chess.Chess960.start(number), true));
            }
        }));
        menu.add(item(t("menu.newGame.position"), () -> {
            String fen = PositionSearchDialog.ask(window(), current.board(), t("newGame.start"), t("newGame.position.title"));
            if (fen != null) {
                startGame(GameTree.newGame(cz.openchessdb.db.chess.Board.fromFen(fen), false));
            }
        }));
        return menu;
    }

    void setGame(GameTree newTree, int id, DatabaseTab from) {
        if (!autoStep) {
            stopAutoplay();
        }
        loaded++;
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

    /**
     * Takes a game over from another pane as it is there: the move it is at, its changes that are
     * not saved and what can be taken back. The other pane is not to be used any more.
     */
    void takeOver(GamePane from) {
        loaded++;
        gameTab = from.gameTab;
        tree = from.tree;
        current = from.current;
        gameId = from.gameId;
        dirty = from.dirty;
        undone.clear();
        undone.addAll(from.undone);
        redone.clear();
        redone.addAll(from.redone);
        last = from.last;
        steps = from.steps;
        savedStep = from.savedStep;
        board.setFlipped(from.board.isFlipped());
        showGame();
    }

    /** Asks what to do with unsaved changes; false means "stay here". */
    public boolean confirmLeavingGame() {
        if (!dirty) {
            return true;
        }
        int answer = JOptionPane.showConfirmDialog(window(), t("unsaved"), "OpenChessDB",
                JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (answer == JOptionPane.YES_OPTION) {
            return host.save(this);
        }
        return answer == JOptionPane.NO_OPTION;
    }
}

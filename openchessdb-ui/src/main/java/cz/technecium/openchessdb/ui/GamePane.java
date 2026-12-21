package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Texts;
import cz.technecium.openchessdb.Theme;
import cz.technecium.openchessdb.analysis.Annotator;
import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.engine.EngineConfig;
import cz.technecium.openchessdb.engine.EngineList;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import cz.technecium.openchessdb.ui.MainView.SaveState;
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
    private final JTabbedPane gameTabs = new JTabbedPane();
    final OpeningTreePanel openingTree;
    /** The tab of the endgame tablebase; it is among the tabs only while the tables know the position on the board. */
    final OpeningTreePanel tablebase;
    /** The tabs of the opening books the user added, by their files; see {@link Books}. */
    private final java.util.Map<java.nio.file.Path, OpeningTreePanel> bookTabs = new java.util.LinkedHashMap<>();
    /** Told by {@link Books} when a book is added or removed; a field, for the list holds it weakly. */
    private final Runnable booksChanged = () -> SwingUtilities.invokeLater(this::showBooks);
    /** The user was looking at the tablebase when its tab went away: it is shown again when it comes back. */
    private boolean tablebaseWanted;
    /** Set while the tabs beside the board are changed by the program rather than by the user. */
    private boolean arrangingTabs;
    /** The kibitzers of the game; the games of a multiboard share those of their tab. */
    final KibitzerArea kibitzers;
    /** The tab of several boards this game is one of, or null for a game with a tab or a window of its own. */
    final MultiBoard multiboard;

    private JSplitPane analysis;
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
        if (multiboard == null) {
            kibitzers.setMinimumSize(new Dimension(0, 0));
            kibitzers.onCountChange(this::fitKibitzers);
            kibitzers.onLine(this::addEngineLine);
        }
        gameTabs.addTab(t("tab.notation"), notationScroll);
        gameTabs.addTab(t("tab.tree"), null, openingTree, t("tab.tree.tip"));
        gameTabs.setFocusable(false);
        gameTabs.addChangeListener(e -> {
            activateTrees(showing);
            if (!arrangingTabs) {
                tablebaseWanted = false; // the user chose a tab
            }
        });
        tablebase.onMove(this::playTreeMove);
        openingTree.onMove(this::playTreeMove);
        openingTree.onGame(this::openMasterGame);
        openingTree.onCopy(ids -> masterGames(ids, pgn -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(pgn), null);
            host.status(t("copy.done", ids.size()));
        }));
        openingTree.copyTargets(() -> host.masterGameTargets(this));
        // a right click on the tabs: an opening book is added as a tab of its own, and removed on its tab
        gameTabs.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                popup(e);
            }

            private void popup(java.awt.event.MouseEvent e) {
                int tab = gameTabs.indexAtLocation(e.getX(), e.getY());
                if (e.isPopupTrigger() && tab >= 0) {
                    tabMenu(tab).show(gameTabs, e.getX(), e.getY());
                }
            }
        });
        Books.shared().listen(booksChanged);
        showBooks();
        gameArea.add(headerPanel, BorderLayout.NORTH);
        gameArea.setPreferredSize(new Dimension(560, 520));
        if (multiboard != null) {
            // the board is among the boards of the tab; what else shows the game is beside them while it has the focus
            gameArea.add(gameTabs, BorderLayout.CENTER);
            gameArea.add(navigation, BorderLayout.SOUTH);
            add(gameArea, BorderLayout.CENTER);
            board.putClientProperty(MultiBoard.GAME, this);
        } else {
            analysis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, gameTabs, kibitzers);
            analysis.setResizeWeight(1.0); // extra height goes to the notation
            analysis.setBorder(null);
            gameArea.add(analysis, BorderLayout.CENTER);
            JSplitPane top = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, boardArea, gameArea);
            top.setResizeWeight(0.5);
            top.setBorder(null);
            add(top, BorderLayout.CENTER);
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
        SwingUtilities.updateComponentTreeUI(openingTree.gameMenu());
        if (gameTabs.getSelectedComponent() != openingTree) {
            SwingUtilities.updateComponentTreeUI(openingTree); // the tab that is not showing
        }
        if (gameTabs.indexOfComponent(tablebase) < 0) {
            SwingUtilities.updateComponentTreeUI(tablebase); // not among the tabs now, but it will be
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
        offerTablebase(cz.technecium.openchessdb.source.Tablebase.covers(current.board().toFen()));
        host.positionShown(GamePane.this);
    }

    /**
     * Puts the tab of the endgame tablebase among the tabs beside the board, or takes it away: it
     * is there only for positions the tables know. Who was looking at it when it went gets the
     * notation, and the tablebase again as soon as it is back.
     */
    void offerTablebase(boolean offer) {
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

    /** The tree, the tablebase and the books look their position up only while their tab is the one showing. */
    private void activateTrees(boolean on) {
        java.awt.Component selected = gameTabs.getSelectedComponent();
        openingTree.setActive(on && selected == openingTree);
        tablebase.setActive(on && selected == tablebase);
        bookTabs.forEach((file, book) -> book.setActive(on && selected == book));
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
                        gameTabs.setSelectedComponent(openingTree);
                    }
                    tab.getValue().setActive(false);
                    gameTabs.remove(tab.getValue());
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
                    gameTabs.insertTab(file.getFileName().toString(), null, book, t("tab.book.tip", file),
                            gameTabs.indexOfComponent(openingTree) + 1 + bookTabs.size());
                    bookTabs.put(file, book);
                }
            }
        } finally {
            arrangingTabs = false;
        }
        activateTrees(showing);
    }

    /** The menu of a right click on a tab: adds an opening book, and on the tab of a book removes it. */
    javax.swing.JPopupMenu tabMenu(int tab) {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        menu.add(t("tab.book.add")).addActionListener(e -> chooseBook());
        bookTabs.forEach((file, book) -> {
            if (gameTabs.getComponentAt(tab) == book) {
                menu.add(t("tab.book.remove", file.getFileName())).addActionListener(e -> Books.shared().remove(file));
            }
        });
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
        gameTabs.setSelectedComponent(bookTabs.get(book));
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
        gameTabs.setSelectedComponent(tree ? openingTree : gameTabs.getComponentAt(0));
    }

    /** Plays a move picked in the opening tree, given in English notation, as if it was made on the board. */
    void playTreeMove(String san) {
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
                    host.status(null);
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

    void select(MoveNode node) {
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
        movePlayed(cz.technecium.openchessdb.db.chess.Move.NULL);
    }

    /** A move entered on the board: follow it if it is already in the game, otherwise add it. */
    void movePlayed(int move) {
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
    void addEngineLine(cz.technecium.openchessdb.db.chess.Board from, List<Integer> moves) {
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

    /** Gives the kibitzers the room they want, up to half of the height they share with the notation. */
    void fitKibitzers() {
        if (analysis == null) {
            return; // the kibitzers of a multiboard have their room there
        }
        int height = analysis.getHeight();
        if (height > 0) {
            int wanted = Math.min(kibitzers.wantedHeight(), height / 2);
            analysis.setDividerLocation(height - wanted - analysis.getDividerSize());
        }
        kibitzers.setPreferredSize(new Dimension(560, kibitzers.wantedHeight()));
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

    /**
     * A move on, as the arrow to the right asks for it: the next move of the game - or, at the end
     * of its line, while the opening tree or an opening book is showing, the move picked out there
     * is played. Only the key does that: the wheel and the button stop at the end of the game.
     */
    void goForwardOrPlay() {
        if (current.next() != null) {
            select(current.next());
        } else if (gameTabs.getSelectedComponent() instanceof OpeningTreePanel tree && tree.pickedMove() != null) {
            playTreeMove(tree.pickedMove());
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
                result = MainView.annotations(line, List.of(config.path()), config.threads(), config.hashMb(), config.setup(), Math.round(perMove * 1000),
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

    static double annotationSeconds() {
        try {
            double seconds = java.util.prefs.Preferences.userRoot().node("cz/technecium/openchessdb").getDouble("annotate.seconds", 1.0);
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

    void setGame(GameTree newTree, int id, DatabaseTab from) {
        loaded++;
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

    /**
     * Takes a game over from another pane as it is there: the move it is at, its changes that are
     * not saved and what can be taken back. The other pane is not to be used any more.
     */
    void takeOver(GamePane from) {
        loaded++;
        tablebaseWanted = false;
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

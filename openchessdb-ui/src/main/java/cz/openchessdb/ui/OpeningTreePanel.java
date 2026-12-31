package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import cz.openchessdb.db.book.BookMove;
import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.source.OpeningExplorer;
import cz.openchessdb.source.Tablebase;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

/**
 * The opening tree: for the position on the board, the moves masters played in it and how those
 * games ended, from the opening explorer of Lichess, and the best-known games with the position.
 * Made for the endgame tablebase instead, it is the tab that shows every move that can be played and how the
 * game ends after it with perfect play - once so few men are left that the tables know the position and nobody
 * may castle; before that it says that the position is not in the tables, and asks nobody.
 * It asks the server only while it is shown, and not for every position that is passed in a hurry.
 * Made for an opening book in a file the user added - see {@link Books} - it is the tab of that book:
 * the moves the book has for the position, with what it says of them, read from the disk.
 */
final class OpeningTreePanel extends JPanel {
    /** Positions looked at stay in memory: going back and forth in a game asks the server once. */
    private static final int REMEMBERED = 400;
    /** A move a book recommends, and one it warns of. */
    private static final Color RECOMMENDED = new Color(0x1B8A3A), AVOID = new Color(0xC62828);
    /** After the server asked for a pause, it is left alone for so long. */
    private static final long PAUSE_MILLIS = 60_000;

    private final JLabel title = new JLabel(" ");
    private final MoveModel moves = new MoveModel();
    private final GameModel games = new GameModel();
    private final JTable moveTable = new JTable(moves);
    private final JTable gameTable = new JTable(games);
    private final EndModel ends = new EndModel();
    private final JTable endTable = new JTable(ends);
    /** Either the tree with its games, or the tablebase. */
    private final CardLayout cards = new CardLayout();
    private final JPanel center = new JPanel(cards);
    private final Timer delay = new Timer(250, e -> ask());
    private final Map<String, Object> remembered = new LinkedHashMap<>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
            return size() > REMEMBERED;
        }
    };
    private Consumer<String> onMove = san -> {};
    private Consumer<String> onGame = id -> {};
    private Consumer<List<String>> onCopy = ids -> {};
    private java.util.function.Supplier<Map<String, Consumer<List<String>>>> copyTargets = Map::of;
    /** The menu on a right click among the games. */
    private final javax.swing.JPopupMenu gameMenu = new javax.swing.JPopupMenu();
    private final javax.swing.JMenu copyTo = new javax.swing.JMenu(t("list.copyTo"));
    private boolean active;
    private Board board;
    /** The move the game goes on with from the position, or null. */
    private String next;
    /** The position the tables show or are waiting for, as {@link #key}. */
    private String shown;
    /** Counts the requests, so that an answer for a position that was left is dropped. */
    private int asked;
    private boolean loading;
    /** Until when the server is left alone, in its only element: the panels of one window share it, each kind its own. */
    private final long[] pause;
    /** Whether this is the tab of the endgame tablebase rather than the one of the opening tree. */
    private final boolean tablebase;
    /** The opening book this tab shows instead of Lichess, or null. */
    private final Path book;

    /** What a book has for a position: the moves as the tables show them, and as the book has them. */
    private record BookAnswer(OpeningExplorer.Position position, List<BookMove> moves) {}

    OpeningTreePanel() {
        this(false);
    }

    /** @param tablebase true for the tab of the endgame tablebase, false for the opening tree */
    OpeningTreePanel(boolean tablebase) {
        this(tablebase, new long[1]);
    }

    /** @param pause until when the server is left alone, shared by the panels that ask the same server */
    OpeningTreePanel(boolean tablebase, long[] pause) {
        this(tablebase, pause, null);
    }

    /** The tab of an opening book in a file. */
    OpeningTreePanel(Path book) {
        this(false, new long[1], book);
    }

    private OpeningTreePanel(boolean tablebase, long[] pause, Path book) {
        super(new BorderLayout());
        this.tablebase = tablebase;
        this.book = book;
        this.pause = pause;
        delay.setRepeats(false);
        title.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        for (JTable table : new JTable[] {moveTable, gameTable, endTable}) {
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setFillsViewportHeight(true);
            table.setShowGrid(false);
            table.getTableHeader().setReorderingAllowed(false);
        }
        moveTable.setRowHeight(moveTable.getRowHeight() + 4);
        // the moves: in the font of the figurines while those are on
        DefaultTableCellRenderer move = new DefaultTableCellRenderer() {
            @Override
            public java.awt.Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
                java.awt.Component c = super.getTableCellRendererComponent(table, Figurines.cell(String.valueOf(value)), selected, focus, row, column);
                c.setFont(Figurines.forMoves(table.getFont()));
                return c;
            }
        };
        moveTable.getColumnModel().getColumn(0).setCellRenderer(move);
        endTable.getColumnModel().getColumn(0).setCellRenderer(move);
        moveTable.getColumnModel().getColumn(2).setCellRenderer(new ResultBar());
        DefaultTableCellRenderer right = new DefaultTableCellRenderer();
        right.setHorizontalAlignment(JLabel.RIGHT);
        moveTable.getColumnModel().getColumn(1).setCellRenderer(right);
        moveTable.getColumnModel().getColumn(3).setCellRenderer(right);
        int[] moveWidths = {70, 90, 260, 60};
        for (int i = 0; i < moveWidths.length; i++) {
            moveTable.getColumnModel().getColumn(i).setPreferredWidth(moveWidths[i]);
        }
        int[] gameWidths = {170, 50, 170, 50, 60, 50};
        for (int i = 0; i < gameWidths.length; i++) {
            gameTable.getColumnModel().getColumn(i).setPreferredWidth(gameWidths[i]);
        }
        endTable.setRowHeight(endTable.getRowHeight() + 4);
        endTable.getColumnModel().getColumn(1).setCellRenderer(new OutcomeText());
        endTable.getColumnModel().getColumn(2).setCellRenderer(right);
        endTable.getColumnModel().getColumn(3).setCellRenderer(right);
        int[] endWidths = {70, 330, 70, 50};
        for (int i = 0; i < endWidths.length; i++) {
            endTable.getColumnModel().getColumn(i).setPreferredWidth(endWidths[i]);
        }
        endTable.setToolTipText(t("tb.moves.tip"));
        endTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = endTable.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0) {
                    onMove.accept(ends.list.get(row).san());
                }
            }
        });
        moveTable.setToolTipText(t("tree.moves.tip"));
        gameTable.setToolTipText(t("tree.games.tip"));
        moveTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = moveTable.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0) {
                    onMove.accept(moves.list.get(row).san());
                }
            }
        });
        // several games can be selected, to copy them (Ctrl+C) or to put them into a database (the menu)
        gameTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        gameTable.getActionMap().put("copy", new javax.swing.AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                copySelected();
            }
        });
        gameMenu.add(t("list.copy")).addActionListener(e -> copySelected());
        gameMenu.add(copyTo);
        gameTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = gameTable.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && row >= 0 && e.getButton() == MouseEvent.BUTTON1) {
                    onGame.accept(games.list.get(row).id());
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }

            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int row = gameTable.rowAtPoint(e.getPoint());
                if (row >= 0 && !gameTable.isRowSelected(row)) {
                    gameTable.setRowSelectionInterval(row, row);
                }
                fillCopyTo();
                gameMenu.show(gameTable, e.getX(), e.getY());
            }
        });
        if (!tablebase) {
            // a book marks moves: the ones it recommends green, the ones it warns of red
            moveTable.getColumnModel().getColumn(0).setCellRenderer(new DefaultTableCellRenderer() {
                private static final long serialVersionUID = 1L;

                @Override
                public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
                    Component c = super.getTableCellRendererComponent(table, Figurines.cell(String.valueOf(value)), selected, focus, row, column);
                    c.setFont(Figurines.forMoves(table.getFont()));
                    BookMove.Mark mark = moves.mark(row);
                    if (!selected) {
                        c.setForeground(mark == BookMove.Mark.RECOMMENDED ? RECOMMENDED : mark == BookMove.Mark.AVOID ? AVOID : table.getForeground());
                    }
                    return c;
                }
            });
        }
        add(title, BorderLayout.NORTH);
        if (book != null) {
            center.add(scroll(moveTable), "tree"); // a book has no games to list below its moves
        } else {
            JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll(moveTable), scroll(gameTable));
            split.setResizeWeight(0.6);
            split.setBorder(null);
            center.add(split, "tree");
        }
        center.add(scroll(endTable), "end");
        add(center, BorderLayout.CENTER);
        cards.show(center, tablebase ? "end" : "tree");
    }

    private static JScrollPane scroll(JTable table) {
        JScrollPane pane = new JScrollPane(table);
        pane.setBorder(BorderFactory.createEmptyBorder());
        return pane;
    }

    /** Called with a move in English notation when the user picks it in the tree. */
    void onMove(Consumer<String> handler) {
        this.onMove = handler;
    }

    /** Called with the server's names of the selected games when the user asks to copy them. */
    void onCopy(Consumer<List<String>> handler) {
        this.onCopy = handler;
    }

    /**
     * Asked, whenever the menu of the games opens, for the databases the selected games can be put
     * into: their names and what puts the games given by the server's names there.
     */
    void copyTargets(java.util.function.Supplier<Map<String, Consumer<List<String>>>> targets) {
        this.copyTargets = targets;
    }

    /** The server's names of the games selected, in the order of the table. */
    List<String> selectedGames() {
        List<String> ids = new java.util.ArrayList<>();
        for (int row : gameTable.getSelectedRows()) {
            ids.add(games.list.get(row).id());
        }
        return ids;
    }

    private void copySelected() {
        List<String> ids = selectedGames();
        if (!ids.isEmpty()) {
            onCopy.accept(ids);
        }
    }

    /** Puts the databases on offer into the menu; without any, or without selected games, there is nothing to choose. */
    void fillCopyTo() {
        copyTo.removeAll();
        copyTargets.get().forEach((name, put) -> copyTo.add(name).addActionListener(e -> {
            List<String> ids = selectedGames();
            if (!ids.isEmpty()) {
                put.accept(ids);
            }
        }));
        copyTo.setEnabled(copyTo.getItemCount() > 0 && gameTable.getSelectedRowCount() > 0);
    }

    javax.swing.JMenu copyToMenu() {
        return copyTo;
    }

    javax.swing.JPopupMenu gameMenu() {
        return gameMenu;
    }

    /** Called with the server's name of a game when the user picks it among the games. */
    void onGame(Consumer<String> handler) {
        this.onGame = handler;
    }

    /** Tells the tree whether the user can see it: while not, no position is looked up. */
    void setActive(boolean on) {
        active = on;
        if (on) {
            look(false);
        } else {
            if (delay.isRunning() || loading) {
                // what was being looked up is not shown: it is looked up anew when the tree shows again
                shown = null;
                asked++;
                loading = false;
            }
            delay.stop();
        }
    }

    /** Leaves the server alone for a while, after it asked for a pause - also of someone else's request. */
    void pause() {
        pause[0] = System.currentTimeMillis() + PAUSE_MILLIS;
    }

    /** The position on the board changed. */
    void setPosition(Board position) {
        setPosition(position, null);
    }

    /**
     * The position on the board changed.
     *
     * @param next the move the game goes on with, in English notation, or null at the end of its line: among
     *             the moves of the tree it is the one picked out, and where the game has none the first is
     */
    void setPosition(Board position, String next) {
        this.next = next;
        board = position;
        pickMove();
        if (active) {
            look(false);
        }
    }

    /** Looks the position up at once rather than after the usual short wait; for tests. */
    void refreshNow() {
        look(true);
    }

    boolean loading() {
        return loading || delay.isRunning();
    }

    /** Picks out, among the moves shown, the one the game goes on with; without one, or if it is not among them, the first. */
    private void pickMove() {
        if (tablebase || moves.list.isEmpty()) {
            return;
        }
        int row = 0;
        for (int i = 0; i < moves.list.size(); i++) {
            row = moves.list.get(i).san().equals(next) ? i : row;
        }
        moveTable.setRowSelectionInterval(row, row);
        moveTable.scrollRectToVisible(moveTable.getCellRect(row, 0, true));
    }

    /**
     * The move picked out among those of the tree, in English notation, or null if it shows none -
     * also while it shows the moves of a position the board has left, as a tree that is not looked at does.
     */
    String pickedMove() {
        int row = moveTable.getSelectedRow();
        boolean ofThisPosition = active && board != null && key(board).equals(shown);
        return tablebase || !ofThisPosition || loading() || row < 0 || row >= moves.list.size() ? null : moves.list.get(row).san();
    }

    String titleText() {
        return title.getText();
    }

    JTable moveTable() {
        return moveTable;
    }

    JTable gameTable() {
        return gameTable;
    }

    JTable endTable() {
        return endTable;
    }

    /**
     * What tells positions apart: for the tree the FEN without its move counters. For the tablebase
     * the moves since the last capture or pawn move count too, for the fifty-move rule.
     */
    private String key(Board b) {
        String[] f = b.toFen().split(" ");
        String key = f[0] + " " + f[1] + " " + f[2] + " " + f[3];
        return tablebase ? key + " " + f[4] : key;
    }

    /** What a book has for the position, as the tables show it. */
    private static BookAnswer inBook(Path file, Board position) throws java.io.IOException {
        List<BookMove> found = position.isChess960() ? List.of() : Books.shared().book(file).moves(position);
        int[] legal = new int[Board.MAX_MOVES];
        int count = position.legalMoves(legal);
        List<OpeningExplorer.Move> list = new ArrayList<>();
        long white = 0, draws = 0, black = 0;
        for (BookMove m : found) {
            boolean results = m.games() > 0 && m.white() >= 0 && m.draws() >= 0 && m.black() >= 0;
            list.add(new OpeningExplorer.Move(San.format(position, m.move(), legal, count), results ? m.white() : 0, results ? m.draws() : 0,
                    results ? m.black() : 0, m.rating()));
            white += results ? m.white() : 0;
            draws += results ? m.draws() : 0;
            black += results ? m.black() : 0;
        }
        return new BookAnswer(new OpeningExplorer.Position(white, draws, black, "", list, List.of()), found);
    }

    private void look(boolean atOnce) {
        if (board == null) {
            return;
        }
        String key = key(board);
        if (key.equals(shown) && !atOnce) {
            return;
        }
        shown = key;
        asked++; // an answer still on its way is for another position
        loading = false;
        delay.stop();
        if (tablebase ? !Tablebase.covers(board.toFen()) : book == null && board.isChess960()) {
            fill(null, tablebase ? t("tb.unknown") : t("tree.standardOnly"));
            return;
        }
        Object known = remembered.get(key);
        if (known != null) {
            fill(known, null);
        } else if (atOnce || book != null) { // a book is on the disk: nothing to wait for

            ask();
        } else {
            // the moves and games of the position left go at once: they are not to be picked for this one
            fill(null, pause[0] > System.currentTimeMillis() ? t("tree.busy") : t("tree.loading"));
            delay.setInitialDelay(250);
            delay.restart(); // a position that is passed by within a moment is not asked for
        }
    }

    private void ask() {
        if (!active || board == null || shown == null) {
            return;
        }
        Path file = book;
        long wait = file != null ? 0 : pause[0] - System.currentTimeMillis();
        if (wait > 0) {
            fill(null, t("tree.busy"));
            delay.setInitialDelay((int) wait + 100);
            delay.restart();
            return;
        }
        delay.setInitialDelay(250);
        int request = ++asked;
        String key = shown;
        String fen = board.toFen();
        Board position = board.copy();
        loading = true;
        fill(null, file != null ? " " : t("tree.loading"));
        new SwingWorker<Object, Void>() {
            @Override
            protected Object doInBackground() throws Exception {
                if (file != null) {
                    return inBook(file, position);
                }
                return tablebase ? Tablebase.lookup(fen, AboutDialog.version()) : OpeningExplorer.lookup(fen, AboutDialog.version());
            }

            @Override
            protected void done() {
                Object position = null;
                Throwable failure = null;
                try {
                    position = get();
                    remembered.put(key, position);
                } catch (Exception e) {
                    failure = e.getCause() != null ? e.getCause() : e;
                    if (failure instanceof OpeningExplorer.BusyException) {
                        pause[0] = System.currentTimeMillis() + PAUSE_MILLIS;
                    }
                }
                if (request != asked) {
                    return;
                }
                loading = false;
                if (position != null) {
                    fill(position, null);
                } else if (failure instanceof OpeningExplorer.BusyException) {
                    fill(null, t("tree.busy"));
                    if (active) {
                        delay.setInitialDelay((int) PAUSE_MILLIS + 100); // then it is asked again
                        delay.restart();
                    } else {
                        shown = null;
                    }
                } else {
                    shown = null;
                    String why = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
                    fill(null, file != null ? t("tree.book.failed", file.getFileName(), why)
                            : failure instanceof java.net.ConnectException || failure instanceof java.net.http.HttpTimeoutException
                            ? t("tree.offline")
                            : tablebase ? t("tb.failed", why) : t("tree.failed", why));
                }
            }
        }.execute();
    }

    private void fill(Object answer, String message) {
        BookAnswer inBook = answer instanceof BookAnswer b ? b : null;
        OpeningExplorer.Position position = inBook != null ? inBook.position() : answer instanceof OpeningExplorer.Position p ? p : null;
        Tablebase.Position end = answer instanceof Tablebase.Position p ? p : null;
        boolean white = board == null || board.whiteToMove();
        moves.set(position == null ? List.of() : position.moves(), inBook == null ? null : inBook.moves());
        if (!tablebase) {
            // a book that has weights has them where the others have the number of games
            Object heading = moves.weights() ? t("tree.col.weight") : t("tree.col.games");
            if (!heading.equals(moveTable.getColumnModel().getColumn(1).getHeaderValue())) {
                moveTable.getColumnModel().getColumn(1).setHeaderValue(heading);
                moveTable.getTableHeader().repaint();
            }
        }
        games.set(position == null ? List.of() : position.games());
        ends.set(end == null ? List.of() : end.moves(), white);
        pickMove();
        if (message != null) {
            title.setText(message);
        } else if (end != null) {
            String result = end.checkmate() ? t("tb.checkmate") : end.stalemate() ? t("tb.stalemate") : outcome(end.outcome(), white);
            title.setText(result + (end.mate() > 0 && !end.checkmate() ? "   ·   " + t("tb.mate", end.mate()) : "")
                    + (end.dtz() != null && end.dtz() != 0 ? "   ·   DTZ " + Math.abs(end.dtz())
                            : end.dtc() != null && end.dtc() != 0 ? "   ·   DTC " + Math.abs(end.dtc()) : ""));
        } else if (inBook != null) {
            title.setText(position.moves().isEmpty() ? t("tree.book.none")
                    : position.total() == 0 ? t("tree.book.moves", position.moves().size()) : t("tree.book.total", position.total()));
        } else if (position.total() == 0) {
            title.setText(t("tree.none"));
        } else {
            title.setText((position.opening().isEmpty() ? "" : position.opening() + "   ·   ") + t("tree.total", position.total()));
        }
    }

    /** How the game ends, said for both sides alike: who wins. */
    private static String outcome(Tablebase.Outcome outcome, boolean whiteToMove) {
        boolean white = whiteToMove == (outcome.compareTo(Tablebase.Outcome.DRAW) < 0);
        return switch (outcome) {
            case WIN, LOSS -> white ? t("tb.white.wins") : t("tb.black.wins");
            case MAYBE_WIN, MAYBE_LOSS -> white ? t("tb.white.maybe") : t("tb.black.maybe");
            case CURSED_WIN, BLESSED_LOSS -> white ? t("tb.white.cursed") : t("tb.black.cursed");
            case DRAW -> t("tb.draw");
            case UNKNOWN -> t("tb.unknown");
        };
    }

    /** The moves of the tablebase: what each leads to. */
    private static final class EndModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private List<Tablebase.Move> list = List.of();
        private boolean white = true;
        private final String[] columns = {t("tree.col.move"), t("tree.col.result"), t("tb.col.mate"), t("tb.col.dtz")};

        void set(List<Tablebase.Move> moves, boolean whiteToMove) {
            list = moves;
            white = whiteToMove;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return list.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            Tablebase.Move m = list.get(row);
            return switch (column) {
                case 0 -> Texts.san(m.san());
                case 1 -> m.checkmate() ? t("tb.checkmate") : m.stalemate() ? t("tb.stalemate") : outcome(m.outcome(), white);
                case 2 -> m.mate() > 0 ? String.valueOf(m.mate()) : "";
                // the tables of eight men count to the next capture or promotion instead
                default -> m.dtz() != null && m.dtz() != 0 ? String.valueOf(Math.abs(m.dtz()))
                        : m.dtc() != null && m.dtc() != 0 ? "DTC " + Math.abs(m.dtc()) : "";
            };
        }
    }

    /** Writes what a move leads to in green where it wins for the one who plays it, in red where it loses. */
    private final class OutcomeText extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;
        private static final Color GOOD = new Color(0x2E9E5B), BAD = new Color(0xD04545);

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, selected, focus, row, column);
            if (!selected && row < ends.list.size()) {
                Tablebase.Move m = ends.list.get(row);
                setForeground(switch (m.outcome()) {
                    case WIN, MAYBE_WIN -> GOOD;
                    case LOSS, MAYBE_LOSS -> BAD;
                    default -> table.getForeground();
                });
            }
            return this;
        }
    }

    private static final class MoveModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private List<OpeningExplorer.Move> list = List.of();
        /** The moves as a book has them, in the order of {@link #list}; null for the moves of Lichess. */
        private List<BookMove> book;
        /** The sum of the weights of the moves of a book that has weights, else 0. */
        private long weight;
        private final String[] columns = {t("tree.col.move"), t("tree.col.games"), t("tree.col.results"), t("tree.col.rating")};

        void set(List<OpeningExplorer.Move> moves, List<BookMove> ofBook) {
            list = moves;
            book = ofBook;
            weight = 0;
            for (BookMove m : ofBook == null ? List.<BookMove>of() : ofBook) {
                weight += Math.max(0, m.weight());
            }
            fireTableDataChanged();
        }

        /** Whether the moves are those of a book that says how much it prefers each, rather than how often it was played. */
        boolean weights() {
            return book != null && !book.isEmpty() && book.get(0).weight() >= 0;
        }

        BookMove.Mark mark(int row) {
            return book == null || row >= book.size() ? BookMove.Mark.NONE : book.get(row).mark();
        }

        @Override
        public int getRowCount() {
            return list.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            OpeningExplorer.Move m = list.get(row);
            return switch (column) {
                case 0 -> Texts.san(m.san()) + (book == null ? "" : book.get(row).annotation());
                case 1 -> weights() ? (weight == 0 ? "" : Math.round(100.0 * Math.max(0, book.get(row).weight()) / weight) + " %")
                        : book != null && book.get(row).games() < 0 ? ""
                        : java.text.NumberFormat.getIntegerInstance(Texts.language()).format(book != null ? book.get(row).games() : m.games());
                case 2 -> m;
                default -> m.rating() > 0 ? String.valueOf(m.rating()) : "";
            };
        }
    }

    private static final class GameModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private List<OpeningExplorer.TopGame> list = List.of();
        private final String[] columns = {t("tree.col.white"), t("tree.col.elo"), t("tree.col.black"), t("tree.col.elo"),
                t("tree.col.result"), t("tree.col.year")};

        void set(List<OpeningExplorer.TopGame> games) {
            list = games;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return list.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            OpeningExplorer.TopGame g = list.get(row);
            return switch (column) {
                case 0 -> g.white();
                case 1 -> g.whiteElo() > 0 ? String.valueOf(g.whiteElo()) : "";
                case 2 -> g.black();
                case 3 -> g.blackElo() > 0 ? String.valueOf(g.blackElo()) : "";
                case 4 -> g.result();
                default -> g.year() > 0 ? String.valueOf(g.year()) : "";
            };
        }
    }

    /** Draws the results after a move as one bar: White's wins, draws, Black's wins, with their percentages. */
    private static final class ResultBar extends JComponent implements TableCellRenderer {
        private static final long serialVersionUID = 1L;
        private static final Color WHITE = new Color(0xF2F2F2), DRAW = new Color(0x9A9A9A), BLACK = new Color(0x333333);
        private OpeningExplorer.Move move;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            move = (OpeningExplorer.Move) value;
            setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            setToolTipText(move == null || move.games() == 0 ? null
                    : t("tree.results.tip", move.white(), move.draws(), move.black()));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setColor(getBackground());
            g.fillRect(0, 0, getWidth(), getHeight());
            if (move != null && move.games() > 0) {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int x = 4, y = 3, w = getWidth() - 8, h = getHeight() - 6;
                long[] parts = {move.white(), move.draws(), move.black()};
                Color[] fill = {WHITE, DRAW, BLACK};
                Color[] ink = {Color.BLACK, Color.WHITE, Color.WHITE};
                g.setFont(getFont() != null ? getFont().deriveFont(getFont().getSize2D() - 1f) : g.getFont());
                int from = 0;
                long sum = 0;
                for (int i = 0; i < 3; i++) {
                    sum += parts[i];
                    int to = (int) Math.round((double) w * sum / move.games());
                    g.setColor(fill[i]);
                    g.fillRect(x + from, y, to - from, h);
                    String percent = Math.round(100.0 * parts[i] / move.games()) + "%";
                    int textWidth = g.getFontMetrics().stringWidth(percent);
                    if (to - from > textWidth + 6) {
                        g.setColor(ink[i]);
                        g.drawString(percent, x + from + (to - from - textWidth) / 2,
                                y + (h + g.getFontMetrics().getAscent() - g.getFontMetrics().getDescent()) / 2);
                    }
                    from = to;
                }
                g.setColor(DRAW);
                g.drawRect(x, y, w - 1, h - 1);
            }
            g.dispose();
        }
    }
}

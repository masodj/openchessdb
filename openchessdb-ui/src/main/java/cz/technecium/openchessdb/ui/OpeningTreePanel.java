package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Texts;
import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.source.OpeningExplorer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
 * It asks the server only while it is shown, and not for every position that is passed in a hurry.
 */
final class OpeningTreePanel extends JPanel {
    /** Positions looked at stay in memory: going back and forth in a game asks the server once. */
    private static final int REMEMBERED = 400;
    /** After the server asked for a pause, it is left alone for so long. */
    private static final long PAUSE_MILLIS = 60_000;

    private final JLabel title = new JLabel(" ");
    private final MoveModel moves = new MoveModel();
    private final GameModel games = new GameModel();
    private final JTable moveTable = new JTable(moves);
    private final JTable gameTable = new JTable(games);
    private final Timer delay = new Timer(250, e -> ask());
    private final Map<String, OpeningExplorer.Position> remembered = new LinkedHashMap<>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, OpeningExplorer.Position> eldest) {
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
    /** The position the tables show or are waiting for, as {@link #key}. */
    private String shown;
    /** Counts the requests, so that an answer for a position that was left is dropped. */
    private int asked;
    private boolean loading;
    private long pauseUntil;

    OpeningTreePanel() {
        super(new BorderLayout());
        delay.setRepeats(false);
        title.setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        for (JTable table : new JTable[] {moveTable, gameTable}) {
            table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            table.setFillsViewportHeight(true);
            table.setShowGrid(false);
            table.getTableHeader().setReorderingAllowed(false);
        }
        moveTable.setRowHeight(moveTable.getRowHeight() + 4);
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
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, scroll(moveTable), scroll(gameTable));
        split.setResizeWeight(0.6);
        split.setBorder(null);
        add(title, BorderLayout.NORTH);
        add(split, BorderLayout.CENTER);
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
        pauseUntil = System.currentTimeMillis() + PAUSE_MILLIS;
    }

    /** The position on the board changed. */
    void setPosition(Board position) {
        board = position;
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

    String titleText() {
        return title.getText();
    }

    JTable moveTable() {
        return moveTable;
    }

    JTable gameTable() {
        return gameTable;
    }

    /** What tells positions apart for the tree: the FEN without its move counters. */
    private static String key(Board b) {
        String[] f = b.toFen().split(" ");
        return f[0] + " " + f[1] + " " + f[2] + " " + f[3];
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
        if (board.isChess960()) {
            fill(null, t("tree.standardOnly"));
            return;
        }
        OpeningExplorer.Position known = remembered.get(key);
        if (known != null) {
            fill(known, null);
        } else if (atOnce) {
            ask();
        } else {
            // the moves and games of the position left go at once: they are not to be picked for this one
            fill(null, pauseUntil > System.currentTimeMillis() ? t("tree.busy") : t("tree.loading"));
            delay.setInitialDelay(250);
            delay.restart(); // a position that is passed by within a moment is not asked for
        }
    }

    private void ask() {
        if (!active || board == null || shown == null) {
            return;
        }
        long wait = pauseUntil - System.currentTimeMillis();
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
        loading = true;
        fill(null, t("tree.loading"));
        new SwingWorker<OpeningExplorer.Position, Void>() {
            @Override
            protected OpeningExplorer.Position doInBackground() throws Exception {
                return OpeningExplorer.lookup(fen, AboutDialog.version());
            }

            @Override
            protected void done() {
                OpeningExplorer.Position position = null;
                Throwable failure = null;
                try {
                    position = get();
                    remembered.put(key, position);
                } catch (Exception e) {
                    failure = e.getCause() != null ? e.getCause() : e;
                    if (failure instanceof OpeningExplorer.BusyException) {
                        pauseUntil = System.currentTimeMillis() + PAUSE_MILLIS;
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
                    fill(null, failure instanceof java.net.ConnectException || failure instanceof java.net.http.HttpTimeoutException
                            ? t("tree.offline")
                            : t("tree.failed", failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                }
            }
        }.execute();
    }

    private void fill(OpeningExplorer.Position position, String message) {
        moves.set(position == null ? List.of() : position.moves());
        games.set(position == null ? List.of() : position.games());
        if (message != null) {
            title.setText(message);
        } else if (position.total() == 0) {
            title.setText(t("tree.none"));
        } else {
            title.setText((position.opening().isEmpty() ? "" : position.opening() + "   ·   ") + t("tree.total", position.total()));
        }
    }

    private static final class MoveModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private List<OpeningExplorer.Move> list = List.of();
        private final String[] columns = {t("tree.col.move"), t("tree.col.games"), t("tree.col.results"), t("tree.col.rating")};

        void set(List<OpeningExplorer.Move> moves) {
            list = moves;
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
            OpeningExplorer.Move m = list.get(row);
            return switch (column) {
                case 0 -> Texts.san(m.san());
                case 1 -> java.text.NumberFormat.getIntegerInstance(Texts.language()).format(m.games());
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

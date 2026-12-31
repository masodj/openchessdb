package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Texts;
import cz.openchessdb.analysis.ReferenceMoves;
import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.db.chess.Board;
import java.awt.BorderLayout;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import org.slf4j.LoggerFactory;

/**
 * The tab of the database kept for comparing: the moves its games played in the position on the
 * board, each with how often it was played, how it did, the average rating of those who played
 * it and the strongest of them. A double click plays the move. It looks the position up only
 * while it is the tab showing, and off the thread of the window: a large database takes its time.
 */
final class ReferencePanel extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final int REMEMBERED = 5000;

    /**
     * A player as the list of the strongest names them: "Carlsen M." for "Carlsen, Magnus" - whole
     * names, with commas of their own, do not read well in a list. A name without a first name stays.
     */
    static String shortName(String name) {
        int comma = name.indexOf(',');
        if (comma <= 0) {
            return name.strip();
        }
        String surname = name.substring(0, comma).strip(), first = name.substring(comma + 1).strip();
        if (first.isEmpty() || !Character.isLetter(first.codePointAt(0))) {
            return surname;
        }
        return surname + " " + new String(Character.toChars(first.codePointAt(0))) + ".";
    }
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "reference moves");
        thread.setDaemon(true);
        return thread;
    });

    private final JLabel title = new JLabel(" ");
    private final Model model = new Model();
    private final JTable table = new JTable(model);
    private final Timer delay = new Timer(200, e -> ask());
    /**
     * What was found, kept for as long as the application runs and shared by all games on show:
     * by position, for one database as it was when it was asked - see {@link ChessDatabase#changes()}.
     * A database that has changed since, or another one, empties it.
     */
    private static final class Kept {
        private final Map<String, ReferenceMoves.Answer> answers = new LinkedHashMap<>(256, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ReferenceMoves.Answer> eldest) {
                return size() > REMEMBERED;
            }
        };
        /** The last positions with where their games reached them: what the positions a move later are worked out from. */
        private final Map<String, ReferenceMoves.Answer> withGames = new LinkedHashMap<>(8, 0.75f, true) {
            private static final long serialVersionUID = 1L;

            @Override
            protected boolean removeEldestEntry(Map.Entry<String, ReferenceMoves.Answer> eldest) {
                return size() > WITH_GAMES;
            }
        };
        private ChessDatabase of;
        private long changes;

        /** Makes sure what is kept is of this database as it is now. */
        private void fit(ChessDatabase db) {
            long now;
            try {
                now = db.changes();
            } catch (RuntimeException e) {
                now = -1;
            }
            if (db != of || now != changes) {
                answers.clear();
                withGames.clear();
                of = db;
                changes = now;
            }
        }

        synchronized ReferenceMoves.Answer get(ChessDatabase db, String fen) {
            fit(db);
            return answers.get(fen);
        }

        /** @param asked the number of changes of the database when the question was asked: an answer to an older state is not kept */
        synchronized void put(ChessDatabase db, long asked, String fen, ReferenceMoves.Answer answer) {
            fit(db);
            if (asked == changes) {
                answers.put(fen, answer.light());
                withGames.put(fen, answer);
            }
        }

        /** What a position one move before the given one gives for it, or null if none is kept. */
        synchronized ReferenceMoves.Hint hint(ChessDatabase db, Board position) {
            fit(db);
            for (Map.Entry<String, ReferenceMoves.Answer> e : withGames.entrySet()) {
                try {
                    ReferenceMoves.Hint hint = ReferenceMoves.hint(Board.fromFen(e.getKey()), e.getValue().reached(), position);
                    if (hint != null) {
                        return hint;
                    }
                } catch (RuntimeException ignored) {
                    // no hint from that one
                }
            }
            return null;
        }

        synchronized int size() {
            return answers.size();
        }
    }

    private static final int WITH_GAMES = 4;
    private static final Kept KEPT = new Kept();

    /** How many positions are kept, for tests. */
    static int kept() {
        return KEPT.size();
    }

    private transient ChessDatabase db;
    private Board position;
    private boolean active;
    /** Counts the questions: an answer to one that is not the last is of no use any more. */
    private volatile int asked;
    private transient Consumer<String> onMove = san -> {};

    ReferencePanel() {
        super(new BorderLayout(0, 4));
        setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        delay.setRepeats(false);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setCellRenderer(new javax.swing.table.DefaultTableCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public java.awt.Component getTableCellRendererComponent(JTable t, Object value, boolean selected, boolean focus, int row, int column) {
                java.awt.Component c = super.getTableCellRendererComponent(t, Figurines.cell(String.valueOf(value)), selected, focus, row, column);
                c.setFont(Figurines.forMoves(t.getFont()));
                return c;
            }
        });
        int[] widths = {70, 90, 80, 60, 320};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e) && row >= 0) {
                    onMove.accept(model.moves.get(row).san());
                }
            }
        });
        add(title, BorderLayout.NORTH);
        // without a database: what the tab is for, and a button to choose one
        javax.swing.JTextArea what = new javax.swing.JTextArea(t("reference.unset"));
        what.setEditable(false);
        what.setFocusable(false);
        what.setOpaque(false);
        what.setLineWrap(true);
        what.setWrapStyleWord(true);
        what.setFont(title.getFont());
        choose.addActionListener(e -> onChoose.run());
        JPanel button = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 8));
        button.add(choose);
        JPanel unset = new JPanel(new BorderLayout());
        unset.add(what, BorderLayout.NORTH);
        unset.add(button, BorderLayout.CENTER);
        center.add(unset, "unset");
        center.add(new JScrollPane(table), "moves");
        add(center, BorderLayout.CENTER);
        title.setVisible(false);
    }

    private final javax.swing.JButton choose = new javax.swing.JButton(t("reference.choose"));
    private final java.awt.CardLayout cards = new java.awt.CardLayout();
    private final JPanel center = new JPanel(cards);
    private transient Runnable onChoose = () -> {};

    /** What lets the user choose the database, asked for with the button shown while there is none. */
    void onChoose(Runnable handler) {
        onChoose = handler;
    }

    /** The button that asks for a database: shown only while there is none. */
    javax.swing.JButton chooser() {
        return choose;
    }

    /** What plays a move that was picked, given in English notation. */
    void onMove(Consumer<String> handler) {
        onMove = handler;
    }

    /** The database to ask; what was found in another one is forgotten. */
    void setDatabase(ChessDatabase database) {
        if (db != database) {
            db = database;
            cards.show(center, database == null ? "unset" : "moves");
            title.setVisible(database != null);
            model.set(List.of(), 0);
            asked++;
            look();
        }
    }

    void setPosition(Board board) {
        setPosition(board, null);
    }

    /**
     * @param move the move the game goes on with, in English notation, or null at the end of its line: among
     *             the moves shown it is the one picked out, and where the game has none the first is
     */
    void setPosition(Board board, String move) {
        position = board == null ? null : board.copy();
        next = move;
        shownFor = null; // until the moves of this position are there
        look();
    }

    /** The move the game goes on with, see {@link #setPosition(Board, String)}. */
    private String next;
    /** The position the moves on show belong to, as a FEN; null while they are those of another. */
    private String shownFor;

    /** Picks out, among the moves shown, the one the game goes on with; without one, or if it is not among them, the first. */
    private void pickMove() {
        if (model.moves.isEmpty()) {
            return;
        }
        int row = 0;
        for (int i = 0; i < model.moves.size(); i++) {
            row = model.moves.get(i).san().equals(next) ? i : row;
        }
        table.setRowSelectionInterval(row, row);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
    }

    /** The move picked out among those shown, in English notation; null if there is none, or the moves are not those of the position on the board. */
    String pickedMove() {
        int row = table.getSelectedRow();
        boolean ofThisPosition = active && position != null && position.toFen().equals(shownFor);
        return !ofThisPosition || row < 0 || row >= model.moves.size() ? null : model.moves.get(row).san();
    }

    /** Whether the tab is the one showing: only then the position is looked up. */
    void setActive(boolean on) {
        if (on != active) {
            active = on;
            look();
        }
    }

    /** The games of the database may have changed: what is on show is looked up anew, unless it is still good. */
    void refresh() {
        shownFor = null;
        look();
    }

    JTable table() {
        return table;
    }

    String titleText() {
        return title.getText();
    }

    private void look() {
        delay.stop();
        if (!active || db == null || position == null) {
            return;
        }
        ReferenceMoves.Answer known = KEPT.get(db, position.toFen());
        if (known != null) {
            show(known);
        } else {
            title.setText(t("reference.looking"));
            delay.restart(); // not at every position of a game that is run through
        }
    }

    private void ask() {
        ChessDatabase database = db;
        Board board = position;
        if (!active || database == null || board == null) {
            return;
        }
        int question = ++asked;
        String fen = board.toFen();
        WORKER.execute(() -> {
            ReferenceMoves.Answer answer = null;
            String failed = null;
            long state = -1;
            try {
                state = database.changes();
                // a position one move after one that is kept is worked out from it: its games need not be played through
                answer = ReferenceMoves.of(database, board, Integer.MAX_VALUE, () -> asked != question, KEPT.hint(database, board));
            } catch (Exception e) { // the database was closed meanwhile, or cannot be read
                failed = e.getMessage() == null ? e.toString() : e.getMessage();
                LoggerFactory.getLogger(ReferencePanel.class).info("The reference database gave no moves: {}", e.toString());
            }
            ReferenceMoves.Answer found = answer;
            long stateAsked = state;
            String why = failed;
            SwingUtilities.invokeLater(() -> {
                if (database != db) {
                    return;
                }
                if (asked != question && found == null) {
                    return;
                }
                if (found != null) {
                    KEPT.put(database, stateAsked, fen, found);
                    if (position != null && fen.equals(position.toFen())) {
                        show(found); // only if the board is still where the question was asked
                    }
                } else if (why != null) {
                    model.set(List.of(), 0);
                    title.setText(t("reference.failed", why));
                }
            });
        });
    }

    /** Looks the position up now and waits for the answer: for tests. */
    void lookNow() throws Exception {
        delay.stop();
        long state = db.changes();
        ReferenceMoves.Answer answer = ReferenceMoves.of(db, position, Integer.MAX_VALUE, () -> false, KEPT.hint(db, position));
        KEPT.put(db, state, position.toFen(), answer);
        show(answer);
    }

    private void show(ReferenceMoves.Answer answer) {
        model.set(answer.moves(), answer.games());
        shownFor = position == null ? null : position.toFen();
        pickMove();
        title.setText(answer.moves().isEmpty() ? t("reference.none") : t("reference.games", answer.games()));
    }

    private static final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private final String[] columns = {t("tree.col.move"), t("reference.col.games"), t("reference.col.score"), t("reference.col.elo"),
                t("reference.col.best")};
        private transient List<ReferenceMoves.MoveStat> moves = List.of();
        private int total;

        void set(List<ReferenceMoves.MoveStat> list, int games) {
            moves = list;
            total = games;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return moves.size();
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
            ReferenceMoves.MoveStat m = moves.get(row);
            return switch (column) {
                case 0 -> Texts.san(m.san());
                case 1 -> java.text.NumberFormat.getIntegerInstance(Texts.language()).format(m.games())
                        + (total > 0 ? "  (" + Math.round(100.0 * m.games() / total) + " %)" : "");
                case 2 -> m.score() < 0 ? "" : Math.round(100 * m.score()) + " %";
                case 3 -> m.elo() == 0 ? "" : String.valueOf(m.elo());
                default -> String.join(", ", m.best().stream().map(ReferencePanel::shortName).toList());
            };
        }
    }
}

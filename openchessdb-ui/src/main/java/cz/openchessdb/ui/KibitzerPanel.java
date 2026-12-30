package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.db.chess.Move;
import cz.openchessdb.db.chess.San;
import cz.openchessdb.engine.EngineConfig;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.engine.UciEngine;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * A kibitzer: one chess engine (Stockfish or any other UCI engine) that analyses whatever position
 * is on the board and shows its best lines with their evaluation. Evaluations are from White's
 * point of view: +1.00 means White is a pawn better. Several of them can run side by side, see
 * {@link KibitzerArea}.
 */
public final class KibitzerPanel extends JPanel {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(KibitzerPanel.class);
    private static final int SHOWN_PLIES = 14;

    private final EngineConfig config;

    private final JToggleButton run = new JToggleButton(t("kib.analyse"));
    private final JSpinner lineCount = new JSpinner(new SpinnerNumberModel(1, 1, 5, 1));
    private final JLabel info = new JLabel(t("kib.off"));
    private final JLabel title = new JLabel();
    /** How many lines of what the engine said at its start are kept. */
    private static final int SAID_SHOWN = 12;
    private final List<String> said = new ArrayList<>();
    private final JTextPane output = new JTextPane();
    /** The font of the lines while moves are written with letters; with figurines it is the font that has them. */
    private final Font lettersFont;
    private final Timer refresh = new Timer(120, e -> render());

    private Board position = Board.start();
    private volatile String fen = position.toFen();
    private UciEngine engine;
    private volatile boolean starting;
    /** {@link #shutdown} was called: an engine that is still starting must not be taken into use. */
    private boolean closed;
    /** The engine's newest line per rank for {@link #fen}; written by the engine thread. */
    private final TreeMap<Integer, EngineLine> lines = new TreeMap<>();
    private volatile boolean changed;
    /** The lines on show, from the top: the moves of each, as far as they are shown. */
    private List<List<Integer>> shown = List.of();
    private final BiConsumer<Board, List<Integer>> onLine;

    /**
     * @param config  the engine to run
     * @param onClose called when the user closes this kibitzer; the engine is stopped by then
     * @param onLine  called when the user double-clicks a line: the position it starts from, and its moves
     */
    public KibitzerPanel(EngineConfig config, Runnable onClose, BiConsumer<Board, List<Integer>> onLine) {
        super(new BorderLayout());
        this.config = config;
        this.onLine = onLine;
        run.setToolTipText(t("kib.analyse.tip"));
        run.setFocusable(false);
        run.addActionListener(e -> setRunning(run.isSelected()));
        lineCount.setToolTipText(t("kib.lines.tip"));
        // set with its arrows only: a field that took the keyboard would keep it, and the arrow keys would no longer go through the game
        if (lineCount.getEditor() instanceof JSpinner.DefaultEditor editor) {
            editor.getTextField().setEditable(false);
            editor.getTextField().setFocusable(false);
        }
        lineCount.setFocusable(false);
        lineCount.setValue(keptLines(config.name())); // as many lines as this engine showed the last time
        lineCount.addChangeListener(e -> {
            keepLines(config.name(), (Integer) lineCount.getValue());
            if (engine != null) {
                clearLines();
                engine.setLines((Integer) lineCount.getValue());
            }
        });
        title.setText(config.name());
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setToolTipText(config.path());
        JButton close = new JButton("\u2715");
        close.setToolTipText(t("kib.close.tip"));
        close.setFocusable(false);
        close.putClientProperty("JButton.buttonType", "toolBarButton");
        close.addActionListener(e -> {
            shutdown();
            onClose.run();
        });
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 3));
        controls.add(run);
        controls.add(title);
        controls.add(new JLabel(t("kib.lines")));
        controls.add(lineCount);
        controls.add(info);
        JPanel bar = new JPanel(new BorderLayout());
        bar.add(controls, BorderLayout.CENTER);
        bar.add(close, BorderLayout.EAST);
        output.setEditable(false);
        output.setFocusable(false);
        output.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        lettersFont = output.getFont().deriveFont(Font.PLAIN);
        output.setFont(lettersFont);
        output.setToolTipText(t("kib.line.tip"));
        output.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    addLine(lineAt(output.viewToModel2D(e.getPoint())));
                }
            }
        });
        JScrollPane scroll = new JScrollPane(output);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(bar, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        setBorder(cz.openchessdb.Theme.topLine());
    }

    /** The position to analyse from now on. */
    public void setPosition(Board board) {
        if (board.toFen().equals(fen)) {
            return; // the same position, say after a line was added to the game: what the engine found stays
        }
        position = board;
        shown = List.of();
        synchronized (lines) { // together, so that the engine thread cannot slip in a line of the old position
            fen = board.toFen();
            lines.clear();
            changed = false;
        }
        if (engine == null) {
            return;
        }
        if (run.isSelected()) {
            analyseCurrent();
        } else {
            output.setText(""); // paused: the lines on show belong to the position that was left
        }
    }

    public boolean isRunning() {
        return run.isSelected();
    }

    /** The engine this kibitzer runs. */
    /** Under what the number of lines of the engine of the name is kept: names can be longer than a key may be. */
    private static String linesKey(String engine) {
        return "kibitzer.lines." + Integer.toHexString(engine.hashCode());
    }

    /** How many lines the engine of the name showed the last time; one if it never showed any. */
    static int keptLines(String engine) {
        try {
            return Math.max(1, Math.min(5, java.util.prefs.Preferences.userRoot().node("cz/openchessdb").getInt(linesKey(engine), 1)));
        } catch (RuntimeException e) {
            return 1;
        }
    }

    private static void keepLines(String engine, int lines) {
        try {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").putInt(linesKey(engine), lines);
        } catch (RuntimeException e) {
            // kept for this session only
        }
    }

    /** How many lines the kibitzer shows. */
    int lines() {
        return (Integer) lineCount.getValue();
    }

    /** As the user sets it with the arrows of the field. */
    void setLines(int lines) {
        lineCount.setValue(lines);
    }

    public EngineConfig config() {
        return config;
    }

    /** Switches the analysis on or off, starting the engine if necessary. */
    public void setRunning(boolean on) {
        run.setSelected(on);
        if (!on) {
            if (engine != null) {
                engine.analyse(null);
            }
            refresh.stop();
            info.setText(engine == null ? t("kib.off") : t("kib.paused"));
            return;
        }
        if (engine != null) {
            analyseCurrent();
            return;
        }
        startEngine(List.of(config.path()));
    }

    /** Starts the engine program in the background and begins to analyse once it has answered. */
    void startEngine(List<String> command) {
        if (starting) {
            return;
        }
        starting = true;
        said.clear();
        run.setSelected(true);
        info.setText(t("kib.starting"));
        Thread starter = new Thread(() -> {
            try {
                UciEngine started = UciEngine.start(command, config.threads(), config.hashMb(), config.setup(), new UciEngine.Listener() {
                    @Override
                    public void line(String forFen, EngineLine line) {
                        synchronized (lines) {
                            if (forFen.equals(fen)) {
                                lines.put(line.rank(), line);
                                changed = true;
                            }
                        }
                    }

                    @Override
                    public void died(String reason) {
                        SwingUtilities.invokeLater(() -> engineGone(reason));
                    }

                    @Override
                    public void said(String text) {
                        SwingUtilities.invokeLater(() -> {
                            if (said.size() < SAID_SHOWN) {
                                said.add(text);
                                showAbout();
                            }
                        });
                    }
                });
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    if (closed) {
                        started.close(); // the kibitzer was closed while its engine was starting
                        return;
                    }
                    engine = started;
                    LOG.info("Engine {} started: {} ({} threads, {} MB hash)", config.name(), engine.name(), config.threads(), config.hashMb());
                    showAbout();
                    engine.setLines((Integer) lineCount.getValue());
                    if (run.isSelected()) {
                        analyseCurrent();
                    } else {
                        info.setText(t("kib.paused"));
                    }
                });
            } catch (IOException | RuntimeException e) {
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    engineGone(t("kib.startFailed", String.valueOf(e.getMessage())));
                });
            }
        }, "engine-starter");
        starter.setDaemon(true);
        starter.start();
    }

    /**
     * The name the user gave the engine is on show; what the program calls itself, where it is and what it
     * said of its options when it started - the tablebases it found, for one - is a hover away.
     */
    private void showAbout() {
        StringBuilder about = new StringBuilder("<html>")
                .append(html((engine == null ? config.name() : engine.name()) + "  \u2013  " + config.path()));
        for (String line : said) {
            about.append("<br>").append(html(line));
        }
        title.setToolTipText(about.toString());
    }

    /** The tooltip of the engine's name. */
    String about() {
        return title.getToolTipText();
    }

    /** What the engine said when it started, as the tooltip of its name shows it. */
    List<String> said() {
        return List.copyOf(said);
    }

    private static String html(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void analyseCurrent() {
        refresh.start();
        if (position.legalMoves(new int[Board.MAX_MOVES]) == 0) {
            engine.analyse(null);
            output.setText(position.inCheck() ? t("kib.checkmate") : t("kib.stalemate"));
            info.setText(" ");
        } else if (UciEngine.isChess960(fen) && !engine.knowsChess960()) {
            // it would take the castling rights for nonsense and analyse another game
            engine.analyse(null);
            output.setText(t("kib.noChess960"));
            info.setText(" ");
        } else {
            output.setText("");
            info.setText(t("kib.thinking"));
            engine.analyse(fen);
        }
    }

    private void engineGone(String reason) {
        if (closed) {
            return;
        }
        LOG.warn("Engine {} ({}) is gone: {}", config.name(), config.path(), reason);
        engine = null;
        run.setSelected(false);
        refresh.stop();
        info.setText(reason);
    }

    private void stopEngine() {
        if (engine != null) {
            engine.close();
            engine = null;
        }
    }

    /** Stops the engine process; call when the application ends. */
    public void shutdown() {
        closed = true;
        refresh.stop();
        stopEngine();
    }

    private void clearLines() {
        synchronized (lines) {
            lines.clear();
        }
        changed = false;
    }

    /** Writes the lines on show again, after the way moves are written changed. */
    void rewrite() {
        synchronized (lines) {
            if (lines.isEmpty()) {
                return; // a text that is no line of an engine stays
            }
        }
        changed = true;
        render();
    }

    /** Puts the engine's newest lines on screen. Runs on a timer: engines report far faster than anyone reads. */
    private void render() {
        if (!changed || engine == null) {
            return;
        }
        changed = false;
        StringBuilder sb = new StringBuilder();
        EngineLine best = null;
        List<List<Integer>> moves = new ArrayList<>();
        synchronized (lines) {
            for (EngineLine line : lines.values()) {
                if (best == null) {
                    best = line;
                }
                List<Integer> legal = moves(position, line.moves(), SHOWN_PLIES);
                moves.add(legal);
                sb.append(score(line, position.whiteToMove())).append("   ").append(san(position, legal)).append('\n');
            }
        }
        shown = moves;
        Font font = Figurines.forMoves(lettersFont);
        if (!font.equals(output.getFont())) {
            output.setFont(font);
        }
        output.setText(sb.toString());
        Figurines.mark(output.getStyledDocument()); // a chess font of the user is for the figurines alone
        output.setCaretPosition(0);
        if (best != null) {
            info.setText(t("kib.info", best.depth(), best.nps() / 1000));
        }
    }

    /** Which of the lines on show holds the place in the text, or -1 if it is past the last. */
    private int lineAt(int offset) {
        String text = output.getText();
        if (offset < 0 || offset >= text.length()) {
            return -1;
        }
        int line = 0;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    /** Hands a line on show over to be added to the game, as a double click on it does. */
    void addLine(int index) {
        if (index >= 0 && index < shown.size() && !shown.get(index).isEmpty()) {
            onLine.accept(position, shown.get(index));
        }
    }

    /**
     * What the panel shows, for tests. Read in the event thread whoever asks: while the timer puts
     * new lines there, the text is empty for a moment, and another thread would see that.
     */
    String text() {
        return inEventThread(() -> {
            render();
            return output.getText();
        });
    }

    private static String inEventThread(java.util.function.Supplier<String> read) {
        if (SwingUtilities.isEventDispatchThread()) {
            return read.get();
        }
        String[] text = new String[1];
        try {
            SwingUtilities.invokeAndWait(() -> text[0] = read.get());
        } catch (InterruptedException | java.lang.reflect.InvocationTargetException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw new IllegalStateException(e);
        }
        return text[0];
    }

    /** Whether the engine program has been started and has not answered yet, for tests. */
    boolean starting() {
        return starting;
    }

    String infoText() {
        return inEventThread(info::getText);
    }

    /** The evaluation from White's point of view: "+0.35", "-1.20", "#3" (White mates in 3), "#-2". */
    static String score(EngineLine line, boolean whiteToMove) {
        int sign = whiteToMove ? 1 : -1;
        if (line.mate() != null) {
            return "#" + sign * line.mate();
        }
        return String.format(Locale.ROOT, "%+.2f", sign * line.cp() / 100.0);
    }

    /** An engine line in coordinate notation as moves, cut at {@code maxPlies} or at the first move that is not legal. */
    static List<Integer> moves(Board start, List<String> line, int maxPlies) {
        Board b = start.copy();
        int[] legal = new int[Board.MAX_MOVES];
        List<Integer> moves = new ArrayList<>();
        for (int i = 0; i < Math.min(line.size(), maxPlies); i++) {
            String uci = line.get(i);
            int n = b.legalMoves(legal);
            int move = -1;
            for (int k = 0; k < n; k++) {
                if (Move.uci(legal[k]).equals(uci)) {
                    move = legal[k];
                }
            }
            if (move < 0) {
                break;
            }
            moves.add(move);
            b.make(move);
        }
        return moves;
    }

    /** An engine line in coordinate notation as numbered SAN, cut at {@code maxPlies} or at the first move that is not legal. */
    static String san(Board start, List<String> line, int maxPlies) {
        return san(start, moves(start, line, maxPlies));
    }

    /** Legal moves from a position as numbered SAN. */
    static String san(Board start, List<Integer> moves) {
        Board b = start.copy();
        int[] legal = new int[Board.MAX_MOVES];
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < moves.size(); i++) {
            int move = moves.get(i), n = b.legalMoves(legal);
            if (b.whiteToMove()) {
                sb.append(b.fullmove()).append(". ");
            } else if (i == 0) {
                sb.append(b.fullmove()).append("... ");
            }
            sb.append(cz.openchessdb.Texts.san(San.format(b, move, legal, n))).append(' ');
            b.make(move);
        }
        return sb.toString().trim();
    }
}

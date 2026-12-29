package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.Theme;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSplitPane;

/**
 * Several games side by side in one tab: a small board of each, and beside the boards the notation
 * of the one game that has the focus - the one with the frame around its board. That game is the
 * one that commands act on and that the kibitzers, which all games of the tab share, think about.
 */
final class MultiBoard extends JPanel {
    /** So many games at most: more boards would be too small to play on. */
    static final int MOST = 16;
    /** Under this name a part of the tab knows the game it belongs to. */
    static final String GAME = "openchessdb.game";

    /** The kibitzers of the tab: they think about the game that has the focus. */
    final KibitzerArea kibitzers = new KibitzerArea();
    private final List<GamePane> members = new ArrayList<>();
    private final Map<GamePane, JPanel> cells = new IdentityHashMap<>();
    private final Map<GamePane, JLabel> captions = new IdentityHashMap<>();
    private final java.util.Map<GamePane, javax.swing.JButton> backs = new java.util.HashMap<>();
    private java.util.function.Function<GamePane, Runnable> back = pane -> null;
    /** The boards, in as many columns as make them largest in the room there is. */
    private final JPanel grid = new JPanel(new GridLayout(0, 1, GAP, GAP)) {
        private static final long serialVersionUID = 1L;

        @Override
        public void doLayout() {
            int count = getComponentCount(), best = 1, largest = -1;
            java.awt.Insets in = getInsets();
            int width = getWidth() - in.left - in.right, height = getHeight() - in.top - in.bottom;
            for (int columns = 1; columns <= count; columns++) {
                int rows = (count + columns - 1) / columns;
                int board = Math.min((width - (columns - 1) * GAP) / columns, (height - (rows - 1) * GAP) / rows - CAPTION);
                if (board > largest) {
                    largest = board;
                    best = columns;
                }
            }
            ((GridLayout) getLayout()).setColumns(best);
            super.doLayout();
        }
    };
    private static final int GAP = 6;
    /** About the height of the line under a board. */
    private static final int CAPTION = 24;
    private final CardLayout cards = new CardLayout();
    private final JPanel side = new JPanel(cards);
    private final JSplitPane analysis;
    private final Map<GamePane, JPanel> places = new IdentityHashMap<>();
    private java.util.function.Consumer<GamePane> toTab = pane -> {}, remove = pane -> {};
    private GamePane focused;
    private boolean showing = true;
    /** The engine that says how every board stands, while that is switched on; null otherwise. */
    private EvalBars evals;
    private final Map<GamePane, Bar> bars = new IdentityHashMap<>();
    private final javax.swing.JToggleButton evaluate = new javax.swing.JToggleButton(t("multiboard.eval"));
    /** Under this name the cell of a board says how wide the bar beside its board is. */
    private static final String BAR = "openchessdb.bar";
    private static final int BAR_WIDTH = 12;
    private static final int[] MILLIS = {500, 1000, 2000, 5000};
    /** The kibitzers that were running when the tab went out of sight; they run again when it is back. */
    private List<KibitzerPanel> paused = List.of();

    MultiBoard() {
        super(new BorderLayout());
        kibitzers.setMinimumSize(new Dimension(0, 0));
        kibitzers.onCountChange(this::fitKibitzers);
        kibitzers.onLine((from, moves) -> {
            if (focused != null) {
                focused.addEngineLine(from, moves);
            }
        });
        analysis = new JSplitPane(JSplitPane.VERTICAL_SPLIT, side, kibitzers);
        analysis.setResizeWeight(1.0); // extra height goes to the notation
        SplitMemory.onUserMove(analysis, this::kibitzersResized);
        analysis.setBorder(null);
        analysis.setPreferredSize(new Dimension(480, 520));
        analysis.setMinimumSize(new Dimension(320, 120)); // a long name in a header does not take the room of the boards
        grid.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        grid.setPreferredSize(new Dimension(760, 480)); // as high as one board, and wider: the boards share what there is
        grid.setMinimumSize(new Dimension(120, 120));
        evaluate.setToolTipText(t("multiboard.eval.tip"));
        evaluate.setFocusable(false);
        evaluate.addActionListener(e -> setEvaluating(evaluate.isSelected()));
        javax.swing.JButton how = small("\u25be", t("multiboard.eval.how"), () -> {});
        how.addActionListener(e -> evalMenu().show(how, 0, how.getHeight()));
        JPanel strip = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 2));
        strip.add(evaluate);
        strip.add(how);
        JPanel boards = new JPanel(new BorderLayout());
        boards.add(strip, BorderLayout.NORTH);
        boards.add(grid, BorderLayout.CENTER);
        boards.setMinimumSize(new Dimension(120, 120));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, boards, analysis);
        split.setResizeWeight(0.6);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
    }

    /** Adds a game that was made for this tab: its board among the boards, its notation beside them. */
    void add(GamePane pane) {
        members.add(pane);
        JLabel caption = new JLabel(captionOf(pane), JLabel.CENTER);
        caption.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        caption.setMinimumSize(new Dimension(0, 0)); // a long name gives way to the buttons beside it
        // under the board: who plays, and the two things that are done to a game as one of several
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        // only on a board of a broadcast that is not at the game as it is played
        javax.swing.JButton live = small("\u21ba", t("broadcast.back"), () -> goBack(pane));
        live.setForeground(Theme.accent());
        live.setVisible(back.apply(pane) != null);
        backs.put(pane, live);
        buttons.add(live);
        buttons.add(small("\u2197", t("multiboard.toTab"), () -> toTab.accept(pane)));
        buttons.add(small("\u00d7", t("multiboard.remove"), () -> remove.accept(pane)));
        JPanel foot = new JPanel(new BorderLayout());
        foot.add(caption, BorderLayout.CENTER);
        foot.add(buttons, BorderLayout.EAST);
        java.awt.event.MouseAdapter menu = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                show(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                show(e);
            }

            private void show(java.awt.event.MouseEvent e) {
                if (e.isPopupTrigger()) {
                    javax.swing.JPopupMenu popup = new javax.swing.JPopupMenu();
                    if (back.apply(pane) != null) {
                        popup.add(t("broadcast.back")).addActionListener(a -> goBack(pane));
                    }
                    popup.add(t("multiboard.toTab")).addActionListener(a -> toTab.accept(pane));
                    popup.add(t("multiboard.remove")).addActionListener(a -> remove.accept(pane));
                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        };
        caption.addMouseListener(menu);
        JPanel cell = new JPanel(new BorderLayout());
        cell.add(pane.board, BorderLayout.CENTER);
        cell.add(foot, BorderLayout.SOUTH);
        cell.putClientProperty(GAME, pane); // a click on the board, its caption or its buttons is a click on the game
        Bar bar = new Bar(pane);
        bar.setVisible(evals != null);
        bars.put(pane, bar);
        cell.add(bar, BorderLayout.WEST); // after the board and the line under it: the layout of the place counts on that
        cell.putClientProperty(BAR, evals != null ? BAR_WIDTH : 0);
        cells.put(pane, cell);
        captions.put(pane, caption);
        side.add(pane, name(pane));
        JPanel place = new JPanel(new Fitted());
        place.putClientProperty(GAME, pane);
        place.add(cell);
        places.put(pane, place);
        grid.add(place);
        if (focused == null) {
            focused = pane;
        }
        frame();
        grid.revalidate(); // a game may join boards that are on the screen already
        grid.repaint();
        positionChanged();
    }

    /**
     * How the game of a board stands, beside the board: White's part of the bar is light and at White's
     * side of the board. Grey as long as the engine has not come to the position.
     */
    private final class Bar extends javax.swing.JComponent {
        private static final long serialVersionUID = 1L;
        private final GamePane pane;

        Bar(GamePane pane) {
            this.pane = pane;
            setPreferredSize(new Dimension(BAR_WIDTH, 10));
            setToolTipText("");
        }

        @Override
        public String getToolTipText(java.awt.event.MouseEvent e) {
            EvalBars.Eval eval = evals == null ? null : evals.of(pane.current.board());
            return eval == null ? t("multiboard.eval.waiting")
                    : eval.over() != 0 ? eval.text() : t("multiboard.eval.bar", eval.text(), eval.depth());
        }

        @Override
        protected void paintComponent(java.awt.Graphics g) {
            EvalBars.Eval eval = evals == null ? null : evals.of(pane.current.board());
            int w = getWidth() - 3, h = getHeight();
            if (eval == null) {
                g.setColor(new java.awt.Color(0x9A9A9A));
                g.fillRect(0, 0, w, h);
                return;
            }
            int white = (int) Math.round(h * eval.white());
            boolean whiteBelow = !pane.board.isFlipped();
            g.setColor(new java.awt.Color(0x3A3A3A));
            g.fillRect(0, 0, w, h);
            g.setColor(new java.awt.Color(0xF2F2F2));
            g.fillRect(0, whiteBelow ? h - white : 0, w, white);
            g.setColor(Theme.accent());
            g.fillRect(0, h / 2, w, 1); // where an even game is
        }
    }

    /** A board of the tab shows another position, or was turned: the engine of the bars hears of it. */
    void positionChanged() {
        if (evals != null) {
            evals.want(members.stream().map(pane -> pane.current.board()).toList());
            bars.values().forEach(Bar::repaint);
        }
    }

    private static java.util.prefs.Preferences prefs() {
        return java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
    }

    /** How long the engine of the bars stays on a board, in milliseconds: what the user chose last, a second otherwise. */
    static int evalMillis() {
        int millis = prefs().getInt("multiboard.eval.millis", 1000);
        return java.util.Arrays.stream(MILLIS).anyMatch(m -> m == millis) ? millis : 1000;
    }

    /** The engine of the bars: the one the user chose last if it is still set up, the first one otherwise; null without any. */
    private static cz.openchessdb.engine.EngineConfig evalEngine() {
        List<cz.openchessdb.engine.EngineConfig> engines = cz.openchessdb.engine.EngineList.load();
        String name = prefs().get("multiboard.eval.engine", "");
        return engines.stream().filter(e -> e.name().equals(name)).findFirst().orElse(engines.isEmpty() ? null : engines.get(0));
    }

    /** The engine and the time for a board: a change takes effect at once. */
    private javax.swing.JPopupMenu evalMenu() {
        javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
        cz.openchessdb.engine.EngineConfig chosen = evalEngine();
        for (cz.openchessdb.engine.EngineConfig engine : cz.openchessdb.engine.EngineList.load()) {
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(engine.name(), chosen != null && engine.name().equals(chosen.name()));
            item.addActionListener(e -> {
                prefs().put("multiboard.eval.engine", engine.name());
                if (evals != null) {
                    setEvaluating(false);
                    setEvaluating(true);
                }
            });
            menu.add(item);
        }
        if (menu.getComponentCount() > 0) {
            menu.addSeparator();
        }
        for (int millis : MILLIS) {
            String seconds = millis % 1000 == 0 ? Integer.toString(millis / 1000) : String.format("%.1f", millis / 1000.0);
            javax.swing.JRadioButtonMenuItem item = new javax.swing.JRadioButtonMenuItem(t("multiboard.eval.seconds", seconds), millis == evalMillis());
            item.addActionListener(e -> {
                prefs().putInt("multiboard.eval.millis", millis);
                if (evals != null) {
                    evals.setMillis(millis);
                }
            });
            menu.add(item);
        }
        return menu;
    }

    /** Switches the bars on, with the engine the user chose, or off; without an engine it says so and offers to set one up. */
    void setEvaluating(boolean on) {
        if (!on) {
            stopEvaluating();
            return;
        }
        cz.openchessdb.engine.EngineConfig engine = evalEngine();
        if (engine == null) {
            java.awt.Window window = javax.swing.SwingUtilities.getWindowAncestor(this);
            javax.swing.JOptionPane.showMessageDialog(window, t("engines.none"), t("multiboard.eval"), javax.swing.JOptionPane.INFORMATION_MESSAGE);
            EngineDialog.show(window);
            engine = evalEngine();
            if (engine == null) {
                evaluate.setSelected(false);
                return;
            }
        }
        startEvaluating(engine, List.of(engine.path()));
    }

    /** Switches the bars on with an engine that is run by the command given. */
    void startEvaluating(cz.openchessdb.engine.EngineConfig engine, List<String> command) {
        stopEvaluating();
        evaluate.setSelected(true);
        evaluate.setToolTipText(t("multiboard.eval.tip"));
        evals = new EvalBars(evalMillis(), () -> bars.values().forEach(Bar::repaint), reason -> {
            stopEvaluating();
            evaluate.setToolTipText(t("engine.stoppedWith", reason));
        });
        evals.setPaused(!showing);
        evals.start(engine, command);
        showBars(true);
        positionChanged();
    }

    private void stopEvaluating() {
        evaluate.setSelected(false);
        if (evals != null) {
            evals.close();
            evals = null;
            showBars(false);
        }
    }

    private void showBars(boolean on) {
        bars.values().forEach(bar -> bar.setVisible(on));
        cells.values().forEach(cell -> cell.putClientProperty(BAR, on ? BAR_WIDTH : 0));
        grid.revalidate();
        grid.repaint();
    }

    /** Whether the bars are on. */
    boolean evaluating() {
        return evals != null;
    }

    /** What the bar of a board shows: how its position stands, or null as long as the engine has not come to it. */
    EvalBars.Eval evalOf(GamePane pane) {
        return evals == null ? null : evals.of(pane.current.board());
    }

    javax.swing.JToggleButton evaluateButton() {
        return evaluate;
    }

    /**
     * Lays the one component of a place in the grid out as a square board with its caption right
     * under it, in the middle of the place: so the frame of the focus is around the board, not
     * around the room that is left beside it.
     */
    private static final class Fitted implements java.awt.LayoutManager {
        private static final int FRAME = 3;

        @Override
        public void layoutContainer(java.awt.Container place) {
            if (place.getComponentCount() == 0) {
                return;
            }
            java.awt.Component cell = place.getComponent(0);
            int caption = cell instanceof java.awt.Container c && c.getComponentCount() > 1
                    ? c.getComponent(1).getPreferredSize().height : 0;
            int bar = cell instanceof javax.swing.JComponent c && c.getClientProperty(BAR) instanceof Integer wide ? wide : 0;
            int board = Math.max(0, Math.min(place.getWidth() - 2 * FRAME - bar, place.getHeight() - 2 * FRAME - caption));
            int width = board + bar + 2 * FRAME, height = board + caption + 2 * FRAME;
            cell.setBounds((place.getWidth() - width) / 2, (place.getHeight() - height) / 2, width, height);
        }

        @Override
        public Dimension preferredLayoutSize(java.awt.Container place) {
            return new Dimension(160, 180);
        }

        @Override
        public Dimension minimumLayoutSize(java.awt.Container place) {
            return new Dimension(40, 60);
        }

        @Override
        public void addLayoutComponent(String name, java.awt.Component c) {
        }

        @Override
        public void removeLayoutComponent(java.awt.Component c) {
        }
    }

    private static javax.swing.JButton small(String symbol, String tip, Runnable action) {
        javax.swing.JButton button = new javax.swing.JButton(symbol);
        button.setToolTipText(tip);
        button.setFocusable(false);
        button.setMargin(new java.awt.Insets(0, 4, 0, 4));
        button.putClientProperty("JButton.buttonType", "toolBarButton"); // FlatLaf: flat until hovered
        button.addActionListener(e -> action.run());
        return button;
    }

    /**
     * For a board of a broadcast: what takes it back to its game as it is played, or null while it
     * is there - or is no such board.
     */
    void onBack(java.util.function.Function<GamePane, Runnable> back) {
        this.back = back;
    }

    private void goBack(GamePane pane) {
        Runnable go = back.apply(pane);
        if (go != null) {
            go.run();
        }
        refresh(pane);
    }

    /** The button under a board that takes it back to the broadcast; it shows only where there is a way back. */
    javax.swing.JButton backButton(GamePane pane) {
        return backs.get(pane);
    }

    /** What the buttons under a board do: move its game into a tab of its own, and take it out of the multiboard. */
    void onGame(java.util.function.Consumer<GamePane> toTab, java.util.function.Consumer<GamePane> remove) {
        this.toTab = toTab;
        this.remove = remove;
    }

    /** Takes a game out: its board and its notation go, and the focus - if it had it - to the game before it. */
    void remove(GamePane pane) {
        int index = members.indexOf(pane);
        if (index < 0) {
            return;
        }
        members.remove(index);
        grid.remove(places.remove(pane));
        cells.remove(pane);
        captions.remove(pane);
        backs.remove(pane);
        bars.remove(pane);
        side.remove(pane);
        if (focused == pane) {
            focused = members.isEmpty() ? null : members.get(Math.max(0, index - 1));
            if (focused != null) {
                cards.show(side, name(focused));
            }
        }
        frame();
        revalidate();
        positionChanged();
    }

    private static String name(GamePane pane) {
        return Integer.toString(System.identityHashCode(pane));
    }

    List<GamePane> members() {
        return List.copyOf(members);
    }

    /** The game that has the focus. */
    GamePane focused() {
        return focused;
    }

    /** Gives the focus to a game of the tab: the frame goes to its board, and its notation is the one to see. */
    void focus(GamePane pane) {
        if (members.contains(pane)) {
            focused = pane;
            cards.show(side, name(pane));
            frame();
        }
    }

    /** Draws the frame around the board that has the focus, in the colours of the theme that is on. */
    void frame() {
        for (GamePane pane : members) {
            java.awt.Color colour = pane == focused ? Theme.accent() : getBackground();
            cells.get(pane).setBorder(BorderFactory.createLineBorder(colour, Fitted.FRAME));
        }
        repaint();
    }

    /** The game of the tab that a lesson is about, which the line under its board says; null if none is. */
    private GamePane inLesson;

    /** A lesson is about the game from now on, or - with null - about none of the tab. */
    void lessonAt(GamePane pane) {
        if (inLesson != pane) {
            inLesson = pane;
            captions.forEach((game, caption) -> caption.setText(captionOf(game)));
        }
    }

    private String captionOf(GamePane pane) {
        return (pane == inLesson ? "\u25cf " : "") + pane.caption();
    }

    /** The players or the result of a game changed: the line under its board says so. */
    void refresh(GamePane pane) {
        JLabel caption = captions.get(pane);
        if (caption != null) {
            caption.setText(captionOf(pane));
        }
        javax.swing.JButton live = backs.get(pane);
        if (live != null) {
            live.setVisible(back.apply(pane) != null);
        }
    }

    /** What the user called the multiboard, or null: then it goes by "Multiboard" and its number. */
    private String givenName;
    /** Tells a multiboard without a name from the others that are open: 1 for the first. */
    private int number = 1;

    void setNumber(int number) {
        this.number = number;
    }

    int number() {
        return number;
    }

    /** Gives the multiboard a name of the user's; an empty one takes it back. */
    void rename(String name) {
        givenName = name == null || name.isBlank() ? null : name.strip();
    }

    /** The name the user gave, or null. */
    String givenName() {
        return givenName;
    }

    /** What the multiboard is called: as the user said, or "Multiboard", from the second one on with its number. */
    String name() {
        return givenName != null ? givenName : number == 1 ? t("multiboard.name") : t("multiboard.name.numbered", number);
    }

    /** The name and how many games there are: what a menu offers it by. */
    String label() {
        return t("multiboard.title", name(), members.size());
    }

    private boolean live;

    /** Whether its games are those of a broadcast that is being followed: its tab says so. */
    boolean live() {
        return live;
    }

    void setLive(boolean on) {
        live = on;
    }

    /** What the tab is called; a star says that a game of it has changes that are not saved. */
    String title() {
        return label() + (members.stream().anyMatch(g -> g.dirty) ? " *" : "");
    }

    /** Tells the tab whether it can be seen: out of sight its kibitzers stop thinking, back in sight they go on. */
    void setShowing(boolean on) {
        if (on == showing) {
            return;
        }
        showing = on;
        if (evals != null) {
            evals.setPaused(!on);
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
    }

    boolean inSight() {
        return showing;
    }

    /** The user moved the divider above the kibitzers: they are as high from now on, here and in the other games. */
    void kibitzersResized() {
        kibitzers.userGave(analysis.getHeight() - analysis.getDividerLocation() - analysis.getDividerSize());
        kibitzers.setPreferredSize(new Dimension(520, kibitzers.wantedHeight()));
    }

    /** Gives the kibitzers the room they want - as high as the user made them, if they did - of the height they share with the notation. */
    private void fitKibitzers() {
        int height = analysis.getHeight();
        if (height > 0) {
            analysis.setDividerLocation(height - kibitzers.roomIn(height) - analysis.getDividerSize());
        }
        kibitzers.setPreferredSize(new Dimension(520, kibitzers.wantedHeight()));
    }

    /** Ends the engines of the tab. */
    void shutdown() {
        paused = List.of();
        kibitzers.shutdown();
        stopEvaluating();
    }
}

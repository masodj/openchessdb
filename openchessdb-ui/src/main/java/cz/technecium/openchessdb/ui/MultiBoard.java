package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Theme;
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
        analysis.setBorder(null);
        analysis.setPreferredSize(new Dimension(480, 520));
        analysis.setMinimumSize(new Dimension(320, 120)); // a long name in a header does not take the room of the boards
        grid.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        grid.setPreferredSize(new Dimension(760, 480)); // as high as one board, and wider: the boards share what there is
        grid.setMinimumSize(new Dimension(120, 120));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, grid, analysis);
        split.setResizeWeight(0.6);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
    }

    /** Adds a game that was made for this tab: its board among the boards, its notation beside them. */
    void add(GamePane pane) {
        members.add(pane);
        JLabel caption = new JLabel(pane.caption(), JLabel.CENTER);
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
            int board = Math.max(0, Math.min(place.getWidth() - 2 * FRAME, place.getHeight() - 2 * FRAME - caption));
            int width = board + 2 * FRAME, height = board + caption + 2 * FRAME;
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
        side.remove(pane);
        if (focused == pane) {
            focused = members.isEmpty() ? null : members.get(Math.max(0, index - 1));
            if (focused != null) {
                cards.show(side, name(focused));
            }
        }
        frame();
        revalidate();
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

    /** The players or the result of a game changed: the line under its board says so. */
    void refresh(GamePane pane) {
        JLabel caption = captions.get(pane);
        if (caption != null) {
            caption.setText(pane.caption());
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

    /** Gives the kibitzers the room they want, up to half of the height they share with the notation. */
    private void fitKibitzers() {
        int height = analysis.getHeight();
        if (height > 0) {
            int wanted = Math.min(kibitzers.wantedHeight(), height / 2);
            analysis.setDividerLocation(height - wanted - analysis.getDividerSize());
        }
        kibitzers.setPreferredSize(new Dimension(520, kibitzers.wantedHeight()));
    }

    /** Ends the engines of the tab. */
    void shutdown() {
        paused = List.of();
        kibitzers.shutdown();
    }
}

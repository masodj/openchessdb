package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.GameInfo;
import cz.openchessdb.db.GameList;
import cz.openchessdb.db.SortBy;
import java.awt.BorderLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

/**
 * The list of games: a table that reads its rows from a {@link GameList} only when they are shown,
 * a field to filter by player name, and sorting by clicking a column header.
 */
public final class GameListPanel extends JPanel {
    private static String[] columnNames() {
        return new String[] {t("list.column.number"), t("list.column.white"), t("list.column.elo"), t("list.column.black"),
                t("list.column.elo"), t("list.column.result"), t("list.column.date"), t("list.column.event"),
                t("list.column.round"), t("list.column.eco"), t("list.column.moves"), ""};
    }

    private static final SortBy[] SORT = {SortBy.ID, SortBy.WHITE, SortBy.WHITE_ELO, SortBy.BLACK, SortBy.BLACK_ELO,
            SortBy.RESULT, SortBy.DATE, SortBy.EVENT, SortBy.ROUND, SortBy.ECO, SortBy.PLY_COUNT, null};
    private static final int[] WIDTHS = {60, 190, 50, 190, 50, 60, 90, 250, 50, 45, 50, 46};

    private final Model model = new Model();
    private final JTable table = new JTable(model) {
        private java.awt.Font plain, crossed;

        @Override
        public java.awt.Component prepareRenderer(javax.swing.table.TableCellRenderer renderer, int row, int column) {
            java.awt.Component c = super.prepareRenderer(renderer, row, column);
            // a deleted game is crossed out
            boolean gone = model.list != null && row < model.list.size() && isDeleted(model.list.id(row));
            if (plain != getFont()) {
                plain = getFont();
                crossed = plain.deriveFont(java.util.Map.of(java.awt.font.TextAttribute.STRIKETHROUGH,
                        java.awt.font.TextAttribute.STRIKETHROUGH_ON));
            }
            c.setFont(gone ? crossed : plain);
            if (!isRowSelected(row)) {
                c.setForeground(gone ? javax.swing.UIManager.getColor("Label.disabledForeground") : getForeground());
            }
            return c;
        }
    };
    private final JTextField filter = new JTextField(22);
    /** Which side the searched player has; the items are in the order of {@link PlayerSide}. */
    private final JComboBox<String> side = new JComboBox<>(
            new String[] {t("list.side.any"), t("list.side.white"), t("list.side.black")});
    private final JLabel count = new JLabel(" ");
    private final JLabel positionNote = cz.openchessdb.Theme.label("  " + t("list.positionActive"), cz.openchessdb.Theme::note);
    private Consumer<String> onFilter = text -> {};
    private final JLabel filterNote = cz.openchessdb.Theme.label("  " + t("list.filterActive"), cz.openchessdb.Theme::note);
    private Runnable onPosition = () -> {};
    /** Ticked: the list shows the games with the position on the main board and follows the moves made there. */
    private final javax.swing.JCheckBox follow = new javax.swing.JCheckBox(t("list.follow"));
    private Consumer<Boolean> onFollow = on -> {};
    /** The strip below the list that tells about work in the background. */
    private final JPanel activity = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 8, 3));
    private final JLabel activityText = new JLabel(" ");
    private Runnable onStop = () -> {};
    private Runnable onSearch = () -> {};
    private Runnable onShowAll = () -> {};
    private IntConsumer onOpen = id -> {};
    private IntConsumer onOpenInTab = id -> {};
    private IntConsumer onActivate = id -> {};
    private Runnable onNext = () -> {}, onPrevious = () -> {};
    private java.util.function.Consumer<int[]> onMultiboard = ids -> {};
    private java.util.function.Consumer<int[]> onOpenInTabs = ids -> {};
    private java.util.function.Supplier<java.util.List<Target>> multiboards = java.util.List::of;
    private java.util.function.IntPredicate openAlready = id -> false;

    /** Something the selected games can be added to, as the menu names it; not offered while it has no room. */
    public record Target(String name, boolean enabled, java.util.function.Consumer<int[]> add) {}
    private Runnable onCopy = () -> {};
    private Runnable onPaste = () -> {};
    private Runnable onExport = () -> {};
    private Runnable onClean = () -> {};
    private Runnable onAnnotate = () -> {};
    private Runnable onMerge = () -> {};
    private Runnable onPrint = () -> {};
    private Runnable onProfile = () -> {};
    private Runnable onDelete = () -> {};
    private Runnable onRestore = () -> {};
    /** Gives the ids of the deleted games of the database; asked each time the list is given new games. */
    private java.util.function.Supplier<java.util.BitSet> deletedIds = java.util.BitSet::new;
    /** The deleted games as they were when the list got its games. */
    private java.util.BitSet gone = new java.util.BitSet();
    /** Whether the list is one of deleted games, asked for as such: then they are its games like any others. */
    private boolean deletedOnly;
    private final javax.swing.JMenuItem restore = new javax.swing.JMenuItem(t("list.restore"));
    /** The part of the menu that copies the selected games straight into another open database. */
    private final javax.swing.JMenu copyTo = new javax.swing.JMenu(t("list.copyTo"));
    private java.util.function.Supplier<java.util.Map<String, Runnable>> copyTargets = java.util.Map::of;
    /** The menu on a right click in the list. */
    private final JPopupMenu menu = new JPopupMenu();
    private SortBy sortedBy = SortBy.ID;
    private boolean ascending = true;

    public GameListPanel() {
        super(new BorderLayout());
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        // Ctrl+C and Ctrl+V in the list mean whole games, not the text of the cells
        table.getActionMap().put("copy", action(() -> onCopy.run()));
        table.getActionMap().put("paste", action(() -> onPaste.run()));
        javax.swing.JMenuItem open = menu.add(t("list.open")), openInTab = menu.add(t("list.openInTab")),
                multiboard = menu.add(t("list.multiboard"));
        javax.swing.JMenu addToMultiboard = new javax.swing.JMenu(t("list.multiboard.add"));
        menu.add(addToMultiboard);
        menu.addSeparator();
        // the keys that go through the list from anywhere, said where they are looked for
        javax.swing.JMenuItem next = menu.add(t("list.next")), previous = menu.add(t("list.previous"));
        next.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F10, 0));
        int shortcut = java.awt.event.InputEvent.CTRL_DOWN_MASK;
        try {
            shortcut = java.awt.Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx(); // the Command key on a Mac
        } catch (RuntimeException e) {
            // no screen: there is no platform to ask
        }
        previous.setAccelerator(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F10, shortcut));
        next.addActionListener(e -> onNext.run());
        previous.addActionListener(e -> onPrevious.run());
        multiboard.addActionListener(e -> onMultiboard.accept(selectedGames()));
        open.addActionListener(e -> {
            if (selectedGame() >= 0) {
                onOpen.accept(selectedGame());
            }
        });
        openInTab.addActionListener(e -> {
            if (selectedGames().length > 0) {
                onOpenInTabs.accept(selectedGames());
            }
        });
        menu.addSeparator();
        menu.add(t("list.copy")).addActionListener(e -> onCopy.run());
        menu.add(t("list.paste")).addActionListener(e -> onPaste.run());
        menu.add(copyTo);
        menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                fillCopyTo();
                open.setEnabled(selectedGame() >= 0); // one game is opened, not several
                // a game that is open already - in a tab, a window or a multiboard - is not opened a second time
                long toOpen = Arrays.stream(selectedGames()).filter(id -> !openAlready.test(id)).count();
                String why = toOpen == 0 && selectedGames().length > 0 ? t("list.openAlready") : null;
                openInTab.setEnabled(toOpen > 0); // one game or several, a tab each
                openInTab.setText(selectedGames().length > 1 ? t("list.openInTabs") : t("list.openInTab"));
                openInTab.setToolTipText(why);
                multiboard.setEnabled(toOpen > 1); // several boards for several games
                multiboard.setToolTipText(why);
                addToMultiboard.removeAll(); // the multiboards that are open, by their names
                for (Target target : multiboards.get()) {
                    javax.swing.JMenuItem one = addToMultiboard.add(target.name());
                    one.setEnabled(target.enabled());
                    one.addActionListener(a -> target.add().accept(selectedGames()));
                }
                addToMultiboard.setVisible(addToMultiboard.getItemCount() > 0); // only where there is one to add to
                addToMultiboard.setEnabled(toOpen > 0);
                addToMultiboard.setToolTipText(why);
                restore.setVisible(Arrays.stream(selectedGames()).anyMatch(gone::get)); // only where there is something to restore
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) { }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { }
        });
        menu.addSeparator();
        menu.add(t("list.export")).addActionListener(e -> onExport.run());
        menu.add(t("list.print")).addActionListener(e -> onPrint.run());
        menu.add(t("list.profile")).addActionListener(e -> onProfile.run());
        menu.add(t("list.annotate")).addActionListener(e -> onAnnotate.run());
        menu.add(t("list.clean")).addActionListener(e -> onClean.run());
        menu.add(t("list.merge")).addActionListener(e -> onMerge.run());
        menu.addSeparator();
        menu.add(t("list.delete")).addActionListener(e -> onDelete.run());
        restore.addActionListener(e -> onRestore.run());
        menu.add(restore);
        // Delete - and Backspace, which is what the key is on a Mac keyboard - deletes the selected games
        for (int key : new int[] {java.awt.event.KeyEvent.VK_DELETE, java.awt.event.KeyEvent.VK_BACK_SPACE}) {
            table.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).put(javax.swing.KeyStroke.getKeyStroke(key, 0), "deleteGames");
        }
        table.getActionMap().put("deleteGames", action(() -> onDelete.run()));
        table.addMouseListener(new MouseAdapter() {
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
                int row = table.rowAtPoint(e.getPoint());
                if (row >= 0 && !table.isRowSelected(row)) {
                    table.setRowSelectionInterval(row, row);
                }
                menu.show(table, e.getX(), e.getY());
            }
        });
        table.setFillsViewportHeight(true);
        for (int i = 0; i < WIDTHS.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(WIDTHS[i]);
        }
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                // the wheel of the mouse, pressed: the game gets a tab of its own, as a link does in a browser
                if (row >= 0 && model.list != null && javax.swing.SwingUtilities.isMiddleMouseButton(e)) {
                    table.setRowSelectionInterval(row, row);
                    onOpenInTab.accept(model.list.id(row));
                    return;
                }
                // the left button only: with the right one "meta" is set as well, and the menu is what was asked for
                if (e.getClickCount() == 2 && row >= 0 && model.list != null && javax.swing.SwingUtilities.isLeftMouseButton(e)) {
                    // the game takes the place of the one on the board, as with Enter; with Ctrl it gets a tab of its own
                    if (e.isControlDown() || e.isMetaDown()) {
                        table.setRowSelectionInterval(row, row); // with Ctrl the two clicks selected the row and took that back
                        onOpenInTab.accept(model.list.id(row));
                    } else {
                        onActivate.accept(model.list.id(row));
                    }
                }
            }
        });
        table.getTableHeader().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int column = table.columnAtPoint(e.getPoint());
                if (column >= 0) {
                    column = table.convertColumnIndexToModel(column); // the user may have dragged the columns around
                }
                if (column >= 0 && SORT[column] != null && model.list != null) {
                    ascending = sortedBy != SORT[column] || !ascending;
                    sortedBy = SORT[column];
                    try {
                        model.setList(model.list.sorted(sortedBy, ascending));
                    } catch (IOException | RuntimeException ex) {
                        model.setList(null);
                    }
                }
            }
        });

        JPanel bar = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 8, 4));
        bar.add(new JLabel(t("list.player")));
        bar.add(filter);
        side.setToolTipText(t("list.side.tip"));
        bar.add(side);
        JButton search = new JButton(t("list.search"));
        JButton more = new JButton(t("list.filter"));
        more.setToolTipText(t("list.filter.tip"));
        more.addActionListener(e -> onSearch.run());
        JButton position = new JButton(t("list.position"));
        position.setToolTipText(t("list.position.tip"));
        JButton all = new JButton(t("list.showAll"));
        bar.add(search);
        bar.add(more);
        bar.add(position);
        follow.setToolTipText(t("list.follow.tip"));
        follow.addActionListener(e -> onFollow.accept(follow.isSelected()));
        bar.add(follow);
        bar.add(all);
        bar.add(count);
        bar.add(filterNote);
        bar.add(positionNote);
        filterNote.setVisible(false);
        positionNote.setVisible(false);
        position.addActionListener(e -> onPosition.run());
        filter.addActionListener(e -> onFilter.accept(filter.getText()));
        search.addActionListener(e -> onFilter.accept(filter.getText()));
        side.addActionListener(e -> {
            if (!filter.getText().isBlank()) { // without a name the side changes nothing
                onFilter.accept(filter.getText());
            }
        });
        all.addActionListener(e -> {
            filter.setText("");
            side.setSelectedIndex(0); // after the text: this runs no search of its own then
            follow.setSelected(false);
            onShowAll.run();
        });
        bar.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        add(bar, BorderLayout.NORTH);
        add(new JScrollPane(table), BorderLayout.CENTER);
        JButton stop = new JButton(t("list.activity.stop"));
        stop.addActionListener(e -> onStop.run());
        activity.add(activityText);
        activity.add(stop);
        activity.setVisible(false);
        add(activity, BorderLayout.SOUTH);
    }

    /** Called with the text of the player field when the user asks for a search. */
    public void onFilter(Consumer<String> handler) {
        this.onFilter = handler;
    }

    /** Called when the user asks for a position search. */
    public void onPosition(Runnable handler) {
        this.onPosition = handler;
    }

    /**
     * Shows below the list what is being done with its database in the background, with a button to
     * stop it; null hides that again.
     */
    public void setActivity(String text, Runnable stop) {
        activity.setVisible(text != null);
        activityText.setText(text == null ? " " : text);
        onStop = stop == null ? () -> {} : stop;
        revalidate();
    }

    String activityText() {
        return activity.isVisible() ? activityText.getText() : null;
    }

    /** Called when the user ticks (true) or clears the box that makes the list follow the main board. */
    public void onFollow(Consumer<Boolean> handler) {
        this.onFollow = handler;
    }

    /** True if the list is to show the games with the position on the main board. */
    public boolean followsBoard() {
        return follow.isSelected();
    }

    /** Ticks or clears the box without telling the handler. */
    public void setFollowsBoard(boolean on) {
        follow.setSelected(on);
    }

    javax.swing.JCheckBox followBox() {
        return follow;
    }

    /** Called when the user asks for the dialog with all search conditions. */
    public void onSearch(Runnable handler) {
        this.onSearch = handler;
    }

    /** Tells the user whether the list is restricted by conditions of the "Search games" dialog. */
    public void setFilterActive(boolean active) {
        filterNote.setVisible(active);
    }

    boolean filterActive() {
        return filterNote.isVisible();
    }

    /** Called when the user asks to drop all search conditions (the player field is already cleared). */
    public void onShowAll(Runnable handler) {
        this.onShowAll = handler;
    }

    /** Tells the user whether the list is restricted to games with a searched position. */
    public void setPositionSearchActive(boolean active) {
        positionNote.setVisible(active);
    }

    /** Called with the game id when the menu asks to open the game in place of the one in front. */
    public void onOpen(IntConsumer handler) {
        this.onOpen = handler;
    }

    /** Called with the ids of the selected games when the menu asks for all of them side by side, a board each. */
    public void onMultiboard(java.util.function.Consumer<int[]> handler) {
        this.onMultiboard = handler;
    }

    /**
     * Asked, whenever the menu opens, whether the game of an id is open already: such a game is
     * not opened in a new tab or in a multiboard, and the menu does not offer that.
     */
    public void openAlready(java.util.function.IntPredicate open) {
        this.openAlready = open;
    }

    /**
     * Asked, whenever the menu opens, for the multiboards that are open: the menu offers to add the
     * selected games, one or several, to the one that is picked there.
     */
    public void multiboards(java.util.function.Supplier<java.util.List<Target>> open) {
        this.multiboards = open;
    }

    /** Called with the ids of the selected games, one or several, when the menu asks for a tab of its own for each. */
    public void onOpenInTabs(java.util.function.Consumer<int[]> handler) {
        this.onOpenInTabs = handler;
    }

    /** Called with the game id when a row is double-clicked: the game is to get a tab of its own. */
    /** What the menu's items for the game after and before the one on the board do. */
    public void onStep(Runnable next, Runnable previous) {
        this.onNext = next;
        this.onPrevious = previous;
    }

    /** What a double click on a game does. */
    public void onActivate(IntConsumer handler) {
        this.onActivate = handler;
    }

    public void onOpenInTab(IntConsumer handler) {
        this.onOpenInTab = handler;
    }

    /** Called when the user asks to copy the selected games (Ctrl+C or the list's menu). */
    public void onCopy(Runnable handler) {
        this.onCopy = handler;
    }

    /**
     * Asked, whenever the list's menu opens, for the databases the selected games can be copied
     * into: their names and what copies the games there.
     */
    public void copyTargets(java.util.function.Supplier<java.util.Map<String, Runnable>> targets) {
        this.copyTargets = targets;
    }

    /** Puts the databases on offer into the menu; without any, or without selected games, there is nothing to choose. */
    void fillCopyTo() {
        copyTo.removeAll();
        copyTargets.get().forEach((name, copy) -> copyTo.add(name).addActionListener(e -> copy.run()));
        copyTo.setEnabled(copyTo.getItemCount() > 0 && table.getSelectedRowCount() > 0);
    }

    javax.swing.JMenu copyToMenu() {
        return copyTo;
    }

    /** Called when the user asks to delete the selected games (the Delete key or the list's menu). */
    public void onDelete(Runnable handler) {
        this.onDelete = handler;
    }

    /**
     * Called when the user asks to bring the selected deleted games back (the list's menu). The
     * menu offers that only if {@code deleted} says of a selected game that it is deleted.
     */
    public void onRestore(Runnable handler, java.util.function.Supplier<java.util.BitSet> deleted) {
        this.onRestore = handler;
        this.deletedIds = deleted;
    }

    /** Whether the game was a deleted one when the list got its games. */
    public boolean isDeleted(int id) {
        return gone.get(id);
    }

    /** What the list says of the number of its games. */
    String countText() {
        return count.getText();
    }

    /** Whether the game is shown crossed out among games that are not: one that going through the list passes over. */
    public boolean passedOver(int id) {
        return !deletedOnly && gone.get(id);
    }

    /** Says that the list shown now is one of deleted games: what is done with the list is done with them. */
    public void setDeletedOnly() {
        deletedOnly = true;
        count.setText(model.list == null ? " " : t("list.count", model.list.size()));
    }

    /** The games without the deleted ones among them, unless the list is one of deleted games. */
    private int[] live(int[] ids) {
        return deletedOnly || gone.isEmpty() ? ids : Arrays.stream(ids).filter(id -> !gone.get(id)).toArray();
    }

    /** The selected games that are not deleted: what is copied or exported of a selection. */
    public int[] selectedLiveGames() {
        return live(selectedGames());
    }

    /** Called when the user asks to export the selected games to a PGN file (the list's menu). */
    /** What has an engine comment the selected games and saves them with its notes. */
    public void onAnnotate(Runnable handler) {
        this.onAnnotate = handler;
    }

    /** What merges the selected games into one, a repertoire game, and opens it. */
    public void onMerge(Runnable handler) {
        this.onMerge = handler;
    }

    /** What cleans the selected games: takes clock times, comments and the like out of them. */
    public void onClean(Runnable handler) {
        this.onClean = handler;
    }

    public void onExport(Runnable handler) {
        this.onExport = handler;
    }

    /** Called when the user asks to print the selected games (the list's menu). */
    public void onPrint(Runnable handler) {
        this.onPrint = handler;
    }

    /** Called when the user asks for the profile of a player of the selected game (the list's menu). */
    public void onProfile(Runnable handler) {
        this.onProfile = handler;
    }

    /** Called when the user asks to paste games into this list's database. */
    public void onPaste(Runnable handler) {
        this.onPaste = handler;
    }

    private static javax.swing.Action action(Runnable r) {
        return new javax.swing.AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                r.run();
            }
        };
    }

    JPopupMenu menu() {
        return menu;
    }

    JTable table() {
        return table;
    }

    JTextField filterField() {
        return filter;
    }

    /** The side the searched player is to have. */
    public enum PlayerSide { ANY, WHITE, BLACK }

    public PlayerSide playerSide() {
        return PlayerSide.values()[side.getSelectedIndex()];
    }

    JComboBox<String> sideBox() {
        return side;
    }

    public String filterText() {
        return filter.getText();
    }

    /** Shows a search result (null: no database), in id order. */
    public void setGames(GameList list) {
        sortedBy = SortBy.ID;
        ascending = true;
        gone = list == null ? new java.util.BitSet() : deletedIds.get();
        deletedOnly = false;
        model.setList(list);
        // the deleted games among them are shown, crossed out, and not counted
        int live = list == null ? 0 : list.size();
        for (int i = 0; list != null && !gone.isEmpty() && i < list.size(); i++) {
            live -= gone.get(list.id(i)) ? 1 : 0;
        }
        count.setText(list == null ? " " : t("list.count", live));
    }

    /**
     * Shows the search result as it is now, after games were added in the background: in the order
     * the user sorted the list in and with the games that were selected still selected.
     */
    public void updateGames(GameList list) {
        int[] selected = selectedGames();
        SortBy by = sortedBy;
        boolean up = ascending;
        GameList shown = list;
        if (list != null && (by != SortBy.ID || !up)) {
            try {
                shown = list.sorted(by, up);
            } catch (IOException | RuntimeException e) {
                by = SortBy.ID; // in id order then
                up = true;
            }
        }
        setGames(shown);
        sortedBy = by;
        ascending = up;
        if (shown != null && selected.length > 0) {
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (int id : selected) {
                ids.add(id);
            }
            javax.swing.ListSelectionModel selection = table.getSelectionModel();
            selection.setValueIsAdjusting(true);
            for (int row = 0, n = shown.size(); row < n && !ids.isEmpty(); row++) {
                if (ids.remove(shown.id(row))) {
                    selection.addSelectionInterval(row, row);
                }
            }
            selection.setValueIsAdjusting(false);
        }
    }

    /**
     * The game listed so many rows below the given one (above, if negative), or -1 if the list ends
     * there. From a game that is not listed it goes on from the selected row, and with no row
     * selected a step down leads to the first game.
     */
    public int neighbour(int id, int step) {
        if (model.list == null) {
            return -1;
        }
        int row = id < 0 ? -1 : rowOf(id);
        if (row < 0) {
            row = table.getSelectedRow();
        }
        int target = row < 0 ? (step > 0 ? 0 : -1) : row + step;
        return target >= 0 && target < model.list.size() ? model.list.id(target) : -1;
    }

    /** Selects the row of the game and scrolls to it, if the game is listed. */
    public void select(int id) {
        int row = model.list == null ? -1 : rowOf(id);
        if (row >= 0) {
            table.setRowSelectionInterval(row, row);
            table.scrollRectToVisible(table.getCellRect(row, 0, true));
        }
    }

    /** The selected game if it is the only one selected, or -1. */
    public int selectedGame() {
        int[] selected = selectedGames();
        return selected.length == 1 ? selected[0] : -1;
    }

    private int rowOf(int id) {
        int lead = table.getSelectedRow(); // mostly the game sought is the one selected
        if (lead >= 0 && lead < model.list.size() && model.list.id(lead) == id) {
            return lead;
        }
        for (int row = 0, n = model.list.size(); row < n; row++) {
            if (model.list.id(row) == id) {
                return row;
            }
        }
        return -1;
    }

    /** The ids of all games in the list, in its order. */
    public int[] listedGames() {
        if (model.list == null) {
            return new int[0];
        }
        int[] ids = new int[model.list.size()];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = model.list.id(i);
        }
        // the deleted games among the others are shown, but what is done with the list is not done with them
        return live(ids);
    }

    /** The ids of the selected games, in the order of the list. */
    public int[] selectedGames() {
        if (model.list == null) {
            return new int[0];
        }
        int[] rows = table.getSelectedRows();
        int[] ids = new int[rows.length];
        for (int i = 0; i < rows.length; i++) {
            ids[i] = model.list.id(rows[i]);
        }
        return ids;
    }

    private static final class Model extends AbstractTableModel {
        private static final int CACHE = 512;
        private final String[] columns = columnNames();
        GameList list;
        /** The rows shown most recently: a table asks for every cell of a row separately. */
        private final Map<Integer, GameInfo> cache = new LinkedHashMap<>(CACHE, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Integer, GameInfo> eldest) {
                return size() > CACHE;
            }
        };

        void setList(GameList list) {
            this.list = list;
            cache.clear();
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return list == null ? 0 : list.size();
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
            GameInfo g = cache.get(row);
            if (g == null) {
                try {
                    g = list.get(row);
                } catch (IOException | RuntimeException e) {
                    return "?";
                }
                cache.put(row, g);
            }
            return switch (column) {
                case 0 -> g.id() + 1;
                case 1 -> g.white();
                case 2 -> g.whiteElo() == 0 ? "" : g.whiteElo();
                case 3 -> g.black();
                case 4 -> g.blackElo() == 0 ? "" : g.blackElo();
                case 5 -> g.result() == cz.openchessdb.db.Result.DRAW ? "½-½" : g.result().pgn();
                case 6 -> g.date().replace(".??", "").replace("????", "");
                case 7 -> g.event();
                case 8 -> g.round().equals("?") ? "" : g.round();
                case 9 -> g.eco() != null ? g.eco() : g.chess960() ? "960" : ""; // openings have no codes in Chess960
                case 10 -> g.moveCount();
                // C for comments, V for variations, P for a game from a position of its own
                default -> (g.hasComments() ? "C" : "") + (g.hasVariations() ? "V" : "") + (g.fromPosition() ? "P" : "");
            };
        }
    }
}

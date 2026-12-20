package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.GamePattern.Theme;
import cz.technecium.openchessdb.db.Result;
import cz.technecium.openchessdb.db.chess.Board;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/**
 * The "Search games" dialog: every condition a search can have in one place - players, event,
 * site, date, ratings, round, ECO, length, result, annotations and a position.
 */
final class GameSearchDialog {
    private GameSearchDialog() {}

    /**
     * @param start        the conditions the dialog opens with
     * @param mainPosition the position on the main board, offered when the user sets up a position
     * @return the conditions to search with, or null if the user cancelled
     */
    static GameSearch ask(Component parent, GameSearch start, Board mainPosition) {
        return ask(parent, start, mainPosition, new boolean[1]);
    }

    /**
     * @param within set to whether the search is to stay within the games that are listed now
     */
    static GameSearch ask(Component parent, GameSearch start, Board mainPosition, boolean[] within) {
        Form form = new Form(mainPosition);
        form.set(start);
        form.within.setSelected(false);
        Object[] options = {t("search.search"), t("find.reset"), t("swing.cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(parent, form, t("find.title"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (answer == 1) {
                form.set(GameSearch.NONE);
                continue;
            }
            if (answer != 0) {
                return null;
            }
            GameSearch search = form.get();
            String problem = search.problem();
            if (problem == null) {
                within[0] = form.within.isSelected();
                return search;
            }
            JOptionPane.showMessageDialog(parent, problem, t("find.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /**
     * A line of the box of themes.
     *
     * @param theme 0 for no theme, one more than the place of a {@link Theme} for that theme, -1 for the name of a kind of themes
     */
    record ThemeItem(String label, int theme) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** The themes on offer: no theme, then each kind of themes under its name. */
    static ThemeItem[] themes() {
        java.util.List<ThemeItem> items = new java.util.ArrayList<>();
        items.add(new ThemeItem(t("find.theme.none"), 0));
        items.add(new ThemeItem(t("find.theme.kind.structures"), -1));
        items.add(item(t("find.theme.isolated"), Theme.ISOLATED_QUEEN_PAWN));
        items.add(item(t("find.theme.hanging"), Theme.HANGING_PAWNS));
        items.add(item(t("find.theme.bishops"), Theme.OPPOSITE_BISHOPS));
        items.add(new ThemeItem(t("find.theme.kind.endgames"), -1));
        items.add(item(t("find.theme.pawns"), Theme.PAWN_ENDGAME));
        items.add(item(t("find.theme.rooks"), Theme.ROOK_ENDGAME));
        items.add(item(t("find.theme.fourRooks"), Theme.DOUBLE_ROOK_ENDGAME));
        items.add(item(t("find.theme.queens"), Theme.QUEEN_ENDGAME));
        items.add(item(t("find.theme.bishopEndgame"), Theme.BISHOP_ENDGAME));
        items.add(item(t("find.theme.oppositeBishops"), Theme.OPPOSITE_BISHOPS_ENDGAME));
        items.add(item(t("find.theme.knights"), Theme.KNIGHT_ENDGAME));
        items.add(item(t("find.theme.bishopKnight"), Theme.BISHOP_AGAINST_KNIGHT));
        items.add(item(t("find.theme.bishopPair"), Theme.BISHOP_PAIR_ENDGAME));
        items.add(item(t("find.theme.minorsRook"), Theme.TWO_MINORS_AGAINST_ROOK));
        items.add(item(t("find.theme.rookMinor"), Theme.ROOK_AGAINST_MINOR));
        items.add(item(t("find.theme.rookMinorRook"), Theme.ROOK_AND_MINOR_AGAINST_ROOK));
        items.add(item(t("find.theme.queenMinors"), Theme.QUEEN_AGAINST_MINORS));
        items.add(item(t("find.theme.queenRooks"), Theme.QUEEN_AGAINST_TWO_ROOKS));
        items.add(new ThemeItem(t("find.theme.kind.mates"), -1));
        items.add(item(t("find.theme.mate"), Theme.MATE));
        items.add(item(t("find.theme.backRank"), Theme.BACK_RANK_MATE));
        items.add(item(t("find.theme.smothered"), Theme.SMOTHERED_MATE));
        items.add(item(t("find.theme.stalemate"), Theme.STALEMATE));
        items.add(new ThemeItem(t("find.theme.kind.moves"), -1));
        items.add(item(t("find.theme.discoveredCheck"), Theme.DISCOVERED_CHECK));
        items.add(item(t("find.theme.doubleCheck"), Theme.DOUBLE_CHECK));
        items.add(item(t("find.theme.underpromotion"), Theme.UNDERPROMOTION));
        items.add(new ThemeItem(t("find.theme.kind.sacrifices"), -1));
        items.add(item(t("find.theme.queenSacrifice"), Theme.QUEEN_SACRIFICE));
        items.add(item(t("find.theme.rookSacrifice"), Theme.ROOK_SACRIFICE));
        items.add(item(t("find.theme.exchangeSacrifice"), Theme.EXCHANGE_SACRIFICE));
        items.add(item(t("find.theme.bishopSacrifice"), Theme.BISHOP_SACRIFICE));
        items.add(item(t("find.theme.knightSacrifice"), Theme.KNIGHT_SACRIFICE));
        return items.toArray(ThemeItem[]::new);
    }

    private static ThemeItem item(String label, Theme theme) {
        return new ThemeItem(label, theme.ordinal() + 1);
    }

    /** The fields of the dialog. */
    static final class Form extends JPanel {
        final JTextField white = new JTextField(26), black = new JTextField(26);
        final JCheckBox ignoreColours = new JCheckBox(t("find.ignoreColours"));
        final JTextField event = new JTextField(26), site = new JTextField(26);
        final JTextField dateFrom = new JTextField(8), dateTo = new JTextField(8);
        final JTextField eloFrom = new JTextField(5), eloTo = new JTextField(5);
        /** The items are in the order of {@link cz.technecium.openchessdb.db.GameFilter.EloOf}. */
        final JComboBox<String> eloOf = new JComboBox<>(new String[] {t("find.elo.both"), t("find.elo.one"), t("find.elo.average")});
        final JTextField roundFrom = new JTextField(5), roundTo = new JTextField(5);
        final JTextField ecoFrom = new JTextField(5), ecoTo = new JTextField(5);
        final JTextField movesFrom = new JTextField(5), movesTo = new JTextField(5);
        /** In the order the results are offered in; {@link #RESULTS} says which result a box stands for. */
        final JCheckBox[] results = {new JCheckBox("1-0"), new JCheckBox("½-½"), new JCheckBox("0-1"), new JCheckBox("*")};
        private static final Result[] RESULTS = {Result.WHITE_WINS, Result.DRAW, Result.BLACK_WINS, Result.UNKNOWN};
        final JCheckBox comments = new JCheckBox(t("find.comments")), variations = new JCheckBox(t("find.variations"));
        final JCheckBox chess960 = new JCheckBox(t("find.chess960"));
        final JTextField played = new JTextField(26);
        final JTextField material = new JTextField(26);
        final JCheckBox bothSides = new JCheckBox(t("find.played.bothSides"), true);
        /** Not a condition: whether the search looks only at the games the list shows now. */
        final JCheckBox within = new JCheckBox(t("find.within"));
        /** The themes by their kinds: see {@link #themes}. */
        final JComboBox<ThemeItem> theme = new JComboBox<>(new javax.swing.DefaultComboBoxModel<>(themes()) {
            @Override
            public void setSelectedItem(Object item) {
                if (item instanceof ThemeItem chosen && chosen.theme() >= 0) { // the name of a kind is not to be chosen
                    super.setSelectedItem(item);
                }
            }
        });
        private final JLabel positionState = new JLabel();
        private final JButton removePosition = new JButton(t("find.position.remove"));
        private final Board mainPosition;
        private String position;

        Form(Board mainPosition) {
            super(new GridBagLayout());
            this.mainPosition = mainPosition;
            ignoreColours.setToolTipText(t("find.ignoreColours.tip"));
            eloOf.setToolTipText(t("find.elo.tip"));
            dateFrom.setToolTipText(t("find.date.tip"));
            dateTo.setToolTipText(t("find.date.tip"));
            roundFrom.setToolTipText(t("find.round.tip"));
            roundTo.setToolTipText(t("find.round.tip"));
            JButton setPosition = new JButton(t("find.position.set"));
            setPosition.addActionListener(e -> {
                Board startWith = position != null ? Board.fromFen(position) : this.mainPosition;
                String fen = PositionSearchDialog.ask(this, startWith, t("swing.ok"));
                if (fen != null) {
                    setPosition(fen);
                }
            });
            removePosition.addActionListener(e -> setPosition(null));

            int y = 0;
            row(y++, t("data.white"), white);
            row(y++, t("data.black"), black, ignoreColours);
            row(y++, t("data.event"), event);
            row(y++, t("data.site"), site);
            row(y++, t("data.date"), flow(dateFrom, new JLabel("–"), dateTo, new JLabel(t("find.date.hint"))));
            row(y++, t("data.elo"), flow(eloFrom, new JLabel("–"), eloTo, eloOf));
            row(y++, t("data.round"), range(roundFrom, roundTo));
            row(y++, t("data.eco"), range(ecoFrom, ecoTo));
            row(y++, t("find.moves"), range(movesFrom, movesTo));
            row(y++, t("data.result"), flow(results));
            row(y++, t("find.annotations"), flow(comments, variations));
            row(y++, t("find.variant"), flow(chess960));
            played.setToolTipText(t("find.played.tip"));
            theme.setToolTipText(t("find.theme.tip"));
            theme.setMaximumRowCount(24);
            theme.setRenderer(new javax.swing.DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(javax.swing.JList<?> list, Object value, int index, boolean selected,
                        boolean focused) {
                    ThemeItem item = (ThemeItem) value;
                    boolean kind = item.theme() < 0;
                    // in the list the themes stand under their kinds, a step to the right; the box itself shows the theme alone
                    JLabel label = (JLabel) super.getListCellRendererComponent(list, index >= 0 && item.theme() > 0 ? "    " + item.label()
                            : item.label(), index, selected && !kind, focused && !kind);
                    if (kind) {
                        label.setFont(label.getFont().deriveFont(java.awt.Font.BOLD));
                    }
                    return label;
                }
            });
            bothSides.setToolTipText(t("find.played.bothSides.tip"));
            material.setToolTipText(t("find.material.tip"));
            for (javax.swing.JComponent explained : new javax.swing.JComponent[] {played, material, bothSides}) {
                staysWhileRead(explained);
            }
            row(y++, t("find.played"), played);
            row(y++, t("find.material"), material);
            row(y++, "", flow(bothSides));
            row(y++, t("find.theme"), flow(theme));
            row(y++, t("find.position"), flow(positionState, setPosition, removePosition));
            within.setToolTipText(t("find.within.tip"));
            row(y, "", flow(within));
            setPosition(null);
        }

        private void row(int y, String label, Component... fields) {
            GridBagConstraints c = new GridBagConstraints();
            c.insets = new Insets(3, 4, 3, 4);
            c.anchor = GridBagConstraints.WEST;
            c.gridy = y;
            c.gridx = 0;
            add(new JLabel(label), c);
            for (Component field : fields) {
                c.gridx++;
                c.gridwidth = fields.length == 1 ? 2 : 1;
                add(field, c);
            }
        }

        /** Two fields as "from – to". */
        private static JPanel range(JTextField from, JTextField to) {
            return flow(from, new JLabel("–"), to);
        }

        private static JPanel flow(Component... parts) {
            JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            p.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, -6, 0, 0)); // flush with the fields above
            for (Component part : parts) {
                p.add(part);
            }
            return p;
        }

        /** How long a tooltip stays before these pages of help make it stay longer; -1 until one of them is entered. */
        private static int usualDismissDelay = -1;

        /**
         * A tooltip that is a page of help stays for as long as the mouse is over its component, not for the
         * usual four seconds - and the usual is back when the mouse leaves or the component is gone from the screen.
         */
        private static void staysWhileRead(javax.swing.JComponent component) {
            component.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    javax.swing.ToolTipManager tips = javax.swing.ToolTipManager.sharedInstance();
                    if (usualDismissDelay < 0) {
                        usualDismissDelay = tips.getDismissDelay();
                    }
                    tips.setDismissDelay(10 * 60 * 1000);
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    usualTooltips();
                }
            });
            // a dialog closed from the keyboard sends no mouse out of the field
            component.addHierarchyListener(e -> {
                if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && !component.isShowing()) {
                    usualTooltips();
                }
            });
        }

        private static void usualTooltips() {
            if (usualDismissDelay >= 0) {
                javax.swing.ToolTipManager.sharedInstance().setDismissDelay(usualDismissDelay);
            }
        }

        /** The theme chosen: 0 for none, else one more than its place among the themes. */
        int theme() {
            return ((ThemeItem) theme.getSelectedItem()).theme();
        }

        void setTheme(int chosen) {
            for (int i = 0; i < theme.getItemCount(); i++) {
                if (theme.getItemAt(i).theme() == chosen) {
                    theme.setSelectedIndex(i);
                }
            }
        }

        void setPosition(String fen) {
            position = fen;
            positionState.setText(fen == null ? t("find.position.none") : t("find.position.given"));
            positionState.setToolTipText(fen);
            removePosition.setEnabled(fen != null);
        }

        void set(GameSearch s) {
            white.setText(s.white());
            black.setText(s.black());
            ignoreColours.setSelected(s.ignoreColours());
            event.setText(s.event());
            site.setText(s.site());
            dateFrom.setText(s.dateFrom());
            dateTo.setText(s.dateTo());
            eloFrom.setText(s.eloFrom());
            eloTo.setText(s.eloTo());
            eloOf.setSelectedIndex(s.eloOf());
            roundFrom.setText(s.roundFrom());
            roundTo.setText(s.roundTo());
            ecoFrom.setText(s.ecoFrom());
            ecoTo.setText(s.ecoTo());
            movesFrom.setText(s.movesFrom());
            movesTo.setText(s.movesTo());
            for (int i = 0; i < results.length; i++) {
                results[i].setSelected((s.results() & 1 << RESULTS[i].ordinal()) != 0);
            }
            comments.setSelected(s.comments());
            variations.setSelected(s.variations());
            chess960.setSelected(s.chess960());
            played.setText(GameSearch.inLocalLetters(s.played()));
            material.setText(GameSearch.materialInLocalLetters(s.material()));
            bothSides.setSelected(s.bothSides());
            setTheme(s.theme());
            setPosition(s.position());
        }

        GameSearch get() {
            int mask = 0;
            for (int i = 0; i < results.length; i++) {
                if (results[i].isSelected()) {
                    mask |= 1 << RESULTS[i].ordinal();
                }
            }
            return new GameSearch(text(white), text(black), ignoreColours.isSelected(), text(event), text(site),
                    text(dateFrom), text(dateTo), text(eloFrom), text(eloTo), eloOf.getSelectedIndex(),
                    text(roundFrom), text(roundTo), text(ecoFrom), text(ecoTo), text(movesFrom), text(movesTo),
                    mask, comments.isSelected(), variations.isSelected(), chess960.isSelected(), position, GameSearch.inPgnLetters(text(played)),
                    theme(), bothSides.isSelected(), GameSearch.materialAsTyped(text(material)));
        }

        private static String text(JTextField field) {
            return field.getText().trim();
        }
    }
}

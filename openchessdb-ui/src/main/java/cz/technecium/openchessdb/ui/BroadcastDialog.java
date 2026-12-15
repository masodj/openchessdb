package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.source.Broadcasts;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

/**
 * Asks which round of a broadcast of Lichess to follow: one of the broadcasts Lichess shows, with
 * its rounds, or one whose address the user has from the browser.
 */
final class BroadcastDialog {
    /**
     * What the user chose: an address typed in, or a round of the list with its name; one of
     * {@code address} and {@code round} is null.
     */
    record Choice(String address, String round, String name) {}

    private BroadcastDialog() {}

    /**
     * @param token opens the place where the access token is given
     * @return null if the user gave up
     */
    /**
     * What the dialog shows: the address on top, the broadcasts on the left - a wide column, for
     * their names are long - their rounds on the right, and below what is going on and the token.
     */
    static JPanel content(JTextField address, JList<Broadcasts.Broadcast> tournament, JList<Broadcasts.Round> round, JLabel state,
            JButton tokenButton) {
        JPanel top = new JPanel(new BorderLayout(6, 0));
        top.add(new JLabel(t("broadcast.address")), BorderLayout.WEST);
        top.add(address, BorderLayout.CENTER);
        JScrollPane left = new JScrollPane(tournament), right = new JScrollPane(round);
        left.setPreferredSize(new Dimension(600, 480));
        right.setPreferredSize(new Dimension(320, 480));
        javax.swing.JSplitPane lists = new javax.swing.JSplitPane(javax.swing.JSplitPane.HORIZONTAL_SPLIT, left, right);
        lists.setResizeWeight(0.65); // of a larger dialog the names get the most
        lists.setBorder(null);
        JPanel bottom = new JPanel(new BorderLayout(8, 0));
        bottom.add(state, BorderLayout.CENTER);
        bottom.add(tokenButton, BorderLayout.EAST);
        JPanel p = new JPanel(new BorderLayout(0, 8));
        p.add(top, BorderLayout.NORTH);
        p.add(lists, BorderLayout.CENTER);
        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    static Choice ask(Component parent, Runnable token) {
        JTextField address = new JTextField(36);
        DefaultListModel<Broadcasts.Broadcast> broadcasts = new DefaultListModel<>();
        DefaultListModel<Broadcasts.Round> rounds = new DefaultListModel<>();
        JList<Broadcasts.Broadcast> tournament = new JList<>(broadcasts);
        JList<Broadcasts.Round> round = new JList<>(rounds);
        tournament.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        round.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tournament.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                Broadcasts.Broadcast b = (Broadcasts.Broadcast) value;
                String text = b.live() ? t("broadcast.live", b.name()) : b.name();
                JLabel cell = (JLabel) super.getListCellRendererComponent(list, text, index, selected, focus);
                cell.setToolTipText(text); // a name longer than the column is read there
                return cell;
            }
        });
        round.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focus) {
                String text = roundText((Broadcasts.Round) value);
                JLabel cell = (JLabel) super.getListCellRendererComponent(list, text, index, selected, focus);
                cell.setToolTipText(text);
                return cell;
            }
        });
        tournament.addListSelectionListener(e -> {
            rounds.clear();
            Broadcasts.Broadcast chosen = tournament.getSelectedValue();
            if (chosen != null) {
                chosen.rounds().forEach(rounds::addElement);
                round.setSelectedValue(chosen.round(), true); // the one going on, or the last one played
            }
        });
        JLabel state = new JLabel(t("broadcast.loading"));
        new SwingWorker<List<Broadcasts.Broadcast>, Void>() {
            @Override
            protected List<Broadcasts.Broadcast> doInBackground() throws Exception {
                return Broadcasts.list(AboutDialog.version());
            }

            @Override
            protected void done() {
                try {
                    get().forEach(broadcasts::addElement);
                    state.setText(broadcasts.isEmpty() ? t("broadcast.none") : " ");
                    if (!broadcasts.isEmpty()) {
                        tournament.setSelectedIndex(0);
                    }
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    state.setText(t("broadcast.list.failed", String.valueOf(cause.getMessage())));
                }
            }
        }.execute();

        JButton tokenButton = new JButton(t("action.lichessToken"));
        tokenButton.addActionListener(e -> token.run());
        JPanel p = content(address, tournament, round, state, tokenButton);
        // the dialog can be made larger still: the lists take what there is
        p.addHierarchyListener(e -> {
            if (SwingUtilities.getWindowAncestor(p) instanceof java.awt.Dialog dialog && !dialog.isResizable()) {
                dialog.setResizable(true);
            }
        });

        boolean[] picked = {false};
        round.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && round.getSelectedValue() != null) {
                    picked[0] = true; // a double click on a round is the choice
                    Window dialog = SwingUtilities.getWindowAncestor(p);
                    if (dialog != null) {
                        dialog.dispose();
                    }
                }
            }
        });
        Object[] options = {t("broadcast.follow"), t("swing.cancel")};
        int answer = JOptionPane.showOptionDialog(parent, p, t("action.broadcast"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (answer != 0 && !picked[0]) {
            return null;
        }
        return choice(address.getText(), picked[0], tournament.getSelectedValue(), round.getSelectedValue());
    }

    /**
     * What the dialog was left with means: an address that was typed in counts before the lists,
     * unless a round was picked there by a double click.
     */
    static Choice choice(String address, boolean picked, Broadcasts.Broadcast tournament, Broadcasts.Round round) {
        if (!picked && address != null && !address.isBlank()) {
            return new Choice(address.strip(), null, null);
        }
        if (round == null) {
            return null;
        }
        return new Choice(null, round.id(), Broadcasts.name(tournament == null ? "" : tournament.name(), round.name()));
    }

    /** A round as the list shows it: its name, and whether it is being played, is over or when it begins. */
    static String roundText(Broadcasts.Round round) {
        if (round.ongoing()) {
            return t("broadcast.round.live", round.name());
        }
        if (round.finished()) {
            return t("broadcast.round.over", round.name());
        }
        if (round.startsAt() > 0) {
            String when = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(cz.technecium.openchessdb.Texts.language()) // as the language of the application writes dates
                    .format(Instant.ofEpochMilli(round.startsAt()).atZone(ZoneId.systemDefault()));
            return t("broadcast.round.starts", round.name(), when);
        }
        return round.name();
    }
}

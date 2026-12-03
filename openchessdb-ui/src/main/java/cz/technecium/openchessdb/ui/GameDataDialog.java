package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Map;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextField;

/** Dialog for a game's data: players, event, date, result and the like. Edits the PGN tags in place. */
final class GameDataDialog {
    private static final String[] RESULTS = {"*", "1-0", "0-1", "1/2-1/2"};

    private GameDataDialog() {}

    /**
     * Shows the dialog and, if confirmed, writes the fields back into {@code tags}.
     *
     * @return true if the user confirmed and something changed
     */
    static boolean edit(Component parent, Map<String, String> tags) {
        JTextField white = field(tags, "White", 26), black = field(tags, "Black", 26);
        JTextField whiteElo = field(tags, "WhiteElo", 5), blackElo = field(tags, "BlackElo", 5);
        JTextField event = field(tags, "Event", 26), site = field(tags, "Site", 26);
        JTextField date = field(tags, "Date", 10), round = field(tags, "Round", 5), eco = field(tags, "ECO", 5);
        JComboBox<String> result = new JComboBox<>(RESULTS);
        String oldResult = tags.getOrDefault("Result", "*");
        if (!java.util.List.of(RESULTS).contains(oldResult)) {
            result.addItem(oldResult); // an unusual result stays unless the user picks another one
        }
        result.setSelectedItem(oldResult);

        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.anchor = GridBagConstraints.WEST;
        row(p, c, 0, t("data.white"), white, t("data.elo"), whiteElo);
        row(p, c, 1, t("data.black"), black, t("data.elo"), blackElo);
        row(p, c, 2, t("data.event"), event, t("data.round"), round);
        row(p, c, 3, t("data.site"), site, t("data.eco"), eco);
        row(p, c, 4, t("data.date"), date, t("data.result"), result);
        c.gridx = 1;
        c.gridy = 5;
        c.gridwidth = 3;
        p.add(new JLabel(t("data.dateHint")), c);

        while (true) {
            int answer = JOptionPane.showConfirmDialog(parent, p, t("data.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (answer != JOptionPane.OK_OPTION) {
                return false;
            }
            String problem = problem(date.getText().trim(), whiteElo.getText().trim(), blackElo.getText().trim(), eco.getText().trim());
            if (problem == null) {
                break;
            }
            JOptionPane.showMessageDialog(parent, problem, t("data.title"), JOptionPane.WARNING_MESSAGE);
        }
        boolean changed = put(tags, "White", white.getText(), "?");
        changed |= put(tags, "Black", black.getText(), "?");
        changed |= put(tags, "Event", event.getText(), "?");
        changed |= put(tags, "Site", site.getText(), "?");
        changed |= put(tags, "Date", date.getText(), "????.??.??");
        changed |= put(tags, "Round", round.getText(), "?");
        changed |= put(tags, "Result", (String) result.getSelectedItem(), "*");
        changed |= put(tags, "WhiteElo", whiteElo.getText(), null);
        changed |= put(tags, "BlackElo", blackElo.getText(), null);
        changed |= put(tags, "ECO", eco.getText().toUpperCase(), null);
        return changed;
    }

    private static JTextField field(Map<String, String> tags, String tag, int columns) {
        String v = tags.getOrDefault(tag, "");
        return new JTextField(v.equals("?") || v.equals("????.??.??") ? "" : v, columns);
    }

    private static void row(JPanel p, GridBagConstraints c, int y, String l1, Component f1, String l2, Component f2) {
        c.gridy = y;
        c.gridwidth = 1;
        c.gridx = 0;
        p.add(new JLabel(l1), c);
        c.gridx = 1;
        p.add(f1, c);
        c.gridx = 2;
        p.add(new JLabel(l2), c);
        c.gridx = 3;
        p.add(f2, c);
    }

    /** What is wrong with the input, or null. */
    static String problem(String date, String whiteElo, String blackElo, String eco) {
        if (!date.isEmpty() && !date.matches("(\\d{4}|\\?{4})(\\.(\\d{2}|\\?\\?)(\\.(\\d{2}|\\?\\?))?)?")) {
            return t("data.problem.date");
        }
        for (String elo : new String[] {whiteElo, blackElo}) {
            if (!elo.isEmpty() && !elo.matches("\\d{1,4}")) {
                return t("data.problem.elo");
            }
        }
        if (!eco.isEmpty() && !eco.matches("[A-Ea-e]\\d\\d")) {
            return t("data.problem.eco");
        }
        return null;
    }

    /** Stores a field; an empty one becomes {@code whenEmpty}, or the tag is removed if that is null. */
    private static boolean put(Map<String, String> tags, String tag, String text, String whenEmpty) {
        String value = text.trim();
        if (tag.equals("Date") && value.matches("\\d{4}")) {
            value += ".??.??";
        } else if (tag.equals("Date") && value.matches("\\d{4}\\.\\d{2}")) {
            value += ".??";
        }
        if (value.isEmpty()) {
            value = whenEmpty;
        }
        String old = tags.get(tag);
        if (value == null) {
            return tags.remove(tag) != null;
        }
        tags.put(tag, value);
        return !value.equals(old);
    }
}

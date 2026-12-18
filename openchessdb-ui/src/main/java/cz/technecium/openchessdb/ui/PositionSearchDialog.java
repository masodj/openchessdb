package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.OpenChessDB;
import java.awt.Component;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JOptionPane;

/** The "Search position" dialog: set a position up, or take the one from the main board, and search for it. */
final class PositionSearchDialog {
    /** Preferences: the positions taken from the dialog last, the latest first, one FEN on a line. */
    private static final String RECENT = "positions.recent";

    private PositionSearchDialog() {}

    private static List<String> recent() {
        try {
            String stored = Preferences.userNodeForPackage(OpenChessDB.class).get(RECENT, "");
            return stored.isBlank() ? List.of() : List.of(stored.split("\n"));
        } catch (RuntimeException e) { // no preferences on this machine: nothing is remembered
            return List.of();
        }
    }

    private static void store(List<String> positions) {
        try {
            Preferences.userNodeForPackage(OpenChessDB.class).put(RECENT, String.join("\n", positions));
        } catch (RuntimeException e) {
            // the next dialog begins without them
        }
    }

    /**
     * @param mainPosition the position currently on the main board; the dialog starts with it
     * @return the FEN of the position to search for, or null if the user cancelled
     */
    static String ask(Component parent, Board mainPosition) {
        return ask(parent, mainPosition, t("search.search"));
    }

    /** @param confirm the text of the button that takes the position */
    static String ask(Component parent, Board mainPosition, String confirm) {
        return ask(parent, mainPosition, confirm, t("search.title"));
    }

    /** @param title the title of the dialog */
    static String ask(Component parent, Board mainPosition, String confirm, String title) {
        PositionEditor editor = new PositionEditor(mainPosition);
        List<String> recent = recent();
        editor.setRecent(recent);
        Object[] options = {confirm, t("swing.cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(parent, editor, title, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (answer != 0) {
                return null;
            }
            String problem = editor.problem();
            if (problem == null) {
                store(PositionEditor.remembered(recent, editor.fen()));
                return editor.fen();
            }
            editor.showProblem(problem);
        }
    }
}

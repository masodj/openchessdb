package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import java.awt.Component;
import javax.swing.JOptionPane;

/** The "Search position" dialog: set a position up, or take the one from the main board, and search for it. */
final class PositionSearchDialog {
    private PositionSearchDialog() {}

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
        Object[] options = {confirm, t("swing.cancel")};
        while (true) {
            int answer = JOptionPane.showOptionDialog(parent, editor, title, JOptionPane.DEFAULT_OPTION,
                    JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
            if (answer != 0) {
                return null;
            }
            String problem = editor.problem();
            if (problem == null) {
                return editor.fen();
            }
            editor.showProblem(problem);
        }
    }
}

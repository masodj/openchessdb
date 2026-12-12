package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.engine.EngineConfig;
import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.JPanel;

/** The kibitzers that are open, one below the other; all of them follow the position on the board. */
public final class KibitzerArea extends JPanel {
    /** The height one kibitzer gets when there is room, and the height of the empty area. */
    static final int KIBITZER_HEIGHT = 130, EMPTY_HEIGHT = 34;

    private final List<KibitzerPanel> kibitzers = new ArrayList<>();
    private final JPanel stack = new JPanel(new GridLayout(0, 1));
    private final JLabel none = new JLabel(t("kib.none"), JLabel.CENTER);
    private Board position = Board.start();
    private Runnable onCountChange = () -> {};
    private java.util.function.BiConsumer<Board, List<Integer>> onLine = (from, moves) -> {};

    public KibitzerArea() {
        super(new BorderLayout());
        none.setEnabled(false);
        setBorder(cz.technecium.openchessdb.Theme.topLine());
        add(none, BorderLayout.CENTER);
    }

    /** Called after a kibitzer was added or closed. */
    public void onCountChange(Runnable listener) {
        onCountChange = listener;
    }

    /** Called when the user clicks a line of a kibitzer, with the position it starts from and its moves. */
    public void onLine(java.util.function.BiConsumer<Board, List<Integer>> listener) {
        onLine = listener;
    }

    /** Opens a kibitzer for the engine; it does not analyse until it is switched on. */
    public KibitzerPanel add(EngineConfig engine) {
        KibitzerPanel[] opened = new KibitzerPanel[1];
        opened[0] = new KibitzerPanel(engine, () -> remove(opened[0]), (from, moves) -> onLine.accept(from, moves));
        opened[0].setPosition(position);
        kibitzers.add(opened[0]);
        stack.add(opened[0]);
        changed();
        return opened[0];
    }

    private void remove(KibitzerPanel kibitzer) {
        kibitzers.remove(kibitzer);
        stack.remove(kibitzer);
        changed();
    }

    private void changed() {
        remove(kibitzers.isEmpty() ? stack : none);
        add(kibitzers.isEmpty() ? none : stack, BorderLayout.CENTER);
        revalidate();
        repaint();
        onCountChange.run();
    }

    /** The open kibitzers, from the top. */
    public List<KibitzerPanel> kibitzers() {
        return List.copyOf(kibitzers);
    }

    /** The height that shows every kibitzer comfortably. */
    public int wantedHeight() {
        return kibitzers.isEmpty() ? EMPTY_HEIGHT : kibitzers.size() * KIBITZER_HEIGHT;
    }

    /** Writes the lines of all kibitzers again, after the way moves are written changed. */
    void rewrite() {
        for (KibitzerPanel k : kibitzers) {
            k.rewrite();
        }
    }

    /** The position all kibitzers analyse from now on. */
    public void setPosition(Board board) {
        position = board;
        for (KibitzerPanel k : kibitzers) {
            k.setPosition(board);
        }
    }

    public boolean anyRunning() {
        return kibitzers.stream().anyMatch(KibitzerPanel::isRunning);
    }

    /** Switches all kibitzers on, or all of them off. */
    public void setAllRunning(boolean on) {
        for (KibitzerPanel k : kibitzers) {
            if (k.isRunning() != on) {
                k.setRunning(on);
            }
        }
    }

    /** Stops and closes all kibitzers. */
    public void closeAll() {
        for (KibitzerPanel k : kibitzers) {
            k.shutdown();
        }
        kibitzers.clear();
        stack.removeAll();
        changed();
    }

    /** Stops all engine processes; call when the application ends. */
    public void shutdown() {
        for (KibitzerPanel k : kibitzers) {
            k.shutdown();
        }
    }
}

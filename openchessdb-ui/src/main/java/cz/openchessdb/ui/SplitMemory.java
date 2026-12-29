package cz.openchessdb.ui;

import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.prefs.Preferences;
import javax.swing.JSplitPane;
import javax.swing.plaf.basic.BasicSplitPaneUI;

/**
 * Remembers where the user put the divider of a split pane, and puts it there again: in the same
 * pane the next time the program runs, and in the other panes of its kind - a new game does not
 * jump back to where the program would put it.
 *
 * <p>What is kept is the share of the pane before the divider, so it fits a window of another
 * size; the pane then grows and shrinks by the same share. Only what the user does to the
 * divider is kept, not what a window does to it by changing its size.
 */
final class SplitMemory {
    private static final double LEAST = 0.1, MOST = 0.9;

    private final JSplitPane split;
    private final String key;
    private final Runnable moved;
    private boolean placed;

    private SplitMemory(JSplitPane split, String key, Runnable moved) {
        this.split = split;
        this.key = key;
        this.moved = moved;
    }

    private static Preferences prefs() {
        return Preferences.userRoot().node("cz/openchessdb");
    }

    /** The share that is kept under the key; a negative number if none is. */
    static double kept(String key) {
        double share = prefs().getDouble(key, -1);
        return share < 0 ? -1 : Math.max(LEAST, Math.min(MOST, share));
    }

    /**
     * Has the pane keep its divider under the key.
     *
     * @param moved told when the user moved the divider, after it was kept; may be null
     */
    static SplitMemory keep(JSplitPane split, String key, Runnable moved) {
        SplitMemory memory = new SplitMemory(split, key, moved);
        memory.listen();
        // a new look brings a new divider: it is listened to as well
        split.addPropertyChangeListener("UI", e -> memory.listen());
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (!memory.placed) {
                    memory.place(); // the first time the pane has a size
                }
            }
        });
        memory.place();
        return memory;
    }

    private void listen() {
        listen(split, this::userMoved);
    }

    /** Has the action run whenever the user lets go of the divider of the pane, under every look. */
    static void onUserMove(JSplitPane split, Runnable action) {
        listen(split, action);
        split.addPropertyChangeListener("UI", e -> listen(split, action));
    }

    private static void listen(JSplitPane split, Runnable action) {
        if (split.getUI() instanceof BasicSplitPaneUI ui && ui.getDivider() != null) {
            ui.getDivider().addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    action.run();
                }
            });
        }
    }

    JSplitPane pane() {
        return split;
    }

    private int room() {
        return (split.getOrientation() == JSplitPane.HORIZONTAL_SPLIT ? split.getWidth() : split.getHeight()) - split.getDividerSize();
    }

    /** Puts the divider where it is kept, if it is and the pane has a size. */
    void place() {
        double share = kept(key);
        if (share < 0) {
            placed = true; // nothing to place: the pane is as the program lays it out
            return;
        }
        split.setResizeWeight(share);
        if (room() > 0) {
            split.setDividerLocation((int) Math.round(room() * share));
            placed = true;
        }
    }

    /** The user let go of the divider: where it is now is kept. */
    void userMoved() {
        if (room() <= 0) {
            return;
        }
        double share = Math.max(LEAST, Math.min(MOST, split.getDividerLocation() / (double) room()));
        prefs().putDouble(key, share);
        split.setResizeWeight(share);
        placed = true;
        if (moved != null) {
            moved.run();
        }
    }
}

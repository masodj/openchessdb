package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.prefs.Preferences;
import javax.swing.JPanel;
import javax.swing.JSplitPane;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** A divider stays where the user put it: in the pane, in the next of its kind, and the next time. */
class SplitMemoryTest {
    private static final String KEY = "split.test";

    @AfterEach
    void forget() {
        Preferences.userRoot().node("cz/openchessdb").remove(KEY);
    }

    private static JSplitPane pane(int orientation, int width, int height) {
        JSplitPane split = new JSplitPane(orientation, new JPanel(), new JPanel());
        split.setSize(width, height);
        split.doLayout();
        return split;
    }

    @Test
    void whereTheUserPutTheDividerIsKeptAndUsedInTheNextPane() {
        assertTrue(SplitMemory.kept(KEY) < 0, "nothing kept yet");
        JSplitPane first = pane(JSplitPane.HORIZONTAL_SPLIT, 1000, 600);
        first.setResizeWeight(0.5);
        int[] told = {0};
        SplitMemory memory = SplitMemory.keep(first, KEY, () -> told[0]++);
        assertEquals(0.5, first.getResizeWeight(), "as the program lays it out, while nothing is kept");
        int room = 1000 - first.getDividerSize();
        first.setDividerLocation(room * 3 / 10);
        memory.userMoved();
        assertEquals(0.3, SplitMemory.kept(KEY), 0.005);
        assertEquals(1, told[0], "the others of its kind are told");
        assertEquals(0.3, first.getResizeWeight(), 0.005, "the pane grows by that share from now on");

        // another pane of the kind - a new game, a window of another size - takes it over
        JSplitPane second = pane(JSplitPane.HORIZONTAL_SPLIT, 1600, 900);
        SplitMemory other = SplitMemory.keep(second, KEY, null);
        assertEquals((1600 - second.getDividerSize()) * 0.3, second.getDividerLocation(), 2);
        assertEquals(0.3, second.getResizeWeight(), 0.005);

        // moved in one, the others are placed anew
        second.setDividerLocation((1600 - second.getDividerSize()) / 2);
        other.userMoved();
        memory.place();
        assertEquals(room * 0.5, first.getDividerLocation(), 2);
    }

    @Test
    void aPaneWithoutASizeIsPlacedWhenItGetsOne() {
        Preferences.userRoot().node("cz/openchessdb").putDouble(KEY, 0.25);
        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JPanel(), new JPanel());
        SplitMemory memory = SplitMemory.keep(split, KEY, null);
        assertEquals(0.25, split.getResizeWeight(), 0.001);
        split.setSize(800, 1000);
        split.doLayout();
        memory.place();
        assertEquals((1000 - split.getDividerSize()) * 0.25, split.getDividerLocation(), 2, "of the height, in a pane that is split across");
    }

    @Test
    void aDividerAtTheVeryEdgeIsNotKeptThere() {
        JSplitPane split = pane(JSplitPane.HORIZONTAL_SPLIT, 1000, 600);
        SplitMemory memory = SplitMemory.keep(split, KEY, null);
        split.setDividerLocation(0);
        memory.userMoved();
        assertEquals(0.1, SplitMemory.kept(KEY), 0.001, "something of both sides stays to be seen");
        Preferences.userRoot().node("cz/openchessdb").putDouble(KEY, 7);
        assertEquals(0.9, SplitMemory.kept(KEY), 0.001, "and what was kept wrongly is put right");
    }
}

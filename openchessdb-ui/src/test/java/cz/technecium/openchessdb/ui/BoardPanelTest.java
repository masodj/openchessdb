package cz.technecium.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.technecium.openchessdb.model.MoveNode.Mark;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BoardPanelTest {
    private final BoardPanel board = new BoardPanel();
    private final List<List<Mark>> told = new ArrayList<>();

    /** The middle of a square of a board of 400 points, White at the bottom. */
    private static int[] at(String square) {
        return new int[] {(square.charAt(0) - 'a') * 50 + 25, ('8' - square.charAt(1)) * 50 + 25};
    }

    private void mouse(int id, String square, int keys) {
        int[] p = at(square);
        int held = id == MouseEvent.MOUSE_RELEASED ? keys : keys | InputEvent.BUTTON3_DOWN_MASK;
        board.dispatchEvent(new MouseEvent(board, id, 0, held, p[0], p[1], 1, false, MouseEvent.BUTTON3));
    }

    /** Presses the right button on one square and lets it go on another. */
    private void draw(String from, String to, int keys) {
        mouse(MouseEvent.MOUSE_PRESSED, from, keys);
        if (!from.equals(to)) {
            mouse(MouseEvent.MOUSE_DRAGGED, to, keys);
        }
        mouse(MouseEvent.MOUSE_RELEASED, to, keys);
    }

    @Test
    void arrowsAndSquaresAreDrawnWithTheRightButton() {
        board.setSize(400, 400);
        board.setMarkListener(told::add);

        draw("e2", "e4", 0);
        assertEquals(List.of(new Mark('Y', 12, 28)), told.get(0), "orange without a key");
        draw("g1", "f3", InputEvent.SHIFT_DOWN_MASK);
        draw("d1", "h5", InputEvent.CTRL_DOWN_MASK);
        draw("f1", "c4", InputEvent.ALT_DOWN_MASK);
        draw("f7", "f7", 0);
        draw("e5", "e5", InputEvent.SHIFT_DOWN_MASK);
        assertEquals(List.of(new Mark('Y', 12, 28), new Mark('G', 6, 21), new Mark('R', 3, 39), new Mark('B', 5, 26),
                new Mark('R', 53, -1), new Mark('G', 36, -1)), told.get(told.size() - 1));

        // the same again takes it away; in another colour it changes the colour
        draw("e2", "e4", 0);
        draw("f7", "f7", 0);
        draw("g1", "f3", InputEvent.CTRL_DOWN_MASK);
        assertEquals(List.of(new Mark('R', 6, 21), new Mark('R', 3, 39), new Mark('B', 5, 26), new Mark('G', 36, -1)),
                told.get(told.size() - 1));
        draw("e4", "e2", 0);
        assertEquals(5, told.get(told.size() - 1).size(), "the other way round is another arrow");

        // with the board turned the squares are where they are seen; and what is shown can be painted
        board.setFlipped(true);
        board.setMarks(List.of());
        draw("h8", "h8", 0); // where a1 is now
        assertEquals(List.of(new Mark('R', 0, -1)), told.get(told.size() - 1));
        board.setMarks(List.of(new Mark('G', 12, 28), new Mark('Y', 6, 21), new Mark('B', 0, -1), new Mark('Q', 1, 18)));
        BufferedImage image = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
        board.paint(image.getGraphics());
        int green = image.getRGB(at("d6")[0], at("d6")[1]); // e3 as White sees it: the shaft of the arrow e2-e4
        assertEquals(true, (green >> 8 & 0xff) > (green >> 16 & 0xff) && (green >> 8 & 0xff) > (green & 0xff), "green over the square");
    }
}

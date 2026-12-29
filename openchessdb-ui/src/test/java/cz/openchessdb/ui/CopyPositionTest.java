package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.openchessdb.db.chess.Board;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.Test;

/** The board for the clipboard, as a picture. */
class CopyPositionTest {
    @Test
    void thePictureIsTheBoardAsItIsShownAndAlwaysOfTheSameSize() {
        BoardPanel board = new BoardPanel();
        board.setSize(520, 400); // wider than high: what is around the squares is not in the picture
        board.setPosition(Board.start(), -1, -1);
        BufferedImage picture = board.picture();
        assertEquals(BoardPanel.PICTURE_SIDE, picture.getWidth());
        assertEquals(BoardPanel.PICTURE_SIDE, picture.getHeight());
        // a8 is a light square with a rook on it, a6 a light square without: the corner of both is the colour of the square
        assertEquals(picture.getRGB(2, 2), picture.getRGB(2, 202), "two light squares");
        assertNotEquals(picture.getRGB(2, 2), picture.getRGB(102, 2), "a light and a dark one");
        assertNotEquals(picture.getRGB(50, 50), picture.getRGB(50, 250), "a piece in the middle of a8, none on a6");
        // a small board of a multiboard, or one not shown yet, gives the very same picture
        BoardPanel small = new BoardPanel();
        small.setSize(160, 160);
        small.setPosition(Board.start(), -1, -1);
        BufferedImage same = small.picture();
        assertEquals(BoardPanel.PICTURE_SIDE, same.getWidth());
        for (int at = 10; at < BoardPanel.PICTURE_SIDE; at += 37) {
            assertEquals(picture.getRGB(at, at), same.getRGB(at, at), "at " + at);
            assertEquals(picture.getRGB(at, 60), same.getRGB(at, 60), "in the eighth rank at " + at);
        }
        // and the board on the screen is as it was
        assertEquals(160, small.getWidth());
    }

    @Test
    void thePictureIsOfferedAsAPictureOnly() throws Exception {
        BufferedImage picture = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        GamePane.PictureOnClipboard offered = new GamePane.PictureOnClipboard(picture);
        assertArrayEquals(new DataFlavor[] {DataFlavor.imageFlavor}, offered.getTransferDataFlavors());
        assertSame(picture, offered.getTransferData(DataFlavor.imageFlavor));
        assertTrue(offered.isDataFlavorSupported(DataFlavor.imageFlavor));
        assertFalse(offered.isDataFlavorSupported(DataFlavor.stringFlavor));
        assertThrows(UnsupportedFlavorException.class, () -> offered.getTransferData(DataFlavor.stringFlavor));
    }
}

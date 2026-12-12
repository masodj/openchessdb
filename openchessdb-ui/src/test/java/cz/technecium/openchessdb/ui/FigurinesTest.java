package cz.technecium.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.Texts;
import java.awt.Font;
import org.junit.jupiter.api.Test;

class FigurinesTest {
    @Test
    void theFontThatComesWithTheApplicationHasTheFigurines() {
        assertEquals("DejaVu Sans", Figurines.family());
        Font letters = new Font(Font.SERIF, Font.BOLD, 10);
        Font beside = Figurines.beside(letters);
        assertEquals("DejaVu Sans", beside.getFamily());
        assertEquals(13f, beside.getSize2D(), 0.01, "larger than the letters it stands beside");
        assertFalse(beside.isBold());
        assertEquals(-1, beside.canDisplayUpTo("\u2654\u2655\u2656\u2657\u2658"), "all five");
        assertTrue(Figurines.is('\u2658'));
        assertFalse(Figurines.is('N'));
    }

    @Test
    void aTextOfMovesChangesItsFontOnlyWhileFigurinesAreOn() {
        Font usual = new Font(Font.DIALOG, Font.PLAIN, 12);
        try {
            assertSame(usual, Figurines.forMoves(usual));
            Texts.setFigurines(true);
            Font moves = Figurines.forMoves(usual);
            assertEquals("DejaVu Sans", moves.getFamily());
            assertEquals(12f, moves.getSize2D(), 0.01);
        } finally {
            Texts.setFigurines(false);
        }
    }
}

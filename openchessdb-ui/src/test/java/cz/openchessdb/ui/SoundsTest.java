package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SoundsTest {
    @Test
    void theWayAMoveIsWrittenSaysHowItSounds() {
        assertEquals(Sounds.Kind.MOVE, Sounds.of("Nf3"));
        assertEquals(Sounds.Kind.MOVE, Sounds.of("O-O"));
        assertEquals(Sounds.Kind.CAPTURE, Sounds.of("exd5"));
        assertEquals(Sounds.Kind.CAPTURE, Sounds.of("Bxf7+"), "a check sounds like any move");
        assertEquals(Sounds.Kind.MOVE, Sounds.of("Qh5+"));
        assertEquals(Sounds.Kind.MATE, Sounds.of("Qxf7#"));
        assertEquals(Sounds.Kind.MOVE, Sounds.of(null));
    }

    @Test
    void everySoundIsShortLoudEnoughAndEndsInSilence() {
        for (Sounds.Kind kind : Sounds.Kind.values()) {
            byte[] data = Sounds.samples(kind);
            assertEquals(0, data.length % 2, kind.name());
            double seconds = data.length / 2 / 44100.0;
            assertTrue(seconds > 0.05 && seconds < 0.5, kind + " lasts " + seconds);
            int peak = 0;
            for (int i = 0; i < data.length; i += 2) {
                peak = Math.max(peak, Math.abs((short) (data[i] & 0xff | data[i + 1] << 8)));
            }
            assertTrue(peak > 20000 && peak <= Short.MAX_VALUE, kind + " peaks at " + peak);
            int end = Math.abs((short) (data[data.length - 2] & 0xff | data[data.length - 1] << 8));
            assertTrue(end < 300, kind + " ends at " + end);
        }
        assertTrue(Sounds.samples(Sounds.Kind.MATE).length > Sounds.samples(Sounds.Kind.MOVE).length);
        assertTrue(Sounds.samples(Sounds.Kind.HAND).length > Sounds.samples(Sounds.Kind.MESSAGE).length, "a hand asks for more attention");
    }

    @Test
    void theSoundsOfALessonHaveASwitchOfTheirOwn() {
        boolean board = Sounds.on(), lesson = Sounds.lessonOn();
        try {
            assertTrue(Sounds.Kind.MESSAGE.lesson() && Sounds.Kind.HAND.lesson());
            assertTrue(!Sounds.Kind.MOVE.lesson() && !Sounds.Kind.CAPTURE.lesson() && !Sounds.Kind.MATE.lesson());
            Sounds.save(false);
            Sounds.saveLesson(true);
            Sounds.last = null;
            Sounds.play(Sounds.Kind.MOVE);
            assertEquals(null, Sounds.last, "the board is silent");
            Sounds.play(Sounds.Kind.HAND);
            assertEquals(Sounds.Kind.HAND, Sounds.last, "the lesson is not");
            Sounds.save(true);
            Sounds.saveLesson(false);
            Sounds.last = null;
            Sounds.play(Sounds.Kind.MESSAGE);
            assertEquals(null, Sounds.last, "and the other way round");
            Sounds.play(Sounds.Kind.MOVE);
            assertEquals(Sounds.Kind.MOVE, Sounds.last);
        } finally {
            Sounds.save(board);
            Sounds.saveLesson(lesson);
        }
    }
}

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
    }
}

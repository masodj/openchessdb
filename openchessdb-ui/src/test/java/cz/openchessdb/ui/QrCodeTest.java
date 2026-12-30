package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.zxing.DecodeHintType;
import com.google.zxing.common.DecoderResult;
import com.google.zxing.qrcode.decoder.Decoder;
import java.awt.image.BufferedImage;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** The QR codes the program writes are read by an independent reader (ZXing), for every length they hold. */
class QrCodeTest {
    /** What a reader makes of the modules; fails if it had to correct anything. */
    static String read(boolean[][] modules) throws Exception {
        Map<DecodeHintType, Object> hints = new EnumMap<>(DecodeHintType.class);
        hints.put(DecodeHintType.CHARACTER_SET, "UTF-8");
        DecoderResult result = new Decoder().decode(modules, hints);
        assertEquals("M", result.getECLevel());
        assertEquals(0, result.getErrorsCorrected() == null ? 0 : result.getErrorsCorrected(), "nothing had to be put right");
        return result.getText();
    }

    @Test
    void aLinkOfALessonIsReadBack() throws Exception {
        String link = "https://openchessdb.cz/lesson/?QWNPTC";
        boolean[][] modules = QrCode.of(link);
        assertEquals(29, modules.length, "version 3 holds it");
        assertEquals(link, read(modules));
        assertEquals("P\u0159\u00edli\u0161 \u017elu\u0165ou\u010dk\u00fd k\u016f\u0148 \u2658f3", read(QrCode.of("P\u0159\u00edli\u0161 \u017elu\u0165ou\u010dk\u00fd k\u016f\u0148 \u2658f3")));
    }

    @Test
    void everyLengthACodeHoldsIsReadBack() throws Exception {
        Random random = new Random(7);
        Set<Integer> sizes = new TreeSet<>();
        for (int length = 1; length <= 213; length++) {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < length; i++) {
                text.append((char) ('!' + random.nextInt(90)));
            }
            boolean[][] modules = QrCode.of(text.toString());
            assertNotNull(modules, "length " + length);
            assertEquals(text.toString(), read(modules), "length " + length);
            sizes.add(modules.length);
        }
        assertEquals(Set.of(21, 25, 29, 33, 37, 41, 45, 49, 53, 57), sizes, "all ten versions were made");
        assertNull(QrCode.of("x".repeat(214)), "what is too long gives no code rather than a wrong one");
    }

    @Test
    void thePictureHasTheQuietZoneAroundTheCode() {
        BufferedImage picture = QrCode.picture("https://openchessdb.cz/lesson/?QWNPTC", 10);
        assertEquals((29 + 8) * 10, picture.getWidth());
        assertEquals(picture.getWidth(), picture.getHeight());
        assertEquals(0xFFFFFF, picture.getRGB(5, 5) & 0xFFFFFF, "white around");
        assertEquals(0x000000, picture.getRGB(45, 45) & 0xFFFFFF, "the corner of the finder is dark");
        assertEquals(0xFFFFFF, picture.getRGB(55, 55) & 0xFFFFFF, "its ring is light");
        assertEquals(0x000000, picture.getRGB(75, 75) & 0xFFFFFF, "its middle is dark");
        assertTrue(QrCode.picture("x".repeat(300), 10) == null);
    }
}

package cz.technecium.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.jupiter.api.Test;

class AppIconTest {
    @Test
    void iconIsDrawnInEverySizeWithRoundedCorners() {
        List<Image> images = AppIcon.images();
        assertTrue(images.size() >= 6);
        for (Image image : images) {
            BufferedImage icon = (BufferedImage) image;
            int size = icon.getWidth();
            assertEquals(size, icon.getHeight());
            assertEquals(0, icon.getRGB(0, 0) >>> 24, "corner is transparent at " + size);
            assertEquals(255, icon.getRGB(size / 2, size / 2) >>> 24, "centre is opaque at " + size);
            // the pawn: its head is cream on the green tile
            int head = icon.getRGB(size / 2, (int) (size * 0.25));
            assertTrue((head >> 16 & 0xFF) > 200 && (head >> 8 & 0xFF) > 200, "pawn at " + size);
        }
    }

    @Test
    void iconFilesForThePackagesAreWellFormed() throws Exception {
        byte[] ico = IconExport.ico();
        assertEquals(1, ico[2], "an icon, not a cursor");
        int count = ico[4];
        assertEquals(9, count);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(ico).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int end = 6 + 16 * count;
        for (int i = 0; i < count; i++) {
            int length = b.getInt(6 + 16 * i + 8), offset = b.getInt(6 + 16 * i + 12);
            assertEquals(end, offset, "images follow one another");
            BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(ico, offset, length));
            int side = ico[6 + 16 * i] & 0xFF;
            assertEquals(side == 0 ? 256 : side, image.getWidth());
            end += length;
        }
        assertEquals(ico.length, end);

        byte[] icns = IconExport.icns();
        java.nio.ByteBuffer m = java.nio.ByteBuffer.wrap(icns);
        assertEquals("icns", new String(icns, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        assertEquals(icns.length, m.getInt(4));
        int at = 8, entries = 0;
        while (at < icns.length) {
            int length = m.getInt(at + 4);
            BufferedImage image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(icns, at + 8, length - 8));
            assertEquals(image.getWidth(), image.getHeight());
            assertEquals(0, image.getRGB(image.getWidth() / 2, 0) >>> 24, "a Mac icon has a margin");
            at += length;
            entries++;
        }
        assertEquals(10, entries);
        assertEquals(icns.length, at);
    }
}

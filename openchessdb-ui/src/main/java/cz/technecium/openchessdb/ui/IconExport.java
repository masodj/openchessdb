package cz.technecium.openchessdb.ui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * Writes the application's icon as the files the packaging scripts need: {@code openchessdb.png} (Linux),
 * {@code openchessdb.ico} (Windows) and {@code openchessdb.icns} (macOS). Run by the scripts in {@code dist};
 * the only argument is the directory to write into.
 */
public final class IconExport {
    /** A Mac icon leaves this much of the canvas free around the tile, like the icons next to it in the Dock. */
    private static final double MAC_MARGIN = 0.1;

    private IconExport() {}

    public static void main(String[] args) throws IOException {
        System.setProperty("java.awt.headless", "true");
        Path dir = Path.of(args.length > 0 ? args[0] : ".");
        Files.createDirectories(dir);
        Files.write(dir.resolve("openchessdb.png"), png(512, 0));
        Files.write(dir.resolve("openchessdb.ico"), ico());
        Files.write(dir.resolve("openchessdb.icns"), icns());
    }

    static byte[] png(int size, double margin) throws IOException {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        AppIcon.paint(g, size * margin, size * margin, size * (1 - 2 * margin));
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** A Windows icon: a directory of PNG images (understood since Windows Vista). */
    static byte[] ico() throws IOException {
        int[] sizes = {16, 20, 24, 32, 40, 48, 64, 128, 256};
        byte[][] images = new byte[sizes.length][];
        int length = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            images[i] = png(sizes[i], 0);
            length += images[i].length;
        }
        ByteBuffer b = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) sizes.length);
        int offset = 6 + 16 * sizes.length;
        for (int i = 0; i < sizes.length; i++) {
            byte side = (byte) (sizes[i] == 256 ? 0 : sizes[i]); // 0 stands for 256
            b.put(side).put(side).put((byte) 0).put((byte) 0).putShort((short) 1).putShort((short) 32);
            b.putInt(images[i].length).putInt(offset);
            offset += images[i].length;
        }
        for (byte[] image : images) {
            b.put(image);
        }
        return b.array();
    }

    /** A Mac icon: PNG images under the type codes of their sizes. */
    static byte[] icns() throws IOException {
        String[] types = {"icp4", "icp5", "ic11", "ic12", "ic07", "ic08", "ic13", "ic09", "ic14", "ic10"};
        int[] sizes = {16, 32, 32, 64, 128, 256, 256, 512, 512, 1024};
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(body);
        for (int i = 0; i < types.length; i++) {
            byte[] image = png(sizes[i], MAC_MARGIN);
            out.writeBytes(types[i]);
            out.writeInt(image.length + 8);
            out.write(image);
        }
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        DataOutputStream head = new DataOutputStream(file);
        head.writeBytes("icns");
        head.writeInt(body.size() + 8);
        head.write(body.toByteArray());
        return file.toByteArray();
    }
}

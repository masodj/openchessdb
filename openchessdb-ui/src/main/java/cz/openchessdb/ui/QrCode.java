package cz.openchessdb.ui;

import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;

/**
 * A QR code of a short text - the link of a lesson -, written after the standard (ISO/IEC 18004):
 * bytes of UTF-8, error correction level M, the versions 1 to 10, which hold up to 213 bytes.
 */
final class QrCode {
    /** By version, at level M: error correction codewords of a block, blocks of the first kind and their data codewords, blocks one longer. */
    private static final int[][] BLOCKS = {
        {}, {10, 1, 16, 0}, {16, 1, 28, 0}, {26, 1, 44, 0}, {18, 2, 32, 0}, {24, 2, 43, 0},
        {16, 4, 27, 0}, {18, 4, 31, 0}, {22, 2, 38, 2}, {22, 3, 36, 2}, {26, 4, 43, 1}};
    /** By version, where the middles of the alignment patterns are, as rows and as columns. */
    private static final int[][] ALIGNMENT = {
        {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}};
    private static final int MOST_VERSION = 10;

    private final int size;
    /** The modules, dark ones true, by row and column; and which of them are no data. */
    private final boolean[][] dark, fixed;

    private QrCode(int version) {
        size = 17 + 4 * version;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
    }

    /** How many bytes of text a code of the version holds. */
    private static int room(int version) {
        int[] b = BLOCKS[version];
        int data = b[1] * b[2] + b[3] * (b[2] + 1);
        return data - (version < 10 ? 2 : 3); // four bits of mode, eight or sixteen of length
    }

    /**
     * The code of the text: its modules by row and column, dark ones true, without the quiet zone
     * around them; null if the text is longer than a code made here holds.
     */
    static boolean[][] of(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        int version = 1;
        while (version <= MOST_VERSION && room(version) < bytes.length) {
            version++;
        }
        if (version > MOST_VERSION) {
            return null;
        }
        byte[] codewords = withCorrection(data(bytes, version), version);
        QrCode best = null;
        int least = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            QrCode code = new QrCode(version);
            code.patterns(version);
            code.place(codewords);
            code.mask(mask);
            code.format(mask);
            int penalty = code.penalty();
            if (penalty < least) {
                least = penalty;
                best = code;
            }
        }
        return best.dark;
    }

    /** The code as a picture, black on white, with the quiet zone of four modules around it; null if the text is too long. */
    static BufferedImage picture(String text, int scale) {
        boolean[][] modules = of(text);
        if (modules == null) {
            return null;
        }
        int quiet = 4, side = (modules.length + 2 * quiet) * scale;
        BufferedImage picture = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < side; y++) {
            for (int x = 0; x < side; x++) {
                int row = y / scale - quiet, column = x / scale - quiet;
                boolean on = row >= 0 && column >= 0 && row < modules.length && column < modules.length && modules[row][column];
                picture.setRGB(x, y, on ? 0x000000 : 0xFFFFFF);
            }
        }
        return picture;
    }

    // ---- the data

    /** The data codewords: mode, length, the bytes, the end, and padding to the room of the version. */
    private static byte[] data(byte[] bytes, int version) {
        int[] b = BLOCKS[version];
        byte[] data = new byte[b[1] * b[2] + b[3] * (b[2] + 1)];
        int[] at = {0};
        bits(data, at, 0b0100, 4);
        bits(data, at, bytes.length, version < 10 ? 8 : 16);
        for (byte one : bytes) {
            bits(data, at, one & 0xFF, 8);
        }
        bits(data, at, 0, Math.min(4, data.length * 8 - at[0]));
        at[0] = (at[0] + 7) / 8 * 8;
        for (int pad = 0xEC; at[0] < data.length * 8; pad ^= 0xEC ^ 0x11) {
            bits(data, at, pad, 8);
        }
        return data;
    }

    private static void bits(byte[] into, int[] at, int value, int count) {
        for (int i = count - 1; i >= 0; i--, at[0]++) {
            if ((value >>> i & 1) != 0) {
                into[at[0] >>> 3] |= (byte) (0x80 >>> (at[0] & 7));
            }
        }
    }

    /** The data in its blocks, each with its error correction, interleaved as the code holds them. */
    private static byte[] withCorrection(byte[] data, int version) {
        int[] b = BLOCKS[version];
        int ec = b[0], blocks = b[1] + b[3];
        byte[][] parts = new byte[blocks][], checks = new byte[blocks][];
        int[] generator = generator(ec);
        for (int i = 0, from = 0; i < blocks; i++) {
            int length = b[2] + (i < b[1] ? 0 : 1);
            parts[i] = java.util.Arrays.copyOfRange(data, from, from + length);
            checks[i] = remainder(parts[i], generator);
            from += length;
        }
        byte[] all = new byte[data.length + blocks * ec];
        int at = 0;
        for (int i = 0; i <= b[2]; i++) {
            for (byte[] part : parts) {
                if (i < part.length) {
                    all[at++] = part[i];
                }
            }
        }
        for (int i = 0; i < ec; i++) {
            for (byte[] check : checks) {
                all[at++] = check[i];
            }
        }
        return all;
    }

    /** The product of two numbers of the field of 256 elements the code counts in (x^8 + x^4 + x^3 + x^2 + 1). */
    private static int times(int a, int b) {
        int product = 0;
        for (int i = 7; i >= 0; i--) {
            product = product << 1 ^ (product >>> 7) * 0x11D;
            product ^= (b >>> i & 1) * a;
        }
        return product;
    }

    /** The polynomial that gives so many error correction codewords, without its leading 1. */
    private static int[] generator(int degree) {
        int[] g = new int[degree];
        g[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                g[j] = times(g[j], root);
                if (j + 1 < degree) {
                    g[j] ^= g[j + 1];
                }
            }
            root = times(root, 2);
        }
        return g;
    }

    private static byte[] remainder(byte[] data, int[] generator) {
        int[] rest = new int[generator.length];
        for (byte one : data) {
            int factor = (one & 0xFF) ^ rest[0];
            System.arraycopy(rest, 1, rest, 0, rest.length - 1);
            rest[rest.length - 1] = 0;
            for (int i = 0; i < rest.length; i++) {
                rest[i] ^= times(generator[i], factor);
            }
        }
        byte[] bytes = new byte[rest.length];
        for (int i = 0; i < rest.length; i++) {
            bytes[i] = (byte) rest[i];
        }
        return bytes;
    }

    // ---- the modules

    private void set(int row, int column, boolean on) {
        dark[row][column] = on;
        fixed[row][column] = true;
    }

    /** What every code of the version has: the three finders, the timing lines, the alignment patterns, the version. */
    private void patterns(int version) {
        for (int i = 0; i < size; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        finder(3, 3);
        finder(3, size - 4);
        finder(size - 4, 3);
        int[] middles = ALIGNMENT[version];
        for (int row : middles) {
            for (int column : middles) {
                boolean corner = row == 6 && column == 6 || row == 6 && column == size - 7 || row == size - 7 && column == 6;
                if (!corner) {
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            set(row + dy, column + dx, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
                        }
                    }
                }
            }
        }
        format(0); // keeps its modules free of data; written anew with the mask
        if (version >= 7) {
            int rest = version;
            for (int i = 0; i < 12; i++) {
                rest = rest << 1 ^ (rest >>> 11) * 0x1F25;
            }
            int bits = version << 12 | rest;
            for (int i = 0; i < 18; i++) {
                boolean on = (bits >>> i & 1) != 0;
                set(i / 3, size - 11 + i % 3, on);
                set(size - 11 + i % 3, i / 3, on);
            }
        }
    }

    /** A finder with its middle there, and the light line around it. */
    private void finder(int row, int column) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int y = row + dy, x = column + dx, far = Math.max(Math.abs(dx), Math.abs(dy));
                if (y >= 0 && y < size && x >= 0 && x < size) {
                    set(y, x, far != 2 && far != 4);
                }
            }
        }
    }

    /** The level of error correction (M) and the mask, twice, each protected by its own code. */
    private void format(int mask) {
        int data = mask; // the two bits of level M are 00
        int rest = data;
        for (int i = 0; i < 10; i++) {
            rest = rest << 1 ^ (rest >>> 9) * 0x537;
        }
        int bits = (data << 10 | rest) ^ 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean on = (bits >>> i & 1) != 0;
            // beside the finder at the top left
            if (i < 6) {
                set(i, 8, on);
            } else if (i == 6) {
                set(7, 8, on);
            } else if (i == 7) {
                set(8, 8, on);
            } else if (i == 8) {
                set(8, 7, on);
            } else {
                set(8, 14 - i, on);
            }
            // and split between the other two
            if (i < 8) {
                set(8, size - 1 - i, on);
            } else {
                set(size - 15 + i, 8, on);
            }
        }
        set(size - 8, 8, true);
    }

    /** Lays the codewords out: in columns of two modules, from the bottom right, up and down in turn. */
    private void place(byte[] codewords) {
        int bit = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5; // the column of the timing line is left out
            }
            for (int step = 0; step < size; step++) {
                for (int j = 0; j < 2; j++) {
                    int column = right - j;
                    boolean up = (right + 1 & 2) == 0;
                    int row = up ? size - 1 - step : step;
                    if (!fixed[row][column] && bit < codewords.length * 8) {
                        dark[row][column] = (codewords[bit >>> 3] >>> (7 - (bit & 7)) & 1) != 0;
                        bit++;
                    }
                }
            }
        }
    }

    private void mask(int mask) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean turn = switch (mask) {
                    case 0 -> (x + y) % 2 == 0;
                    case 1 -> y % 2 == 0;
                    case 2 -> x % 3 == 0;
                    case 3 -> (x + y) % 3 == 0;
                    case 4 -> (x / 3 + y / 2) % 2 == 0;
                    case 5 -> x * y % 2 + x * y % 3 == 0;
                    case 6 -> (x * y % 2 + x * y % 3) % 2 == 0;
                    default -> ((x + y) % 2 + x * y % 3) % 2 == 0;
                };
                if (turn && !fixed[y][x]) {
                    dark[y][x] = !dark[y][x];
                }
            }
        }
    }

    /** How hard the code is to read, by the four rules of the standard: the mask with the least is taken. */
    private int penalty() {
        int penalty = 0, darkOnes = 0;
        for (int a = 0; a < size; a++) {
            for (int line = 0; line < 2; line++) { // rows, then columns
                int run = 0, history = 0;
                boolean colour = false;
                for (int b = 0; b < size; b++) {
                    boolean now = line == 0 ? dark[a][b] : dark[b][a];
                    if (b > 0 && now == colour) {
                        run++;
                    } else {
                        penalty += run >= 5 ? run - 2 : 0;
                        run = 1;
                        colour = now;
                    }
                    // dark, light, three dark, light, dark with four light on a side: looks like a finder
                    history = (history << 1 | (now ? 1 : 0)) & 0x7FF;
                    if (b >= 10 && (history == 0b10111010000 || history == 0b00001011101)) {
                        penalty += 40;
                    }
                }
                penalty += run >= 5 ? run - 2 : 0;
            }
        }
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                darkOnes += dark[y][x] ? 1 : 0;
                if (y + 1 < size && x + 1 < size && dark[y][x] == dark[y][x + 1] && dark[y][x] == dark[y + 1][x] && dark[y][x] == dark[y + 1][x + 1]) {
                    penalty += 3;
                }
            }
        }
        return penalty + Math.abs(darkOnes * 20 - size * size * 10) / (size * size) * 10;
    }
}

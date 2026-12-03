package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.db.chess.Board;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Draws the chess pieces: the set by Colin M.L. Burnett known from Wikipedia and lichess. The
 * drawings come with the application as {@code pieces.txt} (made from the SVG originals by
 * {@code tools/pieces/convert.py}), so the pieces look the same on every system and at every size.
 */
final class PieceRenderer {
    /** The side of the square the drawings are made for. */
    private static final double UNITS = 45;

    /** One filled and outlined part of a piece. */
    private record Part(Path2D outline, Color fill, Color stroke, BasicStroke pen) {}

    /** The parts of every piece, bottom first; index = piece code as on a {@link Board} (type, plus 8 for Black). */
    private static final List<List<Part>> PIECES = load();

    private static List<List<Part>> load() {
        List<List<Part>> pieces = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            pieces.add(new ArrayList<>());
        }
        try (InputStream in = PieceRenderer.class.getResourceAsStream("pieces.txt")) {
            if (in == null) {
                throw new IllegalStateException("pieces.txt is missing from the application");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            List<Part> current = null;
            for (String line; (line = reader.readLine()) != null; ) {
                if (line.isBlank() || line.startsWith("# ")) { // "# " and not "#": shapes start with a colour like #ffffff
                    continue;
                }
                if (line.startsWith("piece ")) {
                    String name = line.substring(6).trim(); // e.g. "wN"
                    int type = "PNBRQK".indexOf(name.charAt(1)) + 1;
                    current = pieces.get(type | (name.charAt(0) == 'b' ? Board.BLACK : 0));
                } else if (current != null) {
                    current.add(part(line.trim().split(" +")));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return pieces;
    }

    /** A line of the file: fill, stroke, width, cap, join, fill rule, then the outline. */
    private static Part part(String[] w) {
        int cap = switch (w[3]) {
            case "round" -> BasicStroke.CAP_ROUND;
            case "square" -> BasicStroke.CAP_SQUARE;
            default -> BasicStroke.CAP_BUTT;
        };
        int join = switch (w[4]) {
            case "round" -> BasicStroke.JOIN_ROUND;
            case "bevel" -> BasicStroke.JOIN_BEVEL;
            default -> BasicStroke.JOIN_MITER;
        };
        Path2D outline = new Path2D.Double(w[5].equals("evenodd") ? Path2D.WIND_EVEN_ODD : Path2D.WIND_NON_ZERO);
        for (int i = 6; i < w.length; ) {
            switch (w[i]) {
                case "M" -> outline.moveTo(num(w[i + 1]), num(w[i + 2]));
                case "L" -> outline.lineTo(num(w[i + 1]), num(w[i + 2]));
                case "C" -> outline.curveTo(num(w[i + 1]), num(w[i + 2]), num(w[i + 3]), num(w[i + 4]), num(w[i + 5]), num(w[i + 6]));
                case "Z" -> outline.closePath();
                default -> throw new IllegalStateException("pieces.txt: unknown command " + w[i]);
            }
            i += switch (w[i]) {
                case "C" -> 7;
                case "Z" -> 1;
                default -> 3;
            };
        }
        return new Part(outline, colour(w[0]), colour(w[1]), new BasicStroke((float) num(w[2]), cap, join, 4f));
    }

    private static double num(String s) {
        return Double.parseDouble(s);
    }

    private static Color colour(String s) {
        return s.equals("none") ? null : new Color(Integer.parseInt(s.substring(1), 16));
    }

    /** Paints a piece into the square with the given top-left corner and size. */
    void paint(Graphics2D g0, int piece, double x, double y, double size) {
        if (piece <= 0 || piece >= PIECES.size()) {
            return;
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.translate(x, y);
        g.scale(size / UNITS, size / UNITS);
        for (Part part : PIECES.get(piece)) {
            if (part.fill != null) {
                g.setColor(part.fill);
                g.fill(part.outline);
            }
            if (part.stroke != null) {
                g.setColor(part.stroke);
                g.setStroke(part.pen);
                g.draw(part.outline);
            }
        }
        g.dispose();
    }
}

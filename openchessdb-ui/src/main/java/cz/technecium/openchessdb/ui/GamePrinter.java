package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Texts;
import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.Rectangle2D;
import java.awt.print.PageFormat;
import java.awt.print.Pageable;
import java.awt.print.Paper;
import java.awt.print.Printable;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Games set for paper the way chess books do it: two columns a page, the main line in bold,
 * variations in parentheses, comments in italics and diagrams where the game asks for them
 * ({@link MoveNode#diagram()}) or after every so many moves.
 *
 * <p>Everything is laid out once, in points, when the object is made; after that the pages can be
 * painted any number of times - on screen for the preview and on the printer. All drawing goes
 * through {@link Graphics2D}.
 */
final class GamePrinter implements Pageable, Printable {
    /**
     * @param newPagePerGame every game starts on a new page instead of following the one before
     * @param diagramEvery   a diagram after every so many moves of the main line; 0 for none
     * @param justified      the notation fills the column from edge to edge instead of ending raggedly on the right
     * @param fontSize       the size of the notation's type in points, see {@link #FONT_SIZES}
     */
    record Options(boolean newPagePerGame, int diagramEvery, boolean justified, float fontSize) {}

    /** The sizes of type on offer, in points: small, medium, large. */
    static final float[] FONT_SIZES = {8.5f, 9.5f, 11f};
    private static final float COLUMN_GAP = 20;
    private static final float FOOTER = 20;
    private static final float GAME_GAP = 16;
    private static final FontRenderContext CONTEXT = new FontRenderContext(null, true, true);

    /** The height of a line of notation. */
    private final float leading;
    private final Font mainFont, plainFont, commentFont, playersFont, detailsFont, smallFont;

    /** Something with a height that goes into a column. */
    private interface Item {
        float height();

        void draw(Graphics2D g, float x, float y, float width);
    }

    private record TextLine(TextLayout layout, String text, float height) implements Item {
        @Override
        public void draw(Graphics2D g, float x, float y, float width) {
            layout.draw(g, x, y + layout.getAscent());
        }
    }

    private record Space(float height) implements Item {
        @Override
        public void draw(Graphics2D g, float x, float y, float width) {}
    }

    private final class Diagram implements Item {
        private final Board board;
        private final TextLayout caption;
        private final float side;

        Diagram(Board board, String caption, float columnWidth) {
            this.board = board;
            if (caption == null) {
                this.caption = null;
            } else {
                AttributedString styled = new AttributedString(caption);
                styled.addAttribute(TextAttribute.FONT, smallFont);
                for (int at = 0; at < caption.length(); at++) {
                    if (Figurines.is(caption.charAt(at))) {
                        styled.addAttribute(TextAttribute.FONT, Figurines.beside(smallFont), at, at + 1);
                    }
                }
                this.caption = new TextLayout(styled.getIterator(), CONTEXT);
            }
            this.side = Math.min(columnWidth * 0.66f, 170);
        }

        @Override
        public float height() {
            return side + 14 + (caption == null ? 0 : leading);
        }

        @Override
        public void draw(Graphics2D g, float x, float y, float width) {
            double square = side / 8.0;
            double left = x + (width - side) / 2.0, top = y + 6;
            for (int s = 0; s < 64; s++) {
                double sx = left + (s & 7) * square, sy = top + (7 - (s >> 3)) * square;
                boolean dark = ((s & 7) + (s >> 3)) % 2 == 0;
                g.setColor(dark ? DARK_SQUARE : Color.WHITE);
                g.fill(new Rectangle2D.Double(sx, sy, square, square));
                pieces.paint(g, board.pieceAt(s), sx, sy, square);
            }
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(0.8f));
            g.draw(new Rectangle2D.Double(left, top, side, side));
            // who is to move: a small square beside the board, empty at the bottom for White, full at the top for Black
            double mark = 5;
            Rectangle2D.Double toMove = new Rectangle2D.Double(left + side + 4, board.whiteToMove() ? top + side - mark : top, mark, mark);
            if (!board.whiteToMove()) {
                g.fill(toMove);
            }
            g.draw(toMove);
            if (caption != null) {
                caption.draw(g, (float) (x + (width - caption.getAdvance()) / 2.0), (float) (top + side + 3 + caption.getAscent()));
            }
        }
    }

    private record Placed(Item item, float x, float y) {}

    private static final Color DARK_SQUARE = new Color(0xC4C4C4);

    private final PieceRenderer pieces = new PieceRenderer();
    private final PageFormat format;
    private final Options options;
    private final float left, top, columnWidth, bottom;
    private final List<List<Placed>> pages = new ArrayList<>();
    private int diagrams;
    /** Diagrams asked for after the last move of a variation; they wait for the variation to be closed. */
    private final List<MoveNode> afterVariation = new ArrayList<>();

    // where the next item goes
    private int column;
    private float y;
    // the paragraph being collected: its text and where each font starts
    private final StringBuilder paragraph = new StringBuilder();
    private final List<Object[]> fonts = new ArrayList<>(); // {start, font}

    GamePrinter(List<GameTree> games, PageFormat format, Options options) {
        this.format = format;
        this.options = options;
        float size = options.fontSize();
        leading = size * 1.28f;
        mainFont = font(Font.BOLD, size);
        plainFont = font(Font.PLAIN, size);
        commentFont = font(Font.ITALIC, size);
        playersFont = font(Font.BOLD, size + 1.5f);
        detailsFont = font(Font.ITALIC, size - 0.5f);
        smallFont = font(Font.PLAIN, size - 1.5f);
        left = (float) format.getImageableX();
        top = (float) format.getImageableY();
        columnWidth = ((float) format.getImageableWidth() - COLUMN_GAP) / 2;
        bottom = top + (float) format.getImageableHeight() - FOOTER;
        newPage();
        boolean first = true;
        for (GameTree game : games) {
            if (!first) {
                if (options.newPagePerGame()) {
                    if (!pages.get(pages.size() - 1).isEmpty()) {
                        newPage();
                    }
                } else {
                    place(new Space(GAME_GAP));
                }
            }
            first = false;
            game(game);
        }
    }

    private static Font font(int style, float size) {
        return new Font(Font.SERIF, style, 1).deriveFont(size);
    }

    /** The paper most printers take where the user lives, with margins of 15 mm. */
    static PageFormat defaultFormat() {
        String country = java.util.Locale.getDefault().getCountry();
        boolean letter = country.equals("US") || country.equals("CA") || country.equals("MX");
        Paper paper = new Paper();
        double width = letter ? 612 : 595.28, height = letter ? 792 : 841.89, margin = 42.5;
        paper.setSize(width, height);
        paper.setImageableArea(margin, margin, width - 2 * margin, height - 2 * margin);
        PageFormat format = new PageFormat();
        format.setPaper(paper);
        return format;
    }

    // --- one game ---

    private void game(GameTree game) {
        Map<String, String> tags = game.tags();
        List<Item> head = new ArrayList<>();
        head.addAll(wrap(player(tags, "White", "WhiteElo", t("header.white")) + " – "
                + player(tags, "Black", "BlackElo", t("header.black")), playersFont, leading * 1.15f));
        String details = details(tags);
        if (!details.isEmpty()) {
            head.addAll(wrap(details, detailsFont, leading));
        }
        head.add(new Space(5));
        // the heading does not stay behind at the foot of a column
        float needed = 3 * leading;
        for (Item item : head) {
            needed += item.height();
        }
        if (y + needed > bottom) {
            nextColumn();
        }
        head.forEach(this::place);

        MoveNode root = game.root();
        if (root.commentText() != null) {
            add(root.commentText() + " ", commentFont);
        }
        if (root.diagram()) {
            diagram(root);
        }
        if (root.next() != null) {
            line(root.next(), 0);
        }
        String result = tags.getOrDefault("Result", "*");
        if (!result.equals("*")) {
            add(result.equals("1/2-1/2") ? "½–½" : result.replace('-', '–'), mainFont);
        }
        endParagraph();
    }

    private static String player(Map<String, String> tags, String name, String elo, String unknown) {
        String who = tags.getOrDefault(name, "?");
        String rating = tags.get(elo);
        return (who.equals("?") || who.isBlank() ? unknown : who)
                + (rating == null || rating.isBlank() || rating.equals("0") ? "" : " (" + rating + ")");
    }

    /** Event, site, date, round and opening code - what is known of them - in one line. */
    private static String details(Map<String, String> tags) {
        List<String> parts = new ArrayList<>();
        for (String tag : new String[] {"Event", "Site"}) {
            String v = tags.getOrDefault(tag, "?").trim();
            if (!v.isEmpty() && !v.equals("?")) {
                parts.add(v);
            }
        }
        String date = tags.getOrDefault("Date", "").replaceAll("(\\.\\?\\?)+$", "");
        if (date.matches("\\d{4}.*")) {
            parts.add(date);
        }
        String round = tags.getOrDefault("Round", "?").trim();
        if (!round.isEmpty() && !round.equals("?") && !round.equals("-")) {
            parts.add(t("print.round", round));
        }
        String eco = tags.getOrDefault("ECO", "").trim();
        if (!eco.isEmpty()) {
            parts.add(eco);
        }
        return String.join(", ", parts);
    }

    private void line(MoveNode first, int depth) {
        Font font = depth == 0 ? mainFont : plainFont;
        boolean needNumber = true;
        for (MoveNode n = first; n != null; n = n.next()) {
            if (n.commentBefore() != null) {
                add(n.commentBefore() + " ", commentFont);
                needNumber = true;
            }
            // a number is never left behind at the end of a line: the space after it does not break
            String number = n.white() ? n.moveNumber() + ".\u00a0" : needNumber ? n.moveNumber() + "...\u00a0" : "";
            StringBuilder move = new StringBuilder(number).append(Texts.san(n.san())).append(n.symbol());
            for (int nag : n.nags()) {
                String sign = NotationPane.evaluation(nag);
                if (sign != null) {
                    move.append(' ').append(sign);
                }
            }
            add(move.append(' ').toString(), font);
            needNumber = false;
            if (n.commentText() != null) {
                add(n.commentText() + " ", commentFont);
                needNumber = true;
            }
            if (!n.startsVariation()) {
                List<MoveNode> siblings = n.parent().children();
                for (int i = 1; i < siblings.size(); i++) {
                    add("(", plainFont);
                    line(siblings.get(i), depth + 1);
                    trimSpace();
                    add(") ", plainFont);
                    afterVariation.forEach(this::diagram);
                    afterVariation.clear();
                    needNumber = true;
                }
            }
            boolean periodic = depth == 0 && options.diagramEvery() > 0 && !n.white() && n.next() != null
                    && n.moveNumber() % options.diagramEvery() == 0;
            if (n.diagram() || periodic) {
                if (depth > 0 && n.next() == null) {
                    afterVariation.add(n); // not between the last move of a variation and its closing parenthesis
                } else {
                    diagram(n);
                }
                needNumber = true;
            }
        }
    }

    private void diagram(MoveNode after) {
        endParagraph();
        String caption = after.isRoot() ? null
                : t("print.diagram.after", after.moveNumber() + (after.white() ? ".\u00a0" : "...\u00a0") + Texts.san(after.san()));
        place(new Diagram(after.board(), caption, columnWidth));
        diagrams++;
    }

    // --- text ---

    private void add(String text, Font font) {
        if (text.isEmpty()) {
            return;
        }
        fonts.add(new Object[] {paragraph.length(), font});
        paragraph.append(text);
    }

    /** Takes back the space after the last move, so that a closing parenthesis sits right behind it. */
    private void trimSpace() {
        int end = paragraph.length();
        if (end > 0 && paragraph.charAt(end - 1) == ' ') {
            paragraph.setLength(end - 1);
        }
    }

    private void endParagraph() {
        String text = paragraph.toString().stripTrailing();
        if (!text.isEmpty()) {
            AttributedString styled = new AttributedString(text);
            for (int i = 0; i < fonts.size(); i++) {
                int start = (Integer) fonts.get(i)[0];
                int end = Math.min(text.length(), i + 1 < fonts.size() ? (Integer) fonts.get(i + 1)[0] : text.length());
                if (start < end) {
                    Font font = (Font) fonts.get(i)[1];
                    styled.addAttribute(TextAttribute.FONT, font, start, end);
                    for (int at = start; at < end; at++) {
                        if (Figurines.is(text.charAt(at))) {
                            styled.addAttribute(TextAttribute.FONT, Figurines.beside(font), at, at + 1);
                        }
                    }
                }
            }
            wrap(styled, text, leading, options.justified()).forEach(this::place);
        }
        paragraph.setLength(0);
        fonts.clear();
    }

    private List<Item> wrap(String text, Font font, float lineHeight) {
        AttributedString styled = new AttributedString(text);
        styled.addAttribute(TextAttribute.FONT, font);
        return wrap(styled, text, lineHeight, false);
    }

    /** Breaks text into lines of the column's width; justified, all lines but the last fill the column from edge to edge. */
    private List<Item> wrap(AttributedString styled, String text, float lineHeight, boolean justified) {
        List<Item> lines = new ArrayList<>();
        LineBreakMeasurer measurer = new LineBreakMeasurer(styled.getIterator(), new SpaceBreaks(), CONTEXT);
        while (measurer.getPosition() < text.length()) {
            int start = measurer.getPosition();
            TextLayout layout = measurer.nextLayout(columnWidth);
            // a line much shorter than the column (before a word too long for it) would be torn apart: it stays as it is
            if (justified && measurer.getPosition() < text.length() && layout.getVisibleAdvance() > columnWidth * 0.75f) {
                // set the line again without the space at its end, which would be stretched along with the others
                int end = measurer.getPosition();
                while (end > start && text.charAt(end - 1) == ' ') {
                    end--;
                }
                layout = new TextLayout(styled.getIterator(null, start, end), CONTEXT).getJustifiedLayout(columnWidth);
            }
            lines.add(new TextLine(layout, text.substring(start, measurer.getPosition()).replace('\u00a0', ' ').strip(), lineHeight));
        }
        return lines;
    }

    /**
     * Lines break after spaces and nowhere else. The rules for ordinary text would also break after
     * a hyphen, and so in the middle of castling (O-O-O).
     */
    private static final class SpaceBreaks extends java.text.BreakIterator {
        private java.text.CharacterIterator text = new java.text.StringCharacterIterator("");
        private int at;

        private boolean boundary(int index) {
            return index <= text.getBeginIndex() || index >= text.getEndIndex() || text.setIndex(index - 1) == ' ' && text.setIndex(index) != ' ';
        }

        @Override
        public int first() {
            return at = text.getBeginIndex();
        }

        @Override
        public int last() {
            return at = text.getEndIndex();
        }

        @Override
        public int next(int n) {
            int result = at;
            for (int i = 0; i < Math.abs(n) && result != DONE; i++) {
                result = n > 0 ? next() : previous();
            }
            return result;
        }

        @Override
        public int next() {
            return following(at);
        }

        @Override
        public int previous() {
            if (at <= text.getBeginIndex()) {
                return DONE;
            }
            int i = at - 1;
            while (!boundary(i)) {
                i--;
            }
            return at = i;
        }

        @Override
        public int following(int offset) {
            if (offset >= text.getEndIndex()) {
                at = text.getEndIndex();
                return DONE;
            }
            int i = Math.max(offset, text.getBeginIndex() - 1) + 1;
            while (!boundary(i)) {
                i++;
            }
            return at = i;
        }

        @Override
        public int current() {
            return at;
        }

        @Override
        public java.text.CharacterIterator getText() {
            return text;
        }

        @Override
        public void setText(java.text.CharacterIterator newText) {
            text = newText;
            at = newText.getBeginIndex();
        }
    }

    // --- columns and pages ---

    private void place(Item item) {
        boolean atTop = y == top;
        if (item instanceof Space && atTop) {
            return; // no gap at the head of a column
        }
        if (y + item.height() > bottom && !atTop) {
            nextColumn();
            if (item instanceof Space) {
                return;
            }
        }
        pages.get(pages.size() - 1).add(new Placed(item, left + column * (columnWidth + COLUMN_GAP), y));
        y += item.height();
    }

    private void nextColumn() {
        if (column == 0) {
            column = 1;
            y = top;
        } else {
            newPage();
        }
    }

    private void newPage() {
        pages.add(new ArrayList<>());
        column = 0;
        y = top;
    }

    // --- the result ---

    @Override
    public int getNumberOfPages() {
        return pages.size();
    }

    @Override
    public PageFormat getPageFormat(int pageIndex) {
        return format;
    }

    @Override
    public Printable getPrintable(int pageIndex) {
        return this;
    }

    @Override
    public int print(Graphics graphics, PageFormat pageFormat, int pageIndex) {
        if (pageIndex < 0 || pageIndex >= pages.size()) {
            return NO_SUCH_PAGE;
        }
        paintPage((Graphics2D) graphics, pageIndex);
        return PAGE_EXISTS;
    }

    /** Paints a page; the unit is the point and (0, 0) the top left corner of the paper. */
    void paintPage(Graphics2D g0, int page) {
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setColor(Color.BLACK);
        for (Placed p : pages.get(page)) {
            p.item.draw(g, p.x, p.y, columnWidth);
            g.setColor(Color.BLACK);
        }
        if (pages.size() > 1) {
            TextLayout number = new TextLayout("– " + (page + 1) + " –", smallFont, CONTEXT);
            number.draw(g, left + (2 * columnWidth + COLUMN_GAP - number.getAdvance()) / 2, bottom + FOOTER - 3);
        }
        g.dispose();
    }

    /** How many diagrams there are on all pages. */
    int diagramCount() {
        return diagrams;
    }

    /** The lines of text on a page, column after column; for tests. */
    List<String> lines(int page) {
        List<String> lines = new ArrayList<>();
        for (Placed p : pages.get(page)) {
            if (p.item instanceof TextLine line) {
                lines.add(line.text());
            }
        }
        return lines;
    }
}

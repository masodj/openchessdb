package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.Theme;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;

/**
 * The game's notation: main line in bold, variations in parentheses, comments in colour. Clicking
 * a move selects it; the right mouse button asks the {@link Listener} for a menu on that move.
 */
public final class NotationPane extends JTextPane {
    public interface Listener {
        void moveSelected(MoveNode node);

        void menuRequested(MoveNode node, Component on, int x, int y);

        /** A comment was clicked; the node is the move it belongs to (the root for the comment before the game). */
        default void commentClicked(MoveNode node) {}
    }

    /** Symbols for the position-evaluation NAGs; others are shown as "$n". */
    private static final String[] EVALUATIONS = new String[20];

    static {
        EVALUATIONS[10] = "=";
        EVALUATIONS[13] = "∞";
        EVALUATIONS[14] = "+=";
        EVALUATIONS[15] = "=+";
        EVALUATIONS[16] = "±";
        EVALUATIONS[17] = "∓";
        EVALUATIONS[18] = "+-";
        EVALUATIONS[19] = "-+";
    }

    /** How a symbol other than the move-quality ones is written: "±", "$140"; null for those and for the diagram marks. */
    static String evaluation(int nag) {
        if (nag <= 6 || nag == 220 || nag == 221) {
            return null;
        }
        return nag < EVALUATIONS.length && EVALUATIONS[nag] != null ? EVALUATIONS[nag] : "$" + nag;
    }

    private record Span(int start, int end, MoveNode node) {}

    private final SimpleAttributeSet mainStyle = new SimpleAttributeSet();
    private final SimpleAttributeSet variationStyle = new SimpleAttributeSet();
    private final SimpleAttributeSet commentStyle = new SimpleAttributeSet();
    private DefaultHighlighter.DefaultHighlightPainter currentPainter;
    private final List<Span> spans = new ArrayList<>();
    /** Where the comments are, each with the move it belongs to. */
    private final List<Span> commentSpans = new ArrayList<>();
    private Listener listener;
    private Object currentTag;
    private DefaultStyledDocument building;

    public NotationPane() {
        setEditable(false);
        setFocusable(false);
        StyleConstants.setBold(mainStyle, true);
        StyleConstants.setItalic(commentStyle, true);
        themeChanged();
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                MoveNode commented = at(commentSpans, e.getPoint());
                if (commented != null && listener != null && e.getButton() == MouseEvent.BUTTON1) {
                    if (!commented.isRoot()) {
                        listener.moveSelected(commented);
                    }
                    listener.commentClicked(commented);
                    return;
                }
                MoveNode node = nodeAt(e.getPoint());
                if (node == null || listener == null) {
                    return;
                }
                listener.moveSelected(node);
                if (e.isPopupTrigger() || e.getButton() == MouseEvent.BUTTON3) {
                    listener.menuRequested(node, NotationPane.this, e.getX(), e.getY());
                }
            }
        });
        addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                // a hand over a comment says that it can be clicked
                boolean comment = at(commentSpans, e.getPoint()) != null;
                setCursor(comment ? java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR) : null);
            }
        });
    }

    /**
     * Takes the colours of the theme that is on now. Text already laid out keeps its colours, so
     * {@link #showGame} has to follow.
     */
    public void themeChanged() {
        Color paper = javax.swing.UIManager.getColor("List.background");
        setBackground(paper != null ? paper : Color.WHITE); // a read-only text pane would otherwise look disabled
        StyleConstants.setForeground(variationStyle, Theme.variation());
        StyleConstants.setForeground(commentStyle, Theme.comment());
        currentPainter = new DefaultHighlighter.DefaultHighlightPainter(Theme.currentMove());
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Lays the whole game out again and marks the current move. Call after any change to the tree. */
    public void showGame(GameTree tree, MoveNode current) {
        spans.clear();
        commentSpans.clear();
        building = new DefaultStyledDocument();
        MoveNode root = tree.root();
        if (shown(root) != null) {
            comment(shown(root), "\n", root);
        }
        if (root.next() != null) {
            line(root.next(), 0);
        }
        getHighlighter().removeAllHighlights(); // they belong to the pane, not to the document being replaced
        setDocument(building);
        building = null;
        currentTag = null;
        setCurrent(current);
    }

    /** Moves the highlight; the layout stays as it is. */
    public void setCurrent(MoveNode current) {
        if (currentTag != null) {
            getHighlighter().removeHighlight(currentTag);
            currentTag = null;
        }
        for (Span s : spans) {
            if (s.node == current) {
                try {
                    currentTag = getHighlighter().addHighlight(s.start, s.end, currentPainter);
                    Rectangle2D r = modelToView2D(s.start);
                    if (r != null) {
                        scrollRectToVisible(r.getBounds());
                    }
                } catch (BadLocationException | RuntimeException e) {
                    // not laid out yet: the highlight appears with the first paint
                }
                return;
            }
        }
    }

    private void line(MoveNode first, int depth) {
        SimpleAttributeSet style = depth == 0 ? mainStyle : variationStyle;
        boolean needNumber = true;
        for (MoveNode n = first; n != null; n = n.next()) {
            if (n.commentBefore() != null) {
                comment(n.commentBefore(), " ", n);
                needNumber = true;
            }
            String number = n.white() ? n.moveNumber() + ". " : needNumber ? n.moveNumber() + "... " : "";
            int start = building.getLength();
            append(number + cz.technecium.openchessdb.Texts.san(n.san()) + n.symbol(), style);
            spans.add(new Span(start, building.getLength(), n));
            needNumber = false;
            for (int nag : n.nags()) {
                if (evaluation(nag) != null) {
                    append(" " + evaluation(nag), style);
                }
            }
            append(" ", style);
            if (shown(n) != null) { // arrows alone are seen on the board, not read
                comment(shown(n), " ", n);
                needNumber = true;
            }
            if (!n.startsVariation()) {
                List<MoveNode> siblings = n.parent().children();
                for (int i = 1; i < siblings.size(); i++) {
                    // variations of the main line get a line of their own; deeper ones stay inline
                    append(depth == 0 ? "\n    ( " : "( ", variationStyle);
                    line(siblings.get(i), depth + 1);
                    append(depth == 0 ? ")\n" : ") ", variationStyle);
                    needNumber = true;
                }
            }
        }
    }

    /** The comment after a move as the notation shows it: a diagram asked for there is a word, not a code. */
    private static String shown(MoveNode n) {
        String text = n.commentText();
        if (!n.diagram()) {
            return text;
        }
        String mark = cz.technecium.openchessdb.Texts.t("notation.diagram");
        return text == null ? mark : mark + " " + text;
    }

    private void append(String text, SimpleAttributeSet style) {
        try {
            int from = 0;
            for (int i = 0; i < text.length(); i++) {
                if (Figurines.is(text.charAt(i))) {
                    building.insertString(building.getLength(), text.substring(from, i), style);
                    building.insertString(building.getLength(), text.substring(i, i + 1), larger(style));
                    from = i + 1;
                }
            }
            building.insertString(building.getLength(), text.substring(from), style);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The style of a figurine: in the font that comes with the application, larger than the letters and never bold, see {@link Figurines}. */
    private SimpleAttributeSet larger(SimpleAttributeSet style) {
        SimpleAttributeSet larger = new SimpleAttributeSet(style);
        if (Figurines.family() != null) {
            StyleConstants.setFontFamily(larger, Figurines.family());
        }
        StyleConstants.setFontSize(larger, Math.round(getFont().getSize() * Figurines.SCALE));
        StyleConstants.setBold(larger, false);
        return larger;
    }

    /** Adds a comment and remembers where it is and which move it belongs to. */
    private void comment(String text, String after, MoveNode of) {
        int start = building.getLength();
        append(text, commentStyle);
        commentSpans.add(new Span(start, building.getLength(), of));
        append(after, commentStyle);
    }

    private MoveNode nodeAt(Point p) {
        return at(spans, p);
    }

    private MoveNode at(List<Span> where, Point p) {
        int pos = viewToModel2D(p);
        for (Span s : where) {
            if (pos >= s.start && pos <= s.end) {
                return s.node;
            }
        }
        return null;
    }

    /** Where the comment of the move is on screen, or null if it has none or the pane is not laid out; for tests. */
    java.awt.Rectangle commentBounds(MoveNode of) {
        for (Span s : commentSpans) {
            if (s.node == of) {
                try {
                    java.awt.geom.Rectangle2D r = modelToView2D((s.start + s.end) / 2);
                    return r == null ? null : r.getBounds();
                } catch (BadLocationException e) {
                    return null;
                }
            }
        }
        return null;
    }
}

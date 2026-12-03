package cz.technecium.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.model.GameTree;
import cz.technecium.openchessdb.model.MoveNode;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GamePrinterTest {
    private static final String GAME = "[Event \"Linares\"]\n[Site \"Linares ESP\"]\n[Date \"1993.03.??\"]\n[Round \"10\"]\n"
            + "[White \"Kasparov, Garry\"]\n[Black \"Karpov, Anatoly\"]\n[Result \"1-0\"]\n[WhiteElo \"2805\"]\n[ECO \"E86\"]\n\n"
            + "1. d4 Nf6 2. c4 g6 {The King's Indian.} 3. Nc3 (3. Nf3 Bg7 4. g3) 3... Bg7 4. e4 d6 {[#] The main position.} 5. f3 O-O 1-0";

    @TempDir
    Path tmp;

    @BeforeEach
    void setUp() {
        boolean fonts;
        try {
            new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB).createGraphics()
                    .getFontMetrics(new Font(Font.SERIF, Font.PLAIN, 12)).stringWidth("x");
            fonts = true;
        } catch (RuntimeException | Error e) {
            fonts = false;
        }
        assumeTrue(fonts, "no fonts available to Java on this machine");
        cz.technecium.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
    }

    private GameTree game(String pgn) throws Exception {
        Path dir = tmp.resolve("p" + System.nanoTime() + ".tby");
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            return GameTree.of(db.game(db.addGame(pgn)));
        }
    }

    private static String text(GamePrinter printer) {
        StringBuilder sb = new StringBuilder();
        for (int page = 0; page < printer.getNumberOfPages(); page++) {
            sb.append(String.join(" ", printer.lines(page))).append(' ');
        }
        return sb.toString();
    }

    @Test
    void gameIsSetWithHeadingNotationAndTheDiagramsItAsksFor() throws Exception {
        GamePrinter printer = new GamePrinter(List.of(game(GAME)), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, 9.5f));
        assertEquals(1, printer.getNumberOfPages());
        assertEquals(1, printer.diagramCount(), "the one marked in the game");
        String text = text(printer);
        assertTrue(text.startsWith("Kasparov, Garry (2805) – Karpov, Anatoly Linares, Linares ESP, 1993.03, round 10, E86 1. d4"), text);
        assertTrue(text.contains("1. d4 Nf6 2. c4 g6 The King's Indian. 3. Nc3 (3. Nf3 Bg7 4. g3) 3... Bg7 4. e4 d6 The main position."), text);
        assertTrue(text.contains("5. f3 O-O 1–0"), text);
        assertFalse(text.contains("[#]"), "the mark itself is not printed");

        GamePrinter ragged = new GamePrinter(List.of(game(GAME)), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, false, 9.5f));
        assertEquals(text, text(ragged), "justified or not, the lines hold the same text");

        // every page can be painted, on the printer's terms
        BufferedImage image = new BufferedImage(600, 850, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        assertEquals(java.awt.print.Printable.PAGE_EXISTS, printer.print(g, printer.getPageFormat(0), 0));
        assertEquals(java.awt.print.Printable.NO_SUCH_PAGE, printer.print(g, printer.getPageFormat(0), 1));
        g.dispose();
    }

    @Test
    void diagramsAfterEverySoManyMovesAndGamesOnPagesOfTheirOwn() throws Exception {
        GameTree game = game(GAME);
        assertEquals(2, new GamePrinter(List.of(game), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 2, true, 9.5f)).diagramCount(),
                "after moves 2 and 4; the one marked after move 4 is not doubled");
        assertEquals(4, new GamePrinter(List.of(game), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 1, true, 9.5f)).diagramCount(),
                "after moves 1 to 4, none after the last move");
        List<GameTree> three = List.of(game, game, game);
        assertEquals(1, new GamePrinter(three, GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, 9.5f)).getNumberOfPages());
        GamePrinter apart = new GamePrinter(three, GamePrinter.defaultFormat(), new GamePrinter.Options(true, 0, true, 9.5f));
        assertEquals(3, apart.getNumberOfPages());
        assertTrue(apart.lines(2).get(0).startsWith("Kasparov, Garry (2805)"), "the third game heads the third page");
    }

    @Test
    void manyGamesFlowThroughTheColumnsAndPagesWithoutLosingAnything() throws Exception {
        GameTree game = game(GAME);
        List<GameTree> many = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            many.add(game);
        }
        GamePrinter printer = new GamePrinter(many, GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, 9.5f));
        assertTrue(printer.getNumberOfPages() > 1);
        assertEquals(60, printer.diagramCount());
        assertEquals(60, text(printer).split("Kasparov, Garry \\(2805\\)", -1).length - 1, "every heading is there");
        assertEquals(60, text(printer).split("5\\. f3 O-O 1–0", -1).length - 1, "and every game is complete");
    }

    @Test
    void linesBreakAtSpacesOnlyAndNeverBetweenANumberAndItsMove() throws Exception {
        StringBuilder moves = new StringBuilder("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bc4 Bc5 4. O-O Nf6 5. d3 d6 6. Nc3 Bg4 7. Be3 Qd7 8. Qd2 O-O-O ");
        for (int i = 9; i < 60; i += 2) { // the kings step aside and back, for a long game
            moves.append(i).append(". Kh1 Kb8 ").append(i + 1).append(". Kg1 Kc8 ");
        }
        GamePrinter printer = new GamePrinter(List.of(game(moves + "*")), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, 9.5f));
        List<String> lines = printer.lines(0);
        assertTrue(lines.size() > 8, "enough lines to have many breaks");
        for (String line : lines.subList(1, lines.size())) {
            assertFalse(line.matches(".*\\d+\\.(\\.\\.)?"), "a number left at the end of: " + line);
            assertFalse(line.endsWith("-") || line.startsWith("O") && !line.startsWith("O-O"), "castling broken in: " + line);
        }
        assertTrue(String.join(" ", lines).contains("8. Qd2 O-O-O 9. Kh1 Kb8"), String.join(" ", lines));
    }

    @Test
    void largerTypeNeedsMoreLinesForTheSameGame() throws Exception {
        // a long game: whatever the fonts of the machine, type a third larger cannot fit into as many lines
        StringBuilder moves = new StringBuilder("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n");
        for (int i = 1; i < 120; i += 2) {
            moves.append(i).append(". Nf3 Nf6 ").append(i + 1).append(". Ng1 Ng8 ");
        }
        GameTree game = game(moves + "*");
        int before = 0, smallest = 0;
        String text = null;
        for (float size : GamePrinter.FONT_SIZES) {
            GamePrinter printer = new GamePrinter(List.of(game, game, game), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, size));
            int lines = 0;
            for (int page = 0; page < printer.getNumberOfPages(); page++) {
                lines += printer.lines(page).size();
            }
            assertTrue(lines >= before, size + " pt: " + lines + " lines after " + before);
            smallest = before == 0 ? lines : smallest;
            before = lines;
            assertTrue(text == null || text.equals(text(printer)), "the text is the same in every size");
            text = text(printer);
        }
        assertTrue(before > smallest, "the largest type takes more lines than the smallest: " + before + " and " + smallest);
        assertEquals(3, GamePrinter.FONT_SIZES.length);
    }

    @Test
    void diagramMarkBeforeAMoveShowsThePositionBeforeIt() throws Exception {
        // the way position collections come from ChessBase: the mark in the comment before the first move
        GameTree tree = game("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n{[#] White to play} 1. e4 e5 (1... c5 {[#]}) 2. Nf3 {[#] typed} *");
        assertTrue(tree.root().diagram(), "the diagram of the start position belongs to the root");
        assertEquals("White to play", tree.root().next().commentBefore());
        GamePrinter printer = new GamePrinter(List.of(tree), GamePrinter.defaultFormat(), new GamePrinter.Options(false, 0, true, 9.5f));
        assertEquals(3, printer.diagramCount());
        String text = text(printer);
        assertFalse(text.contains("[#]"), text);
        assertTrue(text.contains("1. e4 e5 (1... c5) 2. Nf3 typed"), "the parenthesis closes before the diagram of the variation's last move: " + text);

        // saved and read again, it is all still there and nothing is doubled
        GameTree again = game(tree.toPgn());
        assertTrue(again.root().diagram());
        assertEquals("White to play", again.root().next().commentBefore());
        assertEquals(tree.toPgn(), again.toPgn());

        // the mark can be typed into a comment, too, and into the comment before a move
        MoveNode e4 = again.root().next();
        again.setDiagram(again.root(), false);
        again.setComments(e4, "[#] before", "[#] after");
        assertTrue(e4.diagram());
        assertEquals("after", e4.commentText());
        assertEquals("before", e4.commentBefore());
        assertTrue(again.root().diagram(), "the position before 1. e4 is the start position");
    }

    @Test
    void diagramMarkLivesInTheCommentAndSurvivesEditingAndSaving() throws Exception {
        GameTree tree = game(GAME);
        MoveNode d6 = tree.root();
        for (int i = 0; i < 8; i++) {
            d6 = d6.next();
        }
        assertTrue(d6.diagram());
        assertEquals("The main position.", d6.commentText());
        tree.setComments(d6, null, "Changed.");
        assertTrue(d6.diagram(), "editing the comment keeps the diagram");
        assertEquals("[#] Changed.", d6.comment());
        tree.setDiagram(d6, false);
        assertEquals("Changed.", d6.comment());
        MoveNode f3 = d6.next();
        assertFalse(f3.diagram());
        tree.setDiagram(f3, true);
        assertNull(f3.commentText());
        GameTree saved = game(tree.toPgn());
        assertTrue(saved.toPgn().contains("5. f3 {[#]}"), saved.toPgn());
        assertTrue(saved.root().next().next().next().next().next().next().next().next().next().diagram());
    }
}

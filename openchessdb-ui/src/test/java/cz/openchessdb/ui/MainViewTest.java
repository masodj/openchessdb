package cz.openchessdb.ui;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import cz.openchessdb.db.ChessDatabase;
import cz.openchessdb.model.MoveNode;
import java.util.ArrayList;
import java.util.List;
import java.awt.Font;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import cz.openchessdb.db.chess.Board;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives the main view the way a user would - mouse on the board, actions on the game - without
 * opening a window. Skipped on machines where Java cannot render text at all (no fonts installed).
 */
class MainViewTest {
    @TempDir
    Path tmp;
    private Path dir;
    private static final cz.openchessdb.engine.EngineConfig FAKE =
            new cz.openchessdb.engine.EngineConfig("Fake", "no-such-engine-program-xyz", 1, 16);

    private MainView view;
    private BoardPanel board;

    @BeforeEach
    void setUp() throws Exception {
        assumeTrue(canRenderText(), "no fonts available to Java on this machine");
        cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH); // the assertions quote English texts
        dir = tmp.resolve("games.tby");
        try (ChessDatabase db = ChessDatabase.create(dir)) {
            db.addGame("[White \"Karpov, Anatoly\"]\n[Black \"Kasparov, Garry\"]\n[Result \"0-1\"]\n\n"
                    + "1. e4 c5 2. Nf3 e6 3. d4 cxd4 4. Nxd4 Nc6 0-1");
        }
        view = new MainView();
        view.openDatabase(dir);
        view.addNotify();
        view.setSize(1280, 860);
        view.validate();
        board = view.board();
    }

    private static boolean canRenderText() {
        try {
            new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB).createGraphics()
                    .getFontMetrics(new Font(Font.SANS_SERIF, Font.PLAIN, 12)).stringWidth("x");
            return true;
        } catch (RuntimeException | Error e) {
            return false;
        }
    }

    private Point center(String square) {
        int sq = Math.min(board.getWidth(), board.getHeight()) / 8;
        int ox = (board.getWidth() - sq * 8) / 2, oy = (board.getHeight() - sq * 8) / 2;
        int file = square.charAt(0) - 'a', rank = square.charAt(1) - '1';
        if (board.isFlipped()) {
            return new Point(ox + (7 - file) * sq + sq / 2, oy + rank * sq + sq / 2);
        }
        return new Point(ox + file * sq + sq / 2, oy + (7 - rank) * sq + sq / 2);
    }

    private void mouse(int id, Point p) {
        boolean drag = id == MouseEvent.MOUSE_DRAGGED;
        board.dispatchEvent(new MouseEvent(board, id, 0, drag ? MouseEvent.BUTTON1_DOWN_MASK : 0, p.x, p.y, p.x, p.y,
                1, false, drag ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
    }

    private void wheel(int notches) {
        BoardPanel board = view.board();
        board.dispatchEvent(new java.awt.event.MouseWheelEvent(board, java.awt.event.MouseEvent.MOUSE_WHEEL, 0, 0, 10, 10, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, notches));
    }

    private void drag(String from, String to) {
        mouse(MouseEvent.MOUSE_PRESSED, center(from));
        mouse(MouseEvent.MOUSE_DRAGGED, center(to));
        mouse(MouseEvent.MOUSE_RELEASED, center(to));
    }

    private void click(String square) {
        mouse(MouseEvent.MOUSE_PRESSED, center(square));
        mouse(MouseEvent.MOUSE_RELEASED, center(square));
    }

    private String movetext() {
        String pgn = view.tree().toPgn();
        return pgn.substring(pgn.indexOf("\n\n") + 2).trim().replace('\n', ' ');
    }

    @Test
    void enteringANewGameWithVariationsAndSavingIt() throws Exception {
        drag("e2", "e4");
        drag("e7", "e5");
        click("g1");
        click("f3"); // click the piece, then the square
        drag("e4", "e6"); // not a legal move: nothing happens
        drag("a2", "a3"); // not this side's turn: nothing happens
        assertEquals("1. e4 e5 2. Nf3 *", movetext());
        assertTrue(view.isDirty());

        view.goBack();
        view.goBack();
        assertEquals("e4", view.current().san());
        wheel(1); // the wheel over the board plays the main line
        assertEquals("e5", view.current().san());
        wheel(2);
        assertEquals("Nf3", view.current().san(), "and stops at its end");
        wheel(-2);
        assertEquals("e4", view.current().san());
        drag("c7", "c5"); // the game already continues with 1...e5: this becomes a variation
        drag("g1", "f3");
        assertEquals("1. e4 e5 (1... c5 2. Nf3) 2. Nf3 *", movetext());

        MoveNode c5 = view.current().parent();
        view.setSymbol(c5, 5);
        view.setEvaluation(c5, 16);
        view.setEvaluation(c5, 14); // a position has one evaluation: the new one replaces the old
        assertEquals(List.of(5, 14), c5.nags());
        view.setSymbol(c5, 0);
        assertEquals(List.of(14), c5.nags(), "the symbol of the move and that of the position are apart");
        view.setEvaluation(c5, 0);
        view.setSymbol(c5, 5);
        assertEquals(List.of(5), c5.nags());
        view.tree().setComments(c5, null, "The Sicilian.");
        board.setFlipped(true);
        drag("d7", "d6"); // the flipped board maps the mouse to the right squares
        assertEquals("1. e4 e5 (1... c5!? {The Sicilian.} 2. Nf3 d6) 2. Nf3 *", movetext());

        // the game on the board goes to the clipboard as it is, saved or not - where there is a clipboard
        if (!java.awt.GraphicsEnvironment.isHeadless()) {
            view.copyBoardGame();
        }

        // every change can be taken back, and made again
        String before = movetext();
        view.promote(view.current());
        assertFalse(before.equals(movetext()));
        view.undo();
        assertEquals(before, movetext(), "the variation is a variation again");
        assertEquals("d6", view.current().san(), "and the game is at the move it was at");
        view.redo();
        assertFalse(before.equals(movetext()));
        view.undo();
        view.undo(); // the move d6
        // (the comment was written into the game behind the view's back, with the move: it goes with the move)
        assertEquals("1. e4 e5 (1... c5!? 2. Nf3) 2. Nf3 *", movetext());
        assertEquals("Nf3", view.current().san(), "the move taken back is not in the game: the one before it is shown");
        view.redo();
        assertEquals(before, movetext());
        drag("b8", "c6"); // a new change: what was taken back before it cannot come again
        view.undo();
        view.redo();
        view.redo();
        view.undo();
        assertEquals(before, movetext());
        view.goForward();
        view.promote(view.current());
        assertEquals("1. e4 c5!? {The Sicilian.} (1... e5 2. Nf3) 2. Nf3 d6 *", movetext());
        view.deleteMove(view.current());
        assertEquals("Nf3", view.current().san(), "after deleting the current move the view steps back");

        assertEquals(-1, view.gameId());
        assertTrue(view.saveGame());
        assertFalse(view.isDirty());
        assertEquals(1, view.gameId());
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(2, db.gameCount());
            assertEquals("The Sicilian.", db.game(1).moves().get(1).comment());
            assertEquals("e5", db.game(1).moves().get(1).variations().get(0).moves().get(0).san());
        }
    }

    @Test
    void editingAnExistingGame() throws Exception {
        view.openGame(0);
        assertEquals(0, view.gameId());
        drag("e2", "e4");
        drag("c7", "c5"); // moves that are already in the game only walk along it
        assertFalse(view.isDirty());
        assertEquals("c5", view.current().san());

        drag("b1", "c3"); // 2.Nc3 instead of 2.Nf3
        assertTrue(view.isDirty());
        assertEquals("1. e4 c5 2. Nf3 (2. Nc3) 2... e6 3. d4 cxd4 4. Nxd4 Nc6 0-1", movetext());
        assertTrue(view.saveGame());
        assertEquals(0, view.gameId(), "a new variation does not change which game it is");

        view.goToEnd();
        assertEquals("Nc3", view.current().san(), "End goes to the end of the line the view is in");
        view.goToStart();
        assertNull(view.current().san());
        view.goForward();
        view.goToEnd();
        assertEquals("Nc6", view.current().san());
        drag("f1", "b5"); // a move at the end of the main line changes the game itself
        assertTrue(view.saveGame());
        assertEquals(0, view.gameId(), "the edited game keeps its number");
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            assertEquals(1, db.gameCount());
            assertEquals(9, db.game(0).plyCount());
            assertEquals("Karpov, Anatoly", db.game(0).info().white());
            assertEquals(1, db.find(cz.openchessdb.db.GameFilter.all().position(db.game(0).moves().get(8).fenAfter())).size(),
                    "and is found by the position after its new move");
        }
    }

    private boolean press(java.awt.Component focused, int keyCode, int modifiers) {
        boolean taken = view.replayKey(new java.awt.event.KeyEvent(focused, java.awt.event.KeyEvent.KEY_PRESSED, 0, modifiers,
                keyCode, java.awt.event.KeyEvent.CHAR_UNDEFINED));
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
            try {
                javax.swing.SwingUtilities.invokeAndWait(() -> {}); // what the key put off until after itself has happened
            } catch (InterruptedException | java.lang.reflect.InvocationTargetException e) {
                throw new IllegalStateException(e);
            }
        }
        return taken;
    }

    @Test
    void aStepThroughTheGameIsHeardAndAJumpIsNot() {
        org.junit.jupiter.api.Assumptions.assumeTrue(Sounds.on());
        view.startGame(cz.openchessdb.model.GameTree.newGame());
        String[][] moves = {{"e2", "e4", "e4"}, {"e7", "e5", "e5"}, {"d1", "h5", "Qh5"}, {"b8", "c6", "Nc6"}, {"f1", "c4", "Bc4"},
                {"g8", "f6", "Nf6"}, {"h5", "f7", "Qxf7#"}};
        for (String[] move : moves) {
            Sounds.last = null;
            drag(move[0], move[1]);
            assertEquals(move[2], view.current().san());
            assertEquals(Sounds.of(move[2]), Sounds.last, move[2]);
        }
        assertEquals(Sounds.Kind.MATE, Sounds.last);
        Sounds.last = null;
        view.game().goToStart();
        view.game().goBack();
        assertNull(Sounds.last, "going back and jumping are silent");
        view.goForward();
        assertEquals(Sounds.Kind.MOVE, Sounds.last);
        Sounds.last = null;
        view.goToEnd();
        assertNull(Sounds.last);
    }

    @Test
    void arrowKeysReplayTheGameWhereverTheFocusIs() {
        final int left = java.awt.event.KeyEvent.VK_LEFT, right = java.awt.event.KeyEvent.VK_RIGHT;
        view.openGame(0);
        assertTrue(press(board, right, 0));
        assertEquals("e4", view.current().san());
        // with the focus in the game list or on a button the arrows still replay
        assertTrue(press(view.games().table(), right, 0));
        assertEquals("c5", view.current().san());
        assertTrue(press(view.games().table(), left, 0));
        assertEquals("e4", view.current().san());
        assertTrue(press(view.games().table(), java.awt.event.KeyEvent.VK_END, 0));
        assertEquals("Nc6", view.current().san());
        assertTrue(press(board, java.awt.event.KeyEvent.VK_HOME, 0));
        assertNull(view.current().san());
        assertTrue(press(board, left, 0), "at the start the key is still taken, it just has nowhere to go");
        assertNull(view.current().san());

        // typing in the search field keeps its own arrow keys
        assertFalse(press(view.games().filterField(), right, 0));
        assertNull(view.current().san());
        // other keys, key combinations and other windows are none of its business
        assertFalse(press(view.games().table(), java.awt.event.KeyEvent.VK_DOWN, 0), "Down in the list moves the selection");
        assertFalse(press(board, right, java.awt.event.KeyEvent.SHIFT_DOWN_MASK));
        assertFalse(press(new javax.swing.JButton("in a dialog"), right, 0));
        assertFalse(view.replayKey(new java.awt.event.KeyEvent(board, java.awt.event.KeyEvent.KEY_RELEASED, 0, 0,
                right, java.awt.event.KeyEvent.CHAR_UNDEFINED)));
        assertNull(view.current().san());
    }

    /** The button of that name or symbol somewhere in the component. */
    private static javax.swing.AbstractButton buttonNamed(java.awt.Container in, String text) {
        for (java.awt.Component c : in.getComponents()) {
            if (c instanceof javax.swing.AbstractButton b && b.getText() != null && b.getText().contains(text)) {
                return b;
            }
            if (c instanceof java.awt.Container k) {
                javax.swing.AbstractButton found = buttonNamed(k, text);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** A second game in the database of the tests, and the database open again. */
    private void addSecondGame() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[White \"Morphy, Paul\"]\n[Black \"Anderssen, Adolf\"]\n\n1. e4 e5 2. Nf3 Nc6 *");
        }
        view.openDatabase(dir);
    }

    @Test
    void severalGamesAreOpenInTabsEachWithItsOwnBoard() throws Exception {
        addSecondGame();
        view.openGame(0);
        GamePane first = view.game();
        assertEquals(1, view.gameTabs().getTabCount());
        assertEquals("Karpov,A \u2013 Kasparov,G", view.gameTabs().getTitleAt(0));

        // a new tab: another game with a board of its own, and the first one as it was
        GamePane second = view.newGameTab();
        assertNotSame(first, second);
        assertSame(second, view.game());
        assertEquals(2, view.gameTabs().getTabCount());
        assertSame(second, view.gameTabs().getSelectedComponent());
        assertEquals("new game", view.gameTabs().getTitleAt(1));
        view.validate(); // the new board gets its place, as it does in a window
        board = view.board();
        assertNotSame(first.board, board);
        drag("d2", "d4");
        assertEquals("d4", view.current().san());
        assertTrue(second.dirty);
        assertEquals("new game *", view.gameTabs().getTitleAt(1));
        assertFalse(first.dirty);
        assertNull(first.current.san(), "the first game is where it was");
        assertEquals(-1, view.gameId());

        // choosing the tab of the first game makes it the one that commands act on
        view.gameTabs().setSelectedIndex(0);
        assertSame(first, view.game());
        assertEquals(0, view.gameId());
        view.goForward();
        assertEquals("e4", first.current.san());
        assertEquals("d4", second.current.san());

        // a game opened in a new tab; a game that is open already is not opened twice
        view.openGameInTab(1);
        assertEquals(3, view.gamePanes().size());
        GamePane third = view.game();
        assertEquals(1, third.gameId);
        assertEquals("Morphy,P \u2013 Anderssen,A", view.gameTabs().getTitleAt(2));
        view.openGameInTab(0);
        assertEquals(3, view.gamePanes().size());
        assertSame(first, view.game());
        view.openGame(1);
        assertSame(third, view.game(), "the tab that has the game comes to the front");
        assertEquals(0, first.gameId, "and the game that was in front stays as it is");

        // going through the list with the keys passes over a game that is open in another tab
        view.choose(first);
        assertTrue(press(view.board(), java.awt.event.KeyEvent.VK_DOWN, java.awt.event.KeyEvent.CTRL_DOWN_MASK));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertSame(first, view.game(), "game 2 is in its own tab, and there is none after it");
        assertEquals(0, first.gameId);
        assertEquals(1, third.gameId);
        view.choose(third);

        // the keys: a new tab, and closing the tab in front
        assertTrue(press(view.board(), java.awt.event.KeyEvent.VK_T, java.awt.event.KeyEvent.CTRL_DOWN_MASK));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(4, view.gamePanes().size());
        assertTrue(press(view.board(), java.awt.event.KeyEvent.VK_W, java.awt.event.KeyEvent.CTRL_DOWN_MASK));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(3, view.gamePanes().size());

        // closing: a saved game goes without a word, and who closes a tab behind the one in front stays where they are
        view.choose(second);
        view.closeGame(third);
        assertSame(second, view.game());
        view.closeGame(first);
        assertEquals(List.of(second), view.gamePanes());
        assertSame(second, view.game());
        second.dirty = false;
        view.closeGame(second);
        assertEquals(1, view.gamePanes().size());
        assertEquals(1, view.gameTabs().getTabCount());
        assertNotSame(second, view.game());
        assertEquals(-1, view.gameId());
    }

    @Test
    void aFreshGameIsAsGoodAsANewTab() throws Exception {
        view.openGameInTab(0);
        assertEquals(1, view.gamePanes().size(), "nothing was done to the new game: the game opens in its place");
        assertEquals(0, view.gameId());
    }

    @Test
    void aGameGoesIntoAWindowOfItsOwnAndBack() throws Exception {
        addSecondGame();
        view.openGame(0);
        GamePane first = view.game();
        view.openGameInTab(1);
        GamePane second = view.game();
        view.detachGame(first, null);
        assertTrue(view.isDetached(first));
        assertEquals(1, view.gameTabs().getTabCount());
        assertSame(first, view.game(), "the game of the new window is the one to work with");
        assertTrue(first.inSight() && second.inSight(), "both can be seen: one in its window, one as the only tab");
        view.goForward();
        assertEquals("e4", first.current.san());
        assertNull(second.current.san());

        // the window has a ribbon of its own, with what is done to a game; its buttons act on the game of the window
        Ribbon ribbon = view.gameRibbon(first);
        assertEquals(3, ribbon.getTabCount());
        assertEquals(List.of("Game", "Annotate", "Analysis"), List.of(ribbon.getTitleAt(0), ribbon.getTitleAt(1), ribbon.getTitleAt(2)));
        view.choose(second);
        buttonNamed(ribbon, "Flip board").doClick();
        assertTrue(first.board.isFlipped());
        assertFalse(second.board.isFlipped());
        assertSame(first, view.game(), "the game of the window is the one to work with again");
        buttonNamed(ribbon, "Good").doClick();
        assertEquals("e4!", first.tree.toPgn().lines().filter(l -> l.startsWith("1.")).findFirst().orElse("").substring(3, 6));

        // all games in windows: the place of the tabs says so
        view.detachGame(second, null);
        assertEquals(0, view.gameTabs().getTabCount());
        assertSame(second, view.game());

        view.attachGame(first);
        assertFalse(view.isDetached(first));
        assertEquals(1, view.gameTabs().getTabCount());
        assertSame(first, view.game());
        view.attachGame(second);
        assertEquals(2, view.gameTabs().getTabCount());
        assertSame(first, view.gameTabs().getComponentAt(0), "among the tabs in the order the games were begun in");
        assertSame(second, view.game());
        assertFalse(first.inSight());
        assertEquals(List.of(first, second), view.gamePanes());

        // what a window built anew needs to open the games again
        view.detachGame(first, null);
        List<MainView.OpenGame> saved = view.openGames();
        // ... the first one a move on and its board turned, as it was left above
        assertEquals(List.of(new MainView.OpenGame(dir, 0, true, true, -1, null, "1", true), new MainView.OpenGame(dir, 1, false, false, -1, null)),
                saved);
        MainView fresh = new MainView();
        view.closeDatabase();
        fresh.openDatabase(dir);
        fresh.reopen(saved);
        assertEquals(2, fresh.gamePanes().size());
        assertEquals(0, fresh.gameId());
        assertTrue(fresh.isDetached(fresh.game()));
        assertEquals(1, fresh.gamePanes().get(1).gameId);
        fresh.closeDatabase();

        // at the next start a game may be gone - its database smaller or not open: it is passed over; a deleted one can be looked at
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.deleteGame(0);
        }
        MainView later = new MainView();
        later.openDatabase(dir);
        later.reopen(List.of(new MainView.OpenGame(dir, 0, false, false, -1, null), new MainView.OpenGame(dir, 99, false, false, 0, "Gone"),
                new MainView.OpenGame(dir.resolveSibling("other.tby"), 0, false, false, -1, null),
                new MainView.OpenGame(dir, 1, false, true, 1, "Kept")));
        assertEquals(List.of(0, 1), later.gamePanes().stream().map(g -> g.gameId).toList(), "the games that are there, in the order they had");
        assertEquals(2, later.gameTabs().getTabCount());
        assertEquals("Kept (1)", later.gameTabs().getTitleAt(1));
        assertSame(later.gamePanes().get(1), later.game());
        later.closeDatabase();
        later.shutdown();
    }

    @Test
    void kibitzersThinkOnlyAboutGamesThatCanBeSeen() throws Exception {
        view.openGame(0);
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        try {
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis of the start position");
            GamePane first = view.game();

            // another tab in front: the engine of the game behind it stops thinking
            GamePane[] second = new GamePane[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> second[0] = view.newGameTab());
            await(() -> kibitzer.infoText().contains("paused"), "pause");
            assertFalse(kibitzer.isRunning());
            assertTrue(second[0].kibitzers.kibitzers().isEmpty(), "the new game has no kibitzer of its own yet");

            // back in front it goes on, with the position the game is at
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                first.goForward();
                view.choose(first);
            });
            assertTrue(kibitzer.isRunning());
            await(() -> kibitzer.text().startsWith("-0.30   1... a5 "), "analysis after coming back");

            // a kibitzer the user stopped stays stopped
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                kibitzer.setRunning(false);
                view.choose(second[0]);
                view.choose(first);
            });
            assertFalse(kibitzer.isRunning());

            // in a window of its own the game is in sight whatever tab is chosen
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                kibitzer.setRunning(true);
                view.detachGame(first, null);
                view.choose(second[0]);
            });
            assertTrue(kibitzer.isRunning());
        } finally {
            view.shutdown();
        }
    }

    @Test
    void gamesSideBySideInOneTabShareTheKibitzersAndOneOfThemHasTheFocus() throws Exception {
        addSecondGame();
        try {
            MultiBoard several = view.openMultiboard(new int[] {0, 1});
            assertEquals(2, view.gameTabs().getTabCount(), "the game the view began with, and the multiboard");
            assertEquals("Multiboard (2)", view.gameTabs().getTitleAt(1));
            assertSame(several, view.gameTabs().getSelectedComponent());
            GamePane first = several.members().get(0), second = several.members().get(1);
            assertEquals("Karpov,A \u2013 Kasparov,G", first.title());
            assertTrue(first.caption().startsWith("Karpov,A \u2013 Kasparov,G"), first.caption());
            assertEquals("Sobek,M", GamePane.surname("Sobek, Martin", true));
            assertEquals("Šebek,Š", GamePane.surname(" Šebek ,  Štěpán", true));
            assertEquals("Sobek", GamePane.surname("Sobek, Martin", false));
            assertEquals("Sobek", GamePane.surname("Sobek", true));
            assertEquals("Sobek", GamePane.surname("Sobek, ", true));
            assertEquals("Duke Karl / Count Isouard", GamePane.surname("Duke Karl / Count Isouard", true));
            assertNull(GamePane.surname("?", true));
            assertSame(several, javax.swing.SwingUtilities.getAncestorOfClass(MultiBoard.class, second.board), "the boards are side by side");
            assertSame(first.board.getParent().getParent().getParent(), second.board.getParent().getParent().getParent());
            assertSame(second, GamePane.of(second.board), "a click on a board is a click on its game");

            // the first game has the focus: it is the one that commands act on
            assertSame(first, several.focused());
            assertSame(first, view.game());
            assertTrue(first.inSight());
            assertFalse(second.inSight());
            view.goForward();
            assertEquals("e4", first.current.san());
            assertNull(second.current.san());

            // the kibitzers are those of the tab, and they think about the game with the focus
            assertSame(first.kibitzers, second.kibitzers);
            KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> kibitzer.text().startsWith("-0.30   1... a5 "), "analysis of the game with the focus");
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(second));
            assertSame(second, several.focused());
            assertSame(second, view.game());
            assertTrue(second.inSight());
            assertFalse(first.inSight());
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis of the game the focus went to");
            view.setSymbol(second.tree.root().next(), 1);
            assertEquals("Multiboard (2) *", view.gameTabs().getTitleAt(1));
            view.game().dirty = false;

            // another tab in front: the engine stops, and goes on when the multiboard is back
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(view.gamePanes().get(0)));
            await(() -> kibitzer.infoText().contains("paused"), "pause");
            assertFalse(second.inSight());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(second));
            assertTrue(kibitzer.isRunning());

            // games that are open already are not opened once more
            assertNull(view.openMultiboard(new int[] {0, 1}));
            assertEquals(2, view.gameTabs().getTabCount());

            // a game for a new tab gets a tab, also when the game with the focus is an empty one
            second.setGame(cz.openchessdb.model.GameTree.newGame(), -1, null);
            assertEquals(-1, second.gameId);
            view.openGameInTab(1);
            assertEquals(3, view.gameTabs().getTabCount());
            assertNotSame(second, view.game());
            view.closeGame(view.game());
            view.choose(second);
            view.openGame(1);
            assertEquals(1, second.gameId);

            // the tab is closed with all its games, and a view built anew has them side by side again
            view.renameMultiboard(several, "Karpov");
            List<MainView.OpenGame> saved = view.openGames();
            assertEquals(List.of(new MainView.OpenGame(dir, 0, false, false, 0, "Karpov", "1", false),
                    new MainView.OpenGame(dir, 1, false, true, 0, "Karpov")), saved);
            view.closeGame(view.game());
            assertEquals(1, view.gameTabs().getTabCount());
            assertEquals(1, view.gamePanes().size());
            view.reopen(saved);
            assertEquals(1, view.gameTabs().getTabCount(), "the empty game the view began with is not what was open");
            MultiBoard again = (MultiBoard) view.gameTabs().getSelectedComponent();
            assertEquals("Karpov (2)", view.gameTabs().getTitleAt(0), "under the name it was given");
            assertEquals(2, again.members().size());
            assertSame(again.members().get(1), view.game(), "the game that had the focus has it again");
            assertEquals(1, view.game().gameId);
        } finally {
            view.shutdown();
        }
    }

    @Test
    void gamesFoundByPositionOpenAtThatPositionAlsoInANewTabAndSideBySide() throws Exception {
        addSecondGame();
        view.openGame(0);
        view.goForward(); // 1. e4, which both games begin with
        view.games().setFollowsBoard(true);
        view.searchPosition(view.current().board().toFen());
        int found = view.games().table().getRowCount();
        assertEquals(2, found);

        // a new tab: the list stays as it is, and the game is at the position that was searched for
        view.openGameInTab(1);
        assertEquals(1, view.game().gameId);
        assertEquals("e4", view.current().san());
        assertEquals(found, view.games().table().getRowCount(), "the empty board of the new tab was not followed");
        view.closeGame(view.game());
        view.closeGame(view.game());

        // side by side: every board at that position
        MultiBoard several = view.openMultiboard(new int[] {0, 1});
        several.members().forEach(g -> assertEquals("e4", g.current.san()));
        assertEquals(found, view.games().table().getRowCount());
    }

    @Test
    void gamesOfTheListJoinAMultiboardPickedByItsName() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            for (int i = 1; i <= 21; i++) {
                db.addGame("[White \"White " + i + "\"]\n[Black \"Black " + i + "\"]\n\n1. d4 d5 *");
            }
        }
        view.openDatabase(dir);
        javax.swing.JTable table = view.games().table();
        javax.swing.JPopupMenu menu = view.games().menu();
        javax.swing.JMenu add = (javax.swing.JMenu) menu.getComponent(3);
        Runnable menuOpens = () -> {
            for (javax.swing.event.PopupMenuListener l : menu.getPopupMenuListeners()) {
                l.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(menu));
            }
        };
        java.util.function.Supplier<List<String>> offered = () -> java.util.stream.IntStream.range(0, add.getItemCount())
                .mapToObj(i -> add.getItem(i).getText()).toList();
        assertEquals("Add to a multiboard", add.getText());
        table.setRowSelectionInterval(3, 3);
        menuOpens.run();
        assertFalse(add.isVisible(), "there is no multiboard to add to");

        // two multiboards: the first is called by the user, the second goes by its number
        MultiBoard sicilian = view.openMultiboard(new int[] {0, 1});
        assertEquals("Multiboard (2)", view.gameTabs().getTitleAt(1));
        view.renameMultiboard(sicilian, "  Sicilian ");
        assertEquals("Sicilian (2)", view.gameTabs().getTitleAt(1));
        MultiBoard second = view.openMultiboard(new int[] {2, 3});
        assertEquals("Multiboard 2 (2)", view.gameTabs().getTitleAt(2));
        assertEquals("Sicilian", view.openGames().get(0).multiboardName(), "a view built anew calls it the same");
        assertNull(view.openGames().get(2).multiboardName());

        // the menu of the list offers both by name; the games go where the user says, not to the one in front
        table.setRowSelectionInterval(1, 5);
        menuOpens.run();
        assertTrue(add.isVisible());
        assertTrue(add.isEnabled());
        assertEquals(List.of("Sicilian (2)", "Multiboard 2 (2)"), offered.get());
        add.getItem(0).doClick();
        // a game that is open already is not there twice; the first of the new ones has the focus
        assertEquals(List.of(0, 1, 4, 5), sicilian.members().stream().map(g -> g.gameId).toList());
        assertEquals(2, second.members().size());
        assertSame(sicilian, view.gameTabs().getSelectedComponent(), "the multiboard comes to the front");
        assertEquals(4, sicilian.focused().gameId);
        assertSame(sicilian.focused(), view.game());
        assertEquals("Sicilian (4)", view.gameTabs().getTitleAt(1));
        assertEquals("Sicilian: 2 games added; 3 left out \u2013 open already, not readable, or beyond the 16 a multiboard takes",
                view.statusText());

        // one game, as well; and no more than a multiboard takes
        view.addToMultiboard(second, new int[] {6});
        assertEquals("Multiboard 2: 1 games added", view.statusText());
        assertEquals("Multiboard 2 (3)", view.gameTabs().getTitleAt(2));
        view.addToMultiboard(sicilian, java.util.stream.IntStream.range(7, 22).toArray());
        assertEquals(MultiBoard.MOST, sicilian.members().size());
        assertEquals("Sicilian: 12 games added; 3 left out \u2013 open already, not readable, or beyond the 16 a multiboard takes",
                view.statusText());
        menuOpens.run();
        assertEquals(List.of("Sicilian (16)", "Multiboard 2 (3)"), offered.get());
        assertEquals(List.of(false, true), List.of(add.getItem(0).isEnabled(), add.getItem(1).isEnabled()), "a full multiboard takes no more");

        // a game added is a game of the multiboard like the others: it goes out of it again
        view.removeFromMultiboard(sicilian.members().get(15));
        assertEquals("Sicilian (15)", view.gameTabs().getTitleAt(1));
        // an empty name takes the name back; the number of a multiboard that was closed is free again
        view.renameMultiboard(sicilian, " ");
        assertEquals("Multiboard (15)", view.gameTabs().getTitleAt(1));
        view.closeGame(second.focused());
        assertEquals(2, view.gameTabs().getTabCount());
        view.openMultiboard(new int[] {2, 3});
        assertEquals("Multiboard 2 (2)", view.gameTabs().getTitleAt(2));
    }

    @Test
    void aGameGoesFromItsTabIntoAMultiboard() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            for (int i = 1; i <= 4; i++) {
                db.addGame("[White \"White " + i + "\"]\n[Black \"Black " + i + "\"]\n\n1. d4 d5 *");
            }
        }
        view.openDatabase(dir);
        view.openGame(0);
        GamePane own = view.game();
        board = view.board();
        drag("d2", "d4"); // a change that is not saved goes with the game
        String moves = movetext();
        java.util.function.Function<java.awt.Component, List<String>> offered = tab -> java.util.Arrays
                .stream(view.tabMenu(tab).getComponents()).map(c -> c instanceof javax.swing.JMenuItem item ? item.getText() : "-")
                .takeWhile(text -> !text.equals("-")).toList(); // up to the commands that close several tabs
        // the key that closes a tab is named as the platform has it: Ctrl+W, on a Mac Command-W
        String w = (System.getProperty("os.name", "").toLowerCase().contains("mac") ? "\u2318" : "Ctrl+") + "W";
        assertEquals(List.of("Open in a window of its own", "Close this game (" + w + ")"), offered.apply(own), "no multiboard to add to");

        MultiBoard first = view.openMultiboard(new int[] {1, 2});
        MultiBoard second = view.openMultiboard(new int[] {3, 4});
        view.renameMultiboard(second, "Queen's Gambit");
        assertEquals(List.of("Open in a window of its own", "Add to a multiboard", "Close this game (" + w + ")"), offered.apply(own));
        assertEquals(List.of("Rename\u2026", "Close the multiboard with all its games (" + w + ")"), offered.apply(second));
        javax.swing.JMenu into = (javax.swing.JMenu) view.tabMenu(own).getComponent(1);
        assertEquals(List.of("Multiboard (2)", "Queen's Gambit (2)"), List.of(into.getItem(0).getText(), into.getItem(1).getText()));
        into.getItem(1).doClick();

        // the tab of the game is gone; the game is a board of the multiboard, as it was
        assertEquals(2, view.gameTabs().getTabCount());
        assertEquals("Queen's Gambit (3) *", view.gameTabs().getTitleAt(1));
        assertSame(second, view.gameTabs().getSelectedComponent());
        GamePane member = second.members().get(2);
        assertSame(member, view.game());
        assertSame(member, second.focused());
        assertEquals(0, member.gameId);
        assertTrue(member.dirty);
        assertEquals(moves, movetext());
        assertEquals("d4", member.current.san());
        assertFalse(view.gamePanes().contains(own));
        assertEquals(2, first.members().size());
        assertEquals("Queen's Gambit: 1 games added", view.statusText());
        view.undo();
        assertFalse(member.dirty, "what was done in the tab is taken back in the multiboard");

        // and back into a tab of its own; a full multiboard takes no more
        GamePane back = view.toOwnTab(member);
        assertEquals(0, back.gameId);
        assertEquals("Queen's Gambit (2)", view.gameTabs().getTitleAt(1));

        // the tab of the game dragged onto the tab of a multiboard and dropped there does the same
        view.validate();
        javax.swing.JTabbedPane tabs = view.gameTabs();
        assertSame(back, tabs.getComponentAt(2));
        java.awt.Rectangle from = tabs.getBoundsAt(2), to = tabs.getBoundsAt(0);
        java.util.function.BiConsumer<Integer, java.awt.Rectangle> mouseAt = (id, tab) -> tabs.dispatchEvent(new MouseEvent(tabs, id,
                System.currentTimeMillis(), id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK,
                (int) tab.getCenterX(), (int) tab.getCenterY(), (int) tab.getCenterX(), (int) tab.getCenterY(), 1, false, MouseEvent.BUTTON1));
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, from);
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, to);
        assertEquals(java.awt.Cursor.MOVE_CURSOR, tabs.getCursor().getType(), "the pointer says the game can be dropped here");
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, to);
        assertEquals(java.awt.Cursor.DEFAULT_CURSOR, tabs.getCursor().getType());
        assertEquals(List.of("Multiboard (3)", "Queen's Gambit (2)"), List.of(tabs.getTitleAt(0), tabs.getTitleAt(1)));
        assertEquals(2, tabs.getTabCount());
        assertEquals(0, first.members().get(2).gameId);
        assertSame(first.members().get(2), view.game());
        assertFalse(view.isDetached(view.game()));
        assertNull(view.toMultiboard(second.members().get(0), first), "a game of a multiboard is not what this moves");
    }

    @Test
    void tabsOfGamesAreJoinedIntoAMultiboard() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            for (int i = 1; i <= 3; i++) {
                db.addGame("[White \"White " + i + "\"]\n[Black \"Black " + i + "\"]\n\n1. d4 d5 *");
            }
        }
        view.openDatabase(dir);
        view.openGamesInTabs(new int[] {0, 1, 2, 3});
        GamePane fresh = view.newGameTab(); // an empty new game, at the end
        List<GamePane> tabs = view.gamePanes();
        assertEquals(5, view.gameTabs().getTabCount());
        java.util.function.Function<javax.swing.JMenu, List<String>> items = menu -> java.util.Arrays.stream(menu.getMenuComponents())
                .map(c -> c instanceof javax.swing.JMenuItem item ? item.getText() : "-").toList();

        // the menu of a tab: this game with one of the others, or with all - but not with a board nothing is on
        javax.swing.JMenu with = (javax.swing.JMenu) view.tabMenu(tabs.get(1)).getComponent(1);
        assertEquals("New multiboard with", with.getText());
        assertEquals(List.of("Karpov,A \u2013 Kasparov,G", "White 2 \u2013 Black 2", "White 3 \u2013 Black 3", "new game", "-", "all games in tabs"),
                items.apply(with));
        view.choose(tabs.get(1));
        view.validate();
        board = view.board();
        drag("e2", "e4");
        assertTrue(view.game().dirty);
        with.getItem(2).doClick(); // with "White 3 - Black 3"
        // the multiboard is where the tab of the first game was; the games are as they were
        assertEquals(List.of("Karpov,A \u2013 Kasparov,G", "Multiboard (2) *", "White 2 \u2013 Black 2", "new game"),
                java.util.stream.IntStream.range(0, 4).mapToObj(view.gameTabs()::getTitleAt).toList());
        MultiBoard several = (MultiBoard) view.gameTabs().getComponentAt(1);
        assertSame(several, view.gameTabs().getSelectedComponent());
        assertEquals(List.of(1, 3), several.members().stream().map(g -> g.gameId).toList());
        assertSame(several.members().get(0), view.game());
        assertEquals("e4", view.game().current.san());
        assertTrue(view.game().dirty);
        assertEquals("Multiboard: 2 games", view.statusText());

        // all that are left, from the tab of the last one: a second multiboard, without the empty board
        javax.swing.JMenu rest = (javax.swing.JMenu) view.tabMenu(view.gameTabs().getComponentAt(2)).getComponent(2);
        assertEquals("New multiboard with", rest.getText());
        rest.getItem(rest.getItemCount() - 1).doClick();
        assertEquals(List.of("Multiboard (2) *", "Multiboard 2 (2)", "new game"),
                java.util.stream.IntStream.range(0, view.gameTabs().getTabCount()).mapToObj(view.gameTabs()::getTitleAt).toList());
        MultiBoard second = (MultiBoard) view.gameTabs().getComponentAt(1);
        assertEquals(List.of(2, 0), second.members().stream().map(g -> g.gameId).toList(), "the game of the tab first, then the others");
        assertSame(second.members().get(0), view.game());
        assertSame(fresh, view.gameTabs().getComponentAt(2));
        assertEquals(5, view.gamePanes().size());

        // one game alone is not joined with anything
        assertNull(view.joinTabs(List.of(fresh)));
        assertNull(view.joinTabs(List.of(fresh, second.members().get(0))), "a game of a multiboard is not a tab to join");
    }

    @Test
    void tabsAreMovedAmongTheTabsAndClosedSeveralAtOnce() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            for (int i = 1; i <= 5; i++) {
                db.addGame("[White \"White " + i + "\"]\n[Black \"Black " + i + "\"]\n\n1. d4 d5 *");
            }
        }
        view.openDatabase(dir);
        view.openGamesInTabs(new int[] {0, 1, 2, 3});
        view.openMultiboard(new int[] {4, 5});
        view.validate();
        javax.swing.JTabbedPane tabs = view.gameTabs();
        java.util.function.Supplier<List<String>> order = () -> java.util.stream.IntStream.range(0, tabs.getTabCount())
                .mapToObj(i -> tabs.getComponentAt(i) instanceof GamePane g ? String.valueOf(g.gameId) : "M").toList();
        assertEquals(List.of("0", "1", "2", "3", "M"), order.get());
        GamePane front = view.gamePanes().get(1);
        view.choose(front);

        // a tab takes the place it is moved to; the tab in front stays in front, and the games are in the order of their tabs
        view.moveTab(tabs.getComponentAt(0), 2);
        assertEquals(List.of("1", "2", "0", "3", "M"), order.get());
        assertSame(front, tabs.getSelectedComponent());
        assertSame(front, view.game());
        assertEquals(List.of(1, 2, 0, 3, 4, 5), view.gamePanes().stream().map(g -> g.gameId).toList());
        assertEquals(List.of(1, 2, 0, 3, 4, 5), view.openGames().stream().map(MainView.OpenGame::id).toList(), "as they come back at the next start");

        // with the mouse: dropped on another tab, on the end of the tab of a multiboard, and after the last tab
        java.util.function.BiConsumer<Integer, java.awt.Point> mouseAt = (id, at) -> tabs.dispatchEvent(new MouseEvent(tabs, id,
                System.currentTimeMillis(), id == MouseEvent.MOUSE_RELEASED ? 0 : MouseEvent.BUTTON1_DOWN_MASK,
                at.x, at.y, at.x, at.y, 1, false, MouseEvent.BUTTON1));
        java.util.function.IntFunction<java.awt.Point> middle = i -> new java.awt.Point((int) tabs.getBoundsAt(i).getCenterX(), (int) tabs.getBoundsAt(i).getCenterY());
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, middle.apply(3));
        assertNull(view.tabDrag());
        // on its way the tab is seen: its outline under the pointer, and a line where it would go - or the multiboard that would take it
        java.awt.Rectangle moved = tabs.getBoundsAt(3), target = tabs.getBoundsAt(0), board = tabs.getBoundsAt(4);
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, middle.apply(0));
        MainView.TabDrag drag = view.tabDrag();
        assertEquals("White 3 \u2013 Black 3", drag.title());
        assertEquals(moved.getSize(), drag.ghost().getSize());
        assertEquals((int) target.getCenterX(), (int) drag.ghost().getCenterX(), "taken in its middle, it is under the pointer with its middle");
        assertEquals(target.x - 2, drag.marker().x, "to the left: before the tab it is dropped on");
        assertEquals(target.y, drag.ghost().y, "among the tabs");
        assertNull(drag.into());
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, middle.apply(4));
        assertEquals(board, view.tabDrag().into());
        assertNull(view.tabDrag().marker());
        assertTrue(view.tabDrag().ghost().y >= board.y + board.height, "under the tab of the multiboard, whose name stays in sight");
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, new java.awt.Point(board.x + board.width - 3, (int) board.getCenterY()));
        assertNull(view.tabDrag().into());
        assertEquals(board.x + board.width - 2, view.tabDrag().marker().x, "to the right: after it");
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, new java.awt.Point(300, 400)); // out of the tabs: a window of its own is what it would get
        assertNull(view.tabDrag().marker());
        assertEquals(400 - (int) (moved.getCenterY() - moved.y), view.tabDrag().ghost().y, "there the outline follows the pointer");
        BufferedImage picture = new BufferedImage(tabs.getWidth(), tabs.getHeight(), BufferedImage.TYPE_INT_RGB);
        tabs.paint(picture.getGraphics()); // painted without a complaint
        mouseAt.accept(MouseEvent.MOUSE_DRAGGED, middle.apply(0));
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, middle.apply(0));
        assertNull(view.tabDrag(), "dropped: nothing more to show");
        view.validate();
        assertEquals(List.of("3", "1", "2", "0", "M"), order.get());
        java.awt.Rectangle multi = tabs.getBoundsAt(4);
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, middle.apply(0));
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, new java.awt.Point(multi.x + multi.width - 3, (int) multi.getCenterY()));
        view.validate();
        assertEquals(List.of("1", "2", "0", "M", "3"), order.get(), "the end of its tab is a place, not the multiboard");
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, middle.apply(3)); // the multiboard is moved like a game
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, middle.apply(1));
        view.validate();
        assertEquals(List.of("1", "M", "2", "0", "3"), order.get());
        java.awt.Rectangle last = tabs.getBoundsAt(4);
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, middle.apply(0));
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, new java.awt.Point(last.x + last.width + 60, (int) last.getCenterY()));
        view.validate();
        assertEquals(List.of("M", "2", "0", "3", "1"), order.get());
        mouseAt.accept(MouseEvent.MOUSE_PRESSED, middle.apply(2)); // a click moves nothing
        mouseAt.accept(MouseEvent.MOUSE_RELEASED, middle.apply(2));
        assertEquals(List.of("M", "2", "0", "3", "1"), order.get());
        assertEquals(6, view.gamePanes().size());

        // what is open comes back as it is: the tabs in their order - a multiboard before the games as well - and
        // the boards of a multiboard in theirs, also the one that joined them from a tab to the left of it
        view.moveTab(tabs.getComponentAt(0), 1);
        view.toMultiboard((GamePane) tabs.getComponentAt(0), (MultiBoard) tabs.getComponentAt(1));
        assertEquals(List.of("M", "0", "3", "1"), order.get());
        // ... every game at the move it is at, and its board turned as it is
        GamePane inTab = (GamePane) tabs.getComponentAt(1), onBoard = ((MultiBoard) tabs.getComponentAt(0)).members().get(1);
        inTab.goToEnd();
        inTab.flipBoard();
        String lastMove = inTab.current.san();
        onBoard.goToStart();
        onBoard.goForward();
        onBoard.goForward();
        String third = onBoard.current.san();
        assertEquals("2", onBoard.place());
        List<MainView.OpenGame> saved = view.openGames();
        assertEquals(List.of(4, 5, 2, 0, 3, 1), saved.stream().map(MainView.OpenGame::id).toList());
        assertEquals(List.of("", "2", "", String.valueOf(plies(inTab)), "", ""), saved.stream().map(MainView.OpenGame::place).toList());
        assertEquals(List.of(false, false, false, true, false, false), saved.stream().map(MainView.OpenGame::flipped).toList());

        // the menu of a tab closes the tabs on one side of it, or all of them
        java.util.function.Function<Integer, List<javax.swing.JMenuItem>> closing = i -> {
            java.awt.Component[] all = view.tabMenu(tabs.getComponentAt(i)).getComponents();
            return java.util.Arrays.stream(all, all.length - 3, all.length).map(c -> (javax.swing.JMenuItem) c).toList();
        };
        assertEquals(List.of("Close all tabs", "Close all to the left", "Close all to the right"),
                closing.apply(2).stream().map(javax.swing.JMenuItem::getText).toList());
        assertEquals(List.of(true, false, true), closing.apply(0).stream().map(javax.swing.JMenuItem::isEnabled).toList());
        assertEquals(List.of(true, true, false), closing.apply(3).stream().map(javax.swing.JMenuItem::isEnabled).toList());
        closing.apply(2).get(2).doClick();
        assertEquals(List.of("M", "0", "3"), order.get());
        closing.apply(2).get(1).doClick();
        assertEquals(List.of("3"), order.get());
        assertEquals(1, view.gamePanes().size());
        view.openGamesInTabs(new int[] {1, 2});
        closing.apply(1).get(0).doClick();
        assertEquals(List.of("-1"), order.get(), "with the last tab closed there is a new game");

        view.closeDatabase();
        MainView fresh = new MainView();
        fresh.openDatabase(dir);
        fresh.reopen(saved);
        javax.swing.JTabbedPane again = fresh.gameTabs();
        assertEquals(List.of("M", "0", "3", "1"), java.util.stream.IntStream.range(0, again.getTabCount())
                .mapToObj(i -> again.getComponentAt(i) instanceof GamePane g ? String.valueOf(g.gameId) : "M").toList());
        assertEquals(List.of(4, 5, 2), ((MultiBoard) again.getComponentAt(0)).members().stream().map(g -> g.gameId).toList());
        assertEquals(saved, fresh.openGames());
        GamePane tabAgain = (GamePane) again.getComponentAt(1), boardAgain = ((MultiBoard) again.getComponentAt(0)).members().get(1);
        assertEquals(lastMove, tabAgain.current.san());
        assertNull(tabAgain.current.next());
        assertTrue(tabAgain.board.isFlipped());
        assertEquals(third, boardAgain.current.san());
        assertFalse(boardAgain.board.isFlipped());
        // only multiboards: the empty game the view begins with does not stay in front of them
        MainView boardsOnly = new MainView();
        fresh.closeDatabase();
        fresh.shutdown();
        boardsOnly.openDatabase(dir);
        boardsOnly.reopen(saved.subList(0, 3));
        assertEquals(1, boardsOnly.gameTabs().getTabCount());
        assertEquals(3, boardsOnly.gamePanes().size());
        boardsOnly.closeDatabase();
        boardsOnly.shutdown();
    }

    @Test
    void aNewGameNeverTakesThePlaceOfAGameThatIsOpen() throws Exception {
        addSecondGame();
        // the empty game the view begins with gives way: nothing was done to it
        GamePane empty = view.game();
        assertSame(empty, view.startGame(cz.openchessdb.model.GameTree.newGame()));
        assertEquals(1, view.gamePanes().size());

        // a game that is open stays; the new one gets a tab of its own - with Ctrl+N, and from the menu of the button
        view.openGame(0);
        assertSame(empty, view.game());
        assertTrue(press(board, java.awt.event.KeyEvent.VK_N, java.awt.event.InputEvent.CTRL_DOWN_MASK));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(List.of(0, -1), view.gamePanes().stream().map(g -> g.gameId).toList());
        assertEquals("new game", view.gameTabs().getTitleAt(1));
        GamePane fresh = view.game();
        assertSame(fresh, view.gameTabs().getSelectedComponent());
        assertEquals(0, empty.gameId, "the game that was in front is as it was");
        javax.swing.JPopupMenu kinds = fresh.newGameMenu();
        assertEquals(List.of("Standard game", "Chess960 game\u2026", "Game from a position\u2026"),
                java.util.Arrays.stream(kinds.getComponents()).map(c -> ((javax.swing.JMenuItem) c).getText()).toList());
        ((javax.swing.JMenuItem) kinds.getComponent(0)).doClick();
        assertSame(fresh, view.game(), "an empty new game is as good as a new one");
        assertEquals(2, view.gamePanes().size());
        view.validate();
        board = view.board();
        drag("e2", "e4"); // also a game with changes that are not saved stays, and nothing is asked
        ((javax.swing.JMenuItem) fresh.newGameMenu().getComponent(0)).doClick();
        assertEquals(3, view.gamePanes().size());
        assertTrue(fresh.dirty);
        assertEquals("e4", fresh.current.san());
        view.closeGame(view.game());
        fresh.dirty = false;
        view.closeGame(fresh);

        // in a multiboard the new game is another board of it - until the multiboard is full
        MultiBoard several = view.openMultiboard(new int[] {1});
        assertEquals("Multiboard (1)", view.gameTabs().getTitleAt(1));
        GamePane added = view.startGame(cz.openchessdb.model.GameTree.newGame(
                cz.openchessdb.db.chess.Board.fromFen("4k3/8/8/8/8/8/8/4K2R w K - 0 1"), false));
        assertEquals(List.of(1, -1), several.members().stream().map(g -> g.gameId).toList());
        assertSame(added, several.focused());
        assertSame(added, view.game());
        assertEquals("Multiboard (2)", view.gameTabs().getTitleAt(1));
        assertEquals(2, view.gameTabs().getTabCount());
        assertEquals("4k3/8/8/8/8/8/8/4K2R w K - 0 1", added.current.board().toFen());
        assertSame(added, view.startGame(cz.openchessdb.model.GameTree.newGame()), "the empty board is the new game");
        view.choose(several.members().get(0));
        while (several.members().size() < MultiBoard.MOST) {
            GamePane more = view.startGame(cz.openchessdb.model.GameTree.newGame());
            more.dirty = true; // not an empty game to be taken again
            view.choose(several.members().get(0));
        }
        GamePane beside = view.startGame(cz.openchessdb.model.GameTree.newGame());
        assertNull(beside.multiboard, "a full multiboard takes no more: the game gets a tab");
        assertEquals(3, view.gameTabs().getTabCount());
        several.members().forEach(g -> g.dirty = false);
    }

    @Test
    void severalSelectedGamesOpenInATabEach() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            for (int i = 1; i <= 23; i++) {
                db.addGame("[White \"White " + i + "\"]\n[Black \"Black " + i + "\"]\n\n1. d4 d5 *");
            }
        }
        view.openDatabase(dir);
        assertEquals(1, view.gamePanes().size());

        // the list's menu: one game "in a new tab", several "in new tabs" - and then it opens them all
        javax.swing.JTable table = view.games().table();
        javax.swing.JPopupMenu menu = view.games().menu();
        javax.swing.JMenuItem inTabs = (javax.swing.JMenuItem) menu.getComponent(1);
        Runnable menuOpens = () -> {
            for (javax.swing.event.PopupMenuListener l : menu.getPopupMenuListeners()) {
                l.popupMenuWillBecomeVisible(new javax.swing.event.PopupMenuEvent(menu));
            }
        };
        table.setRowSelectionInterval(1, 1);
        menuOpens.run();
        assertEquals("Open in a new tab", inTabs.getText());
        table.setRowSelectionInterval(1, 3);
        menuOpens.run();
        assertEquals("Open in new tabs", inTabs.getText());
        assertTrue(inTabs.isEnabled());
        inTabs.doClick();
        // the empty game the view began with is as good as a new tab; the first of the games is in front
        assertEquals(List.of(1, 2, 3), view.gamePanes().stream().map(g -> g.gameId).toList());
        assertEquals(1, view.game().gameId);
        assertEquals("White 1 \u2013 Black 1", view.gameTabs().getTitleAt(0));
        assertEquals("In tabs: 3 games", view.statusText());

        // what is open already - in a tab or in a multiboard - is not offered to be opened once more
        javax.swing.JMenuItem open = (javax.swing.JMenuItem) menu.getComponent(0), sideBySide = (javax.swing.JMenuItem) menu.getComponent(2);
        javax.swing.JMenuItem add = (javax.swing.JMenuItem) menu.getComponent(3);
        MultiBoard several = view.openMultiboard(new int[] {20, 21});
        for (int[] rows : new int[][] {{1, 3}, {2, 2}, {20, 21}, {3, 20}}) {
            table.setRowSelectionInterval(rows[0], rows[0]);
            table.addRowSelectionInterval(rows[1], rows[1]);
            menuOpens.run();
            assertFalse(inTabs.isEnabled(), rows[0] + " and " + rows[1]);
            assertEquals("Open already \u2013 Enter or a double click brings the game to the front", inTabs.getToolTipText());
            assertEquals("Open in the current tab", open.getText());
            assertFalse(sideBySide.isEnabled());
            assertFalse(add.isEnabled());
            assertEquals(rows[0] == rows[1], open.isEnabled(), "one game is opened: that brings it to the front");
        }
        table.setRowSelectionInterval(3, 4); // one of them is open, the other is not
        menuOpens.run();
        assertTrue(inTabs.isEnabled());
        assertNull(inTabs.getToolTipText());
        assertFalse(sideBySide.isEnabled(), "one game is not several");
        assertTrue(add.isEnabled());
        table.setRowSelectionInterval(3, 5);
        menuOpens.run();
        assertTrue(sideBySide.isEnabled());
        view.openGame(21);
        assertSame(several.members().get(1), view.game(), "the game of the multiboard comes to the front");
        view.closeGame(view.game());

        // a game that is open already keeps its tab, the others get theirs
        view.openGamesInTabs(new int[] {3, 4, 2});
        assertEquals(List.of(1, 2, 3, 4), view.gamePanes().stream().map(g -> g.gameId).toList());
        assertEquals(3, view.game().gameId, "the first of those asked for comes to the front");
        assertEquals("In tabs: 3 games", view.statusText());

        // no more than sixteen new tabs at once
        view.openGamesInTabs(java.util.stream.IntStream.range(0, 24).toArray());
        assertEquals(4 + MainView.TABS_AT_ONCE, view.gamePanes().size());
        assertEquals(0, view.game().gameId);
        assertEquals("In tabs: 20 games; 4 left out \u2013 not readable, or beyond the 16 tabs opened at once", view.statusText());
    }

    @Test
    void aGameOfAMultiboardGoesIntoATabOfItsOwnOrOutOfIt() throws Exception {
        addSecondGame();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            view.closeDatabase();
            db.addGame("[White \"Tal, Mihail\"]\n[Black \"Botvinnik, Mihail\"]\n\n1. e4 c6 *");
        }
        view.openDatabase(dir);
        MultiBoard several = view.openMultiboard(new int[] {0, 1, 2});
        GamePane first = several.members().get(0), second = several.members().get(1), third = several.members().get(2);
        assertEquals(2, view.gameTabs().getTabCount());

        // into a tab of its own, as it is: at its move, with its change and what can be taken back
        view.choose(second);
        view.goForward();
        view.setSymbol(second.current, 1);
        assertTrue(second.dirty);
        GamePane own = view.toOwnTab(second);
        assertEquals(3, view.gameTabs().getTabCount());
        assertSame(own, view.game());
        assertSame(own, view.gameTabs().getSelectedComponent());
        assertEquals("Morphy,P \u2013 Anderssen,A *", view.gameTabs().getTitleAt(2));
        assertEquals(1, own.gameId);
        assertEquals("e4", own.current.san());
        assertTrue(own.dirty);
        assertFalse(view.gamePanes().contains(second));
        assertEquals(List.of(first, third), several.members());
        assertEquals("Multiboard (2)", view.gameTabs().getTitleAt(1));
        own.undo();
        assertFalse(own.dirty, "what was done in the multiboard is taken back in the tab");
        assertTrue(own.tree.root().next().nags().isEmpty());

        // out of the multiboard: the focus goes to a game that stays, and with the last game the tab goes
        view.choose(third);
        view.removeFromMultiboard(third);
        assertEquals(List.of(first), several.members());
        assertSame(first, several.focused());
        assertSame(first, view.game());
        assertEquals("Multiboard (1)", view.gameTabs().getTitleAt(1));
        view.removeFromMultiboard(first);
        assertEquals(2, view.gameTabs().getTabCount());
        assertEquals(List.of(view.gamePanes().get(0), own), view.gamePanes());
        view.openGameInTab(0); // it is free to be opened again
        assertEquals(0, view.game().gameId);
    }

    @Test
    void aCompactionThatMadeTheDatabaseLargerSaysWhy() {
        ChessDatabase.Compacted smaller = new ChessDatabase.Compacted(100, 5, 30 * 1048576L, 20 * 1048576L, new int[0]);
        assertEquals("Database compacted: 5 deleted games removed, 30.0 MB \u2192 20.0 MB.", MainView.compactedText(smaller));
        // few games taken out, and the positions of the newest games written to the disk for the first time
        ChessDatabase.Compacted larger = new ChessDatabase.Compacted(100, 5, 3400131379L, 3406317158L, new int[0]);
        assertEquals("Database compacted: 5 deleted games removed, 3242.6 MB \u2192 3248.5 MB. It is larger because the index of positions"
                + " of the games added last, kept in memory until now, was written to the disk.", MainView.compactedText(larger));
    }

    @Test
    void theResultOfAnImportNamesTheGamesWithALineCutShort() {
        List<String> cut = List.of("game 7: A \u2013 B: variation cut at the illegal move 15... Rd9",
                "game 8: C \u2013 D: variation cut at the illegal move 3. Qxh7", "game 9: E \u2013 F: variation cut at the illegal move 20. --");
        cz.openchessdb.db.ImportResult result = new cz.openchessdb.db.ImportResult(
                12, 0, 5, List.of(), 0, 2, java.util.Map.of(), cut);
        assertEquals("""
                Imported: 12 games
                Lines cut short at a move that cannot be played: in 5 games
                  game 7: A \u2013 B: variation cut at the illegal move 15... Rd9
                  game 8: C \u2013 D: variation cut at the illegal move 3. Qxh7
                  \u2026
                Left out, texts that are not games: 2
                """, MainView.importSummary(result, 2, 20));
        assertTrue(MainView.importSummary(result, 100, 100).contains("game 9: E"), "the report has them all");
    }

    @Test
    void whatIsDoneToADatabaseReachesEveryGameOpenFromIt() throws Exception {
        addSecondGame();
        view.openGame(0);
        GamePane first = view.game();
        view.openGameInTab(1);
        GamePane second = view.game();
        GamePane third = view.newGameTab();
        view.validate();
        board = view.board();
        drag("e2", "e4");

        // a game deleted in the list is taken out of the tab it is open in, whichever is in front
        view.deleteGames(view.activeTab(), new int[] {0});
        assertEquals(-1, first.gameId);
        assertNull(first.gameTab);
        assertEquals(1, second.gameId);
        assertTrue(third.dirty);

        // closing the database: its games cannot be saved back, a game that was never saved stays
        view.closeDatabase();
        assertEquals(-1, second.gameId);
        assertEquals(3, view.gamePanes().size());
        assertEquals("e4", third.current.san());
        assertTrue(third.dirty);
    }

    @Test
    void keysGoThroughTheGamesOfTheList() throws Exception {
        final int ctrl = java.awt.event.KeyEvent.CTRL_DOWN_MASK, down = java.awt.event.KeyEvent.VK_DOWN, up = java.awt.event.KeyEvent.VK_UP;
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[White \"Morphy, Paul\"]\n[Black \"Anderssen, Adolf\"]\n\n1. e4 e5 2. Nf3 Nc6 *");
        }
        view.openDatabase(dir);
        javax.swing.JTable table = view.games().table();
        int first = view.games().listedGames()[0], second = view.games().listedGames()[1];
        // with no game open, the next game is the first of the list
        assertTrue(press(board, down, ctrl));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(first, view.gameId());
        assertEquals(0, table.getSelectedRow());
        assertTrue(press(table, down, ctrl), "also with the focus in the list");
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(second, view.gameId());
        assertEquals(1, table.getSelectedRow());
        assertTrue(press(board, java.awt.event.KeyEvent.VK_F10, ctrl));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(first, view.gameId());
        assertTrue(press(board, up, ctrl), "taken, though there is no game before the first");
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(first, view.gameId());
        assertTrue(press(board, java.awt.event.KeyEvent.VK_F10, 0));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(second, view.gameId());

        assertFalse(press(view.games().filterField(), up, ctrl), "not while typing in the search field");
        // Enter opens the game selected in the list, and only there - in the place of the game that was open
        table.setRowSelectionInterval(0, 0);
        int tabs = view.gamePanes().size();
        assertEquals(second, view.gameId());
        assertFalse(press(board, java.awt.event.KeyEvent.VK_ENTER, 0));
        assertTrue(press(table, java.awt.event.KeyEvent.VK_ENTER, 0));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(first, view.gameId());
        assertEquals(tabs, view.gamePanes().size());
        // with Ctrl the game gets a tab of its own, beside the game that was open
        table.setRowSelectionInterval(1, 1);
        assertTrue(press(table, java.awt.event.KeyEvent.VK_ENTER, ctrl));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(second, view.gameId());
        assertEquals(tabs + 1, view.gamePanes().size());
        assertEquals(List.of(first, second), view.gamePanes().stream().map(g -> g.gameId).toList().subList(tabs - 1, tabs + 1));
        // a game that is open already only comes to the front; several selected games get a tab each
        table.setRowSelectionInterval(0, 0);
        assertTrue(press(table, java.awt.event.KeyEvent.VK_ENTER, 0));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(first, view.gameId());
        assertEquals(tabs + 1, view.gamePanes().size());
        table.setRowSelectionInterval(0, table.getRowCount() - 1);
        assertTrue(press(table, java.awt.event.KeyEvent.VK_ENTER, 0));
        javax.swing.SwingUtilities.invokeAndWait(() -> { });
        assertEquals(table.getRowCount(), view.gamePanes().stream().filter(g -> g.gameId >= 0).count());

        // a double click does what Enter does: the game takes the place of the one on the board
        view.closeGame(view.gamePanes().stream().filter(g -> g.gameId == second).findFirst().orElseThrow());
        int open = view.gamePanes().size();
        doubleClick(table, 1, 0);
        assertEquals(second, view.gameId());
        assertEquals(open, view.gamePanes().size());
        // with Ctrl it gets a tab of its own, unless it is open already: then it comes to the front
        boolean firstOpen = view.gamePanes().stream().anyMatch(g -> g.gameId == first);
        doubleClick(table, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK);
        assertEquals(first, view.gameId());
        assertEquals(open + (firstOpen ? 0 : 1), view.gamePanes().size());
        view.closeGame(view.gamePanes().stream().filter(g -> g.gameId == first).findFirst().orElseThrow());
        int left = view.gamePanes().size();
        doubleClick(table, 0, java.awt.event.InputEvent.CTRL_DOWN_MASK);
        assertEquals(first, view.gameId());
        assertEquals(left + 1, view.gamePanes().size());

        // a click with the wheel of the mouse gives the game a tab of its own too
        view.closeGame(view.gamePanes().stream().filter(g -> g.gameId == first).findFirst().orElseThrow());
        assertEquals(left, view.gamePanes().size());
        java.awt.Rectangle cell = table.getCellRect(0, 0, true);
        java.awt.event.MouseEvent wheel = new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), java.awt.event.InputEvent.BUTTON2_DOWN_MASK, cell.x + 3, cell.y + 3, 0, 0, 1, false,
                java.awt.event.MouseEvent.BUTTON2);
        for (java.awt.event.MouseListener l : table.getMouseListeners()) {
            l.mouseClicked(wheel);
        }
        assertEquals(first, view.gameId());
        assertEquals(left + 1, view.gamePanes().size());
        assertArrayEquals(new int[] {first}, view.games().selectedGames());
    }

    @Test
    void positionSearchListsTheGamesAndOpensThemAtThePosition() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[White \"Morphy, Paul\"]\n[Black \"Anderssen, Adolf\"]\n\n1. e4 e5 2. Nf3 Nc6 *");
            db.addGame("[White \"Kasparov, Garry\"]\n[Black \"Anand, Viswanathan\"]\n\n1. Nf3 c5 2. e4 e6 *"); // transposes
        }
        view.openDatabase(dir);
        javax.swing.JTable table = view.games().table();
        assertEquals(3, table.getRowCount());

        // the user plays the position out on the main board and searches for it from there
        drag("e2", "e4");
        drag("c7", "c5");
        drag("g1", "f3");
        PositionEditor editor = new PositionEditor(view.current().board());
        assertNull(editor.problem());
        assertEquals("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 0 1", editor.fen());
        view.searchPosition(editor.fen());
        assertEquals(2, table.getRowCount());
        assertEquals("Karpov, Anatoly", table.getValueAt(0, 1));
        assertEquals("Kasparov, Garry", table.getValueAt(1, 1));

        // the player field narrows the same search further
        view.games().filterField().setText("anand");
        view.games().filterField().postActionEvent();
        assertEquals(1, table.getRowCount());
        view.games().filterField().setText("");
        view.games().filterField().postActionEvent();
        assertEquals(2, table.getRowCount());

        // a game opened from the result shows the searched position, not move one
        view.game().dirty = false; // the moves played above are not worth a save prompt in this test
        view.openGame(2);
        assertEquals("e4", view.current().san(), "in this game the position arises after 2.e4");
        assertEquals(3, plyOf(view.current()));
        view.openGame(0);
        assertEquals("Nf3", view.current().san());

        view.searchPosition(null);
        assertEquals(3, table.getRowCount());
    }

    @Test
    void aPositionSetUpIsTurnedMirroredAndMovedAsAWhole() {
        String endgame = "8/8/8/8/1k6/8/1P6/K7 w - - 0 1";
        PositionEditor editor = new PositionEditor(cz.openchessdb.db.chess.Board.fromFen(endgame));
        editor.swapColours();
        assertEquals("k7/1p6/8/1K6/8/8/8/8 b - - 0 1", editor.fen(), "the same position, played by the other side");
        editor.swapColours();
        assertEquals(endgame, editor.fen());
        editor.mirror();
        assertEquals("8/8/8/8/6k1/8/6P1/7K w - - 0 1", editor.fen());
        editor.mirror();
        editor.shift(1, 0);
        assertEquals("8/8/8/8/2k5/8/2P5/1K6 w - - 0 1", editor.fen());
        editor.shift(0, 1);
        assertEquals("8/8/8/2k5/8/2P5/1K6/8 w - - 0 1", editor.fen());
        editor.shift(-1, -1);
        assertEquals(endgame, editor.fen());
        // over the edge a piece is gone and does not come in on the other side; the position says what it lacks
        editor.shift(-1, 0);
        assertEquals("8/8/8/8/k7/8/P7/8 w - - 0 1", editor.fen());
        assertNotNull(editor.problem());
        // moved back the other way, the piece is where it was - from however far, and in every direction
        editor.shift(-1, 0);
        editor.shift(0, -1);
        assertEquals("8/8/8/8/8/8/8/8 w - - 0 1", editor.fen(), "all of them over the edge");
        editor.shift(0, 1);
        editor.shift(1, 0);
        editor.shift(1, 0);
        assertEquals(endgame, editor.fen());
        // but not into a position that was changed since: a piece taken off is not one pushed off
        editor.shift(-1, 0);
        editor.drag(8, -1); // the pawn on a2 is taken off: the king pushed over the edge stays away
        editor.shift(1, 0);
        assertEquals("8/8/8/8/1k6/8/8/8 w - - 0 1", editor.fen());

        // what does not touch the pieces forgets nothing; and with the pieces their rights are back
        editor.setFen("r3k2r/8/8/3pP3/8/8/8/R3K2R w KQq d6 0 1");
        editor.shift(-1, 0);
        assertEquals("3k2r1/8/8/2pP4/8/8/8/3K2R1 w - c6 0 1", editor.fen());
        editor.selectTool(0);
        editor.click(63); // the eraser on an empty square
        editor.shift(0, 1);
        editor.shift(0, -1);
        editor.shift(1, 0);
        assertEquals("r3k2r/8/8/3pP3/8/8/8/R3K2R w KQq d6 0 1", editor.fen());

        // castling rights go to the other side with the colours, and are gone once the kings stand elsewhere
        editor.setFen("r3k2r/8/8/3pP3/8/8/8/4K2R w Kq d6 0 1");
        editor.swapColours();
        assertEquals("4k2r/8/8/8/3Pp3/8/8/R3K2R b Qk d3 0 1", editor.fen());
        editor.mirror();
        assertEquals("r2k4/8/8/8/3pP3/8/8/R2K3R b - e3 0 1", editor.fen(), "the pawn to take in passing is on the mirrored file");
        editor.shift(1, 0);
        assertEquals("1r2k3/8/8/8/4pP2/8/8/1R2K3 b - f3 0 1", editor.fen());
        editor.shift(0, 1);
        assertTrue(editor.fen().endsWith(" b - - 0 1"), editor.fen());

        // the last positions taken from the dialog come back one after the other, round and round
        java.util.List<String> recent = java.util.List.of();
        for (String fen : new String[] {"1", "2", "3", "2", "4"}) {
            recent = PositionEditor.remembered(recent, fen);
        }
        assertEquals(java.util.List.of("4", "2", "3"), recent, "three of them, none twice, the latest first");
        editor.showRecent();
        assertTrue(editor.fen().endsWith(" b - - 0 1"), "nothing to show yet");
        editor.setRecent(java.util.List.of(endgame, "8/8/8/8/8/k7/8/K6R w - - 0 1"));
        editor.showRecent();
        assertEquals(endgame, editor.fen());
        editor.showRecent();
        assertEquals("8/8/8/8/8/k7/8/K6R w - - 0 1", editor.fen());
        editor.showRecent();
        assertEquals(endgame, editor.fen());
    }

    @Test
    void listFollowsThePositionOnTheBoard() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[White \"Morphy, Paul\"]\n[Black \"Anderssen, Adolf\"]\n\n1. e4 e5 2. Nf3 Nc6 *");
            db.addGame("[White \"Kasparov, Garry\"]\n[Black \"Anand, Viswanathan\"]\n\n1. Nf3 c5 2. e4 e6 *");
        }
        view.openDatabase(dir);
        javax.swing.JTable table = view.games().table();
        int all = table.getRowCount();
        assertEquals(3, all);

        drag("e2", "e4");
        assertEquals(all, table.getRowCount(), "nothing follows the board until the box is ticked");
        view.games().followBox().doClick();
        int afterE4 = table.getRowCount();
        assertTrue(afterE4 >= 1 && afterE4 < all, "only the games with 1.e4: " + afterE4);

        drag("e7", "e5");
        assertEquals(1, table.getRowCount());
        assertEquals("Morphy, Paul", table.getValueAt(0, 1));
        view.goBack();
        assertEquals(afterE4, table.getRowCount(), "going back widens the list again");

        // a game opened from the list stays at the position, and the list with it
        view.game().dirty = false;
        view.openGame((Integer) table.getValueAt(0, 0) - 1);
        assertEquals("e4", view.current().san());
        assertEquals(afterE4, table.getRowCount());

        // a position the user asks for by hand ends the following
        view.searchPosition(cz.openchessdb.db.chess.Board.start().toFen());
        assertFalse(view.games().followsBoard());
        assertEquals(all, table.getRowCount());

        // clearing the box lifts the restriction
        view.games().followBox().doClick();
        assertTrue(table.getRowCount() < all);
        view.games().followBox().doClick();
        assertEquals(all, table.getRowCount());
    }

    @Test
    void aRoundOfABroadcastIsFollowedInAMultiboard() throws Exception {
        var server = new cz.openchessdb.source.SourceDownloadTest();
        java.lang.reflect.Method start = server.getClass().getDeclaredMethod("startServer");
        java.lang.reflect.Method stop = server.getClass().getDeclaredMethod("stopServer");
        start.setAccessible(true);
        stop.setAccessible(true);
        java.lang.reflect.Field serverTmp = server.getClass().getDeclaredField("tmp");
        serverTmp.setAccessible(true);
        serverTmp.set(server, tmp);
        start.invoke(server);
        System.setProperty(cz.openchessdb.source.Broadcasts.TOKEN_PROPERTY, "tok");
        try {
            String stream = "/api/stream/broadcast/round/abcdEFG1.pgn";
            java.util.function.BiFunction<String, String, String> round = (moves, result) ->
                    // the empty chapter a round of Lichess has before its games come, as Lichess sends it: never a board, never saved
                    "[Event \"Round 3: Chapter 1\"]\n[Site \"https://lichess.org/broadcast/open-2026/round-3/abcdEFG1/chapTER1\"]\n"
                    + "[Result \"*\"]\n[Variant \"Standard\"]\n[GameURL \"https://lichess.org/broadcast/open-2026/round-3/abcdEFG1/chapTER1\"]\n\n *\n\n\n"
                    + "[Event \"Open 2026\"]\n[White \"Carlsen, Magnus\"]\n[Black \"Nakamura, Hikaru\"]\n[Result \"" + result + "\"]\n\n"
                    + moves + " " + result + "\n\n"
                    + "[Event \"Open 2026\"]\n[White \"Caruana, Fabiano\"]\n[Black \"So, Wesley\"]\n[Result \"1/2-1/2\"]\n\n"
                    + "1. d4 d5 2. c4 1/2-1/2\n\n";
            server.page(stream, round.apply("1. e4 e5", "*"));
            server.page("/api/broadcast/-/-/abcdEFG1", "{\"round\":{\"name\":\"Round 3\"},\"tour\":{\"name\":\"Open 2026\"},\"games\":[]}");
            boolean[] taken = new boolean[2];
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                taken[0] = view.followBroadcastAt("no address at all");
                taken[1] = view.followBroadcastAt("https://lichess.org/broadcast/open-2026/round-3/abcdEFG1");
            });
            assertFalse(taken[0]);
            assertTrue(taken[1]);
            await(() -> view.gameTabs().getSelectedComponent() instanceof MultiBoard m && m.members().size() == 2, "the games of the round");
            MultiBoard[] several = new MultiBoard[1];
            GamePane[] boards = new GamePane[2];
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                several[0] = (MultiBoard) view.gameTabs().getSelectedComponent();
                boards[0] = several[0].members().get(0);
                boards[1] = several[0].members().get(1);
            });
            assertEquals("Open 2026 \u2013 Round 3 (2)", view.gameTabs().getTitleAt(view.gameTabs().getSelectedIndex()), "called as the round");
            assertNotNull(view.gameTabs().getIconAt(view.gameTabs().getSelectedIndex()), "and marked as one that is being followed");
            assertNull(view.gameTabs().getIconAt(0), "the tab of a game is not");
            assertEquals(List.of("e5", "c4"), List.of(boards[0].current.san(), boards[1].current.san()), "every board at the last move");
            assertEquals(List.of(-1, -1), List.of(boards[0].gameId, boards[1].gameId), "games of no database");
            assertFalse(several[0].backButton(boards[0]).isVisible(), "the board is at the game as it is played");
            assertFalse(boards[0].dirty);
            assertSame(boards[0], view.game());

            // a move is played: who is at the last move sees it, and hears it
            Sounds.last = null;
            server.page(stream, round.apply("1. e4 e5 2. Nf3", "*"));
            await(() -> boards[0].current.san().equals("Nf3"), "the next move");
            if (Sounds.on()) {
                assertEquals(Sounds.Kind.MOVE, Sounds.last, "a move of a board of the multiboard in front");
            }
            assertFalse(boards[0].dirty);
            javax.swing.SwingUtilities.invokeAndWait(() -> assertFalse(several[0].backButton(boards[0]).isVisible(), "still at the game as it is played"));
            assertSame(boards[0], several[0].members().get(0), "the same board");
            // who went back in the game stays there, and has the new moves after it
            javax.swing.SwingUtilities.invokeAndWait(() -> boards[0].select(boards[0].tree.root().next()));
            server.page(stream, round.apply("1. e4 e5 2. Nf3 Nc6", "*"));
            await(() -> boards[0].tree.root().next().next().next().next() != null, "the move after that");
            assertEquals("e4", boards[0].current.san());
            assertTrue(several[0].backButton(boards[0]).isVisible(), "and a way back to the broadcast");
            assertEquals("Back to the broadcast", several[0].backButton(boards[0]).getToolTipText());
            // a game the user wrote into is theirs: it is left as it is
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.choose(boards[1]);
                boards[1].dirty = true;
            });

            // a game opened in a tab of its own stays among the boards of its round, and is followed in both places
            GamePane[] own = new GamePane[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                own[0] = view.toOwnTab(boards[0]);
                javax.swing.JTabbedPane tabs = view.gameTabs();
                assertEquals(List.of(boards[0], boards[1]), several[0].members(), "its board is where it was");
                assertSame(own[0], view.game());
                assertEquals("e4", own[0].current.san(), "at the move its board is at");
                assertNotNull(tabs.getIconAt(tabs.indexOfComponent(own[0])), "marked as followed, like the multiboard");
                assertEquals("Back to the broadcast", ((javax.swing.JMenuItem) view.tabMenu(own[0]).getComponent(0)).getText());
            });
            server.page(stream, round.apply("1. e4 e5 2. Nf3 Nc6 3. Bb5", "*"));
            await(() -> own[0].tree.root().next().next().next().next().next() != null, "the next move in the tab of the game");
            await(() -> boards[0].tree.root().next().next().next().next().next() != null, "and on its board in the multiboard");
            assertEquals(List.of("e4", "e4"), List.of(own[0].current.san(), boards[0].current.san()));
            assertEquals(1, view.following().size());
            // the games of a broadcast and other games are not mixed in a multiboard
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                GamePane plain = view.gamePanes().stream().filter(g -> g.multiboard == null && g != own[0]).findFirst().orElseThrow();
                assertNull(view.toMultiboard(plain, several[0]), "no other game among the boards of the round");
                assertTrue(java.util.Arrays.stream(view.tabMenu(plain).getComponents())
                        .noneMatch(c -> c instanceof javax.swing.JMenu m && m.getText().equals("Add to a multiboard")));
                assertNull(view.joinTabs(List.of(plain, own[0])), "and no game of the round in a multiboard of other games");
                view.addToMultiboard(several[0], new int[] {0});
                assertNull(view.toMultiboard(own[0], several[0]), "it has its board there");
                assertEquals(2, several[0].members().size());
                view.choose(boards[0]);
                GamePane begun = view.startGame(cz.openchessdb.model.GameTree.newGame());
                assertNull(begun.multiboard, "a new game begun at a board of the round gets a tab of its own");
                view.closeGame(begun);
                view.closeGame(own[0]);
                assertEquals(1, view.following().size());
            });
            server.page(stream, round.apply("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6", "*"));
            await(() -> boards[0].tree.root().next().next().next().next().next().next() != null, "the board goes on without the tab");
            assertEquals(2, several[0].members().size());

            // a board with a move of the user's own is left alone - and has the moves played meanwhile once that is taken back
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.choose(boards[0]);
                boards[0].goToEnd();
                view.validate();
                board = view.board();
            });
            drag("b5", "a4");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertTrue(boards[0].dirty);
                assertEquals("Ba4", boards[0].current.san());
            });
            server.page(stream, round.apply("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Bxc6 dxc6", "*"));
            await(() -> view.following().get(0).pgn.values().stream().anyMatch(pgn -> pgn.contains("dxc6")), "the moves that were played");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertEquals("Ba4", boards[0].current.san(), "the board is the user's");
                assertTrue(several[0].backButton(boards[0]).isVisible());
                view.undo();
                assertFalse(boards[0].dirty);
            });
            await(() -> boards[0].current.san().equals("dxc6"), "the game as it is played, from its last move on");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertFalse(boards[0].dirty);
                assertFalse(several[0].backButton(boards[0]).isVisible());
                boards[0].select(boards[0].tree.root().next()); // back at the first move, as before
            });

            // the games of the round go into the database in front, as they are now
            MainView.Live[] live = new MainView.Live[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                live[0] = view.following().get(0);
                assertEquals(List.of("Rename\u2026", "Save the games of the round into games.tby"),
                        java.util.Arrays.stream(view.tabMenu(several[0]).getComponents()).limit(2)
                                .map(c -> ((javax.swing.JMenuItem) c).getText()).toList());
                view.saveBroadcast(live[0]);
            });
            assertEquals("Pasted games: 2 into games.tby", view.statusText());
            assertEquals(3, view.games().table().getRowCount());

            // a game of the database does not take a board of the round: asked for there, it gets a tab of its own
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.choose(boards[0]);
                view.openGame(0);
                assertEquals(List.of(boards[0], boards[1]), several[0].members());
                assertEquals(-1, boards[0].gameId);
                assertEquals(0, view.game().gameId);
                assertNull(view.game().multiboard);
                view.closeGame(view.game());
            });

            // the round that is followed already is not opened twice
            javax.swing.SwingUtilities.invokeAndWait(() -> assertSame(live[0], view.followBroadcast("abcdEFG1", "again")));
            assertEquals(1, view.following().size());

            // the last game ends - but a round may get another game: it is followed until Lichess calls it finished
            server.page(stream, round.apply("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Bxc6 dxc6 5. O-O", "1-0"));
            await(() -> "1-0".equals(boards[0].tree.tags().get("Result")), "the result");
            int before = server.requestCount();
            await(() -> server.requestCount() >= before + 4, "asked again and again");
            assertTrue(live[0].on);
            assertNotNull(view.gameTabs().getIconAt(view.gameTabs().indexOfComponent(several[0])));
            // then the round is not asked for any more, and its games stay
            server.page("/api/broadcast/-/-/abcdEFG1", "{\"round\":{\"name\":\"Round 3\",\"finished\":true},\"tour\":{\"name\":\"Open 2026\"},\"games\":[]}");
            await(() -> view.statusText().equals("Open 2026 \u2013 Round 3: all games are over"), "the end of the round");
            assertEquals("1-0", boards[0].tree.tags().get("Result"));
            assertEquals("e4", boards[0].current.san());
            assertNull(view.gameTabs().getIconAt(view.gameTabs().indexOfComponent(several[0])), "not followed any more: no mark");
            int asked = server.requestCount();
            Thread.sleep(700);
            assertEquals(asked, server.requestCount());
            // back to the broadcast: to the last move, and without what the user did to the game - also once the round is over
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                several[0].backButton(boards[0]).doClick();
                assertEquals("O-O", boards[0].current.san());
                assertFalse(several[0].backButton(boards[0]).isVisible());
                view.choose(boards[1]);
                view.validate();
                board = view.board();
            });
            drag("d5", "c4"); // a move of the user's own on the board of the other game
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertTrue(boards[1].dirty);
                assertEquals("dxc4", boards[1].current.san());
                assertTrue(several[0].backButton(boards[1]).isVisible());
                several[0].backButton(boards[1]).doClick();
                assertFalse(boards[1].dirty);
                assertEquals("c4", boards[1].current.san());
                assertNull(boards[1].current.next());
                assertFalse(several[0].backButton(boards[1]).isVisible());
            });
            // with its multiboard closed the round is forgotten
            javax.swing.SwingUtilities.invokeAndWait(() -> view.closeGame(view.game()));
            assertTrue(view.following().isEmpty());

            // a round with more games than a multiboard holds gets another one, and so on
            StringBuilder many = new StringBuilder();
            for (int i = 1; i <= 2 * MultiBoard.MOST + 3; i++) {
                many.append("[White \"White ").append(i).append("\"]\n[Black \"Black ").append(i).append("\"]\n[Result \"1-0\"]\n\n1. e4 1-0\n\n");
            }
            server.page("/api/stream/broadcast/round/manyGAME.pgn", many.toString());
            server.page("/api/broadcast/-/-/manyGAME", "{\"round\":{\"name\":\"Round 1\",\"finished\":true},\"tour\":{\"name\":\"Open\"}}");
            javax.swing.SwingUtilities.invokeAndWait(() -> view.followBroadcast("manyGAME", "Open"));
            await(() -> view.gamePanes().stream().filter(g -> g.multiboard != null).count() == 2 * MultiBoard.MOST + 3, "all its games");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                javax.swing.JTabbedPane tabs = view.gameTabs();
                assertEquals(List.of("Open (16)", "Open \u00b7 2 (16)", "Open \u00b7 3 (3)"),
                        java.util.stream.IntStream.range(0, tabs.getTabCount()).filter(i -> tabs.getComponentAt(i) instanceof MultiBoard)
                                .mapToObj(tabs::getTitleAt).toList());
                assertEquals("Open (16)", tabs.getTitleAt(tabs.getSelectedIndex()), "the first one stays in front");
                assertEquals("White 17", ((MultiBoard) tabs.getComponentAt(tabs.getTabCount() - 2)).members().get(0).tree.tags().get("White"));
                // the round is followed until the last of its multiboards is closed
                view.closeGame(view.game());
                assertEquals(1, view.following().size());
                view.closeGame(((MultiBoard) tabs.getComponentAt(tabs.getTabCount() - 1)).focused());
                view.closeGame(((MultiBoard) tabs.getComponentAt(tabs.getTabCount() - 1)).focused());
                assertTrue(view.following().isEmpty());
            });
        } finally {
            System.clearProperty(cz.openchessdb.source.Broadcasts.TOKEN_PROPERTY);
            stop.invoke(server);
        }
    }

    @Test
    void gamesOfASourceAreDownloadedIntoATabOfTheirOwn() throws Exception {
        var server = new cz.openchessdb.source.SourceDownloadTest();
        java.lang.reflect.Method start = server.getClass().getDeclaredMethod("startServer");
        java.lang.reflect.Method stop = server.getClass().getDeclaredMethod("stopServer");
        start.setAccessible(true);
        stop.setAccessible(true);
        java.lang.reflect.Field serverTmp = server.getClass().getDeclaredField("tmp");
        serverTmp.setAccessible(true);
        serverTmp.set(server, tmp);
        start.invoke(server);
        try {
            var source = new cz.openchessdb.source.GameSource(
                    cz.openchessdb.source.GameSource.Service.LICHESS, "tester");
            server.page("/api/games/user/tester",
                    cz.openchessdb.source.SourceDownloadTest.lichessGame("aaaaaaaa", "10:00:00", "Standard", "1. e4 e5")
                    + cz.openchessdb.source.SourceDownloadTest.lichessGame("bbbbbbbb", "11:00:00", "Atomic", "1. e4 e5")
                    + cz.openchessdb.source.SourceDownloadTest.lichessGame("cccccccc", "12:00:00", "Standard", "1. d4 d5"));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.download(source));
            awaitDownload();
            assertEquals(2, view.databasePaths().size(), "the source has a database of its own, next to the user's");
            assertEquals("lichess-tester.tby", view.databasePath().getFileName().toString());
            assertEquals(2, view.games().table().getRowCount());
            assertNull(view.games().activityText(), "nothing is going on any more");
            assertEquals("Lichess: tester: 2 new games. 1 games of other chess variants were left out.", view.statusText());

            // the downloaded games go into the user's database from the menu of the list
            view.games().table().setRowSelectionInterval(0, 1);
            view.games().fillCopyTo();
            assertEquals(1, view.games().copyToMenu().getItemCount());
            assertEquals("games.tby", view.games().copyToMenu().getItem(0).getText());
            view.games().copyToMenu().getItem(0).doClick();
            assertEquals("Pasted games: 2 into games.tby", view.statusText());
            assertTrue(view.select(dir));
            assertEquals(3, view.games().table().getRowCount());
            assertTrue(view.select(cz.openchessdb.source.SourceList.database(source)));

            // again: nothing new, and the tab that is open already is used
            javax.swing.SwingUtilities.invokeAndWait(() -> view.download(source));
            awaitDownload();
            assertEquals(2, view.databasePaths().size());
            assertEquals(2, view.games().table().getRowCount());
            assertEquals("Lichess: tester: 0 new games.", view.statusText());

            // by itself: the tab that is open gets the new game, and nothing is chosen for the user
            assertTrue(view.select(dir));
            server.page("/api/games/user/tester",
                    cz.openchessdb.source.SourceDownloadTest.lichessGame("dddddddd", "13:00:00", "Standard", "1. c4 c5"));
            javax.swing.SwingUtilities.invokeAndWait(() -> assertTrue(view.update(source)));
            awaitDownload();
            assertEquals("games.tby", view.databasePath().getFileName().toString(), "the user's database stays in front");
            assertEquals("Lichess: tester: 1 new games.", view.statusText());
            assertTrue(view.select(cz.openchessdb.source.SourceList.database(source)));
            assertEquals(3, view.games().table().getRowCount());

            // by itself with the database of the source closed: it is opened for the download only
            javax.swing.SwingUtilities.invokeAndWait(view::closeActiveDatabase);
            assertEquals(1, view.databasePaths().size());
            server.page("/api/games/user/tester",
                    cz.openchessdb.source.SourceDownloadTest.lichessGame("eeeeeeee", "14:00:00", "Standard", "1. Nf3 d5"));
            javax.swing.SwingUtilities.invokeAndWait(() -> assertTrue(view.update(source)));
            awaitDownload();
            assertEquals(1, view.databasePaths().size(), "no tab was opened");
            assertEquals("Lichess: tester: 1 new games.", view.statusText());
            javax.swing.SwingUtilities.invokeAndWait(() -> assertTrue(view.update(source)));
            awaitDownload();
            assertEquals("Lichess: tester: 1 new games.", view.statusText(), "one that brings nothing says nothing");
            javax.swing.SwingUtilities.invokeAndWait(() -> view.openDatabase(cz.openchessdb.source.SourceList.database(source)));
            assertEquals(4, view.games().table().getRowCount(), "the games are there when the database is opened");

            // the user opens the database while the application downloads into it: the tab takes the download over
            javax.swing.SwingUtilities.invokeAndWait(view::closeActiveDatabase);
            server.page("/api/games/user/tester",
                    cz.openchessdb.source.SourceDownloadTest.lichessGame("ffffffff", "15:00:00", "Standard", "1. g3 d5"));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertTrue(view.update(source));
                view.openDatabase(cz.openchessdb.source.SourceList.database(source));
                assertNotNull(view.games().activityText(), "the tab shows the download");
            });
            awaitDownload();
            assertEquals(2, view.databasePaths().size());
            assertNull(view.games().activityText());
            assertEquals(5, view.games().table().getRowCount());
            javax.swing.SwingUtilities.invokeAndWait(view::closeDatabase);
        } finally {
            stop.invoke(server);
        }
    }

    @Test
    void openingTreeAsksOnlyWhileItIsShownAndItsMovesArePlayed() throws Exception {
        var server = new cz.openchessdb.source.SourceDownloadTest();
        java.lang.reflect.Method start = server.getClass().getDeclaredMethod("startServer");
        java.lang.reflect.Method stop = server.getClass().getDeclaredMethod("stopServer");
        start.setAccessible(true);
        stop.setAccessible(true);
        java.lang.reflect.Field serverTmp = server.getClass().getDeclaredField("tmp");
        serverTmp.setAccessible(true);
        serverTmp.set(server, tmp);
        start.invoke(server);
        try {
            server.page("/masters", cz.openchessdb.source.SourceDownloadTest.SICILIAN);
            server.page("/masters/pgn/dfYKaW8J", "[White \"Carlsen, M.\"]\n[Black \"Nakamura, Hi\"]\n[Result \"1/2-1/2\"]\n\n"
                    + "1. e4 c5 2. Nf3 d6 3. d4 1/2-1/2\n");
            OpeningTreePanel tree = view.openingTree();
            drag("e2", "e4");
            drag("c7", "c5");
            Thread.sleep(400);
            assertEquals(0, server.requestCount(), "the notation is showing: nobody is asked anything");

            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.showOpeningTree(true);
                tree.refreshNow();
            });
            awaitTree(tree);
            assertEquals(1, server.requestCount());
            assertEquals("B20 Sicilian Defense   ·   40 master games", tree.titleText());
            assertEquals(2, tree.moveTable().getRowCount());
            assertEquals("Nf3", tree.moveTable().getValueAt(0, 0));
            assertEquals("30", tree.moveTable().getValueAt(0, 1));
            assertEquals("Carlsen, M.", tree.gameTable().getValueAt(0, 0));

            // a move picked in the tree is played on the board; the tree follows
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                doubleClick(tree.moveTable(), 0);
                tree.refreshNow();
            });
            assertEquals("Nf3", view.current().san());
            awaitTree(tree);
            assertEquals(2, server.requestCount());

            // back at a position seen before, the answer is remembered
            javax.swing.SwingUtilities.invokeAndWait(() -> view.goBack());
            assertFalse(tree.loading());
            assertEquals(2, tree.moveTable().getRowCount());
            assertEquals(2, server.requestCount());

            // games selected among the top games go into an open database from the menu ...
            server.page("/masters/pgn/fdEBFvQj", "[White \"Somebody\"]\n[Black \"Dvořák, J.\"]\n[Result \"0-1\"]\n\n1. e4 c5 2. Nc3 0-1\n");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                tree.gameTable().setRowSelectionInterval(0, 1);
                tree.fillCopyTo();
                assertEquals(1, tree.copyToMenu().getItemCount());
                assertEquals("games.tby", tree.copyToMenu().getItem(0).getText());
                tree.copyToMenu().getItem(0).doClick();
            });
            awaitMasterGames();
            assertEquals("Pasted games: 2 into games.tby", view.statusText());
            assertEquals(3, view.games().table().getRowCount());
            // ... and onto the clipboard with Ctrl+C, where there is a clipboard
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                javax.swing.SwingUtilities.invokeAndWait(() -> tree.gameTable().getActionMap().get("copy").actionPerformed(null));
                awaitMasterGames();
                assertEquals("Copied games: 2", view.statusText());
            }

            // a game picked among the top games is opened at the position of the tree
            view.game().dirty = false;
            javax.swing.SwingUtilities.invokeAndWait(() -> doubleClick(tree.gameTable(), 0));
            long end = System.currentTimeMillis() + 20_000;
            String[] white = {""};
            while (!white[0].startsWith("Carlsen") && System.currentTimeMillis() < end) {
                Thread.sleep(20);
                javax.swing.SwingUtilities.invokeAndWait(() -> white[0] = view.tree().tags().getOrDefault("White", ""));
            }
            assertEquals("Carlsen, M.", white[0]);
            assertEquals("c5", view.current().san(), "the game is shown where the tree was");

            // with the notation showing again, moving through the game asks nothing
            int before = server.requestCount();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.showOpeningTree(false);
                view.goForward();
                view.goForward();
            });
            Thread.sleep(400);
            assertEquals(before, server.requestCount());

            // with seven men or fewer the tab of the endgame tablebase has every move and what it leads to
            server.page("/standard", cz.openchessdb.source.SourceDownloadTest.PAWN_ENDING);
            before = server.requestCount();
            int tabsBefore = view.gamePanes().size();
            javax.swing.SwingUtilities.invokeAndWait(() -> view.startGame(cz.openchessdb.model.GameTree.newGame(
                    cz.openchessdb.db.chess.Board.fromFen("4k3/6KP/8/8/8/8/7p/8 w - - 0 1"), false)));
            assertEquals(tabsBefore + 1, view.gamePanes().size(), "the new game is beside the one that was open, not in its place");
            OpeningTreePanel tablebase = view.tablebase(); // that of the new game
            javax.swing.SwingUtilities.invokeAndWait(() -> view.validate());
            board = view.board();
            Thread.sleep(400);
            assertEquals(before, server.requestCount(), "the tab is not showing yet: nobody is asked anything");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.showTablebase();
                tablebase.refreshNow();
            });
            awaitTree(tablebase);
            assertEquals(before + 1, server.requestCount());
            assertEquals("White wins   ·   mate in 9   ·   DTZ 1", tablebase.titleText());
            assertEquals(4, tablebase.endTable().getRowCount());
            assertEquals(List.of("h8=Q+", "White wins", "9", "2"), row(tablebase.endTable(), 0));
            assertEquals(List.of("Kg8", "Draw", "", ""), row(tablebase.endTable(), 1));
            assertEquals(List.of("Kf6", "Draw by the fifty-move rule (White would win without it)", "", "120"), row(tablebase.endTable(), 2));
            assertEquals(List.of("Kh8", "Black wins", "8", "3"), row(tablebase.endTable(), 3));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                doubleClick(tablebase.endTable(), 0);
                tablebase.refreshNow();
            });
            assertEquals("h8=Q+", view.current().san());
            awaitTree(tablebase);
            assertEquals("Kh8", tablebase.endTable().getValueAt(3, 0));
            assertEquals("White wins", tablebase.endTable().getValueAt(3, 1), "now Black is to move, and the move that loses is his");

            // a newer version that was released is told of in the status bar
            assertEquals("", view.updateText());
            server.page(cz.openchessdb.source.SourceDownloadTest.LATEST_RELEASE,
                    cz.openchessdb.source.SourceDownloadTest.release("v99.0.1"));
            boolean[] looked = {false};
            try {
                javax.swing.SwingUtilities.invokeAndWait(() -> view.lookForUpdate((latest, failure) -> looked[0] = true));
                await(() -> looked[0], "the answer of GitHub");
                assertEquals("Version 99.0.1 is available", view.updateText());
            } finally {
                MainView.forgetUpdate();
            }

            // a position with more men is not in the tables: the tab stays, says so and asks nobody
            int asked = server.requestCount();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.game().setGame(cz.openchessdb.model.GameTree.newGame(
                        cz.openchessdb.db.chess.Board.fromFen("4k3/ppp3KP/5n2/8/8/8/7p/8 w - - 0 1"), false), -1, null);
                tablebase.refreshNow();
            });
            assertTrue(view.tablebaseShowing(), "the tab is where it was");
            assertEquals("Not in the tablebase", tablebase.titleText());
            assertFalse(tablebase.loading());
            assertEquals(asked, server.requestCount());
            drag("g7", "f6"); // the king takes the knight: seven men
            javax.swing.SwingUtilities.invokeAndWait(tablebase::refreshNow);
            awaitTree(tablebase);
            assertEquals(4, tablebase.endTable().getRowCount());
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.goBack();
                tablebase.refreshNow();
            });
            assertEquals("Not in the tablebase", tablebase.titleText());
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.goForward();
                tablebase.refreshNow();
            });
            awaitTree(tablebase);
            assertEquals(4, tablebase.endTable().getRowCount(), "and the answer is remembered");
        } finally {
            stop.invoke(server);
        }
    }

    private static List<Object> row(javax.swing.JTable table, int row) {
        List<Object> values = new java.util.ArrayList<>();
        for (int column = 0; column < table.getColumnCount(); column++) {
            values.add(table.getValueAt(row, column));
        }
        return values;
    }

    private static void doubleClick(javax.swing.JTable table, int row) {
        doubleClick(table, row, 0);
    }

    private static void doubleClick(javax.swing.JTable table, int row, int modifiers) {
        java.awt.Rectangle cell = table.getCellRect(row, 0, true);
        java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(table, java.awt.event.MouseEvent.MOUSE_CLICKED,
                System.currentTimeMillis(), modifiers, cell.x + 3, cell.y + 3, 0, 0, 2, false, java.awt.event.MouseEvent.BUTTON1);
        for (java.awt.event.MouseListener l : table.getMouseListeners()) {
            l.mouseClicked(click);
        }
    }

    private void awaitMasterGames() throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        boolean[] busy = {true};
        while (busy[0] && System.currentTimeMillis() < end) {
            Thread.sleep(20);
            javax.swing.SwingUtilities.invokeAndWait(() -> busy[0] = view.fetchingMasterGames());
        }
        assertFalse(busy[0], "the games arrived");
    }

    @Test
    void theOpeningTreeShowsAnOpeningBookTheUserAdded() throws Exception {
        // a Polyglot book: three moves of the start position, one after 1. e4
        Board start = Board.start(), afterE4 = Board.fromFen("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq - 0 1");
        long[][] entries = {{start.hash(), 1 << 9 | 4 << 6 | 3 << 3 | 4, 600}, {start.hash(), 1 << 9 | 3 << 6 | 3 << 3 | 3, 300},
                {start.hash(), 6 << 6 | 2 << 3 | 5, 100}, {afterE4.hash(), 6 << 9 | 2 << 6 | 4 << 3 | 2, 5}};
        java.util.Arrays.sort(entries, (a, b) -> Long.compareUnsigned(a[0], b[0]));
        java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocate(entries.length * 16);
        for (long[] e : entries) {
            bytes.putLong(e[0]).putShort((short) e[1]).putShort((short) e[2]).putInt(0);
        }
        Path book = tmp.resolve("mine.bin"), missing = tmp.resolve("gone.bin");
        Files.write(book, bytes.array());
        try {
            assertEquals(List.of("*Notation", "Opening tree", "Main database", "Tablebase"), tabs());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().addBook(book));
            assertEquals(List.of("Notation", "Opening tree", "*mine.bin", "Main database", "Tablebase"), tabs(), "the book is a tab of its own, and it is showing");
            OpeningTreePanel tree = view.bookTree(book);
            awaitTree(tree);
            assertEquals("Moves in the book: 3", tree.titleText());
            assertEquals("Weight", tree.moveTable().getColumnModel().getColumn(1).getHeaderValue());
            assertEquals(3, tree.moveTable().getRowCount());
            assertEquals("e4", tree.moveTable().getValueAt(0, 0));
            assertEquals("60 %", tree.moveTable().getValueAt(0, 1));
            assertEquals("Nf3", tree.moveTable().getValueAt(2, 0));
            assertEquals("10 %", tree.moveTable().getValueAt(2, 1));
            assertEquals("", tree.moveTable().getValueAt(0, 3));
            assertNull(tree.gameTable().getParent(), "a book has no games to list");

            // a game without moves: the first move of the book is picked out, and the arrow to the right plays
            // the one that is - here the third, picked by hand
            assertEquals(0, tree.moveTable().getSelectedRow());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().goForward());
            assertNull(view.current().san(), "the wheel and the button go through the game only: at its end they play nothing");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                tree.moveTable().setRowSelectionInterval(2, 2);
                view.game().goForwardOrPlay();
            });
            awaitTree(tree);
            assertEquals("Nf3", view.current().san());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().goForwardOrPlay());
            assertEquals("Nf3", view.current().san(), "the book has nothing after 1. Nf3");
            // the game goes on with 1. Nf3: that move is picked out in the book, and the arrow follows the game
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().goBack());
            awaitTree(tree);
            assertEquals(2, tree.moveTable().getSelectedRow());
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                tree.moveTable().setRowSelectionInterval(0, 0); // whatever is picked by hand
                view.game().goForwardOrPlay();
            });
            awaitTree(tree);
            assertEquals("Nf3", view.current().san());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().goBack());
            awaitTree(tree);

            // a move picked in the book is played, and the book is asked for the position after it
            javax.swing.SwingUtilities.invokeAndWait(() -> doubleClick(tree.moveTable(), 0));
            awaitTree(tree);
            assertEquals("e4", view.current().san());
            assertEquals("Moves in the book: 1", tree.titleText());
            assertEquals("c5", tree.moveTable().getValueAt(0, 0));
            javax.swing.SwingUtilities.invokeAndWait(() -> doubleClick(tree.moveTable(), 0));
            awaitTree(tree);
            assertEquals("The book does not have this position.", tree.titleText());
            assertEquals(0, tree.moveTable().getRowCount());

            // the menu of a right click on the tabs: a book is added anywhere, and removed on its own tab
            List<String> onTree = new ArrayList<>(), onBook = new ArrayList<>();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                for (java.awt.Component item : view.game().tabMenu(1).getComponents()) {
                    onTree.add(((javax.swing.JMenuItem) item).getText());
                }
                for (java.awt.Component item : view.game().tabMenu(2).getComponents()) {
                    onBook.add(((javax.swing.JMenuItem) item).getText());
                }
            });
            assertEquals(List.of("Add an opening book\u2026", "In a pane of its own"), onTree);
            assertEquals(List.of("Add an opening book\u2026", "Remove the book mine.bin", "In a pane of its own"), onBook);

            // the books are remembered, each a tab again, after the opening tree; one whose file is gone says so
            assertEquals(book + "\n" + missing + "\n", roundTrip(book + "\n" + missing + "\n"));
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertEquals(List.of("*Notation", "Opening tree", "mine.bin", "gone.bin", "Main database", "Tablebase"), tabs().stream().map(t -> t.replace("*", "")).map(
                    t -> t.equals("Notation") ? "*Notation" : t).toList());
            javax.swing.SwingUtilities.invokeAndWait(() -> view.game().addBook(missing));
            OpeningTreePanel gone = view.bookTree(missing);
            awaitTree(gone);
            assertTrue(gone.titleText().startsWith("The book gone.bin could not be read: "), gone.titleText());

            // a book that is removed takes its tab along, and its file is closed
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                Books.shared().remove(missing);
                Books.shared().remove(book);
            });
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertEquals(List.of("Notation", "*Opening tree", "Main database", "Tablebase"), tabs());
            assertNull(view.bookTree(book));
            Files.delete(book);
        } finally {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.showOpeningTree(false);
                MainView.books("");
            });
        }
    }

    private List<String> tabs() throws Exception {
        List<String> titles = new ArrayList<>();
        javax.swing.SwingUtilities.invokeAndWait(() -> titles.addAll(view.game().tabTitles()));
        return titles;
    }

    private static String roundTrip(String books) throws Exception {
        String[] text = new String[1];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            MainView.books(books);
            text[0] = MainView.books();
        });
        return text[0];
    }

    private void awaitTree(OpeningTreePanel tree) throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        boolean[] loading = {true};
        while (loading[0] && System.currentTimeMillis() < end) {
            Thread.sleep(20);
            javax.swing.SwingUtilities.invokeAndWait(() -> loading[0] = tree.loading());
        }
        assertFalse(loading[0], "the tree got its answer");
    }

    private void awaitDownload() throws Exception {
        long end = System.currentTimeMillis() + 20_000;
        boolean[] running = {true};
        while (running[0] && System.currentTimeMillis() < end) {
            Thread.sleep(20);
            javax.swing.SwingUtilities.invokeAndWait(() -> running[0] = view.downloading());
        }
        assertFalse(running[0], "the download ends");
    }

    private static int plyOf(MoveNode node) {
        int ply = 0;
        for (MoveNode n = node; !n.isRoot(); n = n.parent()) {
            ply++;
        }
        return ply;
    }

    @Test
    void settingUpAPosition() {
        PositionEditor editor = new PositionEditor(cz.openchessdb.db.chess.Board.start());
        assertEquals("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", editor.fen());

        editor.clear();
        assertEquals("8/8/8/8/8/8/8/8 w - - 0 1", editor.fen());
        assertTrue(editor.problem().contains("king"));

        final int black = cz.openchessdb.db.chess.Board.BLACK;
        editor.selectTool(cz.openchessdb.db.chess.Board.KING);
        editor.click(4); // e1
        editor.selectTool(cz.openchessdb.db.chess.Board.KING | black);
        editor.click(60); // e8
        editor.selectTool(cz.openchessdb.db.chess.Board.ROOK);
        editor.click(0); // a1
        editor.click(8); // a2
        editor.click(8); // the same piece again takes it off
        assertEquals("4k3/8/8/8/8/8/8/R3K3 w - - 0 1", editor.fen());
        assertNull(editor.problem());

        editor.drag(0, 56); // the rook to a8: it now checks the king of the side not to move
        assertEquals("R3k3/8/8/8/8/8/8/4K3 w - - 0 1", editor.fen());
        assertTrue(editor.problem().contains("in check"));
        editor.drag(56, -1); // dragged off the board
        assertEquals("4k3/8/8/8/8/8/8/4K3 w - - 0 1", editor.fen());

        // the right button puts the selected piece there in the other colour, and takes it off again
        editor.selectTool(cz.openchessdb.db.chess.Board.KNIGHT);
        editor.click(18, true); // c3
        editor.click(19); // d3
        assertEquals("4k3/8/8/8/8/2nN4/8/4K3 w - - 0 1", editor.fen());
        editor.selectTool(cz.openchessdb.db.chess.Board.KNIGHT | black);
        editor.click(19, true); // the white knight on d3 again: off
        editor.click(18); // and the black one on c3
        editor.click(20, true);
        assertEquals("4k3/8/8/8/8/4N3/8/4K3 w - - 0 1", editor.fen());
        editor.selectTool(0);
        editor.click(20, true); // the eraser erases with either button
        assertEquals("4k3/8/8/8/8/8/8/4K3 w - - 0 1", editor.fen());

        editor.selectTool(cz.openchessdb.db.chess.Board.PAWN);
        editor.click(3); // a pawn on d1
        assertTrue(editor.problem().contains("pawn"));
        editor.selectTool(0);
        editor.click(3); // the eraser
        assertNull(editor.problem());

        // a pasted FEN fills the board and the controls; a broken one changes nothing
        editor.setFen("r3k2r/8/8/3pP3/8/8/8/R3K2R w Kq d6 5 20");
        assertEquals("r3k2r/8/8/3pP3/8/8/8/R3K2R w Kq d6 0 1", editor.fen());
        editor.setFen("not a fen");
        assertEquals("r3k2r/8/8/3pP3/8/8/8/R3K2R w Kq d6 0 1", editor.fen());
    }

    @Test
    void upAndDownSwitchBetweenVariations() throws Exception {
        final int up = java.awt.event.KeyEvent.VK_UP, down = java.awt.event.KeyEvent.VK_DOWN,
                left = java.awt.event.KeyEvent.VK_LEFT, right = java.awt.event.KeyEvent.VK_RIGHT;
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("1. e4 e5 (1... c5 2. Nf3 (2. c3 d5) 2... d6) (1... e6 2. d4) 2. Nf3 Nc6 *");
        }
        view.openDatabase(dir);
        view.openGame(1);
        press(board, right, 0);
        assertTrue(press(board, down, 0), "1.e4 has no alternative: the key is taken but nothing moves");
        assertEquals("e4", view.current().san());

        press(board, right, 0); // the game branches here: the question which way comes after the key, and without a screen answers itself
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        assertEquals("e5", view.current().san());
        press(board, down, 0);
        assertEquals("c5", view.current().san(), "first alternative to 1...e5");
        press(board, down, 0);
        assertEquals("e6", view.current().san(), "second alternative");
        press(board, down, 0);
        assertEquals("e6", view.current().san(), "no further alternative");
        press(board, up, 0);
        assertEquals("c5", view.current().san());

        // Right continues inside the variation, where Down finds the nested one
        press(board, right, 0);
        assertEquals("Nf3", view.current().san());
        press(board, down, 0);
        assertEquals("c3", view.current().san());
        press(board, right, 0);
        assertEquals("d5", view.current().san());
        press(board, left, 0);
        press(board, up, 0);
        assertEquals("Nf3", view.current().san());
        press(board, left, 0);
        press(board, up, 0);
        assertEquals("e5", view.current().san(), "back on the main line");
        press(board, up, 0);
        assertEquals("e5", view.current().san());
        assertFalse(view.isDirty(), "walking around changes nothing");

        assertFalse(press(view.games().table(), up, 0), "in the game list Up and Down move the selection");
        assertFalse(press(view.games().filterField(), down, 0));
    }

    /** Lets queued Swing events run, then checks the condition; engines answer from another process. */
    private static void await(java.util.function.BooleanSupplier condition, String what) throws Exception {
        long end = System.currentTimeMillis() + 10_000;
        while (true) {
            boolean[] ok = new boolean[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> ok[0] = condition.getAsBoolean());
            if (ok[0]) {
                return;
            }
            assertTrue(System.currentTimeMillis() < end, "timed out waiting for " + what);
            Thread.sleep(20);
        }
    }

    @Test
    void kibitzerAnalysesThePositionOnTheBoard() throws Exception {
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        try {
            assertFalse(kibitzer.isRunning());
            assertEquals("Engine off", kibitzer.infoText());
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            // the fake engine "recommends" the first legal moves and calls the first line +0.30 for the side to move
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis of the start position");
            assertTrue(kibitzer.infoText().startsWith("depth "), kibitzer.infoText());
            assertTrue(kibitzer.isRunning());

            // a move on the board: the analysis follows, and the score is shown from White's side
            javax.swing.SwingUtilities.invokeAndWait(() -> drag("e2", "e4"));
            await(() -> kibitzer.text().startsWith("-0.30   1... a5 "), "analysis after 1.e4");

            // arrow keys too
            javax.swing.SwingUtilities.invokeAndWait(() -> view.goBack());
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis back at the start");

            // pausing stops the updates; resuming picks up the current position
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.setRunning(false));
            await(() -> kibitzer.infoText().contains("paused"), "pause");
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                view.goForward();
                kibitzer.setRunning(true);
            });
            await(() -> kibitzer.text().startsWith("-0.30   1... a5 "), "analysis after resuming");
        } finally {
            view.shutdown();
        }
    }

    @Test
    void aNullMoveIsPlayedSavedAndReadBack() throws Exception {
        drag("e2", "e4");
        view.game().nullMove(); // Black passes
        assertTrue(view.current().isNull());
        assertEquals("--", view.current().san());
        assertEquals("-1 -1", view.current().fromSquare() + " " + view.current().toSquare(), "no piece moved: nothing to mark on the board");
        assertTrue(view.current().board().whiteToMove());
        assertEquals(-1, view.current().board().epSquare(), "the pawn that went two squares cannot be taken in passing any more");
        drag("d2", "d4"); // and White moves again
        assertEquals("1. e4 -- 2. d4 *", movetext());

        // the pass that is there already is that move, not a variation
        view.goBack();
        view.goBack();
        view.game().nullMove();
        assertTrue(view.current().isNull());
        assertEquals("1. e4 -- 2. d4 *", movetext());

        // a side in check cannot pass
        view.goToEnd();
        drag("f7", "f6");
        drag("d1", "h5");
        view.game().nullMove();
        assertEquals("Qh5+", view.current().san());
        assertEquals("A side in check cannot pass.", view.statusText());
        assertEquals("1. e4 -- 2. d4 f6 3. Qh5+ *", movetext());

        assertTrue(view.saveGame());
        int id = view.gameId();
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            cz.openchessdb.db.Game game = db.game(id);
            assertEquals(5, game.info().plyCount());
            assertTrue(game.moves().get(1).isNull());
            assertTrue(cz.openchessdb.model.GameTree.of(game).toPgn().contains("1. e4 -- 2. d4 f6 3. Qh5+"));
            // the position after the pass is one of the game
            assertEquals(1, db.find(cz.openchessdb.db.GameFilter.all().position(game.fenAfter(2))).size());
        }
    }

    @Test
    void aClickedLineOfTheKibitzerGoesIntoTheGame() throws Exception {
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        try {
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            // the fake engine's lines grow with the depth up to six moves: only then is a line the same whenever it is taken
            await(() -> kibitzer.text().lines().findFirst().orElse("").matches(".*   1\\. Na3 .* 3\\. \\S+ \\S+"),
                    "a line of full length for the start position");
            String line = kibitzer.text().lines().findFirst().orElseThrow();
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.addLine(0));
            assertTrue(view.tree().root().children().size() == 1, "the line is in the game");
            assertTrue(line.endsWith(view.tree().toPgn().replaceAll("(?s).*\\n\\n", "").replace(" *", "").trim()),
                    line + " / " + view.tree().toPgn());
            assertTrue(view.current().isRoot(), "the board stays where it was");
            // whatever depth the engine is at by now (the fake one calls depth 4 a mate): the lines of this position are on show
            assertTrue(kibitzer.text().contains("   1. Na3 "), "and the kibitzer keeps what it found: " + kibitzer.text());

            // once more: nothing new, so nothing to take back twice
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.addLine(0));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.undo());
            assertTrue(view.tree().root().children().isEmpty(), "one step back takes the whole line away");

            // in the middle of a game the line becomes a variation
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                drag("e2", "e4");
                view.goBack();
            });
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis back at the start");
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.addLine(0));
            assertEquals(2, view.tree().root().children().size());
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.addLine(7)); // no such line
            assertEquals(2, view.tree().root().children().size());
        } finally {
            view.shutdown();
        }
    }

    @Test
    void pausedKibitzerStaysPausedWhenThePositionChanges() throws Exception {
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        try {
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis of the start position");
            javax.swing.SwingUtilities.invokeAndWait(() -> kibitzer.setRunning(false));
            javax.swing.SwingUtilities.invokeAndWait(() -> drag("e2", "e4"));
            Thread.sleep(500); // time enough for an engine that was wrongly set off again to report
            assertEquals("", kibitzer.text(), "nothing is analysed, and the lines of the position left are gone");
            assertTrue(kibitzer.infoText().contains("paused"), kibitzer.infoText());
            assertFalse(kibitzer.isRunning());
        } finally {
            view.shutdown();
        }
    }

    @Test
    void kibitzerClosedWhileItsEngineStartsLeavesNoProcessBehind() throws Exception {
        // engines of the tests before this one may still be on their way out: only new processes count
        java.util.Set<Long> before = ProcessHandle.current().children().map(ProcessHandle::pid)
                .collect(java.util.stream.Collectors.toSet());
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            kibitzer.shutdown(); // long before the engine has answered
        });
        await(() -> !kibitzer.starting(), "the engine to answer");
        await(() -> ProcessHandle.current().children().noneMatch(p -> p.isAlive() && !before.contains(p.pid())),
                "the engine process to end");
    }

    @Test
    void headerClickSortsByTheColumnShownThere() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[Date \"1993.03.09\"]\n[White \"B\"]\n[Black \"C\"]\n[Result \"1-0\"]\n\n1. d4 1-0");
            db.addGame("[Date \"1991.10.01\"]\n[White \"A\"]\n[Black \"C\"]\n[Result \"1-0\"]\n\n1. e4 1-0");
        }
        view.openDatabase(dir);
        javax.swing.JTable table = view.games().table();
        table.moveColumn(6, 0); // the user drags Date to the front
        javax.swing.table.JTableHeader header = table.getTableHeader();
        java.awt.event.MouseEvent click = new java.awt.event.MouseEvent(header, java.awt.event.MouseEvent.MOUSE_CLICKED,
                0, 0, header.getHeaderRect(0).x + 5, 5, 0, 0, 1, false, java.awt.event.MouseEvent.BUTTON1);
        for (java.awt.event.MouseListener l : header.getMouseListeners()) {
            l.mouseClicked(click);
        }
        int number = table.convertColumnIndexToView(0);
        String ids = table.getValueAt(0, number) + "," + table.getValueAt(1, number) + "," + table.getValueAt(2, number);
        assertEquals("1,3,2", ids, "by date: unknown, 1991, 1993");
    }

    @Test
    void savedStateShowsTheGameNumberAsTheTitleDoes() {
        assertTrue(cz.openchessdb.Texts.t("state.saved", "db.tby", 12345).endsWith("game 12345"));
    }

    @Test
    void chess960GameIsPlayedSavedAndFound() throws Exception {
        // position 0: bishops a1 b1, queen c1, knights d1 e1, rook f1, king g1, rook h1 ... not handy for castling;
        // RNBKQBNR has the king on d1 between the rooks in the corners
        cz.openchessdb.db.chess.Board start = cz.openchessdb.db.chess.Board.fromFen(
                "rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR w HAha - 0 1");
        int number = cz.openchessdb.db.chess.Chess960.numberOf(start);
        assertTrue(number >= 0);
        javax.swing.SwingUtilities.invokeAndWait(() -> view.startGame(
                cz.openchessdb.model.GameTree.newGame(cz.openchessdb.db.chess.Chess960.start(number), true)));
        assertEquals("Chess960 no. " + number, view.detailsText());
        String[][] moves = {{"e2", "e4"}, {"e7", "e5"}, {"g1", "f3"}, {"g8", "f6"}, {"f1", "c4"}, {"f8", "c5"},
                {"e1", "e2"}, {"e8", "e7"},
                {"d1", "h1"},   // White castles short the Chess960 way: the king onto its rook
                {"d8", "g8"}};  // Black by dropping the king on the square it ends on
        for (String[] m : moves) {
            javax.swing.SwingUtilities.invokeAndWait(() -> drag(m[0], m[1]));
        }
        assertEquals("O-O", view.current().san());
        assertEquals("O-O", view.current().parent().san());
        assertEquals(62, view.current().toSquare(), "the last move is marked where the king went: g8");
        assertEquals(59, view.current().fromSquare(), "and where it came from: d8");
        assertEquals("rnb2rk1/ppppqppp/5n2/2b1p3/2B1P3/5N2/PPPPQPPP/RNB2RK1 w - - 8 6", view.current().board().toFen());

        javax.swing.SwingUtilities.invokeAndWait(() -> assertTrue(view.saveGame()));
        int id = view.openGameId();
        javax.swing.JTable table = view.games().table();
        int eco = table.convertColumnIndexToView(9);
        assertEquals("960", table.getValueAt(id, eco), "no opening code, but the variant");
        assertEquals("", table.getValueAt(0, eco));

        // only the Chess960 games
        GameSearchDialog.Form form = new GameSearchDialog.Form(view.current().board());
        form.chess960.setSelected(true);
        javax.swing.SwingUtilities.invokeAndWait(() -> view.searchGames(form.get()));
        assertEquals(1, table.getRowCount());
        javax.swing.SwingUtilities.invokeAndWait(() -> view.searchGames(GameSearch.NONE));

        // read again from the database it is the same game
        javax.swing.SwingUtilities.invokeAndWait(() -> view.openGame(id));
        assertEquals("Chess960 no. " + number, view.detailsText());
        javax.swing.SwingUtilities.invokeAndWait(() -> view.goToEnd());
        assertEquals("O-O", view.current().san());
        assertEquals("rnb2rk1/ppppqppp/5n2/2b1p3/2B1P3/5N2/PPPPQPPP/RNB2RK1 w - - 8 6", view.current().board().toFen());
    }

    @Test
    void engineIsToldAboutChess960() throws Exception {
        assertFalse(cz.openchessdb.engine.UciEngineAccess.isChess960(cz.openchessdb.db.chess.Board.START_FEN));
        assertFalse(cz.openchessdb.engine.UciEngineAccess.isChess960("8/8/8/8/8/8/8/K6k w - - 0 1"));
        assertTrue(cz.openchessdb.engine.UciEngineAccess.isChess960("rnbkqbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBKQBNR w HAha - 0 1"));

        // the kibitzer follows a Chess960 game: the engine's castling move (king takes rook) is read as O-O
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> view.startGame(cz.openchessdb.model.GameTree.newGame(
                    cz.openchessdb.db.chess.Board.fromFen("4k3/8/8/8/8/8/8/1K5R w H - 0 1"), true)));
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> kibitzer.text().contains("1. "), "analysis of the Chess960 position");
            assertEquals("1. O-O", KibitzerPanel.san(view.current().board(), java.util.List.of("b1h1"), 5));
        } finally {
            view.shutdown();
        }
    }

    @Test
    void severalKibitzersFollowTheBoardSideBySide() throws Exception {
        KibitzerArea area = view.kibitzers();
        assertEquals(KibitzerArea.EMPTY_HEIGHT, area.wantedHeight());
        KibitzerPanel first = area.add(FAKE);
        KibitzerPanel second = area.add(new cz.openchessdb.engine.EngineConfig("Other", "x", 2, 64));
        assertEquals(java.util.List.of(first, second), area.kibitzers());
        assertEquals(2 * KibitzerArea.KIBITZER_HEIGHT, area.wantedHeight());
        assertEquals("Other", second.config().name());
        try {
            first.startEngine(cz.openchessdb.engine.FakeEngine.command());
            second.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> first.text().startsWith("+0.30   1. Na3 ") && second.text().startsWith("+0.30   1. Na3 "), "both analyse");
            assertTrue(area.anyRunning());
            javax.swing.SwingUtilities.invokeAndWait(() -> drag("e2", "e4"));
            await(() -> first.text().startsWith("-0.30   1... a5 ") && second.text().startsWith("-0.30   1... a5 "), "both follow");

            javax.swing.SwingUtilities.invokeAndWait(() -> area.setAllRunning(false));
            assertFalse(first.isRunning() || second.isRunning());
            assertFalse(area.anyRunning());

            // a kibitzer opened later starts from the position on the board
            KibitzerPanel third = area.add(FAKE);
            third.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> third.text().startsWith("-0.30   1... a5 "), "the late one sees the current position");

            javax.swing.SwingUtilities.invokeAndWait(area::closeAll);
            assertTrue(area.kibitzers().isEmpty());
            assertEquals(KibitzerArea.EMPTY_HEIGHT, area.wantedHeight());
        } finally {
            view.shutdown();
        }
    }

    @Test
    void darkModeSwitchesInPlace() throws Throwable {
        // On the event thread, like in the application: a change of the look and feel makes the
        // notation's document post updates there, and laying out from another thread meanwhile can deadlock.
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                try {
                    switchToDarkAndBack();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Test
    void anEngineCommentsTheSelectedGamesFromAMoveOn() throws Exception {
        assertEquals(2, view.pasteGames("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 *\n\n"
                + "[White \"C\"]\n[Black \"D\"]\n[Result \"*\"]\n\n1. d4 d5 *\n").imported());
        DatabaseTab tab = view.activeTab();
        int count = tab.db.gameCount();
        int[] ids = {count - 2, count - 1};
        java.util.List<Integer> asked = new java.util.ArrayList<>();
        cz.openchessdb.analysis.Annotator.Evaluator engine = (board, lines) -> {
            asked.add(board.fullmove());
            int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
            board.legalMoves(legal);
            return List.of(new cz.openchessdb.engine.EngineLine(1, 20, 0, null, List.of(cz.openchessdb.db.chess.Move.uci(legal[0])), 1000, 1000));
        };
        GamePane.Annotation how = new GamePane.Annotation(null, 1.0, true, true, cz.openchessdb.analysis.Annotator.Show.USUAL, false, 3);
        java.util.List<String> heard = new java.util.ArrayList<>();
        int[] done = MainView.annotateGames(tab, ids, engine, "Testfish", how,
                (game, of, position, positions) -> heard.add(game + "/" + of + " " + position + "/" + positions));
        assertArrayEquals(new int[] {1, 1}, done, "the game that ends before move 3 is left as it is");
        assertTrue(asked.stream().allMatch(move -> move >= 3), "nothing before move 3 is looked at: " + asked);
        assertEquals(3, asked.size(), "the positions before 3. Bb5, before 3... a6 and after it");
        assertTrue(heard.contains("0/2 3/3"), heard.toString());
        String pgn = tab.db.game(ids[0]).pgn();
        assertTrue(pgn.contains("Analysis: Testfish"), pgn);
        assertFalse(tab.db.game(ids[1]).pgn().contains("Testfish"));

        javax.swing.JPopupMenu menu = view.games().menu();
        assertTrue(java.util.Arrays.stream(menu.getComponents()).anyMatch(c -> c instanceof javax.swing.JMenuItem item
                && "Auto-comment\u2026".equals(item.getText())), "the menu of the list offers it");
    }

    @Test
    void aNumberTypedIntoAFieldCountsAlsoWithoutEnterAndBeyondItsRange() {
        javax.swing.JSpinner depth = new javax.swing.JSpinner(new javax.swing.SpinnerNumberModel(20, 1, 245, 1));
        javax.swing.JFormattedTextField text = ((javax.swing.JSpinner.DefaultEditor) depth.getEditor()).getTextField();
        text.setText("100");
        GamePane.typed(depth);
        assertEquals(100, depth.getValue());
        text.setText("900");
        GamePane.typed(depth);
        assertEquals(245, depth.getValue(), "the deepest the field takes");
        text.setText("deep");
        GamePane.typed(depth);
        assertEquals(245, depth.getValue(), "what is no number changes nothing");
    }

    @Test
    void aChessFontOfTheUserDrawsTheFigurinesAndThePiecesOfTheBoard() throws Exception {
        Path font = tmp.resolve("own.ttf");
        try (java.io.InputStream in = Figurines.class.getResourceAsStream("DejaVuSans.ttf")) {
            java.nio.file.Files.copy(in, font);
        }
        Path noFont = tmp.resolve("no.ttf");
        java.nio.file.Files.writeString(noFont, "not a font");
        try {
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> view.setChessFont(noFont, true));
            // a font is one to use only if it really draws its pieces, each a drawing of its own
            java.awt.Font plain = new javax.swing.JLabel().getFont();
            assertTrue(Figurines.drawn(plain, "KQ"), "two signs with outlines of their own");
            assertFalse(Figurines.drawn(plain, "  "), "nothing is drawn for a space");
            assertFalse(Figurines.drawn(plain, "KK"), "one and the same drawing for all");
            assertNull(Figurines.userFile(), "nothing changed");
            assertNull(Figurines.boardFont());
            assertTrue(Figurines.hasBoardPieces(font));

            java.awt.image.BufferedImage usual = new java.awt.image.BufferedImage(90, 90, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.image.BufferedImage own = new java.awt.image.BufferedImage(90, 90, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            int knight = 2 | cz.openchessdb.db.chess.Board.BLACK;
            new PieceRenderer().paint(usual.createGraphics(), knight, 0, 0, 90);
            view.setChessFont(font, true);
            assertEquals(font.toAbsolutePath(), Figurines.userFile());
            assertNotNull(Figurines.boardFont());
            new PieceRenderer().paint(own.createGraphics(), knight, 0, 0, 90);
            int painted = 0, different = 0;
            for (int x = 0; x < 90; x++) {
                for (int y = 0; y < 90; y++) {
                    painted += own.getRGB(x, y) >>> 24 > 128 ? 1 : 0;
                    different += own.getRGB(x, y) != usual.getRGB(x, y) ? 1 : 0;
                }
            }
            assertTrue(painted > 800 && painted < 7000, "a piece that fills a good part of its square: " + painted);
            assertTrue(different > 300, "and is another drawing than the one of the application");

            view.setChessFont(font, false);
            assertNull(Figurines.boardFont(), "for the notation only");
            assertEquals(font.toAbsolutePath(), Figurines.userFile());
            // moves in tables and lines of engines: the figurines alone come from the font of the user, the letters stay as they are
            boolean figurines = cz.openchessdb.Texts.figurines();
            cz.openchessdb.Texts.setFigurines(true);
            try {
                java.awt.Font usualFont = new javax.swing.JTable().getFont();
                assertSame(usualFont, Figurines.forMoves(usualFont));
                String cell = Figurines.cell("\u2658f3+");
                assertTrue(cell.startsWith("<html>") && cell.contains(">\u2658</font>f3+"), cell);
                assertEquals("e4", Figurines.cell("e4"), "no figurine, nothing to set apart");
            } finally {
                cz.openchessdb.Texts.setFigurines(figurines);
            }

            // several fonts are kept to choose from; the one in use is among them
            Path second = tmp.resolve("second.ttf");
            java.nio.file.Files.copy(font, second);
            assertTrue(Figurines.userFonts().contains(font.toAbsolutePath()));
            Figurines.addUserFont(second);
            Figurines.addUserFont(second);
            assertEquals(1, Figurines.userFonts().stream().filter(second.toAbsolutePath()::equals).count(), "added once");
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> Figurines.addUserFont(noFont));
            view.setChessFont(null, false);
            assertTrue(Figurines.userFonts().contains(font.toAbsolutePath()), "going back to the usual keeps the list");
            view.setChessFont(second, true);
            Figurines.removeUserFont(second);
            assertNull(Figurines.userFile(), "the one in use, removed: the font of the application again");
            assertFalse(Figurines.userFonts().contains(second.toAbsolutePath()));
        } finally {
            view.setChessFont(null, false);
            for (Path file : Figurines.userFonts()) {
                Figurines.removeUserFont(file);
            }
        }
        assertNull(Figurines.userFile());
        assertNotNull(Figurines.family(), "the font of the application again");
    }

    @Test
    void theNumberOfLinesOfAKibitzerNeverTakesTheKeyboard() {
        KibitzerPanel kibitzer = new KibitzerPanel(new cz.openchessdb.engine.EngineConfig("E", "no-such-engine-program-xyz", 1, 16), () -> {}, (position, line) -> {});
        javax.swing.JSpinner spinner = find(kibitzer, javax.swing.JSpinner.class);
        assertNotNull(spinner);
        assertFalse(((javax.swing.JSpinner.DefaultEditor) spinner.getEditor()).getTextField().isFocusable(),
                "a field with the focus would keep the arrow keys from the game");
    }

    private static <T> T find(java.awt.Container in, Class<T> kind) {
        for (java.awt.Component c : in.getComponents()) {
            if (kind.isInstance(c)) {
                return kind.cast(c);
            }
            T deeper = c instanceof java.awt.Container inner ? find(inner, kind) : null;
            if (deeper != null) {
                return deeper;
            }
        }
        return null;
    }

    @Test
    void aGameThatPlaysByItselfSaysItsMoves() throws Exception {
        assertEquals("knight f 3", Speech.words("Nf3", true));
        assertEquals("e takes d 5", Speech.words("exd5", true));
        assertEquals("queen takes d 8, check", Speech.words("Qxd8+", true));
        assertEquals("castles kingside", Speech.words("O-O", true));
        assertEquals("castles queenside, check", Speech.words("O-O-O+", true));
        assertEquals("e 8, queen, checkmate", Speech.words("e8=Q#", true));
        assertEquals("rook a d 1", Speech.words("Rad1", true));
        assertEquals("knight 1 takes f 3", Speech.words("N1xf3", true));
        assertEquals("", Speech.words("--", true), "a move that is none is not said");
        assertEquals("knight f 3", Speech.words("Nf3", false), "the application is in English here");
        assertEquals("draw", Speech.resultWords("1/2-1/2", false));
        assertEquals("", Speech.resultWords("*", true));
        assertTrue(Speech.windowsScript("cs").contains("-eq 'cs'") && Speech.windowsScript("x'; evil").contains("-eq 'en'"));
        // a voice the user chose: remembered for the language, and only what a name of a voice can be
        String voice = Speech.chosenVoice("cs");
        try {
            Speech.setVoice("cs", "Zuzana (Enhanced)");
            assertEquals("Zuzana (Enhanced)", Speech.chosenVoice("cs"));
            assertNull(Speech.chosenVoice("en"), "of another language");
            assertTrue(Speech.windowsScript("cs", "Microsoft Jakub").contains("SelectVoice('Microsoft Jakub')"));
            assertFalse(Speech.windowsScript("cs", "x'); evil").contains("evil"));
            Speech.setVoice("cs", "x'; evil");
            assertNull(Speech.chosenVoice("cs"));
        } finally {
            Speech.setVoice("cs", voice);
        }

        boolean was = Speech.on();
        var speaker = Speech.speaker;
        List<String> heard = new ArrayList<>();
        java.util.concurrent.CompletableFuture<Void> first = new java.util.concurrent.CompletableFuture<>();
        Speech.speaker = (san, result) -> {
            heard.add(san + (result == null ? "" : " " + result));
            return heard.size() == 1 ? first : java.util.concurrent.CompletableFuture.completedFuture(null);
        };
        try {
            Speech.setOn(true);
            assertEquals(1, view.pasteGames("[White \"A\"]\n[Black \"B\"]\n[Result \"1-0\"]\n\n1. e4 e5 2. Nf3 1-0\n").imported());
            view.startGame(cz.openchessdb.model.GameTree.of(view.activeTab().db.game(view.activeTab().db.gameCount() - 1)));
            GamePane pane = view.game();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                pane.toggleAutoplay();
                pane.autoplayStep();
                pane.autoplayStep(); // the first move is still being said: the game waits
            });
            assertEquals(List.of("e4"), heard);
            assertEquals("e4", pane.current.san());
            first.complete(null);
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
            assertEquals("e5", pane.current.san(), "said: the move that was due comes");
            javax.swing.SwingUtilities.invokeAndWait(pane::autoplayStep);
            assertEquals(List.of("e4", "e5", "Nf3 1-0"), heard, "the last move with the result of the game");
            javax.swing.SwingUtilities.invokeAndWait(pane::stopAutoplay);
        } finally {
            Speech.speaker = speaker;
            Speech.setOn(was);
        }
    }

    @Test
    void whereTheGameBranchesTheUserIsAskedWhichLineToGoOnWith() throws Exception {
        boolean figurines = cz.openchessdb.Texts.figurines();
        cz.openchessdb.Texts.setFigurines(false);
        try {
            assertEquals(1, view.pasteGames("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n"
                    + "1. e4 e5 (1... c5 2. Nf3 d6 3. d4) (1... e6) 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 Nf6 *\n").imported());
            view.startGame(cz.openchessdb.model.GameTree.of(view.activeTab().db.game(view.activeTab().db.gameCount() - 1)));
            GamePane pane = view.game();
            pane.goForwardAsking();
            assertEquals("e4", pane.current.san(), "no branch, no question");
            assertTrue(pane.branches());
            List<String> offered = new ArrayList<>();
            pane.variationChooser = lines -> {
                lines.forEach(line -> offered.add(GamePane.lineLabel(line)));
                return lines.get(1);
            };
            pane.goForwardAsking();
            assertEquals(List.of("1... e5 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 \u2026", "1... c5 2. Nf3 d6 3. d4", "1... e6"), offered, "the main line first");
            assertEquals("c5", pane.current.san(), "the line that was picked");
            pane.goBack();
            pane.variationChooser = lines -> null;
            pane.goForwardAsking();
            assertEquals("e4", pane.current.san(), "given up: the game stays where it is");
            pane.toggleAutoplay();
            pane.goForwardAsking();
            assertFalse(pane.autoplaying(), "asked which way, a game that plays by itself stops");
            // a game that plays by itself asks nothing: it goes on with the main line
            pane.variationChooser = lines -> lines.get(2);
            pane.toggleAutoplay();
            pane.autoplayStep();
            assertEquals("e5", pane.current.san());
            assertTrue(pane.autoplaying(), "and plays on");
            pane.stopAutoplay();
        } finally {
            cz.openchessdb.Texts.setFigurines(figurines);
        }
    }

    @Test
    void aDatabaseKeptForComparingShowsItsMovesBesideTheOpeningTree() throws Exception {
        assertEquals(4, view.pasteGames(
                "[White \"Strong, A\"]\n[Black \"B\"]\n[Result \"1-0\"]\n[WhiteElo \"2700\"]\n\n1. c4 e5 1-0\n\n"
                + "[White \"Weaker, C\"]\n[Black \"D\"]\n[Result \"1/2-1/2\"]\n[WhiteElo \"2500\"]\n\n1. c4 c5 1/2-1/2\n\n"
                + "[White \"Strong, A\"]\n[Black \"E\"]\n[Result \"0-1\"]\n[WhiteElo \"2690\"]\n\n1. c4 Nf6 0-1\n\n"
                + "[White \"F\"]\n[Black \"G\"]\n[Result \"*\"]\n\n1. b3 e5 *\n").imported());
        DatabaseTab tab = view.activeTab();
        cz.openchessdb.analysis.ReferenceMoves.Answer answer = cz.openchessdb.analysis.ReferenceMoves.of(tab.db,
                cz.openchessdb.db.chess.Board.start(), 1000, () -> false);
        cz.openchessdb.analysis.ReferenceMoves.MoveStat c4 = answer.moves().stream().filter(m -> m.san().equals("c4")).findFirst().orElseThrow();
        assertEquals(3, c4.games());
        assertEquals(0.5, c4.score(), "a win, a draw and a loss of White");
        assertEquals(Math.round((2700 + 2500) / 2.0), c4.elo(), "of the strongest players, each at their best");
        assertEquals(List.of("Strong, A (2700)", "Weaker, C (2500)"), c4.best(), "every player once, at their best");
        cz.openchessdb.analysis.ReferenceMoves.MoveStat b3 = answer.moves().stream().filter(m -> m.san().equals("b3")).findFirst().orElseThrow();
        assertEquals(-1, b3.score(), "no result, no score");
        assertEquals(0, b3.elo());
        assertTrue(answer.moves().indexOf(c4) < answer.moves().indexOf(b3), "the move played most first");
        assertEquals(answer.found(), answer.games());
        assertEquals(2, cz.openchessdb.analysis.ReferenceMoves.of(tab.db, cz.openchessdb.db.chess.Board.start(), 2, () -> false).games(),
                "no more games than asked for");
        assertNull(cz.openchessdb.analysis.ReferenceMoves.of(tab.db, cz.openchessdb.db.chess.Board.start(), 1000, () -> true), "given up");
        // a position one move on is worked out from the one before, and comes out the same as when its games are played through
        cz.openchessdb.db.chess.Board afterC4 = cz.openchessdb.db.chess.Board.fromFen("rnbqkbnr/pppppppp/8/8/2P5/8/PP1PPPPP/RNBQKBNR b KQkq - 0 1");
        cz.openchessdb.analysis.ReferenceMoves.Hint hint = cz.openchessdb.analysis.ReferenceMoves.hint(
                cz.openchessdb.db.chess.Board.start(), answer.reached(), afterC4);
        assertNotNull(hint);
        assertNull(cz.openchessdb.analysis.ReferenceMoves.hint(cz.openchessdb.db.chess.Board.start(), answer.reached(),
                cz.openchessdb.db.chess.Board.start()), "not one move away: no hint");
        assertEquals(cz.openchessdb.analysis.ReferenceMoves.of(tab.db, afterC4, 1000, () -> false).moves(),
                cz.openchessdb.analysis.ReferenceMoves.of(tab.db, afterC4, 1000, () -> false, hint).moves());
        assertEquals(3, cz.openchessdb.analysis.ReferenceMoves.of(tab.db, afterC4, 1000, () -> false, hint).reached().length);
        // a game counts where it is at a position for the first time, from wherever the position is come to: this one
        // is after 1. Nf3 Nf6 2. Ng1 Ng8 3. Nf3 at the position after 1. Nf3 once more, and went on with 1... Nf6 the first time
        assertEquals(1, view.pasteGames("[White \"R\"]\n[Black \"S\"]\n[Result \"*\"]\n\n1. Nf3 Nf6 2. Ng1 Ng8 3. Nf3 d5 *\n").imported());
        cz.openchessdb.db.chess.Board start = cz.openchessdb.db.chess.Board.start();
        cz.openchessdb.db.chess.Board afterNf3 = cz.openchessdb.db.chess.Board.fromFen("rnbqkbnr/pppppppp/8/8/8/5N2/PPPPPPPP/RNBQKB1R b KQkq - 1 1");
        var again = cz.openchessdb.analysis.ReferenceMoves.of(tab.db, start, 1000, () -> false);
        var fromThere = cz.openchessdb.analysis.ReferenceMoves.of(tab.db, afterNf3, 1000, () -> false,
                cz.openchessdb.analysis.ReferenceMoves.hint(start, again.reached(), afterNf3));
        assertEquals(cz.openchessdb.analysis.ReferenceMoves.of(tab.db, afterNf3, 1000, () -> false).moves(), fromThere.moves());
        assertEquals(List.of("Nf6"), fromThere.moves().stream().map(cz.openchessdb.analysis.ReferenceMoves.MoveStat::san).toList());
        // and this one is at the position after 1. e4 e5 2. Nf3 before it is, for the first time, at the one after 1. e4 e5:
        // coming from there it is played through, and counts with its first move there, 2... Nc6, not with the later 4... d6
        assertEquals(1, view.pasteGames("[White \"T\"]\n[Black \"U\"]\n[Result \"*\"]\n\n1. Nf3 e5 2. e4 Nc6 3. Ng1 Nb8 4. Nf3 d6 *\n").imported());
        cz.openchessdb.db.chess.Board open = cz.openchessdb.db.chess.Board.fromFen("rnbqkbnr/pppp1ppp/8/4p3/4P3/8/PPPP1PPP/RNBQKBNR w KQkq - 3 4");
        cz.openchessdb.db.chess.Board openNf3 = cz.openchessdb.db.chess.Board.fromFen("rnbqkbnr/pppp1ppp/8/4p3/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 4 4");
        var atOpen = cz.openchessdb.analysis.ReferenceMoves.of(tab.db, open, 1000, () -> false);
        assertEquals(1, atOpen.reached().length);
        var hinted = cz.openchessdb.analysis.ReferenceMoves.of(tab.db, openNf3, 1000, () -> false,
                cz.openchessdb.analysis.ReferenceMoves.hint(open, atOpen.reached(), openNf3));
        assertEquals(List.of("Nc6"), hinted.moves().stream().map(cz.openchessdb.analysis.ReferenceMoves.MoveStat::san).toList());

        GamePane pane = view.game();
        assertEquals("Main database", pane.gameTabs.getTitleAt(pane.gameTabs.indexOfComponent(pane.reference)), "the tab is there without a database too");
        assertTrue(pane.reference.chooser().isShowing() || !pane.reference.titleText().startsWith("Games"), "and offers to choose one");
        try {
            view.setReference(tab, true);
            assertSame(tab, view.reference());
            assertFalse(view.mayBeDeleted(tab), "the main database is not deleted from the disk");
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> view.deleteDatabase(tab));
            assertTrue(java.nio.file.Files.isDirectory(tab.path()) && view.activeTab() == tab, "it is still there, and open");
            assertSame(tab, view.importTarget(null, true), "an import goes into the main database when asked for");
            assertNull(view.importTarget(null, false), "and into the one showing otherwise");
            int at = pane.gameTabs.indexOfComponent(pane.reference);
            assertEquals(pane.gameTabs.indexOfComponent(pane.openingTree) + 1, at, "beside the opening tree");
            assertTrue(pane.gameTabs.getTitleAt(at).startsWith("Main: "), pane.gameTabs.getTitleAt(at));
            assertNotNull(view.databaseTabs().getForegroundAt(view.databaseTabs().indexOfComponent(tab.games)));
            // after 1. c4: what Black answered
            view.startGame(cz.openchessdb.model.GameTree.newGame());
            pane = view.game();
            assertTrue(pane.gameTabs.indexOfComponent(pane.reference) >= 0, "a new game has the tab too");
            pane.playTreeMove("c4");
            pane.gameTabs.setSelectedComponent(pane.reference);
            pane.reference.lookNow();
            assertEquals(3, pane.reference.table().getRowCount());
            assertEquals("Games with this position: 3", pane.reference.titleText());
            // the strongest who played a move are named by surname and initial
            assertEquals("Carlsen M.", ReferencePanel.shortName("Carlsen, Magnus"));
            assertEquals("\u0160tohl I.", ReferencePanel.shortName("\u0160tohl,Igor"));
            assertEquals("Stockfish 17", ReferencePanel.shortName("Stockfish 17"));
            assertEquals("Nov\u00e1k", ReferencePanel.shortName("Nov\u00e1k, "));
            for (int row = 0; row < 3; row++) {
                String best = String.valueOf(pane.reference.table().getValueAt(row, 4));
                assertTrue(best.isEmpty() || best.matches("([^,]+ \\p{L}\\.|[^,]+)(, ([^,]+ \\p{L}\\.|[^,]+))*"), best);
            }
            String first = String.valueOf(pane.reference.table().getValueAt(0, 0));
            // the arrow to the right plays the move picked out, the first one where the game has none; another can be picked
            assertEquals(first, cz.openchessdb.Texts.san(pane.reference.pickedMove()));
            pane.reference.table().setRowSelectionInterval(1, 1);
            String second = pane.reference.pickedMove();
            pane.goForwardOrPlay();
            assertEquals(second, pane.current.san());
            assertNull(pane.reference.pickedMove(), "the moves on show are those of the position that was left");
            // what was found is kept while the application runs - until the database changes
            assertTrue(ReferencePanel.kept() >= 1);
            long changes = tab.db.changes();
            assertEquals(1, view.pasteGames("[White \"H\"]\n[Black \"I\"]\n[Result \"1-0\"]\n\n1. c4 g6 1-0\n").imported());
            assertTrue(tab.db.changes() != changes, "the database says that it has changed");
            pane.goBack();
            pane.reference.lookNow();
            assertEquals("Games with this position: 4", pane.reference.titleText(), "asked anew, with the game that came");
            assertEquals(1, ReferencePanel.kept(), "and what was kept of the database as it was is gone");
        } finally {
            view.setReference(null, true);
        }
        assertEquals("Main database", view.game().gameTabs.getTitleAt(view.game().gameTabs.indexOfComponent(view.game().reference)),
                "the tab stays, to choose another");
        assertEquals(0, view.game().reference.table().getRowCount());
    }

    @Test
    void gamesAreMergedIntoOneWithTheMoveOfMostGamesAsTheMainLine() throws Exception {
        assertEquals(4, view.pasteGames(
                "[Event \"Open\"]\n[Date \"2019.05.01\"]\n[White \"A\"]\n[Black \"B\"]\n[Result \"1-0\"]\n\n1. e4 c5 2. Nf3 d6 {solid} 1-0\n\n"
                + "[White \"C\"]\n[Black \"D\"]\n[Result \"0-1\"]\n\n1. e4 e5 2. Nf3 Nc6 (2... d6 {Philidor}) 3. Bb5 0-1\n\n"
                + "[White \"E\"]\n[Black \"F\"]\n[Result \"*\"]\n\n1. e4 e5 2. Nf3 Nc6 3. Bc4 $1 *\n\n"
                + "[White \"G\"]\n[Black \"H\"]\n[Result \"*\"]\n[FEN \"8/P7/8/8/8/8/k7/7K w - - 0 60\"]\n[SetUp \"1\"]\n\n60. a8=Q+ *\n").imported());
        DatabaseTab tab = view.activeTab();
        int count = tab.db.gameCount();
        cz.openchessdb.model.GameTree.Merged merged = MainView.merged(tab, new int[] {count - 4, count - 3, count - 2, count - 1});
        assertEquals(1, merged.leftOut(), "the game from another position");
        cz.openchessdb.model.GameTree tree = merged.tree();
        MoveNode e4 = tree.root().next();
        assertEquals("e4", e4.san());
        assertEquals(List.of("e5", "c5"), e4.children().stream().map(MoveNode::san).toList(), "two games of three played 1... e5: the main line");
        MoveNode nc6 = e4.next().next().next();
        assertEquals("Nc6", nc6.san());
        assertEquals(List.of("Bb5", "Bc4"), nc6.children().stream().map(MoveNode::san).toList(), "one game each: as they came");
        assertEquals(List.of("Nc6", "d6"), nc6.parent().children().stream().map(MoveNode::san).toList(), "a variation of a game comes after");
        String pgn = tree.toPgn();
        assertTrue(pgn.contains("{solid A \u2013 B, Open 2019, 1-0}") && pgn.contains("{C \u2013 D, 0-1}") && pgn.contains("{E \u2013 F}")
                && pgn.contains("{Philidor}") && pgn.contains("Bc4!"), pgn);
        assertTrue(pgn.contains("[Event \"Merged games (4)\"]"), pgn);
        assertEquals(count, tab.db.gameCount(), "the games themselves are as they were");
        assertTrue(java.util.Arrays.stream(view.games().menu().getComponents()).anyMatch(c -> c instanceof javax.swing.JMenuItem item
                && "Merge games".equals(item.getText())));
    }

    @Test
    void theGameInTheEditorIsCleanedFromTheMenuOfTheNotation() throws Exception {
        view.pasteGames("[White \"A\"]\n[Black \"B\"]\n[Result \"*\"]\n\n1. e4 {[%clk 0:03:00] fine} e5 (1... c5) 2. Nf3 *\n");
        view.openGame(view.activeTab().db.gameCount() - 1);
        GamePane pane = view.game();
        javax.swing.JPopupMenu menu = pane.moveMenu(pane.tree.root().next());
        assertTrue(java.util.Arrays.stream(menu.getComponents()).anyMatch(c -> c instanceof javax.swing.JMenuItem item
                && "Clean the game\u2026".equals(item.getText())));
        pane.select(pane.tree.root().next().children().get(1)); // in the variation that goes
        pane.cleaned(new cz.openchessdb.model.GameTree.Cleaning(true, false, false, true, false, false));
        assertTrue(pane.dirty);
        assertTrue(pane.tree.isMainLine(pane.current), "the board is on a move that is there still");
        String pgn = pane.tree.toPgn();
        assertTrue(pgn.contains("{fine}") && !pgn.contains("%clk") && !pgn.contains("c5"), pgn);
        pane.undo();
        assertTrue(pane.tree.toPgn().contains("%clk"), "taken back like any change");
        pane.redo();
        pane.cleaned(new cz.openchessdb.model.GameTree.Cleaning(true, false, false, true, false, false));
        assertFalse(pane.tree.toPgn().contains("%clk"));
    }

    @Test
    void theMovesOfEnginesThatPlayThePositionOutGoIntoTheGame() throws Exception {
        view.startGame(cz.openchessdb.model.GameTree.newGame());
        GamePane pane = view.game();
        MoveNode from = pane.current;
        int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
        for (int i = 0; i < 3; i++) {
            pane.current.board().legalMoves(legal);
            pane.enginePlayed(legal[0]);
            pane.engineEvaluated("+0.35", 20);
            assertEquals("+0.35/20", pane.current.commentText(), "what the engine thought of its move, when asked for");
            pane.engineEvaluated("+0.40", 21);
            assertEquals("+0.35/20 +0.40/21", pane.current.commentText(), "what was written to the move before stays");
        }
        assertSame(from, pane.current.parent().parent().parent(), "three moves on from where it began");
        pane.enginesDone(from, cz.openchessdb.analysis.EngineGame.End.STOPPED, "Alpha", "Beta", "1 s per move");
        assertTrue(pane.dirty);
        assertEquals("+0.35/20 +0.40/21 Alpha \u2013 Beta, 1 s per move: stopped.", pane.current.commentText());
        pane.undo();
        assertNull(pane.tree.root().next(), "one step takes all of it back");

        // not a move played: the game is as it was
        MoveNode root = pane.current;
        pane.enginesDone(root, cz.openchessdb.analysis.EngineGame.End.STOPPED, "Alpha", "Beta", "depth 20");
        assertNull(root.commentText());
    }

    @Test
    void aKibitzerShowsAsManyLinesAsItsEngineDidTheLastTime() throws Exception {
        String key = "kibitzer.lines." + Integer.toHexString(FAKE.name().hashCode());
        try {
            KibitzerPanel first = onEdt(() -> view.kibitzers().add(FAKE));
            assertEquals(1, (int) onEdt(first::lines), "one line, until the user asks for more");
            javax.swing.SwingUtilities.invokeAndWait(() -> first.setLines(3));
            assertEquals(3, KibitzerPanel.keptLines(FAKE.name()));
            // the next kibitzer of the engine - in another game, or the next time the program runs - has three
            GamePane second = onEdt(view::newGameTab);
            KibitzerPanel next = onEdt(() -> second.kibitzers.add(FAKE));
            assertEquals(3, (int) onEdt(next::lines));
            // another engine has its own number
            assertEquals(1, KibitzerPanel.keptLines("Another engine"));
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").putInt(key, 99);
            assertEquals(5, KibitzerPanel.keptLines(FAKE.name()), "never more than the field takes");
        } finally {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove(key);
        }
    }

    @Test
    void theKibitzersAreAsHighAsTheUserMadeThem() throws Exception {
        try {
            GamePane first = onEdt(view::game);
            javax.swing.JSplitPane split = onEdt(() -> (javax.swing.JSplitPane) javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JSplitPane.class, first.kibitzers));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                split.setSize(600, 800);
                split.doLayout();
                first.kibitzers.add(FAKE);
            });
            int usual = onEdt(() -> split.getHeight() - split.getDividerLocation() - split.getDividerSize());
            assertEquals((int) onEdt(first.kibitzers::wantedHeight), usual, "as the program lays them out");
            // the user gives them 300 points: kept, and used where a kibitzer is opened next
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                split.setDividerLocation(800 - 300 - split.getDividerSize());
                first.kibitzersResized();
            });
            assertEquals(300, KibitzerArea.userHeight());
            GamePane second = onEdt(view::newGameTab);
            javax.swing.JSplitPane other = onEdt(() -> (javax.swing.JSplitPane) javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JSplitPane.class, second.kibitzers));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                other.setSize(600, 800);
                other.doLayout();
                second.kibitzers.add(FAKE);
            });
            assertEquals(300, (int) onEdt(() -> other.getHeight() - other.getDividerLocation() - other.getDividerSize()), "the kibitzer of the new game");
            // two kibitzers get the height twice, as far as the notation keeps a strip of its own
            javax.swing.SwingUtilities.invokeAndWait(() -> second.kibitzers.add(FAKE));
            assertEquals(600, (int) onEdt(() -> other.getHeight() - other.getDividerLocation() - other.getDividerSize()));
        } finally {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove("split.kibitzer");
        }
    }

    @Test
    void tabsAreTakenOutIntoPanesOfTheirOwnFromTheRight() throws Exception {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        try {
            GamePane game = onEdt(view::game);
            assertEquals(List.of("*Notation", "Opening tree", "Main database", "Tablebase"), onEdt(game::tabTitles));
            // the user asks for it in the menu of the tab
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                for (java.awt.Component item : game.tabMenu(1).getComponents()) {
                    if (item instanceof javax.swing.JCheckBoxMenuItem box && box.getText().equals("In a pane of its own")) {
                        box.doClick();
                    }
                }
            });
            assertEquals("tree", prefs.get(GamePane.PANES_APART, ""));
            assertEquals(List.of("*Notation", "Main database", "Tablebase"), onEdt(game::tabTitles), "the notation stays among the tabs, and shows");
            assertEquals(List.of("Opening tree"), onEdt(game::paneTitles));
            javax.swing.JSplitPane split = onEdt(() -> (javax.swing.JSplitPane) javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JSplitPane.class, game.gameTabs));
            assertEquals(javax.swing.JSplitPane.HORIZONTAL_SPLIT, split.getOrientation());
            assertSame(game.gameTabs, split.getLeftComponent());
            assertTrue(onEdt(() -> game.openingTree().isVisible()
                    && javax.swing.SwingUtilities.isDescendingFrom(game.openingTree(), split.getRightComponent())), "the tree is right of the tabs");
            // another: it is left of the first, the tabs left of both
            javax.swing.SwingUtilities.invokeAndWait(() -> game.paneApart(game.reference, true));
            assertEquals(List.of("Main database", "Opening tree"), onEdt(game::paneTitles), "from the right to the left");
            javax.swing.SwingUtilities.invokeAndWait(() -> game.paneApart(game.tablebase(), true));
            assertEquals(List.of("Tablebase", "Main database", "Opening tree"), onEdt(game::paneTitles));
            assertTrue(onEdt(game::tablebaseShowing));
            assertEquals(List.of("*Notation"), onEdt(game::tabTitles));
            // the only tab left is not offered a pane of its own: it would be where it is
            assertEquals(1, (int) onEdt(() -> game.tabMenu(0).getComponentCount()));
            // the menu of a pane puts it back
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                javax.swing.JCheckBoxMenuItem box = (javax.swing.JCheckBoxMenuItem) game.paneMenu(game.openingTree()).getComponent(1);
                assertTrue(box.isSelected());
                box.doClick();
            });
            assertEquals(List.of("*Notation", "Opening tree"), onEdt(game::tabTitles), "back where it belongs among the tabs; the one that showed still shows");
            assertEquals(List.of("Tablebase", "Main database"), onEdt(game::paneTitles));
            // a game opened then is laid out the same
            GamePane second = onEdt(view::newGameTab);
            assertEquals(List.of("Tablebase", "Main database"), onEdt(second::paneTitles));
            // everything out of the tabs: no tabs are left, and what asks for one of them does no harm
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                second.paneApart(second.openingTree(), true);
                second.paneApart(second.notation.getParent().getParent(), true);
                second.showOpeningTree(false);
                second.showOpeningTree(true);
            });
            assertEquals(List.of(), onEdt(second::tabTitles));
            assertEquals(List.of("Notation", "Opening tree", "Tablebase", "Main database"), onEdt(second::paneTitles));
            // all back among the tabs, in their order
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                prefs.remove(GamePane.PANES_APART);
                second.paneApart(second.reference, false);
            });
            assertEquals(List.of("Notation", "Opening tree", "Main database", "Tablebase"), onEdt(second::tabTitles).stream().map(t -> t.replace("*", "")).toList());
            assertEquals(List.of(), onEdt(second::paneTitles));
        } finally {
            prefs.remove(GamePane.PANES_APART);
            for (String key : prefs.keys()) {
                if (key.startsWith("split.panes.")) {
                    prefs.remove(key);
                }
            }
        }
    }

    @Test
    void aTabFromOutsideGoesIntoAPaneOfItsOwnTooAndOneWithoutANameStaysATab() throws Exception {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        try {
            GamePane game = onEdt(view::game);
            javax.swing.JPanel lesson = new javax.swing.JPanel(), nameless = new javax.swing.JPanel();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                game.gameTabs.addTab("Nameless", nameless); // put there by somebody who knows nothing of panes
                game.addPane("lesson", "Lesson", lesson, null);
                game.paneApart(game.openingTree(), true); // with a nameless tab among the tabs this failed
            });
            assertEquals(List.of("*Notation", "Main database", "Tablebase", "Nameless", "Lesson"), onEdt(game::tabTitles));
            assertEquals(1, (int) onEdt(() -> game.paneMenu(nameless).getComponentCount()), "nothing to choose for it");
            // the tab of the lesson, by its menu
            javax.swing.SwingUtilities.invokeAndWait(() -> ((javax.swing.JCheckBoxMenuItem) game.paneMenu(lesson).getComponent(1)).doClick());
            assertEquals(List.of("Lesson", "Opening tree"), onEdt(game::paneTitles));
            assertTrue(onEdt(() -> game.hasPane(lesson) && game.paneInSight(lesson) && lesson.isShowing() == game.gameTabs.isShowing()));
            javax.swing.SwingUtilities.invokeAndWait(() -> game.retitlePane(lesson, "Lesson (2)"));
            assertEquals(List.of("Lesson (2)", "Opening tree"), onEdt(game::paneTitles));
            // it goes to another game, into a pane of its own there as well
            GamePane second = onEdt(view::newGameTab);
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                game.removePane(lesson);
                second.addPane("lesson", "Lesson", lesson, null);
            });
            assertFalse(onEdt(() -> game.hasPane(lesson)));
            assertEquals(List.of("Opening tree"), onEdt(game::paneTitles));
            assertEquals(List.of("Lesson", "Opening tree"), onEdt(second::paneTitles));
            // and when it is over it is gone, with its pane
            javax.swing.SwingUtilities.invokeAndWait(() -> second.removePane(lesson));
            assertEquals(List.of("Opening tree"), onEdt(second::paneTitles));
        } finally {
            prefs.remove(GamePane.PANES_APART);
            for (String key : prefs.keys()) {
                if (key.startsWith("split.panes.")) {
                    prefs.remove(key);
                }
            }
        }
    }

    @Test
    void aPaneOfItsOwnKeepsItsPlaceAmongTheTabsWhileTheOthersAreMoved() throws Exception {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        try {
            GamePane game = onEdt(view::game);
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                game.paneApart(game.openingTree(), true);
                game.moveGameTab(game.tablebase(), 1); // before the main database
            });
            assertEquals(List.of("*Notation", "Tablebase", "Main database"), onEdt(game::tabTitles));
            assertEquals("notation\ntree\ntablebase\nreference", prefs.get(GamePane.TABS_ORDER, ""));
            javax.swing.SwingUtilities.invokeAndWait(() -> game.paneApart(game.openingTree(), false));
            assertEquals(List.of("*Notation", "Opening tree", "Tablebase", "Main database"), onEdt(game::tabTitles), "the tree is the second, as it was");
            // a book that is no more is not kept among the names
            prefs.put(GamePane.TABS_ORDER, "notation\nbook:/gone/away.bin\ntree\ntablebase\nreference");
            javax.swing.SwingUtilities.invokeAndWait(() -> game.moveGameTab(game.reference, 0));
            assertEquals("reference\nnotation\ntree\ntablebase", prefs.get(GamePane.TABS_ORDER, ""));
        } finally {
            prefs.remove(GamePane.TABS_ORDER);
            prefs.remove(GamePane.PANES_APART);
        }
    }

    @Test
    void theTabsBesideTheBoardAreInTheOrderTheUserDraggedThemInto() throws Exception {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        try {
            GamePane game = onEdt(view::game);
            assertEquals(List.of("*Notation", "Opening tree", "Main database", "Tablebase"), onEdt(game::tabTitles));
            // the main database before the tree; the notation still shows
            javax.swing.SwingUtilities.invokeAndWait(() -> game.moveGameTab(game.reference, 1));
            assertEquals(List.of("*Notation", "Main database", "Opening tree", "Tablebase"), onEdt(game::tabTitles));
            assertEquals("notation\nreference\ntree\ntablebase", prefs.get(GamePane.TABS_ORDER, ""));
            // a game opened then has them in that order, and one that was open has when it is shown again
            GamePane second = onEdt(view::newGameTab);
            assertEquals(List.of("*Notation", "Main database", "Opening tree", "Tablebase"), onEdt(second::tabTitles));
            javax.swing.SwingUtilities.invokeAndWait(() -> second.moveGameTab(second.openingTree(), 0));
            assertEquals(List.of("Opening tree", "*Notation", "Main database", "Tablebase"), onEdt(second::tabTitles));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                game.setShowing(false);
                game.setShowing(true);
            });
            assertEquals(List.of("Opening tree", "*Notation", "Main database", "Tablebase"), onEdt(game::tabTitles));
            // one that was in a pane of its own is back at its place
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                game.paneApart(game.notation.getParent().getParent(), true);
                game.paneApart(game.notation.getParent().getParent(), false);
            });
            assertEquals(List.of("*Opening tree", "Notation", "Main database", "Tablebase"), onEdt(game::tabTitles),
                    "at its place; the tab that showed while it was away still shows");
        } finally {
            prefs.remove(GamePane.TABS_ORDER);
            prefs.remove(GamePane.PANES_APART);
        }
    }

    @Test
    void theNotationGivesWayToTheBoard() throws Exception {
        GamePane game = onEdt(view::game);
        int least = onEdt(() -> game.boardSplit.pane().getRightComponent().getMinimumSize().width);
        assertTrue(least <= 240, "the side with the notation can be made narrow, whatever the header of the game says: " + least);
        // and the divider goes there
        int at = onEdt(() -> {
            javax.swing.JSplitPane split = game.boardSplit.pane();
            split.setSize(1000, 600);
            split.doLayout();
            split.setDividerLocation(740);
            split.doLayout();
            return split.getDividerLocation();
        });
        assertEquals(740, at);
        java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove("split.board");
    }

    @Test
    void aNewGameHasTheBoardAsBigAsTheUserMadeIt() throws Exception {
        try {
            GamePane first = onEdt(view::game);
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                javax.swing.JSplitPane split = first.boardSplit.pane();
                split.setSize(1000, 600);
                split.doLayout();
                split.setDividerLocation(300);
                first.boardSplit.userMoved();
            });
            GamePane second = onEdt(view::newGameTab);
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                javax.swing.JSplitPane split = second.boardSplit.pane();
                split.setSize(1000, 600);
                split.doLayout();
                second.boardSplit.place();
            });
            assertEquals(300, (int) onEdt(() -> second.boardSplit.pane().getDividerLocation()), 2, "the divider of the new game is where the user put it");
            // moved in the new game, it moves in the first too: the board does not jump between the tabs
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                second.boardSplit.pane().setDividerLocation(450);
                second.boardSplit.userMoved();
            });
            assertEquals(450, (int) onEdt(() -> first.boardSplit.pane().getDividerLocation()), 2);
            assertNotNull(view.listSplit, "the list of the games keeps its divider as well");
        } finally {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove("split.board");
        }
    }

    @Test
    void aLessonSharesTheTrainersBoardAndTheTalk() throws Exception {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        java.util.concurrent.BlockingQueue<String> heard = new java.util.concurrent.LinkedBlockingQueue<>();
        java.util.concurrent.atomic.AtomicReference<cz.openchessdb.source.Lesson.State> shown = new java.util.concurrent.atomic.AtomicReference<>();
        cz.openchessdb.source.Lesson.Listener ear = new cz.openchessdb.source.Lesson.Listener() {
            @Override
            public void began(String code, String room) {
                heard.add("began " + code);
            }

            @Override
            public void state(cz.openchessdb.source.Lesson.State state) {
                shown.set(state);
                heard.add("state " + state.path());
            }

            @Override
            public void chat(String from, String text) {
                heard.add("chat " + from + ": " + text);
            }

            @Override
            public void people(List<cz.openchessdb.source.Lesson.Person> people) {
                heard.add("people " + people.size());
            }

            @Override
            public void waiting(boolean on) {
            }

            @Override
            public void move(int from, List<Integer> path, String uci) {
                heard.add("move " + from + " " + path + " " + uci);
            }

            @Override
            public void asking(boolean on) {
                heard.add("asking " + on);
            }

            @Override
            public void answer(int from, List<Integer> path, String uci) {
                heard.add("answer " + from + " " + path + " " + uci);
            }

            @Override
            public void over(String reason) {
                heard.add("over " + reason);
            }
        };
        java.util.function.Predicate<String> hears = what -> {
            try {
                for (String line = heard.poll(15, java.util.concurrent.TimeUnit.SECONDS); line != null; line = heard.poll(15, java.util.concurrent.TimeUnit.SECONDS)) {
                    if (line.equals(what)) {
                        return true;
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return false;
        };
        try (cz.openchessdb.TrialLessons server = cz.openchessdb.TrialLessons.start()) {
            String service = "http://127.0.0.1:" + server.port() + "/";
            // the address of the service is the user's to set; an empty one, or none, is the service of OpenChessDB
            MainView.setLessonService("http://localhost:8787");
            assertEquals("http://localhost:8787/", MainView.lessonService());
            MainView.setLessonService("  ");
            assertEquals(cz.openchessdb.source.Lesson.SERVICE, MainView.lessonService());
            MainView.setLessonService("nonsense");
            assertEquals(cz.openchessdb.source.Lesson.SERVICE, MainView.lessonService());
            MainView.setLessonService(service);
            assertEquals(service, MainView.lessonService());

            // the window leads a lesson about the game in front
            javax.swing.SwingUtilities.invokeAndWait(() -> view.openGame(0));
            GamePane led = view.game();
            LessonSession leading = onEdt(() -> view.startLesson("Anna"));
            await(() -> onEdt(leading::on), "the lesson is on");
            String code = onEdt(leading::code);
            assertTrue(code.matches("[A-Z2-9]{6}"), code);
            assertEquals(service + "?" + code, leading.link());
            // what the trainer is shown when the lesson began: the link to pass on, and a button that copies it
            javax.swing.JPanel begun = onEdt(leading::begunPanel);
            javax.swing.JTextField shownLink = (javax.swing.JTextField) java.util.Arrays.stream(begun.getComponents())
                    .filter(c -> "lesson.link".equals(c.getName())).findFirst().orElseThrow();
            assertEquals(service + "?" + code, shownLink.getText());
            assertFalse(shownLink.isEditable());
            assertTrue(java.util.Arrays.stream(begun.getComponents()).anyMatch(c -> "lesson.copy".equals(c.getName())));
            // and the link as a QR code, to be read off the screen or copied as a picture
            assertTrue(java.util.Arrays.stream(begun.getComponents()).anyMatch(c -> "lesson.qr".equals(c.getName())));
            assertTrue(java.util.Arrays.stream(begun.getComponents()).anyMatch(c -> "lesson.qr.copy".equals(c.getName())));
            assertEquals(QrCodeTest.read(QrCode.of(service + "?" + code)), service + "?" + code);
            assertNotNull(onEdt(leading::qrPicture));
            // the tab of the lesson has a button that shows link and code again
            java.util.List<java.awt.Component> inTab = new java.util.ArrayList<>(List.of(leading.panel));
            for (int i = 0; i < inTab.size(); i++) {
                if (inTab.get(i) instanceof java.awt.Container box) {
                    inTab.addAll(List.of(box.getComponents()));
                }
            }
            assertTrue(inTab.stream().anyMatch(c -> "lesson.qr.show".equals(c.getName())), "the button of the QR code");
            assertTrue(onEdt(() -> led.gameTabs.indexOfComponent(leading.panel)) >= 0, "a tab beside the notation");
            cz.openchessdb.source.Lesson other = cz.openchessdb.source.Lesson.join(service, code, "Petr", ear);
            assertTrue(hears.test("began " + code));
            assertTrue(hears.test("state []"), "the board as it is when one comes");
            // the others see of the game only what the trainer has been at
            assertFalse(shown.get().pgn().contains("1. e4"), "no move was shown yet: " + shown.get().pgn());
            javax.swing.SwingUtilities.invokeAndWait(view::goForward);
            assertTrue(hears.test("state [0]"), "the trainer's move is seen");
            assertTrue(shown.get().pgn().contains("1. e4"), shown.get().pgn());
            assertFalse(shown.get().pgn().contains("2."), "and nothing after it: " + shown.get().pgn());
            assertTrue(onEdt(() -> led.tree.toPgn()).contains("2."), "which the trainer's game has");
            // unless the trainer lets them see all of it
            assertFalse(onEdt(leading::whole));
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.setWhole(true));
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove("lesson.whole");
            assertTrue(hears.test("state [0]"), "the board again, with the whole game");
            assertTrue(shown.get().pgn().contains("2."), shown.get().pgn());
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "Petr"))), "the people of the lesson");
            javax.swing.SwingUtilities.invokeAndWait(() -> led.gameTabs.setSelectedIndex(0)); // the trainer looks at the notation
            other.say("Dobr\u00fd den");
            await(() -> onEdt(() -> leading.talk().equals("Petr: Dobr\u00fd den\n")), "what was said is in the talk");
            // what another said while the tab of the lesson is not looked at is news: the tab and the badge say so
            await(() -> onEdt(leading::unread) == 1, "one message unseen");
            assertEquals(Sounds.Kind.MESSAGE, Sounds.last, "and it is heard");
            assertTrue(onEdt(() -> led.gameTabs.getTitleAt(led.gameTabs.indexOfComponent(leading.panel))).endsWith("(1)"));
            assertTrue(onEdt(view::lessonBadge).endsWith(": 1"), onEdt(view::lessonBadge));
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.say("V\u00edtejte"));
            assertTrue(hears.test("chat Anna: V\u00edtejte"));
            await(() -> onEdt(() -> leading.talk().endsWith("Anna: V\u00edtejte\n")), "it is in the talk");
            assertEquals(1, onEdt(leading::unread), "what one said oneself is no news");
            javax.swing.SwingUtilities.invokeAndWait(leading::showTab);
            assertEquals(0, onEdt(leading::unread), "looked at");
            assertTrue(onEdt(view::lessonBadge).endsWith(": 2"), "only the people now: " + onEdt(view::lessonBadge));
            // a hand goes up; the trainer gives the word, and a move of the one who has it is played on the trainer's board
            other.hand(true);
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "\u270b Petr"))), "a hand is up");
            // the trainer sees it wherever they are: on the tab of the lesson and in the badge
            assertEquals(1, onEdt(leading::hands));
            assertEquals(Sounds.Kind.HAND, Sounds.last, "the hand is heard");
            await(() -> onEdt(() -> led.gameTabs.getTitleAt(led.gameTabs.indexOfComponent(leading.panel))).endsWith("\u270b1"), "the hand on the tab");
            assertTrue(onEdt(view::lessonBadge).contains("\u270b"), onEdt(view::lessonBadge));
            other.move(List.of(0), "a7a6");
            Thread.sleep(300);
            assertNotEquals("a6", onEdt(() -> led.current.san()), "not without the word");
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.giveWord(other.me()));
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "\u25b6 Petr"))), "the word is given, the hand is down");
            other.move(List.of(), "a7a6");
            Thread.sleep(300);
            assertNotEquals("a6", onEdt(() -> led.current.san()), "not a move of a position the board has left");
            other.move(List.of(0), "a7a6");
            await(() -> onEdt(() -> "a6".equals(led.current.san())), "the move of the one with the word is on the trainer's board");
            assertTrue(hears.test("state [0, " + onEdt(() -> led.current.parent().children().indexOf(led.current)) + "]"), "and everybody sees it");
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.giveWord(0));
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "Petr"))), "the word is taken back");
            // the trainer asks everybody for a move: the answer is beside the name, for the trainer only
            int a6 = onEdt(() -> led.current.parent().children().indexOf(led.current));
            other.answer(List.of(0, a6), "h2h3");
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.ask(true));
            assertTrue(hears.test("asking true"), "everybody is asked");
            other.answer(List.of(0), "h2h3");
            other.answer(List.of(0, a6), "h2h3");
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "\u2714 Petr: h3"))), "the answer, as notation");
            other.answer(List.of(0, a6), "g1f3");
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "\u2714 Petr: Nf3"))), "an answer can be changed");
            assertEquals("Nf3 1\u00d7", onEdt(leading::tally));
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.ask(false));
            assertTrue(hears.test("asking false"));
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "Petr")) && leading.talk().contains("Nf3 1\u00d7")),
                    "the question is over, what was answered stays in the trainer's talk");
            assertEquals("a6", onEdt(() -> led.current.san()), "the board of the lesson did not move for it");
            // a locked lesson lets nobody in; and the trainer sends somebody away
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.lock(true));
            await(() -> onEdt(leading::locked), "locked");
            cz.openchessdb.source.Lesson.join(service, code, "Ota", ear);
            assertTrue(hears.test("over locked"));
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.lock(false));
            await(() -> !onEdt(leading::locked), "open again");
            cz.openchessdb.source.Lesson late = cz.openchessdb.source.Lesson.join(service, code, "Ota", ear);
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "Petr", "Ota"))) && late.me() > 0, "another came");
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.kick(late.me()));
            assertTrue(hears.test("over kicked"));
            await(() -> onEdt(() -> leading.people().equals(List.of("\u2605 Anna", "Petr"))), "and is gone");
            // wherever one is in the program, it shows that a lesson is on
            javax.swing.SwingUtilities.invokeAndWait(leading::showTab);
            assertTrue(onEdt(view::lessonBadge).contains(onEdt(leading::code)) && onEdt(view::lessonBadge).endsWith(" 2"), onEdt(view::lessonBadge));
            // the mark on the tab of its game stays when the tab is moved
            GamePane ready = onEdt(view::newGameTab);
            assertTrue(onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(led))).startsWith("\u25cf "));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.moveTab(led, view.gameTabs().getTabCount() - 1));
            String moved = onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(led)));
            assertTrue(moved.startsWith("\u25cf "), "the tab of the lesson, moved: " + moved);
            // the trainer goes on with another game, made ready in a tab of its own
            javax.swing.SwingUtilities.invokeAndWait(() -> view.showInLesson(ready));
            assertTrue(hears.test("state []"), "the others get the board of that game");
            assertFalse(shown.get().pgn().contains("1. e4"), shown.get().pgn());
            assertTrue(onEdt(() -> leading.pane == ready && ready.gameTabs.indexOfComponent(leading.panel) >= 0
                    && led.gameTabs.indexOfComponent(leading.panel) < 0), "the tab of the lesson is beside its notation now");
            assertTrue(onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(ready))).startsWith("\u25cf "));
            assertFalse(onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(led))).startsWith("\u25cf "));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.showInLesson(led));
            assertTrue(hears.test("state [0, " + a6 + "]") || onEdt(() -> leading.pane == led), "and back");
            assertTrue(onEdt(() -> leading.pane == led));
            // in a multiboard the lesson goes with the trainer from board to board, and the talk with it
            MultiBoard side = onEdt(() -> view.joinTabs(List.of(led, ready)));
            assertNotNull(side);
            // the game of the lesson is among the boards now, and the lesson stayed with it
            GamePane one = onEdt(() -> side.members().get(0)), two = onEdt(() -> side.members().get(1));
            GamePane had = onEdt(() -> leading.pane);
            assertTrue(had != led && (had == one || had == two) && onEdt(() -> had.gameTabs.indexOfComponent(leading.panel)) >= 0,
                    "the lesson went into the multiboard with its game");
            GamePane next = had == one ? two : one;
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(had));
            assertTrue(onEdt(() -> leading.pane == had));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(next));
            assertTrue(onEdt(() -> leading.pane == next && next.gameTabs.indexOfComponent(leading.panel) >= 0), "the board that was clicked");
            assertTrue(hears.test("state []"), "the others get it");
            assertTrue(onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(side))).startsWith("\u25cf "), "the tab of the multiboard is marked");
            // not while everybody is asked for a move
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.ask(true));
            assertTrue(hears.test("asking true"));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(had));
            assertTrue(onEdt(() -> leading.pane == next), "the question keeps its game");
            javax.swing.SwingUtilities.invokeAndWait(() -> leading.ask(false));
            assertTrue(hears.test("asking false"));
            await(() -> !onEdt(leading::asking), "the question is over");
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(next));
            javax.swing.SwingUtilities.invokeAndWait(() -> view.choose(had));
            assertTrue(onEdt(() -> leading.pane == had), "and goes on after it");
            javax.swing.SwingUtilities.invokeAndWait(view::endLesson);
            assertTrue(hears.test("over null"), "ended for the others");
            assertFalse(onEdt(() -> view.gameTabs().getTitleAt(view.gameTabs().indexOfComponent(side))).startsWith("\u25cf "), "no mark when it is over");
            assertNull(view.lesson());
            assertEquals("", onEdt(view::lessonBadge), "the badge goes with the lesson");
            assertTrue(onEdt(() -> had.gameTabs.indexOfComponent(leading.panel)) < 0, "the tab goes with the lesson");

            // the window follows a lesson somebody else leads
            cz.openchessdb.source.Lesson trainer = cz.openchessdb.source.Lesson.lead(service, "Karel", ear);
            heard.clear();
            String second = null;
            for (String line = heard.poll(15, java.util.concurrent.TimeUnit.SECONDS); line != null && second == null; line = heard.poll(15, java.util.concurrent.TimeUnit.SECONDS)) {
                second = line.startsWith("began ") ? line.substring(6) : null;
            }
            assertNotNull(second);
            cz.openchessdb.model.GameTree game = led.tree.copy();
            MoveNode first = game.root().next();
            trainer.show(game, first, true);
            String lessonCode = second;
            int tabs = view.gameTabs().getTabCount();
            LessonSession followingOne = onEdt(() -> view.joinLesson(lessonCode.toLowerCase(), "Eva"));
            GamePane follower = followingOne.pane;
            assertEquals(tabs + 1, view.gameTabs().getTabCount(), "the lesson has a tab of its own");
            await(() -> onEdt(() -> !follower.current.isRoot()), "the trainer's game is on the board");
            assertEquals(first.san(), onEdt(() -> follower.current.san()));
            assertTrue(onEdt(() -> follower.board.isFlipped()), "turned as the trainer has it");
            assertFalse(followingOne.trainer);
            // the trainer goes on: so does the board here
            trainer.show(game, first.next(), true);
            await(() -> onEdt(() -> follower.current.san().equals(first.next().san())), "the next move of the trainer");
            // going through the game alone leaves the trainer; the button leads back
            javax.swing.SwingUtilities.invokeAndWait(follower::goToStart);
            assertFalse(onEdt(followingOne::following));
            assertTrue(onEdt(() -> followingOne.backButton().isVisible()));
            trainer.show(game, first, true);
            Thread.sleep(300);
            assertTrue(onEdt(() -> follower.current.isRoot()), "the board stays where its user went");
            javax.swing.SwingUtilities.invokeAndWait(followingOne::backToTrainer);
            assertEquals(first.san(), onEdt(() -> follower.current.san()));
            assertTrue(onEdt(followingOne::following) && !onEdt(() -> followingOne.backButton().isVisible()));
            // with the word, a move made here goes to the trainer, and the board waits for the trainer's
            assertFalse(onEdt(followingOne::hasWord));
            javax.swing.SwingUtilities.invokeAndWait(() -> followingOne.raiseHand(true));
            await(() -> followingOne.me() > 0, "the service said who is who");
            trainer.word(followingOne.me());
            await(() -> onEdt(followingOne::hasWord), "the word is here");
            heard.clear();
            javax.swing.SwingUtilities.invokeAndWait(() -> follower.playTreeMove("a6"));
            assertTrue(hears.test("move " + followingOne.me() + " [0] a7a6"), "the move goes to the trainer");
            await(() -> onEdt(() -> first.san().equals(follower.current.san()) && followingOne.following()), "the board is the trainer's again");
            // asked for a move, a move made here is an answer for the trainer alone
            trainer.word(0);
            await(() -> !onEdt(followingOne::hasWord), "the word is gone");
            trainer.ask(true);
            await(() -> onEdt(followingOne::asking), "asked");
            heard.clear();
            javax.swing.SwingUtilities.invokeAndWait(() -> follower.playTreeMove("h6"));
            assertTrue(hears.test("answer " + followingOne.me() + " [0] h7h6"), "the answer goes to the trainer");
            await(() -> onEdt(() -> first.san().equals(follower.current.san()) && followingOne.following()), "the board is the trainer's again");
            trainer.ask(false);
            await(() -> !onEdt(followingOne::asking), "the question is over");
            // the trainer ends the lesson: the window hears of it
            trainer.close();
            assertTrue(onEdt(view::lessonBadge).contains(lessonCode), "one who follows sees it too: " + onEdt(view::lessonBadge));
            await(() -> onEdt(() -> view.lesson() == null), "the lesson is over here too");
            assertEquals("", onEdt(view::lessonBadge));
            other.close();
        } finally {
            prefs.remove("lesson.server");
            javax.swing.SwingUtilities.invokeAndWait(view::endLesson);
        }
    }

    @Test
    void anEngineSaysHowEveryBoardOfAMultiboardStands() throws Exception {
        addSecondGame();
        MultiBoard several = view.openMultiboard(new int[] {0, 1});
        GamePane first = several.members().get(0), second = several.members().get(1);
        try {
            assertFalse(several.evaluating());
            assertNull(several.evalOf(first));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                first.goToStart();
                second.goToStart();
                second.goForward(); // Black to move there
                several.startEvaluating(new cz.openchessdb.engine.EngineConfig("fake", "fake", 4, 16), cz.openchessdb.engine.FakeEngine.command());
            });
            assertTrue(several.evaluating() && several.evaluateButton().isSelected());
            // one engine comes to both boards; the fake one gives 30 hundredths to the side to move
            await(() -> onEdt(() -> deep(several.evalOf(first)) && deep(several.evalOf(second))), "both boards have their evaluation");
            EvalBars.Eval white = onEdt(() -> several.evalOf(first)), black = onEdt(() -> several.evalOf(second));
            assertEquals("+0.30", white.text());
            assertEquals("-0.30", black.text(), "from White's side, whoever is to move");
            assertTrue(white.white() > 0.5 && black.white() < 0.5 && white.white() < 0.6, "the bar is a little over the middle: " + white.white());
            // a move on a board: its new position has an evaluation too - at once where another board had it - and the old one is kept
            javax.swing.SwingUtilities.invokeAndWait(first::goForward);
            await(() -> onEdt(() -> deep(several.evalOf(first))), "the engine comes to the new position");
            assertEquals("-0.30", onEdt(() -> several.evalOf(first)).text());
            javax.swing.SwingUtilities.invokeAndWait(first::goBack);
            assertEquals("+0.30", onEdt(() -> several.evalOf(first)).text(), "seen before: at once");
            // a mate needs no engine
            EvalBars.Eval mate = new EvalBars.Eval(null, 3, 12, 0), lost = new EvalBars.Eval(null, -1, 12, 0);
            assertEquals(1.0, mate.white());
            assertEquals(0.0, lost.white());
            assertEquals("#3", mate.text());
            // off: the engine ends and the bars go
            javax.swing.SwingUtilities.invokeAndWait(() -> several.setEvaluating(false));
            assertFalse(several.evaluating() || several.evaluateButton().isSelected());
            assertNull(several.evalOf(first));
        } finally {
            javax.swing.SwingUtilities.invokeAndWait(several::shutdown);
        }
    }

    /** Past the depth at which the fake engine reports a mate. */
    private static boolean deep(EvalBars.Eval eval) {
        return eval != null && eval.depth() >= 6;
    }

    private static <T> T onEdt(java.util.concurrent.Callable<T> what) {
        java.util.concurrent.atomic.AtomicReference<T> got = new java.util.concurrent.atomic.AtomicReference<>();
        try {
            if (javax.swing.SwingUtilities.isEventDispatchThread()) {
                return what.call();
            }
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                try {
                    got.set(what.call());
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return got.get();
    }

    @Test
    void inAMultiboardTheBoardBesideItPlaysOn() throws Exception {
        addSecondGame();
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        boolean goesOn = GamePane.autoplayGoesOn();
        try {
            prefs.putBoolean("autoplay.next", true);
            MultiBoard several = view.openMultiboard(new int[] {0, 1});
            GamePane first = several.members().get(0), second = several.members().get(1);
            first.goToEnd();
            second.goToEnd();
            first.toggleAutoplay();
            while (first.current.next() != null) {
                first.autoplayStep();
            }
            first.autoplayStep();
            assertFalse(first.autoplaying(), "the first board has played its game");
            assertTrue(second.autoplaying() && second.current.isRoot(), "the board beside it plays on, from its first move");
            assertEquals(1, second.gameId, "its own game, not another one of the list");
            while (second.current.next() != null) {
                second.autoplayStep();
            }
            second.autoplayStep();
            assertFalse(second.autoplaying(), "after the last board it is over");
        } finally {
            prefs.putBoolean("autoplay.next", goesOn);
            view.gameTabs().getComponents();
        }
    }

    @Test
    void aGamePlaysByItselfUntilTheUserStepsIn() throws Exception {
        view.openGame(0);
        GamePane pane = view.game();
        int moves = 0;
        for (MoveNode n = pane.tree.root().next(); n != null; n = n.next()) {
            moves++;
        }
        assertTrue(moves > 2);
        pane.toggleAutoplay();
        assertTrue(pane.autoplaying());
        pane.autoplayStep();
        pane.autoplayStep();
        assertSame(pane.tree.root().next().next(), pane.current, "a move with every step");
        assertTrue(pane.autoplaying(), "its own steps do not stop it");
        pane.goBack();
        assertFalse(pane.autoplaying(), "a step of the user does");

        // at the end of the game it stops; started there, it begins anew
        pane.goToEnd();
        pane.toggleAutoplay();
        assertTrue(pane.current.isRoot() && pane.autoplaying());
        for (int i = 0; i < moves; i++) {
            pane.autoplayStep();
        }
        assertTrue(pane.current.next() == null && pane.autoplaying());
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userRoot().node("cz/openchessdb");
        boolean goesOn = GamePane.autoplayGoesOn();
        try {
            prefs.putBoolean("autoplay.next", false);
            pane.autoplayStep();
            assertFalse(pane.autoplaying(), "the end of the game is the end of the playing");

            // unless the next game of the list is to follow
            prefs.putBoolean("autoplay.next", true);
            view.pasteGames("[White \"Next\"]\n[Black \"B\"]\n[Result \"*\"]\n\n1. c4 c5 *\n");
            view.openGame(0);
            pane = view.game();
            pane.goToEnd();
            pane.toggleAutoplay();
            pane.select(pane.tree.root());
            assertFalse(pane.autoplaying());
            pane.goToEnd();
            int before = pane.gameId;
            pane.toggleAutoplay();
            for (MoveNode n = pane.tree.root().next(); n != null; n = n.next()) {
                pane.autoplayStep();
            }
            pane.autoplayStep();
            assertTrue(view.game().gameId != before && view.game().autoplaying(), "the next game, and it plays on");
            assertTrue(view.game().current.isRoot());
            view.game().stopAutoplay();
        } finally {
            prefs.putBoolean("autoplay.next", goesOn);
        }
        assertEquals(GamePane.SPEEDS.length + 3, pane.autoplayMenu().getComponentCount());
    }

    @Test
    void anEngineCommentsTheGame() throws Exception {
        view.openGame(0);
        cz.openchessdb.analysis.Annotator.Line line = cz.openchessdb.analysis.Annotator.mainLine(view.tree());
        int[] seen = {0};
        cz.openchessdb.analysis.Annotator.Result result = MainView.annotations(line,
                cz.openchessdb.engine.FakeEngine.command(), 1, 16, 120, true, true,
                cz.openchessdb.analysis.Annotator.Show.USUAL, (done, of) -> seen[0] = done);
        assertEquals(line.boards().size(), seen[0]);
        assertFalse(view.isDirty());
        view.annotated(result, true);
        assertTrue(view.isDirty(), "the comments are a change to the game");
        // the note at the end follows whatever the engine had to say about the last move
        assertTrue(movetext().contains("Analysis: FakeFish 1.0, 0.12 s per move."), movetext());

        view.removeComments(false);
        assertFalse(movetext().contains("{"), movetext());
        assertFalse(movetext().matches(".*[!?$].*"), movetext());
        view.removeComments(true);
        assertFalse(movetext().contains("("), movetext());
    }

    @Test
    void aPlayersProfileIsMadeAndItsGamesListed() throws Exception {
        Path games = tmp.resolve("profile.tby");
        try (ChessDatabase db = ChessDatabase.create(games)) {
            db.addGame("[White \"Karpov, Anatoly\"]\n[Black \"Kasparov, Garry\"]\n[Result \"0-1\"]\n[Date \"1985.10.15\"]\n\n"
                    + "1. e4 c5 2. Nf3 e6 3. d4 cxd4 4. Nxd4 Nc6 0-1");
            db.addGame("[White \"Kasparov, Garry\"]\n[Black \"Karpov, Anatoly\"]\n[Result \"1-0\"]\n[Date \"1985.10.17\"]\n\n"
                    + "1. d4 Nf6 2. c4 e6 3. Nc3 Bb4 1-0");
            int[] seen = {0, 0};
            PlayerProfileDialog.Outcome outcome = PlayerProfileDialog.make(db, java.util.Set.of("Kasparov, Garry"),
                    cz.openchessdb.analysis.PlayerProfile.Side.BOTH, null, cz.openchessdb.engine.FakeEngine.command(),
                    1, 16, 60, 5, (done, of, game, of2) -> {
                        seen[0] = done;
                        seen[1] = of;
                    }, () -> false);
            assertEquals(2, outcome.mistakes().games());
            assertEquals(16, seen[1], "the positions of both games");
            assertEquals(16, seen[0]);
            assertEquals("FakeFish 1.0", outcome.engine());
            String page = outcome.html(PlayerProfileDialog.screenStyle());
            assertTrue(page.contains("Kasparov, Garry") && page.contains("Frequent mistakes") && page.contains("href=\"games:0,1\""), page);
            Path file = tmp.resolve("profile.html");
            PlayerProfileDialog.write(file, outcome);
            String saved = java.nio.file.Files.readString(file);
            assertTrue(saved.contains("Most frequent opponents"), saved);
            assertFalse(saved.contains("games:"), "a file has no links into the application");
            assertEquals(2, PlayerProfileDialog.make(db, java.util.Set.of("Kasparov, Garry"),
                    cz.openchessdb.analysis.PlayerProfile.Side.BOTH, null, null, 1, 16, 0, 0, null, () -> false).profile().ids().length);
            // an engine that does not start is an error - unless the user had asked for the work to stop
            List<String> none = List.of("no-such-engine-program-xyz");
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> PlayerProfileDialog.make(db, java.util.Set.of("Kasparov, Garry"),
                    cz.openchessdb.analysis.PlayerProfile.Side.BOTH, null, none, 1, 16, 60, 5, null, () -> false));
            assertNull(PlayerProfileDialog.make(db, java.util.Set.of("Kasparov, Garry"),
                    cz.openchessdb.analysis.PlayerProfile.Side.BOTH, null, none, 1, 16, 60, 5, null, () -> true).mistakes());
            Thread.currentThread().interrupt();
            org.junit.jupiter.api.Assertions.assertThrows(InterruptedException.class, () -> PlayerProfileDialog.make(db, java.util.Set.of("Kasparov, Garry"),
                    cz.openchessdb.analysis.PlayerProfile.Side.BOTH, null, null, 1, 16, 0, 0, null, () -> true));
        }
        assertArrayEquals(new int[] {3, 14}, PlayerProfileDialog.ids("games:3,14"));
        // a number in the report lists the games behind it
        view.showGames(new int[] {0, 7});
        assertArrayEquals(new int[] {0}, view.listedGames(), "a game that is not there is left out");
    }

    @Test
    void lettersComeInSeveralSizes() {
        cz.openchessdb.Theme light = cz.openchessdb.Theme.LIGHT;
        try {
            cz.openchessdb.FontSize.apply(cz.openchessdb.FontSize.NORMAL);
            cz.openchessdb.Theme.apply(light);
            int normal = new javax.swing.JLabel("x").getFont().getSize();
            int previous = 0;
            for (cz.openchessdb.FontSize size : cz.openchessdb.FontSize.values()) {
                cz.openchessdb.FontSize.apply(size);
                cz.openchessdb.Theme.apply(light);
                int now = new javax.swing.JLabel("x").getFont().getSize();
                assertTrue(now > previous, size + " is larger than the size before it: " + now + " after " + previous);
                assertEquals(now, new javax.swing.JTable().getFont().getSize(), "lists follow");
                assertFalse(MainView.nameOf(size).isEmpty());
                previous = now;
            }
            assertTrue(previous >= normal * 1.4, "the largest is half as large again: " + previous + " to " + normal);
            MainView large = new MainView(); // a window built at that size
            assertTrue(large.getPreferredSize().height > view.getPreferredSize().height);
            large.removeNotify();
        } finally {
            cz.openchessdb.FontSize.apply(cz.openchessdb.FontSize.NORMAL);
            cz.openchessdb.Theme.apply(light);
            view.themeChanged();
        }
    }

    private void switchToDarkAndBack() throws Exception {
        cz.openchessdb.Theme.apply(cz.openchessdb.Theme.LIGHT);
        view.themeChanged();
        view.openGame(0);
        view.goForward();
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        BufferedImage light = new BufferedImage(1280, 860, BufferedImage.TYPE_INT_RGB);
        view.paint(light.createGraphics());
        try {
            cz.openchessdb.Theme.apply(cz.openchessdb.Theme.DARK);
            view.themeChanged();
            view.validate();
            assertTrue(cz.openchessdb.Theme.isDark());
            assertEquals("e4", view.current().san(), "the game and the place in it stay");
            assertEquals(0, view.gameId());
            assertEquals(java.util.List.of(kibitzer), view.kibitzers().kibitzers(), "the kibitzers stay");
            assertEquals(1, view.games().table().getRowCount());

            BufferedImage dark = new BufferedImage(1280, 860, BufferedImage.TYPE_INT_RGB);
            view.paint(dark.createGraphics());
            // the window's background, the notation and the game list are dark now; the board keeps its colours
            Point notation = javax.swing.SwingUtilities.convertPoint(view.notation(), view.notation().getWidth() - 20, view.notation().getHeight() - 20, view);
            // in the empty part of the list, below its rows: where the list is so low that its rows fill it - large
            // fonts, a small window - there is no such place, and a row may be the selected one, which is no background
            javax.swing.JTable rows = view.games().table();
            int below = rows.getRowCount() * rows.getRowHeight(), free = rows.getHeight() - below;
            Point list = free < 12 ? null : javax.swing.SwingUtilities.convertPoint(rows, 300, below + free / 2, view);
            // in the empty margin left of the board: nothing is drawn there whatever the fonts of the system
            Point margin = new Point(3, javax.swing.SwingUtilities.convertPoint(board, 0, board.getHeight() / 2, view).y);
            for (Point p : new Point[] {margin, notation, list}) {
                if (p == null || p.x >= light.getWidth() || p.y >= light.getHeight()) {
                    continue; // not in the picture
                }
                String where = p + (p == list ? " of the list, " + rows.getHeight() + " high with rows of " + rows.getRowHeight()
                        : p == notation ? " of the notation" : " of the margin") + ", window " + view.getSize();
                assertTrue(brightness(light.getRGB(p.x, p.y)) > 200, "light at " + where + ": " + Integer.toHexString(light.getRGB(p.x, p.y)));
                assertTrue(brightness(dark.getRGB(p.x, p.y)) < 90, "dark at " + where + ": " + Integer.toHexString(dark.getRGB(p.x, p.y)));
            }
            int sq = Math.min(board.getWidth(), board.getHeight()) / 8;
            Point h1 = javax.swing.SwingUtilities.convertPoint(board, center("h1"), view);
            assertEquals(0xF0D9B5, dark.getRGB(h1.x + sq / 2 - 3, h1.y - sq / 2 + 3) & 0xFFFFFF);
            assertTrue(brightness(cz.openchessdb.Theme.comment().getRGB()) > brightness(0x1E7A46), "text colours are lighter on dark");
        } finally {
            cz.openchessdb.Theme.apply(cz.openchessdb.Theme.LIGHT);
            view.themeChanged();
        }
    }

    private static int brightness(int rgb) {
        return ((rgb >> 16 & 0xFF) + (rgb >> 8 & 0xFF) + (rgb & 0xFF)) / 3;
    }

    @Test
    void gamesAreExportedToPgn() throws Exception {
        view.pasteGames("[White \"Anand, V\"]\n[Black \"Topalov, V\"]\n[Result \"1-0\"]\n\n1. d4 {a comment} d5 (1... Nf6 2. c4) 1-0\n");
        DatabaseTab tab = view.activeTab();
        assertEquals(2, view.gamesToExport(tab).length, "without a selection, everything listed");
        Path all = tmp.resolve("all.pgn");
        java.util.List<Integer> progress = new java.util.ArrayList<>();
        MainView.writePgn(tab, view.gamesToExport(tab), all, true, true, progress::add);
        assertEquals(java.util.List.of(2), progress);
        String text = java.nio.file.Files.readString(all);
        assertTrue(text.contains("[White \"Karpov, Anatoly\"]") && text.contains("1. d4 {a comment} 1... d5 (1... Nf6 2. c4) 1-0"), text);

        // the bare moves, or the moves with the comments or the variations only
        int[] anand = {view.gamesToExport(tab)[1]};
        Path part = tmp.resolve("part.pgn");
        MainView.writePgn(tab, anand, part, false, false, n -> {});
        text = java.nio.file.Files.readString(part);
        assertTrue(text.contains("[White \"Anand, V\"]") && text.contains("1. d4 d5 1-0"), text);
        MainView.writePgn(tab, anand, part, true, false, n -> {});
        text = java.nio.file.Files.readString(part);
        assertTrue(text.contains("{a comment}") && !text.contains("Nf6"), text);
        MainView.writePgn(tab, anand, part, false, true, n -> {});
        text = java.nio.file.Files.readString(part);
        assertTrue(!text.contains("{") && text.contains("(1... Nf6 2. c4)"), text);

        view.games().filterField().setText("anand");
        view.games().filterField().postActionEvent();
        assertEquals(1, view.gamesToExport(tab).length, "only what the search lists");
        view.games().filterField().setText("");
        view.games().filterField().postActionEvent();
        view.games().table().setRowSelectionInterval(0, 0);
        assertArrayEquals(new int[] {0}, view.gamesToExport(tab), "the selection, if there is one");

        // the list's right-click menu offers the export, after copy and paste
        javax.swing.JPopupMenu menu = view.games().menu();
        assertEquals("Export to PGN\u2026", ((javax.swing.JMenuItem) menu.getComponent(menu.getComponentCount() - 9)).getText());
        assertEquals("Print…", ((javax.swing.JMenuItem) menu.getComponent(menu.getComponentCount() - 8)).getText());
        assertEquals("Player profile…", ((javax.swing.JMenuItem) menu.getComponent(menu.getComponentCount() - 7)).getText());

        // the file choosers of import and export show PGN files, in any case of the extension
        assertTrue(MainView.PGN_FILES.accept(all.toFile()));
        assertTrue(MainView.PGN_FILES.accept(new java.io.File("LIGA 2024.PGN")));
        assertTrue(MainView.PGN_FILES.accept(tmp.toFile()), "folders, to walk through them");
        assertFalse(MainView.PGN_FILES.accept(new java.io.File("notes.txt")));
        assertEquals("PGN files (*.pgn)", MainView.PGN_FILES.getDescription());

        // what was exported can be imported again
        Path copy = tmp.resolve("copy.tby");
        try (ChessDatabase db = ChessDatabase.create(copy)) {
            assertEquals(2, db.importPgn(all).imported());
            assertEquals(tab.db.game(1).pgn(), db.game(1).pgn());
        }
    }

    @Test
    void clickingACommentAsksToEditIt() throws Exception {
        cz.openchessdb.model.GameTree tree = cz.openchessdb.model.GameTree.of(
                view.activeTab().db.game(view.activeTab().db.addGame("[White \"A\"]\n[Black \"B\"]\n\n1. e4 e5 {A solid reply.} 2. Nf3 *")));
        NotationPane pane = new NotationPane();
        pane.setSize(500, 300);
        MoveNode[] selected = new MoveNode[1], commented = new MoveNode[1];
        pane.setListener(new NotationPane.Listener() {
            @Override
            public void moveSelected(MoveNode node) {
                selected[0] = node;
            }

            @Override
            public void menuRequested(MoveNode node, java.awt.Component on, int x, int y) {}

            @Override
            public void commentClicked(MoveNode node) {
                commented[0] = node;
            }
        });
        MoveNode e5 = tree.root().next().next();
        java.awt.Rectangle[] bounds = new java.awt.Rectangle[2];
        // on the event thread, as in the application: laid out from here, the text would be laid out by two threads at once
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            pane.showGame(tree, tree.root());
            bounds[0] = pane.commentBounds(e5);
            bounds[1] = pane.commentBounds(tree.root().next());
            if (bounds[0] != null) {
                pane.dispatchEvent(new java.awt.event.MouseEvent(pane, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0,
                        bounds[0].x + 1, bounds[0].y + bounds[0].height / 2, 1, false, java.awt.event.MouseEvent.BUTTON1));
            }
        });
        org.junit.jupiter.api.Assertions.assertNotNull(bounds[0]);
        assertNull(bounds[1], "1. e4 has no comment");
        assertEquals(e5, commented[0]);
        assertEquals(e5, selected[0], "the commented move becomes the current one");
    }

    @Test
    void movesAreShownInTheNotationOfTheLanguage() throws Exception {
        assertEquals("Nf3", cz.openchessdb.Texts.san("Nf3"));
        cz.openchessdb.Texts.setLanguage(java.util.Locale.forLanguageTag("cs"));
        try {
            assertEquals("Jf3", cz.openchessdb.Texts.san("Nf3"));
            assertEquals("Dxd8+", cz.openchessdb.Texts.san("Qxd8+"));
            assertEquals("Vae1", cz.openchessdb.Texts.san("Rae1"));
            assertEquals("Sb5", cz.openchessdb.Texts.san("Bb5"));
            assertEquals("Kh1", cz.openchessdb.Texts.san("Kh1"));
            assertEquals("bxa8=D#", cz.openchessdb.Texts.san("bxa8=Q#"));
            assertEquals("O-O-O", cz.openchessdb.Texts.san("O-O-O"));
            assertEquals("1. e4 e5 2. Jf3 Jc6 3. Sb5", KibitzerPanel.san(cz.openchessdb.db.chess.Board.start(),
                    java.util.List.of("e2e4", "e7e5", "g1f3", "b8c6", "f1b5"), 20));
            NotationPane pane = new NotationPane();
            cz.openchessdb.model.GameTree tree = cz.openchessdb.model.GameTree.of(view.activeTab().db.game(0));
            pane.showGame(tree, tree.root());
            assertTrue(pane.getText().contains("2. Jf3 e6") && pane.getText().contains("4. Jxd4 Jc6"), pane.getText());
            assertTrue(tree.toPgn().contains("2. Nf3 e6"), "a saved game keeps the notation of PGN");
        } finally {
            cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
        }
    }

    @Test
    void theHeaderSaysWhetherTheGameIsSaved() throws Exception {
        assertEquals(MainView.SaveState.NEW, view.saveState());
        assertEquals("New game", view.saveStateText());
        javax.swing.SwingUtilities.invokeAndWait(() -> drag("e2", "e4"));
        assertEquals(MainView.SaveState.NEVER_SAVED, view.saveState());
        assertEquals("Not saved yet", view.saveStateText());
        assertTrue(view.saveGame());
        assertEquals(MainView.SaveState.SAVED, view.saveState());
        assertEquals("Saved \u2013 games.tby, game 2", view.saveStateText());
        javax.swing.SwingUtilities.invokeAndWait(() -> drag("e7", "e5"));
        assertEquals(MainView.SaveState.UNSAVED_CHANGES, view.saveState());
        assertEquals("Unsaved changes", view.saveStateText());
        assertTrue(view.saveGame());
        assertEquals(MainView.SaveState.SAVED, view.saveState());
        assertEquals("Saved \u2013 games.tby, game 2", view.saveStateText(), "a game keeps its number when its moves change");

        view.openGame(0);
        assertEquals("Saved \u2013 games.tby, game 1", view.saveStateText());
        view.goForward();
        assertEquals(MainView.SaveState.SAVED, view.saveState(), "replaying is no change");
    }

    @Test
    void aDatabaseIsDeletedFromTheDiskWithItsFolder() throws Exception {
        DatabaseTab tab = view.activeTab();
        java.nio.file.Path path = tab.path();
        assertTrue(java.nio.file.Files.isDirectory(path));
        view.openGame(0);
        view.deleteDatabase(tab);
        assertFalse(java.nio.file.Files.exists(path));
        assertNull(view.activeTab());
        assertEquals(-1, view.gameId(), "its game is on the board no more");
        assertTrue(view.statusText().contains(path.toString()), view.statusText());
        assertTrue(java.nio.file.Files.isDirectory(path.getParent()), "the folder it was in stays");
    }

    @Test
    void aDatabaseThatWasOpenLatelyIsOpenedAgainFromTheMenu() throws Exception {
        try {
            java.nio.file.Path path = view.activeTab().path().toAbsolutePath().normalize();
            assertEquals(path, RecentDatabases.list().get(0), "the one opened last is first");
            javax.swing.JPopupMenu menu = onEdt(view::recentMenu);
            assertFalse(((javax.swing.JMenuItem) menu.getComponent(0)).isEnabled(), "it is open: nothing to offer");
            javax.swing.SwingUtilities.invokeAndWait(view::closeActiveDatabase);
            assertNull(view.activeTab());
            javax.swing.JMenuItem item = (javax.swing.JMenuItem) onEdt(view::recentMenu).getComponent(0);
            assertEquals(path.getFileName().toString(), item.getText());
            javax.swing.SwingUtilities.invokeAndWait(item::doClick);
            assertEquals(path, view.activeTab().path().toAbsolutePath().normalize());
            // never more than ten, the latest first
            for (int i = 0; i < 12; i++) {
                RecentDatabases.add(path.resolveSibling("other" + i + ".tby"));
            }
            assertEquals(RecentDatabases.MOST, RecentDatabases.list().size());
            assertEquals(path.resolveSibling("other11.tby"), RecentDatabases.list().get(0));
        } finally {
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").remove("recentDatabases");
        }
    }

    @Test
    void theMenuOfTheListSaysTheKeysOfTheNextAndThePreviousGame() {
        javax.swing.JPopupMenu menu = view.games().menu();
        javax.swing.JMenuItem next = java.util.Arrays.stream(menu.getComponents()).filter(c -> c instanceof javax.swing.JMenuItem)
                .map(c -> (javax.swing.JMenuItem) c).filter(i -> "Next game".equals(i.getText())).findFirst().orElseThrow();
        assertEquals(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F10, 0), next.getAccelerator());
    }

    @Test
    void gamesAreCleanedOfWhatOtherProgramsPutIntoThem() throws Exception {
        String loaded = "[Event \"Rated blitz\"]\n[White \"A\"]\n[Black \"B\"]\n[Result \"1-0\"]\n[WhiteElo \"2000\"]\n[TimeControl \"180+2\"]\n"
                + "[Link \"https://example.org/1\"]\n\n1. e4 {[%clk 0:03:00] [%eval 0.3] best by test} e5 $1 {[%clk 0:02:58] [%cal Ge5e4]} "
                + "(1... c5 {sharp}) 2. Nf3 {[%emt 0:00:03]} 1-0\n";
        assertEquals(2, view.pasteGames(loaded + "\n[White \"C\"]\n[Black \"D\"]\n[Result \"*\"]\n\n1. d4 d5 *\n").imported());
        DatabaseTab tab = view.activeTab();
        int count = tab.db.gameCount();
        int[] ids = {count - 2, count - 1};

        // clock times and evaluations only: the words, the arrow, the variation and the symbol stay
        int[] done = MainView.clean(tab, ids, new cz.openchessdb.model.GameTree.Cleaning(true, true, false, false, false, false), n -> true);
        assertArrayEquals(new int[] {1, 0}, done, "a game with nothing of it is not written anew");
        String pgn = tab.db.game(ids[0]).pgn();
        assertFalse(pgn.contains("%clk") || pgn.contains("%emt") || pgn.contains("%eval"), pgn);
        assertTrue(pgn.contains("best by test") && pgn.contains("[%cal Ge5e4]") && pgn.contains("c5") && pgn.contains("e5!")
                && pgn.contains("TimeControl"), pgn);

        // all of it: the bare moves under the usual tags
        done = MainView.clean(tab, ids, new cz.openchessdb.model.GameTree.Cleaning(true, true, true, true, true, true), n -> true);
        assertArrayEquals(new int[] {1, 0}, done);
        pgn = tab.db.game(ids[0]).pgn();
        assertFalse(pgn.contains("{") || pgn.contains("(") || pgn.contains("!") || pgn.contains("TimeControl") || pgn.contains("Link"), pgn);
        assertTrue(pgn.contains("1. e4 e5 2. Nf3 1-0") && pgn.contains("[WhiteElo \"2000\"]") && pgn.contains("[Event \"Rated blitz\"]"), pgn);
        assertArrayEquals(new int[] {0, 0}, MainView.clean(tab, ids, new cz.openchessdb.model.GameTree.Cleaning(true, true, true, true, true, true), n -> true));

        // comments go and the clock times stay, if that is what is asked for
        int id = count;
        assertEquals(1, view.pasteGames("[White \"E\"]\n[Black \"F\"]\n[Result \"*\"]\n\n1. e4 {[%clk 0:03:00] fine} *\n").imported());
        MainView.clean(tab, new int[] {id}, new cz.openchessdb.model.GameTree.Cleaning(false, false, true, false, false, false), n -> true);
        pgn = tab.db.game(id).pgn();
        assertTrue(pgn.contains("{[%clk 0:03:00]}") && !pgn.contains("fine"), pgn);

        javax.swing.JPopupMenu menu = view.games().menu();
        assertTrue(java.util.Arrays.stream(menu.getComponents()).anyMatch(c -> c instanceof javax.swing.JMenuItem item
                && "Clean games\u2026".equals(item.getText())), "the menu of the list offers it");
    }

    @Test
    void gamesAreDeletedOneAfterAnotherFromTheList() throws Exception {
        String pgn = "";
        for (int i = 0; i < 5; i++) {
            pgn += "[White \"Player " + i + "\"]\n[Black \"B\"]\n\n1. e4 e5 *\n\n";
        }
        assertEquals(5, view.pasteGames(pgn).imported());
        DatabaseTab tab = view.activeTab();
        javax.swing.JTable table = view.games().table();
        assertEquals(6, table.getRowCount());

        view.openGame(2);
        view.deleteGames(tab, new int[] {2}); // the game in the editor
        assertEquals(-1, view.gameId(), "the editor starts a new game");
        assertEquals(6, table.getRowCount(), "a deleted game stays in the list, crossed out");
        assertEquals(5, view.games().listedGames().length, "but is not one of the games of the list");
        assertEquals("5 games", view.games().countText());
        table.setRowSelectionInterval(1, 3);
        assertArrayEquals(new int[] {1, 3}, view.gamesToExport(tab), "nor of a selection that is exported");
        table.setRowSelectionInterval(2, 2);
        assertEquals(0, view.gamesToExport(tab).length, "a selection of deleted games only is one of no games, not of all");
        assertEquals("", view.selectionAsPgn(), "and nothing to copy");
        view.openGame(1);
        view.nextGame();
        assertEquals(3, view.gameId(), "going through the list passes over it");
        table.clearSelection();
        java.awt.Font crossed = table.prepareRenderer(table.getCellRenderer(2, 1), 2, 1).getFont();
        assertEquals(java.awt.font.TextAttribute.STRIKETHROUGH_ON, crossed.getAttributes().get(java.awt.font.TextAttribute.STRIKETHROUGH));
        assertNull(table.prepareRenderer(table.getCellRenderer(1, 1), 1, 1).getFont().getAttributes()
                .get(java.awt.font.TextAttribute.STRIKETHROUGH));

        // and then further games, straight from the list, without opening them
        table.setRowSelectionInterval(0, 0);
        view.deleteGames(tab, view.games().selectedGames());
        assertEquals(4, view.games().listedGames().length);
        table.setRowSelectionInterval(3, 4);
        view.deleteGames(tab, view.games().selectedGames());
        assertEquals(6, table.getRowCount());
        assertArrayEquals(new int[] {1, 5}, view.games().listedGames());
        assertEquals("Player 0", table.getValueAt(1, 1));
        assertEquals("Player 4", table.getValueAt(5, 1));
        assertEquals(2, tab.db.gameCount());

        javax.swing.JPopupMenu menu = view.games().menu();
        assertEquals("Delete\u2026", ((javax.swing.JMenuItem) menu.getComponent(menu.getComponentCount() - 2)).getText());

        // the deleted games are only marked: they can be listed, and brought back from the list
        view.showDeleted();
        assertEquals(4, table.getRowCount());
        assertEquals("Player 1", table.getValueAt(1, 1));
        table.setRowSelectionInterval(1, 2);
        view.restoreGames();
        assertEquals(4, tab.db.gameCount());
        assertEquals(6, table.getRowCount(), "the list shows the games of the database again");
        assertEquals(4, view.games().listedGames().length);
        assertEquals("Player 1", table.getValueAt(2, 1));
        assertTrue(view.statusText().contains("restored: 2"), view.statusText());

        // compacting takes the two that are still deleted out for good; the game in the editor is found under its new number
        view.openGame(5);
        assertEquals("Player 4", view.tree().tags().get("White"));
        java.nio.file.Path path = tab.path();
        view.closeDatabase();
        cz.openchessdb.db.ChessDatabase.Compacted compacted = cz.openchessdb.db.ChessDatabase.compact(path,
                new cz.openchessdb.db.ChessDatabase.CompactListener() {});
        view.compacted(path, compacted, 5);
        assertEquals(4, view.activeTab().db.gameCount());
        assertTrue(view.activeTab().db.deletedGames().isEmpty());
        assertEquals(3, view.gameId());
        assertEquals("Player 4", view.tree().tags().get("White"));
        assertTrue(view.statusText().contains("2 deleted games removed"), view.statusText());
        assertEquals("deleteGames", table.getInputMap().get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_DELETE, 0)));
    }

    @Test
    void aboutNamesTheCopyrightHolder() {
        java.util.List<String> texts = new java.util.ArrayList<>();
        collectLabels(AboutDialog.content(), texts);
        assertTrue(texts.contains("OpenChessDB"), texts.toString());
        assertTrue(texts.contains("Copyright \u00a9 2026 Martin Sobek (masodj@centrum.cz)"), texts.toString());
    }

    private static void collectLabels(java.awt.Container in, java.util.List<String> texts) {
        for (java.awt.Component c : in.getComponents()) {
            if (c instanceof javax.swing.JLabel label && label.getText() != null) {
                texts.add(label.getText());
            } else if (c instanceof java.awt.Container inner) {
                collectLabels(inner, texts);
            }
        }
    }

    @Test
    void engineSettings() {
        assertEquals("Give the engine a name.", EngineDialog.problem(" ", "x"));
        assertTrue(EngineDialog.problem("Stockfish", "/no/such/program").contains("not a program"));
        String java = ProcessHandle.current().info().command().orElse(null);
        if (java != null) {
            assertNull(EngineDialog.problem("Java", java));
            org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> EngineDialog.probe("/no/such/program"));
        }
        assertTrue(EngineDialog.describe(new cz.openchessdb.engine.EngineConfig("Stockfish 17", "/opt/sf", 4, 256))
                .startsWith("Stockfish 17   ·   threads 4, hash 256 MB"));

        // the tablebases: every folder given has to be there
        if (java != null) {
            String here = tmp.toString(), between = System.getProperty("path.separator");
            assertNull(EngineDialog.problem("Java", java, ""));
            assertNull(EngineDialog.problem("Java", java, here + between + " " + here));
            assertEquals("There is no folder " + here + "x.", EngineDialog.problem("Java", java, here + between + here + "x"));
        }
        assertEquals(List.of("SyzygyProbeDepth = 4", "Clear Hash"), EngineDialog.lines("SyzygyProbeDepth = 4\r\n\n  Clear Hash  \n"));
    }

    @Test
    void aKibitzerTellsItsEngineTheTablebasesAndShowsWhatItAnswered() throws Exception {
        view.openGame(0);
        KibitzerPanel kibitzer = view.kibitzers().add(new cz.openchessdb.engine.EngineConfig("Fake", "no-such-engine-program-xyz",
                1, 16, tmp.toString(), false, List.of("Nonsense = <1>")));
        try {
            kibitzer.startEngine(cz.openchessdb.engine.FakeEngine.command());
            await(() -> kibitzer.text().startsWith("+0.30   1. Na3 "), "analysis of the start position");
            List<String>[] said = new List[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> said[0] = kibitzer.said());
            assertTrue(said[0].contains("Found 0 tablebase files in " + tmp), said[0].toString());
            assertTrue(said[0].contains("fifty-move rule false"), said[0].toString());
            assertTrue(said[0].contains("No such option: Nonsense"), said[0].toString());
            String[] tip = new String[1];
            javax.swing.SwingUtilities.invokeAndWait(() -> tip[0] = kibitzer.about());
            assertTrue(tip[0].startsWith("<html>FakeFish 1.0") && tip[0].contains("<br>No such option: Nonsense"), tip[0]);
        } finally {
            view.shutdown();
        }
    }

    @Test
    void kibitzerReportsAnEngineThatCannotStart() throws Exception {
        KibitzerPanel kibitzer = view.kibitzers().add(FAKE);
        kibitzer.startEngine(java.util.List.of("no-such-engine-program-xyz"));
        await(() -> kibitzer.infoText().startsWith("The engine could not be started"), "the failure message");
        assertFalse(kibitzer.isRunning());
    }

    @Test
    void engineLinesAsNotation() {
        cz.openchessdb.db.chess.Board start = cz.openchessdb.db.chess.Board.start();
        java.util.List<String> pv = java.util.List.of("e2e4", "e7e5", "g1f3", "b8c6", "f1b5", "a7a6", "b5c6", "d7c6", "e1g1");
        assertEquals("1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Bxc6 dxc6 5. O-O", KibitzerPanel.san(start, pv, 20));
        assertEquals("1. e4 e5 2. Nf3", KibitzerPanel.san(start, pv, 3));
        assertEquals("1. e4", KibitzerPanel.san(start, java.util.List.of("e2e4", "e2e4"), 20), "stops at a move that is not legal");
        cz.openchessdb.db.chess.Board black = cz.openchessdb.db.chess.Board.fromFen(
                "8/5k2/8/8/8/8/p7/7K b - - 0 61");
        assertEquals("61... a1=Q+ 62. Kh2", KibitzerPanel.san(black, java.util.List.of("a2a1q", "h1h2"), 20));

        java.util.List<String> none = java.util.List.of("e2e4");
        assertEquals("+0.35", KibitzerPanel.score(new cz.openchessdb.engine.EngineLine(1, 20, 35, null, none, 0, 0), true));
        assertEquals("-0.35", KibitzerPanel.score(new cz.openchessdb.engine.EngineLine(1, 20, 35, null, none, 0, 0), false));
        assertEquals("+12.00", KibitzerPanel.score(new cz.openchessdb.engine.EngineLine(1, 20, -1200, null, none, 0, 0), false));
        assertEquals("#3", KibitzerPanel.score(new cz.openchessdb.engine.EngineLine(1, 20, null, 3, none, 0, 0), true));
        assertEquals("#-3", KibitzerPanel.score(new cz.openchessdb.engine.EngineLine(1, 20, null, 3, none, 0, 0), false));
    }

    @Test
    void flippingTheBoardShowsItFromBlacksSide() {
        assertFalse(board.isFlipped());
        Point a1 = center("a1");
        view.flipBoard();
        assertTrue(board.isFlipped());
        assertEquals(a1, center("h8"), "h8 is now where a1 was: bottom left");
        drag("e2", "e4"); // moves are still entered on the squares the user sees
        assertEquals("e4", view.current().san());
        view.flipBoard();
        assertFalse(board.isFlipped());
        assertEquals("e4", view.current().san(), "flipping does not touch the game");
    }

    @Test
    void theWholeWindowSpeaksCzechWhenAsked() throws Exception {
        view.closeDatabase();
        cz.openchessdb.Texts.setLanguage(java.util.Locale.forLanguageTag("cs"));
        try {
            MainView czech = new MainView();
            String[] title = {""};
            czech.onTitle(t -> title[0] = t);
            assertTrue(title[0].contains("žádná databáze") && title[0].contains("nová partie"), title[0]);
            assertEquals("Motor je vypnutý", czech.kibitzers().add(FAKE).infoText());
            assertEquals("Domů", ((javax.swing.JTabbedPane) czech.getComponent(0)).getTitleAt(0));
            assertEquals("Komentování", ((javax.swing.JTabbedPane) czech.getComponent(0)).getTitleAt(1));

            czech.openDatabase(dir);
            assertEquals("Bílý", czech.games().table().getColumnName(1));
            assertEquals("Turnaj", czech.games().table().getColumnName(7));
            czech.addNotify();
            czech.setSize(1280, 860);
            czech.validate();
            assertTrue(title[0].contains("games.tby"), title[0]);
            czech.openGame(0);
            assertTrue(title[0].endsWith("partie 1"), title[0]);
            assertEquals("Datum musí vypadat jako 2024.05.17, 2024.05.?? nebo 2024.", GameDataDialog.problem("17.5.2024", "", "", ""));
            PositionEditor editor = new PositionEditor(czech.current().board());
            editor.clear();
            assertEquals("Každá strana musí mít právě jednoho krále.", editor.problem());
            assertEquals("Zrušit", javax.swing.UIManager.get("OptionPane.cancelButtonText"));
            czech.closeDatabase();
            czech.removeNotify();
        } finally {
            cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
        }
        assertEquals("Cancel", javax.swing.UIManager.get("OptionPane.cancelButtonText"));
    }

    @Test
    void gameListMovesIntoAWindowOfItsOwnAndBack() throws Exception {
        Path other = tmp.resolve("other.tby");
        ChessDatabase.create(other).close();
        view.openDatabase(other);
        assertTrue(view.select(dir));

        assertTrue(view.detach(dir));
        assertTrue(view.isDetached(dir));
        assertEquals(1, view.databaseTabs().getTabCount());
        assertEquals("other.tby", view.databaseTabs().getTitleAt(0));
        assertEquals(dir, view.databasePath(), "the database in the window that came to the front is the one worked with");
        assertEquals(java.util.List.of(dir, other), view.databasePaths());
        view.openGame(0);
        assertEquals(0, view.gameId(), "a game from the list in the window opens on the board");

        assertTrue(view.select(other));
        assertEquals(other, view.databasePath());
        assertTrue(view.detach(other));
        assertEquals(0, view.databaseTabs().getTabCount());
        assertEquals(other, view.databasePath());

        assertTrue(view.attach(dir));
        assertFalse(view.isDetached(dir));
        assertEquals(1, view.databaseTabs().getTabCount());
        assertEquals(dir, view.databasePath(), "a list that came back has its tab chosen");
        assertTrue(view.attach(other));
        assertEquals("other.tby", view.databaseTabs().getTitleAt(1), "the tabs keep the order the databases were opened in");

        assertTrue(view.detach(other));
        view.closeDatabase();
        assertEquals(0, view.databaseTabs().getTabCount());
        assertNull(view.databasePath());
    }

    @Test
    void gamesAreCopiedBetweenDatabasesInTabs() throws Exception {
        Path other = tmp.resolve("other.tby");
        ChessDatabase.create(other).close();
        String[] title = {""};
        view.onTitle(t -> title[0] = t);
        view.openGame(0);
        view.openDatabase(other);
        assertEquals(2, view.databaseTabs().getTabCount());
        assertEquals("other.tby", view.databaseTabs().getTitleAt(1));
        assertEquals(other, view.databasePath(), "a newly opened database comes to the front");
        assertEquals(0, view.gameId(), "the game in the editor stays");
        assertTrue(title[0].contains("games.tby"), "the title names the database of the game: " + title[0]);
        assertEquals(0, view.games().table().getRowCount());

        view.openDatabase(dir);
        assertEquals(2, view.databaseTabs().getTabCount(), "an open database is not opened twice");
        assertEquals(dir, view.databasePath());
        view.games().table().setRowSelectionInterval(0, 0);
        String pgn = view.selectionAsPgn();
        assertTrue(pgn.contains("[White \"Karpov, Anatoly\"]") && pgn.contains("4. Nxd4 Nc6 0-1"), pgn);

        assertTrue(view.select(other));
        assertEquals(2, view.pasteGames(pgn + pgn).imported());
        assertEquals(2, view.games().table().getRowCount());
        assertEquals("Kasparov, Garry", view.games().table().getValueAt(1, 3));
        view.games().table().clearSelection();
        assertTrue(view.selectionAsPgn().contains("Karpov"), "without a selection the game in the editor is copied");

        assertTrue(view.saveGame(), "a game from the first database is saved back there, whichever tab is chosen");
        assertEquals(0, view.gameId());
        assertEquals(dir, view.gameDatabasePath());
        assertEquals(java.util.List.of(dir, other), view.databasePaths());

        view.closeDatabase();
        assertEquals(0, view.databaseTabs().getTabCount());
        assertNull(view.databasePath());
        assertEquals(-1, view.gameId(), "the game went with its database");
        try (ChessDatabase first = ChessDatabase.open(dir); ChessDatabase second = ChessDatabase.open(other)) {
            assertEquals(1, first.gameCount());
            assertEquals(2, second.gameCount());
            assertEquals(first.game(0).pgn(), second.game(1).pgn());
        }
    }

    @Test
    void aSearchMayStayWithinTheGamesFoundBefore() throws Exception {
        view.closeDatabase();
        int kasparov, anand;
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            kasparov = db.addGame("[Event \"Linares\"]\n[Date \"1993.03.09\"]\n[White \"Kasparov, Garry\"]\n[Black \"Karpov, Anatoly\"]\n"
                    + "[Result \"1-0\"]\n\n1. d4 Nf6 2. c4 g6 1-0");
            anand = db.addGame("[Event \"Tilburg\"]\n[Date \"1991.10.??\"]\n[White \"Anand, Viswanathan\"]\n[Black \"Kasparov, Garry\"]\n"
                    + "[Result \"1/2-1/2\"]\n\n1. e4 c5 2. Nf3 d6 3. d4 1/2-1/2");
        }
        view.openDatabase(dir);
        GameListPanel list = view.games();
        javax.swing.JTable table = list.table();
        int all = table.getRowCount();
        GameSearchDialog.Form form = new GameSearchDialog.Form(view.current().board());
        assertFalse(form.within.isSelected(), "asked for each time");

        // moves first: both games have d4; then, within them, a player - which is no search through the moves
        form.played.setText("d4");
        view.searchGames(form.get());
        int withD4 = table.getRowCount();
        assertTrue(java.util.Arrays.stream(list.listedGames()).anyMatch(id -> id == kasparov)
                && java.util.Arrays.stream(list.listedGames()).anyMatch(id -> id == anand));
        form.set(GameSearch.NONE);
        form.white.setText("anand");
        view.searchGames(form.get(), true);
        assertArrayEquals(new int[] {anand}, list.listedGames());
        assertTrue(list.filterActive());
        // with no condition at all the list still stays within those games, and says that it is narrowed
        view.searchGames(GameSearch.NONE, true);
        assertArrayEquals(new int[] {anand}, list.listedGames());
        assertTrue(list.filterActive(), "the games are not all games");
        // within that game, moves again: g6 was played in the other game only
        form.set(GameSearch.NONE);
        form.played.setText("g6");
        view.searchGames(form.get(), true);
        assertEquals(0, table.getRowCount(), "the game with g6 was not among those found");
        // nothing found is nothing to search in
        form.played.setText("e4");
        view.searchGames(form.get(), true);
        assertEquals(0, table.getRowCount());
        // without it the search looks at all games again
        form.played.setText("g6");
        view.searchGames(form.get());
        assertTrue(java.util.Arrays.stream(list.listedGames()).anyMatch(id -> id == kasparov));

        // the quick filter and a reload keep to the games the search stayed within
        form.set(GameSearch.NONE);
        form.event.setText("tilburg");
        view.searchGames(form.get());
        assertArrayEquals(new int[] {anand}, list.listedGames());
        form.set(GameSearch.NONE);
        form.black.setText("kasparov");
        view.searchGames(form.get(), true);
        assertArrayEquals(new int[] {anand}, list.listedGames());
        list.filterField().setText("karpov");
        list.filterField().postActionEvent();
        assertEquals(0, table.getRowCount(), "Karpov's game with Kasparov as Black is not one of them");
        list.filterField().setText("");
        list.filterField().postActionEvent();
        assertArrayEquals(new int[] {anand}, list.listedGames());
        form.set(GameSearch.NONE);
        form.black.setText("karpov");
        view.searchGames(form.get(), true);
        assertEquals(0, table.getRowCount());
        view.searchGames(form.get());
        assertArrayEquals(new int[] {kasparov}, list.listedGames());

        // all games again
        view.searchGames(GameSearch.NONE);
        assertEquals(all, table.getRowCount());
        view.searchGames(GameSearch.NONE, true);
        assertEquals(all, table.getRowCount(), "within all games is all games");
    }

    @Test
    void searchDialogCombinesAllKindsOfConditions() throws Exception {
        view.closeDatabase();
        try (ChessDatabase db = ChessDatabase.open(dir)) {
            db.addGame("[Event \"Linares\"]\n[Site \"Linares ESP\"]\n[Date \"1993.03.09\"]\n[Round \"10\"]\n"
                    + "[White \"Kasparov, Garry\"]\n[Black \"Karpov, Anatoly\"]\n[Result \"1-0\"]\n"
                    + "[WhiteElo \"2805\"]\n[BlackElo \"2725\"]\n[ECO \"E86\"]\n\n1. d4 Nf6 {King's Indian} 2. c4 g6 1-0");
            db.addGame("[Event \"Tilburg\"]\n[Date \"1991.10.??\"]\n[Round \"3.2\"]\n[White \"Anand, Viswanathan\"]\n"
                    + "[Black \"Kasparov, Garry\"]\n[Result \"1/2-1/2\"]\n[WhiteElo \"2650\"]\n\n1. e4 c5 2. Nf3 d6 3. d4 1/2-1/2");
        }
        view.openDatabase(dir);
        GameListPanel list = view.games();
        javax.swing.JTable table = list.table();
        assertEquals(3, table.getRowCount());

        // what the form hands over is what it was given
        GameSearchDialog.Form form = new GameSearchDialog.Form(view.current().board());
        assertEquals(GameSearch.NONE, form.get());
        form.white.setText(" karpov ");
        form.black.setText("kasparov");
        form.ignoreColours.setSelected(true);
        GameSearch players = form.get();
        assertEquals("karpov", players.white());
        form.set(GameSearch.NONE);
        form.set(players);
        assertEquals(players, form.get());

        view.searchGames(players);
        assertEquals(2, table.getRowCount(), "the two met with either colours");
        assertTrue(list.filterActive());

        // the quick filter under the list narrows the search further, and letting go of it widens it again
        list.filterField().setText("garry");
        list.sideBox().setSelectedIndex(1);
        assertEquals(1, table.getRowCount());
        assertEquals("Kasparov, Garry", table.getValueAt(0, 1));
        list.sideBox().setSelectedIndex(0);
        list.filterField().setText("");
        list.filterField().postActionEvent();
        assertEquals(2, table.getRowCount());

        form.set(GameSearch.NONE);
        form.dateFrom.setText("1991.10");
        form.dateTo.setText("1993");
        form.results[0].setSelected(true);
        form.results[1].setSelected(true);
        view.searchGames(form.get());
        assertEquals(2, table.getRowCount());
        form.eloFrom.setText("2700");
        view.searchGames(form.get());
        assertEquals(1, table.getRowCount(), "both players by default");
        form.eloOf.setSelectedIndex(2);
        form.eloFrom.setText("2600");
        form.eloTo.setText("2700");
        view.searchGames(form.get());
        assertEquals("Anand, Viswanathan", table.getValueAt(0, 1), "average of the known ratings");
        assertEquals(1, table.getRowCount());

        form.set(GameSearch.NONE);
        form.roundFrom.setText("3");
        form.roundTo.setText("3");
        form.ecoTo.setText("e99");
        view.searchGames(form.get());
        assertEquals(0, table.getRowCount(), "the game of round 3.2 has no ECO code");
        form.ecoTo.setText("");
        form.movesFrom.setText("3");
        view.searchGames(form.get());
        assertEquals(1, table.getRowCount());
        assertEquals("3.2", table.getValueAt(0, 8));

        form.set(GameSearch.NONE);
        form.comments.setSelected(true);
        form.site.setText("linares");
        form.event.setText("linares");
        view.searchGames(form.get());
        assertEquals(1, table.getRowCount());

        // a position is one more condition; the list keeps it like one searched for on its own
        form.set(GameSearch.NONE);
        form.black.setText("kasparov");
        form.setPosition("rnbqkbnr/pp1ppppp/8/2p5/4P3/5N2/PPPP1PPP/RNBQKB1R b KQkq - 1 2");
        view.searchGames(form.get());
        assertEquals(2, table.getRowCount());
        view.searchPosition(null);
        assertEquals(2, table.getRowCount(), "Kasparov has Black in two games");
        assertTrue(list.filterActive());

        // wrong input is named, not searched with
        form.dateFrom.setText("9.3.1993");
        assertEquals("A date must look like 2024, 2024.05 or 2024.05.17.", form.get().problem());
        form.dateFrom.setText("");
        form.eloTo.setText("high");
        assertEquals("Elo must be a number.", form.get().problem());
        form.eloTo.setText("");
        form.roundFrom.setText("final");
        assertEquals("A round must look like 3 or 3.2.", form.get().problem());
        form.roundFrom.setText("");
        form.ecoFrom.setText("B3");
        assertEquals("ECO must be a letter A-E and two digits, e.g. B33.", form.get().problem());
        form.ecoFrom.setText("");
        form.movesTo.setText("-4");
        assertEquals("The number of moves must be a number.", form.get().problem());
        form.movesTo.setText("");
        assertNull(form.get().problem());

        view.searchGames(GameSearch.NONE);
        assertEquals(3, table.getRowCount());
        assertFalse(list.filterActive());

        // moves played and a theme: the form hands them over, and a move that cannot be read is said
        form.set(GameSearch.NONE);
        form.played.setText(" Nf3 e6 ");
        // every theme is on offer once, under the name of its kind, and such a name cannot be chosen
        java.util.Set<Integer> offered = new java.util.TreeSet<>();
        for (GameSearchDialog.ThemeItem item : GameSearchDialog.themes()) {
            assertTrue(item.theme() < 0 || offered.add(item.theme()), item.label());
        }
        assertEquals(cz.openchessdb.db.GamePattern.Theme.values().length + 1, offered.size());
        form.theme.setSelectedIndex(1);
        assertEquals(0, form.theme(), "the name of a kind");
        form.setTheme(cz.openchessdb.db.GamePattern.Theme.BACK_RANK_MATE.ordinal() + 1);
        assertEquals("mate on the back rank", form.theme.getSelectedItem().toString());
        GameSearch moves = form.get();
        assertEquals("Nf3 e6", moves.played());
        assertEquals(cz.openchessdb.db.GamePattern.Theme.BACK_RANK_MATE.ordinal() + 1, moves.theme());
        form.set(GameSearch.NONE);
        form.set(moves);
        assertEquals(moves, form.get());
        assertTrue(moves.hasPattern() && moves.hasConditions());
        form.played.setText("Nf3 Zz9");
        assertEquals("This move cannot be read: Zz9", form.get().problem());
        // the material is a mask of its own, with a problem of its own
        form.played.setText("");
        form.material.setText("Q11 x5");
        assertEquals("The material cannot be read from here: x5", form.get().problem());
        form.material.setText("Q01R12");
        GameSearch material = form.get();
        assertNull(material.problem());
        assertTrue(material.hasPattern() && material.hasConditions());
        form.set(GameSearch.NONE);
        form.set(material);
        assertEquals("Q01R12", form.get().material());
        // differences, zones and pieces on squares are parts of the mask
        form.material.setText("R+1 m+1 R2:a-h7 {Kd3 Pe2 kf2 pe3}HV O");
        assertNull(form.get().problem());
        assertEquals("R+1 m+1 R2:a-h7 {Kd3 Pe2 kf2 pe3}HV O", form.get().material());
        form.material.setText("Q1 R2:a-z9");
        assertEquals("The material cannot be read from here: R2:a-z9", form.get().problem());
        form.material.setText("{Pe1 pe2}H");
        assertEquals("The material cannot be read from here: {Pe1 pe2}H", form.get().problem(), "a pawn on the first rank");
        form.material.setText("");
        // in Czech the pieces have their Czech letters, and those of PGN are taken too
        cz.openchessdb.Texts.setLanguage(java.util.Locale.forLanguageTag("cs"));
        try {
            assertEquals("Bxh7+ Kxh7 Ng5+ Qh5 Rd8", GameSearch.inPgnLetters("Sxh7+ Kxh7 Jg5+ Dh5 Rd8"));
            // in a mask B and C are the bishops on light and on dark squares, and small letters stay Black's
            assertEquals("Q01R12L11D11N00P05 q11b1l0d1p00", GameSearch.materialInPgnLetters("D01V12B11C11J00P05 d11s1b0c1p00"));
            form.material.setText("D11 x5");
            assertEquals("Materiál odtud nejde přečíst: x5", form.get().problem());
            form.material.setText("D11q1");
            assertEquals("Materiál odtud nejde přečíst: q1", form.get().problem(), "Q is no Czech piece");
            // the letters of files are no pieces: dd3 is the black queen on d3, and V after a brace a shift
            form.material.setText("{Kd3 Pe2 kf2 pe3}HV V2:a-h7 dd3 P0:c2-7,e2-7 V+1 m+1 S1 O s1");
            assertNull(form.get().problem());
            assertEquals("{Kd3 Pe2 kf2 pe3}HV R2:a-h7 qd3 P0:c2-7,e2-7 R+1 m+1 B1 O b1", form.get().material());
            form.set(form.get());
            assertEquals("{Kd3 Pe2 kf2 pe3}HV V2:a-h7 dd3 P0:c2-7,e2-7 V+1 m+1 S1 O s1", form.material.getText());
            form.material.setText("D1 V2:a-z9");
            assertEquals("Materiál odtud nejde přečíst: V2:a-z9", form.get().problem(), "said with the letters it was written with");
            // a search keeps the mask in the letters of no language, and shows it in those of the language there is
            form.material.setText("D1 v0b1");
            form.played.setText("Sxh7+ Kxh7 Jg5+ D[h5g4] Rd8");
            GameSearch czech = form.get();
            assertEquals("Q1 r0l1", czech.material());
            assertEquals("Bxh7+ Kxh7 Ng5+ Q[h5g4] Rd8", czech.played());
            assertNull(czech.problem());
            form.set(czech);
            assertEquals("D1 v0b1", form.material.getText());
            assertEquals("Sxh7+ Kxh7 Jg5+ D[h5g4] Vd8", form.played.getText(), "the rook of PGN is shown as the Czech one");
            cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
            assertNotNull(czech.pattern(), "read as it was meant after the language changed");
            form.set(czech);
            assertEquals("Q1 r0l1", form.material.getText());
            assertEquals("Bxh7+ Kxh7 Ng5+ Q[h5g4] Rd8", form.played.getText());
            form.played.setText("");
            cz.openchessdb.Texts.setLanguage(java.util.Locale.forLanguageTag("cs"));
            form.material.setText("");
        } finally {
            cz.openchessdb.Texts.setLanguage(java.util.Locale.ENGLISH);
        }

        // the moves from the other side of the board are an option, on unless switched off
        assertTrue(GameSearch.NONE.bothSides() && form.bothSides.isSelected());
        form.set(GameSearch.NONE);
        form.bothSides.setSelected(false);
        assertFalse(form.get().hasConditions(), "the option alone searches for nothing");
        form.played.setText("Nf6 e3");
        GameSearch oneSide = form.get();
        assertFalse(oneSide.bothSides());
        view.searchGames(oneSide);
        assertEquals(0, table.getRowCount(), "Nf3 e6 was played, which is this from the other side");
        form.bothSides.setSelected(true);
        view.searchGames(form.get());
        assertEquals(1, table.getRowCount());
        form.set(oneSide);
        assertFalse(form.bothSides.isSelected());

        // the search: only games with those moves, each opened where they begin
        form.set(GameSearch.NONE);
        form.played.setText("Nf3 e6");
        view.searchGames(form.get());
        assertEquals(1, table.getRowCount());
        assertTrue(list.filterActive());
        view.openGame(0);
        assertEquals("c5", view.current().san(), "the move before those searched for");
        list.filterField().setText("nobody");
        list.filterField().postActionEvent();
        assertEquals(0, table.getRowCount(), "the quick filter narrows what was found");
        list.filterField().setText("");
        list.filterField().postActionEvent();
        assertEquals(1, table.getRowCount());
        // the position searched for may change without a new search for the moves
        view.searchGames(form.get().withPosition("rnbqkbnr/pppppppp/8/8/3P4/8/PPPPPPPP/RNBQKBNR b KQkq - 0 1"));
        assertEquals(0, table.getRowCount(), "the game with the moves does not begin 1. d4");
        view.searchPosition(null);
        assertEquals(1, table.getRowCount(), "without the position it is found again");
        // a game saved with other moves is looked through again: in the list while it has the moves
        view.openGame(0);
        while (!"cxd4".equals(view.current().san())) {
            view.goForward();
        }
        view.deleteMove(view.current());
        assertTrue(view.saveGame());
        assertEquals(1, table.getRowCount(), "the moves searched for are still there");
        int saved = view.gameId();
        while (!"e6".equals(view.current().san())) {
            view.goBack();
        }
        view.deleteMove(view.current());
        assertTrue(view.saveGame());
        assertEquals(0, table.getRowCount(), "and no more once they are gone");
        // and a game added since the search is found without searching again
        view.game().setGame(cz.openchessdb.model.GameTree.newGame(), -1, null);
        drag("g1", "f3");
        drag("e7", "e6");
        assertTrue(view.saveGame());
        assertNotEquals(saved, view.gameId());
        assertEquals(1, table.getRowCount(), "found among the games added since the search");
        view.openGame(0);
        assertNull(view.current().san(), "the moves begin the game");
        // a list of other games, as of duplicates, forgets where the moves were found
        view.showGames(new int[] {view.gameId()});
        view.openGame(0);
        assertNull(view.current().san(), "the list shows no search any more: the game opens at its start");
        form.played.setText("Nf3 e5");
        view.searchGames(form.get());
        assertEquals(0, table.getRowCount());
        view.searchGames(GameSearch.NONE);
        assertEquals(4, table.getRowCount(), "the three games and the one saved above");
        view.openGame(0);
        assertNull(view.current().san(), "a game opens at its start again");
    }

    @Test
    void playerSearchCanBeLimitedToOneColour() {
        GameListPanel list = view.games();
        list.filterField().setText("karpov");
        list.filterField().postActionEvent();
        assertEquals(1, list.table().getRowCount());
        list.sideBox().setSelectedIndex(2); // as Black: choosing it searches again
        assertEquals(0, list.table().getRowCount(), "Karpov has White in the only game");
        list.sideBox().setSelectedIndex(1);
        assertEquals(1, list.table().getRowCount());
        list.filterField().setText("kasparov");
        list.filterField().postActionEvent();
        assertEquals(0, list.table().getRowCount());
        list.sideBox().setSelectedIndex(0);
        assertEquals(1, list.table().getRowCount());
    }

    @Test
    void paintsWithoutErrors() {
        view.openGame(0);
        view.goToEnd();
        view.validate();
        BufferedImage image = new BufferedImage(1280, 860, BufferedImage.TYPE_INT_RGB);
        view.paint(image.createGraphics());
        // the board's light and dark squares are there
        int sq = Math.min(board.getWidth(), board.getHeight()) / 8;
        Point boardAt = javax.swing.SwingUtilities.convertPoint(board, center("h1"), view);
        Point darkAt = javax.swing.SwingUtilities.convertPoint(board, center("h4"), view);
        assertEquals(0xF0D9B5, image.getRGB(boardAt.x + sq / 2 - 3, boardAt.y - sq / 2 + 3) & 0xFFFFFF, "h1 is a light square");
        assertEquals(0xB58863, image.getRGB(darkAt.x + sq / 2 - 3, darkAt.y - sq / 2 + 3) & 0xFFFFFF, "h4 is a dark square");
    }

    @Test
    void gameDataValidation() {
        assertNull(GameDataDialog.problem("2024.05.17", "2700", "", "B33"));
        assertNull(GameDataDialog.problem("2024.??.??", "", "", ""));
        assertNull(GameDataDialog.problem("2024", "", "", "c41"));
        assertNull(GameDataDialog.problem("", "", "", ""));
        assertTrue(GameDataDialog.problem("17.5.2024", "", "", "").contains("date"));
        assertTrue(GameDataDialog.problem("", "strong", "", "").contains("Elo"));
        assertTrue(GameDataDialog.problem("", "", "", "Z99").contains("ECO"));
    }

    @Test
    void thePlaceInAGameIsWrittenAndFoundAgain() {
        GamePane pane = view.game();
        try (PgnGames reader = new PgnGames()) {
            pane.setGame(cz.openchessdb.model.GameTree.of(
                    reader.read("[White \"A\"]\n[Black \"B\"]\n\n1. e4 e5 (1... c5 2. Nf3 d6 (2... e6 3. d4)) 2. Nf3 Nc6 3. Bb5 *\n")), -1, null);
        }
        assertEquals("", pane.place(), "the start");
        pane.goToEnd();
        assertEquals("5", pane.place());
        cz.openchessdb.model.MoveNode e4 = pane.tree.root().next();
        cz.openchessdb.model.MoveNode c5 = e4.children().get(1);
        pane.select(c5.next().next());
        assertEquals("d6", pane.current.san());
        assertEquals("1.v1.2", pane.place(), "one move on, the second of the answers, two more on");
        pane.select(c5.next().children().get(1).next());
        assertEquals("d4", pane.current.san());
        assertEquals("1.v1.1.v1.1", pane.place());
        for (String place : List.of("", "5", "1.v1.2", "1.v1.1.v1.1", "2")) {
            pane.goToStart();
            pane.goTo(place);
            assertEquals(place, pane.place());
        }
        // a game that is not what it was: as far as the way goes
        pane.goTo("1.v1.9");
        assertEquals("d6", pane.current.san());
        pane.goTo("1.v7.2");
        assertEquals("e4", pane.current.san());
        pane.goTo("99");
        assertEquals("Bb5", pane.current.san());
        pane.goTo("2.x.1");
        assertEquals("e5", pane.current.san());
    }

    private static int plies(GamePane pane) {
        int plies = 0;
        for (cz.openchessdb.model.MoveNode n = pane.tree.root().next(); n != null; n = n.next()) {
            plies++;
        }
        return plies;
    }
}

package cz.technecium.openchessdb.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.db.Game;
import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.db.chess.San;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GameTreeTest {
    @TempDir
    Path tmp;

    /** Plays a move given in SAN, as the board would after a drag. */
    private static MoveNode play(GameTree t, MoveNode at, String san) {
        int[] legal = new int[Board.MAX_MOVES];
        int n = at.board().legalMoves(legal);
        int move = San.parse(at.board(), san, legal, n);
        assertTrue(move >= 0, san);
        return t.play(at, move);
    }

    private static String movetext(String pgn) {
        return pgn.substring(pgn.indexOf("\n\n") + 2).trim().replace('\n', ' ');
    }

    @Test
    void movesVariationsAndComments() {
        GameTree t = GameTree.newGame();
        MoveNode e4 = play(t, t.root(), "e4");
        MoveNode e5 = play(t, e4, "e5");
        MoveNode nf3 = play(t, e5, "Nf3");
        assertEquals("1. e4 e5 2. Nf3 *", movetext(t.toPgn()));
        assertEquals(2, nf3.moveNumber());
        assertTrue(nf3.white());

        // a different move where the line already continues becomes a variation
        MoveNode c5 = play(t, e4, "c5");
        assertTrue(c5.startsVariation());
        assertFalse(t.isMainLine(c5));
        assertTrue(t.isMainLine(nf3));
        MoveNode c3 = play(t, c5, "c3");
        assertFalse(c3.startsVariation(), "the variation's own continuation");
        assertFalse(t.isMainLine(c3));
        assertEquals("1. e4 e5 (1... c5 2. c3) 2. Nf3 *", movetext(t.toPgn()));

        // the same move again just walks the tree
        assertSame(e5, play(t, e4, "e5"));
        assertSame(c5, play(t, e4, "c5"));
        assertEquals(2, e4.children().size());

        t.setComments(e4, "King's pawn.", "  Best by\n test. ");
        t.setSymbol(e4, 1);
        t.setSymbol(c5, 5);
        t.setSymbol(c5, 3);
        t.setComments(c3, null, "Alapin");
        assertEquals("!", e4.symbol());
        assertEquals("!!", c5.symbol());
        assertEquals("{King's pawn.} 1. e4! {Best by test.} 1... e5 (1... c5!! 2. c3 {Alapin}) 2. Nf3 *",
                movetext(t.toPgn()));
        t.setSymbol(e4, 0);
        t.setComments(e4, " ", "");
        assertNull(e4.comment());
        assertEquals("", e4.symbol());

        // promoting from anywhere inside the variation swaps it with the main line
        t.promote(c3);
        assertTrue(t.isMainLine(c3));
        assertTrue(e5.startsVariation());
        assertEquals("1. e4 c5!! (1... e5 2. Nf3) 2. c3 {Alapin} *", movetext(t.toPgn()));

        // deleting a move removes what follows and returns the move before it
        assertSame(e4, t.delete(e5));
        assertSame(c5, t.delete(c3));
        assertEquals("1. e4 c5!! *", movetext(t.toPgn()));
        assertSame(t.root(), t.delete(t.root()));
        assertEquals("*", movetext(t.toPgn()));

        assertThrows(IllegalArgumentException.class, () -> t.play(t.root(), 12345));
    }

    @Test
    void editingAGameFromTheDatabase() throws Exception {
        String pgn = """
                [Event "Annotated"]
                [Site "Praha"]
                [Date "2024.05.01"]
                [Round "3"]
                [White "Alpha"]
                [Black "Beta"]
                [Result "1-0"]
                [Annotator "me"]

                {Intro} 1. e4! {best by test} e5 (1... c5 {Sicilian} 2. Nf3 (2. c3 $5 d5) 2... d6) (1... e6 2. d4)
                2. Nf3 $14 Nc6 3. Bb5 a6 {final} 1-0
                """;
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"))) {
            int id = db.addGame(pgn);
            Game stored = db.game(id);

            GameTree t = GameTree.of(stored);
            assertEquals(stored.pgn(), t.toPgn(), "loading and writing back changes nothing");
            assertEquals("me", t.tags().get("Annotator"));

            // edit: a comment, a new variation at move 3, new game data
            MoveNode nc6 = t.root().next().next().next().next();
            assertEquals("Nc6", nc6.san());
            MoveNode bc4 = play(t, nc6, "Bc4");
            assertTrue(bc4.startsVariation());
            play(t, bc4, "Bc5");
            t.setComments(bc4, null, "the Italian");
            t.tags().put("White", "Alpha, A.");
            assertEquals(id, db.replaceGame(id, t.toPgn()), "annotations only: the game keeps its id");

            Game edited = db.game(id);
            assertEquals("Alpha, A.", edited.info().white());
            assertEquals("the Italian", edited.moves().get(4).variations().get(0).moves().get(0).comment());
            assertEquals(t.toPgn(), GameTree.of(edited).toPgn());

            // a new move at the end of the main line changes the game itself; it keeps its id all the same
            MoveNode a6 = GameTree.of(edited).root();
            GameTree t2 = GameTree.of(edited);
            MoveNode last = t2.root();
            while (last.next() != null) last = last.next();
            assertEquals("a6", last.san());
            play(t2, last, "Ba4");
            int newId = db.replaceGame(id, t2.toPgn());
            assertEquals(id, newId);
            assertEquals(7, db.game(newId).plyCount());
            assertEquals(1, db.gameCount());
        }
    }

    @Test
    void gameFromACustomPosition() throws Exception {
        try (ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"))) {
            int id = db.addGame("[FEN \"8/P7/8/8/8/8/k7/7K w - - 0 60\"]\n\n60. a8=Q+ Kb3 *");
            GameTree t = GameTree.of(db.game(id));
            assertEquals(60, t.root().next().moveNumber());
            MoveNode kb3 = t.root().next().next();
            play(t, kb3, "Qb8+");
            assertEquals("60. a8=Q+ Kb3 61. Qb8+ *", movetext(t.toPgn()));
            assertEquals("8/P7/8/8/8/8/k7/7K w - - 0 60", t.tags().get("FEN"));
        }
    }
}

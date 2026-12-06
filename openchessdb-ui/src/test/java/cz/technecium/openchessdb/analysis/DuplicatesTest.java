package cz.technecium.openchessdb.analysis;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.db.ChessDatabase;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DuplicatesTest {
    private static final String RUY = "1. e4 e5 2. Nf3 Nc6 3. Bb5 a6 4. Ba4 Nf6 5. O-O Be7 6. Re1 b5 7. Bb3 d6 8. c3 O-O";
    private static final String LONGER = RUY + " 9. h3 Na5 10. Bc2 c5 11. d4 Qc7";

    @TempDir
    Path tmp;

    private static String game(String white, String black, String date, String result, String moves, String more) {
        return "[Event \"?\"]\n[White \"" + white + "\"]\n[Black \"" + black + "\"]\n[Date \"" + date + "\"]\n[Result \"" + result + "\"]\n"
                + more + "\n" + moves + " " + result + "\n";
    }

    private ChessDatabase database(String... games) throws Exception {
        ChessDatabase db = ChessDatabase.create(tmp.resolve("games.tby"));
        for (String game : games) {
            db.addGame(game);
        }
        return db;
    }

    @Test
    void aPlayerIsToldBySurnameAndInitial() {
        assertEquals("novak,j", Duplicates.player("Novák, Jan"));
        assertEquals("novak,j", Duplicates.player("Novak,J."));
        assertEquals("novak,j", Duplicates.player("NOVAK Jan"));
        assertEquals("novak", Duplicates.player("Novak"));
        assertEquals("vachierlagrave,m", Duplicates.player("Vachier-Lagrave, Maxime"));
        assertEquals("", Duplicates.player("?"));
        assertEquals("", Duplicates.player(""));
    }

    @Test
    void copiesAreFoundAndTheFullestIsKept() throws Exception {
        try (ChessDatabase db = database(
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", LONGER, ""),                       // 0: a copy of 2
                game("Dvorak, Karel", "Svoboda, Petr", "2020.05.01", "1-0", LONGER, ""),                    // 1: another player
                game("Novák, Jan", "Svoboda,P", "2020.05.??", "1-0", LONGER, "[WhiteElo \"2100\"]\n[Site \"Praha\"]"), // 2: says most
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1/2-1/2", LONGER, ""),                   // 3: another result
                game("Novak, Jan", "Svoboda, Petr", "2021.05.01", "1-0", LONGER, ""),                       // 4: another year
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", RUY, ""),                          // 5: breaks off
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", "1. e4 e5 2. Nf3", ""),            // 6: too short for a beginning
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "*", LONGER, ""),                         // 7: result not known
                game("?", "?", "2020.05.01", "1-0", LONGER, ""), game("?", "?", "2020.05.01", "1-0", LONGER, ""), // 8, 9
                game("?", "?", "2020.05.01", "1-0", RUY, ""))) {                                            // 10: nobody's beginning
            Duplicates.Found whole = Duplicates.find(db, null, false, (n, of) -> {}, () -> false);
            assertTrue(whole.complete());
            assertEquals(11, whole.examined());
            assertEquals(2, whole.groups().size());
            assertEquals(2, whole.groups().get(0).keep());
            assertArrayEquals(new int[] {0, 7}, whole.groups().get(0).duplicates());
            assertEquals(8, whole.groups().get(1).keep());
            assertArrayEquals(new int[] {9}, whole.groups().get(1).duplicates());
            assertEquals(3, whole.count());
            assertArrayEquals(new int[] {0, 7, 9}, whole.duplicates());
            assertArrayEquals(new int[] {2, 0, 7, 8, 9}, whole.all());

            Duplicates.Found beginnings = Duplicates.find(db, null, true, (n, of) -> {}, () -> false);
            assertArrayEquals(new int[] {0, 5, 7}, beginnings.groups().get(0).duplicates(), "the game that breaks off is a copy too");
            assertArrayEquals(new int[] {9}, beginnings.groups().get(1).duplicates());

            assertArrayEquals(new int[] {5}, Duplicates.find(db, new int[] {0, 1, 5}, true, (n, of) -> {}, () -> false).duplicates(),
                    "among the games given only");
            Duplicates.Found stopped = Duplicates.find(db, null, true, (n, of) -> {}, () -> true);
            assertFalse(stopped.complete());
            assertEquals(0, stopped.examined());
        }
    }

    @Test
    void aGameWithCommentsIsNoCopyOfOneWithout() throws Exception {
        String commented = LONGER.replace("9. h3", "9. h3 {the main line}");
        try (ChessDatabase db = database(
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", RUY.replace("8. c3", "8. c3 {a comment}"), ""),
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", LONGER, ""),
                game("Novak, Jan", "Svoboda, Petr", "2020.05.01", "1-0", LONGER, ""),
                game("Black, Joe", "White, Ann", "2020.05.01", "0-1", LONGER, ""),
                game("Black, Joe", "White, Ann", "2020.05.01", "0-1", commented, ""))) {
            Duplicates.Found found = Duplicates.find(db, null, true, (n, of) -> {}, () -> false);
            assertEquals(2, found.groups().size());
            assertEquals(1, found.groups().get(0).keep());
            assertArrayEquals(new int[] {2}, found.groups().get(0).duplicates(), "the shorter game keeps its comment");
            assertEquals(4, found.groups().get(1).keep(), "of two alike the one with comments is kept");
            assertArrayEquals(new int[] {3}, found.groups().get(1).duplicates());
        }
    }
}

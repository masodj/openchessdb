package cz.technecium.openchessdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.technecium.openchessdb.ui.MainView.OpenGame;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OpenGamesTest {
    private static final Path A = Path.of("bases", "a.tby").toAbsolutePath(), B = Path.of("bases", "b b.tby").toAbsolutePath();

    @Test
    void theGamesAreWrittenAndReadAgain() {
        List<OpenGame> games = List.of(new OpenGame(A, 7, false, false, -1, null), new OpenGame(B, 0, false, false, 0, "Sicilian  Najdorf"),
                new OpenGame(A, 12, false, true, 0, "Sicilian  Najdorf"), new OpenGame(A, 3, false, false, 1, null));
        String text = OpenGames.text(games, 8192);
        assertEquals("=" + A + "\n=" + B + "\n0\t7\t0\t-1\t\n1\t0\t0\t0\tSicilian Najdorf\n0\t12\t1\t0\tSicilian Najdorf\n0\t3\t0\t1\t\n", text);
        assertEquals(List.of(new OpenGame(A, 7, false, false, -1, null), new OpenGame(B, 0, false, false, 0, "Sicilian Najdorf"),
                new OpenGame(A, 12, false, true, 0, "Sicilian Najdorf"), new OpenGame(A, 3, false, false, 1, null)), OpenGames.parse(text));

        // a game that had a window of its own comes back in a tab
        assertEquals(List.of(new OpenGame(A, 7, false, true, -1, null)),
                OpenGames.parse(OpenGames.text(List.of(new OpenGame(A, 7, true, true, -1, null)), 8192)));
        assertEquals("", OpenGames.text(List.of(), 8192));

        // where in the game the board was, and whether it was turned
        games = List.of(new OpenGame(A, 7, false, true, -1, null, "12.v1.3", false), new OpenGame(A, 8, false, false, 0, "Mine", "", true),
                new OpenGame(A, 9, false, false, 0, "Mine", "40", true), new OpenGame(A, 10, false, false, -1, null));
        text = OpenGames.text(games, 8192);
        assertEquals("=" + A + "\n0\t7\t1\t-1\t\t12.v1.3\t0\n0\t8\t0\t0\tMine\t\t1\n0\t9\t0\t0\tMine\t40\t1\n0\t10\t0\t-1\t\n", text);
        assertEquals(games, OpenGames.parse(text));
        assertEquals(List.of(new OpenGame(A, 7, false, false, -1, null)), OpenGames.parse("=" + A + "\n0\t7\t0\t-1\t\tnot a way\t0\n"),
                "a place that is none is the start");
    }

    @Test
    void whatIsNotOfItIsPassedOver() {
        for (String wrong : new String[] {null, "", "nonsense", "0\t1\t0\t-1\t\n", "=" + A + "\n1\t1\t0\t-1\t\n", "=" + A + "\n0\t-4\t0\t-1\t\n",
                "=" + A + "\n0\tx\t0\t-1\t\n", "=" + A + "\n0\t1\n", "=" + A + "\n0\t1\t0\t-7\t\n"}) {
            assertTrue(OpenGames.parse(wrong).isEmpty(), String.valueOf(wrong));
        }
        assertEquals(List.of(new OpenGame(A, 2, false, false, -1, null)), OpenGames.parse("rubbish\n=" + A + "\n\n0\t2\t0\t-1\n9\t9\n"));
    }

    @Test
    void gamesThatDoNotFitAreLeftOut() {
        List<OpenGame> games = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            games.add(new OpenGame(A, i, false, false, -1, null));
        }
        String text = OpenGames.text(games, 200);
        assertTrue(text.length() <= 200, text);
        List<OpenGame> read = OpenGames.parse(text);
        assertTrue(!read.isEmpty() && read.size() < 100, String.valueOf(read.size()));
        assertEquals(games.subList(0, read.size()), read);
        assertEquals("", OpenGames.text(games, 5), "nothing fits: nothing is kept");
    }
}

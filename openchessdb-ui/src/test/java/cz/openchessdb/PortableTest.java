package cz.openchessdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PortableTest {
    @Test
    void theFirstStartTakesTheSettingsOfTheComputerOver(@TempDir Path dir) throws Exception {
        Preferences computer = new TestPreferences().userRoot().node("portable-test");
        try {
            computer.node("cz/openchessdb").put("language", "cs");
            computer.node("cz/openchessdb").put("databases", "C:\\games\\my.tby");
            computer.node("cz/openchessdb/engines").putInt("threads", 4);
            computer.node("somebody/else").put("theirs", "stays");
            Path file = dir.resolve("data").resolve("settings.properties");
            PortablePreferences.use(file, dir);
            assertEquals(3, PortablePreferences.adopt(computer));
            Preferences mine = new PortablePreferences().userRoot();
            assertEquals("cs", mine.node("cz/openchessdb").get("language", null));
            assertEquals("C:\\games\\my.tby", mine.node("cz/openchessdb").get("databases", null));
            assertEquals(4, mine.node("cz/openchessdb/engines").getInt("threads", 0));
            assertFalse(mine.nodeExists("somebody"), "only what is of the program");
            assertEquals("cs", computer.node("cz/openchessdb").get("language", null), "and the computer keeps its own");
            assertTrue(Files.readString(file).contains("language=cs"), "written at once");
            // what is changed here since stays, should the settings of the computer be taken once more
            assertFalse(PortablePreferences.toAdopt());
            mine.node("cz/openchessdb").put("language", "de");
            computer.node("cz/openchessdb").put("theme", "dark");
            assertEquals(1, PortablePreferences.adopt(computer));
            assertEquals("de", mine.node("cz/openchessdb").get("language", null));
            // and the next start knows it was done
            PortablePreferences.use(file, dir);
            assertFalse(PortablePreferences.toAdopt());
            PortablePreferences.use(dir.resolve("other").resolve("settings.properties"), dir);
            assertTrue(PortablePreferences.toAdopt(), "a folder that is new");
        } finally {
            computer.removeNode();
        }
    }

    @Test
    void theFolderOfTheProgramIsTheOneOfItsLauncherOrItsJar(@TempDir Path dir) {
        assertEquals(dir.resolve("OpenChessDB"), Portable.home(dir.resolve("OpenChessDB").resolve("OpenChessDB.exe").toString(), null));
        assertEquals(dir.resolve("OpenChessDB"), Portable.home(dir.resolve("OpenChessDB").resolve("bin").resolve("OpenChessDB").toString(), null),
                "the launcher of a Linux package is in bin");
        assertEquals(dir, Portable.home(null, dir.resolve("OpenChessDB-2.0.1.jar")));
        assertEquals(dir.resolve("OpenChessDB"), Portable.home(null, dir.resolve("OpenChessDB").resolve("lib").resolve("app").resolve("openchessdb-ui.jar")),
                "a package whose launcher does not say where it is");
        assertEquals(dir.resolve("OpenChessDB"), Portable.home(null, dir.resolve("OpenChessDB").resolve("app").resolve("openchessdb-ui.jar")));
        assertNull(Portable.home(null, dir.resolve("classes")), "run from classes: nowhere to keep things");
        assertNull(Portable.home(" ", null));
    }

    @Test
    void onlyTheFolderOfTheProgramItselfIsMarkedInAPath() {
        String sep = java.io.File.separator, home = sep + "stick" + sep + "OpenChessDB";
        assertEquals("${app}" + sep + "games.tby", PortablePreferences.marked(home + sep + "games.tby", home));
        assertEquals("${app}", PortablePreferences.marked(home, home));
        assertEquals(home + "-old" + sep + "games.tby", PortablePreferences.marked(home + "-old" + sep + "games.tby", home), "a folder beside it");
        assertEquals(sep + "mnt" + home + sep + "x", PortablePreferences.marked(sep + "mnt" + home + sep + "x", home), "a folder of the same name elsewhere");
        assertEquals("Stockfish|${app}" + sep + "sf\n*${app}" + sep + "book.bin", PortablePreferences.marked("Stockfish|" + home + sep + "sf\n*" + home + sep + "book.bin", home));
    }

    @Test
    void twoProgramsFromOneFolderDoNotUndoEachOther(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("data").resolve("settings.properties");
        PortablePreferences.use(file, dir);
        Preferences mine = new PortablePreferences().userRoot().node("cz/openchessdb");
        mine.put("language", "cs");
        mine.put("old", "x");
        mine.flush();
        // the other program wrote meanwhile
        String there = Files.readString(file);
        Files.writeString(file, there + "/cz/openchessdb|theirs=kept\n/cz/openchessdb|language=en\n");
        mine.put("mine", "a = b: #c");
        mine.remove("old");
        mine.flush();
        PortablePreferences.use(file, dir);
        Preferences again = new PortablePreferences().userRoot().node("cz/openchessdb");
        assertEquals("kept", again.get("theirs", null));
        assertEquals("en", again.get("language", null), "what this one did not change is theirs");
        assertEquals("a = b: #c", again.get("mine", null));
        assertNull(again.get("old", null));
    }

    @Test
    void settingsAreKeptInAFileAndPathsIntoTheFolderMoveWithIt(@TempDir Path dir) throws Exception {
        Path first = Files.createDirectories(dir.resolve("stick").resolve("OpenChessDB"));
        Path file = first.resolve("data").resolve("settings.properties");
        PortablePreferences.use(file, first);
        Preferences mine = new PortablePreferences().userRoot().node("cz/openchessdb");
        String inside = first.resolve("games").resolve("my.tby").toString(), outside = dir.resolve("elsewhere.tby").toString();
        mine.put("databases", inside + "\n" + outside);
        mine.put("language", "čeština = cs");
        mine.putInt("split.kibitzer", 180);
        mine.node("deeper").putBoolean("on", true);
        mine.put("gone", "x");
        mine.remove("gone");
        mine.flush();

        String written = Files.readString(file);
        assertTrue(written.contains("${app}"), written);
        assertFalse(written.contains(first.toString()), "the folder itself is not written");

        // the folder is carried elsewhere
        Path second = dir.resolve("other").resolve("OpenChessDB");
        Files.createDirectories(second.resolve("data"));
        Files.copy(file, second.resolve("data").resolve("settings.properties"));
        PortablePreferences.use(second.resolve("data").resolve("settings.properties"), second);
        Preferences moved = new PortablePreferences().userRoot().node("cz/openchessdb");
        assertEquals(second.resolve("games").resolve("my.tby") + "\n" + outside, moved.get("databases", null));
        assertEquals("čeština = cs", moved.get("language", null));
        assertEquals(180, moved.getInt("split.kibitzer", 0));
        assertTrue(moved.node("deeper").getBoolean("on", false));
        assertNull(moved.get("gone", null));
    }
}

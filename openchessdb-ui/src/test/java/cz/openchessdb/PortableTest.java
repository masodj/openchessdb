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
    void aPortableStartKeepsTheSettingsOfTheWholeProgramInItsFolder(@TempDir Path dir) throws Exception {
        // in a run of its own: whose settings a program has is decided once, by the first that asks
        Path home = Files.createDirectories(dir.resolve("OpenChessDB"));
        Files.writeString(home.resolve(Portable.MARKER), "");
        Files.createDirectories(home.resolve("data"));
        Files.writeString(home.resolve("data").resolve("settings.properties"), "/cz/openchessdb|language=de\nadopted=true\n");
        Process run = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), "-Duser.home=" + dir.resolve("user"),
                "-Djpackage.app-path=" + home.resolve("OpenChessDB.exe"), PortableProbe.class.getName())
                .redirectErrorStream(true).start();
        String said = new String(run.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, run.waitFor(), said);
        assertTrue(said.contains("had=de"), said);
        assertTrue(said.contains("inUse=true"), said);
        assertTrue(Files.readString(home.resolve("data").resolve("settings.properties")).contains("probe=written"), "what the program sets is in its folder");
        assertFalse(Files.exists(dir.resolve("user")), "and nothing is where the system keeps settings");
    }

    @Test
    void theFirstStartTakesTheSettingsOfTheComputerOver(@TempDir Path dir) throws Exception {
        Preferences computer = new TestPreferences().userRoot().node("portable-test");
        try {
            computer.node("cz/openchessdb").put("language", "cs");
            computer.node("cz/openchessdb").put("databases", "C:\\games\\my.tby");
            computer.node("cz/openchessdb/engines").putInt("threads", 4);
            computer.node("somebody/else").put("theirs", "stays");
            computer.node("cz/openchessdb").putBoolean("portable.databases.asked", true); // not taken: this folder was not asked
            Path file = dir.resolve("data").resolve("settings.properties");
            PortablePreferences.use(file, dir);
            // while they are read, the settings read are handed out as those of the user: the registry of Windows goes by that
            Preferences[] handedOut = new Preferences[1];
            Preferences watching = new java.util.prefs.AbstractPreferences(null, "") {
                @Override protected void putSpi(String key, String value) { }
                @Override protected String getSpi(String key) { return null; }
                @Override protected void removeSpi(String key) { }
                @Override protected void removeNodeSpi() { }
                @Override protected String[] keysSpi() { return new String[0]; }
                @Override protected String[] childrenNamesSpi() { handedOut[0] = new PortablePreferences().userRoot(); return new String[0]; }
                @Override protected java.util.prefs.AbstractPreferences childSpi(String name) { return null; }
                @Override protected void syncSpi() { }
                @Override protected void flushSpi() { }
            };
            assertEquals(0, PortablePreferences.adopt(watching));
            assertTrue(handedOut[0] == watching, "lent while read");
            assertFalse(new PortablePreferences().userRoot() == watching, "and not after");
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
    void databasesOpenElsewhereComeIntoTheFolderOfTheProgram(@TempDir Path dir) throws Exception {
        Path home = Files.createDirectories(dir.resolve("OpenChessDB")), folder = home.resolve("databases");
        Path elsewhere = dir.resolve("games").resolve("my.tby"), inside = home.resolve("own.tby"), other = dir.resolve("more").resolve("my.tby");
        for (Path database : java.util.List.of(elsewhere, inside, other)) {
            Files.createDirectories(database.getParent());
            cz.openchessdb.db.ChessDatabase.create(database).close();
        }
        Path ofSource = dir.resolve("sources").resolve("twic.tby");
        Files.createDirectories(ofSource.getParent());
        cz.openchessdb.db.ChessDatabase.create(ofSource).close();
        assertEquals(java.util.List.of(elsewhere, other),
                PortableDatabases.outside(java.util.List.of(elsewhere, inside, elsewhere, other, dir.resolve("gone.tby")), home),
                "not those in the folder, not those that are gone");
        // the games of a source come to the sources of the program, under their own name
        assertEquals(home.resolve("data").resolve("sources").resolve("twic.tby"),
                PortableDatabases.place(folder, dir.resolve("sources"), home.resolve("data").resolve("sources"), ofSource));
        assertEquals(folder.resolve("my.tby"), PortableDatabases.place(folder, dir.resolve("sources"), home.resolve("data").resolve("sources"), elsewhere));
        // copied: the one it came from stays
        Path first = PortableDatabases.target(folder, elsewhere);
        assertEquals(folder.resolve("my.tby"), first);
        assertTrue(PortableDatabases.bring(elsewhere, first, false));
        assertTrue(cz.openchessdb.db.ChessDatabase.isDatabase(first) && cz.openchessdb.db.ChessDatabase.isDatabase(elsewhere));
        // moved, and its name is taken
        Path second = PortableDatabases.target(folder, other);
        assertEquals(folder.resolve("my-2.tby"), second);
        assertTrue(PortableDatabases.bring(other, second, true));
        assertTrue(cz.openchessdb.db.ChessDatabase.isDatabase(second));
        assertFalse(Files.exists(other));
        assertFalse(Files.exists(other.resolveSibling("my.tby.moved")));
        assertFalse(Files.exists(folder.resolve("my-2.tby.part")), "nothing half done stays");
        // what a source remembers of its download comes with its database
        Files.writeString(ofSource.resolveSibling("twic.state"), "1676");
        Files.writeString(ofSource.resolveSibling("twic.games"), "a\nb");
        Path sources = Files.createDirectories(home.resolve("data").resolve("sources"));
        assertTrue(PortableDatabases.bring(ofSource, sources.resolve("twic.tby"), true));
        PortableDatabases.remembered(ofSource, sources.resolve("twic.tby"), true);
        assertEquals("1676", Files.readString(sources.resolve("twic.state")));
        assertEquals("a\nb", Files.readString(sources.resolve("twic.games")));
        assertFalse(Files.exists(ofSource.resolveSibling("twic.state")) || Files.exists(ofSource.resolveSibling("twic.games")));
        // reached by a link: the database comes whole, and the link and what it leads to stay
        Path link = dir.resolve("link.tby");
        try {
            Files.createSymbolicLink(link, elsewhere);
            Path third = PortableDatabases.target(folder, link);
            assertFalse(PortableDatabases.bring(link, third, true), "not deleted");
            assertTrue(cz.openchessdb.db.ChessDatabase.isDatabase(third) && cz.openchessdb.db.ChessDatabase.isDatabase(elsewhere) && Files.isSymbolicLink(link));
        } catch (UnsupportedOperationException | java.nio.file.FileSystemException e) {
            // a system that does not let this user make links
        }
        // the settings name the new places, wherever they named the old
        Preferences settings = new TestPreferences().userRoot().node("portable-databases");
        try {
            settings.put("databases", elsewhere + "\n" + inside + "\n" + other);
            settings.put("lastDatabase", other.toString());
            settings.node("games").put("open", "3|" + elsewhere);
            settings.put("beside", elsewhere + "-old");
            PortableDatabases.repoint(settings, java.util.Map.of(elsewhere.toString(), first.toString(), other.toString(), second.toString()));
            assertEquals(first + "\n" + inside + "\n" + second, settings.get("databases", null));
            assertEquals(second.toString(), settings.get("lastDatabase", null));
            assertEquals("3|" + first, settings.node("games").get("open", null));
            assertEquals(elsewhere + "-old", settings.get("beside", null));
        } finally {
            settings.removeNode();
        }
    }

    @Test
    void onlyTheFolderOfTheProgramItselfIsMarkedInAPath() {
        String sep = java.io.File.separator, home = sep + "stick" + sep + "OpenChessDB";
        assertEquals("${app}" + sep + "games.tby", PortablePreferences.marked(home + sep + "games.tby", home));
        assertEquals("${app}", PortablePreferences.marked(home, home));
        // the program in the root of a disc: the folder is the disc itself
        assertEquals("${app}\\games\\my.tby", PortablePreferences.marked("E:\\games\\my.tby", "E:"));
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

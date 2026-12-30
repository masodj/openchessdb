package cz.openchessdb;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.ChessDatabase;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

/**
 * The databases of a program that runs the portable way: those it has open elsewhere on the
 * computer can come into its folder - copied or moved -, so that they travel with it. Asked once.
 */
final class PortableDatabases {
    private static final String ASKED = "portable.databases.asked";

    private PortableDatabases() {}

    /** Asks, the first time the portable program has databases outside its folder, and does what the user chose. */
    static Path offer(List<Path> remembered, Path named) {
        try {
            return asked(remembered, named);
        } catch (RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: the databases stay where they are", e);
            return named;
        }
    }

    /** Says where the database named on the command line is now. */
    private static Path asked(List<Path> remembered, Path named) {
        Path home = Portable.home();
        // without the settings of the computer the program does not know what the databases there are for -
        // which source they belong to, which one is the main one: nothing is taken from there then
        if (home == null || Portable.withoutItsSettings()) {
            return named;
        }
        Preferences settings = Preferences.userNodeForPackage(OpenChessDB.class);
        // those that are open, and the main database, should it not be among them
        List<Path> known = new ArrayList<>(remembered);
        if (named != null) {
            known.add(named);
        }
        String main = Preferences.userRoot().node("cz/openchessdb").get("reference.db", "");
        if (!main.isBlank()) {
            try {
                known.add(Path.of(main));
            } catch (RuntimeException e) {
                // not a path: not a database to bring
            }
        }
       // and the games the sources downloaded, open or not: they come to where the portable program keeps those
        Path sourcesBefore = cz.openchessdb.source.SourceList.systemDirectory().toAbsolutePath().normalize();
        Path sourcesNow = cz.openchessdb.source.SourceList.directory().toAbsolutePath().normalize();
        if (!sourcesBefore.equals(sourcesNow) && Files.isDirectory(sourcesBefore)) {
            try (java.util.stream.Stream<Path> kept = Files.list(sourcesBefore)) {
                kept.sorted().forEach(known::add);
            } catch (IOException | RuntimeException e) {
                // those that are open are offered
            }
        }
        List<Path> outside = outside(known, home);
        outside.removeIf(database -> database.startsWith(sourcesBefore) && Files.exists(sourcesNow.resolve(database.getFileName().toString())));
        Path enginesBefore = sourcesBefore.resolveSibling("engines"), enginesNow = sourcesNow.resolveSibling("engines");
        boolean engines = !enginesBefore.equals(enginesNow) && Files.isDirectory(enginesBefore) && !Files.exists(enginesNow);
        if (Portable.adoptedNow()) {
            settings.remove(ASKED); // the settings of the computer came only now: whatever was asked before was asked without them
        }
        boolean before = settings.getBoolean(ASKED, false);
        org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).info(
                "Portable: {} databases known, {} of them outside {} ({}); engines to copy: {} ({}); asked before: {}",
                known.size(), outside.size(), home, outside, engines, enginesBefore, before);
        if ((outside.isEmpty() && !engines) || before) {
            return named;
        }
        // the list in a field that scrolls: with many sources it would push the buttons off the screen
        StringBuilder list = new StringBuilder();
        for (Path database : outside) {
            list.append(list.isEmpty() ? "" : "\n").append(database);
        }
        if (engines) {
            list.append(list.isEmpty() ? "" : "\n").append(enginesBefore);
        }
        javax.swing.JTextArea shown = new javax.swing.JTextArea(list.toString(), Math.min(8, outside.size() + (engines ? 1 : 0)), 50);
        shown.setEditable(false);
        Path folder = home.resolve("databases");
        Object[] message = {new JLabel(t("portable.ask")), new javax.swing.JScrollPane(shown), new JLabel(t("portable.ask.where", folder))};
        Object[] choices = {t("portable.copy"), t("portable.move"), t("portable.leave")};
        int chosen = JOptionPane.showOptionDialog(null, message, t("portable.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
        if (chosen == 2) {
            settings.putBoolean(ASKED, true); // answered; a window that was only closed asks again the next time
        }
        if (chosen != 0 && chosen != 1) {
            return named;
        }
        boolean move = chosen == 1;
        // the work in the background, a small window meanwhile: a database can be large
        JProgressBar busy = new JProgressBar();
        busy.setIndeterminate(true);
        JLabel what = new JLabel(" ");
        // a window of its own, with nothing to press: it closes when the work is done, not before
        JDialog dialog = new JDialog((java.awt.Frame) null, t("portable.title"), true);
        javax.swing.JPanel content = new javax.swing.JPanel(new java.awt.BorderLayout(0, 8));
        content.setBorder(javax.swing.BorderFactory.createEmptyBorder(16, 20, 16, 20));
        content.add(what, java.awt.BorderLayout.NORTH);
        content.add(busy, java.awt.BorderLayout.CENTER);
        dialog.setContentPane(content);
        dialog.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        dialog.setSize(420, 120);
        dialog.setLocationRelativeTo(null);
        Map<Path, Path> done = java.util.Collections.synchronizedMap(new LinkedHashMap<>());
        List<String> failed = java.util.Collections.synchronizedList(new ArrayList<>());
        Thread worker = new Thread(() -> {
            for (Path database : outside) {
                SwingUtilities.invokeLater(() -> what.setText(t("portable.busy", database.getFileName())));
                try {
                    Path target = place(folder, sourcesBefore, sourcesNow, database);
                    boolean whole = bring(database, target, move);
                    done.put(database, target);
                    if (database.startsWith(sourcesBefore)) {
                        remembered(database, target, move && whole); // how far its download got comes along
                    }
                    if (!whole) {
                        failed.add(t("portable.kept", database));
                    }
                } catch (IOException | RuntimeException e) {
                    failed.add(database + ": " + e.getMessage());
                    org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: {} could not be brought into the folder of the program", database, e);
                }
            }
            if (engines) {
                // the engines the program downloaded: copied, never moved - the program installed on the computer runs them too
                SwingUtilities.invokeLater(() -> what.setText(t("portable.busy", enginesBefore.getFileName())));
                try {
                    Path part = enginesNow.resolveSibling(enginesNow.getFileName() + ".part");
                    delete(part);
                    copy(enginesBefore, part);
                    Files.move(part, enginesNow);
                    done.put(enginesBefore, enginesNow);
                } catch (IOException | RuntimeException e) {
                    failed.add(enginesBefore + ": " + e.getMessage());
                    org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: the engines could not be copied", e);
                }
            }
            SwingUtilities.invokeLater(dialog::dispose);
        }, "portable-databases");
        worker.start();
        dialog.setVisible(true); // until the work is done
        try {
            worker.join(); // however the window went away
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        // every way a setting may spell a database that came over: as it was given, whole, and in order
        Map<String, String> swaps = new LinkedHashMap<>();
        for (Path path : known) {
            Path now = done.get(path.toAbsolutePath().normalize());
            if (now != null) {
                swaps.put(path.toString(), now.toString());
                swaps.put(path.toAbsolutePath().toString(), now.toString());
            }
        }
        for (Map.Entry<Path, Path> entry : done.entrySet()) {
            swaps.put(entry.getKey().toString(), entry.getValue().toString());
        }
        try {
            repoint(settings, swaps);
            if (failed.isEmpty()) {
                settings.putBoolean(ASKED, true); // only now: work that was cut short, or did not succeed, is offered again
            }
            settings.flush();
        } catch (BackingStoreException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: the settings could not be pointed to the new places", e);
        }
        for (int i = 0; i < remembered.size(); i++) {
            Path now = done.get(remembered.get(i).toAbsolutePath().normalize());
            if (now != null) {
                remembered.set(i, now);
            }
        }
        org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).info("Portable: {} {} into the folder of the program", done.keySet(), move ? "moved" : "copied");
        if (!failed.isEmpty()) {
            JOptionPane.showMessageDialog(null, t("portable.failed", String.join("\n", failed)), t("portable.title"), JOptionPane.WARNING_MESSAGE);
        }
        Path now = named == null ? null : done.get(named.toAbsolutePath().normalize());
        return now != null ? now : named;
    }

    /** The databases that are not in the folder of the program, each once. */
    static List<Path> outside(List<Path> databases, Path home) {
        List<Path> outside = new ArrayList<>();
        for (Path database : databases) {
            Path whole = database.toAbsolutePath().normalize();
            if (!whole.startsWith(home) && !outside.contains(whole) && ChessDatabase.isDatabase(whole)) {
                outside.add(whole);
            }
        }
        return outside;
    }

    /**
     * Where a database comes to: the games of a source to where the program keeps those now, under
     * the name its source knows it by - there it stays the database of its source -, any other
     * into the folder of databases.
     */
    static Path place(Path folder, Path sourcesBefore, Path sourcesNow, Path database) {
        return database.startsWith(sourcesBefore) ? sourcesNow.resolve(database.getFileName().toString()) : target(folder, database);
    }

    /** Where a database comes to: under its own name, or with a number if that name is taken. */
    static Path target(Path folder, Path database) {
        String name = database.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String first = dot > 0 ? name.substring(0, dot) : name, last = dot > 0 ? name.substring(dot) : "";
        Path target = folder.resolve(name);
        for (int n = 2; Files.exists(target); n++) {
            target = folder.resolve(first + "-" + n + last);
        }
        return target;
    }

    /**
     * Copies a database - a folder with its files - and, to move it, deletes the one it came from
     * once all of it is there. Says whether that was done: a database another program has open,
     * or one that is reached by a link, stays whole where it is.
     */
    static boolean bring(Path from, Path to, boolean move) throws IOException {
        // under another name until all of it is there: a copy that was cut short is never taken for a database
        Path part = to.resolveSibling(to.getFileName() + ".part");
        delete(part);
        try {
            copy(from.toRealPath(), part); // the database itself, should the path be a link to it
            if (!ChessDatabase.isDatabase(part)) {
                throw new IOException("not a database after copying");
            }
            Files.move(part, to);
        } catch (IOException | RuntimeException e) {
            delete(part); // half a database is none
            throw e;
        }
        if (!move) {
            return true;
        }
        if (Files.isSymbolicLink(from)) {
            return false;
        }
        // renamed first: that fails as a whole while anything of it is in use, and nothing is deleted then
        Path aside = from.resolveSibling(from.getFileName() + ".moved");
        try {
            Files.move(from, aside);
        } catch (IOException | RuntimeException e) {
            return false;
        }
        delete(aside);
        return !Files.exists(aside);
    }

    private static void copy(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.copy(file, to.resolve(from.relativize(file).toString()), java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void delete(Path folder) {
        if (!Files.exists(folder)) {
            return;
        }
        try {
            Files.walkFileTree(folder, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) throws IOException {
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException e) {
            // what could not be deleted stays where it is
        }
    }

    /** What a source remembers about its download - how far it got, the games it has - comes along with its database. */
    static void remembered(Path database, Path target, boolean moved) throws IOException {
        String name = database.getFileName().toString(), now = target.getFileName().toString();
        int dot = name.lastIndexOf('.'), dotNow = now.lastIndexOf('.');
        for (String kind : new String[] {".state", ".games"}) {
            Path from = database.resolveSibling((dot > 0 ? name.substring(0, dot) : name) + kind);
            if (Files.isRegularFile(from)) {
                Files.copy(from, target.resolveSibling((dotNow > 0 ? now.substring(0, dotNow) : now) + kind), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                if (moved) {
                    Files.deleteIfExists(from);
                }
            }
        }
    }

    /** Wherever a setting names a place that came into the folder - a database open, last chosen, the main one, of a game; an engine - it names the new place. */
    static void repoint(Preferences settings, Map<String, String> moved) throws BackingStoreException {
        if (moved.isEmpty()) {
            return;
        }
        for (String key : settings.keys()) {
            String value = settings.get(key, null), now = value;
            for (Map.Entry<String, String> entry : moved.entrySet()) {
                now = now == null ? null : PortablePreferences.swapped(now, entry.getKey(), entry.getValue());
            }
            if (now != null && !now.equals(value)) {
                try {
                    settings.put(key, now);
                } catch (RuntimeException e) { // too long with the new place in it: this one stays, the others go on
                    org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: the setting {} still names the old place", key, e);
                }
            }
        }
        for (String child : settings.childrenNames()) {
            repoint(settings.node(child), moved);
        }
    }
}

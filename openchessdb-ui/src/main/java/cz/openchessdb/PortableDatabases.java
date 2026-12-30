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
        if (home == null) {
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
        List<Path> outside = outside(known, home, cz.openchessdb.source.SourceList.systemDirectory());
        if (outside.isEmpty() || settings.getBoolean(ASKED, false)) {
            return named;
        }
        settings.putBoolean(ASKED, true);
        StringBuilder list = new StringBuilder();
        for (Path database : outside) {
            list.append("<br>&nbsp;&nbsp;").append(database.toString().replace("&", "&amp;").replace("<", "&lt;"));
        }
        Path folder = home.resolve("databases");
        Object[] choices = {t("portable.copy"), t("portable.move"), t("portable.leave")};
        int chosen = JOptionPane.showOptionDialog(null, t("portable.ask", list, folder), t("portable.title"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, choices, choices[0]);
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
                    Path target = target(folder, database);
                    boolean whole = bring(database, target, move);
                    done.put(database, target);
                    if (!whole) {
                        failed.add(t("portable.kept", database));
                    }
                } catch (IOException | RuntimeException e) {
                    failed.add(database + ": " + e.getMessage());
                    org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).warn("Portable: {} could not be brought into the folder of the program", database, e);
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
        try {
            repoint(settings, done);
            settings.flush();
        } catch (BackingStoreException | RuntimeException e) {
            // the databases are where they were for the program
        }
        for (int i = 0; i < remembered.size(); i++) {
            Path now = done.get(remembered.get(i).toAbsolutePath().normalize());
            if (now != null) {
                remembered.set(i, now);
            }
        }
        org.slf4j.LoggerFactory.getLogger(PortableDatabases.class).info("Portable: {} databases {} into {}", done.size(), move ? "moved" : "copied", folder);
        if (!failed.isEmpty()) {
            JOptionPane.showMessageDialog(null, t("portable.failed", String.join("\n", failed)), t("portable.title"), JOptionPane.WARNING_MESSAGE);
        }
        Path now = named == null ? null : done.get(named.toAbsolutePath().normalize());
        return now != null ? now : named;
    }

    /**
     * The databases that are not in the folder of the program, each once - but not those of the
     * sources the system keeps: these belong to their sources, which a database elsewhere would not.
     */
    static List<Path> outside(List<Path> databases, Path home, Path sources) {
        List<Path> outside = new ArrayList<>();
        for (Path database : databases) {
            Path whole = database.toAbsolutePath().normalize();
            if (!whole.startsWith(home) && !whole.startsWith(sources.toAbsolutePath().normalize()) && !outside.contains(whole)
                    && ChessDatabase.isDatabase(whole)) {
                outside.add(whole);
            }
        }
        return outside;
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
        try {
            copy(from.toRealPath(), to); // the database itself, should the path be a link to it
            if (!ChessDatabase.isDatabase(to)) {
                throw new IOException("not a database after copying");
            }
        } catch (IOException | RuntimeException e) {
            delete(to); // half a database is none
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
                Files.copy(file, to.resolve(from.relativize(file).toString()));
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

    /** Wherever a setting names a database that came into the folder - open, last chosen, the main one, of a game - it names the new place. */
    static void repoint(Preferences settings, Map<Path, Path> moved) throws BackingStoreException {
        if (moved.isEmpty()) {
            return;
        }
        for (String key : settings.keys()) {
            String value = settings.get(key, null), now = value;
            for (Map.Entry<Path, Path> entry : moved.entrySet()) {
                now = now == null ? null : PortablePreferences.swapped(now, entry.getKey().toString(), entry.getValue().toString());
            }
            if (now != null && !now.equals(value)) {
                settings.put(key, now);
            }
        }
        for (String child : settings.childrenNames()) {
            repoint(settings.node(child), moved);
        }
    }
}

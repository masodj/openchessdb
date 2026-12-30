package cz.openchessdb.ui;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/** The databases that were open lately, the latest first: to open one again without looking for it. */
final class RecentDatabases {
    static final int MOST = 10;
    private static final String PREFERENCE = "recentDatabases";

    private RecentDatabases() {}

    static List<Path> list() {
        List<Path> paths = new ArrayList<>();
        try {
            for (String line : Preferences.userRoot().node("cz/openchessdb").get(PREFERENCE, "").split("\n")) {
                if (!line.isBlank()) {
                    paths.add(Path.of(line));
                }
            }
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
        return paths;
    }

    /** The database was opened: it is the latest now. */
    static void add(Path database) {
        Path whole = database.toAbsolutePath().normalize();
        List<Path> paths = list();
        paths.remove(whole);
        paths.add(0, whole);
        StringBuilder text = new StringBuilder();
        for (Path path : paths.subList(0, Math.min(MOST, paths.size()))) {
            text.append(text.isEmpty() ? "" : "\n").append(path);
        }
        try {
            Preferences.userRoot().node("cz/openchessdb").put(PREFERENCE, text.toString());
        } catch (RuntimeException e) {
            // for this session only
        }
    }
}

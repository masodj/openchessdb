package cz.technecium.openchessdb.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/** The engines the user has set up, kept in the user's preferences. */
public final class EngineList {
    private static final String ENGINES = "engines";
    /** Where the single engine of earlier versions was remembered. */
    private static final String OLD_ENGINE_PATH = "enginePath";
    private static final String[] USUAL_PLACES = {"/opt/homebrew/bin/stockfish", "/usr/local/bin/stockfish",
            "/usr/bin/stockfish", "/usr/games/stockfish"};

    private EngineList() {}

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }

    /**
     * The engines set up by the user. If none ever were, a Stockfish found on this machine is offered,
     * so that the kibitzer works without any setting up where that is possible.
     */
    public static List<EngineConfig> load() {
        String saved = null, old = null;
        try {
            saved = preferences().get(ENGINES, null);
            old = preferences().get(OLD_ENGINE_PATH, null);
        } catch (RuntimeException e) {
            // no preferences: as if nothing was ever saved
        }
        if (saved != null) {
            return parse(saved);
        }
        List<EngineConfig> found = new ArrayList<>();
        String path = old != null && new File(old).canExecute() ? old : findStockfish();
        if (path != null) {
            found.add(new EngineConfig(nameOf(path), path, EngineConfig.defaultThreads(), EngineConfig.DEFAULT_HASH_MB));
        }
        return found;
    }

    public static void save(List<EngineConfig> engines) {
        try {
            preferences().put(ENGINES, format(engines));
        } catch (RuntimeException e) {
            // they will have to be set up again next time
        }
    }

    /** One engine per line: name, path, threads and hash separated by tabs. */
    static String format(List<EngineConfig> engines) {
        StringBuilder sb = new StringBuilder();
        for (EngineConfig e : engines) {
            sb.append(clean(e.name())).append('\t').append(clean(e.path())).append('\t')
                    .append(e.threads()).append('\t').append(e.hashMb()).append('\n');
        }
        return sb.toString();
    }

    static List<EngineConfig> parse(String text) {
        List<EngineConfig> engines = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t");
            if (f.length < 2 || f[1].isBlank()) {
                continue;
            }
            engines.add(new EngineConfig(f[0], f[1], number(f, 2, EngineConfig.defaultThreads()),
                    number(f, 3, EngineConfig.DEFAULT_HASH_MB)));
        }
        return engines;
    }

    private static int number(String[] fields, int i, int otherwise) {
        try {
            return i < fields.length ? Math.max(1, Integer.parseInt(fields[i].trim())) : otherwise;
        } catch (NumberFormatException e) {
            return otherwise;
        }
    }

    private static String clean(String s) {
        return s.replace('\t', ' ').replace('\n', ' ').trim();
    }

    /** A name for an engine of which only the program is known: the file name without its extension, capitalized. */
    public static String nameOf(String path) {
        String file = new File(path).getName();
        int dot = file.lastIndexOf('.');
        if (dot > 0) {
            file = file.substring(0, dot);
        }
        return file.isEmpty() ? path : Character.toUpperCase(file.charAt(0)) + file.substring(1);
    }

    private static String findStockfish() {
        for (String place : USUAL_PLACES) {
            if (new File(place).canExecute()) {
                return place;
            }
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                for (String name : new String[] {"stockfish", "stockfish.exe"}) {
                    File f = new File(dir, name);
                    if (f.isFile() && f.canExecute()) {
                        return f.getPath();
                    }
                }
            }
        }
        return null;
    }
}

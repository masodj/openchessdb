package cz.technecium.openchessdb.engine;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;

/** The engines the user has set up, kept in the user's preferences. */
public final class EngineList {
    private static final String ENGINES = "engines";
    /** A value of the preferences holds 8192 characters at most; a longer list goes on under "engines.1", "engines.2" ... */
    static final int PIECE = 8000;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(EngineList.class);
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
            for (int i = 1; saved != null; i++) {
                String more = preferences().get(ENGINES + "." + i, null);
                if (more == null) {
                    break;
                }
                saved += more;
            }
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

    /** Remembers the engines; false if that failed, and they will have to be set up again next time. */
    public static boolean save(List<EngineConfig> engines) {
        try {
            Preferences preferences = preferences();
            List<String> pieces = pieces(format(engines));
            for (int i = 0; i < pieces.size(); i++) {
                preferences.put(i == 0 ? ENGINES : ENGINES + "." + i, pieces.get(i));
            }
            for (int i = pieces.size(); preferences.get(ENGINES + "." + i, null) != null; i++) {
                preferences.remove(ENGINES + "." + i); // left from a longer list
            }
            preferences.flush();
            return true;
        } catch (RuntimeException | java.util.prefs.BackingStoreException e) {
            LOG.warn("The engines could not be saved", e);
            return false;
        }
    }

    /** A text cut into pieces that each fit a value of the preferences; one piece, maybe empty, at least. */
    static List<String> pieces(String text) {
        List<String> pieces = new ArrayList<>();
        for (int at = 0; at < text.length() || pieces.isEmpty(); at += PIECE) {
            pieces.add(text.substring(at, Math.min(text.length(), at + PIECE)));
        }
        return pieces;
    }

    /**
     * One engine per line, its fields separated by tabs: name, path, threads, hash, the folder of the tablebases,
     * 1 if they keep to the fifty-move rule and 0 if not, and then the further options, one a field.
     */
    static String format(List<EngineConfig> engines) {
        StringBuilder sb = new StringBuilder();
        for (EngineConfig e : engines) {
            sb.append(clean(e.name())).append('\t').append(clean(e.path())).append('\t')
                    .append(e.threads()).append('\t').append(e.hashMb()).append('\t')
                    .append(clean(e.tablebases())).append('\t').append(e.fiftyMoves() ? 1 : 0);
            for (String option : e.options()) {
                if (!clean(option).isEmpty()) {
                    sb.append('\t').append(clean(option));
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** The engines of a saved text; a line of an earlier version ends with the hash. */
    static List<EngineConfig> parse(String text) {
        List<EngineConfig> engines = new ArrayList<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 2 || f[1].isBlank()) {
                continue;
            }
            List<String> options = new ArrayList<>();
            for (int i = 6; i < f.length; i++) {
                if (!f[i].isBlank()) {
                    options.add(f[i].trim());
                }
            }
            engines.add(new EngineConfig(f[0], f[1], number(f, 2, EngineConfig.defaultThreads()),
                    number(f, 3, EngineConfig.DEFAULT_HASH_MB), f.length > 4 ? f[4] : "",
                    f.length <= 5 || !f[5].trim().equals("0"), options));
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

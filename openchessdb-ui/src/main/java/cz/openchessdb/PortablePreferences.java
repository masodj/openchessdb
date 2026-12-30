package cz.openchessdb;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/**
 * The settings of a program that runs the portable way: kept in one file beside the program,
 * not in the registry or the folders of the user. A path into the folder of the program is
 * written with <code>${app}</code> in the place of that folder, so that a database or an engine
 * kept there is found again when the folder is on another disc or another computer.
 */
public final class PortablePreferences implements PreferencesFactory {
    private static final String APP = "${app}";
    private static final char SEPARATOR = '|';
    private static final long WAIT_MILLIS = 500;

    private static volatile Path file;
    private static volatile String home = "";
    private static volatile Node user = new Node(null, ""), system = new Node(null, "");
    private static final AtomicBoolean WAITING = new AtomicBoolean();
    private static boolean hooked;
    /** The settings of the computer were taken over, or looked for and not there: not to be done again. */
    private static boolean adopted;
    private static final String ADOPTED = "adopted";
    /** The file as this program last read or wrote it: what it changed since is what differs from that. */
    private static Map<String, String> known = Map.of();

    /** Reads the settings from the file - none if it is not there yet - and keeps them there from now on. */
    static synchronized void use(Path settings, Path folder) throws IOException {
        Properties kept = new Properties();
        if (Files.exists(settings)) {
            try (Reader in = Files.newBufferedReader(settings, StandardCharsets.UTF_8)) {
                kept.load(in);
            }
        } else {
            Files.createDirectories(settings.toAbsolutePath().getParent());
            Files.writeString(settings, ""); // fails here, not later, where the folder cannot be written to
        }
        adopted = kept.containsKey(ADOPTED);
        Map<String, String> read = new TreeMap<>();
        for (String name : kept.stringPropertyNames()) {
            read.put(name, kept.getProperty(name));
        }
        known = read;
        // without the separator the root of a disc ends with: E: and not E:\\, so that E:\\games is ${app}\\games
        String where = folder.toAbsolutePath().normalize().toString();
        while (where.endsWith("/") || where.endsWith("\\")) {
            where = where.substring(0, where.length() - 1);
        }
        Node root = new Node(null, "");
        for (String name : kept.stringPropertyNames()) {
            int cut = name.lastIndexOf(SEPARATOR);
            if (cut < 0) {
                continue;
            }
            Node node = root;
            for (String part : name.substring(0, cut).split("/")) {
                if (!part.isEmpty()) {
                    node = node.children.computeIfAbsent(part, node::child);
                }
            }
            node.values.put(name.substring(cut + 1), kept.getProperty(name).replace(APP, where));
        }
        file = settings;
        home = where;
        user = root;
        system = new Node(null, "");
        if (!hooked) {
            hooked = true;
            Runtime.getRuntime().addShutdownHook(new Thread(PortablePreferences::save, "settings"));
        }
    }

    /** Whether the settings the program gets are these: they are only if nothing asked for settings before these were named. */
    static boolean inUse() {
        return Preferences.userRoot() == user;
    }

    /** Whether the settings of the computer are still to be taken over. */
    static synchronized boolean toAdopt() {
        return !adopted;
    }

    /**
     * A text with the folder of the program in its paths replaced by the mark for it - only where
     * the folder is a whole part of a path: D:\OpenChessDB-old is another folder than D:\OpenChessDB.
     */
    static String marked(String text, String folder) {
        return swapped(text, folder, APP);
    }

    /** A text with a folder in its paths replaced by another, only where the folder is a whole part of a path. */
    static String swapped(String text, String folder, String other) {
        if (folder.isEmpty()) {
            return text;
        }
        StringBuilder out = new StringBuilder();
        int from = 0;
        for (int at; (at = text.indexOf(folder, from)) >= 0; ) {
            int end = at + folder.length();
            char before = at == 0 ? '\n' : text.charAt(at - 1), after = end == text.length() ? '\n' : text.charAt(end);
            boolean whole = !Character.isLetterOrDigit(before) && before != '/' && before != '\\' && before != '.' && before != '-' && before != '_'
                    && (after == '/' || after == '\\' || after == '\n' || after == '\r' || after == '\t' || after == '|' || after == ';' || after == '"');
            out.append(text, from, at).append(whole ? other : folder);
            from = end;
        }
        return out.append(text.substring(from)).toString();
    }

    /**
     * Takes the settings over from where they were kept before the program ran the portable way;
     * those stay as they are. Says how many settings were taken.
     */
    static int adopt(Preferences earlier) throws java.util.prefs.BackingStoreException {
        // the settings of the program, and those it had under its earlier names: the start takes the latest of them
        int taken = 0;
        java.util.List<String> places = new java.util.ArrayList<>(java.util.List.of(OpenChessDB.SETTINGS));
        places.addAll(OpenChessDB.EARLIER_SETTINGS);
        // While they are read, the settings of the system are the settings of the user for whoever asks:
        // a node of the registry takes itself for one of the user only if its root is the one handed out
        // as such, and looks under the settings of the whole machine otherwise.
        lent = earlier;
        try {
            for (String place : places) {
                if (earlier.nodeExists(place)) {
                    taken += copy(earlier.node(place), user.node(place));
                }
            }
        } finally {
            lent = null;
        }
        synchronized (PortablePreferences.class) {
            adopted = true;
        }
        save();
        return taken;
    }

    private static int copy(Preferences from, Preferences to) throws java.util.prefs.BackingStoreException {
        int taken = 0;
        for (String key : from.keys()) {
            String value = from.get(key, null);
            // what was set here since is not undone; what is of a portable program is of that one, not of this
            if (value != null && !key.startsWith("portable.") && to.get(key, null) == null) {
                to.put(key, value);
                taken++;
            }
        }
        for (String child : from.childrenNames()) {
            taken += copy(from.node(child), to.node(child));
        }
        return taken;
    }

    /** Why the settings of the system could not be reached, for the log. */
    static Throwable unreachable;

    /** The settings as the system keeps them, whatever {@link Preferences} hands out; null if they cannot be reached. */
    static Preferences ofTheSystem(String os) {
        String system = os.toLowerCase();
        String factory = system.contains("win") ? "java.util.prefs.WindowsPreferencesFactory"
                : system.contains("mac") ? "java.util.prefs.MacOSXPreferencesFactory" : "java.util.prefs.FileSystemPreferencesFactory";
        try {
            java.lang.reflect.Constructor<?> maker = Class.forName(factory).getDeclaredConstructor();
            maker.setAccessible(true); // the launcher opens the package for this; a program started otherwise goes without
            return ((PreferencesFactory) maker.newInstance()).userRoot();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            unreachable = e;
            return null;
        }
    }

    /** The settings of the system, for as long as they are being taken over; see {@link #adopt}. */
    private static volatile Preferences lent;

    @Override
    public Preferences userRoot() {
        Preferences other = lent;
        return other != null ? other : user;
    }

    @Override
    public Preferences systemRoot() {
        return system;
    }

    /** Writes the file a moment after a setting changed: many change at once. */
    private static void changed() {
        if (file != null && WAITING.compareAndSet(false, true)) {
            Thread writer = new Thread(() -> {
                try {
                    Thread.sleep(WAIT_MILLIS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                save();
            }, "settings");
            writer.setDaemon(true);
            writer.start();
        }
    }

    /**
     * Writes the settings. Another program running from the same folder may have written since:
     * the file is read again, and only what this one changed since it last read or wrote goes on top.
     */
    static synchronized void save() {
        WAITING.set(false);
        Path target = file;
        if (target == null) {
            return;
        }
        Map<String, String> mine = new TreeMap<>();
        user.collect(mine);
        if (adopted) {
            mine.put(ADOPTED, "true");
        }
        Map<String, String> all = new TreeMap<>(); // in order: a file that can be read and compared
        try {
            Properties there = new Properties();
            if (Files.exists(target)) {
                try (Reader in = Files.newBufferedReader(target, StandardCharsets.UTF_8)) {
                    there.load(in);
                }
            }
            for (String name : there.stringPropertyNames()) {
                all.put(name, there.getProperty(name));
            }
            for (Map.Entry<String, String> entry : mine.entrySet()) {
                if (!entry.getValue().equals(known.get(entry.getKey()))) {
                    all.put(entry.getKey(), entry.getValue()); // set or changed here
                }
            }
            for (String name : known.keySet()) {
                if (!mine.containsKey(name)) {
                    all.remove(name); // removed here
                }
            }
            StringBuilder text = new StringBuilder("# OpenChessDB, settings of the portable program\n");
            for (Map.Entry<String, String> entry : all.entrySet()) {
                text.append(escaped(entry.getKey(), true)).append('=').append(escaped(entry.getValue(), false)).append('\n');
            }
            Path part = target.resolveSibling(target.getFileName() + ".part");
            Files.writeString(part, text, StandardCharsets.UTF_8);
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            known = mine;
        } catch (IOException | RuntimeException e) {
            // the settings hold for this session only
        }
    }

    /** A name or a value as a file of properties has it. */
    private static String escaped(String text, boolean name) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                case '\f' -> out.append("\\f");
                case '=', ':', '#', '!' -> out.append(name || i == 0 ? "\\" : "").append(c);
                case ' ' -> out.append(name || i == 0 ? "\\ " : " ");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static final class Node extends AbstractPreferences {
        private final Map<String, String> values = new ConcurrentHashMap<>();
        private final Map<String, Node> children = new ConcurrentHashMap<>();

        Node(AbstractPreferences parent, String name) {
            super(parent, name);
        }

        Node child(String name) {
            return new Node(this, name);
        }

        void collect(Map<String, String> all) {
            String path = absolutePath();
            for (Map.Entry<String, String> value : values.entrySet()) {
                String text = value.getValue();
                all.put(path + SEPARATOR + value.getKey(), marked(text, home));
            }
            for (Node child : children.values()) {
                child.collect(all);
            }
        }

        @Override
        protected void putSpi(String key, String value) {
            if (!value.equals(values.put(key, value))) {
                changed();
            }
        }

        @Override
        protected String getSpi(String key) {
            return values.get(key);
        }

        @Override
        protected void removeSpi(String key) {
            if (values.remove(key) != null) {
                changed();
            }
        }

        @Override
        protected void removeNodeSpi() {
            if (parent() instanceof Node above) {
                above.children.remove(name());
            }
            changed();
        }

        @Override
        protected String[] keysSpi() {
            return values.keySet().toArray(new String[0]);
        }

        @Override
        protected String[] childrenNamesSpi() {
            return children.keySet().toArray(new String[0]);
        }

        @Override
        protected AbstractPreferences childSpi(String name) {
            return children.computeIfAbsent(name, this::child);
        }

        @Override
        protected void syncSpi() {
        }

        @Override
        protected void flushSpi() {
            save();
        }
    }
}

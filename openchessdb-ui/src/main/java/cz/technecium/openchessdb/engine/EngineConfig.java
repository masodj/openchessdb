package cz.technecium.openchessdb.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * An engine the user has set up: what to call it, which program to run, how much of the machine to give it
 * and what else to tell it when it starts.
 *
 * @param name        the name shown in the application
 * @param path        the engine program
 * @param threads     the UCI option Threads
 * @param hashMb      the UCI option Hash, in megabytes
 * @param tablebases  the folder with Syzygy tablebases on this computer - several folders are separated as in a
 *                    path of the system -, or an empty text for none
 * @param fiftyMoves  whether the tablebases keep to the fifty-move rule; studies and correspondence chess do without it
 * @param options     further options, as the user wrote them: see {@link #command}
 */
public record EngineConfig(String name, String path, int threads, int hashMb, String tablebases, boolean fiftyMoves,
        List<String> options) {
    public static final int DEFAULT_HASH_MB = 128;

    public EngineConfig {
        tablebases = folders(tablebases);
        options = List.copyOf(options);
    }

    /**
     * The folders of the tablebases as the engine wants them: each without spaces around it, none empty,
     * with the separator of the system's paths between them. An engine takes every character for a part
     * of the folder's name, a space after the separator too.
     */
    public static String folders(String text) {
        List<String> folders = new ArrayList<>();
        if (text != null) {
            for (String folder : text.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
                if (!folder.isBlank()) {
                    folders.add(folder.trim());
                }
            }
        }
        return String.join(java.io.File.pathSeparator, folders);
    }

    /** An engine with no tablebases and no further options. */
    public EngineConfig(String name, String path, int threads, int hashMb) {
        this(name, path, threads, hashMb, "", true, List.of());
    }

    /** A sensible share of the processor for one engine: half of it, so that a second engine and the application still have room. */
    public static int defaultThreads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    /**
     * What the engine is told once it has started, after its threads and hash: the tablebases and the further
     * options, each as a "setoption" command of UCI. An engine that does not know an option leaves it alone.
     */
    public List<String> setup() {
        List<String> commands = new ArrayList<>();
        if (!tablebases.isEmpty()) {
            commands.add("setoption name SyzygyPath value " + tablebases);
            if (!fiftyMoves) {
                commands.add("setoption name Syzygy50MoveRule value false");
            }
        }
        for (String option : options) {
            String command = command(option);
            if (command != null) {
                commands.add(command);
            }
        }
        return commands;
    }

    /**
     * The "setoption" command for a line the user wrote, or null if the line says nothing. A line is
     * "Name = value", the name alone for an option that is a button, or a whole "setoption" command, taken
     * as it is; an empty line and one that begins with # are left out. Nothing else can be made of a line,
     * so that no line can upset the conversation with the engine.
     */
    public static String command(String line) {
        String text = line.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim();
        if (text.isEmpty() || text.startsWith("#")) {
            return null;
        }
        if (text.toLowerCase(Locale.ROOT).startsWith("setoption ")) {
            return "setoption " + text.substring(10).trim();
        }
        int equals = text.indexOf('=');
        if (equals < 0) {
            return "setoption name " + text;
        }
        String name = text.substring(0, equals).trim();
        // an empty value empties the option, as "SyzygyPath =" does
        return name.isEmpty() ? null : ("setoption name " + name + " value " + text.substring(equals + 1).trim()).trim();
    }

    @Override
    public String toString() {
        return name;
    }
}

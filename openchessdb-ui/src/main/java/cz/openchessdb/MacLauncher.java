package cz.openchessdb;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;

/**
 * Gives the application its own name in the Dock of macOS. A Java program started with
 * {@code java -jar} is called "java" there, and the only way to change that is the option
 * {@code -Xdock:name} on the command line of the Java machine - it cannot be set once the program
 * runs. So, on a Mac, a start without that option starts the application once more with it and
 * only waits for that second process.
 */
final class MacLauncher {
    private static final String RELAUNCHED = "openchessdb.relaunched";
    private static final String DOCK_NAME = "-Xdock:name=";
    /** For the portable program, which takes the settings of the computer over once. */
    static final String OPENS = "--add-opens=java.prefs/java.util.prefs=ALL-UNNAMED";

    private MacLauncher() {}

    /**
     * Must be called before anything touches the screen.
     *
     * @return true if the application now runs in a second process and this one only has to wait for it
     */
    static boolean relaunchedWithDockName(String[] args) {
        List<String> jvmArgs = ManagementFactory.getRuntimeMXBean().getInputArguments();
        String java = ProcessHandle.current().info().command().orElse(null);
        List<String> command = command(System.getProperty("os.name", ""), java, jvmArgs,
                System.getProperty("java.class.path"),
                // an application packaged by jpackage has its name from its bundle
                System.getProperty(RELAUNCHED) != null || System.getProperty("jpackage.app-path") != null, args);
        if (command == null) {
            return false;
        }
        try {
            Process child = new ProcessBuilder(command).inheritIO().start();
            // if this process is stopped (Ctrl+C, an IDE's stop button), the application goes with it
            Runtime.getRuntime().addShutdownHook(new Thread(child::destroy));
            int code = child.waitFor();
            Runtime.getRuntime().halt(code);
            return true;
        } catch (IOException e) {
            return false; // start here after all, as "java"
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        }
    }

    /**
     * The command that starts the application again with its name for the Dock, or null if that is
     * not needed or not possible: not a Mac, the name is given already, this is the second process
     * already, or a debugger is attached (it would not follow into the second process).
     */
    static List<String> command(String os, String java, List<String> jvmArgs, String classPath, boolean relaunched,
            String[] args) {
        if (!os.toLowerCase().contains("mac") || relaunched || java == null || classPath == null || classPath.isEmpty()) {
            return null;
        }
        List<String> command = new ArrayList<>();
        command.add(java);
        for (String arg : jvmArgs) {
            if (arg.startsWith(DOCK_NAME) || arg.startsWith("-agentlib:jdwp") || arg.startsWith("-Xrunjdwp")) {
                return null;
            }
            if (arg.startsWith("-javaagent:")) {
                continue; // an IDE's helper that talks to this process only
            }
            command.add(arg);
        }
        // what the manifest of a jar says is not read for a program started by its class
        if (!command.contains(OPENS)) {
            command.add(OPENS);
        }
        command.add(DOCK_NAME + "OpenChessDB");
        command.add("-D" + RELAUNCHED + "=true");
        command.add("-cp");
        command.add(classPath);
        command.add(OpenChessDB.class.getName());
        command.addAll(List.of(args));
        return command;
    }
}

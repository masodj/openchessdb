package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.Log;
import java.awt.Desktop;
import java.awt.Window;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.JOptionPane;

/** Tells the user that something went wrong unexpectedly, and where the log is that describes it. */
public final class CrashDialog {
    private CrashDialog() {}

    /** After an error nothing caught: says so, names the log file and offers to show it. */
    public static void show(Window owner, Throwable error) {
        String[] options = {t("crash.showLog"), t("crash.close")};
        int chosen = JOptionPane.showOptionDialog(owner, message(error), t("crash.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.ERROR_MESSAGE, null, options, options[1]);
        if (chosen == 0) {
            showLogFolder(owner);
        }
    }

    static String message(Throwable error) {
        String what = error.getClass().getSimpleName() + (error.getMessage() == null ? "" : ": " + error.getMessage());
        if (what.length() > 300) {
            what = what.substring(0, 300) + "…";
        }
        return t("crash.message", what, Log.file());
    }

    /** Opens the folder with the log files in the system's file manager; if that cannot be done, names it. */
    public static void showLogFolder(Window owner) {
        Path dir = Log.directory();
        try {
            Files.createDirectories(dir);
            Desktop.getDesktop().open(dir.toFile());
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(owner, t("log.location", dir), t("action.log"), JOptionPane.INFORMATION_MESSAGE);
        }
    }
}

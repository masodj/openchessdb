package cz.technecium.openchessdb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class LogTest {
    @Test
    void theLogGoesWhereEachSystemKeepsLogs() {
        assertEquals(Path.of("/Users/eva", "Library", "Logs", "OpenChessDB"), Log.defaultDirectory("Mac OS X", "/Users/eva", null, null));
        assertEquals(Path.of("C:\\Users\\eva\\AppData\\Local", "OpenChessDB", "logs"),
                Log.defaultDirectory("Windows 11", "C:\\Users\\eva", "C:\\Users\\eva\\AppData\\Local", null));
        assertEquals(Path.of("C:\\Users\\eva", "OpenChessDB", "logs"), Log.defaultDirectory("Windows 11", "C:\\Users\\eva", " ", null));
        assertEquals(Path.of("/home/eva", ".local", "state", "openchessdb"), Log.defaultDirectory("Linux", "/home/eva", null, null));
        assertEquals(Path.of("/data/state", "openchessdb"), Log.defaultDirectory("Linux", "/home/eva", null, "/data/state"));
    }

    @Test
    void uncaughtErrorsReachTheHandler() throws Exception {
        Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Throwable[] told = new Throwable[1];
        try {
            Log.catchUncaught(e -> told[0] = e);
            IllegalStateException boom = new IllegalStateException("boom");
            Thread t = new Thread(() -> {
                throw boom;
            }, "test-crash");
            t.start();
            t.join();
            assertSame(boom, told[0]);

            // an error that keeps coming is reported only a few times a minute
            int[] reports = {0};
            Log.catchUncaught(e -> reports[0]++);
            for (int i = 0; i < 100; i++) {
                Thread again = new Thread(() -> {
                    throw boom;
                }, "test-crash-" + i);
                again.start();
                again.join();
            }
            assertTrue(reports[0] >= 1 && reports[0] <= Log.UNCAUGHT_PER_MINUTE, "reports: " + reports[0]);
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before);
        }
    }

    @Test
    void theCrashMessageNamesTheErrorAndTheLogFile() {
        Texts.setLanguage(java.util.Locale.ENGLISH);
        String message = cz.technecium.openchessdb.ui.CrashDialogAccess.message(new IllegalStateException("x".repeat(1000)));
        assertTrue(message.contains("IllegalStateException: xxx"), message);
        assertTrue(message.contains(Log.file().toString()), message);
        assertTrue(message.length() < 800, "a long error text is cut");
    }
}

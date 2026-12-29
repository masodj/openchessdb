package cz.openchessdb;

import org.junit.jupiter.api.Assumptions;

/**
 * The service of the lessons for a test, on a port of its own. The service is a module of its
 * own (openchessdb-cloud) that a build may leave out - {@code -DskipCloud}, as the packages of
 * a release are built -: it is therefore found by its name, and a test that needs it is skipped
 * where it is not there.
 */
public final class TrialLessons implements AutoCloseable {
    private final AutoCloseable server;
    private final int port;

    private TrialLessons(AutoCloseable server, int port) {
        this.server = server;
        this.port = port;
    }

    /** Starts the service, or skips the test that asks for it if the build is without the service. */
    public static TrialLessons start() throws Exception {
        Class<?> type = null;
        try {
            type = Class.forName("cz.openchessdb.cloud.LessonServer");
        } catch (ClassNotFoundException e) {
            Assumptions.abort("built without the service of the lessons (-DskipCloud)");
        }
        Object server = type.getConstructor(String.class, int.class).newInstance("127.0.0.1", 0);
        return new TrialLessons((AutoCloseable) server, (Integer) type.getMethod("port").invoke(server));
    }

    public int port() {
        return port;
    }

    @Override
    public void close() throws Exception {
        server.close();
    }
}

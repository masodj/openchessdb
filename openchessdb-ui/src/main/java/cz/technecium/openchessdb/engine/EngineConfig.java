package cz.technecium.openchessdb.engine;

/**
 * An engine the user has set up: what to call it, which program to run and how much of the machine to give it.
 *
 * @param name    the name shown in the application
 * @param path    the engine program
 * @param threads the UCI option Threads
 * @param hashMb  the UCI option Hash, in megabytes
 */
public record EngineConfig(String name, String path, int threads, int hashMb) {
    public static final int DEFAULT_HASH_MB = 128;

    /** A sensible share of the processor for one engine: half of it, so that a second engine and the application still have room. */
    public static int defaultThreads() {
        return Math.max(1, Runtime.getRuntime().availableProcessors() / 2);
    }

    @Override
    public String toString() {
        return name;
    }
}

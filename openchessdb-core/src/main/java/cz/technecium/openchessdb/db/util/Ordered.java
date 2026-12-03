package cz.technecium.openchessdb.db.util;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Runs tasks on all cores but hands their results to a single consumer in submission order. */
public final class Ordered {
    private Ordered() {}

    public interface Sink<T> {
        void accept(T result) throws IOException;
    }

    /**
     * @param maxPending how many tasks may be queued or finished-but-unconsumed at once (bounds memory)
     */
    public static <T> void run(Iterator<Callable<T>> tasks, int maxPending, Sink<T> sink) throws IOException {
        int threads = Runtime.getRuntime().availableProcessors();
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "openchessdb-core-worker");
            t.setDaemon(true);
            return t;
        });
        ArrayDeque<Future<T>> pending = new ArrayDeque<>();
        try {
            while (tasks.hasNext()) {
                pending.add(pool.submit(tasks.next()));
                if (pending.size() >= maxPending) {
                    sink.accept(get(pending.poll()));
                }
            }
            while (!pending.isEmpty()) {
                sink.accept(get(pending.poll()));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    public static int defaultPending() {
        return Runtime.getRuntime().availableProcessors() * 4;
    }

    private static <T> T get(Future<T> f) throws IOException {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted", e);
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof IOException io) throw io;
            if (c instanceof RuntimeException rt) throw rt;
            if (c instanceof Error err) throw err;
            throw new IOException(c);
        }
    }
}

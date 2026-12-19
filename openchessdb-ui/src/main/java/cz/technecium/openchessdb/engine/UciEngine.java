package cz.technecium.openchessdb.engine;

import static cz.technecium.openchessdb.Texts.t;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A chess engine that speaks UCI (Stockfish and most others), run as a separate process and used
 * for one thing: analysing a position until told to analyse another one or to stop.
 *
 * <p>The engine is asked to "go infinite". Switching to another position first stops the running
 * search and waits for the engine's "bestmove", so that lines of the old search are never taken for
 * lines of the new one. {@link Listener} methods are called on the engine's reader thread.
 */
public final class UciEngine implements AutoCloseable {
    public interface Listener {
        /** A new or improved line for the position given by its FEN (the one passed to {@link #analyse}). */
        void line(String fen, EngineLine line);

        /** The engine process ended unexpectedly. */
        void died(String reason);

        /**
         * What the engine says of itself and of its options before it finds its first line of play, for
         * example how many tablebase files it found, or that it does not know an option.
         */
        default void said(String text) {}
    }

    private static final int HANDSHAKE_SECONDS = 15;

    /**
     * How text goes to an engine and comes from it: as the system writes it. An engine takes the names of
     * files - its tablebases - as the system gives them to programs, which on Windows is not UTF-8.
     */
    static java.nio.charset.Charset charset() {
        try {
            String system = System.getProperty("native.encoding");
            return system == null ? StandardCharsets.UTF_8 : java.nio.charset.Charset.forName(system);
        } catch (RuntimeException e) {
            return StandardCharsets.UTF_8;
        }
    }

    private final Process process;
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(UciEngine.class);
    private final BufferedWriter out;
    private final Listener listener;
    private final CountDownLatch ready = new CountDownLatch(1);
    private volatile String name = "Engine";
    private volatile boolean closing;
    private volatile boolean uciOk;
    private volatile boolean knowsChess960;
    /** The first lines the program wrote before it said it is an engine: what a program that is none says for itself. */
    private final StringBuffer greeting = new StringBuffer();
    /** A line of play was found: what the engine says from then on is about its search, and is not passed on. */
    private volatile boolean found;

    // guarded by this
    private String searching;      // FEN being searched, or null
    private boolean stopSent;      // "stop" was sent for it and its "bestmove" has not arrived yet
    private boolean hasPending;    // a request is waiting for that "bestmove"
    private String pending;        // the waiting request: a FEN, or null for "just stop"
    private int lines = 1;
    private boolean linesChanged = true;
    /** What the engine was last told about Chess960 castling; null before the first search. */
    private Boolean chess960;

    private UciEngine(Process process, Listener listener) {
        this.process = process;
        this.listener = listener;
        this.out = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), charset()));
    }

    /**
     * Starts the engine and waits until it has identified itself.
     *
     * @param command the executable and its arguments
     * @throws IOException if it cannot be started or does not answer like a UCI engine
     */
    public static UciEngine start(List<String> command, Listener listener) throws IOException {
        return start(command, EngineConfig.defaultThreads(), EngineConfig.DEFAULT_HASH_MB, listener);
    }

    /**
     * Starts the engine and waits until it has identified itself.
     *
     * @param command the executable and its arguments
     * @param threads the UCI option Threads
     * @param hashMb  the UCI option Hash, in megabytes
     * @throws IOException if it cannot be started or does not answer like a UCI engine
     */
    public static UciEngine start(List<String> command, int threads, int hashMb, Listener listener) throws IOException {
        return start(command, threads, hashMb, List.of(), listener);
    }

    /**
     * Starts the engine and waits until it has identified itself.
     *
     * @param command the executable and its arguments
     * @param threads the UCI option Threads
     * @param hashMb  the UCI option Hash, in megabytes
     * @param setup   what else to tell it before it is used: the commands of {@link EngineConfig#setup}
     * @throws IOException if it cannot be started or does not answer like a UCI engine
     */
    public static UciEngine start(List<String> command, int threads, int hashMb, List<String> setup, Listener listener)
            throws IOException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        UciEngine engine = new UciEngine(process, listener);
        Thread reader = new Thread(engine::read, "uci-engine-reader");
        reader.setDaemon(true);
        reader.start();
        try {
            try {
                engine.send("uci");
            } catch (IOException e) {
                engine.ready.await(2, TimeUnit.SECONDS); // it quit at once: what it said on the way is still being read
                throw new IOException(engine.notUci(), e);
            }
            if (!engine.ready.await(HANDSHAKE_SECONDS, TimeUnit.SECONDS) || !engine.uciOk) {
                throw new IOException(engine.notUci());
            }
            // Harmless for an engine that does not know these options.
            engine.send("setoption name Threads value " + Math.max(1, threads));
            engine.send("setoption name Hash value " + Math.max(1, hashMb));
            for (String option : setup) {
                if (option.startsWith("setoption ")) { // nothing else belongs here
                    engine.send(option);
                }
            }
            engine.send("isready");
            return engine;
        } catch (IOException | RuntimeException e) {
            engine.close();
            throw e;
        } catch (InterruptedException e) {
            engine.close();
            Thread.currentThread().interrupt();
            throw new IOException(t("engine.interrupted"));
        }
    }

    /** The engine's name as it reports it, e.g. "Stockfish 17.1". */
    public String name() {
        return name;
    }

    /** Whether the engine can analyse Chess960 positions: it offered the option UCI_Chess960 when it started. */
    public boolean knowsChess960() {
        return knowsChess960;
    }

    /** How many best lines to report (UCI MultiPV); takes effect at once, restarting a running search. */
    public synchronized void setLines(int n) {
        if (n != lines) {
            lines = Math.max(1, n);
            linesChanged = true;
            if (searching != null) {
                analyse(hasPending ? pending : searching);
            }
        }
    }

    /** Analyses the position until the next call; null stops the analysis. */
    public synchronized void analyse(String fen) {
        hasPending = true;
        pending = fen;
        if (searching == null) {
            startPending();
        } else if (!stopSent) {
            stopSent = true;
            sendQuietly("stop");
        }
    }

    private void startPending() {
        if (!hasPending) {
            return;
        }
        hasPending = false;
        if (pending == null) {
            return;
        }
        if (linesChanged) {
            sendQuietly("setoption name MultiPV value " + lines);
            linesChanged = false;
        }
        searching = pending;
        stopSent = false;
        boolean frc = isChess960(searching);
        if (chess960 == null ? frc : chess960 != frc) {
            // castling is then written as the king taking its rook, by the engine and by us
            sendQuietly("setoption name UCI_Chess960 value " + frc);
            chess960 = frc;
        }
        sendQuietly("position fen " + searching);
        sendQuietly("go infinite");
    }

    private void read() {
        String reason = t("engine.stopped");
        try (BufferedReader in = new BufferedReader(new InputStreamReader(process.getInputStream(), charset()))) {
            for (String line; (line = in.readLine()) != null; ) {
                handle(line.trim());
            }
        } catch (IOException | RuntimeException e) {
            reason = t("engine.stoppedWith", String.valueOf(e.getMessage()));
        }
        ready.countDown();
        if (!closing && uciOk) { // before the handshake is done, start() reports the failure itself
            listener.died(reason);
        }
    }

    /** That the program is no engine, with what it wrote instead. */
    private String notUci() {
        return greeting.length() == 0 ? t("engine.notUci") : t("engine.notUci") + ": " + greeting;
    }

    private void handle(String line) {
        if (!uciOk && !line.isEmpty() && greeting.length() < 600) {
            greeting.append(greeting.length() == 0 ? "" : " | ").append(line, 0, Math.min(line.length(), 300));
        }
        if (line.startsWith("id name ")) {
            name = line.substring(8).trim();
        } else if (line.startsWith("option name UCI_Chess960")) {
            knowsChess960 = true;
        } else if (line.equals("uciok")) {
            uciOk = true;
            ready.countDown();
        } else if (line.startsWith("bestmove")) {
            synchronized (this) {
                searching = null;
                stopSent = false;
                startPending();
            }
        } else if (line.startsWith("info ")) {
            String fen;
            synchronized (this) {
                fen = stopSent ? null : searching; // after "stop" the remaining lines belong to an abandoned search
            }
            EngineLine parsed = fen == null ? null : parseInfo(line);
            if (parsed != null) {
                found = true;
                listener.line(fen, parsed);
            } else if (!found && line.startsWith("info string ")) {
                say(line.substring(12).trim());
            }
        } else if (!found && line.startsWith("No such option")) {
            say(line); // Stockfish, of an option it was given and does not have
        }
    }

    private void say(String text) {
        if (!text.isEmpty() && uciOk) {
            LOG.info("Engine {} says: {}", name, text);
            listener.said(text);
        }
    }

    /** True if the castling rights of the FEN are given by the files of the rooks, as for a Chess960 position. */
    public static boolean isChess960(String fen) {
        String[] parts = fen.trim().split("\\s+");
        return parts.length > 2 && !parts[2].matches("[KQkq-]+");
    }

    /** Parses a UCI "info" line; null if it carries no line of play (e.g. "info string", "currmove"). */
    static EngineLine parseInfo(String line) {
        String[] tokens = line.split("\\s+");
        int rank = 1, depth = 0;
        Integer cp = null, mate = null;
        long nodes = 0, nps = 0;
        List<String> moves = null;
        try {
            for (int i = 1; i < tokens.length; i++) {
                switch (tokens[i]) {
                    case "depth" -> depth = Integer.parseInt(tokens[++i]);
                    case "multipv" -> rank = Integer.parseInt(tokens[++i]);
                    case "nodes" -> nodes = Long.parseLong(tokens[++i]);
                    case "nps" -> nps = Long.parseLong(tokens[++i]);
                    case "score" -> {
                        String kind = tokens[++i];
                        int value = Integer.parseInt(tokens[++i]);
                        if (kind.equals("cp")) {
                            cp = value;
                        } else if (kind.equals("mate")) {
                            mate = value;
                        }
                    }
                    case "lowerbound", "upperbound" -> {
                        return null; // an intermediate bound, soon followed by the exact score
                    }
                    case "string" -> {
                        return null;
                    }
                    case "pv" -> {
                        moves = new ArrayList<>(tokens.length - i - 1);
                        while (++i < tokens.length) {
                            moves.add(tokens[i]);
                        }
                    }
                    default -> {
                        // seldepth, time, hashfull, tbhits, wdl ...: skipped along with their values
                    }
                }
            }
        } catch (RuntimeException e) {
            return null; // not the format we know
        }
        if (moves == null || moves.isEmpty() || (cp == null && mate == null)) {
            return null;
        }
        return new EngineLine(rank, depth, cp, mate, List.copyOf(moves), nodes, nps);
    }

    private void send(String command) throws IOException {
        synchronized (out) {
            out.write(command);
            out.write('\n');
            out.flush();
        }
    }

    private void sendQuietly(String command) {
        try {
            send(command);
        } catch (IOException e) {
            // the reader thread notices the dead engine and reports it
        }
    }

    /**
     * Stops the engine process, and sees to it that it is gone: an engine is asked to quit, one
     * that does not is told to end, and one that still works on is killed. The same goes for the
     * processes it started - an engine behind a script that starts it is such a process - so that
     * nothing is left that keeps the processor busy.
     */
    @Override
    public void close() {
        closing = true;
        List<ProcessHandle> family;
        try {
            family = process.descendants().toList();
        } catch (RuntimeException e) {
            family = List.of(); // the system does not say: the engine itself is still seen to
        }
        sendQuietly("stop");
        sendQuietly("quit");
        try {
            out.close(); // no more to read: for an engine that waits for input, that is the end too
        } catch (IOException e) {
            // it is gone already
        }
        boolean interrupted = false;
        try {
            if (!process.waitFor(500, TimeUnit.MILLISECONDS)) {
                process.destroy();
                if (!process.waitFor(1000, TimeUnit.MILLISECONDS)) {
                    LOG.warn("Engine {} did not end when told to: killing it", name);
                    process.destroyForcibly();
                }
            }
        } catch (InterruptedException e) {
            process.destroyForcibly();
            interrupted = true;
        }
        for (ProcessHandle child : family) {
            if (child.isAlive()) {
                LOG.warn("A process started by engine {} worked on after it: killing it", name);
                child.destroyForcibly();
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}

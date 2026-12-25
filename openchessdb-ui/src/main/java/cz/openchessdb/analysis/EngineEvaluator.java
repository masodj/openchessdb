package cz.openchessdb.analysis;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.engine.UciEngine;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Evaluates positions with a UCI engine, giving it a fixed time for each. The engine stays the
 * same from one position to the next and keeps what it learnt.
 */
public final class EngineEvaluator implements Annotator.Evaluator, AutoCloseable {
    /** How much longer than asked an engine may take to come up with its first line. */
    private static final long PATIENCE = 15_000;

    private final long millis;
    private UciEngine engine;
    // guarded by this
    private String fen;
    private EngineLine[] latest = new EngineLine[0];
    private String died;

    private EngineEvaluator(long millis) {
        this.millis = millis;
    }

    /**
     * Starts the engine.
     *
     * @param millis how long it looks at each position
     * @throws IOException if it cannot be started or does not answer like a UCI engine
     */
    public static EngineEvaluator start(List<String> command, int threads, int hashMb, long millis) throws IOException {
        return start(command, threads, hashMb, List.of(), millis);
    }

    /**
     * Starts the engine.
     *
     * @param setup  what else the engine is told when it starts: its tablebases and further options
     * @param millis how long it looks at each position
     * @throws IOException if it cannot be started or does not answer like a UCI engine
     */
    public static EngineEvaluator start(List<String> command, int threads, int hashMb, List<String> setup, long millis)
            throws IOException {
        EngineEvaluator evaluator = new EngineEvaluator(millis);
        evaluator.engine = UciEngine.start(command, threads, hashMb, setup, new UciEngine.Listener() {
            @Override
            public void line(String position, EngineLine line) {
                synchronized (evaluator) {
                    if (position.equals(evaluator.fen) && line.rank() >= 1 && line.rank() <= evaluator.latest.length) {
                        evaluator.latest[line.rank() - 1] = line;
                        evaluator.notifyAll();
                    }
                }
            }

            @Override
            public void died(String reason) {
                synchronized (evaluator) {
                    evaluator.died = reason;
                    evaluator.notifyAll();
                }
            }
        });
        return evaluator;
    }

    /** The engine's name as it reports it. */
    public String name() {
        return engine.name();
    }

    @Override
    public synchronized List<EngineLine> evaluate(Board position, int lines) throws IOException, InterruptedException {
        return evaluate(position, lines, 0, millis);
    }

    /** Whether the engine can be asked about positions of Chess960. */
    public boolean knowsChess960() {
        return engine.knowsChess960();
    }

    /** Has the engine rest: it looks at no position until it is asked about the next one. */
    public void pause() {
        engine.analyse(null);
    }

    /**
     * Evaluates a position to a depth rather than for a time: until the best line is that deep, or
     * a mate is seen - but for no longer than the time given.
     *
     * @param depth  the depth in half-moves; 0 to look for the time and no depth
     * @param millis the time at most, or with no depth the time
     */
    public synchronized List<EngineLine> evaluate(Board position, int lines, int depth, long millis) throws IOException, InterruptedException {
        String asked = position.toFen();
        if (UciEngine.isChess960(asked) && !engine.knowsChess960()) {
            throw new IOException(t("kib.noChess960"));
        }
        fen = asked;
        latest = new EngineLine[lines];
        engine.setLines(lines);
        engine.analyse(asked);
        long start = System.currentTimeMillis();
        for (long now = start; died == null && (now - start < millis || (latest[0] == null && now - start < millis + PATIENCE));
                now = System.currentTimeMillis()) {
            if (depth > 0 && latest[0] != null && (latest[0].depth() >= depth || latest[0].mate() != null)) {
                break; // deep enough
            }
            // the time asked for, and past it only until the first line is there
            wait(now - start < millis ? millis - (now - start) : 50);
        }
        fen = null; // what comes from now on belongs to no question
        if (died != null) {
            throw new IOException(died);
        }
        List<EngineLine> found = new ArrayList<>(lines);
        for (EngineLine line : latest) {
            if (line == null) {
                break;
            }
            found.add(line);
        }
        if (found.isEmpty()) {
            throw new IOException(t("annotate.silent"));
        }
        return found;
    }

    @Override
    public void close() {
        engine.analyse(null);
        engine.close();
    }
}

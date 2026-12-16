package cz.technecium.openchessdb.analysis;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.chess.Board;
import cz.technecium.openchessdb.engine.EngineLine;
import cz.technecium.openchessdb.engine.UciEngine;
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

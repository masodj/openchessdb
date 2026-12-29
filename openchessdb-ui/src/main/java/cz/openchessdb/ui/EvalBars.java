package cz.openchessdb.ui;

import cz.openchessdb.db.chess.Board;
import cz.openchessdb.engine.EngineConfig;
import cz.openchessdb.engine.EngineLine;
import cz.openchessdb.engine.UciEngine;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.SwingUtilities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One engine that says how the positions of several boards stand: it goes from board to board, a
 * short while on each. A position that came new goes first; when every board has an evaluation the
 * engine returns to the one it looked at least deeply, so the evaluations get better while nothing
 * moves. What it found is kept by position, so a position seen before costs nothing.
 *
 * <p>All methods are for the event thread.
 */
final class EvalBars {
    private static final Logger LOG = LoggerFactory.getLogger(EvalBars.class);
    /** So deep and no deeper: then a position is left alone, and with all of them so deep the engine rests. */
    static final int DEEP_ENOUGH = 30;
    private static final int KEPT = 4000;
    /**
     * How steeply the chance to win grows with the score in hundredths of a pawn: the chance is
     * 2 / (1 + e^(-k * cp)) - 1, from -1 to 1. The number is the one Lichess uses for its bars, so
     * that a bar here stands where the bar of the same position stands there: about 59 % for White
     * at +1.00, 75 % at +3.00, 86 % at +5.00. A score is taken as ten pawns at most.
     */
    private static final double CHANCE_BY_CENTIPAWN = 0.00368208;

    /** How a position stands, from White's side: a line of the engine, or a game that is over. */
    record Eval(Integer cp, Integer mate, int depth, int over) {
        /** The part of the bar that is White's, from 0 to 1: the chance to win as the score in pawns gives it. */
        double white() {
            if (over != 0) {
                return over == OVER_DRAWN ? 0.5 : over > 0 ? 1 : 0;
            }
            if (mate != null) {
                return mate > 0 ? 1 : 0;
            }
            double chance = 2 / (1 + Math.exp(-CHANCE_BY_CENTIPAWN * Math.max(-1000, Math.min(1000, cp)))) - 1;
            return 0.5 + chance / 2;
        }

        /** The score as a kibitzer writes it: +0.35, -1.20, #5, #-3. */
        String text() {
            if (over != 0) {
                return over == OVER_DRAWN ? "\u00bd" : "#";
            }
            return KibitzerPanel.score(new EngineLine(1, depth, cp, mate, List.of(), 0, 0), true);
        }
    }

    private static final int OVER_DRAWN = 2;

    private final Map<String, Eval> known = new LinkedHashMap<>(256, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Eval> eldest) {
            return size() > KEPT;
        }
    };
    private List<String> wanted = List.of();
    private UciEngine engine;
    private boolean starting, closed, paused, told;
    /** The position the engine is on, or null while it rests. */
    private String thinking;
    private final javax.swing.Timer turn;
    private final Runnable changed;
    private final java.util.function.Consumer<String> gone;

    /**
     * @param changed called when an evaluation came or got better
     * @param gone called with the reason when the engine could not be started or ended by itself
     */
    EvalBars(int millis, Runnable changed, java.util.function.Consumer<String> gone) {
        this.changed = changed;
        this.gone = gone;
        turn = new javax.swing.Timer(Math.max(50, millis), e -> next());
    }

    /** How long the engine stays on a board. */
    void setMillis(int millis) {
        turn.setDelay(Math.max(50, millis));
        turn.setInitialDelay(Math.max(50, millis));
    }

    /** Starts the engine in the background; it begins with the boards once it has answered. */
    void start(EngineConfig config, List<String> command) {
        if (starting || engine != null || closed) {
            return;
        }
        starting = true;
        Thread starter = new Thread(() -> {
            try {
                // one thread, whatever the engine is set up with: the kibitzers of the user are the ones that should have the processor
                UciEngine started = UciEngine.start(command, 1, config.hashMb(), config.setup(), new UciEngine.Listener() {
                    @Override
                    public void line(String fen, EngineLine line) {
                        if (line.rank() == 1) {
                            found(fen, line);
                        }
                    }

                    @Override
                    public void died(String reason) {
                        SwingUtilities.invokeLater(() -> lost(reason));
                    }
                });
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    if (closed) {
                        started.close();
                        return;
                    }
                    engine = started;
                    LOG.info("Engine {} started for the evaluations of a multiboard: {}", config.name(), started.name());
                    next();
                });
            } catch (Exception | LinkageError e) {
                LOG.warn("The engine {} for the evaluations of a multiboard did not start", config.name(), e);
                SwingUtilities.invokeLater(() -> {
                    starting = false;
                    lost(e.getMessage() == null ? e.toString() : e.getMessage());
                });
            }
        }, "eval-bars-start");
        starter.setDaemon(true);
        starter.start();
    }

    private void lost(String reason) {
        if (closed) {
            return;
        }
        close();
        gone.accept(reason);
    }

    /** From the thread of the engine: a line for a position. */
    private void found(String fen, EngineLine line) {
        boolean white = !fen.contains(" b ");
        Integer cp = line.cp() == null ? null : white ? line.cp() : -line.cp();
        Integer mate = line.mate() == null ? null : white ? line.mate() : -line.mate();
        boolean tell;
        synchronized (known) {
            Eval before = known.get(fen);
            if (before != null && (before.over() != 0 || before.depth() > line.depth())) {
                return;
            }
            known.put(fen, new Eval(cp, mate, line.depth(), 0));
            tell = !told;
            told = true;
        }
        if (tell) {
            SwingUtilities.invokeLater(() -> {
                synchronized (known) {
                    told = false;
                }
                if (!closed) {
                    changed.run();
                }
            });
        }
    }

    /** The positions of the boards that are to be seen, in their order. */
    void want(List<Board> boards) {
        List<String> fens = new ArrayList<>();
        for (Board board : boards) {
            String fen = board.toFen();
            if (fens.contains(fen)) {
                continue;
            }
            fens.add(fen);
            if (board.legalMoves(new int[Board.MAX_MOVES]) == 0) {
                // nothing to think about: mate or stalemate
                int over = !board.inCheck() ? OVER_DRAWN : board.whiteToMove() ? -1 : 1;
                synchronized (known) {
                    known.put(fen, new Eval(null, null, Integer.MAX_VALUE, over));
                }
            }
        }
        wanted = fens;
        if (engine == null || paused) {
            return;
        }
        // a new position does not wait for the turn of a board that has its evaluation already
        if (thinking == null || !wanted.contains(thinking) || of(thinking) != null && wanted.stream().anyMatch(f -> of(f) == null)) {
            next();
        }
    }

    /** What is known of a position, or null. */
    Eval of(String fen) {
        synchronized (known) {
            return known.get(fen);
        }
    }

    Eval of(Board board) {
        return of(board.toFen());
    }

    /** The position the engine is on, or null. */
    String thinking() {
        return thinking;
    }

    boolean running() {
        return engine != null || starting;
    }

    /** Puts the engine on the board whose turn it is: one without an evaluation first, then the least deep. */
    private void next() {
        if (engine == null || paused || closed) {
            return;
        }
        String choice = null;
        for (String fen : wanted) {
            if (of(fen) == null) {
                choice = fen;
                break;
            }
        }
        if (choice == null) {
            int least = DEEP_ENOUGH, from = thinking == null ? -1 : wanted.indexOf(thinking);
            // of boards that are equally deep, the one after the board the engine is on
            for (int i = 1; i <= wanted.size(); i++) {
                String fen = wanted.get((from + i + wanted.size()) % wanted.size());
                int depth = of(fen).depth();
                if (depth < least) {
                    least = depth;
                    choice = fen;
                }
            }
        }
        if (choice == null) {
            thinking = null;
            engine.analyse(null);
            turn.stop();
            return;
        }
        if (!choice.equals(thinking)) {
            thinking = choice;
            engine.analyse(choice);
        }
        turn.restart();
    }

    /** Out of sight the engine rests; back in sight it goes on. */
    void setPaused(boolean on) {
        if (paused == on) {
            return;
        }
        paused = on;
        if (on) {
            turn.stop();
            thinking = null;
            if (engine != null) {
                engine.analyse(null);
            }
        } else {
            next();
        }
    }

    /** Ends the engine. */
    void close() {
        closed = true;
        turn.stop();
        thinking = null;
        if (engine != null) {
            engine.close();
            engine = null;
        }
    }
}

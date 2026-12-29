package cz.openchessdb.source;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Follows a round of a broadcast in a thread of its own for as long as it is wanted: the games
 * as Lichess sends them, and - when the connection is lost, or Lichess ends its answer while
 * games are still being played - the same again after a pause. One connection at a time.
 */
public final class BroadcastFollower {
    private static final Logger LOG = LoggerFactory.getLogger(BroadcastFollower.class);
    /** The pause before Lichess is asked again; tests make it short. */
    static int retrySeconds = 15;
    /** A round whose games are all over is left alone after so long without a word; tests make it short. */
    static int idleSeconds = 300;
    /**
     * A round that is being played and has not said a word for so long is asked for anew: a
     * connection can die without the side that listens ever learning of it.
     */
    static int quietSeconds = 600;
    /** How long a second of those pauses is; tests make it short. */
    static int secondMillis = 1000;
    /** A round all of whose games are over and that Lichess does not call finished is given up after this long without a word. */
    static int doneSeconds = 7200;

    /** What is told of the round; from the thread of the follower. */
    public interface Listener {
        /** A game of the round as PGN: a new one, or one that is known with another move or its result. */
        void game(String pgn);

        /** Lichess is asked again in so many seconds; {@code why} is what went wrong, or null if its answer just ended. */
        void waiting(int seconds, IOException why);

        /** The round is not followed any more: {@code why} is what went wrong, or null if all its games are over. */
        void stopped(IOException why);
    }

    private final String round;
    private final String token;
    private final String version;
    private final Listener listener;
    /** The result of every game that came, by what tells the games apart: "*" while it is played. */
    private final Map<String, String> results = new ConcurrentHashMap<>();
    private final Thread thread;
    private volatile boolean stopped;
    private volatile boolean over;
    /** The connection is given up for a new one, not for a fault. */
    private volatile boolean anew;
    /** Lichess does not take the token any more, or has the round no more: found out in a silence. */
    private volatile IOException refused;
    /** When Lichess was last asked whether the round is finished. */
    private volatile long asked;
    private volatile long lastWord = System.currentTimeMillis();

    public BroadcastFollower(String round, String token, String version, Listener listener) {
        this.round = round;
        this.token = token;
        this.version = version;
        this.listener = listener;
        thread = new Thread(this::run, "broadcast-" + round);
        thread.setDaemon(true);
    }

    public void start() {
        thread.start();
    }

    /** Ends the following; nothing more is told. */
    public void stop() {
        stopped = true;
        thread.interrupt();
    }

    /** Whether every game that came is over; false while none has come. */
    public boolean allOver() {
        return !results.isEmpty() && results.values().stream().noneMatch("*"::equals);
    }

    private void run() {
        Thread idle = new Thread(this::watchIdle, "broadcast-idle-" + round);
        idle.setDaemon(true);
        idle.start();
        try {
            int wait = retrySeconds;
            while (!stopped) {
                anew = false; // what is asked for now is asked for anew
                Thread.interrupted(); // what interrupted the waiting has set its flag before: looked at here
                if (ended()) {
                    return;
                }
                IOException why = null;
                boolean[] came = {false};
                lastWord = System.currentTimeMillis();
                try {
                    Broadcasts.follow(round, token, version, pgn -> {
                        if (stopped || over) {
                            return;
                        }
                        came[0] = true;
                        lastWord = System.currentTimeMillis();
                        if (!Broadcasts.placeholder(pgn)) { // the place of a game that is none is not one being played
                            String result = Broadcasts.tags(pgn).getOrDefault("Result", "*");
                            results.put(Broadcasts.key(pgn), result.isBlank() ? "*" : result);
                        }
                        listener.game(pgn);
                    });
                    // the answer ended: is that the end of the round? Not asked every time while games are played
                    if (!stopped && (allOver() || System.currentTimeMillis() - asked >= (long) idleSeconds * secondMillis) && finished()) {
                        over = true;
                    }
                } catch (Broadcasts.TokenException | Broadcasts.MissingException e) {
                    if (!stopped) {
                        listener.stopped(e);
                    }
                    return;
                } catch (OpeningExplorer.BusyException e) {
                    why = e;
                    wait = Math.max(wait, 60);
                } catch (IOException | RuntimeException e) {
                    why = e instanceof IOException io ? io : new IOException(e);
                }
                if (stopped) {
                    return;
                }
                if (anew && !over && refused == null) {
                    anew = false;
                    Thread.interrupted(); // that was the interrupt
                    LOG.info("Broadcast round {}: not a word for a long time, asked for anew", round);
                    continue;
                }
                if (ended()) {
                    return;
                }
                if (why != null) {
                    LOG.info("Broadcast round {}: {}", round, why.toString());
                }
                // an answer that brought games is asked for again soon, however it ended; one that brings nothing, less and less often
                wait = came[0] ? retrySeconds : Math.min(Math.max(wait, retrySeconds) * (why == null ? 1 : 2), 120);
                listener.waiting(wait, why);
                try {
                    Thread.sleep((long) wait * secondMillis);
                } catch (InterruptedException e) {
                    if (stopped) {
                        return;
                    }
                }
            }
        } finally {
            idle.interrupt();
        }
    }

    /** Whether the following has come to an end; the listener is told of one that was found here. */
    private boolean ended() {
        if (stopped) {
            return true;
        }
        if (refused != null) {
            listener.stopped(refused);
            return true;
        }
        if (over) {
            listener.stopped(null);
            return true;
        }
        return false;
    }

    /**
     * Whether Lichess calls the round finished - its word is the end of the round, also where a
     * game has no result. The results alone do not tell: a game may be added to a round later,
     * the next game of a match. False if Lichess cannot be asked now: it is asked again later.
     *
     * @throws Broadcasts.TokenException   if the token is not taken any more
     * @throws Broadcasts.MissingException if the round is not there any more
     */
    private boolean finished() throws Broadcasts.TokenException, Broadcasts.MissingException {
        asked = System.currentTimeMillis();
        try {
            return Broadcasts.finished(round, token, version);
        } catch (Broadcasts.TokenException | Broadcasts.MissingException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            LOG.info("Broadcast round {}: whether it is finished is not known: {}", round, e.toString());
            return false;
        }
    }

    /**
     * Lichess keeps the answer open: in a silence it is asked whether the round is finished, so
     * that one that is over is not listened to for ever; a round all of whose games are over and
     * that Lichess does not call finished is given up after hours; and a long silence may be a
     * connection that died without a word, so the round is asked for anew.
     */
    private void watchIdle() {
        try {
            while (!stopped && !over && refused == null) {
                Thread.sleep((long) Math.min(idleSeconds, 30) * secondMillis);
                long silent = System.currentTimeMillis() - lastWord;
                long unasked = System.currentTimeMillis() - Math.max(lastWord, asked);
                if (allOver() && silent >= (long) doneSeconds * secondMillis) {
                    over = true;
                    thread.interrupt();
                } else if (silent >= (long) idleSeconds * secondMillis && unasked >= (long) idleSeconds * secondMillis) {
                    try {
                        if (finished()) {
                            over = true;
                            thread.interrupt();
                        }
                    } catch (Broadcasts.TokenException | Broadcasts.MissingException e) {
                        refused = e;
                        thread.interrupt();
                    }
                } else if (silent >= (long) quietSeconds * secondMillis && !anew) {
                    anew = true;
                    thread.interrupt();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // the following ended
        }
    }
}

package cz.openchessdb.ui;

import java.util.EnumMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.prefs.Preferences;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.Clip;

/**
 * The sounds of the board: a move, a capture and the end of a game by mate. They are made here,
 * from numbers - a knock of wood is a handful of tones close together that die away at once over
 * a low thud - so that no recording of anyone's is needed. A computer without sound stays silent.
 */
final class Sounds {
    /** What is heard. */
    enum Kind {
        MOVE, CAPTURE, MATE,
        /** In a lesson: somebody wrote into its talk; a hand went up. */
        MESSAGE, HAND;

        /** Whether the sound is one of a lesson, which has a switch of its own. */
        boolean lesson() {
            return this == MESSAGE || this == HAND;
        }
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(Sounds.class);
    private static final String PREFERENCE = "sounds";
    private static final float RATE = 44100;
    private static final AudioFormat FORMAT = new AudioFormat(RATE, 16, 1, true, false);
    /** Sounds are played off the thread of the window: opening a line of sound can take a while. */
    private static final ExecutorService PLAYER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "sounds");
        thread.setDaemon(true);
        return thread;
    });
    private static final Map<Kind, Clip> CLIPS = new EnumMap<>(Kind.class);
    private static boolean on = read();
    /** Once the computer has refused a sound, no more are tried. */
    private static volatile boolean silent;
    /** The sound asked for and not played yet: one at most waits, so that the sounds never fall behind the board. */
    private static final java.util.concurrent.atomic.AtomicReference<Kind> WAITING = new java.util.concurrent.atomic.AtomicReference<>();
    /** When sounds are tried again after one failed, in milliseconds; what fails for good is said in the log once. */
    private static volatile long silentUntil;
    private static boolean told;
    /** The sound asked for last, played or not: for tests. */
    static volatile Kind last;

    private Sounds() {}

    private static boolean read() {
        return read(PREFERENCE);
    }

    private static boolean read(String preference) {
        try {
            return Preferences.userRoot().node("cz/openchessdb").getBoolean(preference, true);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static final String LESSON_PREFERENCE = "sounds.lesson";
    private static boolean lessonOn = read(LESSON_PREFERENCE);

    /** Whether the sounds of a lesson - a message, a hand - are on. */
    static boolean lessonOn() {
        return lessonOn;
    }

    /** Turns the sounds of a lesson on or off, for this session and the next ones. */
    static void saveLesson(boolean wanted) {
        lessonOn = wanted;
        silent = false;
        try {
            Preferences.userRoot().node("cz/openchessdb").putBoolean(LESSON_PREFERENCE, wanted);
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    static boolean on() {
        return on;
    }

    /** Turns the sounds on or off, for this session and the next ones. */
    static void save(boolean wanted) {
        on = wanted;
        silent = false; // turned on again, they are tried again
        try {
            Preferences.userRoot().node("cz/openchessdb").putBoolean(PREFERENCE, wanted);
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    /** The sound of a move written like this: with x a capture, with # the mate. A check sounds like any move. */
    static Kind of(String san) {
        return san == null ? Kind.MOVE : san.indexOf('#') >= 0 ? Kind.MATE : san.indexOf('x') >= 0 ? Kind.CAPTURE : Kind.MOVE;
    }

    /** Plays the sound, if sounds are on. Returns at once. */
    static void play(Kind kind) {
        if (kind.lesson() ? !lessonOn : !on) {
            return;
        }
        last = kind;
        if (silent && System.currentTimeMillis() < silentUntil || java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        if (WAITING.getAndSet(kind) != null) {
            return; // the player takes the newest when it comes to it
        }
        PLAYER.execute(() -> {
            Kind now = WAITING.getAndSet(null);
            if (now == null || silent && System.currentTimeMillis() < silentUntil) {
                return;
            }
            Clip opening = null;
            try {
                Clip clip = CLIPS.get(now);
                if (clip == null) {
                    byte[] data = samples(now);
                    opening = AudioSystem.getClip();
                    opening.open(FORMAT, data, 0, data.length);
                    CLIPS.put(now, clip = opening);
                    opening = null;
                }
                clip.stop();
                clip.setFramePosition(0);
                clip.start();
                silent = false;
            } catch (Throwable e) { // whatever a computer without sound, or a runtime without its sound library, answers
                silent = true;
                silentUntil = System.currentTimeMillis() + 60_000; // a device that is busy may be free later
                if (!told) {
                    told = true;
                    LOG.info("No sounds: {}", e.toString());
                }
                if (opening != null) {
                    try {
                        opening.close();
                    } catch (Throwable ignored) {
                        // it was not open
                    }
                }
            }
        });
    }

    /** The sound as samples of 16 bits, the low byte first. */
    static byte[] samples(Kind kind) {
        double[] wave = switch (kind) {
            case MOVE -> move(0.09, 0, 1.0);
            case CAPTURE -> capture(0.13);
            // the mate: the move that gives it, and a calm tone for the end of the game
            case MATE -> mix(capture(0.42), tone(0.42, 0.07, 567, 0.5, 0.13, 0.11), tone(0.42, 0.07, 758, 0.07, 0.13, 0.11));
            // a message: one short, soft tone with its octave; a hand: two tones going up, a little longer
            case MESSAGE -> mix(tone(0.22, 0, 880, 0.6, 0.03, 0.14), tone(0.22, 0, 1760, 0.12, 0.02, 0.08));
            case HAND -> mix(tone(0.44, 0, 659, 0.55, 0.06, 0.12), tone(0.44, 0.14, 988, 0.6, 0.08, 0.2), tone(0.44, 0.14, 1976, 0.08, 0.04, 0.1));
        };
        double peak = 0;
        for (double v : wave) {
            peak = Math.max(peak, Math.abs(v));
        }
        byte[] out = new byte[wave.length * 2];
        for (int i = 0; i < wave.length; i++) {
            int v = (int) Math.round(wave[i] / Math.max(peak, 1e-9) * 0.8 * Short.MAX_VALUE);
            out[2 * i] = (byte) v;
            out[2 * i + 1] = (byte) (v >> 8);
        }
        return out;
    }

    /** Tones close together sound like the knock of a thing, not like a note: these are what a piece on a board rings with. */
    private static final double[] WOOD = {575, 600, 625, 692, 725, 825, 858, 908};
    private static final double[] HARD = {600, 658, 717, 800, 833, 908, 1050, 1100, 1167, 1420, 1930, 2610};

    /** A piece set down: one dry, dull knock, over within a few hundredths of a second. */
    private static double[] move(double seconds, double from, double loudness) {
        double[] out = new double[(int) (seconds * RATE)];
        Random phases = new Random(7);
        double[] phase = phases.doubles(WOOD.length).map(v -> v * 2 * Math.PI).toArray();
        for (int i = (int) (from * RATE); i < out.length; i++) {
            double t = i / RATE - from, ring = 0;
            for (int k = 0; k < WOOD.length; k++) {
                ring += Math.sin(2 * Math.PI * WOOD[k] * t + phase[k]);
            }
            // the ring of the wood dies at once; the thud of the board under it is low and a little longer
            double thud = Math.sin(2 * Math.PI * 62 * t) * Math.exp(-t / 0.007) + 0.6 * Math.sin(2 * Math.PI * 33 * t) * Math.exp(-t / 0.012);
            out[i] = loudness * Math.min(1, t / 0.0004) * (1.4 * ring * Math.exp(-t / 0.003) + 0.8 * thud);
        }
        return out;
    }

    /** A piece taken: a harder, brighter knock, and the lighter one of the piece that leaves the board right after it. */
    private static double[] capture(double seconds) {
        double[] out = new double[(int) (seconds * RATE)];
        Random phases = new Random(11);
        double[] phase = phases.doubles(HARD.length).map(v -> v * 2 * Math.PI).toArray();
        double[][] knocks = {{0, 1.0, 0.0035}, {0.034, 0.3, 0.006}};
        for (double[] knock : knocks) {
            for (int i = (int) (knock[0] * RATE); i < out.length; i++) {
                double t = i / RATE - knock[0], ring = 0;
                for (int k = 0; k < HARD.length; k++) {
                    ring += (k < 6 ? 1 : k < 9 ? 1.3 : 0.8) * Math.sin(2 * Math.PI * HARD[k] * t + phase[k]);
                }
                out[i] += knock[1] * Math.min(1, t / 0.0004) * (0.25 * ring * Math.exp(-t / knock[2])
                        + 0.12 * Math.sin(2 * Math.PI * 92 * t) * Math.exp(-t / 0.008));
            }
        }
        return out;
    }

    /** A soft tone that comes at once, holds for a while and dies away. */
    private static double[] tone(double seconds, double from, double hertz, double loudness, double held, double fading) {
        double[] out = new double[(int) (seconds * RATE)];
        for (int i = (int) (from * RATE); i < out.length; i++) {
            double t = i / RATE - from;
            double envelope = Math.min(1, t / 0.004) * (t < held ? 1 - 0.35 * t / held : 0.65 * Math.exp(-(t - held) / (fading / 3)));
            out[i] = loudness * envelope * Math.sin(2 * Math.PI * hertz * t);
        }
        return out;
    }

    private static double[] mix(double[]... waves) {
        double[] out = new double[waves[0].length];
        for (double[] wave : waves) {
            for (int i = 0; i < out.length && i < wave.length; i++) {
                out[i] += wave[i];
            }
        }
        // no click at the end: the last hundredth of a second fades to nothing
        int fade = (int) (0.01 * RATE);
        for (int i = 0; i < fade && i < out.length; i++) {
            out[out.length - 1 - i] *= i / (double) fade;
        }
        return out;
    }
}

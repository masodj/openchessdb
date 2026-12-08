package cz.technecium.openchessdb.source;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.prefs.Preferences;

/**
 * Which sources the application downloads by itself, how often, and when each was downloaded last;
 * kept in the user's preferences. A source that is not downloaded by itself has no entry here.
 */
public final class SourceUpdates {
    /** How often a source is downloaded without the user asking. */
    public enum Interval {
        NEVER("never", Long.MAX_VALUE), START("start", 0), DAILY("daily", 24L * 60 * 60 * 1000),
        WEEKLY("weekly", 7 * 24L * 60 * 60 * 1000);

        private final String key;
        private final long millis;

        Interval(String key, long millis) {
            this.key = key;
            this.millis = millis;
        }

        static Interval ofKey(String key) {
            for (Interval i : values()) {
                if (i.key.equals(key)) {
                    return i;
                }
            }
            return NEVER;
        }
    }

    /**
     * @param interval how often the source is downloaded
     * @param last     when it was downloaded last, in milliseconds of the system's clock; 0 for never
     */
    record Entry(Interval interval, long last) {}

    private static final String UPDATES = "sources.updates";

    private SourceUpdates() {}

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }

    private static Map<String, Entry> load() {
        try {
            return parse(preferences().get(UPDATES, ""));
        } catch (RuntimeException e) {
            return new LinkedHashMap<>(); // no preferences: nothing is downloaded by itself
        }
    }

    private static void save(Map<String, Entry> entries) {
        try {
            preferences().put(UPDATES, format(entries));
        } catch (RuntimeException e) {
            // it will have to be set again next time; a value of the preferences has a limit, which hundreds of sources reach
            org.slf4j.LoggerFactory.getLogger(SourceUpdates.class).warn("Could not save which sources are downloaded by themselves", e);
        }
    }

    /** One source per line: the name of its files, how often, and when it was downloaded last, separated by tabs. */
    static String format(Map<String, Entry> entries) {
        StringBuilder sb = new StringBuilder();
        entries.forEach((name, e) -> {
            if (e.interval() != Interval.NEVER) {
                sb.append(name).append('\t').append(e.interval().key).append('\t').append(e.last()).append('\n');
            }
        });
        return sb.toString();
    }

    static Map<String, Entry> parse(String text) {
        Map<String, Entry> entries = new LinkedHashMap<>();
        for (String line : text.split("\n")) {
            String[] f = line.split("\t");
            Interval interval = f.length >= 2 ? Interval.ofKey(f[1]) : Interval.NEVER;
            if (interval != Interval.NEVER) {
                long last = 0;
                try {
                    last = f.length > 2 ? Long.parseLong(f[2]) : 0;
                } catch (NumberFormatException e) {
                    // as if it was never downloaded
                }
                entries.put(f[0], new Entry(interval, last));
            }
        }
        return entries;
    }

    /** How often each source is downloaded by itself, by {@link GameSource#fileName()}; one that is not is left out. */
    public static Map<String, Interval> intervals() {
        Map<String, Interval> intervals = new LinkedHashMap<>();
        load().forEach((name, e) -> intervals.put(name, e.interval()));
        return intervals;
    }

    /** How often the source is downloaded by itself. */
    public static Interval interval(GameSource source) {
        Entry e = load().get(source.fileName());
        return e == null ? Interval.NEVER : e.interval();
    }

    public static void setInterval(GameSource source, Interval interval) {
        Map<String, Entry> entries = load();
        Entry e = entries.get(source.fileName());
        if (interval == Interval.NEVER) {
            entries.remove(source.fileName());
        } else {
            entries.put(source.fileName(), new Entry(interval, e == null ? 0 : e.last()));
        }
        save(entries);
    }

    /** Notes that the source was downloaded just now, by itself or because the user asked. */
    public static void downloaded(GameSource source) {
        Map<String, Entry> entries = load();
        Entry e = entries.get(source.fileName());
        if (e != null) {
            entries.put(source.fileName(), new Entry(e.interval(), System.currentTimeMillis()));
            save(entries);
        }
    }

    /** Forgets what was set for a source that was removed. */
    public static void forget(GameSource source) {
        setInterval(source, Interval.NEVER);
    }

    /**
     * The sources to download now, in the order of the user's list.
     *
     * @param atStart true when the application has just started: only then are the sources due that
     *                are downloaded at every start
     */
    public static List<GameSource> due(boolean atStart) {
        return due(SourceList.load(), load(), atStart, System.currentTimeMillis());
    }

    static List<GameSource> due(List<GameSource> sources, Map<String, Entry> entries, boolean atStart, long now) {
        List<GameSource> due = new ArrayList<>();
        for (GameSource s : sources) {
            Entry e = entries.get(s.fileName());
            if (e != null && isDue(e, atStart, now)) {
                due.add(s);
            }
        }
        return due;
    }

    /** A clock that was put back since the last download makes the source due, so that it is not waited for forever. */
    private static boolean isDue(Entry e, boolean atStart, long now) {
        return switch (e.interval()) {
            case NEVER -> false;
            case START -> atStart;
            case DAILY, WEEKLY -> now - e.last() >= e.interval().millis || e.last() > now;
        };
    }
}

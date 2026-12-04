package cz.technecium.openchessdb.source;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.prefs.Preferences;

/**
 * Finds out whether a newer version of the application was released: it asks GitHub, where the
 * releases are, for the latest one. Nothing is downloaded or installed; the user is shown where
 * the new version is.
 */
public final class UpdateCheck {
    /** The address of GitHub's interface; tests point it at a server of their own. */
    static String site = "https://api.github.com";
    /** Where the releases are for a person to look at. */
    public static final String RELEASES = "https://github.com/masodj/openchessdb/releases";
    private static final String REPOSITORY = "/repos/masodj/openchessdb";
    private static final String ENABLED = "update.check", LAST = "update.lastCheck";
    private static final long DAY = 24L * 60 * 60 * 1000;

    /**
     * A released version.
     *
     * @param version its number, as "1.2.3"
     * @param page    the page to get it from
     */
    public record Release(String version, String page) {}

    private UpdateCheck() {}

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }

    /** Whether the application looks for a new version by itself when it starts; it does unless the user said no. */
    public static boolean enabled() {
        return preferences().getBoolean(ENABLED, true);
    }

    public static void setEnabled(boolean on) {
        preferences().putBoolean(ENABLED, on);
    }

    /** Whether it is time to look by itself: it is allowed, and the last look is a day old. */
    public static boolean due() {
        long last = preferences().getLong(LAST, 0), now = System.currentTimeMillis();
        return enabled() && (now - last >= DAY || last > now);
    }

    /** Notes that GitHub was asked just now. */
    public static void looked() {
        preferences().putLong(LAST, System.currentTimeMillis());
    }

    /**
     * Asks for the latest release.
     *
     * @param version the application's version, to tell the server who is asking; may be null
     */
    public static Release latest(String version) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(site + REPOSITORY + "/releases/latest")).timeout(Duration.ofSeconds(20))
                .header("User-Agent", version == null ? "OpenChessDB" : "OpenChessDB/" + version)
                .header("Accept", "application/vnd.github+json").GET().build();
        String body;
        try {
            HttpResponse<String> response = SourceDownload.CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                throw new IOException("GitHub: HTTP " + response.statusCode());
            }
            body = response.body();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        try {
            Object json = Json.parse(body);
            String tag = Json.text(json, "tag_name");
            String number = tag.startsWith("v") ? tag.substring(1) : tag;
            if (!number.matches("\\d+(\\.\\d+){0,3}")) {
                throw new IOException("GitHub: not a version: " + tag);
            }
            // only a page among the releases is ever opened, whatever the answer says
            String page = Json.text(json, "html_url");
            return new Release(number, page.startsWith(RELEASES + "/") && page.matches("[\\w:/.\\-]+") ? page : RELEASES + "/latest");
        } catch (IllegalArgumentException e) {
            throw new IOException("GitHub: " + e.getMessage());
        }
    }

    /** Whether {@code version} is a later one than {@code current}; an unknown current version is older than any. */
    public static boolean isNewer(String version, String current) {
        if (current == null) {
            return true;
        }
        String[] a = version.split("\\."), b = current.split("[.\\-+]");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            long x = number(a, i), y = number(b, i);
            if (x != y) {
                return x > y;
            }
        }
        return false;
    }

    private static long number(String[] parts, int i) {
        try {
            return i < parts.length ? Long.parseLong(parts[i]) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

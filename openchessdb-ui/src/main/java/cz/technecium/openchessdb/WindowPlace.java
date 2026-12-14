package cz.technecium.openchessdb;

import java.awt.Rectangle;
import java.util.List;
import java.util.prefs.Preferences;

/**
 * Where the main window was when the application was left, so that it is there again at the next
 * start: its place and size while it is not maximized, and whether it was maximized.
 */
record WindowPlace(int x, int y, int width, int height, boolean maximized) {
    /** Preferences: the place of the main window, as {@link #text}. */
    private static final String KEY = "window";
    /** A window smaller than this was not left that way on purpose. */
    private static final int LEAST_WIDTH = 400, LEAST_HEIGHT = 300;
    /** So much of the strip with the title has to be on a screen for the window to be found and moved. */
    private static final int TITLE_HEIGHT = 40, SEEN_WIDTH = 120, SEEN_HEIGHT = 20;

    WindowPlace(Rectangle bounds, boolean maximized) {
        this(bounds.x, bounds.y, bounds.width, bounds.height, maximized);
    }

    Rectangle bounds() {
        return new Rectangle(x, y, width, height);
    }

    String text() {
        return x + "," + y + "," + width + "," + height + "," + (maximized ? 1 : 0);
    }

    /** Reads what {@link #text} wrote; null for anything else. */
    static WindowPlace parse(String text) {
        if (text == null) {
            return null;
        }
        String[] parts = text.trim().split(",");
        if (parts.length != 5) {
            return null;
        }
        try {
            int[] n = new int[5];
            for (int i = 0; i < 5; i++) {
                n[i] = Integer.parseInt(parts[i].trim());
            }
            return n[2] <= 0 || n[3] <= 0 ? null : new WindowPlace(n[0], n[1], n[2], n[3], n[4] != 0);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * The remembered bounds as they fit the screens there are now: not larger than the screen the
     * window is on, and all on it. Null if the window would not be found - its screen is gone, or
     * it is not of a size to work in - so that it is better placed anew.
     */
    static Rectangle fit(Rectangle wanted, List<Rectangle> screens) {
        if (wanted.width < LEAST_WIDTH || wanted.height < LEAST_HEIGHT) {
            return null;
        }
        Rectangle title = new Rectangle(wanted.x, wanted.y, wanted.width, TITLE_HEIGHT);
        Rectangle on = null;
        long most = 0;
        for (Rectangle screen : screens) {
            Rectangle seen = title.intersection(screen);
            if (seen.width >= SEEN_WIDTH && seen.height >= SEEN_HEIGHT && (long) seen.width * seen.height > most) {
                most = (long) seen.width * seen.height;
                on = screen;
            }
        }
        if (on == null) {
            return null;
        }
        int width = Math.min(wanted.width, on.width), height = Math.min(wanted.height, on.height);
        int x = Math.max(on.x, Math.min(wanted.x, on.x + on.width - width));
        int y = Math.max(on.y, Math.min(wanted.y, on.y + on.height - height));
        return new Rectangle(x, y, width, height);
    }

    static WindowPlace remembered() {
        try {
            return parse(Preferences.userNodeForPackage(OpenChessDB.class).get(KEY, null));
        } catch (RuntimeException e) {
            return null; // preferences are a convenience only
        }
    }

    void remember() {
        try {
            Preferences.userNodeForPackage(OpenChessDB.class).put(KEY, text());
        } catch (RuntimeException e) {
            // preferences are a convenience only
        }
    }
}

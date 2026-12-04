package cz.technecium.openchessdb;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Insets;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;
import javax.swing.JLabel;
import javax.swing.UIManager;
import javax.swing.border.AbstractBorder;
import javax.swing.border.Border;

/**
 * The light and the dark look of the application: which one is on, switching between them, and
 * the colours of the application's own that differ between the two. Everything else takes its
 * colours from the look and feel.
 */
public enum Theme {
    LIGHT, DARK;

    private static final String PREFERENCE = "theme";
    private static volatile Theme current = LIGHT;

    public static Theme current() {
        return current;
    }

    public static boolean isDark() {
        return current == DARK;
    }

    /**
     * Makes the theme the look of the application: of components created from now on and of all
     * open windows. Parts with colours of their own still have to be told, see {@code MainView.themeChanged()}.
     */
    public static void apply(Theme theme) {
        current = theme;
        if (theme == DARK) {
            FlatDarkLaf.setup();
        } else {
            FlatLightLaf.setup();
        }
        FontSize.install();
        FlatLaf.updateUI();
    }

    /** Like {@link #apply} and remembered for the next start. */
    public static void save(Theme theme) {
        apply(theme);
        try {
            preferences().put(PREFERENCE, theme.name());
        } catch (RuntimeException e) {
            // the choice holds for this session only
        }
    }

    /** The theme chosen earlier; before any choice, dark if the operating system is set to dark. */
    public static Theme load() {
        try {
            String saved = preferences().get(PREFERENCE, null);
            if (saved != null) {
                return valueOf(saved);
            }
        } catch (RuntimeException e) {
            // no preferences, or a value from another version: as if nothing was chosen
        }
        return systemIsDark() ? DARK : LIGHT;
    }

    private static Preferences preferences() {
        return Preferences.userRoot().node("cz/technecium/openchessdb");
    }

    /** Asks macOS or Windows whether the user has chosen a dark appearance; elsewhere there is no common way to tell. */
    private static boolean systemIsDark() {
        String os = System.getProperty("os.name", "").toLowerCase();
        if (os.contains("mac")) {
            // prints "Dark" in dark mode and fails in light mode, where the setting does not exist
            return ask(List.of("defaults", "read", "-g", "AppleInterfaceStyle")).toLowerCase().contains("dark");
        }
        if (os.contains("win")) {
            return ask(List.of("reg", "query", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme")).contains("0x0");
        }
        return false;
    }

    /** What the command prints, or an empty text if it fails or takes too long. */
    private static String ask(List<String> command) {
        try {
            Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            p.getOutputStream().close();
            StringBuilder out = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                if (!p.waitFor(2, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    return "";
                }
                for (String line; (line = r.readLine()) != null; ) {
                    out.append(line).append('\n');
                }
            }
            return p.exitValue() == 0 ? out.toString() : "";
        } catch (java.io.IOException | RuntimeException e) {
            return "";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }

    // --- the application's own colours ---

    private static Color pick(int light, int dark) {
        return new Color(isDark() ? dark : light);
    }

    /** Moves of variations in the notation. */
    public static Color variation() {
        return pick(0x4A5A78, 0x9DB0D4);
    }

    /** Comments in the notation. */
    public static Color comment() {
        return pick(0x1E7A46, 0x6FCB93);
    }

    /** The background of the current move in the notation. */
    public static Color currentMove() {
        return pick(0xFFD866, 0x7A5A12);
    }

    /** The lines of the pictures on the ribbon. */
    public static Color ink() {
        return pick(0x3A4A66, 0xC3CCDB);
    }

    /** The parts of those pictures that say "add" or "go". */
    public static Color accent() {
        return pick(0x2F7D4F, 0x62C088);
    }

    /** The parts of those pictures that say "remove", and messages about mistakes. */
    public static Color warning() {
        return pick(0xB3402E, 0xEE8272);
    }

    /** Notes that something special is in effect, e.g. a position search. */
    public static Color note() {
        return pick(0x1E6FB8, 0x6CB4F2);
    }

    /** A label in one of the colours above; it follows a change of theme by itself. */
    public static JLabel label(String text, java.util.function.Supplier<Color> colour) {
        return new JLabel(text) {
            @Override
            public Color getForeground() {
                return colour == null ? super.getForeground() : colour.get();
            }
        };
    }

    /** A hairline along the top of a component, in the look and feel's separator colour of the moment. */
    public static Border topLine() {
        return new AbstractBorder() {
            @Override
            public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
                Color line = UIManager.getColor("Separator.foreground");
                g.setColor(line != null ? line : Color.GRAY);
                g.fillRect(x, y, width, 1);
            }

            @Override
            public Insets getBorderInsets(Component c) {
                return new Insets(1, 0, 0, 0);
            }

            @Override
            public Insets getBorderInsets(Component c, Insets insets) {
                insets.set(1, 0, 0, 0);
                return insets;
            }
        };
    }
}

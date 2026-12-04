package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import java.awt.Component;
import java.awt.Font;
import java.awt.Window;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/** "About OpenChessDB": what the application is, its version and whose it is. */
public final class AboutDialog {
    /** Not translated: it reads the same in every language. */
    public static final String COPYRIGHT = "Copyright © 2026 Martin Sobek (masodj@centrum.cz)";

    private AboutDialog() {}

    public static void show(Window owner) {
        JOptionPane.showMessageDialog(owner, content(), t("about.title"), JOptionPane.PLAIN_MESSAGE);
    }

    private static final String VERSION = readVersion();

    /**
     * The application's version: from the jar it runs from or, started from classes that are in no
     * jar, from what the build wrote down. Null when neither says.
     */
    public static String version() {
        return VERSION;
    }

    private static String readVersion() {
        String version = AboutDialog.class.getPackage().getImplementationVersion();
        if (version == null) {
            try (java.io.InputStream in = AboutDialog.class.getResourceAsStream("/cz/technecium/openchessdb/version.properties")) {
                if (in != null) {
                    java.util.Properties written = new java.util.Properties();
                    written.load(in);
                    version = written.getProperty("version");
                }
            } catch (java.io.IOException e) {
                // then the version is not known
            }
        }
        // classes built without the build's help carry the placeholder still
        return version == null || !version.matches("\\d[\\w.\\-]*") ? null : version;
    }

    static JPanel content() {
        JLabel name = new JLabel("OpenChessDB");
        name.setFont(name.getFont().deriveFont(Font.BOLD, name.getFont().getSize2D() + 12f));
        JPanel text = new JPanel();
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
        text.add(name);
        text.add(new JLabel(t("splash.tagline")));
        text.add(Box.createVerticalStrut(10));
        String version = version();
        if (version != null) {
            text.add(new JLabel(t("splash.version", version)));
        }
        text.add(new JLabel(t("about.java", System.getProperty("java.version"))));
        text.add(Box.createVerticalStrut(10));
        text.add(new JLabel(COPYRIGHT));
        text.add(new JLabel(t("about.license")));
        text.add(new JLabel(t("about.pieces")));
        for (Component c : text.getComponents()) {
            ((javax.swing.JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 16));
        JLabel icon = new JLabel(new ImageIcon(AppIcon.image(96)));
        icon.setAlignmentY(Component.TOP_ALIGNMENT);
        text.setAlignmentY(Component.TOP_ALIGNMENT);
        p.add(icon);
        p.add(Box.createHorizontalStrut(18));
        p.add(text);
        return p;
    }
}

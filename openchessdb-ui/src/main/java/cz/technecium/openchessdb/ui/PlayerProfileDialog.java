package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.analysis.EngineEvaluator;
import cz.technecium.openchessdb.analysis.PlayerMistakes;
import cz.technecium.openchessdb.analysis.PlayerProfile;
import cz.technecium.openchessdb.analysis.ProfileReport;
import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.engine.EngineConfig;
import cz.technecium.openchessdb.engine.EngineList;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.event.HyperlinkEvent;

/** The player profile: the question what to report on, the work with its progress, and the window with the report. */
final class PlayerProfileDialog {
    /**
     * What the user asked for.
     *
     * @param names   the spellings of the player's name
     * @param listed  only the games in the list count
     * @param engine  the engine that looks for mistakes, or null if none is to
     * @param latest  how many of the newest games it looks at
     * @param seconds how long it looks at a position
     */
    record Request(Set<String> names, PlayerProfile.Side side, boolean listed, EngineConfig engine, int latest, double seconds) {}

    /**
     * A profile made.
     *
     * @param mistakes what the engine found; null if it was not asked or found nothing before it was stopped
     */
    record Outcome(PlayerProfile.Profile profile, PlayerMistakes.Mistakes mistakes, String engine, double seconds) {
        String html(ProfileReport.Style style) {
            return ProfileReport.html(profile, mistakes, engine, seconds, style);
        }
    }

    private PlayerProfileDialog() {}

    /**
     * Asks whose profile is wanted and how.
     *
     * @param suggested a name to start with, or an empty text
     * @param canList   whether the list shows a part of the database, so that "only the games in the list" means something
     * @return the answer, or null if the user gave up
     */
    static Request ask(Window owner, ChessDatabase db, String suggested, boolean canList) {
        JTextField name = new JTextField(suggested, 24);
        DefaultListModel<String> found = new DefaultListModel<>();
        JList<String> names = new JList<>(found);
        names.setVisibleRowCount(6);
        Runnable search = () -> {
            List<String> chosen = names.getSelectedValuesList();
            found.clear();
            String text = name.getText().trim();
            if (!text.isEmpty()) {
                db.playerNames(text, 200).forEach(found::addElement);
            }
            for (int i = 0; i < found.size(); i++) {
                // what was chosen stays chosen; a single name, or the one typed in full, is chosen at once
                if (chosen.contains(found.get(i)) || found.size() == 1 || found.get(i).equalsIgnoreCase(text)) {
                    names.addSelectionInterval(i, i);
                }
            }
        };
        name.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                search.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                search.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                search.run();
            }
        });
        search.run();

        JComboBox<String> side = new JComboBox<>(new String[] {t("profile.side.both"), t("profile.side.white"), t("profile.side.black")});
        JRadioButton whole = new JRadioButton(t("profile.dialog.scope.all"), true);
        JRadioButton listed = new JRadioButton(t("profile.dialog.scope.listed"));
        listed.setEnabled(canList);
        ButtonGroup scope = new ButtonGroup();
        scope.add(whole);
        scope.add(listed);

        List<EngineConfig> engines = EngineList.load();
        JCheckBox mistakes = new JCheckBox(t("profile.dialog.mistakes"));
        mistakes.setEnabled(!engines.isEmpty());
        if (engines.isEmpty()) {
            mistakes.setToolTipText(t("engines.none"));
        }
        JComboBox<EngineConfig> engine = new JComboBox<>(engines.toArray(EngineConfig[]::new));
        JSpinner latest = new JSpinner(new SpinnerNumberModel(20, 1, 1000, 5));
        JSpinner seconds = new JSpinner(new SpinnerNumberModel(seconds(), 0.1, 60.0, 0.1));
        JLabel takes = new JLabel(" ");
        // a game has some forty moves, and so eighty positions
        Runnable estimate = () -> takes.setText(!mistakes.isSelected() ? " "
                : t("annotate.takes", Math.max(1, Math.round((Integer) latest.getValue() * 80 * (Double) seconds.getValue() / 60))));
        Runnable enable = () -> {
            for (JComponent c : new JComponent[] {engine, latest, seconds}) {
                c.setEnabled(mistakes.isSelected());
            }
            estimate.run();
        };
        mistakes.addActionListener(e -> enable.run());
        latest.addChangeListener(e -> estimate.run());
        seconds.addChangeListener(e -> estimate.run());
        enable.run();

        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.Y_AXIS));
        JComponent[] rows = {row(new JLabel(t("profile.dialog.name")), name), new JLabel(t("profile.dialog.names")), new JScrollPane(names),
                row(new JLabel(t("profile.dialog.side")), side), row(whole, listed), mistakes, row(new JLabel(t("annotate.engine")), engine),
                row(new JLabel(t("profile.dialog.latest")), latest, new JLabel(t("annotate.seconds")), seconds), takes};
        for (JComponent c : rows) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            p.add(c);
            p.add(Box.createVerticalStrut(6));
        }
        while (true) {
            if (JOptionPane.showConfirmDialog(owner, p, t("action.profile"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)
                    != JOptionPane.OK_OPTION) {
                return null;
            }
            Set<String> chosen = new LinkedHashSet<>(names.getSelectedValuesList());
            if (chosen.isEmpty()) {
                JOptionPane.showMessageDialog(owner, t("profile.dialog.noName"), t("action.profile"), JOptionPane.INFORMATION_MESSAGE);
                continue;
            }
            boolean analyse = mistakes.isSelected() && engine.getSelectedItem() != null;
            double perMove = (Double) seconds.getValue();
            if (analyse) {
                try {
                    java.util.prefs.Preferences.userRoot().node("cz/technecium/openchessdb").putDouble("profile.seconds", perMove);
                } catch (RuntimeException e) {
                    // asked again next time
                }
            }
            return new Request(chosen, PlayerProfile.Side.values()[side.getSelectedIndex()], listed.isSelected(),
                    analyse ? (EngineConfig) engine.getSelectedItem() : null, (Integer) latest.getValue(), perMove);
        }
    }

    private static JPanel row(JComponent... parts) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        for (JComponent part : parts) {
            row.add(part);
        }
        return row;
    }

    private static double seconds() {
        try {
            double seconds = java.util.prefs.Preferences.userRoot().node("cz/technecium/openchessdb").getDouble("profile.seconds", 0.5);
            return seconds >= 0.1 && seconds <= 60 ? seconds : 0.5;
        } catch (RuntimeException e) {
            return 0.5;
        }
    }

    /**
     * Makes the profile: reads the games, and has the engine look at the newest of them if one is given.
     * A thread that is interrupted while the engine works gets the profile with what the engine found by then.
     *
     * @param within  if not null, only games among these count
     * @param command the engine - the program and its arguments -, or null for a profile without mistakes
     * @param millis  how long the engine looks at each position
     * @param stopped says whether the user asked for the work to stop: an engine that fails then failed for that
     * @throws InterruptedException if the thread was interrupted while the games were read: there is no profile then
     */
    static Outcome make(ChessDatabase db, Set<String> names, PlayerProfile.Side side, int[] within, List<String> command, int threads,
            int hashMb, long millis, int latest, PlayerMistakes.Progress progress, java.util.function.BooleanSupplier stopped)
            throws IOException, InterruptedException {
        return make(db, names, side, within, command, threads, hashMb, List.of(), millis, latest, progress, stopped);
    }

    /** As above, for an engine that is told more when it starts: its tablebases and further options. */
    static Outcome make(ChessDatabase db, Set<String> names, PlayerProfile.Side side, int[] within, List<String> command, int threads,
            int hashMb, List<String> setup, long millis, int latest, PlayerMistakes.Progress progress,
            java.util.function.BooleanSupplier stopped) throws IOException, InterruptedException {
        PlayerProfile.Profile profile = PlayerProfile.of(db, names, side, within);
        if (command == null || profile.ids().length == 0) {
            return new Outcome(profile, null, "", 0);
        }
        try (EngineEvaluator evaluator = EngineEvaluator.start(command, threads, hashMb, setup, millis)) {
            PlayerMistakes.Mistakes mistakes = PlayerMistakes.of(db, names, PlayerProfile.latest(db, profile.ids(), latest), evaluator, progress);
            return new Outcome(profile, mistakes.games() == 0 ? null : mistakes, evaluator.name(), millis / 1000.0);
        } catch (IOException | RuntimeException e) {
            if (stopped.getAsBoolean()) {
                return new Outcome(profile, null, "", 0); // an engine stopped while starting says so with an error
            }
            throw e;
        }
    }

    /**
     * Makes the profile while a window shows how far it got and lets the user stop the engine.
     *
     * @return the profile; null if the user gave up before there was one
     * @throws IOException if the games cannot be read or the engine fails
     */
    static Outcome run(Window owner, ChessDatabase db, Request request, int[] within) throws IOException {
        JDialog dialog = new JDialog(owner, t("action.profile"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JLabel state = new JLabel(request.engine() == null ? t("profile.reading") : t("annotate.starting", request.engine().name()));
        JButton cancel = new JButton(t("annotate.cancel"));
        JPanel content = new JPanel(new BorderLayout(0, 8));
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        content.add(state, BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.setSize(460, 140);
        dialog.setLocationRelativeTo(owner);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);

        Object[] outcome = new Object[1];
        boolean[] cancelled = {false};
        EngineConfig engine = request.engine();
        Thread worker = new Thread(() -> {
            Object result;
            try {
                result = make(db, request.names(), request.side(), within, engine == null ? null : List.of(engine.path()),
                        engine == null ? 1 : engine.threads(), engine == null ? 16 : engine.hashMb(),
                        engine == null ? List.<String>of() : engine.setup(), Math.round(request.seconds() * 1000),
                        request.latest(), (done, of, game, games) -> SwingUtilities.invokeLater(() -> {
                            bar.setIndeterminate(false);
                            bar.setMaximum(of);
                            bar.setValue(done);
                            state.setText(t("profile.progress", done, of, game, games));
                        }), () -> cancelled[0]);
            } catch (InterruptedException e) {
                result = null; // stopped while the games were read
            } catch (Throwable e) { // whatever it is, the window has to close
                result = e;
            }
            Object made = result;
            SwingUtilities.invokeLater(() -> {
                outcome[0] = made;
                dialog.dispose();
            });
        }, "player-profile");
        worker.setDaemon(true);
        Runnable stop = () -> {
            cancelled[0] = true;
            worker.interrupt();
        };
        cancel.addActionListener(e -> stop.run());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                stop.run();
            }
        });
        worker.start();
        dialog.setVisible(true); // until the worker is done

        if (outcome[0] instanceof IOException e) {
            throw e;
        }
        if (outcome[0] instanceof Throwable e) {
            throw new IOException(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), e);
        }
        return (Outcome) outcome[0];
    }

    /** The colours and letters of the application, for the report on the screen. */
    static ProfileReport.Style screenStyle() {
        Color text = colour("Label.foreground", Color.BLACK), background = colour("TextPane.background", Color.WHITE);
        Color muted = colour("Label.disabledForeground", Color.GRAY), link = colour("Component.linkColor", new Color(0x1a5fb4));
        Font font = UIManager.getFont("Label.font");
        return new ProfileReport.Style(hex(text), hex(background), hex(muted), hex(link), font == null ? "sans-serif" : font.getFamily(),
                font == null ? 12 : font.getSize());
    }

    private static Color colour(String key, Color otherwise) {
        Color c = UIManager.getColor(key);
        return c == null ? otherwise : c;
    }

    private static String hex(Color c) {
        return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
    }

    /**
     * Shows the report in a window of its own.
     *
     * @param showGames called with the ids of the games behind a number the user clicked
     */
    static void show(Window owner, Outcome outcome, Consumer<int[]> showGames) {
        JDialog dialog = new JDialog(owner, t("profile.title", String.join(", ", outcome.profile().names())));
        JEditorPane page = new JEditorPane();
        page.setContentType("text/html");
        page.setEditable(false);
        page.setText(outcome.html(screenStyle()));
        page.setCaretPosition(0);
        page.addHyperlinkListener(e -> {
            String link = e.getDescription();
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && link != null && link.startsWith(ProfileReport.GAMES)) {
                showGames.accept(ids(link));
            }
        });
        JButton save = new JButton(t("profile.save")), print = new JButton(t("profile.print")), close = new JButton(t("profile.close"));
        save.addActionListener(e -> save(dialog, outcome));
        print.addActionListener(e -> {
            try {
                // on paper, dark letters on white whatever the colours of the application
                new JEditorPane("text/html", outcome.html(ProfileReport.Style.PAPER)).print();
            } catch (java.awt.print.PrinterException | RuntimeException ex) {
                JOptionPane.showMessageDialog(dialog, ex.getMessage(), "OpenChessDB", JOptionPane.ERROR_MESSAGE);
            }
        });
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.add(save);
        buttons.add(print);
        buttons.add(close);
        dialog.getContentPane().add(new JScrollPane(page), BorderLayout.CENTER);
        dialog.getContentPane().add(buttons, BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setSize(820, 760);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }

    /** The ids in a link to games. */
    static int[] ids(String link) {
        String list = link.substring(ProfileReport.GAMES.length());
        return list.isEmpty() ? new int[0] : java.util.Arrays.stream(list.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    private static void save(JDialog dialog, Outcome outcome) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(outcome.profile().names().get(0).replaceAll("[^\\p{L}\\p{N} ._-]", "").trim() + ".html"));
        if (chooser.showSaveDialog(dialog) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        Path file = chooser.getSelectedFile().toPath();
        if (!file.getFileName().toString().contains(".")) {
            file = file.resolveSibling(file.getFileName() + ".html");
        }
        if (Files.exists(file) && JOptionPane.showConfirmDialog(dialog, t("export.overwrite", file.getFileName().toString()),
                t("profile.save"), JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            write(file, outcome);
            JOptionPane.showMessageDialog(dialog, t("profile.saved.file", file.toString()), t("profile.save"), JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException | RuntimeException e) {
            JOptionPane.showMessageDialog(dialog, e.getMessage(), "OpenChessDB", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Writes the report into a file: dark letters on white, and without the links that mean something only in the application. */
    static void write(Path file, Outcome outcome) throws IOException {
        Files.writeString(file, ProfileReport.withoutLinks(outcome.html(ProfileReport.Style.PAPER)), StandardCharsets.UTF_8);
    }
}

package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.engine.EngineConfig;
import cz.technecium.openchessdb.engine.EngineLine;
import cz.technecium.openchessdb.engine.EngineList;
import cz.technecium.openchessdb.engine.UciEngine;
import cz.technecium.openchessdb.source.StockfishDownload;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/** The dialog in which the user sets up the engines: adds, changes, orders and removes them. */
public final class EngineDialog {
    private final JDialog dialog;
    private final DefaultListModel<EngineConfig> model = new DefaultListModel<>();
    private final JList<EngineConfig> list = new JList<>(model);
    /** The default button of the dialog while {@link #busy} has taken it away. */
    private JButton defaultButton;

    private EngineDialog(Window owner) {
        dialog = new JDialog(owner, t("engines.title"), Dialog.ModalityType.APPLICATION_MODAL);
        EngineList.load().forEach(model::addElement);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                EngineConfig e = (EngineConfig) value;
                return super.getListCellRendererComponent(l, describe(e), index, selected, focus);
            }
        });
        if (!model.isEmpty()) {
            list.setSelectedIndex(0);
        }
        JButton add = new JButton(t("engines.add"));
        JButton edit = new JButton(t("engines.edit"));
        JButton remove = new JButton(t("engines.remove"));
        JButton up = new JButton(t("engines.up"));
        JButton down = new JButton(t("engines.down"));
        JButton close = new JButton(t("engines.close"));
        JButton stockfish = new JButton(t("engines.stockfish"));
        stockfish.setToolTipText(t("engines.stockfish.tip"));
        stockfish.setEnabled(StockfishDownload.available());
        stockfish.addActionListener(e -> downloadStockfish());
        add.addActionListener(e -> add());
        edit.addActionListener(e -> edit());
        remove.addActionListener(e -> {
            int i = list.getSelectedIndex();
            if (i >= 0) {
                model.remove(i);
                list.setSelectedIndex(Math.min(i, model.size() - 1));
                save();
            }
        });
        up.addActionListener(e -> move(-1));
        down.addActionListener(e -> move(1));
        close.addActionListener(e -> dialog.dispose());
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    edit();
                }
            }
        });

        JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 6));
        for (JButton b : new JButton[] {add, stockfish, edit, remove, up, down}) {
            buttons.add(b);
        }
        JPanel side = new JPanel(new BorderLayout());
        side.add(buttons, BorderLayout.NORTH);
        side.add(close, BorderLayout.SOUTH);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(460, 240));
        JPanel content = new JPanel(new BorderLayout(10, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(new JLabel(t("engines.hint")), BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(side, BorderLayout.EAST);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(close);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
    }

    /** Shows the dialog and returns when the user closes it; changes are saved as they are made. */
    public static void show(Window owner) {
        new EngineDialog(owner).dialog.setVisible(true);
    }

    static String describe(EngineConfig e) {
        return t("engines.item", e.name(), e.threads(), e.hashMb(), e.path());
    }

    private void save() {
        List<EngineConfig> engines = new java.util.ArrayList<>();
        for (int i = 0; i < model.size(); i++) {
            engines.add(model.get(i));
        }
        if (!EngineList.save(engines)) {
            JOptionPane.showMessageDialog(dialog, t("engines.problem.save"), t("engines.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    private void move(int by) {
        int i = list.getSelectedIndex(), j = i + by;
        if (i >= 0 && j >= 0 && j < model.size()) {
            EngineConfig e = model.remove(i);
            model.add(j, e);
            list.setSelectedIndex(j);
            save();
        }
    }

    /** Nothing to click in the dialog while something is done in the background. */
    private void busy(boolean on) {
        dialog.setCursor(on ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : null);
        // not by the keyboard either: no default button, no closing, and the keys go to the glass pane
        dialog.setDefaultCloseOperation(on ? JDialog.DO_NOTHING_ON_CLOSE : JDialog.DISPOSE_ON_CLOSE);
        if (on) {
            defaultButton = dialog.getRootPane().getDefaultButton();
            dialog.getRootPane().setDefaultButton(null);
        } else {
            dialog.getRootPane().setDefaultButton(defaultButton);
        }
        java.awt.Component glass = dialog.getRootPane().getGlassPane();
        if (glass.getMouseListeners().length == 0) {
            glass.addMouseListener(new java.awt.event.MouseAdapter() {}); // a glass pane that listens swallows the clicks
        }
        glass.setVisible(on);
        if (on) {
            glass.setFocusable(true);
            glass.requestFocusInWindow();
        } else {
            list.requestFocusInWindow();
        }
    }

    /** What is found out about the latest Stockfish before anything is downloaded. */
    private record Found(StockfishDownload.Release release, java.nio.file.Path program) {}

    /** Gets the latest Stockfish for this computer from the Stockfish project and adds it to the list. */
    private void downloadStockfish() {
        java.nio.file.Path directory = StockfishDownload.directory();
        busy(true);
        new javax.swing.SwingWorker<Found, Void>() {
            @Override
            protected Found doInBackground() throws IOException {
                StockfishDownload.Release release = StockfishDownload.latest(AboutDialog.version());
                return new Found(release, StockfishDownload.downloaded(release, directory));
            }

            @Override
            protected void done() {
                busy(false);
                if (!dialog.isDisplayable()) {
                    return;
                }
                Found found;
                try {
                    found = get();
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    stockfishFailed(e);
                    return;
                }
                StockfishDownload.Release release = found.release();
                if (found.program() == null && JOptionPane.showConfirmDialog(dialog,
                        t("engines.stockfish.ask", release.name(), Math.max(1, release.size() >> 20), directory),
                        t("engines.stockfish"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
                    return;
                }
                fetchStockfish(release, found.program(), directory);
            }
        }.execute();
    }

    /** Downloads the release unless its program is there already, tries the program and adds it; shows how far it is. */
    private void fetchStockfish(StockfishDownload.Release release, java.nio.file.Path have, java.nio.file.Path directory) {
        JDialog progress = new JDialog(dialog, t("engines.stockfish"), Dialog.ModalityType.APPLICATION_MODAL);
        javax.swing.JProgressBar bar = new javax.swing.JProgressBar(0, 1000);
        bar.setIndeterminate(true);
        bar.setPreferredSize(new Dimension(360, bar.getPreferredSize().height));
        JButton cancel = new JButton(t("engines.stockfish.cancel"));
        java.util.concurrent.atomic.AtomicBoolean stopped = new java.util.concurrent.atomic.AtomicBoolean();
        JPanel content = new JPanel(new BorderLayout(8, 10));
        content.setBorder(BorderFactory.createEmptyBorder(14, 14, 12, 14));
        content.add(new JLabel(t("engines.stockfish.progress", release.name())), BorderLayout.NORTH);
        content.add(bar, BorderLayout.CENTER);
        JPanel south = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
        south.add(cancel);
        content.add(south, BorderLayout.SOUTH);
        progress.setContentPane(content);
        progress.setDefaultCloseOperation(JDialog.DO_NOTHING_ON_CLOSE);
        progress.pack();
        progress.setLocationRelativeTo(dialog);
        javax.swing.SwingWorker<String[], Void> worker = new javax.swing.SwingWorker<>() {
            @Override
            protected String[] doInBackground() throws IOException {
                java.nio.file.Path program = have != null ? have
                        : StockfishDownload.download(release, directory, AboutDialog.version(), (bytes, of) -> {
                            if (of > 0) {
                                int permille = (int) (bytes * 1000 / of);
                                javax.swing.SwingUtilities.invokeLater(() -> {
                                    bar.setIndeterminate(false);
                                    bar.setValue(permille);
                                });
                            }
                        }, stopped::get);
                if (program == null) {
                    return null;
                }
                javax.swing.SwingUtilities.invokeLater(() -> bar.setIndeterminate(true));
                return new String[] {probe(program.toString()), program.toString()};
            }

            @Override
            protected void done() {
                progress.dispose();
                if (isCancelled()) {
                    return; // given up, be it after the last byte: nothing is added
                }
                String[] engine;
                try {
                    engine = get();
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    stockfishFailed(e);
                    return;
                }
                if (engine != null) {
                    addDownloaded(engine[0], engine[1]);
                }
            }
        };
        // giving up does not wait for the network: a read that hangs is interrupted, and the dialog goes at once
        cancel.addActionListener(e -> {
            stopped.set(true);
            worker.cancel(true);
            progress.dispose();
        });
        worker.execute();
        progress.setVisible(true); // returns when the worker is done
    }

    /** Puts a downloaded engine into the list, or shows it there if it is in it already. */
    private void addDownloaded(String name, String path) {
        for (int i = 0; i < model.size(); i++) {
            if (model.get(i).path().equals(path)) {
                list.setSelectedIndex(i);
                JOptionPane.showMessageDialog(dialog, t("engines.stockfish.have", model.get(i).name()), t("engines.stockfish"),
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        }
        model.addElement(new EngineConfig(name, path, EngineConfig.defaultThreads(), EngineConfig.DEFAULT_HASH_MB));
        list.setSelectedIndex(model.size() - 1);
        save();
    }

    private void stockfishFailed(Exception e) {
        Throwable cause = e.getCause() == null ? e : e.getCause();
        // "UnknownHostException: api.github.com" says more than the bare host, and a failure without words has a name at least
        String what = cause.getClass() == IOException.class && cause.getMessage() != null ? cause.getMessage()
                : cause.getClass().getSimpleName() + (cause.getMessage() == null ? "" : ": " + cause.getMessage());
        JOptionPane.showMessageDialog(dialog, t("engines.stockfish.failed", what),
                t("engines.stockfish"), JOptionPane.ERROR_MESSAGE);
    }

    private void add() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(t("kib.choose.title"));
        if (chooser.showOpenDialog(dialog) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        String path = chooser.getSelectedFile().getAbsolutePath();
        // Off the event thread: a program that is no engine may leave us waiting for many seconds.
        busy(true);
        new javax.swing.SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws IOException {
                return probe(path);
            }

            @Override
            protected void done() {
                busy(false);
                String name;
                try {
                    name = get();
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    JOptionPane.showMessageDialog(dialog, t("kib.startFailed", String.valueOf(cause.getMessage())),
                            t("engines.title"), JOptionPane.ERROR_MESSAGE);
                    return;
                }
                added(name, path);
            }
        }.execute();
    }

    private void added(String name, String path) {
        EngineConfig added = form(new EngineConfig(name, path, EngineConfig.defaultThreads(), EngineConfig.DEFAULT_HASH_MB));
        if (added != null) {
            model.addElement(added);
            list.setSelectedIndex(model.size() - 1);
            save();
        }
    }

    private void edit() {
        int i = list.getSelectedIndex();
        if (i < 0) {
            return;
        }
        EngineConfig changed = form(model.get(i));
        if (changed != null) {
            model.set(i, changed);
            save();
        }
    }

    /**
     * Starts the program to see that it is a chess engine, and returns the name it gives itself.
     *
     * @throws IOException if it is not a program or does not answer like a UCI engine
     */
    static String probe(String path) throws IOException {
        if (!new File(path).canExecute()) {
            throw new IOException(t("kib.notProgram", new File(path).getName()));
        }
        try (UciEngine engine = UciEngine.start(List.of(path), 1, 16, new UciEngine.Listener() {
            @Override
            public void line(String fen, EngineLine line) {}

            @Override
            public void died(String reason) {}
        })) {
            String name = engine.name();
            return name == null || name.isBlank() ? EngineList.nameOf(path) : name;
        }
    }

    /** Asks for an engine's settings; null if the user gave up. */
    private EngineConfig form(EngineConfig engine) {
        JTextField name = new JTextField(engine.name(), 28);
        JTextField path = new JTextField(engine.path(), 28);
        JButton browse = new JButton(t("engines.browse"));
        browse.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser(new File(path.getText()).getParentFile());
            chooser.setDialogTitle(t("kib.choose.title"));
            if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                path.setText(chooser.getSelectedFile().getAbsolutePath());
            }
        });
        int cores = Runtime.getRuntime().availableProcessors();
        JSpinner threads = new JSpinner(new SpinnerNumberModel(engine.threads(), 1, 1024, 1));
        JSpinner hash = new JSpinner(new SpinnerNumberModel(engine.hashMb(), 1, 1 << 20, 64));
        JTextField tablebases = new JTextField(engine.tablebases(), 28);
        tablebases.setToolTipText(t("engines.tablebases.tip", File.pathSeparator));
        JCheckBox withoutFifty = new JCheckBox(t("engines.rule50"), !engine.fiftyMoves());
        withoutFifty.setToolTipText(t("engines.rule50.tip"));
        Runnable haveTablebases = () -> withoutFifty.setEnabled(!tablebases.getText().isBlank());
        haveTablebases.run();
        tablebases.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                haveTablebases.run();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                haveTablebases.run();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
                haveTablebases.run();
            }
        });
        JButton folder = new JButton(t("engines.browse"));
        folder.addActionListener(e -> {
            String first = tablebases.getText().split(java.util.regex.Pattern.quote(File.pathSeparator))[0].trim();
            JFileChooser chooser = new JFileChooser(first.isEmpty() ? null : new File(first));
            chooser.setDialogTitle(t("engines.tablebases.choose"));
            chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            chooser.setMultiSelectionEnabled(true); // the tables of who wins and of how are often two folders side by side
            if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                List<String> chosen = new java.util.ArrayList<>();
                for (File f : chooser.getSelectedFiles()) {
                    chosen.add(f.getAbsolutePath());
                }
                tablebases.setText(String.join(File.pathSeparator, chosen));
            }
        });
        JTextArea options = new JTextArea(String.join("\n", engine.options()), 4, 28);
        options.setToolTipText(t("engines.options.tip"));
        options.setFont(new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, name.getFont().getSize()));
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        Object[][] rows = {{t("engines.name"), name, null}, {t("engines.program"), path, browse},
                {t("engines.threads"), threads, new JLabel(t("engines.threads.note", cores))},
                {t("engines.hash"), hash, new JLabel("MB")}, {t("engines.tablebases"), tablebases, folder}};
        for (int r = 0; r < rows.length; r++) {
            c.gridy = r;
            c.gridx = 0;
            c.fill = GridBagConstraints.NONE;
            p.add(new JLabel((String) rows[r][0]), c);
            c.gridx = 1;
            c.fill = rows[r][1] instanceof JTextField ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
            p.add((java.awt.Component) rows[r][1], c);
            if (rows[r][2] != null) {
                c.gridx = 2;
                c.fill = GridBagConstraints.NONE;
                p.add((java.awt.Component) rows[r][2], c);
            }
        }
        c.gridy = rows.length;
        c.gridx = 1;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.NONE;
        p.add(withoutFifty, c);
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 1;
        c.anchor = GridBagConstraints.NORTHWEST;
        p.add(new JLabel(t("engines.options")), c);
        c.gridx = 1;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        p.add(new JScrollPane(options), c);
        c.gridy++;
        c.anchor = GridBagConstraints.WEST;
        c.fill = GridBagConstraints.NONE;
        JLabel note = new JLabel(t("engines.options.note"));
        note.setEnabled(false);
        p.add(note, c);
        while (true) {
            if (JOptionPane.showConfirmDialog(dialog, p, t("engines.form.title"), JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return null;
            }
            String problem = problem(name.getText(), path.getText(), tablebases.getText());
            if (problem == null) {
                return new EngineConfig(name.getText().trim(), path.getText().trim(), (Integer) threads.getValue(),
                        (Integer) hash.getValue(), EngineConfig.folders(tablebases.getText()), !withoutFifty.isSelected(),
                        lines(options.getText()));
            }
            JOptionPane.showMessageDialog(dialog, problem, t("engines.form.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** The further options as the user wrote them, one a line; empty lines are left out. */
    static List<String> lines(String text) {
        List<String> lines = new java.util.ArrayList<>();
        for (String line : text.split("\\R")) {
            if (!line.isBlank()) {
                lines.add(line.trim());
            }
        }
        return lines;
    }

    /** What is wrong with the settings, or null. */
    static String problem(String name, String path) {
        return problem(name, path, "");
    }

    /** What is wrong with the settings, or null; every folder of the tablebases has to be there. */
    static String problem(String name, String path, String tablebases) {
        if (name.isBlank()) {
            return t("engines.problem.name");
        }
        if (!new File(path.trim()).canExecute()) {
            return t("kib.notProgram", path.trim());
        }
        for (String folder : tablebases.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            if (!folder.isBlank() && !new File(folder.trim()).isDirectory()) {
                return t("engines.problem.tablebases", folder.trim());
            }
        }
        return null;
    }
}

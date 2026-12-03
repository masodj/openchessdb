package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.engine.EngineConfig;
import cz.technecium.openchessdb.engine.EngineLine;
import cz.technecium.openchessdb.engine.EngineList;
import cz.technecium.openchessdb.engine.UciEngine;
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
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;

/** The dialog in which the user sets up the engines: adds, changes, orders and removes them. */
public final class EngineDialog {
    private final JDialog dialog;
    private final DefaultListModel<EngineConfig> model = new DefaultListModel<>();
    private final JList<EngineConfig> list = new JList<>(model);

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
        for (JButton b : new JButton[] {add, edit, remove, up, down}) {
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
        EngineList.save(engines);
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

    private void add() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle(t("kib.choose.title"));
        if (chooser.showOpenDialog(dialog) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        String path = chooser.getSelectedFile().getAbsolutePath();
        // Off the event thread: a program that is no engine may leave us waiting for many seconds.
        dialog.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        java.awt.Component glass = dialog.getRootPane().getGlassPane();
        if (glass.getMouseListeners().length == 0) {
            glass.addMouseListener(new java.awt.event.MouseAdapter() {}); // a glass pane that listens swallows the clicks
        }
        glass.setVisible(true); // nothing to click meanwhile
        new javax.swing.SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws IOException {
                return probe(path);
            }

            @Override
            protected void done() {
                dialog.getRootPane().getGlassPane().setVisible(false);
                dialog.setCursor(null);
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
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 3, 3, 3);
        c.anchor = GridBagConstraints.WEST;
        Object[][] rows = {{t("engines.name"), name, null}, {t("engines.program"), path, browse},
                {t("engines.threads"), threads, new JLabel(t("engines.threads.note", cores))},
                {t("engines.hash"), hash, new JLabel("MB")}};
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
        while (true) {
            if (JOptionPane.showConfirmDialog(dialog, p, t("engines.form.title"), JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return null;
            }
            String problem = problem(name.getText(), path.getText());
            if (problem == null) {
                return new EngineConfig(name.getText().trim(), path.getText().trim(), (Integer) threads.getValue(),
                        (Integer) hash.getValue());
            }
            JOptionPane.showMessageDialog(dialog, problem, t("engines.form.title"), JOptionPane.WARNING_MESSAGE);
        }
    }

    /** What is wrong with the settings, or null. */
    static String problem(String name, String path) {
        if (name.isBlank()) {
            return t("engines.problem.name");
        }
        if (!new File(path.trim()).canExecute()) {
            return t("kib.notProgram", path.trim());
        }
        return null;
    }
}

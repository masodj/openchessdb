package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.source.GameSource;
import cz.technecium.openchessdb.source.SourceList;
import cz.technecium.openchessdb.source.SourceUpdates;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/** The dialog with the user's sources of games: players on chess servers whose games can be downloaded. */
final class SourcesDialog {
    /** What the dialog asks the application to do. */
    interface Actions {
        /** Downloads the new games of the source into its database and shows that database. */
        void download(GameSource source);

        /** Deletes the downloaded games of the source; false if they could not be deleted now. */
        boolean delete(GameSource source);
    }

    private final JDialog dialog;
    private final Actions actions;
    private final DefaultListModel<GameSource> model = new DefaultListModel<>();
    private final JList<GameSource> list = new JList<>(model);

    /** Says where the games of the source are kept on this computer; without a source, where those of all are. */
    static String place(GameSource source) {
        return source == null ? t("sources.place.all", SourceList.directory().toAbsolutePath())
                : t("sources.place", SourceList.database(source).toAbsolutePath());
    }

    private SourcesDialog(Window owner, Actions actions) {
        this.actions = actions;
        dialog = new JDialog(owner, t("sources.title"), Dialog.ModalityType.APPLICATION_MODAL);
        SourceList.load().forEach(model::addElement);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        if (!model.isEmpty()) {
            list.setSelectedIndex(0);
        }
        JButton add = new JButton(t("sources.add"));
        JButton remove = new JButton(t("sources.remove"));
        JButton download = new JButton(t("sources.download"));
        JButton close = new JButton(t("sources.close"));
        Runnable enable = () -> {
            remove.setEnabled(list.getSelectedValue() != null);
            download.setEnabled(list.getSelectedValue() != null);
        };
        enable.run();
        list.addListSelectionListener(e -> enable.run());
        add.addActionListener(e -> add());
        remove.addActionListener(e -> remove());
        download.addActionListener(e -> download());
        close.addActionListener(e -> dialog.dispose());
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    download();
                }
            }
        });

        JPanel buttons = new JPanel(new GridLayout(0, 1, 0, 6));
        buttons.add(add);
        buttons.add(remove);
        buttons.add(download);
        JPanel side = new JPanel(new BorderLayout());
        side.add(buttons, BorderLayout.NORTH);
        side.add(close, BorderLayout.SOUTH);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(380, 220));
        JPanel content = new JPanel(new BorderLayout(10, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(new JLabel(t("sources.hint")), BorderLayout.NORTH);
        // where the games go on this computer; a field, so that the path can be selected and copied
        javax.swing.JTextField place = new javax.swing.JTextField();
        place.setEditable(false);
        place.setBorder(BorderFactory.createEmptyBorder());
        place.setOpaque(false);
        Runnable showPlace = () -> {
            place.setText(place(list.getSelectedValue()));
            place.setCaretPosition(0);
            place.setToolTipText(place.getText());
        };
        list.addListSelectionListener(e -> showPlace.run());
        showPlace.run();
        // how often the chosen source is downloaded without the user asking
        JComboBox<String> automatic = new JComboBox<>();
        for (SourceUpdates.Interval i : SourceUpdates.Interval.values()) {
            automatic.addItem(intervalName(i));
        }
        automatic.setToolTipText(t("sources.auto.tip"));
        // read once, and again after a change: the list asks for it at every repaint
        java.util.Map<String, SourceUpdates.Interval> intervals = new java.util.HashMap<>(SourceUpdates.intervals());
        boolean[] showing = new boolean[1];
        Runnable showInterval = () -> {
            GameSource source = list.getSelectedValue();
            showing[0] = true;
            automatic.setSelectedIndex(source == null ? 0
                    : intervals.getOrDefault(source.fileName(), SourceUpdates.Interval.NEVER).ordinal());
            showing[0] = false;
            automatic.setEnabled(source != null);
        };
        list.addListSelectionListener(e -> showInterval.run());
        showInterval.run();
        automatic.addActionListener(e -> {
            GameSource source = list.getSelectedValue();
            if (!showing[0] && source != null) {
                SourceUpdates.setInterval(source, SourceUpdates.Interval.values()[automatic.getSelectedIndex()]);
                intervals.clear();
                intervals.putAll(SourceUpdates.intervals());
                list.repaint();
            }
        });
        list.setCellRenderer(new javax.swing.DefaultListCellRenderer() {
            @Override
            public java.awt.Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean selected, boolean focus) {
                super.getListCellRendererComponent(l, value, index, selected, focus);
                SourceUpdates.Interval i = intervals.getOrDefault(((GameSource) value).fileName(), SourceUpdates.Interval.NEVER);
                if (i != SourceUpdates.Interval.NEVER) {
                    setText(value + "  \u2013 " + intervalName(i).toLowerCase(cz.technecium.openchessdb.Texts.language()));
                }
                return this;
            }
        });
        JPanel automatically = new JPanel(new BorderLayout(8, 0));
        automatically.add(new JLabel(t("sources.auto")), BorderLayout.WEST);
        automatically.add(automatic, BorderLayout.CENTER);
        JPanel below = new JPanel(new BorderLayout(0, 6));
        below.add(automatically, BorderLayout.NORTH);
        below.add(place, BorderLayout.SOUTH);
        JPanel middle = new JPanel(new BorderLayout(0, 6));
        middle.add(scroll, BorderLayout.CENTER);
        middle.add(below, BorderLayout.SOUTH);
        content.add(middle, BorderLayout.CENTER);
        content.add(side, BorderLayout.EAST);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(model.isEmpty() ? add : download);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
    }

    /** Shows the dialog and returns when the user closes it or starts a download; changes are saved as they are made. */
    static void show(Window owner, Actions actions) {
        new SourcesDialog(owner, actions).dialog.setVisible(true);
    }

    static String intervalName(SourceUpdates.Interval interval) {
        return switch (interval) {
            case NEVER -> t("sources.auto.never");
            case START -> t("sources.auto.start");
            case DAILY -> t("sources.auto.daily");
            case WEEKLY -> t("sources.auto.weekly");
        };
    }

    private void save() {
        List<GameSource> sources = new ArrayList<>();
        for (int i = 0; i < model.size(); i++) {
            sources.add(model.get(i));
        }
        SourceList.save(sources);
    }

    private void add() {
        JComboBox<String> service = new JComboBox<>();
        for (GameSource.Service s : GameSource.Service.values()) {
            service.addItem(s == GameSource.Service.URL ? t("sources.service.url") : s.title());
        }
        JTextField user = new JTextField(18);
        JLabel what = new JLabel(t("sources.user"));
        JTextField title = new JTextField(18);
        JComboBox<String> encoding = new JComboBox<>(GameSource.ENCODINGS.toArray(new String[0]));
        encoding.setToolTipText(t("sources.encoding.tip"));
        JButton choose = new JButton(t("sources.choose"));
        // the competition picked from the web: its title goes with the number in the field
        GameSource[] picked = new GameSource[1];
        Runnable kind = () -> {
            GameSource.Service s = GameSource.Service.values()[service.getSelectedIndex()];
            what.setText(switch (s) {
                case LICHESS, CHESS_COM -> t("sources.user");
                case CHESS_CZ -> t("sources.competition");
                case CHESS_RESULTS -> t("sources.tournament");
                case TWIC -> t("sources.issue");
                case URL -> t("sources.address");
            });
            user.setToolTipText(s == GameSource.Service.TWIC ? t("sources.issue.tip", GameSource.FIRST_ISSUE)
                    : s == GameSource.Service.URL ? t("sources.address.tip")
                    : s == GameSource.Service.CHESS_RESULTS ? t("sources.tournament.tip") : null);
            title.setEnabled(s == GameSource.Service.URL); // the others have names of their own
            encoding.setEnabled(s == GameSource.Service.URL);
            choose.setVisible(s == GameSource.Service.CHESS_CZ);
        };
        service.addActionListener(e -> kind.run());
        kind.run();
        choose.addActionListener(e -> {
            GameSource c = CompetitionChooser.ask(javax.swing.SwingUtilities.getWindowAncestor(choose));
            if (c != null) {
                picked[0] = c;
                user.setText(c.user());
            }
        });
        JPanel field = new JPanel(new BorderLayout(6, 0));
        field.add(user, BorderLayout.CENTER);
        field.add(choose, BorderLayout.EAST);
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 6));
        form.add(new JLabel(t("sources.service")));
        form.add(service);
        form.add(what);
        form.add(field);
        form.add(new JLabel(t("sources.name")));
        form.add(title);
        form.add(new JLabel(t("sources.encoding")));
        form.add(encoding);
        while (true) {
            if (JOptionPane.showConfirmDialog(dialog, form, t("sources.form.title"), JOptionPane.OK_CANCEL_OPTION,
                    JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) {
                return;
            }
            GameSource.Service chosen = GameSource.Service.values()[service.getSelectedIndex()];
            String name = switch (chosen) {
                case LICHESS, CHESS_COM, URL -> user.getText().trim();
                case CHESS_CZ -> competitionNumber(user.getText());
                case CHESS_RESULTS -> cz.technecium.openchessdb.source.ChessResults.number(user.getText());
                case TWIC -> issueNumber(user.getText());
            };
            if (!GameSource.isValid(chosen, name)) {
                JOptionPane.showMessageDialog(dialog, switch (chosen) {
                    case LICHESS, CHESS_COM -> t("sources.problem.user");
                    case CHESS_CZ -> t("sources.problem.competition");
                    case CHESS_RESULTS -> t("sources.problem.tournament");
                    case TWIC -> t("sources.problem.issue", GameSource.FIRST_ISSUE);
                    case URL -> t("sources.problem.address");
                },
                        t("sources.form.title"), JOptionPane.WARNING_MESSAGE);
                continue;
            }
            GameSource source = picked[0] != null && picked[0].service() == chosen && picked[0].user().equals(name)
                    ? picked[0] : new GameSource(chosen, name, chosen == GameSource.Service.URL ? title.getText() : "", (String) encoding.getSelectedItem());
            for (int i = 0; i < model.size(); i++) {
                if (model.get(i).sameAs(source)) {
                    list.setSelectedIndex(i); // it is there already
                    return;
                }
            }
            model.addElement(source);
            list.setSelectedIndex(model.size() - 1);
            dialog.getRootPane().setDefaultButton(null);
            save();
            return;
        }
    }

    /** The issue of The Week in Chess to start with from what the user typed: nothing stands for the latest few. */
    static String issueNumber(String text) {
        return text.isBlank() ? "0" : text.trim();
    }

    /** The number of a competition from what the user typed or pasted: the number itself or the address of its page. */
    static String competitionNumber(String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("/soutez/(?:[a-z]+/)?(\\d+)").matcher(text);
        return m.find() ? m.group(1) : text.trim();
    }

    private void remove() {
        GameSource source = list.getSelectedValue();
        if (source == null || JOptionPane.showConfirmDialog(dialog, t("sources.remove.confirm", source.toString()),
                t("sources.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.OK_OPTION) {
            return;
        }
        if (actions.delete(source)) {
            int i = list.getSelectedIndex();
            model.remove(i);
            list.setSelectedIndex(Math.min(i, model.size() - 1));
            save();
        }
    }

    private void download() {
        GameSource source = list.getSelectedValue();
        if (source != null) {
            dialog.dispose();
            actions.download(source);
        }
    }
}

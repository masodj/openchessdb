package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.source.ChessCz;
import cz.technecium.openchessdb.source.GameSource;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;

/** Lets the user pick a team competition from the web of the Czech chess federation: by region and season. */
final class CompetitionChooser {
    private final JDialog dialog;
    /** The first item stands for the leagues of the federation itself, the others are regions. */
    private final JComboBox<Object> region = new JComboBox<>();
    private final JComboBox<String> season = new JComboBox<>();
    private final DefaultListModel<ChessCz.Competition> model = new DefaultListModel<>();
    private final JList<ChessCz.Competition> list = new JList<>(model);
    private final JLabel note = new JLabel(" ");
    private final JButton ok = new JButton(t("chooser.ok"));
    private ChessCz.Overview overview;
    /** The seasons of the league chosen among the federation's own, which are listed for the current season only. */
    private List<ChessCz.Season> leagueSeasons = List.of();
    /** The seasons of the leagues asked about so far, by the league's id: a page is read once. */
    private final java.util.Map<String, List<ChessCz.Season>> seasonsOfLeagues = new java.util.HashMap<>();
    /** Waits for the choice of a league to rest, so that going through the list by keys asks the web once. */
    private final javax.swing.Timer seasonsTimer = new javax.swing.Timer(350, e -> readLeagueSeasons());
    /** Set while the boxes are filled by the program, so that this is not taken for the user's choice. */
    private boolean filling;
    /** Counts the requests, so that an answer that comes after a newer request is dropped. */
    private int asked;
    private GameSource chosen;

    private CompetitionChooser(Window owner) {
        dialog = new JDialog(owner, t("chooser.title"), Dialog.ModalityType.APPLICATION_MODAL);
        seasonsTimer.setRepeats(false);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e -> {
            ok.setEnabled(list.getSelectedValue() != null);
            if (!e.getValueIsAdjusting()) {
                showLeagueSeasons();
            }
        });
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) {
                    choose();
                }
            }
        });
        region.addActionListener(e -> {
            if (!filling) {
                showRegion(true);
            }
        });
        season.addActionListener(e -> {
            // of a league of the federation the season only says which year of it is taken
            if (!filling && region.getSelectedItem() instanceof ChessCz.Region) {
                showRegion(false);
            }
        });
        ok.setEnabled(false);
        ok.addActionListener(e -> choose());
        JButton cancel = new JButton(t("chooser.cancel"));
        cancel.addActionListener(e -> dialog.dispose());

        // In one row whatever the type's size: the boxes are filled after the dialog is laid out, and a
        // row that wraps then would put the season where it cannot be seen. The region gives way instead.
        season.setPrototypeDisplayValue("2026/2027 ");
        JPanel seasonSide = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        seasonSide.add(new JLabel(t("chooser.season")));
        seasonSide.add(season);
        JPanel top = new JPanel(new BorderLayout(8, 0));
        top.add(new JLabel(t("chooser.region")), BorderLayout.WEST);
        top.add(region, BorderLayout.CENTER);
        top.add(seasonSide, BorderLayout.EAST);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(ok);
        buttons.add(cancel);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(note, BorderLayout.CENTER);
        bottom.add(buttons, BorderLayout.EAST);
        JScrollPane scroll = new JScrollPane(list);
        int unit = list.getFontMetrics(list.getFont()).getHeight(); // room that grows with the type
        scroll.setPreferredSize(new Dimension(Math.max(520, unit * 34), Math.max(320, unit * 20)));
        JPanel content = new JPanel(new BorderLayout(0, 10));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        content.add(top, BorderLayout.NORTH);
        content.add(scroll, BorderLayout.CENTER);
        content.add(bottom, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(ok);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        region.setEnabled(false);
        season.setEnabled(false);
        load(() -> ChessCz.overview(AboutDialog.version()), this::showOverview);
    }

    /** Shows the dialog; returns the competition picked as a source, or null. */
    static GameSource ask(Window owner) {
        CompetitionChooser chooser = new CompetitionChooser(owner);
        chooser.dialog.setVisible(true);
        return chooser.chosen;
    }

    /** Reads from the web in the background and passes what was read on; a failure is shown in the dialog. */
    private <T> void load(Callable<T> reading, Consumer<T> then) {
        int request = ++asked;
        note.setText(t("chooser.loading"));
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return reading.call();
            }

            @Override
            protected void done() {
                if (request != asked) {
                    return;
                }
                try {
                    T result = get();
                    note.setText(" ");
                    then.accept(result);
                } catch (Exception e) {
                    Throwable cause = e.getCause() != null ? e.getCause() : e;
                    note.setText(t("chooser.failed", cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage()));
                }
            }
        }.execute();
    }

    private void showOverview(ChessCz.Overview o) {
        overview = o;
        filling = true;
        region.addItem(t("chooser.national"));
        o.regions().forEach(region::addItem);
        filling = false;
        region.setEnabled(true);
        showRegion(true);
    }

    /** Lists the competitions of the region and season chosen; a newly chosen region starts at the current season. */
    private void showRegion(boolean regionChanged) {
        model.clear();
        if (!(region.getSelectedItem() instanceof ChessCz.Region r)) {
            asked++; // an answer about a region that is still on its way is of no interest any more
            note.setText(" ");
            leagueSeasons = List.of();
            setSeasons(List.of(overview.season()), overview.season());
            season.setEnabled(false);
            overview.national().forEach(model::addElement);
            return;
        }
        leagueSeasons = List.of();
        String year = regionChanged || season.getSelectedItem() == null ? overview.season() : year((String) season.getSelectedItem());
        load(() -> ChessCz.region(r, year, AboutDialog.version()), page -> {
            setSeasons(page.seasons().contains(year) ? page.seasons() : List.of(year), year);
            season.setEnabled(true);
            page.competitions().forEach(model::addElement);
            if (model.isEmpty()) {
                note.setText(t("chooser.none"));
            }
        });
    }

    /**
     * Offers the seasons of the league picked among the federation's own. The web lists those
     * leagues for the current season only, but the page of each names the years it was played in.
     * The page is asked for once the choice has rested a moment, and once per league.
     */
    private void showLeagueSeasons() {
        seasonsTimer.stop();
        if (region.getSelectedItem() instanceof ChessCz.Region || overview == null) {
            return;
        }
        leagueSeasons = List.of();
        setSeasons(List.of(overview.season()), overview.season());
        season.setEnabled(false);
        ChessCz.Competition league = list.getSelectedValue();
        if (league == null) {
            return;
        }
        List<ChessCz.Season> known = seasonsOfLeagues.get(league.id());
        if (known != null) {
            offerSeasons(league, known);
        } else {
            seasonsTimer.restart();
        }
    }

    /** Reads the seasons of the league that is picked now. A failure costs only the choice of season: the league can still be taken. */
    private void readLeagueSeasons() {
        ChessCz.Competition league = list.getSelectedValue();
        if (region.getSelectedItem() instanceof ChessCz.Region || league == null) {
            return;
        }
        int request = ++asked;
        note.setText(t("chooser.loading"));
        new SwingWorker<List<ChessCz.Season>, Void>() {
            @Override
            protected List<ChessCz.Season> doInBackground() throws Exception {
                return ChessCz.seasons(league, AboutDialog.version());
            }

            @Override
            protected void done() {
                List<ChessCz.Season> seasons = null;
                try {
                    seasons = get();
                    seasonsOfLeagues.put(league.id(), seasons);
                } catch (Exception e) {
                    // the current season stays the only one on offer
                }
                if (request == asked) {
                    note.setText(" ");
                    if (seasons != null) {
                        offerSeasons(league, seasons);
                    }
                }
            }
        }.execute();
    }

    private void offerSeasons(ChessCz.Competition league, List<ChessCz.Season> seasons) {
        if (list.getSelectedValue() != league || region.getSelectedItem() instanceof ChessCz.Region) {
            return; // another league was picked meanwhile
        }
        // the league as it is listed is its current season, whatever its page says of that year
        String current = seasons.stream().filter(s -> s.id().equals(league.id())).map(ChessCz.Season::year).findFirst().orElse(overview.season());
        List<ChessCz.Season> all = new java.util.ArrayList<>();
        all.add(new ChessCz.Season(current, league.id()));
        seasons.stream().filter(s -> !s.year().equals(current)).forEach(all::add);
        all.sort(java.util.Comparator.comparing(ChessCz.Season::year).reversed());
        leagueSeasons = all;
        setSeasons(all.stream().map(ChessCz.Season::year).toList(), current);
        season.setEnabled(all.size() > 1);
    }

    private void setSeasons(List<String> years, String selected) {
        filling = true;
        DefaultComboBoxModel<String> seasons = new DefaultComboBoxModel<>();
        years.forEach(y -> seasons.addElement(y.isEmpty() ? "" : ChessCz.seasonName(y)));
        season.setModel(seasons);
        season.setSelectedItem(selected.isEmpty() ? "" : ChessCz.seasonName(selected));
        filling = false;
    }

    /** The year a season written as "2026/2027" started in. */
    private static String year(String season) {
        return season.length() >= 4 ? season.substring(0, 4) : "";
    }

    private void choose() {
        ChessCz.Competition c = list.getSelectedValue();
        if (c != null) {
            // a league of the federation in an earlier season is another competition of the same name
            String id = c.id(), year = season.getSelectedItem() == null ? "" : year((String) season.getSelectedItem());
            if (!(region.getSelectedItem() instanceof ChessCz.Region)) {
                id = leagueSeasons.stream().filter(s -> s.year().equals(year)).map(ChessCz.Season::id).findFirst().orElse(id);
            }
            chosen = new GameSource(GameSource.Service.CHESS_CZ, id, title(c.name(),
                    region.getSelectedItem() instanceof ChessCz.Region r ? r.name() : "", (String) season.getSelectedItem()));
            dialog.dispose();
        }
    }

    /** What a competition is called among the sources: its name, the region if it is a regional one, and the season. */
    static String title(String name, String region, String season) {
        return (name + " " + region).strip() + (season == null || season.isEmpty() ? "" : " " + season);
    }
}

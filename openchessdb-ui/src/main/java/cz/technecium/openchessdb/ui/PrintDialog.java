package cz.technecium.openchessdb.ui;

import static cz.technecium.openchessdb.Texts.t;

import cz.technecium.openchessdb.db.ChessDatabase;
import cz.technecium.openchessdb.model.GameTree;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Window;
import java.awt.print.PageFormat;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;

/**
 * The print dialog: what to print (the game on the board or the games of the list), how, and a
 * preview of the pages. The printer itself is chosen in the dialog of the operating system, which
 * on most systems can also write a PDF file instead.
 */
final class PrintDialog {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(PrintDialog.class);
    /** From this many games on, the user is asked before they are all read and laid out. */
    private static final int MANY = 300;

    // what was chosen last time, for as long as the application runs
    private static boolean lastNewPage;
    private static int lastDiagramEvery;
    private static boolean lastJustified = true;
    private static int lastFontSize = 1;
    private static PageFormat lastFormat;

    private final JDialog dialog;
    private final GameTree onBoard;
    private final ChessDatabase db;
    private final int[] ids;
    private final JRadioButton board = new JRadioButton(t("print.source.board"));
    private final JRadioButton list = new JRadioButton();
    private final JCheckBox newPage = new JCheckBox(t("print.newPage"), lastNewPage);
    private final JCheckBox justified = new JCheckBox(t("print.justified"), lastJustified);
    private final javax.swing.JComboBox<String> fontSize = new javax.swing.JComboBox<>(
            new String[] {t("print.font.small"), t("print.font.medium"), t("print.font.large")});
    private final JCheckBox diagramEvery = new JCheckBox(t("print.diagramEvery"), lastDiagramEvery > 0);
    private final JSpinner diagramMoves = new JSpinner(new SpinnerNumberModel(lastDiagramEvery > 0 ? lastDiagramEvery : 10, 1, 99, 1));
    private final JLabel pageLabel = new JLabel(" ", JLabel.CENTER);
    private final JButton previous = new JButton("◀"), next = new JButton("▶");
    private final Preview preview = new Preview();

    private final JButton print = new JButton(t("print.print"));
    private final JButton setup = new JButton(t("print.pageSetup"));

    /** The paper; null until the printer has been asked for its own, which happens with the first layout. */
    private PageFormat format = lastFormat;
    /** The games of the list, read when they are first needed. */
    private List<GameTree> listGames;
    /** The games that are laid out. */
    private List<GameTree> games = List.of();
    private GamePrinter printer;
    private int page;
    /** Counts the layouts asked for, so that only the newest one is shown. */
    private int wanted;
    private boolean printing;

    private PrintDialog(Window owner, GameTree onBoard, ChessDatabase db, int[] ids, boolean selection, boolean startWithList) {
        this.onBoard = onBoard;
        this.db = db;
        this.ids = ids;
        dialog = new JDialog(owner, t("print.title"), Dialog.ModalityType.APPLICATION_MODAL);

        list.setText(selection ? t("print.source.selected", ids.length) : t("print.source.listed", ids.length));
        list.setEnabled(ids.length > 0);
        ButtonGroup source = new ButtonGroup();
        source.add(board);
        source.add(list);
        (startWithList && ids.length > 0 ? list : board).setSelected(true);
        diagramEvery.setToolTipText(t("print.diagramEvery.tip"));
        diagramMoves.setToolTipText(t("print.diagramEvery.tip"));
        diagramMoves.setEnabled(diagramEvery.isSelected());

        JPanel options = new JPanel();
        options.setLayout(new BoxLayout(options, BoxLayout.Y_AXIS));
        options.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 16));
        JPanel every = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        every.add(diagramEvery);
        every.add(Box.createHorizontalStrut(4));
        every.add(diagramMoves);
        every.add(Box.createHorizontalStrut(6));
        every.add(new JLabel(t("print.diagramEvery.moves")));
        fontSize.setSelectedIndex(lastFontSize);
        JPanel type = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        type.add(new JLabel(t("print.font")));
        type.add(Box.createHorizontalStrut(6));
        type.add(fontSize);
        for (JComponent c : new JComponent[] {board, list, newPage, justified, every, type, setup}) {
            c.setAlignmentX(0f);
        }
        options.add(board);
        options.add(list);
        options.add(Box.createVerticalStrut(14));
        options.add(newPage);
        options.add(justified);
        options.add(every);
        options.add(Box.createVerticalStrut(6));
        options.add(type);
        options.add(Box.createVerticalStrut(14));
        options.add(setup);
        options.add(Box.createVerticalGlue());

        previous.setToolTipText(t("print.previous"));
        next.setToolTipText(t("print.next"));
        JPanel pager = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
        pager.add(previous);
        pager.add(pageLabel);
        pager.add(next);
        JPanel middle = new JPanel(new BorderLayout());
        middle.add(preview, BorderLayout.CENTER);
        middle.add(pager, BorderLayout.SOUTH);

        JButton close = new JButton(t("print.close"));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        buttons.add(print);
        buttons.add(close);

        JPanel content = new JPanel(new BorderLayout());
        content.add(options, BorderLayout.WEST);
        content.add(middle, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(content);
        dialog.getRootPane().setDefaultButton(print);

        board.addActionListener(e -> layOut());
        list.addActionListener(e -> layOut());
        newPage.addActionListener(e -> layOut());
        justified.addActionListener(e -> layOut());
        fontSize.addActionListener(e -> layOut());
        diagramEvery.addActionListener(e -> {
            diagramMoves.setEnabled(diagramEvery.isSelected());
            layOut();
        });
        diagramMoves.addChangeListener(e -> layOut());
        previous.addActionListener(e -> show(page - 1));
        next.addActionListener(e -> show(page + 1));
        setup.addActionListener(e -> pageSetup());
        print.addActionListener(e -> print());
        close.addActionListener(e -> dialog.dispose());

        layOut();
        dialog.setSize(860, 760);
        dialog.setLocationRelativeTo(owner);
    }

    /**
     * Shows the dialog.
     *
     * @param onBoard       the game in the editor
     * @param db            the database of the game list, or null if none is open
     * @param ids           the games of the list that would be printed
     * @param selection     true if they are the selected games, false if all games listed
     * @param startWithList whether the dialog opens set to the games of the list
     */
    static void show(Window owner, GameTree onBoard, ChessDatabase db, int[] ids, boolean selection, boolean startWithList) {
        new PrintDialog(owner, onBoard, db, ids, selection, startWithList).dialog.setVisible(true);
    }

    private GamePrinter.Options options() {
        return new GamePrinter.Options(newPage.isSelected(), diagramEvery.isSelected() ? (Integer) diagramMoves.getValue() : 0,
                justified.isSelected(), GamePrinter.FONT_SIZES[fontSize.getSelectedIndex()]);
    }

    /**
     * Sets the chosen games for the chosen paper again and shows the first page. Reading the games
     * and laying them out can take a while, so it happens off the event thread; if the options
     * change meanwhile, only the newest layout is shown.
     */
    private void layOut() {
        boolean fromList = list.isSelected();
        if (fromList && listGames == null && ids.length >= MANY
                && JOptionPane.showConfirmDialog(dialog, t("print.many", ids.length), t("print.title"),
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) {
            board.setSelected(true);
            fromList = false;
        }
        boolean useList = fromList;
        GamePrinter.Options options = options();
        lastNewPage = newPage.isSelected();
        lastJustified = justified.isSelected();
        lastFontSize = fontSize.getSelectedIndex();
        lastDiagramEvery = options.diagramEvery();
        int mine = ++wanted;
        List<GameTree> known = useList ? listGames : List.of(onBoard);
        PageFormat paper = format;
        busy(true);
        new SwingWorker<GamePrinter, Void>() {
            private List<GameTree> chosen = known;
            private PageFormat on = paper;

            @Override
            protected GamePrinter doInBackground() throws IOException {
                if (chosen == null) {
                    chosen = read(db, ids);
                }
                if (on == null) {
                    on = printerFormat();
                }
                return new GamePrinter(chosen, on, options);
            }

            @Override
            protected void done() {
                try {
                    GamePrinter laidOut = get();
                    format = on;
                    if (useList) {
                        listGames = chosen;
                    }
                    if (mine == wanted) {
                        games = chosen;
                        printer = laidOut;
                        show(0);
                    }
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    LOG.error("Preparing the games to print failed", cause);
                    JOptionPane.showMessageDialog(dialog, t("print.loadFailed") + ":\n" + cause.getMessage(), t("print.title"), JOptionPane.ERROR_MESSAGE);
                    if (mine == wanted && useList) {
                        board.setSelected(true);
                        layOut();
                        return;
                    }
                }
                if (mine == wanted) {
                    busy(false);
                }
            }
        }.execute();
    }

    /** While pages are being prepared or printed there is nothing to print or to set up. */
    private void busy(boolean on) {
        boolean ready = !on && !printing && printer != null;
        print.setEnabled(ready);
        setup.setEnabled(ready);
        dialog.setCursor(on || printing ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : null);
    }

    /**
     * The paper of the default printer with margins of at least 15 mm, as far as the printer can
     * print there; without a printer to ask, {@link GamePrinter#defaultFormat()}.
     */
    static PageFormat printerFormat() {
        PageFormat guess = GamePrinter.defaultFormat();
        try {
            PrinterJob job = PrinterJob.getPrinterJob();
            PageFormat own = job.defaultPage();
            java.awt.print.Paper paper = own.getPaper();
            double margin = guess.getImageableX();
            paper.setImageableArea(margin, margin, paper.getWidth() - 2 * margin, paper.getHeight() - 2 * margin);
            own.setPaper(paper);
            PageFormat valid = job.validatePage(own);
            return valid.getImageableWidth() > 100 && valid.getImageableHeight() > 100 ? valid : guess;
        } catch (RuntimeException | Error e) {
            LOG.info("No printer to ask for its paper ({}), assuming the usual one", e.toString());
            return guess;
        }
    }

    private static boolean same(PageFormat a, PageFormat b) {
        return Math.abs(a.getWidth() - b.getWidth()) < 0.5 && Math.abs(a.getHeight() - b.getHeight()) < 0.5
                && Math.abs(a.getImageableX() - b.getImageableX()) < 0.5 && Math.abs(a.getImageableY() - b.getImageableY()) < 0.5
                && Math.abs(a.getImageableWidth() - b.getImageableWidth()) < 0.5
                && Math.abs(a.getImageableHeight() - b.getImageableHeight()) < 0.5;
    }

    /** The games with the given ids as they are in the database. */
    static List<GameTree> read(ChessDatabase db, int[] ids) throws IOException {
        List<GameTree> games = new ArrayList<>(ids.length);
        for (int id : ids) {
            games.add(GameTree.of(db.game(id)));
        }
        return games;
    }

    private void show(int index) {
        if (printer == null) {
            return;
        }
        page = Math.max(0, Math.min(index, printer.getNumberOfPages() - 1));
        pageLabel.setText(t("print.page", page + 1, printer.getNumberOfPages()));
        previous.setEnabled(page > 0);
        next.setEnabled(page < printer.getNumberOfPages() - 1);
        preview.repaint();
    }

    private void pageSetup() {
        try {
            if (format == null) {
                return;
            }
            PageFormat chosen = PrinterJob.getPrinterJob().pageDialog(format);
            if (chosen != format) { // the same object comes back if the user gave up
                format = chosen;
                lastFormat = chosen;
                layOut();
            }
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    private void print() {
        if (printing || printer == null) {
            return;
        }
        PrinterJob job;
        GamePrinter pages = printer;
        try {
            job = PrinterJob.getPrinterJob();
            job.setJobName("OpenChessDB");
            job.setPageable(pages);
            if (!job.printDialog()) {
                return;
            }
            // the printer chosen in that dialog may print on other paper, or not as close to its edges
            PageFormat valid = job.validatePage(format);
            if (!same(valid, format)) {
                pages = new GamePrinter(games, valid, options());
                job.setPageable(pages);
            }
        } catch (RuntimeException e) {
            failed(e);
            return;
        }
        printing = true;
        busy(true);
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws PrinterException {
                job.print();
                return null;
            }

            @Override
            protected void done() {
                printing = false;
                busy(false);
                try {
                    get();
                    dialog.dispose();
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (cause instanceof java.awt.print.PrinterAbortException) {
                        LOG.info("Printing was cancelled"); // by the user, in the print queue: nothing went wrong
                    } else {
                        failed(cause);
                    }
                }
            }
        }.execute();
    }

    private void failed(Throwable e) {
        LOG.error("Printing failed", e);
        String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        JOptionPane.showMessageDialog(dialog, t("print.failed") + ":\n" + message, t("print.title"), JOptionPane.ERROR_MESSAGE);
    }

    /** The current page as a sheet of paper, as large as fits. */
    private final class Preview extends JPanel {
        Preview() {
            setBackground(new Color(0x8A8F98));
            setPreferredSize(new Dimension(520, 640));
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            if (printer == null) {
                return;
            }
            PageFormat paper = printer.getPageFormat(page);
            double width = paper.getWidth(), height = paper.getHeight();
            double scale = Math.min((getWidth() - 24) / width, (getHeight() - 24) / height);
            if (scale <= 0) {
                return;
            }
            Graphics2D g = (Graphics2D) graphics.create();
            g.translate((getWidth() - width * scale) / 2, (getHeight() - height * scale) / 2);
            g.scale(scale, scale);
            g.setColor(new Color(0, 0, 0, 60));
            g.fill(new java.awt.geom.Rectangle2D.Double(3, 3, width, height));
            g.setColor(Color.WHITE); // paper is white in the dark theme too
            g.fill(new java.awt.geom.Rectangle2D.Double(0, 0, width, height));
            printer.paintPage(g, page);
            g.dispose();
        }
    }
}

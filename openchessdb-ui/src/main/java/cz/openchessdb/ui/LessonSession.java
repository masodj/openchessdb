package cz.openchessdb.ui;

import static cz.openchessdb.Texts.t;

import cz.openchessdb.db.Game;
import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import cz.openchessdb.source.Lesson;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

/**
 * A lesson as the window has it: the game it is about, and a tab beside its notation with the
 * people, the talk and the way to the video.
 *
 * <p>The trainer's game goes to the others whenever it changes or another move of it is shown.
 * One who follows has the trainer's game in a tab and sees what the trainer does; going through
 * the game alone, or trying moves, leaves the trainer for a while, and a button leads back.
 */
final class LessonSession implements Lesson.Listener {
    /** What a lesson needs of the window. */
    interface Outside {
        void openPage(String address, String what, String title);

        void status(String message);

        /** The lesson is over, with what to tell the user about it; null if the user ended it. */
        void lessonOver(LessonSession lesson, String message);

        /** The lesson began, or other people are in it: what the window shows of it is to be written anew. */
        default void changed() {
        }
    }

    /** Whether the lesson goes on: it began, and is not over. */
    boolean live() {
        return on && !over;
    }

    /** How many are in the lesson, the trainer among them. */
    int count() {
        return who.size();
    }

    /**
     * The trainer goes on with another game - one made ready in another tab: the tab of the lesson
     * moves beside its notation, and the others get its board. A question that is on is over.
     */
    void moveTo(GamePane other) {
        if (!trainer || !live() || other == pane) {
            return;
        }
        ask(false);
        // the talk stays in front if it was: the trainer goes on looking at what they looked at
        boolean front = pane.gameTabs.getSelectedComponent() == panel;
        int tab = pane.gameTabs.indexOfComponent(panel);
        if (tab >= 0) {
            pane.gameTabs.removeTabAt(tab);
        }
        pane = other;
        pane.gameTabs.addTab(tabTitle(), null, panel, t("lesson.tab.tip"));
        if (front) {
            pane.gameTabs.setSelectedComponent(panel);
        }
        showBoard();
    }

    /**
     * The game of the lesson is in another pane now - it went among the boards of a multiboard, or
     * out of them: the same game, so nothing goes to the others, and the tab of the lesson goes with it.
     */
    void rehome(GamePane to) {
        boolean there = pane.gameTabs.indexOfComponent(panel) >= 0, front = pane.gameTabs.getSelectedComponent() == panel;
        if (there) {
            pane.gameTabs.remove(panel);
        }
        pane = to;
        if (there) {
            pane.gameTabs.addTab(tabTitle(), null, panel, t("lesson.tab.tip"));
            if (front) {
                pane.gameTabs.setSelectedComponent(panel);
            }
        }
    }

    /** Brings the tab of the lesson to the front of its game: what was said meanwhile is read. */
    void showTab() {
        if (pane.gameTabs.indexOfComponent(panel) >= 0) {
            pane.gameTabs.setSelectedComponent(panel);
        }
        seen();
    }

    /** What others said while the tab of the lesson was not to be seen. */
    private int unread;
    /** What this one said, until it comes back in the talk: it is not news to them. */
    private final List<String> said = new java.util.ArrayList<>();

    /** How much was said since the tab of the lesson was last looked at. */
    int unread() {
        return unread;
    }

    /** How many hands are up. */
    int hands() {
        return (int) who.stream().filter(Lesson.Person::hand).count();
    }

    /** The tab of the lesson is looked at: nothing in it is news any more. */
    void seen() {
        if (unread != 0) {
            unread = 0;
            retitle();
            outside.changed();
        }
    }

    /** What the tab of the lesson is called: with the hands that are up, for the trainer, and with how much was said unseen. */
    private String tabTitle() {
        return t("lesson.tab") + (trainer && hands() > 0 ? " " + t("lesson.tab.hands", hands()) : "")
                + (unread > 0 ? " " + t("lesson.tab.unread", unread) : "");
    }

    private void retitle() {
        int tab = pane.gameTabs.indexOfComponent(panel);
        if (tab >= 0) {
            pane.gameTabs.setTitleAt(tab, tabTitle());
        }
    }

    /** The game of the lesson; the trainer can go on with another one. */
    GamePane pane;
    final boolean trainer;
    private final Outside outside;
    private final String service;
    private final Lesson lesson;
    private final PgnGames reader = new PgnGames();
    private String code = "", room = "";
    /** Where the lesson has video of its own, and this one's way into its room; null where a lesson has a room of Jitsi Meet. */
    private String videoUrl, videoToken;
    /** The button of the video was pressed, and the page opens when the new way in comes. */
    private boolean videoWanted;
    private boolean on, over;

    final JPanel panel = new JPanel(new BorderLayout(0, 4));
    private final JLabel head = new JLabel(t("lesson.connecting"));
    private final DefaultListModel<String> people = new DefaultListModel<>();
    private List<Lesson.Person> who = List.of();
    private final javax.swing.JToggleButton hand = new javax.swing.JToggleButton(t("lesson.hand.button"));
    /** A move made here with the word is on its way to the trainer: the board waits for it to come back. */
    private boolean moving;
    private final javax.swing.JToggleButton ask = new javax.swing.JToggleButton(t("lesson.ask")), lock = new javax.swing.JToggleButton(t("lesson.lock"));
    /** The trainer's question: whether it is asked, of which position, and who answered what - by number, as notation. */
    private boolean asking;
    /** The move itself, not the way to it: the way changes as more of the game is shown. */
    private MoveNode asked;
    private final java.util.Map<Integer, String> answers = new java.util.LinkedHashMap<>();
    /** Here, of one who is asked: the answer that was sent. */
    private String answered;
    private final JTextArea talk = new JTextArea();
    private final JTextField line = new JTextField();
    private final JButton back = new JButton(t("lesson.back"));

    /** The trainer's board as it came last, what of it is in the pane, and whether the pane keeps to it. */
    private Lesson.State latest;
    private String shownPgn;
    private boolean applying, following = true;

    private LessonSession(Outside outside, GamePane pane, String service, String code, String name) {
        this.outside = outside;
        this.pane = pane;
        this.service = service;
        this.trainer = code == null;
        build();
        lesson = trainer ? Lesson.lead(service, name, this) : Lesson.join(service, code, name, this);
    }

    /** Begins a lesson about the game of the pane. */
    static LessonSession lead(Outside outside, GamePane pane, String service, String name) {
        return new LessonSession(outside, pane, service, null, name);
    }

    /** Joins a lesson: its game comes into the pane. */
    static LessonSession join(Outside outside, GamePane pane, String service, String code, String name) {
        return new LessonSession(outside, pane, service, code, name);
    }

    /** The moves the trainer has been at, in any game of the lesson: what the others see of a game, unless they see all of it. */
    private final java.util.Set<MoveNode> shown = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    /** Whether the others see the whole game of the lesson, also what the trainer has not come to yet. */
    private boolean whole = java.util.prefs.Preferences.userRoot().node("cz/openchessdb").getBoolean("lesson.whole", false);
    private final javax.swing.JCheckBox wholeBox = new javax.swing.JCheckBox(t("lesson.whole"));

    /** Of a move, whether the others may see it; null if they see everything. */
    private java.util.function.Predicate<MoveNode> seenByOthers() {
        return whole ? null : shown::contains;
    }

    /** Sends the trainer's board to the others: the move it is at, and those before it, are shown from now on. */
    private void showBoard() {
        for (MoveNode n = pane.current; n != null && !n.isRoot() && shown.add(n); n = n.parent()) {
            // marked on the way
        }
        lesson.show(pane.tree, pane.current, pane.board.isFlipped(), seenByOthers());
    }

    /** The way to a move as the others know it. */
    private List<Integer> pathForOthers(MoveNode node) {
        return Lesson.shownPath(node, seenByOthers());
    }

    boolean whole() {
        return whole;
    }

    /** The trainer lets the others see the whole game, or only what was shown. */
    void setWhole(boolean all) {
        if (trainer && all != whole) {
            whole = all;
            wholeBox.setSelected(all);
            java.util.prefs.Preferences.userRoot().node("cz/openchessdb").putBoolean("lesson.whole", all);
            if (on && !over) {
                showBoard();
            }
        }
    }

    private void build() {
        JButton copy = new JButton(t("lesson.copy")), video = new JButton(t("lesson.video"));
        copy.setToolTipText(t("lesson.copy.tip"));
        video.setToolTipText(t("lesson.video.tip"));
        copy.addActionListener(e -> copyLink());
        video.addActionListener(e -> openVideo());
        back.addActionListener(e -> backToTrainer());
        back.setVisible(false);
        JPanel buttons = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 4, 0));
        JButton qr = new JButton(t("lesson.qr"));
        qr.setName("lesson.qr.show");
        qr.setToolTipText(t("lesson.qr.tip"));
        qr.addActionListener(e -> showLink());
        buttons.add(copy);
        buttons.add(qr);
        buttons.add(video);
        buttons.add(back);
        panel.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & java.awt.event.HierarchyEvent.SHOWING_CHANGED) != 0 && panel.isShowing()) {
                seen(); // the tab came to the front
            }
        });
        hand.setToolTipText(t("lesson.hand.tip"));
        hand.addActionListener(e -> lesson.hand(hand.isSelected()));
        ask.setToolTipText(t("lesson.ask.tip"));
        ask.addActionListener(e -> ask(ask.isSelected()));
        lock.setToolTipText(t("lesson.lock.tip"));
        lock.addActionListener(e -> lock(lock.isSelected()));
        wholeBox.setSelected(whole);
        wholeBox.setToolTipText(t("lesson.whole.tip"));
        wholeBox.addActionListener(e -> setWhole(wholeBox.isSelected()));
        if (trainer) {
            buttons.add(ask);
            buttons.add(lock);
            buttons.add(wholeBox);
        } else {
            buttons.add(hand);
        }
        JPanel top = new JPanel(new BorderLayout(0, 4));
        top.add(head, BorderLayout.NORTH);
        top.add(buttons, BorderLayout.CENTER);
        talk.setEditable(false);
        talk.setLineWrap(true);
        talk.setWrapStyleWord(true);
        line.setToolTipText(t("lesson.say.tip"));
        line.addActionListener(e -> {
            lesson.say(line.getText());
            line.setText("");
        });
        JList<String> list = new JList<>(people);
        list.setFocusable(false);
        if (trainer) {
            // the word is given by a click on the one who is to have it
            list.setToolTipText(t("lesson.word.tip"));
            list.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mousePressed(java.awt.event.MouseEvent e) {
                    int at = list.locationToIndex(e.getPoint());
                    if (at < 0 || at >= who.size() || !list.getCellBounds(at, at).contains(e.getPoint()) || who.get(at).trainer()) {
                        return;
                    }
                    Lesson.Person person = who.get(at);
                    javax.swing.JPopupMenu menu = new javax.swing.JPopupMenu();
                    javax.swing.JMenuItem item = new javax.swing.JMenuItem(person.word() ? t("lesson.word.take") : t("lesson.word.give", person.name()));
                    item.addActionListener(event -> giveWord(person.word() ? 0 : person.id()));
                    menu.add(item);
                    javax.swing.JMenuItem away = new javax.swing.JMenuItem(t("lesson.kick", person.name()));
                    away.addActionListener(event -> kick(person.id()));
                    menu.add(away);
                    menu.show(list, e.getX(), e.getY());
                }
            });
        }
        JSplitPane middle = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(list), new JScrollPane(talk));
        middle.setResizeWeight(0.25);
        middle.setBorder(null);
        panel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        panel.add(top, BorderLayout.NORTH);
        panel.add(middle, BorderLayout.CENTER);
        panel.add(line, BorderLayout.SOUTH);
    }

    String code() {
        return code;
    }

    boolean on() {
        return on;
    }

    /** The address for those who follow in a browser. */
    String link() {
        return Lesson.link(service, code);
    }

    /** What a trainer is shown when the lesson began: its code, its link to pass on, and a button that copies the link. */
    JPanel begunPanel() {
        JPanel all = new JPanel(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints at = new java.awt.GridBagConstraints();
        at.gridx = 0;
        at.gridy = 0;
        at.gridwidth = 2;
        at.anchor = java.awt.GridBagConstraints.WEST;
        at.insets = new java.awt.Insets(0, 0, 10, 0);
        all.add(new javax.swing.JLabel(trainer ? t("lesson.begun.note", code) : t("lesson.link.note", code)), at);
        javax.swing.JTextField address = new javax.swing.JTextField(link(), Math.min(60, Math.max(30, link().length())));
        address.setEditable(false);
        address.setName("lesson.link");
        address.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                address.selectAll();
            }
        });
        at.gridy = 1;
        at.gridwidth = 1;
        at.weightx = 1;
        at.fill = java.awt.GridBagConstraints.HORIZONTAL;
        at.insets = new java.awt.Insets(0, 0, 0, 8);
        all.add(address, at);
        JButton copyIt = new JButton(t("lesson.copy"));
        copyIt.setName("lesson.copy");
        copyIt.setToolTipText(t("lesson.copy.tip"));
        copyIt.addActionListener(e -> {
            copyLink();
            copyIt.setText(t("lesson.begun.copied"));
        });
        at.gridx = 1;
        at.weightx = 0;
        at.fill = java.awt.GridBagConstraints.NONE;
        at.insets = new java.awt.Insets(0, 0, 0, 0);
        all.add(copyIt, at);
        // the link as a QR code, for a phone to read off the screen, and to pass on as a picture
        java.awt.image.BufferedImage code = QrCode.picture(link(), 4);
        if (code != null) {
            javax.swing.JLabel shown = new javax.swing.JLabel(new javax.swing.ImageIcon(code));
            shown.setName("lesson.qr");
            at.gridx = 0;
            at.gridy = 2;
            at.anchor = java.awt.GridBagConstraints.CENTER;
            at.insets = new java.awt.Insets(12, 0, 0, 8);
            all.add(shown, at);
            JButton copyCode = new JButton(t("lesson.begun.qr"));
            copyCode.setName("lesson.qr.copy");
            copyCode.setToolTipText(t("lesson.begun.qr.tip"));
            copyCode.addActionListener(e -> {
                if (copyQr()) {
                    copyCode.setText(t("lesson.begun.copied"));
                }
            });
            at.gridx = 1;
            at.anchor = java.awt.GridBagConstraints.SOUTH;
            at.insets = new java.awt.Insets(12, 0, 0, 0);
            all.add(copyCode, at);
        }
        return all;
    }

    /** Shows the trainer the link of the lesson that began, in a window that is not in the way of the lesson. */
    private void showBegun() {
        showLink(t("lesson.begun.title"));
    }

    /** Shows the link of the lesson and its QR code again, whenever somebody else is to be let in. */
    void showLink() {
        if (on && !over) {
            showLink(t("lesson.qr.title", code));
        }
    }

    private void showLink(String title) {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        javax.swing.JOptionPane message = new javax.swing.JOptionPane(begunPanel(), javax.swing.JOptionPane.INFORMATION_MESSAGE);
        javax.swing.JDialog dialog = message.createDialog(SwingUtilities.getWindowAncestor(pane), title);
        dialog.setModal(false);
        dialog.setVisible(true);
    }

    /** The link of the lesson as a QR code, big enough to be pasted and read; null if the link is too long for one. */
    java.awt.image.BufferedImage qrPicture() {
        return QrCode.picture(link(), 10);
    }

    /** Puts the QR code of the link on the clipboard, as a picture. */
    boolean copyQr() {
        java.awt.image.BufferedImage picture = on ? qrPicture() : null;
        if (picture == null) {
            return false;
        }
        try {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new GamePane.PictureOnClipboard(picture), null);
            outside.status(t("lesson.qr.copied", code));
            return true;
        } catch (RuntimeException e) { // no clipboard to be had, or it is busy
            outside.status(link());
            return false;
        }
    }

    void copyLink() {
        if (on) {
            try {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(link()), null);
                outside.status(t("lesson.copied", code));
            } catch (RuntimeException e) { // no clipboard to be had, or it is busy: the link is shown instead
                outside.status(link());
            }
        }
    }

    void openVideo() {
        if (on && videoToken != null) {
            // a way into the lesson's own video is good for a short time only: the page opens with a new one
            videoWanted = true;
            lesson.askVideo();
        } else if (on) {
            outside.openPage(videoAddress(), t("lesson.video.address"), t("action.lesson"));
        }
    }

    /** What the button of the video opens: the page of the lesson's own video, or its room of Jitsi Meet. */
    String videoAddress() {
        return videoToken != null ? Lesson.videoPage(service, code, videoUrl, videoToken) : Lesson.video(room);
    }

    /** The talk of the lesson so far, a line for everything said. */
    String talk() {
        return talk.getText();
    }

    List<String> people() {
        return java.util.Collections.list(people.elements());
    }

    void say(String text) {
        said.add(text.replaceAll("\\s+", " ").strip());
        lesson.say(text);
    }

    /** The trainer gives the word to the one of the number - who may then move on the board of the lesson - or takes it back with 0. */
    void giveWord(int to) {
        if (trainer) {
            lesson.word(to);
        }
    }

    /**
     * The trainer asks everybody for a move at the position on the board - each answers alone, and
     * only the trainer sees who answered what - or ends the question.
     */
    void ask(boolean on) {
        if (!trainer || !this.on || on == asking) {
            return;
        }
        ask.setSelected(on);
        if (on) {
            asked = pane.current;
            answers.clear();
            talk.append(t("lesson.ask.begun") + "\n");
        } else {
            talk.append((answers.isEmpty() ? t("lesson.ask.none") : t("lesson.ask.result", tally())) + "\n");
        }
        talk.setCaretPosition(talk.getDocument().getLength());
        lesson.ask(on);
    }

    /** The answers so far, the most frequent first: "Nf3 3×, e4 1×". */
    String tally() {
        java.util.Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        answers.values().forEach(san -> counts.merge(san, 1, Integer::sum));
        return counts.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue())
                .map(one -> one.getKey() + " " + one.getValue() + "\u00d7").collect(java.util.stream.Collectors.joining(", "));
    }

    /** The trainer sends the one of the number away from the lesson. */
    void kick(int who) {
        if (trainer) {
            lesson.kick(who);
        }
    }

    /** The trainer locks the lesson, so that nobody joins it any more, or opens it again. */
    void lock(boolean locked) {
        if (trainer) {
            lesson.lock(locked);
        }
    }

    boolean locked() {
        return lock.isSelected();
    }

    /** Whether the trainer asks everybody for a move now. */
    boolean asking() {
        return asking;
    }

    /** Puts the hand up, to ask the trainer for the word, or down. */
    void raiseHand(boolean up) {
        hand.setSelected(up);
        lesson.hand(up);
    }

    /** The number the service knows this one by; 0 before it said. */
    int me() {
        return lesson.me();
    }

    /** Whether this one has the word. */
    boolean hasWord() {
        for (Lesson.Person person : who) {
            if (person.id() == lesson.me() && person.word()) {
                return true;
            }
        }
        return false;
    }

    private boolean tooBig;

    @Override
    public void tooBig(boolean on) {
        SwingUtilities.invokeLater(() -> {
            tooBig = on;
            if (!over) {
                head.setText(head());
            }
        });
    }

    private String head() {
        return tooBig ? t("lesson.tooBig") : trainer ? t("lesson.head.trainer", code) : asking && answered != null ? t("lesson.head.answered", code, answered)
                : asking ? t("lesson.head.asked", code) : hasWord() ? t("lesson.head.word", code) : t("lesson.head", code);
    }

    /** Whether the pane shows what the trainer shows. */
    boolean following() {
        return following;
    }

    JButton backButton() {
        return back;
    }

    /** The game of the pane changed, or shows another move: the trainer's goes to the others, another's is its own way. */
    void changed(GamePane which) {
        if (which != pane || over) {
            return;
        }
        if (trainer) {
            if (on) {
                showBoard();
            }
        } else if (!applying && latest != null && !moving && following && (hasWord() || asking) && !pane.current.isRoot()
                && latest.pgn().equals(shownPgn) && path(pane.current.parent()).equals(latest.path())) {
            // an answer to the trainer's question, or a move made with the word: it goes to the trainer,
            // and the board here goes back to the trainer's
            moving = true;
            String uci = cz.openchessdb.db.chess.Move.uci(pane.current.move());
            if (asking) {
                answered = pane.current.san();
                head.setText(head());
                lesson.answer(latest.path(), uci);
            } else {
                lesson.move(latest.path(), uci);
            }
            SwingUtilities.invokeLater(() -> {
                moving = false;
                backToTrainer();
            });
        } else if (!applying && latest != null && !moving) {
            following = !pane.dirty && latest.pgn().equals(shownPgn) && path(pane.current).equals(latest.path());
            back.setVisible(!following);
        }
    }

    private static List<Integer> path(MoveNode node) {
        List<Integer> path = new ArrayList<>();
        for (MoveNode n = node; !n.isRoot(); n = n.parent()) {
            path.add(0, n.parent().children().indexOf(n));
        }
        return path;
    }

    /** Back to what the trainer shows; what was tried meanwhile is given up. */
    void backToTrainer() {
        following = true;
        if (pane.dirty) {
            shownPgn = null;
        }
        apply();
    }

    private void apply() {
        Lesson.State state = latest;
        if (state == null || over) {
            return;
        }
        applying = true;
        try {
            if (!state.pgn().equals(shownPgn)) {
                Game game = reader.read(state.pgn());
                if (game == null) {
                    return;
                }
                pane.loadingGame = true;
                try {
                    pane.setGame(GameTree.of(game), -1, null);
                } finally {
                    pane.loadingGame = false;
                }
                shownPgn = state.pgn();
            }
            MoveNode to = pane.tree.root();
            for (int step : state.path()) {
                if (step < 0 || step >= to.children().size()) {
                    break;
                }
                to = to.children().get(step);
            }
            if (pane.board.isFlipped() != state.flipped()) {
                pane.board.setFlipped(state.flipped());
            }
            pane.select(to);
        } finally {
            applying = false;
            back.setVisible(false);
        }
    }

    /** Ends the lesson - for everybody, if this is its trainer - or leaves it. */
    void end() {
        if (!over) {
            lesson.close();
            cleanUp();
        }
    }

    private void cleanUp() {
        over = true;
        on = false;
        reader.close();
        int tab = pane.gameTabs.indexOfComponent(panel);
        if (tab >= 0) {
            pane.gameTabs.removeTabAt(tab);
        }
    }

    // what the connection says, on its thread

    @Override
    public void began(String lessonCode, String lessonRoom) {
        SwingUtilities.invokeLater(() -> {
            if (over) {
                return;
            }
            code = lessonCode;
            room = lessonRoom;
            on = true;
            head.setText(head());
            pane.gameTabs.addTab(tabTitle(), null, panel, t("lesson.tab.tip"));
            pane.gameTabs.setSelectedComponent(panel);
            outside.changed();
            if (trainer) {
                showBoard();
                showBegun();
            }
        });
    }

    @Override
    public void state(Lesson.State state) {
        SwingUtilities.invokeLater(() -> {
            latest = state;
            if (following) {
                apply();
            } else {
                back.setVisible(true);
            }
        });
    }

    @Override
    public void chat(String from, String text) {
        SwingUtilities.invokeLater(() -> {
            talk.append(from + ": " + text + "\n");
            talk.setCaretPosition(talk.getDocument().getLength());
            // what another said while the tab is not looked at is news: the tab and the window say so
            if (!said.remove(text)) {
                Sounds.play(Sounds.Kind.MESSAGE);
                if (!panel.isShowing()) {
                    unread++;
                    retitle();
                    outside.changed();
                }
            }
        });
    }

    @Override
    public void people(List<Lesson.Person> now) {
        SwingUtilities.invokeLater(() -> {
            // a hand that was not up before is heard by the trainer
            java.util.Set<Integer> up = new java.util.HashSet<>();
            for (Lesson.Person person : who) {
                if (person.hand()) {
                    up.add(person.id());
                }
            }
            for (Lesson.Person person : now) {
                if (trainer && person.hand() && !up.contains(person.id())) {
                    Sounds.play(Sounds.Kind.HAND);
                    break;
                }
            }
            who = now;
            showPeople();
            retitle();
            outside.changed();
        });
    }

    /**
     * The list of the people as it is now. On the event thread, and at once: put off, an older
     * list could come after a newer one.
     */
    private void showPeople() {
        {
            people.clear();
            for (Lesson.Person person : who) {
                people.addElement(person.trainer() ? t("lesson.trainer", person.name())
                        : answers.containsKey(person.id()) ? t("lesson.answered.with", person.name(), answers.get(person.id()))
                        : person.answered() ? t("lesson.answered", person.name())
                        : person.word() ? t("lesson.word", person.name())
                        : person.hand() ? t("lesson.hand", person.name()) : person.name());
                if (person.id() == lesson.me() && !person.hand()) {
                    hand.setSelected(false); // the trainer heard it
                }
            }
            if (on && !over) {
                head.setText(head());
            }
        }
    }

    @Override
    public void video(String url, String token) {
        SwingUtilities.invokeLater(() -> {
            videoUrl = url;
            videoToken = token;
            if (videoWanted && on && !over) {
                videoWanted = false;
                outside.openPage(videoAddress(), t("lesson.video.address"), t("action.lesson"));
            }
        });
    }

    @Override
    public void asking(boolean now) {
        SwingUtilities.invokeLater(() -> {
            asking = now;
            answered = null;
            ask.setSelected(now);
            if (!now && trainer) {
                answers.clear();
                showPeople();
            }
            if (on && !over) {
                head.setText(head());
            }
        });
    }

    @Override
    public void locked(boolean now) {
        SwingUtilities.invokeLater(() -> lock.setSelected(now));
    }

    /** An answer to the question: the trainer sees it beside the name of the one who gave it. */
    @Override
    public void answer(int from, List<Integer> path, String uci) {
        SwingUtilities.invokeLater(() -> {
            MoveNode at = asked;
            if (over || !trainer || !asking || at == null) {
                return;
            }
            // the way to the move of the question as the others know it now; nowhere, if the game changed since
            List<Integer> way = pathForOthers(at);
            if (!path.equals(way) || Lesson.shownAt(pane.tree.root(), way, seenByOthers()) != at) {
                return;
            }
            int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
            int n = at.board().legalMoves(legal);
            for (int i = 0; i < n; i++) {
                if (cz.openchessdb.db.chess.Move.uci(legal[i]).equals(uci)) {
                    answers.put(from, cz.openchessdb.db.chess.San.format(at.board(), legal[i], legal, n));
                    showPeople();
                    return;
                }
            }
        });
    }

    /** The one who has the word made a move: it is played on the board of the lesson, if the board is still where it was. */
    @Override
    public void move(int from, List<Integer> path, String uci) {
        SwingUtilities.invokeLater(() -> {
            boolean theirs = false;
            for (Lesson.Person person : who) {
                theirs |= person.id() == from && person.word();
            }
            if (over || !trainer || !theirs || !path.equals(pathForOthers(pane.current))) {
                return;
            }
            int[] legal = new int[cz.openchessdb.db.chess.Board.MAX_MOVES];
            int n = pane.current.board().legalMoves(legal);
            for (int i = 0; i < n; i++) {
                if (cz.openchessdb.db.chess.Move.uci(legal[i]).equals(uci)) {
                    pane.movePlayed(legal[i]);
                    return;
                }
            }
        });
    }

    @Override
    public void waiting(boolean waiting) {
        SwingUtilities.invokeLater(() -> {
            if (!over) {
                head.setText(waiting ? t("lesson.waiting") : head());
            }
        });
    }

    @Override
    public void over(String reason) {
        SwingUtilities.invokeLater(() -> {
            if (over) {
                return;
            }
            cleanUp();
            String message = reason == null ? t("lesson.over") : switch (reason) {
                case "nolesson" -> t("lesson.over.nolesson");
                case "full" -> t("lesson.over.full");
                case "busy" -> t("lesson.over.busy");
                case "kicked" -> t("lesson.over.kicked");
                case "locked" -> t("lesson.over.locked");
                default -> t("lesson.over.failed", reason);
            };
            outside.lessonOver(this, message);
        });
    }
}

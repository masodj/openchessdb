package cz.openchessdb.source;

import cz.openchessdb.model.GameTree;
import cz.openchessdb.model.MoveNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A lesson on a shared board, from the side of one who is in it: the connection to the service of
 * the lessons and what goes over it. The trainer sends the game and the place in it; the others
 * get them. Everybody can talk.
 *
 * <p>A connection that breaks is taken up again a few times: the trainer leads on with the key
 * the service gave, the others join again by the code. {@link Listener} methods are called on a
 * thread of the connection.
 */
public final class Lesson implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger(Lesson.class);
    /** Where the service of the lessons is, unless the user says otherwise. */
    public static final String SERVICE = "https://openchessdb.cz/lesson/";
    private static final int[] AGAIN_AFTER_SECONDS = {1, 3, 6, 12, 20};

    /** Somebody in the lesson. */
    /**
     * Somebody in the lesson.
     *
     * @param id the number the service knows them by; 0 while it has not said
     * @param hand has a hand up, to ask for the word
     * @param word has the word: may make a move on the trainer's board
     * @param answered has answered the trainer's question
     */
    public record Person(String name, boolean trainer, int id, boolean hand, boolean word, boolean answered) {
        public Person(String name, boolean trainer) {
            this(name, trainer, 0, false, false, false);
        }
    }

    /** What the trainer's board shows: the game, and the way to the move it is at - which child at every move. */
    public record State(String pgn, List<Integer> path, boolean flipped) {}

    public interface Listener {
        /** The lesson is on: its code for the others, and the room of its video. */
        void began(String code, String room);

        void state(State state);

        void chat(String from, String text);

        void people(List<Person> people);

        /** To the trainer: the one of the number, who has the word, made a move at the position the path leads to. */
        default void move(int from, List<Integer> path, String uci) {
        }

        /**
         * The lesson has video of its own: where its server is - an address, or a path beside the
         * page of the lessons - and this one's way into the room.
         */
        default void video(String url, String token) {
        }

        /** The trainer asks everybody for a move ({@code true}), or the question is over. */
        default void asking(boolean on) {
        }

        /** To the trainer: the answer of the one of the number to the question, a move at the position the path leads to. */
        default void answer(int from, List<Integer> path, String uci) {
        }

        /** To the trainer: the lesson is locked - nobody joins it - or open again. */
        default void locked(boolean on) {
        }

        /** The connection broke and is being taken up again ({@code true}), or is back. */
        void waiting(boolean on);

        /** The game of the lesson is too big for the service, so the others do not see it as it is now - or it fits again. */
        default void tooBig(boolean on) {
        }

        /** The lesson is over: ended by the trainer (null), or for a reason - a word of the service, or what went wrong. */
        void over(String reason);
    }

    private final URI service;
    private final Listener listener;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final String name;
    private final boolean trainer;
    private String code, key;
    /** What a follower comes back with after a broken connection: a lesson locked meanwhile lets them in with it. */
    private volatile String pass;
    /** When a board went to the service last, whether one waits to go, and whether the game is too big to go at all. */
    private long sentAt;
    private boolean waitingToSend, tooBig;
    /** Boards go at most this often, the latest one: going through a game fast is no flood for the service. */
    private static final long PACE_MILLIS = 150;
    /** The service takes no message longer than 256 KB: a game that does not fit is not sent, and the trainer is told. */
    static final int MOST_BYTES = 240_000;
    private volatile WebSocket socket;
    private volatile boolean closed, on;
    private int attempt;
    private String lastState;
    private List<Person> people = List.of();
    private volatile int me;

    private Lesson(String service, Listener listener, String name, boolean trainer, String code) {
        String base = service.endsWith("/") ? service : service + "/";
        this.service = URI.create(base.replaceFirst("^http", "ws") + "ws");
        this.listener = listener;
        this.name = name.replaceAll("\\s+", " ").strip();
        this.trainer = trainer;
        this.code = code;
    }

    /** Begins a lesson as its trainer. */
    public static Lesson lead(String service, String name, Listener listener) {
        Lesson lesson = new Lesson(service, listener, name, true, null);
        lesson.connect();
        return lesson;
    }

    /** Joins the lesson with the code. */
    public static Lesson join(String service, String code, String name, Listener listener) {
        Lesson lesson = new Lesson(service, listener, name, false, code.strip().toUpperCase(java.util.Locale.ROOT));
        lesson.connect();
        return lesson;
    }

    /** The address others open in a browser to follow the lesson. */
    public static String link(String service, String code) {
        return (service.endsWith("/") ? service : service + "/") + "?" + code;
    }

    /** The address of the video of a lesson. */
    public static String video(String room) {
        return "https://meet.jit.si/" + room;
    }

    /**
     * The page of the video of a lesson that has video of its own, for the browser. The way into
     * the room is after the # of the address: the browser keeps that to itself.
     */
    public static String videoPage(String service, String code, String url, String token) {
        String base = service.endsWith("/") ? service : service + "/";
        return base + "video.html#c=" + java.net.URLEncoder.encode(code, java.nio.charset.StandardCharsets.UTF_8)
                + "&u=" + java.net.URLEncoder.encode(url, java.nio.charset.StandardCharsets.UTF_8)
                + "&t=" + java.net.URLEncoder.encode(token, java.nio.charset.StandardCharsets.UTF_8);
    }

    public boolean trainer() {
        return trainer;
    }

    public String code() {
        return code;
    }

    private void connect() {
        http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15)).buildAsync(service, new WebSocket.Listener() {
            private final StringBuilder part = new StringBuilder();

            @Override
            public void onOpen(WebSocket webSocket) {
                socket = webSocket;
                webSocket.sendText(!trainer ? (pass == null ? "join " + code + " " + name : "rejoin " + code + " " + pass + " " + name) : key == null ? "create " + name : "resume " + code + " " + key + " " + name, true);
                webSocket.request(1);
            }

            @Override
            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                part.append(data);
                if (last) {
                    String message = part.toString();
                    part.setLength(0);
                    try {
                        got(message);
                    } catch (RuntimeException e) {
                        LOG.warn("A message of the lesson could not be read", e);
                    }
                }
                webSocket.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                broke(webSocket, null);
                return null;
            }

            @Override
            public void onError(WebSocket webSocket, Throwable error) {
                broke(webSocket, error);
            }
        }).exceptionally(error -> {
            broke(null, error);
            return null;
        });
    }

    private void got(String message) {
        int space = message.indexOf(' ');
        String word = space < 0 ? message : message.substring(0, space), rest = space < 0 ? "" : message.substring(space + 1);
        switch (word) {
            case "created", "joined" -> {
                String[] parts = rest.split(" ");
                code = parts[0];
                if (word.equals("created")) {
                    key = parts[1];
                }
                boolean back = on;
                on = true;
                attempt = 0;
                if (back) {
                    listener.waiting(false);
                    if (trainer && lastState != null) {
                        sendState(); // those who came meanwhile have the board as it is
                    }
                } else {
                    listener.began(code, parts[parts.length - 1]);
                }
            }
            case "state" -> {
                State state = read(rest);
                if (state != null) {
                    listener.state(state);
                }
            }
            case "chat" -> {
                int tab = rest.indexOf('\t');
                if (tab >= 0) {
                    listener.chat(rest.substring(0, tab), rest.substring(tab + 1));
                }
            }
            case "people" -> {
                List<Person> now = new ArrayList<>();
                for (String one : rest.split("\t")) {
                    if (!one.isEmpty()) {
                        now.add(one.startsWith("*") ? new Person(one.substring(1), true) : new Person(one, false));
                    }
                }
                people = now; // who is who by number comes right after, with the seats
            }
            case "seats" -> {
                // the own number, then number:what for everybody, as the people stand
                String[] seats = rest.split(" ");
                List<Person> now = new ArrayList<>();
                for (int i = 1; i < seats.length && i <= people.size(); i++) {
                    String[] seat = seats[i].split(":", 2);
                    String what = seat.length > 1 ? seat[1] : "";
                    Person person = people.get(i - 1);
                    now.add(new Person(person.name(), person.trainer(), Integer.parseInt(seat[0]), what.contains("h"), what.contains("w"), what.contains("a")));
                }
                if (now.size() == people.size()) {
                    me = Integer.parseInt(seats[0]);
                    people = now;
                    listener.people(now);
                }
            }
            case "video" -> {
                String[] parts = rest.split(" ");
                if (parts.length == 2) {
                    listener.video(parts[0], parts[1]);
                }
            }
            case "pass" -> pass = rest;
            case "asking" -> listener.asking(rest.equals("on"));
            case "locked" -> listener.locked(rest.equals("on"));
            case "move", "answer" -> {
                // number, the way to the position as numbers with commas (or a dash), the move
                String[] parts = rest.split(" ");
                if (parts.length == 3) {
                    List<Integer> path = new ArrayList<>();
                    for (String step : parts[1].split(",")) {
                        if (!step.isEmpty() && !step.equals("-")) {
                            path.add(Integer.parseInt(step));
                        }
                    }
                    if (word.equals("move")) {
                        listener.move(Integer.parseInt(parts[0]), path, parts[2]);
                    } else {
                        listener.answer(Integer.parseInt(parts[0]), path, parts[2]);
                    }
                }
            }
            case "ended" -> finish(null);
            case "error" -> {
                // without a lesson there is nothing to go on with; the other words are about one message only
                // a trainer who was too fast for the service is let go by it and comes back: the lesson goes on
                if (List.of("nolesson", "full", "busy", "kicked", "locked").contains(rest) || rest.equals("flood") && !trainer) {
                    finish(rest);
                } else {
                    LOG.info("The service of the lessons answered: {}", message);
                }
            }
            default -> LOG.info("The service of the lessons sent what is not known here: {}", word);
        }
    }

    private void finish(String reason) {
        if (!closed) {
            close();
            listener.over(reason);
        }
    }

    private synchronized void broke(WebSocket which, Throwable error) {
        if (closed || which != null && which != socket) {
            return;
        }
        socket = null;
        // a lesson that never began is not tried again: the address is wrong, or there is no network
        if (!on || attempt >= AGAIN_AFTER_SECONDS.length) {
            LOG.info("The connection to the lesson is gone", error);
            finish(error == null ? "closed" : String.valueOf(error.getCause() != null ? error.getCause().getMessage() : error.getMessage()));
            return;
        }
        if (attempt == 0) {
            listener.waiting(true);
        }
        int seconds = AGAIN_AFTER_SECONDS[attempt++];
        LOG.info("The connection to the lesson broke; trying again in {} s", seconds);
        java.util.concurrent.CompletableFuture.delayedExecutor(seconds, java.util.concurrent.TimeUnit.SECONDS).execute(() -> {
            if (!closed) {
                connect();
            }
        });
    }

    private synchronized void send(String message) {
        WebSocket to = socket;
        if (to != null && !closed) {
            to.sendText(message, true);
        }
    }

    /** The number the service knows this one by; 0 before it said. */
    public int me() {
        return me;
    }

    /** Puts a hand up, to ask the trainer for the word, or down. */
    /**
     * Asks for a new way into the video of the lesson: one is good for a short time only. It
     * comes to {@link Listener#video}.
     */
    public void askVideo() {
        send("video");
    }

    public void hand(boolean up) {
        send("hand " + (up ? "on" : "off"));
    }

    /** The trainer gives the word to the one of the number, or takes it back with 0. */
    public void word(int to) {
        send("word " + to);
    }

    /** One who has the word makes a move on the trainer's board, at the position the path leads to. */
    public void move(List<Integer> path, String uci) {
        send("move " + way(path) + " " + uci);
    }

    /** The trainer asks everybody for a move at the position on the board, or ends the question. */
    public void ask(boolean on) {
        send("ask " + (on ? "on" : "off"));
    }

    /** An answer to the trainer's question: a move at the position the path leads to. Only the trainer learns it. */
    public void answer(List<Integer> path, String uci) {
        send("answer " + way(path) + " " + uci);
    }

    /** The trainer sends the one of the number away from the lesson. */
    public void kick(int who) {
        send("kick " + who);
    }

    /** The trainer locks the lesson, so that nobody joins it any more, or opens it again. */
    public void lock(boolean on) {
        send("lock " + (on ? "on" : "off"));
    }

    private static String way(List<Integer> path) {
        StringBuilder way = new StringBuilder();
        for (int step : path) {
            way.append(way.isEmpty() ? "" : ",").append(step);
        }
        return way.isEmpty() ? "-" : way.toString();
    }

    /** The trainer's board, for the others; what was sent last is not sent again. */
    public synchronized void show(GameTree game, MoveNode at, boolean flipped) {
        show(game, at, flipped, null);
    }

    /**
     * The trainer's board, for the others, with only so much of the game as was shown: the moves
     * and variations the trainer has not come to yet stay with the trainer.
     *
     * @param shown says of a move whether the others may see it; null if they may see all. The move
     *              the board is at and those before it are to be among them.
     */
    public synchronized void show(GameTree game, MoveNode at, boolean flipped, java.util.function.Predicate<MoveNode> shown) {
        String state = write(game, at, flipped, shown);
        if (trainer && !state.equals(lastState)) {
            lastState = state;
            long wait = sentAt + PACE_MILLIS - System.currentTimeMillis();
            if (wait <= 0) {
                sendState();
            } else if (!waitingToSend) {
                waitingToSend = true;
                java.util.concurrent.CompletableFuture.delayedExecutor(wait, java.util.concurrent.TimeUnit.MILLISECONDS).execute(this::sendLater);
            }
        }
    }

    private synchronized void sendLater() {
        waitingToSend = false;
        sendState();
    }

    /** Sends the board as it is now - unless the game is too big for the service, which the trainer is told. */
    private synchronized void sendState() {
        String state = lastState;
        boolean big = state.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MOST_BYTES;
        if (big != tooBig) {
            tooBig = big;
            listener.tooBig(big);
        }
        if (!big) {
            sentAt = System.currentTimeMillis();
            send("state " + state);
        }
    }

    public void say(String text) {
        if (!text.isBlank()) {
            send("chat " + text.replaceAll("\\s+", " ").strip());
        }
    }

    /** Ends the lesson for everybody, if this is its trainer; leaves it otherwise. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        if (trainer) {
            send("end");
        }
        closed = true;
        WebSocket open = socket;
        if (open != null) {
            open.sendClose(WebSocket.NORMAL_CLOSURE, "").exceptionally(e -> null);
        }
    }

    /**
     * The board as a message. For the application: the game and the way to the move. For the page in
     * a browser, which knows no chess: the position, the last move, the arrows and squares, the
     * moves that led there and what is said of the move.
     */
    static String write(GameTree game, MoveNode at, boolean flipped, java.util.function.Predicate<MoveNode> shown) {
        if (shown == null) {
            return write(game, at, flipped);
        }
        GameTree part = game.copy();
        MoveNode[] twin = {part.root()};
        boolean[] cut = {false};
        prune(part, game.root(), part.root(), at, shown, twin, cut);
        if (cut[0]) {
            // what the heading says of the moves that are not there: how the game ended, what opening it became
            part.tags().put("Result", "*");
            for (String telling : new String[] {"ECO", "Opening", "Variation", "SubVariation", "PlyCount", "Termination", "WhiteRatingDiff", "BlackRatingDiff"}) {
                part.tags().remove(telling);
            }
        }
        return write(part, twin[0], flipped);
    }

    /** Takes out of the copy what is not shown; the move of the copy that stands for the given one is kept in found. */
    private static void prune(GameTree part, MoveNode real, MoveNode copy, MoveNode at, java.util.function.Predicate<MoveNode> shown, MoveNode[] found,
            boolean[] cut) {
        if (real == at) {
            found[0] = copy;
        }
        List<MoveNode> twins = List.copyOf(copy.children());
        for (int i = 0; i < twins.size(); i++) {
            MoveNode child = real.children().get(i);
            if (shown.test(child)) {
                prune(part, child, twins.get(i), at, shown, found, cut);
            } else {
                cut[0] = true;
                part.delete(twins.get(i));
            }
        }
    }

    /**
     * The way to a move as the others know it, who see only what was shown: at every step, which
     * of the shown moves it is.
     */
    public static List<Integer> shownPath(MoveNode node, java.util.function.Predicate<MoveNode> shown) {
        List<Integer> path = new ArrayList<>();
        for (MoveNode n = node; !n.isRoot(); n = n.parent()) {
            int index = 0;
            for (MoveNode sibling : n.parent().children()) {
                if (sibling == n) {
                    break;
                }
                index += shown == null || shown.test(sibling) ? 1 : 0;
            }
            path.add(0, index);
        }
        return path;
    }

    /** The move at the end of such a way, or null if there is none: the game changed meanwhile. */
    public static MoveNode shownAt(MoveNode root, List<Integer> path, java.util.function.Predicate<MoveNode> shown) {
        MoveNode at = root;
        for (int step : path) {
            MoveNode next = null;
            int index = 0;
            for (MoveNode child : at.children()) {
                if (shown == null || shown.test(child)) {
                    if (index++ == step) {
                        next = child;
                        break;
                    }
                }
            }
            if (next == null) {
                return null;
            }
            at = next;
        }
        return at;
    }

    static String write(GameTree game, MoveNode at, boolean flipped) {
        List<Integer> path = new ArrayList<>();
        List<String> moves = new ArrayList<>();
        for (MoveNode n = at; !n.isRoot(); n = n.parent()) {
            path.add(0, n.parent().children().indexOf(n));
            moves.add(0, (n.white() ? n.moveNumber() + ". " : n.parent().isRoot() || n.startsVariation() ? n.moveNumber() + "... " : "") + n.san());
        }
        StringBuilder marks = new StringBuilder();
        for (MoveNode.Mark mark : at.marks()) {
            marks.append(marks.length() == 0 ? "" : ",").append('"').append(mark.colour()).append(square(mark.from()));
            if (mark.arrow()) {
                marks.append(square(mark.to()));
            }
            marks.append('"');
        }
        Map<String, String> tags = game.tags();
        return "{\"v\":1,\"pgn\":" + quote(game.toPgn()) + ",\"path\":" + path + ",\"flipped\":" + flipped
                + ",\"fen\":" + quote(at.board().toFen())
                + ",\"last\":" + (at.isRoot() || at.isNull() ? "\"\"" : quote(square(at.fromSquare()) + square(at.toSquare())))
                + ",\"marks\":[" + marks + "]"
                + ",\"moves\":" + quote(String.join(" ", moves))
                + ",\"comment\":" + quote(at.commentText() == null ? "" : at.commentText())
                + ",\"white\":" + quote(tags.getOrDefault("White", "")) + ",\"black\":" + quote(tags.getOrDefault("Black", "")) + "}";
    }

    private static String square(int square) {
        return "" + (char) ('a' + (square & 7)) + (char) ('1' + (square >> 3));
    }

    static String quote(String text) {
        StringBuilder quoted = new StringBuilder("\"");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) {
                        quoted.append(String.format("\\u%04x", (int) c));
                    } else {
                        quoted.append(c);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }

    /** The trainer's board from a message; null if the message is not one of a board. */
    static State read(String json) {
        try {
            if (Json.parse(json) instanceof Map<?, ?> state && state.get("pgn") instanceof String pgn && state.get("path") instanceof List<?> steps) {
                List<Integer> path = new ArrayList<>();
                for (Object step : steps) {
                    path.add(((Number) step).intValue());
                }
                return new State(pgn, path, Boolean.TRUE.equals(state.get("flipped")));
            }
        } catch (RuntimeException e) {
            LOG.info("The board of the lesson came in a form that is not known here: {}", e.toString());
        }
        return null;
    }
}

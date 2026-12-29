package cz.openchessdb.cloud.domain;

/**
 * Somebody in a lesson: the connection they came by, the name the others see, and the number
 * they go by in the lesson.
 */
public final class Member {
    private final String connection;
    private final String name;
    private final int id;
    private final String pass;
    private boolean hand, answered;

    Member(String connection, String name, int id, String pass) {
        this.connection = connection;
        this.name = name;
        this.id = id;
        this.pass = pass;
    }

    /** What they come back with if their connection breaks, even into a locked lesson; empty if they have none. */
    public String pass() {
        return pass;
    }

    /** The connection they came by: what is for them goes there. */
    public String connection() {
        return connection;
    }

    public String name() {
        return name;
    }

    public int id() {
        return id;
    }

    /** Whether the hand is up, to ask for the word. */
    public boolean hand() {
        return hand;
    }

    public void hand(boolean up) {
        hand = up;
    }

    /** Whether the trainer's question was answered. */
    public boolean answered() {
        return answered;
    }

    public void answered(boolean now) {
        answered = now;
    }

    /** Who they are in the video room of the lesson. */
    public String videoIdentity() {
        return "p" + id;
    }
}

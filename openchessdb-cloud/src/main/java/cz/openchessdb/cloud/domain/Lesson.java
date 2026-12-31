package cz.openchessdb.cloud.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * A lesson: who is in it, who leads it, who has the word, and what the trainer's board shows.
 * It does not look into the state of the board: it keeps the last one for those who come later.
 *
 * <p>Everybody in a lesson has a number, given when they come and never to another. The trainer
 * is the first of the people.
 */
public final class Lesson {
    private final String code, key, keyHash, room;
    private final List<Member> members = new ArrayList<>();
    private volatile boolean over;
    /** Whether it was going on before the service was started anew: what its people had of it then may be no more. */
    private boolean restored;
    /**
     * The address of the internet it was begun from; empty if that is not known. Not written down -
     * nothing of anybody is -, so a lesson that was going on before a start anew counts for no address.
     */
    private volatile String from = "";
    /**
     * The passes of those who were let in and not sent away: with one, a lock does not keep its holder out.
     * Kept as what {@link #hash} makes of them: that is all a lesson that is written down has of them.
     */
    private final java.util.Set<String> passes = new java.util.LinkedHashSet<>();
    /** The passes as they are written down, made anew only after they changed: a lesson is saved with every board. */
    private java.util.Set<String> passesKept;
    /**
     * How many passes a lesson holds at most. Past that, who joins is let in but holds no pass: the
     * passes of those who were let in before stay good, whoever joins and leaves without end.
     */
    public static final int MOST_PASSES = 256;
    private final long begun;
    private Member trainer, word;
    private int seats;
    private boolean asking, locked;
    private String state;
    private long trainerGone, touched;
    /** For the log: the most people it had, how many boards its trainer showed and how much was said. */
    private int most, boards, said;

    /**
     * @param code what the people join it by
     * @param key what its trainer comes back with, after the connection broke
     * @param room the name of its video room
     */
    public Lesson(String code, String key, String room, long now) {
        this.code = code;
        this.key = key;
        this.keyHash = hash(key);
        this.room = room;
        this.touched = now;
        this.begun = now;
    }

    /**
     * A lesson that was going on when the service stopped, as it was written down: nobody is in
     * it yet, and it waits for its trainer from now on. The key itself is not known any more -
     * only whether one that is shown {@link #opens} it.
     */
    public static Lesson restored(Kept kept, long now) {
        Lesson lesson = new Lesson(kept, now);
        lesson.passes.addAll(kept.passHashes());
        lesson.passesKept = null;
        lesson.locked = kept.locked();
        lesson.seats = kept.seats();
        lesson.most = kept.most();
        lesson.boards = kept.boards();
        lesson.said = kept.said();
        lesson.trainerGone = now;
        lesson.restored = true;
        return lesson;
    }

    private Lesson(Kept kept, long now) {
        this.code = kept.code();
        this.key = null;
        this.keyHash = kept.keyHash();
        this.room = kept.room();
        this.begun = kept.begun();
        this.touched = Math.max(kept.touched(), now); // the time the service was away is not silence in the lesson
    }

    /** What of a lesson is written down, to have it again after the service was started anew. */
    public record Kept(String code, String keyHash, String room, boolean locked, int seats, long begun, long touched,
            int most, int boards, int said, java.util.Set<String> passHashes) {
        public Kept {
            passHashes = java.util.Set.copyOf(passHashes);
        }
    }

    /** The lesson as it is to be written down. */
    public Kept kept() {
        if (passesKept == null) {
            passesKept = java.util.Set.copyOf(passes);
        }
        return new Kept(code, keyHash, room, locked, seats, begun, touched, most, boards, said, passesKept);
    }

    /** What is written down in place of a key or a pass: enough to know it again, not enough to use it. */
    public static String hash(String secret) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(secret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Java has it
        }
    }

    /** Whether the lesson is over: it is among the lessons no more, and nothing is done in it. */
    public boolean over() {
        return over;
    }

    public boolean wasRestored() {
        return restored;
    }

    public String from() {
        return from;
    }

    public void from(String address) {
        from = address;
    }

    public void finish() {
        over = true;
    }

    /** Whether this is the key its trainer comes back with. */
    public boolean opens(String shown) {
        return shown != null && hash(shown).equals(keyHash);
    }

    public String code() {
        return code;
    }

    /** The key as it was made; null in a lesson that was {@link #restored}. */
    public String key() {
        return key;
    }

    public String room() {
        return room;
    }

    /** The people, the trainer first, the others as they came. */
    public List<Member> members() {
        return Collections.unmodifiableList(members);
    }

    public int size() {
        return members.size();
    }

    public Optional<Member> member(String connection) {
        return members.stream().filter(member -> member.connection().equals(connection)).findFirst();
    }

    public Optional<Member> member(int id) {
        return members.stream().filter(member -> member.id() == id).findFirst();
    }

    /** Who leads the lesson; null while the trainer's connection is gone. */
    public Member trainer() {
        return trainer;
    }

    public boolean leads(Member member) {
        return member != null && member == trainer;
    }

    /** Somebody comes to follow the lesson. */
    public Member admit(String connection, String name, long now) {
        return admit(connection, name, "", now);
    }

    /** Lets somebody in who comes back with the pass later, if their connection breaks: a lock does not keep them out. */
    public Member admit(String connection, String name, String pass, long now) {
        Member member = new Member(connection, name, ++seats, pass);
        if (!pass.isEmpty()) {
            if (passes.size() < MOST_PASSES || passes.contains(hash(pass))) {
                passes.add(hash(pass));
                passesKept = null;
            }
        }
        members.add(member);
        touched = now;
        most = Math.max(most, members.size());
        return member;
    }

    /** The trainer comes: at the beginning, or back after the connection broke. */
    public Member admitTrainer(String connection, String name, long now) {
        Member member = new Member(connection, name, ++seats, "");
        members.add(0, member);
        trainer = member;
        trainerGone = 0;
        touched = now;
        most = Math.max(most, members.size());
        return member;
    }

    /** Somebody goes: the word goes with them, and a lesson whose trainer goes waits for one from then on. */
    /** Whether the pass is one of somebody who was let into the lesson and not sent away. */
    public boolean holds(String pass) {
        return pass != null && !pass.isEmpty() && passes.contains(hash(pass));
    }

    /** The member was sent away: their pass lets nobody in any more. */
    public void revoke(Member member) {
        passes.remove(hash(member.pass()));
        passesKept = null;
    }

    public void remove(Member member, long now) {
        members.remove(member);
        if (word == member) {
            word = null;
        }
        if (trainer == member) {
            trainer = null;
            trainerGone = now;
        }
    }

    /** Who has the word - may make a move on the trainer's board; null if nobody. */
    public Member word() {
        return word;
    }

    /** Gives the word, or with null takes it back; the hand of the one who gets it was heard. */
    public void word(Member to) {
        word = to;
        if (to != null) {
            to.hand(false);
        }
    }

    /** Whether the trainer asks everybody for a move. */
    public boolean asking() {
        return asking;
    }

    /** A question begins or is over: what was answered before is forgotten. Returns how many had answered. */
    public int ask(boolean on) {
        int answered = 0;
        for (Member member : members) {
            answered += member.answered() ? 1 : 0;
            member.answered(false);
        }
        asking = on;
        return answered;
    }

    /** Whether nobody joins any more. */
    public boolean locked() {
        return locked;
    }

    public void lock(boolean on) {
        locked = on;
    }

    /** The trainer's board as it was shown last; null before the first. */
    public String state() {
        return state;
    }

    public void show(String payload, long now) {
        state = payload;
        boards++;
        touched = now;
    }

    /** Something was said. */
    public void spoke(long now) {
        said++;
        touched = now;
    }

    /** When the trainer's connection went; of use only while there is no trainer. */
    public long trainerGone() {
        return trainerGone;
    }

    /** When something happened in the lesson last. */
    public long touched() {
        return touched;
    }

    public long begun() {
        return begun;
    }

    public int most() {
        return most;
    }

    public int boards() {
        return boards;
    }

    public int said() {
        return said;
    }
}

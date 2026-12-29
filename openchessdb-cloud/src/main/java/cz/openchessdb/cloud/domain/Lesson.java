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
    private final String code, key, room;
    private final List<Member> members = new ArrayList<>();
    /** The passes of those who were let in and not sent away: with one, a lock does not keep its holder out. */
    private final java.util.Set<String> passes = new java.util.HashSet<>();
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
        this.room = room;
        this.touched = now;
        this.begun = now;
    }

    public String code() {
        return code;
    }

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
            passes.add(pass);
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
        return pass != null && !pass.isEmpty() && passes.contains(pass);
    }

    /** The member was sent away: their pass lets nobody in any more. */
    public void revoke(Member member) {
        passes.remove(member.pass());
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

package cz.openchessdb.cloud.service;

/**
 * What the service of the lessons needs of the video: whether there is any, and a way into the
 * room of a lesson for one of its people. Making one talks to nobody - it is signed, not asked for.
 */
public interface VideoAccess {
    /** Whether the lessons have video of their own. */
    boolean on();

    /** Where the people of a lesson reach the video server. */
    String url();

    /** Whether those who follow may switch on a camera and a microphone. */
    boolean studentsPublish();

    /**
     * A way into the room for one of a lesson.
     *
     * @param identity who it is in the room; nobody else of the room has the same
     * @param name the name the others see
     * @param publish whether a camera and a microphone may be switched on
     */
    String token(String room, String identity, String name, boolean publish, long now);
}

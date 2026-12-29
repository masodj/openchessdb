package cz.openchessdb.cloud.web;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.service.LessonEvent;
import cz.openchessdb.cloud.service.LessonService;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.PingMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * The connections of the lessons - what a controller is to a page. What a client sends is read by
 * the {@link LessonProtocol} and done by the {@link LessonService}; what the service has for a
 * client comes as a {@link LessonEvent} and waits in a queue of the connection that a virtual
 * thread sends from - one who reads slowly holds nobody else up, and is let go when the queue is
 * full. One who sends too much at once is let go too. Messages that are no text are not part of
 * a lesson: the handler of Spring this one builds on closes the connection for them.
 */
@Component
public class LessonSocketHandler extends TextWebSocketHandler {
    private static final Logger LOG = LoggerFactory.getLogger(LessonSocketHandler.class);
    /** In a queue: nothing more is to be sent, the connection ends as it should. */
    private static final WebSocketMessage<?> END = new TextMessage("");

    /** A connection: what waits to be sent to it, and how much it sent of late. */
    private final class Line {
        private final WebSocketSession session;
        private final BlockingQueue<WebSocketMessage<?>> outgoing = new LinkedBlockingQueue<>(limits.sendQueue());
        private volatile boolean ended;
        private long windowStart;
        private int inWindow;

        Line(WebSocketSession session) {
            this.session = session;
        }

        /** Whether this is one message too many in a short time. Asked by the thread that reads the connection only. */
        boolean floods(long now) {
            if (now - windowStart > limits.burstWindow().toMillis()) {
                windowStart = now;
                inWindow = 0;
            }
            return ++inWindow > limits.burst();
        }

        void offer(WebSocketMessage<?> message) {
            if (!ended && !outgoing.offer(message)) {
                ended = true;
                LOG.info("Connection {} reads too slowly: {} messages wait for it; closed", session.getId(), limits.sendQueue());
                outgoing.clear();
                outgoing.offer(END);
            }
        }

        /** Sends what waits, in its order, until the end is said or the client is gone. */
        void send() {
            CloseStatus how = CloseStatus.NORMAL;
            try {
                for (WebSocketMessage<?> message = outgoing.take(); message != END; message = outgoing.take()) {
                    session.sendMessage(message);
                }
                how = ended ? CloseStatus.POLICY_VIOLATION : CloseStatus.NORMAL;
            } catch (IOException | RuntimeException e) {
                LOG.debug("Connection {}: {}", session.getId(), e.toString()); // the client is gone
                how = CloseStatus.SERVER_ERROR;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                how = CloseStatus.SERVICE_RESTARTED;
            } finally {
                ended = true;
                try {
                    session.close(how);
                } catch (IOException | RuntimeException e) {
                    // closed already
                }
            }
        }
    }

    private final LessonService lessons;
    private final LessonProperties limits;
    private final AsyncTaskExecutor executor;
    private final Map<String, Line> lines = new ConcurrentHashMap<>();

    LessonSocketHandler(LessonService lessons, LessonProperties limits, AsyncTaskExecutor applicationTaskExecutor) {
        this.lessons = lessons;
        this.limits = limits;
        this.executor = applicationTaskExecutor;
    }

    /** How many connections are open. */
    public int connections() {
        return lines.size();
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (lines.size() >= limits.maxConnections()) {
            LOG.warn("Connection {} refused: {} are open already", session.getId(), lines.size());
            session.close(CloseStatus.SERVICE_OVERLOAD);
            return;
        }
        Line line = new Line(session);
        lines.put(session.getId(), line);
        executor.execute(line::send);
        LOG.debug("Connection {} opened; {} open", session.getId(), lines.size());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Line line = lines.get(session.getId());
        if (line == null || line.ended) {
            return;
        }
        long now = System.currentTimeMillis();
        if (line.floods(now)) {
            lessons.refuse(session.getId(), "flood");
            line.offer(END);
        } else if (!LessonProtocol.receive(lessons, session.getId(), message.getPayload(), now)) {
            lessons.refuse(session.getId(), "unknown");
        }
    }

    /** The service has a message for somebody. */
    @EventListener
    void deliver(LessonEvent.Mail mail) {
        Line line = lines.get(mail.connection());
        if (line != null) {
            line.offer(new TextMessage(LessonProtocol.line(mail.message())));
        }
    }

    /** The service lets somebody go: the connection ends once what was sent has gone out. */
    @EventListener
    void dismiss(LessonEvent.Dismissed dismissed) {
        Line line = lines.get(dismissed.connection());
        if (line != null) {
            line.offer(END);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable problem) {
        LOG.debug("Connection {}: {}", session.getId(), problem.toString());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Line line = lines.remove(session.getId());
        if (line != null) {
            if (CloseStatus.TOO_BIG_TO_PROCESS.equalsCode(status)) {
                LOG.info("Connection {} sent a message longer than {}; closed", session.getId(), limits.maxMessageSize());
            }
            line.offer(END);
            lessons.left(session.getId(), System.currentTimeMillis());
            LOG.debug("Connection {} closed ({}); {} open", session.getId(), status.getCode(), lines.size());
        }
    }

    /** Asks every connection whether it is alive: one that does not answer falls silent, and is closed for it. */
    @Scheduled(fixedDelayString = "${openchessdb.lessons.ping:25s}")
    void ping() {
        lines.values().forEach(line -> line.offer(new PingMessage()));
    }

    /** The service stops: those connected are told so, and try again by themselves. */
    @EventListener(ContextClosedEvent.class)
    void stopping() {
        if (!lines.isEmpty()) {
            LOG.info("The service stops: closing {} connections of {} lessons", lines.size(), lessons.count());
        }
        for (Line line : lines.values()) {
            try {
                line.session.close(CloseStatus.SERVICE_RESTARTED);
            } catch (IOException | RuntimeException e) {
                // gone already
            }
        }
    }
}

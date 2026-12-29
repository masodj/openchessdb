package cz.openchessdb.cloud;

import cz.openchessdb.cloud.config.LessonProperties;
import cz.openchessdb.cloud.service.LessonService;
import cz.openchessdb.cloud.web.LessonSocketHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** What the service does by the clock, and what it tells about itself. */
@Component
class LessonHousekeeping implements InfoContributor {
    private static final Logger LOG = LoggerFactory.getLogger(LessonHousekeeping.class);

    private final LessonService lessons;
    private final LessonSocketHandler sockets;
    private final LessonProperties limits;

    LessonHousekeeping(LessonService lessons, LessonSocketHandler sockets, LessonProperties limits) {
        this.lessons = lessons;
        this.sockets = sockets;
        this.limits = limits;
    }

    @EventListener(ApplicationReadyEvent.class)
    void ready() {
        LOG.info("Lessons are open: at most {} lessons of {} people and {} connections; a lesson waits {} for its trainer and is over after {} of silence",
                limits.maxLessons(), limits.maxPeople(), limits.maxConnections(), LessonService.time(limits.withoutTrainer()), LessonService.time(limits.idle()));
    }

    /** Ends the lessons whose trainer stayed away, and those in which nothing happens any more. */
    @Scheduled(fixedDelayString = "${openchessdb.lessons.tidy-every:30s}")
    void tidy() {
        lessons.tidy(System.currentTimeMillis());
    }

    /** Now and then, how busy the service is - only while there is something to say. */
    @Scheduled(fixedDelayString = "${openchessdb.lessons.report-every:15m}", initialDelayString = "${openchessdb.lessons.report-every:15m}")
    void report() {
        if (lessons.count() > 0 || sockets.connections() > 0) {
            LOG.info("Lessons going on: {}, people in them: {}, connections: {}", lessons.count(), lessons.people(), sockets.connections());
        }
    }

    @Override
    public void contribute(Info.Builder builder) {
        builder.withDetail("lessons", java.util.Map.of("now", lessons.count(), "people", lessons.people(), "connections", sockets.connections(),
                "maxLessons", limits.maxLessons(), "maxPeople", limits.maxPeople()));
    }
}

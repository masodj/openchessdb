package cz.technecium.openchessdb;

import ch.qos.logback.core.rolling.TriggeringPolicyBase;
import ch.qos.logback.core.util.FileSize;
import java.io.File;

/**
 * Starts a new log file as soon as the current one has reached its size limit. The policy that
 * comes with the logging library looks at the size only now and then, so a burst of messages can
 * take a file far beyond the limit; this one looks before every message. That costs one question
 * to the file system per message - nothing for an application that logs a few lines a minute.
 * Used from {@code logback.xml}.
 */
public final class LogSizeLimit<E> extends TriggeringPolicyBase<E> {
    private FileSize maxFileSize = FileSize.valueOf("2MB");

    /** Set from the configuration, e.g. {@code <maxFileSize>2MB</maxFileSize>}. */
    public void setMaxFileSize(FileSize size) {
        maxFileSize = size;
    }

    @Override
    public boolean isTriggeringEvent(File activeFile, E event) {
        return activeFile.length() >= maxFileSize.getSize();
    }
}

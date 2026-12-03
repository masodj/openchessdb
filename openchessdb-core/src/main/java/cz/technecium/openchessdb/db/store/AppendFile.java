package cz.technecium.openchessdb.db.store;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** A file with buffered appends plus positional reads and in-place overwrites. */
final class AppendFile implements Closeable {
    private final FileChannel ch;
    private final ByteBuffer buf = ByteBuffer.allocate(1 << 20);
    private long flushed;
    private FlushHook beforeFlush;

    interface FlushHook {
        void run() throws IOException;
    }

    /** Runs the hook before any of this file's buffered bytes reach the operating system. */
    void beforeFlush(FlushHook hook) {
        beforeFlush = hook;
    }

    /** What keeps the current mapping of the file alive, or null. */
    private java.lang.foreign.Arena mapping;

    AppendFile(Path path) throws IOException {
        ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
        flushed = ch.size();
    }

    long size() {
        return flushed + buf.position();
    }

    void write(byte[] data) throws IOException {
        write(data, 0, data.length);
    }

    void write(byte[] data, int off, int len) throws IOException {
        while (len > 0) {
            if (!buf.hasRemaining()) {
                flush();
            }
            int n = Math.min(len, buf.remaining());
            buf.put(data, off, n);
            off += n;
            len -= n;
        }
    }

    void flush() throws IOException {
        if (beforeFlush != null && buf.position() > 0) {
            beforeFlush.run();
        }
        buf.flip();
        while (buf.hasRemaining()) {
            flushed += ch.write(buf, flushed);
        }
        buf.clear();
    }

    /** Fills {@code dst} from the given file position. */
    void read(long pos, ByteBuffer dst) throws IOException {
        if (pos + dst.remaining() > flushed) {
            flush();
        }
        while (dst.hasRemaining()) {
            int n = ch.read(dst, pos);
            if (n < 0) {
                throw new EOFException("Read past end of file at " + pos);
            }
            pos += n;
        }
    }

    void writeAt(long pos, ByteBuffer src) throws IOException {
        flush();
        while (src.hasRemaining()) {
            pos += ch.write(src, pos);
        }
    }

    /**
     * Maps the whole file as it is now, including everything appended so far. The mapping returned
     * by the previous call is released, so only the newest one may be used. All are released when
     * the file is closed - on Windows a file cannot be shortened, replaced or deleted while mapped.
     */
    java.lang.foreign.MemorySegment map(FileChannel.MapMode mode) throws IOException {
        flush();
        unmap();
        mapping = java.lang.foreign.Arena.ofShared();
        return ch.map(mode, 0, flushed, mapping);
    }

    private void unmap() {
        if (mapping != null) {
            mapping.close();
            mapping = null;
        }
    }

    void truncate(long size) throws IOException {
        flush();
        unmap();
        ch.truncate(size);
        flushed = size;
    }

    void force() throws IOException {
        flush();
        ch.force(false);
    }

    @Override
    public void close() throws IOException {
        try {
            flush();
        } finally {
            try {
                unmap();
            } finally {
                ch.close();
            }
        }
    }
}

package cz.technecium.openchessdb.ui;

import cz.technecium.openchessdb.db.book.OpeningBook;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The opening books the user added: each is a tab beside the opening tree, in every game. One
 * list for the whole program; the games are told when it changes. The files are opened when first
 * asked and stay open until the book is removed.
 */
final class Books {
    private static final Books SHARED = new Books();

    private final List<Path> files = new ArrayList<>();
    private final Map<Path, OpeningBook> open = new HashMap<>();
    /** Who is told of a change; held weakly, a tree that is gone is not kept by it. */
    private final Set<Runnable> listeners = Collections.newSetFromMap(new WeakHashMap<>());

    static Books shared() {
        return SHARED;
    }

    synchronized List<Path> files() {
        return List.copyOf(files);
    }

    /** Adds a book, if it is not there yet; returns it as the list has it. */
    Path add(Path file) {
        Path book = file.toAbsolutePath().normalize();
        synchronized (this) {
            if (files.contains(book)) {
                return book;
            }
            files.add(book);
        }
        changed();
        return book;
    }

    /** Takes a book off the list and closes its file. */
    void remove(Path file) {
        OpeningBook book;
        synchronized (this) {
            if (!files.remove(file)) {
                return;
            }
            book = open.remove(file);
        }
        close(book);
        changed();
    }

    /** The book of a file of the list, opened if it is not open yet. */
    synchronized OpeningBook book(Path file) throws IOException {
        OpeningBook book = open.get(file);
        if (book == null) {
            if (!files.contains(file)) {
                throw new IOException("the book was removed");
            }
            book = OpeningBook.open(file);
            open.put(file, book);
        }
        return book;
    }

    /** Closes the files; the list stays. */
    void close() {
        List<OpeningBook> books;
        synchronized (this) {
            books = new ArrayList<>(open.values());
            open.clear();
        }
        books.forEach(Books::close);
    }

    private static void close(OpeningBook book) {
        try {
            if (book != null) {
                book.close();
            }
        } catch (IOException e) {
            // it was only read
        }
    }

    /** Has a tree told when the list or the choice changes; it is called in the thread of the change. */
    synchronized void listen(Runnable listener) {
        listeners.add(listener);
    }

    private void changed() {
        List<Runnable> all;
        synchronized (this) {
            all = new ArrayList<>(listeners);
        }
        all.forEach(Runnable::run);
    }

    /** The list as it is remembered between runs: a line for each book. */
    synchronized String text() {
        StringBuilder out = new StringBuilder();
        for (Path file : files) {
            out.append(file).append('\n');
        }
        return out.toString();
    }

    /** Puts back a list that was remembered; lines that are no path are left out. */
    void restore(String text) {
        synchronized (this) {
            files.clear();
            for (String line : text == null ? new String[0] : text.split("\n")) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    Path file = Path.of(line);
                    if (!files.contains(file)) {
                        files.add(file);
                    }
                } catch (java.nio.file.InvalidPathException e) {
                    // a line of another system
                }
            }
        }
        close();
        changed();
    }
}

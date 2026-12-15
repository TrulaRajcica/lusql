package com.algebra.lusql.storage.persist;

import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Datoteka stranica fiksne veličine ({@value #PAGE_SIZE} B) adresiranih id-om stranice.
 *
 * <p>Nema vlastitog keširanja: svaki read/write ide izravno u kanal (pozicijski). Keširanje je
 * posao buffer poola. equals/hashCode se namjerno ne nadjačavaju: identitet objekta je identitet
 * datoteke u poolu.
 */
public final class PageFile implements AutoCloseable {

    public static final int PAGE_SIZE = 4096;

    private final Path path;
    private final FileChannel channel;
    private int pageCount;
    private boolean open;
    private long reads;
    private long writes;

    private PageFile(Path path, FileChannel channel, int pageCount) {
        this.path = path;
        this.channel = channel;
        this.pageCount = pageCount;
        this.open = true;
    }

    /** Otvara (ili stvara) datoteku stranica. */
    public static PageFile open(Path path) {
        Objects.requireNonNull(path, "path");
        FileChannel ch;
        try {
            ch = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ,
                    StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        long size;
        try {
            size = ch.size();
        } catch (IOException e) {
            closeQuietly(ch, e);
            throw new UncheckedIOException(e);
        }
        if (size % PAGE_SIZE != 0) {
            try {
                ch.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            throw new IllegalStateException("corrupt page file: " + path + " size " + size
                    + " is not a multiple of " + PAGE_SIZE);
        }
        long pages = size / PAGE_SIZE;
        if (pages > Integer.MAX_VALUE) {
            closeQuietly(ch, null);
            throw new IllegalStateException("corrupt page file: " + path + " size " + size
                    + " is too large");
        }
        return new PageFile(path, ch, (int) pages);
    }

    private static void closeQuietly(FileChannel ch, IOException primary) {
        try {
            ch.close();
        } catch (IOException e) {
            if (primary != null) {
                primary.addSuppressed(e);
            }
        }
    }

    public Path path() {
        return path;
    }

    public int pageCount() {
        ensureOpen();
        return pageCount;
    }

    /** Čita stranicu pageId u dst (točno PAGE_SIZE bajtova). */
    public void read(int pageId, byte[] dst) {
        ensureOpen();
        Objects.requireNonNull(dst, "dst");
        if (pageId < 0 || pageId >= pageCount) {
            throw new IllegalArgumentException("no such page: " + path + "#" + pageId);
        }
        requirePageSized(dst);
        ByteBuffer buf = ByteBuffer.wrap(dst);
        long base = (long) pageId * PAGE_SIZE;
        try {
            while (buf.hasRemaining()) {
                int n = channel.read(buf, base + buf.position());
                if (n < 0) {
                    throw new EOFException("unexpected end of page file: " + path + "#" + pageId);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        reads++;
    }

    /** Zapisuje cijelu stranicu; pageId == pageCount proširuje datoteku za jednu stranicu. */
    public void write(int pageId, byte[] src) {
        ensureOpen();
        Objects.requireNonNull(src, "src");
        if (pageId < 0 || pageId > pageCount) {
            throw new IllegalArgumentException("no such page: " + path + "#" + pageId);
        }
        requirePageSized(src);
        ByteBuffer buf = ByteBuffer.wrap(src);
        long base = (long) pageId * PAGE_SIZE;
        try {
            while (buf.hasRemaining()) {
                channel.write(buf, base + buf.position());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (pageId == pageCount) {
            pageCount++;
        }
        writes++;
    }

    /** Dodaje stranicu nula na kraj datoteke i vraća njen id. */
    public int allocate() {
        ensureOpen();
        int id = pageCount;
        write(id, new byte[PAGE_SIZE]);
        return id;
    }

    public void force() {
        ensureOpen();
        try {
            channel.force(true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public boolean isOpen() {
        return open;
    }

    public long reads() {
        ensureOpen();
        return reads;
    }

    public long writes() {
        ensureOpen();
        return writes;
    }

    @Override
    public void close() {
        if (!open) {
            return;
        }
        open = false;
        try {
            channel.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void ensureOpen() {
        if (!open) {
            throw new IllegalStateException("page file closed: " + path);
        }
    }

    private static void requirePageSized(byte[] b) {
        if (b.length != PAGE_SIZE) {
            throw new IllegalArgumentException("page buffer must be " + PAGE_SIZE
                    + " bytes, got " + b.length);
        }
    }
}

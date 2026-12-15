package com.algebra.lusql.storage.persist;

import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * Jedna stranica u memoriji: datoteka, id i bafer od {@value PageFile#PAGE_SIZE} bajtova.
 *
 * <p>{@link #data()} vraća ŽIVI bafer (bez kopije) — to je frame buffer buffer poola. Svi
 * pristupi su big-endian; izvan granica baca IndexOutOfBoundsException.
 */
public final class Page {

    private final PageFile file;
    private final int pageId;
    private final byte[] data;
    private final ByteBuffer buf;

    public Page(PageFile file, int pageId, byte[] data) {
        this.file = Objects.requireNonNull(file, "file");
        this.data = Objects.requireNonNull(data, "data");
        if (pageId < 0) {
            throw new IllegalArgumentException("negative page id: " + pageId);
        }
        if (data.length != PageFile.PAGE_SIZE) {
            throw new IllegalArgumentException("page data must be " + PageFile.PAGE_SIZE
                    + " bytes, got " + data.length);
        }
        this.pageId = pageId;
        this.buf = ByteBuffer.wrap(data);
    }

    public PageFile file() {
        return file;
    }

    public int pageId() {
        return pageId;
    }

    public byte[] data() {
        return data;
    }

    public int getInt(int offset) {
        return buf.getInt(offset);
    }

    public void putInt(int offset, int value) {
        buf.putInt(offset, value);
    }

    public long getLong(int offset) {
        return buf.getLong(offset);
    }

    public void putLong(int offset, long value) {
        buf.putLong(offset, value);
    }

    public void get(int offset, byte[] dst) {
        Objects.requireNonNull(dst, "dst");
        buf.get(offset, dst);
    }

    public void put(int offset, byte[] src) {
        Objects.requireNonNull(src, "src");
        buf.put(offset, src);
    }
}

package com.algebra.lusql.storage.persist;

import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Kodiranje jednog reda u bajtove i natrag.
 *
 * <p>Format (big-endian): short n (broj vrijednosti), zatim za svaku vrijednost tag + payload:
 * NULL -> samo {@link #TAG_NULL}; Long -> {@link #TAG_LONG} + 8 bajtova; String ->
 * {@link #TAG_TEXT} + int duljina UTF-8 bajtova + bajtovi; Boolean -> {@link #TAG_BOOL} + 1 bajt.
 *
 * <p>Dekodiranje ide ISKLJUČIVO kroz shemu iz Cataloga: svako neslaganje sheme i podataka je
 * glasna greška (IllegalStateException), nikad tihi pomak vrijednosti.
 */
public final class RowCodec {

    private RowCodec() {
    }

    public static final byte TAG_NULL = 0;
    public static final byte TAG_LONG = 1;
    public static final byte TAG_TEXT = 2;
    public static final byte TAG_BOOL = 3;

    public static byte[] encode(TableSchema schema, Object[] row) {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(row, "row");
        int n = schema.arity();
        if (row.length != n) {
            throw new IllegalArgumentException("arity mismatch: " + schema.name() + " expects "
                    + n + " values, got " + row.length);
        }
        if (n > Short.MAX_VALUE) {
            throw new IllegalArgumentException("too many columns to encode: " + n);
        }
        List<Column> columns = schema.columns();
        for (int i = 0; i < n; i++) {
            Column c = columns.get(i);
            Object v = row[i];
            if (v != null && !c.type().accepts(v)) {
                throw new IllegalArgumentException("value does not match column " + c.name()
                        + " of type " + c.type().name());
            }
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeShort(n);
            for (int i = 0; i < n; i++) {
                Object v = row[i];
                if (v == null) {
                    out.writeByte(TAG_NULL);
                } else if (v instanceof Long l) {
                    out.writeByte(TAG_LONG);
                    out.writeLong(l);
                } else if (v instanceof String s) {
                    byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
                    out.writeByte(TAG_TEXT);
                    out.writeInt(bytes.length);
                    out.write(bytes);
                } else if (v instanceof Boolean b) {
                    out.writeByte(TAG_BOOL);
                    out.writeByte(b ? 1 : 0);
                } else {
                    // nedostižno: accepts() je gore propustio samo poznate carriere
                    throw new IllegalArgumentException("value does not match column "
                            + columns.get(i).name() + " of type " + columns.get(i).type().name());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bos.toByteArray();
    }

    public static Object[] decode(TableSchema schema, byte[] record, String table, int slot) {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(record, "record");
        int arity = schema.arity();
        List<Column> columns = schema.columns();
        ByteBuffer in = ByteBuffer.wrap(record);
        if (in.remaining() < 2) {
            throw corrupt(table, slot);
        }
        int n = in.getShort();
        if (n < 0) {
            throw corrupt(table, slot);
        }
        if (n > arity) {
            throw new IllegalStateException("stored row longer than schema: " + table + "#" + slot);
        }
        Object[] out = new Object[arity];
        for (int i = 0; i < n; i++) {
            if (in.remaining() < 1) {
                throw corrupt(table, slot);
            }
            byte tag = in.get();
            if (tag != TAG_NULL && tag != TAG_LONG && tag != TAG_TEXT && tag != TAG_BOOL) {
                throw corrupt(table, slot);
            }
            if (tag == TAG_NULL) {
                out[i] = null;
                continue;
            }
            Column c = columns.get(i);
            if (tag != expectedTag(c.type())) {
                throw new IllegalStateException("row does not match schema: " + table + "#" + slot
                        + " column " + c.name());
            }
            switch (tag) {
                case TAG_LONG -> {
                    if (in.remaining() < 8) {
                        throw corrupt(table, slot);
                    }
                    out[i] = Long.valueOf(in.getLong());
                }
                case TAG_TEXT -> {
                    if (in.remaining() < 4) {
                        throw corrupt(table, slot);
                    }
                    int len = in.getInt();
                    if (len < 0 || len > in.remaining()) {
                        throw corrupt(table, slot);
                    }
                    byte[] bytes = new byte[len];
                    in.get(bytes);
                    out[i] = new String(bytes, StandardCharsets.UTF_8);
                }
                case TAG_BOOL -> {
                    if (in.remaining() < 1) {
                        throw corrupt(table, slot);
                    }
                    byte b = in.get();
                    if (b != 0 && b != 1) {
                        throw corrupt(table, slot);
                    }
                    out[i] = Boolean.valueOf(b == 1);
                }
                default -> throw corrupt(table, slot);
            }
        }
        if (in.hasRemaining()) {
            throw corrupt(table, slot);
        }
        return out;
    }

    private static byte expectedTag(Type type) {
        return switch (type) {
            case INTEGER, BIGINT -> TAG_LONG;
            case TEXT -> TAG_TEXT;
            case BOOLEAN -> TAG_BOOL;
        };
    }

    private static IllegalStateException corrupt(String table, int slot) {
        return new IllegalStateException("corrupt row: " + table + "#" + slot);
    }
}

package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PageFormatTest {

    private static final int PS = PageFile.PAGE_SIZE;

    @TempDir
    Path dir;

    // ---------------------------------------------------------------- pomoćno

    private static TableSchema schema(String name, Column... cols) {
        return new TableSchema(name, List.of(cols));
    }

    private static Column col(String name, Type type) {
        return new Column(name, type, true);
    }

    private static TableSchema abcd() {
        return schema("t", col("a", Type.INTEGER), col("b", Type.BIGINT),
                col("c", Type.TEXT), col("d", Type.BOOLEAN));
    }

    private static byte[] pattern(int seed) {
        byte[] b = new byte[PS];
        for (int i = 0; i < PS; i++) {
            b[i] = (byte) (i * 31 + seed);
        }
        return b;
    }

    private void assertRoundTrip(TableSchema s, Object[] row) {
        Object[] back = RowCodec.decode(s, RowCodec.encode(s, row), "t", 7);
        assertArrayEquals(row, back);
        assertNotSame(row, back);
    }

    // ---------------------------------------------------------------- (1) PageFile osnovno

    @Test
    void pageFileAllocateWriteReopenRead() {
        Path p = dir.resolve("t.pages");
        byte[] pat = pattern(5);
        try (PageFile f = PageFile.open(p)) {
            assertEquals(0, f.pageCount());
            assertEquals(p, f.path());
            assertEquals(0, f.allocate());
            assertEquals(1, f.allocate());
            assertEquals(2, f.pageCount());
            f.write(1, pat);
        }
        try (PageFile f = PageFile.open(p)) {
            assertEquals(2, f.pageCount());
            byte[] got = new byte[PS];
            f.read(1, got);
            assertArrayEquals(pat, got);
            f.read(0, got);
            assertArrayEquals(new byte[PS], got);

            // write(pageCount()) proširuje datoteku
            byte[] pat2 = pattern(77);
            f.write(f.pageCount(), pat2);
            assertEquals(3, f.pageCount());
            f.read(2, got);
            assertArrayEquals(pat2, got);

            assertThrows(IllegalArgumentException.class, () -> f.read(f.pageCount(), new byte[PS]));
            assertThrows(IllegalArgumentException.class, () -> f.read(-1, new byte[PS]));
            assertThrows(IllegalArgumentException.class, () -> f.write(f.pageCount() + 1, new byte[PS]));
            assertThrows(IllegalArgumentException.class, () -> f.write(-1, new byte[PS]));
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> f.read(5, new byte[PS]));
            assertEquals("no such page: " + p + "#5", e.getMessage());

            assertThrows(IllegalArgumentException.class, () -> f.read(0, new byte[PS - 1]));
            assertThrows(IllegalArgumentException.class, () -> f.write(0, new byte[PS - 1]));
            assertEquals(3, f.pageCount());
        }
        try (PageFile f = PageFile.open(p)) {
            assertEquals(3, f.pageCount());
        }
    }

    @Test
    void pageFileSizeIsMultipleOfPageSize() throws IOException {
        Path p = dir.resolve("t.pages");
        try (PageFile f = PageFile.open(p)) {
            f.allocate();
            f.write(1, pattern(1));
            f.force();
        }
        assertEquals(2L * PS, Files.size(p));
    }

    // ---------------------------------------------------------------- (2) oštećenje, close, brojači

    @Test
    void sizeNotMultipleOfPageSizeIsCorrupt() throws IOException {
        Path p = dir.resolve("bad.pages");
        Files.write(p, new byte[PS + 1]);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> PageFile.open(p));
        assertTrue(e.getMessage().startsWith("corrupt page file: "), e.getMessage());
        assertEquals("corrupt page file: " + p + " size 4097 is not a multiple of 4096", e.getMessage());
        // kanal je zatvoren: datoteka se smije obrisati / ponovno zapisati
        assertDoesNotThrow(() -> Files.delete(p));
    }

    @Test
    void operationsAfterCloseFailAndCloseIsIdempotent() {
        Path p = dir.resolve("t.pages");
        PageFile f = PageFile.open(p);
        f.allocate();
        assertTrue(f.isOpen());
        f.close();
        assertFalse(f.isOpen());
        assertDoesNotThrow(f::close);
        assertEquals(p, f.path());

        String msg = "page file closed: " + p;
        assertEquals(msg, assertThrows(IllegalStateException.class, f::pageCount).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class,
                () -> f.read(0, new byte[PS])).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class,
                () -> f.write(0, new byte[PS])).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class, f::allocate).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class, f::force).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class, f::reads).getMessage());
        assertEquals(msg, assertThrows(IllegalStateException.class, f::writes).getMessage());
    }

    @Test
    void readsAndWritesAreCountedExactly() {
        try (PageFile f = PageFile.open(dir.resolve("t.pages"))) {
            assertEquals(0, f.reads());
            assertEquals(0, f.writes());
            f.allocate();                 // 1 write
            f.allocate();                 // 2 writes
            f.write(0, pattern(3));       // 3 writes
            f.write(2, pattern(4));       // 4 writes (proširenje)
            byte[] b = new byte[PS];
            f.read(0, b);
            f.read(1, b);
            f.read(0, b);
            assertEquals(3, f.reads());
            assertEquals(4, f.writes());
            // neuspjele operacije se ne broje
            assertThrows(IllegalArgumentException.class, () -> f.read(9, new byte[PS]));
            assertThrows(IllegalArgumentException.class, () -> f.write(9, new byte[PS]));
            assertEquals(3, f.reads());
            assertEquals(4, f.writes());
        }
    }

    // ---------------------------------------------------------------- (3) Page

    @Test
    void pageAccessors() {
        try (PageFile f = PageFile.open(dir.resolve("t.pages"))) {
            byte[] data = new byte[PS];
            Page page = new Page(f, 3, data);
            assertSame(f, page.file());
            assertEquals(3, page.pageId());
            assertSame(data, page.data());

            page.putInt(0, 0xCAFEBABE);
            assertEquals(0xCAFEBABE, page.getInt(0));
            // big-endian
            assertEquals((byte) 0xCA, data[0]);
            assertEquals((byte) 0xBE, data[3]);

            page.putLong(8, Long.MIN_VALUE);
            assertEquals(Long.MIN_VALUE, page.getLong(8));
            page.putLong(PS - 8, Long.MAX_VALUE);
            assertEquals(Long.MAX_VALUE, page.getLong(PS - 8));

            byte[] src = {1, 2, 3, 4, 5};
            page.put(100, src);
            byte[] dst = new byte[5];
            page.get(100, dst);
            assertArrayEquals(src, dst);
            assertEquals(3, data[102]); // živi bafer

            page.putInt(PS - 4, 42);
            assertEquals(42, page.getInt(PS - 4));
            assertThrows(IndexOutOfBoundsException.class, () -> page.putInt(4094, 1));
            assertThrows(IndexOutOfBoundsException.class, () -> page.getInt(4094));
            assertThrows(IndexOutOfBoundsException.class, () -> page.getLong(PS - 7));
            assertThrows(IndexOutOfBoundsException.class, () -> page.putInt(-1, 1));
            assertThrows(IndexOutOfBoundsException.class, () -> page.put(PS - 2, src));
            assertThrows(IndexOutOfBoundsException.class, () -> page.get(PS - 2, dst));
        }
    }

    @Test
    void pageConstructorValidation() {
        try (PageFile f = PageFile.open(dir.resolve("t.pages"))) {
            assertThrows(IllegalArgumentException.class, () -> new Page(f, 0, new byte[100]));
            assertThrows(IllegalArgumentException.class, () -> new Page(f, -1, new byte[PS]));
            assertThrows(NullPointerException.class, () -> new Page(null, 0, new byte[PS]));
            assertThrows(NullPointerException.class, () -> new Page(f, 0, null));
        }
    }

    // ---------------------------------------------------------------- (4) RowCodec round trip

    @Test
    void rowCodecRoundTrip() {
        TableSchema s = abcd();
        assertRoundTrip(s, new Object[] {1L, Long.MIN_VALUE, "x", true});
        assertRoundTrip(s, new Object[] {Long.MAX_VALUE, -1L, "", false});
        assertRoundTrip(s, new Object[] {null, null, null, null});
        assertRoundTrip(s, new Object[] {1000L, 1000L, "O'Brien", null});
        assertRoundTrip(s, new Object[] {2L, 3L, "čćžšđ €", true});
        assertRoundTrip(s, new Object[] {5L, 6L, "ž".repeat(1500) + "a".repeat(1500), false});
    }

    @Test
    void decodedLongsAreEqualNotIdentical() {
        TableSchema s = abcd();
        Object[] row = {1000L, 1000L, "a", true};
        Object[] back = RowCodec.decode(s, RowCodec.encode(s, row), "t", 7);
        assertEquals(row[0], back[0]);
        assertEquals(back[0], back[1]);
        assertEquals(3000, ((String) RowCodec.decode(s, RowCodec.encode(s,
                new Object[] {1L, 1L, "q".repeat(3000), true}), "t", 7)[2]).length());
    }

    @Test
    void encodedFormatMatchesSpec() {
        TableSchema s = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT),
                col("c", Type.BOOLEAN), col("d", Type.BIGINT));
        byte[] r = RowCodec.encode(s, new Object[] {1L, "é", true, null});
        byte[] expected = {
            0, 4,
            RowCodec.TAG_LONG, 0, 0, 0, 0, 0, 0, 0, 1,
            RowCodec.TAG_TEXT, 0, 0, 0, 2, (byte) 0xC3, (byte) 0xA9,
            RowCodec.TAG_BOOL, 1,
            RowCodec.TAG_NULL
        };
        assertArrayEquals(expected, r);
    }

    // ---------------------------------------------------------------- (5) dekodiranje kroz shemu

    @Test
    void decodeThroughWiderSchemaPadsNull() {
        TableSchema before = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        TableSchema after = before.withColumn(col("c", Type.BOOLEAN));
        byte[] r = RowCodec.encode(before, new Object[] {4L, "x"});
        Object[] back = RowCodec.decode(after, r, "t", 7);
        assertEquals(3, back.length);
        assertArrayEquals(new Object[] {4L, "x", null}, back);
    }

    @Test
    void storedRowLongerThanSchemaIsLoud() {
        TableSchema three = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT),
                col("c", Type.BOOLEAN));
        TableSchema two = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        byte[] r = RowCodec.encode(three, new Object[] {1L, "x", true});
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(two, r, "t", 7));
        assertEquals("stored row longer than schema: t#7", e.getMessage());
    }

    @Test
    void typeDesyncIsLoudNeverSilentShift() {
        TableSchema intText = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        TableSchema textInt = schema("t", col("b", Type.TEXT), col("a", Type.INTEGER));
        byte[] r = RowCodec.encode(intText, new Object[] {1L, "x"});
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(textInt, r, "t", 7));
        assertTrue(e.getMessage().startsWith("row does not match schema: t#7 column "), e.getMessage());
        assertEquals("row does not match schema: t#7 column b", e.getMessage());

        // NULL na poziciji je dopušten bez obzira na tip; drugi stupac i dalje desync
        byte[] r2 = RowCodec.encode(intText, new Object[] {null, "x"});
        IllegalStateException e2 = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(textInt, r2, "t", 7));
        assertEquals("row does not match schema: t#7 column a", e2.getMessage());

        // BOOLEAN zapis kroz BIGINT stupac
        TableSchema bool = schema("t", col("x", Type.BOOLEAN));
        TableSchema big = schema("t", col("x", Type.BIGINT));
        assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(big, RowCodec.encode(bool, new Object[] {true}), "t", 7));
    }

    @Test
    void truncatedRecordIsCorrupt() {
        TableSchema s = abcd();
        byte[] r = RowCodec.encode(s, new Object[] {1L, 2L, "hello", true});
        byte[] cut = Arrays.copyOf(r, r.length - 3);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(s, cut, "t", 7));
        assertEquals("corrupt row: t#7", e.getMessage());
        // svaki prefiks je glasna greška
        for (int len = 0; len < r.length; len++) {
            byte[] prefix = Arrays.copyOf(r, len);
            IllegalStateException pe = assertThrows(IllegalStateException.class,
                    () -> RowCodec.decode(s, prefix, "t", 7), "prefix " + len);
            assertEquals("corrupt row: t#7", pe.getMessage());
        }
    }

    @Test
    void unknownTagIsCorrupt() {
        TableSchema s = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        byte[] r = RowCodec.encode(s, new Object[] {1L, "x"});
        r[2] = 9; // tag prve vrijednosti
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(s, r, "t", 7));
        assertEquals("corrupt row: t#7", e.getMessage());
    }

    @Test
    void trailingByteIsCorrupt() {
        TableSchema s = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        byte[] r = RowCodec.encode(s, new Object[] {1L, "x"});
        byte[] longer = Arrays.copyOf(r, r.length + 1);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> RowCodec.decode(s, longer, "t", 7));
        assertEquals("corrupt row: t#7", e.getMessage());
    }

    // ---------------------------------------------------------------- (6) encode validacija

    @Test
    void encodeRejectsArityMismatch() {
        TableSchema s = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> RowCodec.encode(s, new Object[] {1L}));
        assertEquals("arity mismatch: t expects 2 values, got 1", e.getMessage());
    }

    @Test
    void encodeRejectsWrongJavaTypes() {
        TableSchema s = schema("t", col("a", Type.INTEGER), col("b", Type.TEXT));
        IllegalArgumentException e1 = assertThrows(IllegalArgumentException.class,
                () -> RowCodec.encode(s, new Object[] {Integer.valueOf(1), "x"}));
        assertEquals("value does not match column a of type INTEGER", e1.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> RowCodec.encode(s, new Object[] {"1", "x"}));
        IllegalArgumentException e3 = assertThrows(IllegalArgumentException.class,
                () -> RowCodec.encode(s, new Object[] {1L, 1L}));
        assertEquals("value does not match column b of type TEXT", e3.getMessage());
    }

    @Test
    void encodeDoesNotCheckNullability() {
        TableSchema s = schema("t", new Column("a", Type.INTEGER, false));
        Object[] back = RowCodec.decode(s, RowCodec.encode(s, new Object[] {null}), "t", 7);
        assertArrayEquals(new Object[] {null}, back);
    }

    // ---------------------------------------------------------------- (7) disk round trip

    @Test
    void diskRoundTripThroughLoadedSchema() {
        Catalog catalog = new Catalog();
        catalog.create(schema("t", col("a", Type.INTEGER), col("b", Type.TEXT)));
        CatalogFile.save(catalog, dir);
        TableSchema writeSchema = catalog.get("t");

        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            String b = (i % 7 == 0) ? null : "row-" + i + "-" + "x".repeat(150);
            rows.add(new Object[] {(long) i * 1000L, b});
        }

        // zapis: po stranici niz [int duljina][bajtovi]; duljina 0 (nule) završava stranicu
        Path pages = dir.resolve("t.pages");
        try (PageFile f = PageFile.open(pages)) {
            byte[] buf = new byte[PS];
            Page page = new Page(f, f.allocate(), buf);
            int pos = 0;
            for (Object[] row : rows) {
                byte[] rec = RowCodec.encode(writeSchema, row);
                if (pos + 4 + rec.length + 4 > PS) {
                    f.write(page.pageId(), page.data());
                    buf = new byte[PS];
                    page = new Page(f, f.allocate(), buf);
                    pos = 0;
                }
                page.putInt(pos, rec.length);
                page.put(pos + 4, rec);
                pos += 4 + rec.length;
            }
            f.write(page.pageId(), page.data());
            f.force();
            assertTrue(f.pageCount() > 1, "rows must span multiple pages");
        }

        // čitanje: catalog PRVO, zatim stranice, dekodiranje kroz učitanu shemu
        Catalog loaded = CatalogFile.load(dir);
        TableSchema readSchema = loaded.get("t");
        List<Object[]> back = new ArrayList<>();
        try (PageFile f = PageFile.open(pages)) {
            int slot = 0;
            for (int id = 0; id < f.pageCount(); id++) {
                byte[] data = new byte[PS];
                f.read(id, data);
                Page page = new Page(f, id, data);
                int pos = 0;
                while (pos + 4 <= PS) {
                    int len = page.getInt(pos);
                    if (len == 0) {
                        break;
                    }
                    byte[] rec = new byte[len];
                    page.get(pos + 4, rec);
                    back.add(RowCodec.decode(readSchema, rec, "t", slot++));
                    pos += 4 + len;
                }
            }
        }
        assertEquals(rows.size(), back.size());
        for (int i = 0; i < rows.size(); i++) {
            assertArrayEquals(rows.get(i), back.get(i), "row " + i);
        }
    }
}

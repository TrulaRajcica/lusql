package com.algebra.lusql.storage.persist;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.analyzer.AnalysisException;
import com.algebra.lusql.analyzer.Analyzer;
import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.executor.Executor;
import com.algebra.lusql.executor.Result;
import com.algebra.lusql.index.IndexedStorage;
import com.algebra.lusql.parser.Parser;
import com.algebra.lusql.storage.InMemoryStorage;
import com.algebra.lusql.storage.RID;
import com.algebra.lusql.storage.Row;
import com.algebra.lusql.storage.StorageEngine;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.zip.CRC32;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CatalogPersistenceTest {

    @TempDir
    Path dir;

    // ---------------------------------------------------------------- pomoćno

    private static Catalog sampleCatalog() {
        Catalog c = new Catalog();
        c.create(new TableSchema("users", List.of(
                new Column("id", Type.INTEGER, false),
                new Column("name", Type.TEXT, true),
                new Column("age", Type.INTEGER, true),
                new Column("city_id", Type.BIGINT, true))));
        c.create(new TableSchema("flags", List.of(new Column("ok", Type.BOOLEAN, true))));
        c.createIndex(new IndexDef("idx_users_id", "users", "id", IndexKind.HASH));
        c.createIndex(new IndexDef("idx_users_age", "users", "age", IndexKind.BTREE));
        return c;
    }

    private static void assertSameCatalog(Catalog expected, Catalog actual) {
        assertEquals(expected.tableNames(), actual.tableNames());
        assertEquals(expected.tables(), actual.tables());
        for (String t : expected.tableNames()) {
            assertEquals(expected.indexes(t), actual.indexes(t), "indexes of " + t);
        }
    }

    private Path file() {
        return dir.resolve(CatalogFile.FILE_NAME);
    }

    private byte[] fileBytes() throws IOException {
        return Files.readAllBytes(file());
    }

    /** Mali "engine" za test: catalog + IndexedStorage + sink. */
    private static final class Db {
        final Catalog catalog;
        final IndexedStorage store;
        final Executor executor;
        final Analyzer analyzer;

        Db(Catalog catalog, StorageEngine inner, CatalogSink sink) {
            this.catalog = catalog;
            this.store = new IndexedStorage(catalog, inner);
            this.executor = new Executor(catalog, store, sink);
            this.analyzer = new Analyzer(catalog);
        }

        Result run(String sql) {
            return executor.execute(analyzer.analyze(Parser.parse(sql)));
        }
    }

    /** Snimajući sink: bilježi poziv i delegira. */
    private static final class RecordingSink implements CatalogSink {
        final List<String> log;
        final CatalogSink delegate;
        int calls;
        Runnable onSave = () -> { };

        RecordingSink(List<String> log, CatalogSink delegate) {
            this.log = log;
            this.delegate = delegate;
        }

        @Override
        public void save(Catalog catalog) {
            calls++;
            log.add("save");
            onSave.run();
            delegate.save(catalog);
        }
    }

    /** Snimajući StorageEngine dekorator: bilježi createTable/dropTable. */
    private static final class RecordingStorage implements StorageEngine {
        final List<String> log;
        final StorageEngine delegate;

        RecordingStorage(List<String> log, StorageEngine delegate) {
            this.log = log;
            this.delegate = delegate;
        }

        @Override
        public void createTable(String table) {
            log.add("createTable:" + table);
            delegate.createTable(table);
        }

        @Override
        public void dropTable(String table) {
            log.add("dropTable:" + table);
            delegate.dropTable(table);
        }

        @Override
        public RID insert(String table, Object[] row) {
            return delegate.insert(table, row);
        }

        @Override
        public Object[] get(String table, RID rid) {
            return delegate.get(table, rid);
        }

        @Override
        public void delete(String table, RID rid) {
            delegate.delete(table, rid);
        }

        @Override
        public void update(String table, RID rid, Object[] row) {
            delegate.update(table, rid, row);
        }

        @Override
        public Iterator<Row> scan(String table) {
            return delegate.scan(table);
        }
    }

    /** Simulirana smrt procesa. */
    private static final class Death extends Error {
        Death() {
            super("simulated process death");
        }
    }

    private static byte[] withCrc(byte[] body) throws IOException {
        CRC32 crc = new CRC32();
        crc.update(body);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.write(body);
        out.writeLong(crc.getValue());
        out.flush();
        return bos.toByteArray();
    }

    private void assertCorrupt() {
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> CatalogFile.load(dir));
        assertTrue(e.getMessage().startsWith("corrupt catalog file: "), e.getMessage());
    }

    // ---------------------------------------------------------------- (1) round trip

    @Test
    void roundTripPreservesTablesColumnsAndIndexes() {
        Catalog c = sampleCatalog();
        CatalogFile.save(c, dir);
        Catalog loaded = CatalogFile.load(dir);
        assertEquals(List.of("users", "flags"), loaded.tableNames());
        assertSameCatalog(c, loaded);
        assertEquals(List.of(
                new IndexDef("idx_users_id", "users", "id", IndexKind.HASH),
                new IndexDef("idx_users_age", "users", "age", IndexKind.BTREE)),
                loaded.indexes("users"));
        assertTrue(loaded.indexes("flags").isEmpty());
    }

    @Test
    void roundTripEmptyCatalog() {
        CatalogFile.save(new Catalog(), dir);
        assertEquals(0, CatalogFile.load(dir).tables().size());
    }

    @Test
    void loadWithoutFileGivesEmptyCatalog() {
        Catalog c = assertDoesNotThrow(() -> CatalogFile.load(dir));
        assertTrue(c.tableNames().isEmpty());
        assertFalse(Files.exists(file()));
    }

    // ---------------------------------------------------------------- (2) DDL kroz Executor

    @Test
    void everyDdlIsPersistedAndDmlDoesNotTouchFile() throws IOException {
        Catalog catalog = new Catalog();
        List<String> log = new ArrayList<>();
        RecordingSink sink = new RecordingSink(log, CatalogFile.sink(dir));
        Db db = new Db(catalog, new InMemoryStorage(catalog), sink);

        db.run("CREATE TABLE users (id INTEGER NOT NULL, name TEXT)");
        assertSameCatalog(catalog, CatalogFile.load(dir));

        db.run("ALTER TABLE users ADD COLUMN age INTEGER");
        assertSameCatalog(catalog, CatalogFile.load(dir));

        db.run("CREATE INDEX idx_users_id ON users(id) USING HASH");
        Catalog loaded = CatalogFile.load(dir);
        assertSameCatalog(catalog, loaded);
        assertEquals(1, loaded.indexes("users").size());

        // DML i SELECT: bajtovi datoteke isti, sink se ne zove
        byte[] before = fileBytes();
        int callsBefore = sink.calls;
        db.run("INSERT INTO users VALUES (1, 'ana', 30), (2, 'ivo', NULL)");
        db.run("UPDATE users SET age = 31 WHERE id = 1");
        db.run("DELETE FROM users WHERE id = 2");
        db.run("SELECT id, name FROM users WHERE age = 31");
        assertArrayEquals(before, fileBytes());
        assertEquals(callsBefore, sink.calls);

        db.run("DROP TABLE users");
        loaded = CatalogFile.load(dir);
        assertSameCatalog(catalog, loaded);
        assertTrue(loaded.tableNames().isEmpty());
        assertTrue(loaded.indexes("users").isEmpty());

        db.run("CREATE TABLE users (code TEXT, active BOOLEAN)");
        loaded = CatalogFile.load(dir);
        assertSameCatalog(catalog, loaded);
        assertEquals(List.of("code", "active"), loaded.get("users").columnNames());
        assertTrue(loaded.indexes("users").isEmpty());
    }

    @Test
    void dropTableIfExistsOfMissingTableDoesNotCallSink() throws IOException {
        Catalog catalog = new Catalog();
        RecordingSink sink = new RecordingSink(new ArrayList<>(), CatalogFile.sink(dir));
        Db db = new Db(catalog, new InMemoryStorage(catalog), sink);
        db.run("CREATE TABLE t (a INTEGER)");
        byte[] before = fileBytes();
        int calls = sink.calls;
        db.run("DROP TABLE IF EXISTS nope");
        assertEquals(calls, sink.calls);
        assertArrayEquals(before, fileBytes());
    }

    // ---------------------------------------------------------------- (3) catalog first

    @Test
    void createTableSavesCatalogBeforeStorage() {
        Catalog catalog = new Catalog();
        List<String> log = new ArrayList<>();
        List<Boolean> seen = new ArrayList<>();
        RecordingSink sink = new RecordingSink(log, CatalogFile.sink(dir));
        sink.onSave = () -> seen.add(catalog.exists("t"));
        Db db = new Db(catalog, new RecordingStorage(log, new InMemoryStorage(catalog)), sink);

        db.run("CREATE TABLE t (a INTEGER)");
        assertEquals(List.of("save", "createTable:t"), log);
        assertEquals(List.of(true), seen);
    }

    @Test
    void dropTableSavesCatalogBeforeStorage() {
        Catalog catalog = new Catalog();
        List<String> log = new ArrayList<>();
        List<Boolean> seen = new ArrayList<>();
        RecordingSink sink = new RecordingSink(log, CatalogFile.sink(dir));
        Db db = new Db(catalog, new RecordingStorage(log, new InMemoryStorage(catalog)), sink);
        db.run("CREATE TABLE t (a INTEGER)");
        log.clear();

        sink.onSave = () -> seen.add(catalog.exists("t"));
        db.run("DROP TABLE t");
        assertEquals(List.of("save", "dropTable:t"), log);
        assertEquals(List.of(false), seen);
    }

    @Test
    void alterOnlySaves() {
        Catalog catalog = new Catalog();
        List<String> log = new ArrayList<>();
        RecordingSink sink = new RecordingSink(log, CatalogFile.sink(dir));
        Db db = new Db(catalog, new RecordingStorage(log, new InMemoryStorage(catalog)), sink);
        db.run("CREATE TABLE t (a INTEGER)");
        log.clear();

        db.run("ALTER TABLE t ADD COLUMN b TEXT");
        assertEquals(List.of("save"), log);
    }

    @Test
    void createIndexSavesBeforeBackfill() {
        Catalog catalog = new Catalog();
        List<String> log = new ArrayList<>();
        List<Boolean> present = new ArrayList<>();
        RecordingSink sink = new RecordingSink(log, CatalogFile.sink(dir));
        Db db = new Db(catalog, new RecordingStorage(log, new InMemoryStorage(catalog)), sink);
        db.run("CREATE TABLE t (a INTEGER)");
        db.run("INSERT INTO t VALUES (1), (2)");
        log.clear();

        sink.onSave = () -> present.add(db.store.index("idx_t_a").isPresent());
        db.run("CREATE INDEX idx_t_a ON t(a) USING HASH");
        assertEquals(List.of("save"), log);
        assertEquals(List.of(false), present);
        assertTrue(db.store.index("idx_t_a").isPresent());
        assertEquals(2, db.store.index("idx_t_a").get().size());
    }

    // ---------------------------------------------------------------- (4) neuspjeli DDL

    @Test
    void failedDdlDoesNotCallSinkNorChangeFile() throws IOException {
        Catalog catalog = new Catalog();
        RecordingSink sink = new RecordingSink(new ArrayList<>(), CatalogFile.sink(dir));
        Db db = new Db(catalog, new InMemoryStorage(catalog), sink);
        db.run("CREATE TABLE t (a INTEGER, b TEXT)");
        byte[] before = fileBytes();
        int calls = sink.calls;

        assertThrows(AnalysisException.class, () -> db.run("CREATE TABLE t (x INTEGER)"));
        assertThrows(AnalysisException.class, () -> db.run("ALTER TABLE t ADD COLUMN b BOOLEAN"));
        assertThrows(AnalysisException.class, () -> db.run("CREATE INDEX idx_t_z ON t(z) USING HASH"));

        assertEquals(calls, sink.calls);
        assertArrayEquals(before, fileBytes());
    }

    // ---------------------------------------------------------------- (5) atomarnost

    @Test
    void leftoverTmpIsIgnoredAndDeleted() throws IOException {
        Catalog c = sampleCatalog();
        CatalogFile.save(c, dir);
        Path tmp = dir.resolve(CatalogFile.TMP_NAME);
        Files.write(tmp, new byte[] {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21});

        Catalog loaded = CatalogFile.load(dir);
        assertSameCatalog(c, loaded);
        assertFalse(Files.exists(tmp));
    }

    // ---------------------------------------------------------------- (6) oštećenje

    @Test
    void truncatedFileIsCorrupt() throws IOException {
        CatalogFile.save(sampleCatalog(), dir);
        byte[] b = fileBytes();
        Files.write(file(), Arrays.copyOf(b, b.length / 2));
        assertCorrupt();
    }

    @Test
    void veryShortFileIsCorrupt() throws IOException {
        Files.write(file(), new byte[] {0x4C, 0x53});
        assertCorrupt();
    }

    @Test
    void flippedByteFailsCrc() throws IOException {
        CatalogFile.save(sampleCatalog(), dir);
        byte[] b = fileBytes();
        b[b.length / 2] ^= 0x5A;
        Files.write(file(), b);
        assertCorrupt();
    }

    @Test
    void wrongMagicWithValidCrcIsCorrupt() throws IOException {
        CatalogFile.save(sampleCatalog(), dir);
        byte[] b = fileBytes();
        byte[] body = Arrays.copyOf(b, b.length - 8);
        body[0] ^= 0x01;
        Files.write(file(), withCrc(body));
        assertCorrupt();
    }

    @Test
    void wrongVersionWithValidCrcIsCorrupt() throws IOException {
        CatalogFile.save(sampleCatalog(), dir);
        byte[] b = fileBytes();
        byte[] body = Arrays.copyOf(b, b.length - 8);
        body[7] = 2; // VERSION je big-endian int na bajtovima 4..7
        Files.write(file(), withCrc(body));
        assertCorrupt();
    }

    @Test
    void trailingBytesWithValidCrcAreCorrupt() throws IOException {
        CatalogFile.save(sampleCatalog(), dir);
        byte[] b = fileBytes();
        byte[] body = Arrays.copyOf(b, b.length - 8 + 1); // jedan bajt viška (0)
        Files.write(file(), withCrc(body));
        assertCorrupt();
    }

    @Test
    void unknownTypeWithValidCrcIsCorrupt() throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bos);
        out.writeInt(CatalogFile.MAGIC);
        out.writeInt(CatalogFile.VERSION);
        out.writeInt(1);
        out.writeUTF("t");
        out.writeInt(1);
        out.writeUTF("a");
        out.writeUTF("FLOAT");
        out.writeBoolean(true);
        out.writeInt(0);
        out.flush();
        Files.write(file(), withCrc(bos.toByteArray()));
        assertCorrupt();
    }

    // ---------------------------------------------------------------- (7) smrt procesa

    @Test
    void deathBeforeSaveKeepsOldSchema() {
        Catalog catalog = new Catalog();
        boolean[] armed = {false};
        CatalogSink real = CatalogFile.sink(dir);
        CatalogSink dying = c -> {
            if (armed[0]) {
                throw new Death();
            }
            real.save(c);
        };
        Db db = new Db(catalog, new InMemoryStorage(catalog), dying);
        db.run("CREATE TABLE t (a INTEGER)");
        TableSchema old = catalog.get("t");

        armed[0] = true;
        assertThrows(Death.class, () -> db.run("ALTER TABLE t ADD COLUMN b TEXT"));

        Catalog loaded = assertDoesNotThrow(() -> CatalogFile.load(dir));
        assertEquals(old, loaded.get("t"));
        assertEquals(List.of("a"), loaded.get("t").columnNames());
    }

    @Test
    void deathAfterSaveKeepsNewSchema() {
        Catalog catalog = new Catalog();
        boolean[] armed = {false};
        CatalogSink real = CatalogFile.sink(dir);
        CatalogSink dying = c -> {
            real.save(c);
            if (armed[0]) {
                throw new Death();
            }
        };
        Db db = new Db(catalog, new InMemoryStorage(catalog), dying);
        db.run("CREATE TABLE t (a INTEGER)");

        armed[0] = true;
        assertThrows(Death.class, () -> db.run("ALTER TABLE t ADD COLUMN b TEXT"));

        Catalog loaded = assertDoesNotThrow(() -> CatalogFile.load(dir));
        assertEquals(List.of("a", "b"), loaded.get("t").columnNames());
        assertEquals(new Column("b", Type.TEXT, true), loaded.get("t").columns().get(1));
    }
}

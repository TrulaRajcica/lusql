package com.algebra.lusql;

import static com.algebra.lusql.JoinTierGoldenTest.normalize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.algebra.lusql.cli.ScriptRunner;
import com.algebra.lusql.engine.Engine;
import com.algebra.lusql.engine.SqlException;
import com.algebra.lusql.storage.persist.CatalogFile;
import com.algebra.lusql.storage.persist.PersistentStorage;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PersistentEngineTest {

    @TempDir
    Path tmp;

    private static final String JOIN =
            "SELECT u.name, c.name FROM users u JOIN cities c ON u.city_id = c.id";

    private static void fixture(Engine e) {
        e.execute("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER)");
        e.execute("CREATE TABLE cities (id INTEGER, name TEXT)");
        e.execute("CREATE TABLE orders (id INTEGER, user_id INTEGER, total INTEGER)");
        e.execute("INSERT INTO users VALUES (1,'Ada',30,10),(2,'Ben',NULL,10),(3,'Cy',40,20),(1000,'Zoe',30,NULL)");
        e.execute("INSERT INTO cities VALUES (10,'Zagreb'),(20,'Split'),(30,'Rijeka')");
        e.execute("INSERT INTO orders VALUES (1,1,50),(2,1,20),(3,3,99),(4,1000,5)");
    }

    private static String render(Engine e, String sql) {
        return e.execute(sql).render();
    }

    private static String read(String path) throws Exception {
        return Files.readString(Path.of(path), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private Path prepareRestartDir() {
        Path dir = tmp.resolve("restart");
        try (Engine e = Engine.open(dir, 8)) {
            fixture(e);
            e.execute("CREATE INDEX idx_users_id ON users(id) USING HASH");
            e.execute("CREATE INDEX idx_users_age ON users(age) USING BTREE");
            e.execute("ALTER TABLE users ADD COLUMN c BOOLEAN");
            e.execute("UPDATE users SET c = TRUE WHERE id = 1");
            e.execute("DELETE FROM orders WHERE total < 30");
            e.execute("INSERT INTO users VALUES (5, 'Eve', 22, 20, FALSE)");
        }
        return dir;
    }

    @Test
    void restartKeepsDataAndSchema() {
        Path dir = tmp.resolve("r1");
        String users;
        String orders;
        String byId;
        String byAge;
        String join;
        try (Engine e = Engine.open(dir, 8)) {
            fixture(e);
            e.execute("CREATE INDEX idx_users_id ON users(id) USING HASH");
            e.execute("CREATE INDEX idx_users_age ON users(age) USING BTREE");
            e.execute("ALTER TABLE users ADD COLUMN c BOOLEAN");
            e.execute("UPDATE users SET c = TRUE WHERE id = 1");
            e.execute("DELETE FROM orders WHERE total < 30");
            e.execute("INSERT INTO users VALUES (5, 'Eve', 22, 20, FALSE)");
            users = render(e, "SELECT * FROM users");
            orders = render(e, "SELECT * FROM orders");
            byId = render(e, "SELECT * FROM users WHERE id = 1000");
            byAge = render(e, "SELECT * FROM users WHERE age >= 30");
            join = render(e, JOIN);
        }
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(users, render(e, "SELECT * FROM users"));
            assertEquals(orders, render(e, "SELECT * FROM orders"));
            assertEquals(byId, render(e, "SELECT * FROM users WHERE id = 1000"));
            assertEquals(byAge, render(e, "SELECT * FROM users WHERE age >= 30"));
            assertEquals(normalize(join), normalize(render(e, JOIN)));
            assertEquals(List.of("users", "cities", "orders"), e.tableNames());
            assertEquals("CREATE TABLE users (id INTEGER, name TEXT, age INTEGER, city_id INTEGER, c BOOLEAN);",
                    e.schemaSql("users"));
        }
    }

    @Test
    void indexesRebuiltFromDefinitions() {
        Path dir = prepareRestartDir();
        try (Engine e = Engine.open(dir, 8)) {
            String before = render(e, "SELECT * FROM users WHERE age >= 30");
            assertEquals("Project\n└─ IndexScan(users, idx_users_id, id = 1000)",
                    e.explain("SELECT * FROM users WHERE id = 1000"));
            assertTrue(e.explain("SELECT * FROM users WHERE age >= 30")
                    .contains("IndexScan(users, idx_users_age, age >= 30)"));
            assertEquals(before, render(e, "SELECT * FROM users WHERE age >= 30"));
            e.execute("INSERT INTO users VALUES (6, 'F', 30, 10, NULL)");
            String sql = "SELECT * FROM users WHERE age = 30";
            assertTrue(e.explain(sql).contains("IndexScan"));
            assertTrue(render(e, sql).contains("F"));
            SqlException ex = assertThrows(SqlException.class,
                    () -> e.execute("CREATE INDEX idx_users_id ON users(id) USING HASH"));
            assertEquals("index already exists: idx_users_id", ex.getMessage());
        }
    }

    @Test
    void dropTableSurvivesRestart() throws Exception {
        Path dir = tmp.resolve("drop");
        try (Engine e = Engine.open(dir, 8)) {
            fixture(e);
            e.execute("DROP TABLE orders");
        }
        try (Engine e = Engine.open(dir, 8)) {
            assertEquals(List.of("users", "cities"), e.tableNames());
            String stem = PersistentStorage.fileStem("orders");
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                for (Path p : ds) {
                    assertFalse(p.getFileName().toString().startsWith(stem), p.toString());
                }
            }
            e.execute("CREATE TABLE orders (id INTEGER)");
            assertTrue(render(e, "SELECT * FROM orders").contains("(0 rows)"));
        }
    }

    @Test
    void passTierOverDisk() throws Exception {
        String out = ScriptRunner.runScript(Engine.open(tmp.resolve("pass"), 4), read("src/test/sql/pass_tier.sql"));
        assertEquals(read("src/test/sql/pass_tier.out").strip(), out.replace("\r\n", "\n").strip());
    }

    @Test
    void joinTierOverDisk() throws Exception {
        String out = ScriptRunner.runScript(Engine.open(tmp.resolve("join"), 4), read("src/test/sql/join_tier.sql"));
        assertEquals(normalize(read("src/test/sql/join_tier.out")).strip(), normalize(out).strip());
    }

    @Test
    void indexTierOverDisk() throws Exception {
        String out = ScriptRunner.runScript(Engine.open(tmp.resolve("index"), 4), read("src/test/sql/index_tier.sql"));
        assertEquals(normalize(read("src/test/sql/index_tier.out")).strip(), normalize(out).strip());
    }

    @Test
    void boundedMemoryThroughEngine() {
        Path dir = tmp.resolve("big");
        try (Engine e = Engine.open(dir, 16)) {
            e.execute("CREATE TABLE big (id INTEGER, name TEXT, grp INTEGER)");
            for (int b = 0; b < 100; b++) {
                StringBuilder sb = new StringBuilder("INSERT INTO big VALUES ");
                for (int i = 0; i < 200; i++) {
                    int id = b * 200 + i;
                    if (i > 0) {
                        sb.append(',');
                    }
                    sb.append('(').append(id).append(", 'name").append(id).append("', ")
                            .append(id % 7).append(')');
                }
                e.execute(sb.toString());
            }
            e.execute("CREATE INDEX idx_big_id ON big(id) USING HASH");
        }
        try (Engine e = Engine.open(dir, 16)) {
            assertTrue(e.bufferPool().get().maxResidentCount() <= 16);
            assertTrue(e.bufferPool().get().evictions() > 0);
            String r = render(e, "SELECT * FROM big WHERE id = 12345");
            assertTrue(r.contains("12345") && r.contains("name12345") && r.contains("(1 row)"), r);
            assertTrue(e.explain("SELECT * FROM big WHERE id = 12345")
                    .contains("IndexScan(big, idx_big_id, id = 12345)"));
            assertTrue(e.stats().startsWith("buffer pool: capacity=16 "), e.stats());
            assertTrue(e.bufferPool().get().maxResidentCount() <= 16);
        }
    }

    @Test
    void inMemoryEngineUnchanged() {
        Engine e = new Engine();
        assertTrue(e.bufferPool().isEmpty());
        e.close();
        assertEquals("buffer pool: none (in-memory storage)", e.stats());
    }

    @Test
    void invalidArgumentsAndCorruptCatalog() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> Engine.open(tmp.resolve("zero"), 0));
        Path dir = tmp.resolve("corrupt");
        try (Engine e = Engine.open(dir, 4)) {
            e.execute("CREATE TABLE t (a INTEGER)");
        }
        Path file = dir.resolve(CatalogFile.FILE_NAME);
        byte[] bytes = Files.readAllBytes(file);
        bytes[bytes.length / 2] ^= 0x55;
        Files.write(file, bytes);
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> Engine.open(dir, 4));
        assertTrue(ex.getMessage().startsWith("corrupt catalog file: "), ex.getMessage());
    }

    @Test
    void executeAfterCloseThrows() {
        Engine e = Engine.open(tmp.resolve("closed"), 4);
        e.execute("CREATE TABLE t (a INTEGER)");
        e.close();
        e.close();
        assertThrows(IllegalStateException.class, () -> e.execute("SELECT * FROM t"));
    }
}

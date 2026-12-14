package com.algebra.lusql.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import java.util.stream.Collectors;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class StorageTypesTest {

    @Test
    void ridBasics() {
        assertEquals(0, new RID(0).slot());
        assertEquals(7, new RID(7).slot());
        assertThrows(IllegalArgumentException.class, () -> new RID(-1));
        assertEquals(new RID(1000), new RID(1000));
        assertEquals(new RID(1000).hashCode(), new RID(1000).hashCode());
    }

    @Test
    void rowBasics() {
        Row r = new Row(new RID(0), new Object[]{1L, "x", null});
        assertEquals(3, r.arity());
        assertTrue(r.get(0).equals(1L));
        assertNull(r.get(2));
        assertThrows(ArrayIndexOutOfBoundsException.class, () -> r.get(3));
    }

    @Test
    void rowIsImmutable() {
        Object[] src = {1L, "x"};
        Row r = new Row(new RID(0), src);
        src[0] = 99L;
        assertEquals(1L, r.get(0));
        Object[] out = r.values();
        out[1] = "changed";
        assertEquals("x", r.get(1));
    }

    @Test
    void rowEquality() {
        Row a = new Row(new RID(1), new Object[]{Long.valueOf(1000L), "ab", null});
        Row b = new Row(new RID(1), new Object[]{Long.valueOf(Long.parseLong("1000")), new String("ab"), null});
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, new Row(new RID(2), new Object[]{1000L, "ab", null}));
        assertNotEquals(a, new Row(new RID(1), new Object[]{1000L, "ac", null}));
        assertEquals("Row[1][1000, ab, null]", a.toString());
    }

    @Test
    void rowNulls() {
        assertThrows(NullPointerException.class, () -> new Row(null, new Object[0]));
        assertThrows(NullPointerException.class, () -> new Row(new RID(0), null));
    }

    @Test
    void storageException() {
        StorageException e = new StorageException(StorageException.Kind.NO_SUCH_ROW, "no such row: t#3");
        assertEquals(StorageException.Kind.NO_SUCH_ROW, e.kind());
        assertEquals("no such row: t#3", e.getMessage());
        assertInstanceOf(RuntimeException.class, e);
        assertEquals(4, StorageException.Kind.values().length);
    }

    @Test
    void storageEngineInterface() {
        assertTrue(StorageEngine.class.isInterface());
        Set<String> names = Arrays.stream(StorageEngine.class.getDeclaredMethods())
                .map(m -> m.getName()).collect(Collectors.toSet());
        assertTrue(names.containsAll(Set.of("createTable", "dropTable", "insert", "get",
                "delete", "update", "scan")));
    }
}

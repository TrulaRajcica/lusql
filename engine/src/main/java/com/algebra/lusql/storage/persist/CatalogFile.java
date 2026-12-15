package com.algebra.lusql.storage.persist;

import com.algebra.lusql.catalog.Catalog;
import com.algebra.lusql.catalog.CatalogSink;
import com.algebra.lusql.catalog.Column;
import com.algebra.lusql.catalog.IndexDef;
import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.TableSchema;
import com.algebra.lusql.catalog.Type;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * Binarna datoteka sheme ("catalog") u direktoriju baze.
 *
 * <p>Format (DataOutputStream, big-endian): MAGIC, VERSION, broj tablica; za svaku tablicu
 * ime, arity, pa za svaki stupac ime, ime tipa i nullable; zatim broj indeksa tablice i za
 * svaki indeks ime, stupac i vrstu; na kraju CRC32 svih prethodnih bajtova kao long.
 *
 * <p>Zapis je atomaran: bajtovi idu u {@value #TMP_NAME}, force(true), pa ATOMIC_MOVE preko
 * {@value #FILE_NAME}. Prekid prije move ostavlja stari catalog netaknut. Čitanje se radi prije
 * ičega drugoga; oštećena datoteka je glasna greška, nikad djelomičan Catalog.
 */
public final class CatalogFile {

    private CatalogFile() {
    }

    public static final String FILE_NAME = "catalog";
    public static final String TMP_NAME = "catalog.tmp";
    public static final int MAGIC = 0x4C534354;
    public static final int VERSION = 1;

    /** Atomarno sprema catalog u dir/catalog. */
    public static void save(Catalog catalog, Path dir) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(dir, "dir");
        byte[] bytes = serialize(catalog);
        Path tmp = dir.resolve(TMP_NAME);
        Path target = dir.resolve(FILE_NAME);
        try {
            Files.createDirectories(dir);
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.CREATE,
                    StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                ByteBuffer buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) {
                    ch.write(buf);
                }
                ch.force(true);
            }
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Učitava catalog iz dir/catalog. Ostatak prekinutog zapisa (catalog.tmp) se briše i nikad
     * ne čita. Ako datoteke nema, vraća prazan Catalog (nova baza).
     *
     * @throws IllegalStateException "corrupt catalog file: &lt;putanja&gt;: &lt;razlog&gt;"
     */
    public static Catalog load(Path dir) {
        Objects.requireNonNull(dir, "dir");
        Path tmp = dir.resolve(TMP_NAME);
        Path file = dir.resolve(FILE_NAME);
        byte[] bytes;
        try {
            Files.deleteIfExists(tmp);
            if (!Files.exists(file)) {
                return new Catalog();
            }
            bytes = Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        try {
            return deserialize(bytes);
        } catch (CorruptException e) {
            throw corrupt(file, e.getMessage());
        } catch (EOFException e) {
            throw corrupt(file, "unexpected end of file");
        } catch (IOException e) {
            throw corrupt(file, "unreadable: " + e.getMessage());
        } catch (RuntimeException e) {
            throw corrupt(file, "invalid schema: " + e.getMessage());
        }
    }

    /** Sink koji pri svakom pozivu atomarno sprema catalog u dir. */
    public static CatalogSink sink(Path dir) {
        Objects.requireNonNull(dir, "dir");
        return c -> save(c, dir);
    }

    private static IllegalStateException corrupt(Path file, String reason) {
        return new IllegalStateException("corrupt catalog file: " + file + ": " + reason);
    }

    /** Interni signal oštećenja tijekom čitanja. */
    private static final class CorruptException extends Exception {
        CorruptException(String message) {
            super(message);
        }
    }

    private static byte[] serialize(Catalog catalog) {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bos)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            List<TableSchema> tables = catalog.tables();
            out.writeInt(tables.size());
            for (TableSchema t : tables) {
                out.writeUTF(t.name());
                out.writeInt(t.arity());
                for (Column c : t.columns()) {
                    out.writeUTF(c.name());
                    out.writeUTF(c.type().name());
                    out.writeBoolean(c.nullable());
                }
                List<IndexDef> defs = catalog.indexes(t.name());
                out.writeInt(defs.size());
                for (IndexDef d : defs) {
                    out.writeUTF(d.name());
                    out.writeUTF(d.column());
                    out.writeUTF(d.kind().name());
                }
            }
            out.flush();
            CRC32 crc = new CRC32();
            crc.update(bos.toByteArray());
            out.writeLong(crc.getValue());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bos.toByteArray();
    }

    private static Catalog deserialize(byte[] bytes) throws IOException, CorruptException {
        if (bytes.length < 4 + 4 + 4 + 8) {
            throw new CorruptException("file too short (" + bytes.length + " bytes)");
        }
        int bodyLen = bytes.length - 8;
        CRC32 crc = new CRC32();
        crc.update(bytes, 0, bodyLen);
        long stored = ByteBuffer.wrap(bytes, bodyLen, 8).getLong();
        if (stored != crc.getValue()) {
            throw new CorruptException("checksum mismatch");
        }
        ByteArrayInputStream bis = new ByteArrayInputStream(bytes, 0, bodyLen);
        DataInputStream in = new DataInputStream(bis);
        int magic = in.readInt();
        if (magic != MAGIC) {
            throw new CorruptException("bad magic 0x" + Integer.toHexString(magic));
        }
        int version = in.readInt();
        if (version != VERSION) {
            throw new CorruptException("unsupported version " + version);
        }
        int tableCount = in.readInt();
        if (tableCount < 0) {
            throw new CorruptException("negative table count " + tableCount);
        }
        List<TableSchema> schemas = new ArrayList<>();
        List<IndexDef> defs = new ArrayList<>();
        for (int t = 0; t < tableCount; t++) {
            String name = in.readUTF();
            int arity = in.readInt();
            if (arity < 0) {
                throw new CorruptException("negative arity " + arity + " for table " + name);
            }
            List<Column> columns = new ArrayList<>();
            for (int c = 0; c < arity; c++) {
                String colName = in.readUTF();
                Type type = parseType(in.readUTF());
                boolean nullable = in.readBoolean();
                columns.add(new Column(colName, type, nullable));
            }
            schemas.add(new TableSchema(name, columns));
            int indexCount = in.readInt();
            if (indexCount < 0) {
                throw new CorruptException("negative index count " + indexCount + " for table " + name);
            }
            for (int i = 0; i < indexCount; i++) {
                String idxName = in.readUTF();
                String column = in.readUTF();
                IndexKind kind = parseKind(in.readUTF());
                defs.add(new IndexDef(idxName, name, column, kind));
            }
        }
        if (bis.available() != 0) {
            throw new CorruptException("trailing bytes (" + bis.available() + ")");
        }
        // Rekonstrukcija isključivo kroz javni API: prvo sve tablice, zatim indeksi.
        Catalog catalog = new Catalog();
        for (TableSchema s : schemas) {
            catalog.create(s);
        }
        for (IndexDef d : defs) {
            catalog.createIndex(d);
        }
        return catalog;
    }

    private static Type parseType(String name) throws CorruptException {
        for (Type t : Type.values()) {
            if (t.name().equals(name)) {
                return t;
            }
        }
        throw new CorruptException("unknown type " + name);
    }

    private static IndexKind parseKind(String name) throws CorruptException {
        for (IndexKind k : IndexKind.values()) {
            if (k.name().equals(name)) {
                return k;
            }
        }
        throw new CorruptException("unknown index kind " + name);
    }
}

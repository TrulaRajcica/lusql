package com.algebra.lusql.storage;

/**
 * Jedinstvena iznimka storagea. Formati poruka:
 * <ul>
 *   <li>NO_SUCH_TABLE: "no such table: &lt;t&gt;"</li>
 *   <li>TABLE_EXISTS: "table already exists: &lt;t&gt;"</li>
 *   <li>NO_SUCH_ROW: "no such row: &lt;t&gt;#&lt;slot&gt;"</li>
 *   <li>ARITY_MISMATCH: "arity mismatch: &lt;t&gt; expects &lt;n&gt; values, got &lt;m&gt;"</li>
 * </ul>
 */
public final class StorageException extends RuntimeException {
    public enum Kind { NO_SUCH_TABLE, TABLE_EXISTS, NO_SUCH_ROW, ARITY_MISMATCH }

    private final Kind kind;

    public StorageException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}

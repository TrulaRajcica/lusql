package com.algebra.lusql.storage.persist;

import java.util.Objects;

/**
 * Ključ okvira u buffer poolu: datoteka + id stranice.
 *
 * <p>Jednakost datoteke je identitet objekta {@link PageFile} (PageFile ne nadjačava equals),
 * pa dvije otvorene instance iste putanje daju različite ključeve.
 */
public record PageKey(PageFile file, int pageId) {

    public PageKey {
        Objects.requireNonNull(file, "file");
        if (pageId < 0) {
            throw new IllegalArgumentException("negative page id: " + pageId);
        }
    }
}

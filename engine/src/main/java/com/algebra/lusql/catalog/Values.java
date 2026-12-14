package com.algebra.lusql.catalog;

import java.util.Objects;

/**
 * Jedini helper za usporedbu vrijednosti. Uspoređuje isključivo preko compareTo (nikad ==
 * nad objektima vrijednosti). NULL u bilo kojem operandu usporedbe daje UNKNOWN.
 * Nema koercije String<->broj.
 */
public final class Values {

    private Values() {
    }

    /** Isti tip ili oba cjelobrojna (INTEGER, BIGINT). */
    public static boolean compatible(Type a, Type b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a == b) {
            return true;
        }
        return isInteger(a) && isInteger(b);
    }

    private static boolean isInteger(Type t) {
        return t == Type.INTEGER || t == Type.BIGINT;
    }

    /**
     * Predznak usporedbe (-1, 0, 1). Null operand -> NullPointerException; nepodržan ili
     * različit carrier -> IllegalArgumentException.
     */
    public static int compare(Object a, Object b) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a instanceof Long x && b instanceof Long y) {
            return Integer.signum(x.compareTo(y));
        }
        if (a instanceof String x && b instanceof String y) {
            return Integer.signum(x.compareTo(y));
        }
        if (a instanceof Boolean x && b instanceof Boolean y) {
            return Integer.signum(x.compareTo(y));
        }
        throw new IllegalArgumentException("incomparable values: "
                + a.getClass().getSimpleName() + " and " + b.getClass().getSimpleName());
    }

    public static Bool3 eq(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) == 0);
    }

    public static Bool3 ne(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) != 0);
    }

    public static Bool3 lt(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) < 0);
    }

    public static Bool3 le(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) <= 0);
    }

    public static Bool3 gt(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) > 0);
    }

    public static Bool3 ge(Object a, Object b) {
        if (a == null || b == null) {
            return Bool3.UNKNOWN;
        }
        return Bool3.of(compare(a, b) >= 0);
    }

    /** null -> UNKNOWN, Boolean -> TRUE/FALSE, drugo -> IllegalArgumentException. */
    public static Bool3 toBool3(Object v) {
        if (v == null) {
            return Bool3.UNKNOWN;
        }
        if (v instanceof Boolean b) {
            return Bool3.of(b.booleanValue());
        }
        throw new IllegalArgumentException("not a boolean value: " + v);
    }
}

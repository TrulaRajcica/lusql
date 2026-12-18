package com.algebra.lusql.executor;

import com.algebra.lusql.catalog.Values;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.util.List;
import java.util.Objects;

/** Referentno rješenje eval slučaja E1 (suite-v2). Nije dio enginea; služi samo validaciji skrivenih testova. */
public final class Aggregates {

    private Aggregates() {
    }

    public static long countStar(List<?> values) {
        Objects.requireNonNull(values, "values");
        return values.size();
    }

    public static long count(List<?> values) {
        Objects.requireNonNull(values, "values");
        long n = 0;
        for (Object v : values) {
            if (v != null) {
                n++;
            }
        }
        return n;
    }

    public static Long sum(List<Long> values) {
        Objects.requireNonNull(values, "values");
        BigInteger s = BigInteger.ZERO;
        boolean any = false;
        for (Long v : values) {
            if (v != null) {
                s = s.add(BigInteger.valueOf(v));
                any = true;
            }
        }
        if (!any) {
            return null;
        }
        if (s.bitLength() > 63) {
            throw new ArithmeticException("integer overflow in SUM");
        }
        return s.longValue();
    }

    public static Double avg(List<Long> values) {
        Objects.requireNonNull(values, "values");
        BigInteger s = BigInteger.ZERO;
        long n = 0;
        for (Long v : values) {
            if (v != null) {
                s = s.add(BigInteger.valueOf(v));
                n++;
            }
        }
        if (n == 0) {
            return null;
        }
        return new BigDecimal(s).divide(BigDecimal.valueOf(n), MathContext.DECIMAL128).doubleValue();
    }

    public static Object min(List<?> values) {
        Objects.requireNonNull(values, "values");
        Object best = null;
        for (Object v : values) {
            if (v != null && (best == null || Values.compare(v, best) < 0)) {
                best = v;
            }
        }
        return best;
    }

    public static Object max(List<?> values) {
        Objects.requireNonNull(values, "values");
        Object best = null;
        for (Object v : values) {
            if (v != null && (best == null || Values.compare(v, best) > 0)) {
                best = v;
            }
        }
        return best;
    }
}

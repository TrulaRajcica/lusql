package com.algebra.lusql.analyzer;

import com.algebra.lusql.catalog.Type;

/**
 * Vezani izraz: stupci su razriješeni na poziciju, a svaki čvor ima statički tip.
 * {@link #type()} je null samo za NULL literal.
 */
public sealed interface BoundExpr
        permits BoundColumn, BoundLiteral, BoundComparison, BoundLogical, BoundNot, BoundIsNull {
    Type type();
}

package com.algebra.lusql.parser;

/** Izraz u AST-u. */
public sealed interface Expr permits ColumnRef, Literal, BinaryExpr, NotExpr, IsNullExpr {}

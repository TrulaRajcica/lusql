package com.algebra.lusql.parser;

/** Naredba u AST-u. */
public sealed interface Statement
        permits CreateTableStmt, DropTableStmt, AlterTableAddColumnStmt,
                InsertStmt, UpdateStmt, DeleteStmt, SelectStmt, CreateIndexStmt {}

package com.algebra.lusql.analyzer;

/** Naredba potpuno vezana i provjerena prema Catalogu; executor je izvršava bez daljnjih provjera. */
public sealed interface BoundStatement
        permits BoundCreateTable, BoundDropTable, BoundAlterAddColumn,
                BoundInsert, BoundUpdate, BoundDelete, BoundSelect, BoundCreateIndex {}

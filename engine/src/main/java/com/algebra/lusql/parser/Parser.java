package com.algebra.lusql.parser;

import com.algebra.lusql.catalog.IndexKind;
import com.algebra.lusql.catalog.Type;
import com.algebra.lusql.lexer.LexException;
import com.algebra.lusql.lexer.Lexer;
import com.algebra.lusql.lexer.Token;
import com.algebra.lusql.lexer.TokenType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Parser rekurzivnim spustom; izrazi se parsiraju precedence climbingom.
 *
 * <p>Snage vezanja (od najslabije): OR=1, AND=2, NOT=3 (prefiks), IS [NOT] NULL=4 (postfiks, najviše
 * jednom), usporedbe i BETWEEN=5 (neasocijativne), primary=6. {@code x BETWEEN a AND b} se odmah prevodi u
 * {@code (x >= a) AND (x <= b)}.
 */
public final class Parser {
    private static final int BP_NONE = 0;
    private static final int BP_OR = 1;
    private static final int BP_AND = 2;
    private static final int BP_NOT = 3;
    private static final int BP_IS = 4;
    private static final int BP_CMP = 5;
    private static final int BP_PRIMARY = 6;

    /** Najveća dubina ugniježđenja izraza (zagrade i NOT). */
    public static final int MAX_EXPRESSION_DEPTH = 200;

    private final List<Token> tokens;
    private int pos;
    private int depth;

    private Parser(List<Token> tokens) {
        this.tokens = Objects.requireNonNull(tokens);
        this.pos = 0;
    }

    /** Parsira točno jedan izraz; iza njega mora biti kraj ulaza. */
    public static Expr parseExpression(String sql) {
        Parser p = new Parser(tokenize(sql));
        Expr e = p.parseExpression(BP_NONE);
        p.expect(TokenType.EOF, "end of input");
        return e;
    }

    /** Parsira točno jednu naredbu, uz opcionalni ';' na kraju. */
    public static Statement parse(String sql) {
        Parser p = new Parser(tokenize(sql));
        Statement s = p.parseStatement();
        p.accept(TokenType.SEMICOLON);
        p.expect(TokenType.EOF, "end of input");
        return s;
    }

    /** Parsira niz naredbi odvojenih s ';'; prazne naredbe se preskaču. */
    public static List<Statement> parseAll(String sql) {
        Parser p = new Parser(tokenize(sql));
        List<Statement> out = new ArrayList<>();
        while (true) {
            while (p.accept(TokenType.SEMICOLON)) {
                // prazna naredba
            }
            if (p.check(TokenType.EOF)) {
                break;
            }
            out.add(p.parseStatement());
            if (p.check(TokenType.SEMICOLON)) {
                continue;
            }
            p.expect(TokenType.EOF, ";");
            break;
        }
        return Collections.unmodifiableList(out);
    }

    // ---------------------------------------------------------------- naredbe

    private Statement parseStatement() {
        Token t = peek();
        if (t.type() == TokenType.KEYWORD) {
            switch (t.text()) {
                case "CREATE" -> {
                    advance();
                    if (checkContextual("INDEX")) {
                        advance();
                        return parseCreateIndex();
                    }
                    return parseCreateTable();
                }
                case "DROP" -> {
                    advance();
                    return parseDropTable();
                }
                case "ALTER" -> {
                    advance();
                    return parseAlterTable();
                }
                case "SELECT" -> {
                    advance();
                    return parseSelect();
                }
                case "INSERT" -> {
                    advance();
                    return parseInsert();
                }
                case "UPDATE" -> {
                    advance();
                    return parseUpdate();
                }
                case "DELETE" -> {
                    advance();
                    return parseDelete();
                }
                default -> {
                }
            }
        }
        throw error("statement");
    }

    private Statement parseSelect() {
        boolean all = false;
        List<ColumnRef> cols = new ArrayList<>();
        if (accept(TokenType.STAR)) {
            all = true;
        } else {
            if (!check(TokenType.IDENTIFIER)) {
                throw error("column name or *");
            }
            cols.add(parseColRef());
            while (accept(TokenType.COMMA)) {
                cols.add(parseColRef());
            }
        }
        expectKeyword("FROM");
        String table = parseIdent();
        String alias = parseOptionalAlias();
        List<JoinClause> joins = new ArrayList<>();
        while (checkKeyword("JOIN") || checkKeyword("INNER")) {
            if (acceptKeyword("INNER")) {
                expectKeyword("JOIN");
            } else {
                advance();
            }
            String jt = parseIdent();
            String ja = parseOptionalAlias();
            expectKeyword("ON");
            joins.add(new JoinClause(jt, ja, parseExpression(BP_NONE)));
        }
        Expr where = parseOptionalWhere();
        return new SelectStmt(all, all ? List.of() : cols, table, alias, joins, where);
    }

    private String parseOptionalAlias() {
        return check(TokenType.IDENTIFIER) ? advance().text() : null;
    }

    private ColumnRef parseColRef() {
        String first = parseIdent();
        if (accept(TokenType.DOT)) {
            return new ColumnRef(first, parseIdent());
        }
        return new ColumnRef(null, first);
    }

    private Statement parseInsert() {
        expectKeyword("INTO");
        String table = parseIdent();
        List<String> cols = new ArrayList<>();
        if (accept(TokenType.LPAREN)) {
            cols.add(parseIdent());
            while (accept(TokenType.COMMA)) {
                cols.add(parseIdent());
            }
            expect(TokenType.RPAREN, ", or )");
        }
        expectKeyword("VALUES");
        List<List<Literal>> rows = new ArrayList<>();
        rows.add(parseValueRow());
        while (accept(TokenType.COMMA)) {
            rows.add(parseValueRow());
        }
        return new InsertStmt(table, cols, rows);
    }

    private List<Literal> parseValueRow() {
        expect(TokenType.LPAREN, "(");
        List<Literal> row = new ArrayList<>();
        row.add(parseLiteral());
        while (true) {
            if (accept(TokenType.COMMA)) {
                row.add(parseLiteral());
            } else if (accept(TokenType.RPAREN)) {
                break;
            } else {
                throw error(", or )");
            }
        }
        return row;
    }

    private Statement parseUpdate() {
        String table = parseIdent();
        expectKeyword("SET");
        List<Assignment> assignments = new ArrayList<>();
        assignments.add(parseAssignment());
        while (accept(TokenType.COMMA)) {
            assignments.add(parseAssignment());
        }
        Expr where = parseOptionalWhere();
        return new UpdateStmt(table, assignments, where);
    }

    private Assignment parseAssignment() {
        String col = parseIdent();
        expect(TokenType.EQ, "=");
        return new Assignment(col, parseLiteral());
    }

    private Statement parseDelete() {
        expectKeyword("FROM");
        String table = parseIdent();
        Expr where = parseOptionalWhere();
        return new DeleteStmt(table, where);
    }

    private Expr parseOptionalWhere() {
        if (acceptKeyword("WHERE")) {
            return parseExpression(BP_NONE);
        }
        return null;
    }

    private Literal parseLiteral() {
        Token t = peek();
        switch (t.type()) {
            case INTEGER_LITERAL, STRING_LITERAL, BOOLEAN_LITERAL -> {
                return (Literal) parsePrimary();
            }
            case KEYWORD -> {
                if (t.isKeyword("NULL")) {
                    advance();
                    return Literal.NULL;
                }
                throw error("literal");
            }
            default -> throw error("literal");
        }
    }

    private Statement parseCreateTable() {
        expectKeyword("TABLE");
        String table = parseIdent();
        expect(TokenType.LPAREN, "(");
        List<ColumnDef> cols = new ArrayList<>();
        cols.add(parseColumnDef());
        while (true) {
            if (accept(TokenType.COMMA)) {
                cols.add(parseColumnDef());
            } else if (accept(TokenType.RPAREN)) {
                break;
            } else {
                throw error(", or )");
            }
        }
        return new CreateTableStmt(table, cols);
    }

    /** INDEX je već pročitan. USING je obavezan; INDEX/USING/HASH/BTREE su kontekstne riječi. */
    private Statement parseCreateIndex() {
        String name = parseIdent();
        expectKeyword("ON");
        String table = parseIdent();
        expect(TokenType.LPAREN, "(");
        String column = parseIdent();
        expect(TokenType.RPAREN, ")");
        if (!checkContextual("USING")) {
            throw error("USING");
        }
        advance();
        IndexKind kind;
        if (checkContextual("HASH")) {
            kind = IndexKind.HASH;
        } else if (checkContextual("BTREE")) {
            kind = IndexKind.BTREE;
        } else {
            throw error("HASH or BTREE");
        }
        advance();
        return new CreateIndexStmt(name, table, column, kind);
    }

    private Statement parseDropTable() {
        expectKeyword("TABLE");
        boolean ifExists = false;
        if (acceptKeyword("IF")) {
            expectKeyword("EXISTS");
            ifExists = true;
        }
        return new DropTableStmt(parseIdent(), ifExists);
    }

    private Statement parseAlterTable() {
        expectKeyword("TABLE");
        String table = parseIdent();
        expectKeyword("ADD");
        expectKeyword("COLUMN");
        return new AlterTableAddColumnStmt(table, parseColumnDef());
    }

    private ColumnDef parseColumnDef() {
        String name = parseIdent();
        Type type = parseTypeName();
        boolean nullable = true;
        if (acceptKeyword("NOT")) {
            expectKeyword("NULL");
            nullable = false;
        }
        return new ColumnDef(name, type, nullable);
    }

    private Type parseTypeName() {
        Token t = peek();
        if (t.type() != TokenType.IDENTIFIER) {
            throw error("type name");
        }
        Type type = switch (t.text().toUpperCase(Locale.ROOT)) {
            case "INTEGER" -> Type.INTEGER;
            case "BIGINT" -> Type.BIGINT;
            case "TEXT", "VARCHAR" -> Type.TEXT;
            case "BOOLEAN" -> Type.BOOLEAN;
            default -> throw new ParseException("unknown type: " + t.text(), t.line(), t.column());
        };
        advance();
        return type;
    }

    private String parseIdent() {
        return expect(TokenType.IDENTIFIER, "identifier").text();
    }

    private static List<Token> tokenize(String sql) {
        try {
            return Lexer.tokenize(sql);
        } catch (LexException e) {
            throw new ParseException(e.reason(), e.line(), e.column());
        }
    }

    // ---------------------------------------------------------------- kursor

    private Token peek() {
        return tokens.get(pos);
    }

    private Token advance() {
        Token t = tokens.get(pos);
        if (t.type() != TokenType.EOF) {
            pos++;
        }
        return t;
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private boolean checkKeyword(String keyword) {
        return peek().isKeyword(keyword);
    }

    /** Kontekstna (nerezervirana) riječ: IDENTIFIER čiji je tekst, bez obzira na veličinu slova, {@code word}. */
    private static boolean isContextual(Token t, String word) {
        return t.type() == TokenType.IDENTIFIER && t.text().toUpperCase(Locale.ROOT).equals(word);
    }

    private boolean checkContextual(String word) {
        return isContextual(peek(), word);
    }

    private boolean accept(TokenType type) {
        if (check(type)) {
            advance();
            return true;
        }
        return false;
    }

    private boolean acceptKeyword(String keyword) {
        if (checkKeyword(keyword)) {
            advance();
            return true;
        }
        return false;
    }

    private Token expect(TokenType type, String expected) {
        if (!check(type)) {
            throw error(expected);
        }
        return advance();
    }

    private Token expectKeyword(String keyword) {
        if (!checkKeyword(keyword)) {
            throw error(keyword);
        }
        return advance();
    }

    private ParseException error(String expected) {
        Token t = peek();
        return new ParseException("expected " + expected + " but found " + describe(t), t.line(), t.column());
    }

    private static String describe(Token t) {
        return switch (t.type()) {
            case EOF -> "end of input";
            case STRING_LITERAL -> "'" + t.text() + "'";
            default -> t.text();
        };
    }

    // ---------------------------------------------------------------- izrazi

    /**
     * Precedence climbing. {@code level} prati najslabiju operaciju već primijenjenu na lijevi operand,
     * čime se provode neasocijativnost usporedbi i "najviše jedan IS" iz gramatike.
     */
    private Expr parseExpression(int minBindingPower) {
        depth++;
        try {
            if (depth > MAX_EXPRESSION_DEPTH) {
                Token t = peek();
                throw new ParseException(
                        "expression nested too deeply (max " + MAX_EXPRESSION_DEPTH + ")", t.line(), t.column());
            }
            return parseExpressionBody(minBindingPower);
        } finally {
            depth--;
        }
    }

    private Expr parseExpressionBody(int minBindingPower) {
        Expr left;
        int level;
        if (acceptKeyword("NOT")) {
            left = new NotExpr(parseExpression(BP_NOT));
            level = BP_NOT;
        } else {
            left = parsePrimary();
            level = BP_PRIMARY;
        }

        while (true) {
            Token t = peek();
            BinaryOp cmp = comparisonOp(t);
            if (cmp != null) {
                if (BP_CMP < minBindingPower || level <= BP_CMP) {
                    break;
                }
                advance();
                Expr right = parsePrimary();
                left = new BinaryExpr(cmp, left, right);
                level = BP_CMP;
            } else if (isContextual(t, "BETWEEN")) {
                // x BETWEEN a AND b  ==  (x >= a) AND (x <= b); razina usporedbe, neasocijativno
                if (BP_CMP < minBindingPower || level <= BP_CMP) {
                    break;
                }
                advance();
                Expr lo = parsePrimary();
                expectKeyword("AND");
                Expr hi = parsePrimary();
                left = new BinaryExpr(BinaryOp.AND,
                        new BinaryExpr(BinaryOp.GE, left, lo),
                        new BinaryExpr(BinaryOp.LE, left, hi));
                level = BP_CMP;
            } else if (t.isKeyword("IS")) {
                if (BP_IS < minBindingPower || level <= BP_IS) {
                    break;
                }
                advance();
                boolean negated = acceptKeyword("NOT");
                expectKeyword("NULL");
                left = new IsNullExpr(left, negated);
                level = BP_IS;
            } else if (t.isKeyword("AND")) {
                if (BP_AND < minBindingPower) {
                    break;
                }
                advance();
                Expr right = parseExpression(BP_AND + 1);
                left = new BinaryExpr(BinaryOp.AND, left, right);
                level = BP_AND;
            } else if (t.isKeyword("OR")) {
                if (BP_OR < minBindingPower) {
                    break;
                }
                advance();
                Expr right = parseExpression(BP_OR + 1);
                left = new BinaryExpr(BinaryOp.OR, left, right);
                level = BP_OR;
            } else {
                break;
            }
        }
        return left;
    }

    private static BinaryOp comparisonOp(Token t) {
        return switch (t.type()) {
            case EQ -> BinaryOp.EQ;
            case NE -> BinaryOp.NE;
            case LT -> BinaryOp.LT;
            case LE -> BinaryOp.LE;
            case GT -> BinaryOp.GT;
            case GE -> BinaryOp.GE;
            default -> null;
        };
    }

    private Expr parsePrimary() {
        Token t = peek();
        switch (t.type()) {
            case INTEGER_LITERAL -> {
                advance();
                return new Literal(Long.valueOf(Long.parseLong(t.text())), Type.INTEGER);
            }
            case STRING_LITERAL -> {
                advance();
                return new Literal(t.text(), Type.TEXT);
            }
            case BOOLEAN_LITERAL -> {
                advance();
                return new Literal(Boolean.valueOf(t.text().equals("TRUE")), Type.BOOLEAN);
            }
            case IDENTIFIER -> {
                advance();
                if (accept(TokenType.DOT)) {
                    return new ColumnRef(t.text(), parseIdent());
                }
                return new ColumnRef(null, t.text());
            }
            case LPAREN -> {
                advance();
                Expr inner = parseExpression(BP_NONE);
                expect(TokenType.RPAREN, ")");
                return inner;
            }
            case KEYWORD -> {
                if (t.isKeyword("NULL")) {
                    advance();
                    return Literal.NULL;
                }
                throw error("expression");
            }
            default -> throw error("expression");
        }
    }
}

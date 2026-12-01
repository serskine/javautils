package javautils.dbase;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SelectQuery<T> {
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?");

    private enum Truth {
        TRUE, FALSE, UNKNOWN;

        Truth not() {
            return this == TRUE ? FALSE : this == FALSE ? TRUE : UNKNOWN;
        }

        Truth and(Truth other) {
            return this == FALSE || other == FALSE ? FALSE
                : this == UNKNOWN || other == UNKNOWN ? UNKNOWN : TRUE;
        }

        Truth or(Truth other) {
            return this == TRUE || other == TRUE ? TRUE
                : this == UNKNOWN || other == UNKNOWN ? UNKNOWN : FALSE;
        }
    }

    private interface Expression<T> {
        Truth evaluate(T record);
    }

    private enum Kind { IDENTIFIER, STRING, NUMBER, OPERATOR, STAR, LEFT, RIGHT, SEMICOLON, END }

    private record Token(Kind kind, String text, int position) {}

    private final String sql;
    private final Map<String, QueryField<T, ?>> fields;
    private int position;
    private Token token;

    private SelectQuery(String sql, Map<String, QueryField<T, ?>> fields) {
        this.sql = Objects.requireNonNull(sql, "sql");
        this.fields = new HashMap<>();
        Objects.requireNonNull(fields, "query fields").forEach((name, field) -> {
            String key = Objects.requireNonNull(name, "field name").toLowerCase(Locale.ROOT);
            if (this.fields.putIfAbsent(key, Objects.requireNonNull(field, "query field")) != null) {
                throw new IllegalArgumentException("Duplicate query field: " + name);
            }
        });
        advance();
    }

    static <T> Function<T, Boolean> parse(String sql, String table, Map<String, QueryField<T, ?>> fields) {
        SelectQuery<T> parser = new SelectQuery<>(sql, fields);
        parser.expectWord("SELECT");
        parser.expect(Kind.STAR);
        parser.expectWord("FROM");
        String actualTable = parser.expect(Kind.IDENTIFIER).text();
        if (!actualTable.equalsIgnoreCase(Objects.requireNonNull(table, "query table name"))) {
            throw parser.error("Unknown table: " + actualTable);
        }
        Expression<T> expression = parser.acceptWord("WHERE") ? parser.parseOr() : record -> Truth.TRUE;
        if (parser.token.kind() == Kind.SEMICOLON) {
            parser.advance();
        }
        parser.expect(Kind.END);
        return record -> expression.evaluate(record) == Truth.TRUE;
    }

    private Expression<T> parseOr() {
        Expression<T> left = parseAnd();
        while (acceptWord("OR")) {
            Expression<T> previous = left;
            Expression<T> right = parseAnd();
            left = record -> previous.evaluate(record).or(right.evaluate(record));
        }
        return left;
    }

    private Expression<T> parseAnd() {
        Expression<T> left = parseNot();
        while (acceptWord("AND")) {
            Expression<T> previous = left;
            Expression<T> right = parseNot();
            left = record -> previous.evaluate(record).and(right.evaluate(record));
        }
        return left;
    }

    private Expression<T> parseNot() {
        if (acceptWord("NOT")) {
            Expression<T> expression = parseNot();
            return record -> expression.evaluate(record).not();
        }
        if (token.kind() == Kind.LEFT) {
            advance();
            Expression<T> expression = parseOr();
            expect(Kind.RIGHT);
            return expression;
        }
        return parseComparison();
    }

    private Expression<T> parseComparison() {
        String name = expect(Kind.IDENTIFIER).text();
        QueryField<T, ?> field = fields.get(name.toLowerCase(Locale.ROOT));
        if (field == null) {
            throw error("Unknown field: " + name);
        }
        if (acceptWord("IS")) {
            boolean negated = acceptWord("NOT");
            expectWord("NULL");
            return record -> (field.value(record) == null) != negated ? Truth.TRUE : Truth.FALSE;
        }
        String operator = expect(Kind.OPERATOR).text();
        if (acceptWord("NULL")) {
            return record -> Truth.UNKNOWN;
        }
        Token literal = token;
        if (literal.kind() == Kind.STRING || literal.kind() == Kind.NUMBER
                || isWord("TRUE") || isWord("FALSE")) {
            advance();
            return comparison(field, operator, literal.text());
        }
        throw error("Expected a literal");
    }

    private <V extends Comparable<? super V>> Expression<T> comparison(
            QueryField<T, V> field, String operator, String text) {
        final V literal;
        try {
            literal = field.literal(text);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid field literal: " + text, e);
        }
        return record -> {
            V value = field.value(record);
            if (value == null) {
                return Truth.UNKNOWN;
            }
            int result = value.compareTo(literal);
            boolean match;
            switch (operator) {
                case "=": match = result == 0; break;
                case "!=":
                case "<>": match = result != 0; break;
                case "<": match = result < 0; break;
                case "<=": match = result <= 0; break;
                case ">": match = result > 0; break;
                case ">=": match = result >= 0; break;
                default: throw new IllegalStateException("Unsupported operator: " + operator);
            }
            return match ? Truth.TRUE : Truth.FALSE;
        };
    }

    private boolean isWord(String word) {
        return token.kind() == Kind.IDENTIFIER && token.text().equalsIgnoreCase(word);
    }

    private boolean acceptWord(String word) {
        if (!isWord(word)) {
            return false;
        }
        advance();
        return true;
    }

    private void expectWord(String word) {
        if (!acceptWord(word)) {
            throw error("Expected " + word);
        }
    }

    private Token expect(Kind kind) {
        if (token.kind() != kind) {
            throw error("Expected " + kind);
        }
        Token result = token;
        if (kind != Kind.END) {
            advance();
        }
        return result;
    }

    private IllegalArgumentException error(String message) {
        return new IllegalArgumentException(message + " at position " + token.position());
    }

    private void advance() {
        while (position < sql.length() && Character.isWhitespace(sql.charAt(position))) {
            position++;
        }
        int start = position;
        if (position == sql.length()) {
            token = new Token(Kind.END, "", position);
            return;
        }
        char ch = sql.charAt(position++);
        switch (ch) {
            case '*': token = new Token(Kind.STAR, "*", start); return;
            case '(': token = new Token(Kind.LEFT, "(", start); return;
            case ')': token = new Token(Kind.RIGHT, ")", start); return;
            case ';': token = new Token(Kind.SEMICOLON, ";", start); return;
            case '\'':
                StringBuilder value = new StringBuilder();
                while (position < sql.length()) {
                    char c = sql.charAt(position++);
                    if (c == '\'') {
                        if (position < sql.length() && sql.charAt(position) == '\'') {
                            position++;
                            value.append('\'');
                        } else {
                            token = new Token(Kind.STRING, value.toString(), start);
                            return;
                        }
                    } else {
                        value.append(c);
                    }
                }
                throw new IllegalArgumentException("Unterminated string at position " + start);
            case '=':
            case '<':
            case '>':
            case '!':
                if (position < sql.length() && (sql.charAt(position) == '='
                        || (ch == '<' && sql.charAt(position) == '>'))) {
                    position++;
                }
                String operator = sql.substring(start, position);
                if ("!".equals(operator)) {
                    throw new IllegalArgumentException("Invalid operator at position " + start);
                }
                token = new Token(Kind.OPERATOR, operator, start);
                return;
            default:
                if (Character.isLetter(ch) || ch == '_') {
                    while (position < sql.length() && (Character.isLetterOrDigit(sql.charAt(position))
                            || sql.charAt(position) == '_')) {
                        position++;
                    }
                    token = new Token(Kind.IDENTIFIER, sql.substring(start, position), start);
                    return;
                }
                Matcher matcher = NUMBER.matcher(sql);
                matcher.region(start, sql.length());
                if (matcher.lookingAt()) {
                    position = matcher.end();
                    token = new Token(Kind.NUMBER, matcher.group(), start);
                    return;
                }
                throw new IllegalArgumentException("Unexpected character at position " + start);
        }
    }
}

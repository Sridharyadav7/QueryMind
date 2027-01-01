package dev.querymind.gateway.sql;

import java.util.EnumSet;
import java.util.Set;

import org.apache.calcite.sql.SqlKind;

/**
 * What a query may contain. This is an allow list: anything not named here is refused, so a new
 * or forgotten database feature is blocked until someone adds it on purpose.
 */
final class AllowedSql {

    /** The building blocks of a query. */
    static final Set<SqlKind> SYNTAX = EnumSet.of(
            SqlKind.SELECT, SqlKind.JOIN, SqlKind.WITH, SqlKind.WITH_ITEM, SqlKind.ORDER_BY,
            SqlKind.UNION, SqlKind.INTERSECT, SqlKind.EXCEPT, SqlKind.VALUES, SqlKind.ROW,
            SqlKind.AS, SqlKind.DESCENDING, SqlKind.NULLS_FIRST, SqlKind.NULLS_LAST,
            SqlKind.OVER, SqlKind.WINDOW, SqlKind.FILTER, SqlKind.WITHIN_GROUP,
            SqlKind.PRECEDING, SqlKind.FOLLOWING, SqlKind.CASE, SqlKind.CAST,
            SqlKind.GROUPING_SETS, SqlKind.ROLLUP, SqlKind.CUBE,
            SqlKind.SCALAR_QUERY, SqlKind.EXISTS, SqlKind.IN, SqlKind.NOT_IN,
            SqlKind.SOME, SqlKind.ALL);

    /** Comparisons, logic and arithmetic. */
    static final Set<SqlKind> OPERATORS = EnumSet.of(
            SqlKind.AND, SqlKind.OR, SqlKind.NOT, SqlKind.EQUALS, SqlKind.NOT_EQUALS,
            SqlKind.LESS_THAN, SqlKind.LESS_THAN_OR_EQUAL,
            SqlKind.GREATER_THAN, SqlKind.GREATER_THAN_OR_EQUAL,
            SqlKind.BETWEEN, SqlKind.LIKE,
            SqlKind.IS_NULL, SqlKind.IS_NOT_NULL, SqlKind.IS_TRUE, SqlKind.IS_NOT_TRUE,
            SqlKind.IS_FALSE, SqlKind.IS_NOT_FALSE,
            SqlKind.IS_DISTINCT_FROM, SqlKind.IS_NOT_DISTINCT_FROM,
            SqlKind.PLUS, SqlKind.MINUS, SqlKind.TIMES, SqlKind.DIVIDE,
            SqlKind.PLUS_PREFIX, SqlKind.MINUS_PREFIX);

    /**
     * Functions, by upper-case name. None of them can read files, change settings, wait, or build
     * very large values. That is why REPEAT, LPAD and GENERATE_SERIES are missing.
     */
    static final Set<String> FUNCTIONS = Set.of(
            // totals
            "COUNT", "SUM", "AVG", "MIN", "MAX", "STDDEV", "STDDEV_POP", "STDDEV_SAMP",
            "VARIANCE", "VAR_POP", "VAR_SAMP", "PERCENTILE_CONT", "PERCENTILE_DISC", "GROUPING",
            // comparing rows
            "ROW_NUMBER", "RANK", "DENSE_RANK", "PERCENT_RANK", "CUME_DIST", "NTILE",
            "LAG", "LEAD", "FIRST_VALUE", "LAST_VALUE",
            // numbers
            "ABS", "ROUND", "CEIL", "FLOOR", "MOD", "POWER", "SQRT", "SIGN", "LN", "EXP",
            // missing values
            "COALESCE", "NULLIF", "GREATEST", "LEAST",
            // dates
            "DATE_TRUNC", "EXTRACT", "TO_CHAR", "CURRENT_DATE",
            // text
            "UPPER", "LOWER", "TRIM", "SUBSTRING", "CHAR_LENGTH", "POSITION", "||");

    private AllowedSql() {
    }
}

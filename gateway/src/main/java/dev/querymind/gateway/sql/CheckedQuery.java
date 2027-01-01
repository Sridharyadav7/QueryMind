package dev.querymind.gateway.sql;

import java.util.Set;

/**
 * A query that may run.
 *
 * @param sql         the SQL to run, rebuilt from what the checker understood, so the database
 *                    never receives text that the checker might have read differently
 * @param freeTextAt  result columns (the first is 0) that may hold text people typed, which can
 *                    contain private details
 */
public record CheckedQuery(String sql, Set<Integer> freeTextAt) {
}

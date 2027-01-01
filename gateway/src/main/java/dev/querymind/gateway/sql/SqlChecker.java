package dev.querymind.gateway.sql;

import dev.querymind.gateway.RefusedException;

/** Decides whether a query is safe to run for someone who sees only the given schema. */
public interface SqlChecker {

    /**
     * @return the SQL to run. It is rebuilt from what the checker understood, so the database
     *         never receives text that the checker might have read differently.
     * @throws RefusedException if the query isn't a single allowed SELECT
     */
    String check(String sql, VisibleSchema schema) throws RefusedException;
}

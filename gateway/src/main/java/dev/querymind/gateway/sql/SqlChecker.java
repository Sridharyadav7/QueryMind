package dev.querymind.gateway.sql;

import dev.querymind.gateway.RefusedException;

/** Decides whether a query is safe to run for someone who sees only the given schema. */
public interface SqlChecker {

    /** @throws RefusedException if the query isn't a single allowed SELECT */
    CheckedQuery check(String sql, VisibleSchema schema) throws RefusedException;
}

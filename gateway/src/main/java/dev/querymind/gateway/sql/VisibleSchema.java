package dev.querymind.gateway.sql;

import java.util.List;
import java.util.Map;

/**
 * The tables and columns one role may see. Anything missing from here is treated as if it
 * didn't exist, so a forbidden column and a misspelled column get the same answer.
 *
 * @param schemas schema name, then table name, then its columns in order
 */
public record VisibleSchema(Map<String, Map<String, List<Column>>> schemas) {

    /**
     * @param jdbcType a constant from {@link java.sql.Types}
     * @param freeText true if people type into this column, so it may hold private details
     */
    public record Column(String name, int jdbcType, int precision, int scale, boolean freeText) {

        public Column asFreeText() {
            return new Column(name, jdbcType, precision, scale, true);
        }
    }
}

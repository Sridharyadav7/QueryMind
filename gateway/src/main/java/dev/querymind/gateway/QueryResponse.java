package dev.querymind.gateway;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.querymind.gateway.datasource.CustomerDatabase.ResultColumn;

/**
 * The gateway's answer.
 *
 * @param status    OK, REFUSED or FAILED
 * @param reason    a fixed code for REFUSED and FAILED
 * @param sqlRun    the SQL that really ran; this becomes the evidence
 * @param truncated true if the result was cut off at the row limit
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record QueryResponse(
        UUID queryId, String status, String reason, String message,
        String sqlRun, Instant ranAt, Long durationMs,
        List<ResultColumn> columns, List<List<Object>> rows, Integer rowCount, Boolean truncated) {

    static QueryResponse problem(UUID queryId, String status, String reason, String message) {
        return new QueryResponse(queryId, status, reason, message,
                null, null, null, null, null, null, null);
    }
}

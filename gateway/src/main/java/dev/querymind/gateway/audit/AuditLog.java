package dev.querymind.gateway.audit;

import java.util.UUID;

import dev.querymind.gateway.QueryRequest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * The permanent record of every request. Rows are only ever added: the gateway's own database
 * user has no permission to change or delete them.
 */
@Component
public class AuditLog {

    private final JdbcClient db;

    public AuditLog(JdbcClient db) {
        this.db = db;
    }

    /** Written before the query runs. If this fails, the query doesn't run. */
    public void allowed(UUID queryId, QueryRequest request, String sqlToRun) {
        add(queryId, request, "ALLOWED", sqlToRun, null, null, null, null);
    }

    public void refused(UUID queryId, QueryRequest request, String reason, String message) {
        add(queryId, request, "REFUSED", null, reason, message, null, null);
    }

    public void finished(UUID queryId, QueryRequest request, int rows, long millis) {
        add(queryId, request, "FINISHED", null, null, null, rows, millis);
    }

    public void failed(UUID queryId, QueryRequest request, String reason, String message, long millis) {
        add(queryId, request, "FAILED", null, reason, message, null, millis);
    }

    private void add(UUID queryId, QueryRequest r, String event, String sqlToRun, String reason,
            String message, Integer rows, Long millis) {
        db.sql("""
                INSERT INTO audit_event (query_id, event, company_id, user_id, role, data_source_id,
                    investigation_id, sql_received, sql_run, reason, message, row_count, duration_ms)
                VALUES (:queryId, :event, :company, :user, :role, :source,
                    :investigation, :received, :run, :reason, :message, :rows, :millis)
                """)
                .param("queryId", queryId).param("event", event)
                .param("company", r.companyId()).param("user", r.userId()).param("role", r.role())
                .param("source", r.dataSourceId()).param("investigation", r.investigationId())
                // PostgreSQL can't store the zero character in text, and an attacker may send one.
                .param("received", r.sql().replace("\0", "\\0")).param("run", sqlToRun)
                .param("reason", reason).param("message", message == null ? null : message.replace("\0", "\\0"))
                .param("rows", rows).param("millis", millis)
                .update();
    }
}

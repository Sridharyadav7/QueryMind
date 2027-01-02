package dev.querymind.backend.store;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.querymind.backend.investigation.Start;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Questions, their progress and their reports. Every lookup needs the company's ID. */
@Component
public class InvestigationStore {

    public record Saved(String question, String status, String askPerson, String report) {
    }

    private final JdbcClient db;

    public InvestigationStore(JdbcClient db) {
        this.db = db;
    }

    public void create(Start s) {
        db.sql("""
                INSERT INTO investigation (id, company_id, user_id, role, data_source_id, question)
                VALUES (?, ?, ?, ?, ?, ?)
                """)
                .params(UUID.fromString(s.investigationId()), s.companyId(), s.userId(), s.role(),
                        s.dataSourceId(), s.question())
                .update();
    }

    @Transactional
    public void step(Start s, String message) {
        db.sql("INSERT INTO investigation_step (investigation_id, company_id, message) VALUES (?, ?, ?)")
                .params(UUID.fromString(s.investigationId()), s.companyId(), message).update();
        status(s, "RUNNING", null);
    }

    public void waitForAnswer(Start s, String question) {
        status(s, "WAITING_FOR_ANSWER", question);
    }

    private void status(Start s, String status, String askPerson) {
        db.sql("UPDATE investigation SET status = ?, ask_person = ? "
                        + "WHERE id = ? AND company_id = ? AND status <> 'DONE'")
                .params(status, askPerson, UUID.fromString(s.investigationId()), s.companyId()).update();
    }

    public void finish(Start s, String reportJson) {
        db.sql("UPDATE investigation SET status = 'DONE', ask_person = NULL, report = ?::jsonb, "
                        + "finished_at = now() WHERE id = ? AND company_id = ?")
                .params(reportJson, UUID.fromString(s.investigationId()), s.companyId()).update();
    }

    public Optional<Saved> find(String companyId, UUID id) {
        return db.sql("SELECT question, status, ask_person, report FROM investigation "
                        + "WHERE id = ? AND company_id = ?")
                .params(id, companyId)
                .query((row, n) -> new Saved(row.getString(1), row.getString(2), row.getString(3),
                        row.getString(4)))
                .optional();
    }

    public List<String> steps(String companyId, UUID id) {
        return db.sql("SELECT message FROM investigation_step "
                        + "WHERE investigation_id = ? AND company_id = ? ORDER BY id")
                .params(id, companyId).query(String.class).list();
    }
}

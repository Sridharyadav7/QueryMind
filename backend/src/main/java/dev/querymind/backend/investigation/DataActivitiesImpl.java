package dev.querymind.backend.investigation;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.querymind.backend.definitions.BusinessDefinitions;
import dev.querymind.backend.definitions.TableFinder;
import dev.querymind.backend.gateway.GatewayClient;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Report;
import dev.querymind.backend.messages.Messages.Table;
import dev.querymind.backend.store.EvidenceStore;
import dev.querymind.backend.store.InvestigationStore;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class DataActivitiesImpl implements DataActivities {

    /** What the AI gets to see of each result. We send as little as possible (constraint C6). */
    private static final int ROWS_FOR_AI = 50;
    private static final int TEXT_FOR_AI = 300;

    private final BusinessDefinitions definitions;
    private final GatewayClient gateway;
    private final EvidenceStore evidence;
    private final InvestigationStore investigations;
    private final JsonMapper json;

    DataActivitiesImpl(BusinessDefinitions definitions, GatewayClient gateway, EvidenceStore evidence,
            InvestigationStore investigations, JsonMapper json) {
        this.definitions = definitions;
        this.gateway = gateway;
        this.evidence = evidence;
        this.investigations = investigations;
        this.json = json;
    }

    @Override
    public Definitions definitions(Start start) {
        BusinessDefinitions.Company company = definitions.of(start.companyId());
        return new Definitions(company.currency(), company.timeZone(), company.metrics());
    }

    @Override
    public List<Table> findTables(Start start, String text, String metricTable) {
        return TableFinder.find(TableFinder.describe(start.dataSourceId(), gateway.tables(start)),
                text, metricTable);
    }

    @Override
    public Evidence query(Start start, String evidenceId, String purpose, String sql) {
        JsonNode answer = gateway.query(start, sql);
        Map<String, Object> saved = new LinkedHashMap<>();
        saved.put("id", evidenceId);
        saved.put("purpose", purpose);
        saved.put("sql", sql);
        saved.put("gatewayAnswer", answer);
        try {
            evidence.save(start.companyId(), start.investigationId(), evidenceId,
                    json.writeValueAsString(saved));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!answer.path("status").asString().equals("OK")) {
            return new Evidence(evidenceId, purpose, sql, false, answer.path("message").asString(""),
                    null, List.of(), List.of(), 0, false);
        }
        List<List<Object>> rows = new ArrayList<>();
        for (JsonNode row : answer.path("rows")) {
            if (rows.size() == ROWS_FOR_AI) {
                break;
            }
            rows.add(row.valueStream().map(DataActivitiesImpl::plain).toList());
        }
        return new Evidence(evidenceId, purpose, answer.path("sqlRun").asString(), true, null,
                answer.path("ranAt").asString(),
                answer.path("columns").valueStream().map(c -> c.path("name").asString()).toList(),
                rows, answer.path("rowCount").asInt(), answer.path("truncated").asBoolean());
    }

    /** An empty cell becomes empty text, because lists here can't hold a missing value. */
    private static Object plain(JsonNode cell) {
        if (cell.isNumber()) {
            return cell.decimalValue();
        }
        if (cell.isBoolean()) {
            return cell.booleanValue();
        }
        String text = cell.isNull() ? "" : cell.asString();
        return text.length() > TEXT_FOR_AI ? text.substring(0, TEXT_FOR_AI) + "..." : text;
    }

    @Override
    public void step(Start start, String message) {
        investigations.step(start, message);
    }

    @Override
    public void askPerson(Start start, String question) {
        investigations.waitForAnswer(start, question);
    }

    @Override
    public void finish(Start start, Report report) {
        investigations.finish(start, json.writeValueAsString(report));
    }
}

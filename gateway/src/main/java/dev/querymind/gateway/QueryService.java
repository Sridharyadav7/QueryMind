package dev.querymind.gateway;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import dev.querymind.gateway.access.AccessPolicy;
import dev.querymind.gateway.audit.AuditLog;
import dev.querymind.gateway.datasource.CustomerDatabase;
import dev.querymind.gateway.datasource.CustomerDatabase.Result;
import dev.querymind.gateway.datasource.DataSourceRegistry;
import dev.querymind.gateway.sql.CalciteSqlChecker;
import dev.querymind.gateway.sql.CheckedQuery;
import dev.querymind.gateway.sql.SqlChecker;
import dev.querymind.gateway.sql.VisibleSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** The path every query takes: find the database, check the SQL, log it, run it, log the result. */
@Service
public class QueryService {

    private static final Logger log = LoggerFactory.getLogger(QueryService.class);

    private final DataSourceRegistry dataSources;
    private final AccessPolicy policy;
    private final AuditLog audit;
    private final SqlChecker checker = new CalciteSqlChecker();

    public QueryService(DataSourceRegistry dataSources, AccessPolicy policy, AuditLog audit) {
        this.dataSources = dataSources;
        this.policy = policy;
        this.audit = audit;
    }

    public QueryResponse run(QueryRequest request) {
        UUID queryId = UUID.randomUUID();
        Instant started = Instant.now();
        try {
            CustomerDatabase database = dataSources.find(request.companyId(), request.dataSourceId())
                    .orElseThrow(QueryService::noAccess);
            Map<String, List<String>> allowed = policy.allowed(request.dataSourceId(), request.role())
                    .orElseThrow(QueryService::noAccess);
            CheckedQuery query = checker.check(request.sql(), visible(database.tables(), allowed));

            audit.allowed(queryId, request, query.sql());
            Result result = database.run(query);
            long millis = Duration.between(started, Instant.now()).toMillis();
            audit.finished(queryId, request, result.rows().size(), millis);
            return new QueryResponse(queryId, "OK", null, null, query.sql(), started, millis,
                    result.columns(), result.rows(), result.rows().size(), result.truncated());
        } catch (RefusedException e) {
            audit.refused(queryId, request, e.reason().name(), e.getMessage());
            return QueryResponse.problem(queryId, "REFUSED", e.reason().name(), e.getMessage());
        } catch (QueryFailedException e) {
            log.warn("Query {} failed: {}", queryId, e.failure(), e.getCause());
            audit.failed(queryId, request, e.failure().name(), e.getMessage(),
                    Duration.between(started, Instant.now()).toMillis());
            return QueryResponse.problem(queryId, "FAILED", e.failure().name(), e.getMessage());
        }
    }

    /** What one role may see in a database. It holds names only, no data. */
    public List<VisibleTable> tables(String companyId, String dataSourceId, String role) {
        CustomerDatabase database = dataSources.find(companyId, dataSourceId)
                .orElseThrow(QueryService::noAccess);
        Map<String, List<String>> allowed = policy.allowed(dataSourceId, role)
                .orElseThrow(QueryService::noAccess);
        List<VisibleTable> tables = new ArrayList<>();
        visible(database.tables(), allowed).schemas().forEach((schema, found) ->
                found.forEach((table, columns) -> tables.add(new VisibleTable(schema + "." + table,
                        columns.stream().map(VisibleSchema.Column::name).toList()))));
        return tables;
    }

    public record VisibleTable(String name, List<String> columns) {
    }

    private static RefusedException noAccess() {
        return new RefusedException(RefusalReason.NO_ACCESS, "No access to this data source.");
    }

    /** Keeps what the policy allows and the database really has, in the database's column order. */
    private static VisibleSchema visible(Map<String, List<VisibleSchema.Column>> tables,
            Map<String, List<String>> allowed) {
        Map<String, Map<String, List<VisibleSchema.Column>>> schemas = new LinkedHashMap<>();
        allowed.forEach((table, columns) -> {
            List<VisibleSchema.Column> seen = tables.getOrDefault(table, List.of()).stream()
                    .filter(c -> columns.contains(c.name())).toList();
            if (!seen.isEmpty()) {
                int dot = table.indexOf('.');
                schemas.computeIfAbsent(table.substring(0, dot), s -> new LinkedHashMap<>())
                        .put(table.substring(dot + 1), seen);
            }
        });
        return new VisibleSchema(schemas);
    }
}

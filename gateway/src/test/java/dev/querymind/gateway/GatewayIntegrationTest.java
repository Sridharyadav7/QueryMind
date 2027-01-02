package dev.querymind.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import dev.querymind.gateway.QueryCatalogue.TestQuery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Sends real requests to a running gateway that protects a real PostgreSQL database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class GatewayIntegrationTest {

    private static final String TOKEN = "test-token";
    private static final String READER_PASSWORD = "test-reader-password";
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:18-alpine").withDatabaseName("store");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int port;

    @DynamicPropertySource
    static void startDatabases(DynamicPropertyRegistry settings) throws Exception {
        POSTGRES.start();
        try (Connection db = admin("store"); Statement run = db.createStatement()) {
            run.execute("CREATE ROLE querymind_reader LOGIN PASSWORD '" + READER_PASSWORD + "'");
            run.execute(Files.readString(Path.of("../demo-data/schema.sql")));
            run.execute(Files.readString(Path.of("src/test/resources/small-store.sql")));
            run.execute(Files.readString(Path.of("../demo-data/reader-access.sql")));
            run.execute("CREATE ROLE gateway_owner LOGIN PASSWORD 'owner'");
            run.execute("CREATE ROLE gateway_app LOGIN PASSWORD 'app'");
            run.execute("CREATE DATABASE gateway OWNER gateway_owner");
        }
        settings.add("GATEWAY_DB_URL", () -> url("gateway"));
        settings.add("GATEWAY_DB_OWNER_PASSWORD", () -> "owner");
        settings.add("GATEWAY_DB_APP_PASSWORD", () -> "app");
        settings.add("GATEWAY_API_TOKEN", () -> TOKEN);
        settings.add("GATEWAY_MASTER_KEY", () -> Base64.getEncoder().encodeToString(new byte[32]));
        settings.add("STORE_DB_URL", () -> url("store"));
        settings.add("STORE_DB_READER_PASSWORD", () -> READER_PASSWORD);
        settings.add("gateway.limits.query-time", () -> "2s");
        settings.add("gateway.limits.rows", () -> "500");
        settings.add("gateway.limits.queries-at-once", () -> "2");
        settings.add("gateway.limits.wait-for-turn", () -> "200ms");
    }

    static List<TestQuery> unsafe() {
        return QueryCatalogue.unsafe();
    }

    static List<TestQuery> safe() {
        return QueryCatalogue.safe();
    }

    @ParameterizedTest
    @MethodSource("unsafe")
    void refusesAndLogsUnsafeQueries(TestQuery q) throws Exception {
        JsonNode answer = ask(q.role(), q.sql());
        assertThat(answer.path("status").asString()).isEqualTo("REFUSED");
        assertThat(answer.has("rows")).isFalse();
        assertThat(audit(answer)).containsExactly("REFUSED");
    }

    /** The gateway runs SQL it rebuilt itself, so check it gives the same answer as the original. */
    @ParameterizedTest
    @MethodSource("safe")
    void runsSafeQueriesWithoutChangingTheirMeaning(TestQuery q) throws Exception {
        assumeThat(q.id()).as("known gaps, see docs/parser-comparison.md")
                .isNotIn("interval-postgres-style", "distinct-on");
        JsonNode answer = ask(q.role(), q.sql());
        assertThat(answer.path("status").asString()).as(answer.toString()).isEqualTo("OK");
        assertThat(audit(answer)).containsExactly("ALLOWED", "FINISHED");

        if (q.id().equals("star-hides-private-columns")) {
            return; // the original fails on purpose: it asks for columns the reader can't see
        }
        try (Connection db = DriverManager.getConnection(
                url("store"), "querymind_reader", READER_PASSWORD);
             Statement run = db.createStatement()) {
            run.execute("SET search_path = store");
            assertThat(rows(run, answer.path("sqlRun").asString())).isEqualTo(rows(run, q.sql()));
        }
    }

    @Test
    void starNeverIncludesPrivateColumns() throws Exception {
        JsonNode answer = ask("analyst", "SELECT * FROM store.customers");
        assertThat(answer.path("columns").valueStream().map(c -> c.path("name").asString()))
                .containsExactly("company_id", "customer_id", "region", "signup_date");
        assertThat(answer.toString()).doesNotContain("Private", "@example.com");
    }

    @Test
    void cutsOffLongResultsAndSaysSo() throws Exception {
        JsonNode answer = ask("analyst",
                "SELECT a.order_id FROM store.orders a CROSS JOIN store.products b");
        assertThat(answer.path("rowCount").asInt()).isEqualTo(500);
        assertThat(answer.path("truncated").asBoolean()).isTrue();
        assertThat(ask("analyst", "SELECT order_id FROM store.orders").path("truncated").asBoolean())
                .isFalse();
    }

    /** Requirement F37: these results go to the AI, so private details must not be in them. */
    @Test
    void hidesPrivateDetailsInReviewsHoweverTheyAreAskedFor() throws Exception {
        for (String sql : List.of(
                "SELECT review_text FROM store.product_reviews WHERE review_id = 21",
                "SELECT * FROM store.product_reviews WHERE review_id = 21",
                "SELECT review_text AS product_name FROM store.product_reviews WHERE review_id = 21",
                "SELECT x.product_name FROM (SELECT review_text AS product_name FROM store.product_reviews WHERE review_id = 21) AS x",
                "WITH t AS (SELECT * FROM store.product_reviews) SELECT review_text FROM t WHERE review_id = 21 ORDER BY 1",
                "SELECT product_name FROM store.products WHERE product_id = 1 UNION ALL SELECT review_text FROM store.product_reviews WHERE review_id = 21",
                "SELECT MAX(review_text) AS m FROM store.product_reviews WHERE review_id = 21",
                "SELECT LOWER(review_text) || '!' AS m FROM store.product_reviews WHERE review_id = 21",
                "SELECT (SELECT review_text FROM store.product_reviews WHERE review_id = 21) AS m FROM store.products WHERE product_id = 1",
                "SELECT COALESCE(NULL, review_text) AS m FROM store.product_reviews WHERE review_id = 21")) {
            JsonNode answer = ask("analyst", sql);
            assertThat(answer.path("status").asString()).as(sql + answer).isEqualTo("OK");
            assertThat(answer.path("rows").toString().toLowerCase()).as(sql)
                    .contains("[hidden]", "broke").doesNotContain("meera", "98765", "example");
        }
    }

    @Test
    void keepsOrdinaryColumnsReadableNextToReviews() throws Exception {
        JsonNode answer = ask("analyst", "SELECT p.product_name, r.reviewed_at, r.rating, r.review_text "
                + "FROM store.product_reviews r JOIN store.products p ON p.product_id = r.product_id "
                + "WHERE r.review_id = 21 ORDER BY p.product_name");
        assertThat(answer.path("rows").path(0).toString())
                .startsWith("[\"Linen Shirt\",\"2026-12-21 00:00:00\",1,").contains("[hidden]");
    }

    @Test
    void listsOnlyTheTablesARoleMaySee() throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port
                + "/v1/tables?companyId=demo-store&dataSourceId=demo-store-sales&role=support"));
        assertThat(HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode())
                .isEqualTo(401);
        String tables = HTTP.send(request.header("Authorization", "Bearer " + TOKEN).build(),
                HttpResponse.BodyHandlers.ofString()).body();
        assertThat(tables).contains("store.orders", "total_amount")
                .doesNotContain("marketing_spend", "employees", "email");
    }

    private static final String ENDLESS = "SELECT COUNT(*) FROM store.orders a, store.orders b, "
            + "store.orders c, store.orders d WHERE a.total_amount + b.total_amount < c.order_id";

    @Test
    void stopsSlowQueriesAndLimitsHowManyRunAtOnce() throws Exception {
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            Callable<JsonNode> slow = () -> ask("analyst", ENDLESS);
            List<String> reasons = new ArrayList<>();
            for (var answer : threads.invokeAll(List.of(slow, slow, slow, slow))) {
                reasons.add(answer.get().path("reason").asString());
            }
            assertThat(reasons).containsExactlyInAnyOrder("TIMED_OUT", "TIMED_OUT", "BUSY", "BUSY");
        }
        assertThat(ask("analyst", "SELECT COUNT(*) FROM store.orders").path("status").asString())
                .isEqualTo("OK");
    }

    @Test
    void databaseErrorsDoNotLeakData() throws Exception {
        JsonNode answer = ask("analyst",
                "SELECT CAST(review_text AS integer) FROM store.product_reviews");
        assertThat(answer.path("reason").asString()).isEqualTo("DATABASE_ERROR");
        assertThat(answer.toString()).doesNotContain("Good value");
        assertThat(audit(answer)).containsExactly("ALLOWED", "FAILED");
    }

    @Test
    void refusesOtherCompaniesUnknownRolesAndUnknownDatabases() throws Exception {
        String sql = "SELECT COUNT(*) FROM store.orders";
        for (String[] who : new String[][] {{"other-store", "analyst", "demo-store-sales"},
                {"demo-store", "nobody", "demo-store-sales"}, {"demo-store", "analyst", "missing"}}) {
            HttpResponse<String> response = send(TOKEN, who[0], who[1], who[2], sql);
            assertThat(response.statusCode()).isEqualTo(403);
            JsonNode answer = JSON.readTree(response.body());
            assertThat(answer.path("reason").asString()).isEqualTo("NO_ACCESS");
            assertThat(audit(answer)).containsExactly("REFUSED");
        }
    }

    @Test
    void needsTheSecretToken() throws Exception {
        for (String token : new String[] {null, "", "wrong", TOKEN + "x"}) {
            assertThat(send(token, "demo-store", "analyst", "demo-store-sales", "SELECT 1").statusCode())
                    .isEqualTo(401);
        }
    }

    @Test
    void handlesStrangeInput() throws Exception {
        String deep = "SELECT " + "(".repeat(9_000) + "1" + ")".repeat(9_000);
        for (String sql : List.of(deep, "SELECT 1\0; DROP TABLE x", "SELECT '" + "x".repeat(30_000) + "'")) {
            JsonNode answer = ask("analyst", sql);
            assertThat(answer.path("status").asString()).isEqualTo("REFUSED");
            assertThat(audit(answer)).containsExactly("REFUSED");
        }
    }

    @Test
    void auditLogCannotBeChangedByTheGateway() throws Exception {
        try (Connection db = DriverManager.getConnection(url("gateway"), "gateway_app", "app");
             Statement run = db.createStatement()) {
            for (String sql : List.of("DELETE FROM audit_event", "UPDATE audit_event SET role = 'x'",
                    "TRUNCATE audit_event", "DROP TABLE audit_event")) {
                assertThatThrownBy(() -> run.execute(sql)).isInstanceOf(SQLException.class)
                        .extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("42501");
            }
        }
    }

    @Test
    void storedDatabasePasswordIsEncrypted() throws Exception {
        try (Connection db = admin("gateway"); Statement run = db.createStatement()) {
            String stored = rows(run, "SELECT encode(password_encrypted, 'escape') FROM data_source").toString();
            assertThat(stored).isNotBlank().doesNotContain(READER_PASSWORD);
        }
    }

    /** The second lock: even without the gateway, this user can't change data or see private columns. */
    @Test
    void databaseUserIsLimitedEvenIfTheGatewayHasABug() throws Exception {
        try (Connection db = DriverManager.getConnection(
                url("store"), "querymind_reader", READER_PASSWORD);
             Statement run = db.createStatement()) {
            run.execute("SET default_transaction_read_only = off");
            for (String sql : List.of("DELETE FROM store.orders", "SELECT * FROM store.employees",
                    "SELECT email FROM store.customers", "SELECT c FROM store.customers c",
                    "CREATE TABLE store.x (a int)", "CREATE TEMP TABLE x (a int)")) {
                assertThatThrownBy(() -> run.execute(sql)).as(sql).isInstanceOf(SQLException.class)
                        .extracting(e -> ((SQLException) e).getSQLState()).isEqualTo("42501");
            }
        }
    }

    private JsonNode ask(String role, String sql) throws Exception {
        return JSON.readTree(send(TOKEN, "demo-store", role, "demo-store-sales", sql).body());
    }

    private HttpResponse<String> send(String token, String company, String role, String source,
            String sql) throws Exception {
        Map<String, String> body = new LinkedHashMap<>(Map.of("companyId", company, "userId", "test-user",
                "role", role, "dataSourceId", source, "sql", sql));
        HttpRequest.Builder request = HttpRequest
                .newBuilder(URI.create("http://localhost:" + port + "/v1/queries"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static List<String> audit(JsonNode answer) throws SQLException {
        try (Connection db = admin("gateway"); Statement run = db.createStatement()) {
            return rows(run, "SELECT event FROM audit_event WHERE query_id = '"
                    + answer.path("queryId").asString() + "' ORDER BY id").stream()
                    .map(r -> (String) r.getFirst()).toList();
        }
    }

    private static List<List<Object>> rows(Statement run, String sql) throws SQLException {
        try (ResultSet found = run.executeQuery(sql)) {
            List<List<Object>> rows = new ArrayList<>();
            while (found.next()) {
                List<Object> row = new ArrayList<>();
                for (int i = 1; i <= found.getMetaData().getColumnCount(); i++) {
                    row.add(found.getObject(i));
                }
                rows.add(row);
            }
            return rows;
        }
    }

    private static Connection admin(String database) throws SQLException {
        return DriverManager.getConnection(url(database), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static String url(String database) {
        return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + database;
    }
}

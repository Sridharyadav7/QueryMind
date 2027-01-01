package dev.querymind.gateway.datasource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import dev.querymind.gateway.GatewayProperties.Limits;
import dev.querymind.gateway.QueryFailedException;
import dev.querymind.gateway.QueryFailedException.Failure;
import dev.querymind.gateway.privacy.PrivateDetails;
import dev.querymind.gateway.sql.CheckedQuery;
import dev.querymind.gateway.sql.VisibleSchema;
import org.postgresql.util.PSQLState;

/** One customer's database. Every query here is read-only and limited in time, rows and size. */
public final class CustomerDatabase implements AutoCloseable {

    public record ResultColumn(String name, String type) {
    }

    /** @param truncated true if there were more rows than the limit */
    public record Result(List<ResultColumn> columns, List<List<Object>> rows, boolean truncated) {
    }

    private static final long SCHEMA_REFRESH_NANOS = Duration.ofMinutes(5).toNanos();
    private static final int ROWS_PER_FETCH = 500;

    private final HikariDataSource pool;
    private final Semaphore turns;
    private final Limits limits;
    private final Set<String> freeTextColumns;
    private volatile Map<String, List<VisibleSchema.Column>> tables;
    private volatile long tablesReadAt;

    /** @param freeTextColumns columns people type into, as schema.table.column */
    public CustomerDatabase(String id, String url, String username, String password, Limits limits,
            Set<String> freeTextColumns) {
        this.limits = limits;
        this.freeTextColumns = freeTextColumns;
        this.turns = new Semaphore(limits.queriesAtOnce(), true);
        HikariConfig config = new HikariConfig();
        config.setPoolName("customer-" + id);
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        config.setReadOnly(true);
        config.setAutoCommit(false);
        // One extra connection, so reading the list of tables never waits behind slow queries.
        config.setMaximumPoolSize(limits.queriesAtOnce() + 1);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(5_000);
        config.setInitializationFailTimeout(-1); // start even if the customer's database is down
        config.addDataSourceProperty("ApplicationName", "querymind-gateway");
        config.addDataSourceProperty("options",
                "-c default_transaction_read_only=on -c search_path=pg_catalog");
        config.addDataSourceProperty("connectTimeout", "5");
        // If the network hangs, give up shortly after the database itself should have stopped.
        config.addDataSourceProperty("socketTimeout",
                String.valueOf(limits.queryTime().toSeconds() + 10));
        // Stops one enormous value from filling the gateway's memory.
        config.addDataSourceProperty("maxResultBuffer", limits.resultMegabytes() + "M");
        this.pool = new HikariDataSource(config);
    }

    /** Every table and column the read-only user can reach, by "schema.table". */
    public Map<String, List<VisibleSchema.Column>> tables() {
        Map<String, List<VisibleSchema.Column>> known = tables;
        if (known == null || System.nanoTime() - tablesReadAt > SCHEMA_REFRESH_NANOS) {
            known = readTables();
            tables = known;
            tablesReadAt = System.nanoTime();
        }
        return known;
    }

    private Map<String, List<VisibleSchema.Column>> readTables() {
        Map<String, List<VisibleSchema.Column>> found = new LinkedHashMap<>();
        Set<String> notFound = new HashSet<>(freeTextColumns);
        try (Connection db = pool.getConnection();
             ResultSet row = db.getMetaData().getColumns(null, null, "%", "%")) {
            while (row.next()) {
                String schema = row.getString("TABLE_SCHEM");
                if (schema.equals("pg_catalog") || schema.equals("information_schema")) {
                    continue;
                }
                String table = schema + "." + row.getString("TABLE_NAME");
                String column = row.getString("COLUMN_NAME");
                found.computeIfAbsent(table, t -> new ArrayList<>())
                        .add(new VisibleSchema.Column(column, row.getInt("DATA_TYPE"),
                                row.getInt("COLUMN_SIZE"), row.getInt("DECIMAL_DIGITS"),
                                notFound.remove(table + "." + column)));
            }
            db.rollback();
            if (!notFound.isEmpty()) {
                // A misspelled name here would let private details through, so stop instead.
                throw new QueryFailedException(Failure.DATABASE_ERROR,
                        "The gateway's settings name a text column that this database doesn't have.");
            }
            return found;
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    /** Runs SQL that the checker has already approved and rebuilt. */
    public Result run(CheckedQuery query) {
        long deadline = System.nanoTime() + limits.queryTime().toNanos();
        takeTurn();
        try (Connection db = pool.getConnection()) {
            try {
                return runInTransaction(db, query, deadline);
            } finally {
                db.rollback();
            }
        } catch (SQLException e) {
            throw failure(e);
        } finally {
            turns.release();
        }
    }

    private void takeTurn() {
        try {
            if (!turns.tryAcquire(limits.waitForTurn().toMillis(), TimeUnit.MILLISECONDS)) {
                throw new QueryFailedException(Failure.BUSY,
                        "This database is already running " + limits.queriesAtOnce()
                                + " queries. Try again shortly.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new QueryFailedException(Failure.BUSY, "The gateway is stopping.");
        }
    }

    private Result runInTransaction(Connection db, CheckedQuery checked, long deadline) throws SQLException {
        long left = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (left <= 0) {
            throw timedOut();
        }
        try (Statement setting = db.createStatement()) {
            setting.execute("SET LOCAL statement_timeout = " + left);
        }
        try (PreparedStatement query = db.prepareStatement(checked.sql())) {
            query.setEscapeProcessing(false);
            query.setFetchSize(ROWS_PER_FETCH); // read in pages instead of all at once
            query.setMaxRows(limits.rows() + 1); // one more, to know whether anything was cut off
            try (ResultSet found = query.executeQuery()) {
                return read(found, checked.freeTextAt(), deadline);
            }
        }
    }

    private Result read(ResultSet found, Set<Integer> freeTextAt, long deadline) throws SQLException {
        ResultSetMetaData meta = found.getMetaData();
        List<ResultColumn> columns = new ArrayList<>();
        for (int i = 1; i <= meta.getColumnCount(); i++) {
            columns.add(new ResultColumn(meta.getColumnLabel(i), meta.getColumnTypeName(i)));
        }
        boolean[] hide = new boolean[columns.size()];
        for (int at : freeTextAt) {
            hide[at] = switch (meta.getColumnType(at + 1)) {
                case Types.DATE, Types.TIME, Types.TIMESTAMP, Types.TIME_WITH_TIMEZONE,
                     Types.TIMESTAMP_WITH_TIMEZONE -> false; // can't hold text
                default -> true;
            };
        }
        long bytesLeft = limits.resultMegabytes() * 1_000_000L;
        List<List<Object>> rows = new ArrayList<>();
        while (found.next()) {
            if (System.nanoTime() > deadline) {
                throw timedOut();
            }
            if (rows.size() == limits.rows()) {
                return new Result(columns, rows, true);
            }
            List<Object> row = new ArrayList<>(columns.size());
            for (int i = 1; i <= columns.size(); i++) {
                Object value = plain(found, i);
                bytesLeft -= value instanceof String text ? 2L * text.length() : 16;
                row.add(hide[i - 1] && value instanceof String text ? PrivateDetails.hide(text) : value);
            }
            if (bytesLeft < 0) {
                throw new QueryFailedException(Failure.TOO_LARGE, "The result is larger than "
                        + limits.resultMegabytes() + " MB. Ask for fewer columns or a summary.");
            }
            rows.add(row);
        }
        return new Result(columns, rows, false);
    }

    /** Numbers and true/false stay as they are; dates and everything else become text. */
    private static Object plain(ResultSet found, int column) throws SQLException {
        Object value = found.getObject(column);
        return switch (value) {
            case null -> null;
            case Double d when !Double.isFinite(d) -> d.toString();
            case Float f when !Float.isFinite(f) -> f.toString();
            case Number n -> n;
            case Boolean b -> b;
            default -> found.getString(column);
        };
    }

    private QueryFailedException timedOut() {
        return new QueryFailedException(Failure.TIMED_OUT, "The query took longer than "
                + limits.queryTime().toSeconds() + " seconds and was stopped.");
    }

    /** Database messages can quote private values, so callers only get the error code. */
    private QueryFailedException failure(SQLException e) {
        String code = e.getSQLState() == null ? "" : e.getSQLState();
        QueryFailedException failure;
        if (code.equals(PSQLState.QUERY_CANCELED.getState())) {
            failure = timedOut();
        } else if (code.startsWith("08") || code.startsWith("28") || code.startsWith("57P")
                || code.equals("53300") || code.isEmpty()) {
            failure = new QueryFailedException(Failure.DATABASE_DOWN, "The database can't be reached.");
        } else {
            failure = new QueryFailedException(Failure.DATABASE_ERROR,
                    "The database couldn't run this query (error code " + code + ").");
        }
        failure.initCause(e);
        return failure;
    }

    @Override
    public void close() {
        pool.close();
    }
}

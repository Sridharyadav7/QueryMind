package dev.querymind.gateway.comparison;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import dev.querymind.gateway.RefusalReason;
import dev.querymind.gateway.RefusedException;
import dev.querymind.gateway.sql.CheckedQuery;
import dev.querymind.gateway.sql.SqlChecker;
import dev.querymind.gateway.sql.VisibleSchema;
import net.sf.jsqlparser.JSQLParserException;
import net.sf.jsqlparser.expression.Alias;
import net.sf.jsqlparser.expression.AnalyticExpression;
import net.sf.jsqlparser.expression.Function;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import net.sf.jsqlparser.schema.Column;
import net.sf.jsqlparser.statement.Statement;
import net.sf.jsqlparser.statement.Statements;
import net.sf.jsqlparser.statement.select.Select;
import net.sf.jsqlparser.util.TablesNamesFinder;

/**
 * The same rules built on JSqlParser, as far as a day's work would take them. JSqlParser reads SQL
 * but doesn't match names to a schema, so the name checks here are ours. Only used to compare.
 */
final class JSqlParserChecker implements SqlChecker {

    private static final Set<String> FUNCTIONS = Set.of("count", "sum", "avg", "min", "max", "round",
            "abs", "coalesce", "nullif", "date_trunc", "to_char", "row_number", "rank", "lag", "lead",
            "percentile_cont", "upper", "lower", "trim", "substring");

    @Override
    public CheckedQuery check(String sql, VisibleSchema schema) {
        Statements statements;
        try {
            statements = CCJSqlParserUtil.parseStatements(sql);
        } catch (JSQLParserException | RuntimeException e) {
            throw refused(RefusalReason.NOT_A_SINGLE_SELECT, "can't read");
        }
        if (statements == null || statements.size() != 1
                || !(statements.get(0) instanceof Select select)) {
            throw refused(RefusalReason.NOT_A_SINGLE_SELECT, "not one SELECT");
        }
        Map<String, List<VisibleSchema.Column>> visible = schema.schemas().get("store");
        Names names = new Names();
        Set<String> tables = names.getTables((Statement) select);
        Set<String> columns = new HashSet<>(names.aliases);
        for (String table : tables) {
            String plain = plain(table).replaceFirst("^store\\.", "");
            if (!visible.containsKey(plain)) {
                throw refused(RefusalReason.NOT_ALLOWED_OR_UNKNOWN, "table " + table);
            }
            visible.get(plain).forEach(c -> columns.add(c.name()));
        }
        for (String column : names.columns) {
            if (!columns.contains(column)) {
                throw refused(RefusalReason.NOT_ALLOWED_OR_UNKNOWN, "column " + column);
            }
        }
        for (String function : names.functions) {
            if (!FUNCTIONS.contains(function)) {
                throw refused(RefusalReason.NOT_ALLOWED_OR_UNKNOWN, "function " + function);
            }
        }
        return new CheckedQuery(select.toString(), Set.of());
    }

    private static String plain(String name) {
        return name.replace("\"", "").toLowerCase(Locale.ROOT);
    }

    private static RefusedException refused(RefusalReason reason, String message) {
        return new RefusedException(reason, message);
    }

    /** Collects every table, column, function and alias in the query, ignoring where each belongs. */
    private static final class Names extends TablesNamesFinder<Void> {
        final Set<String> columns = new HashSet<>();
        final Set<String> functions = new HashSet<>();
        final Set<String> aliases = new HashSet<>();

        @Override
        public <S> Void visit(Column column, S context) {
            columns.add(plain(column.getColumnName()));
            return super.visit(column, context);
        }

        @Override
        public <S> Void visit(Function function, S context) {
            functions.add(plain(function.getName()));
            return super.visit(function, context);
        }

        @Override
        public <S> Void visit(AnalyticExpression function, S context) {
            functions.add(plain(function.getName()));
            return super.visit(function, context);
        }

        @Override
        public <S> Void visit(net.sf.jsqlparser.statement.select.SelectItem<?> item, S context) {
            Alias alias = item.getAlias();
            if (alias != null) {
                aliases.add(plain(alias.getName()));
            }
            return super.visit(item, context);
        }
    }
}

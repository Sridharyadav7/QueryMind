package dev.querymind.gateway.sql;

import static org.apache.calcite.sql.type.OperandTypes.family;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import dev.querymind.gateway.RefusalReason;
import dev.querymind.gateway.RefusedException;
import org.apache.calcite.avatica.util.Casing;
import org.apache.calcite.avatica.util.Quoting;
import org.apache.calcite.config.CalciteConnectionConfigImpl;
import org.apache.calcite.config.CalciteConnectionProperty;
import org.apache.calcite.jdbc.CalciteSchema;
import org.apache.calcite.jdbc.JavaTypeFactoryImpl;
import org.apache.calcite.prepare.CalciteCatalogReader;
import org.apache.calcite.rel.type.RelDataType;
import org.apache.calcite.rel.type.RelDataTypeFactory;
import org.apache.calcite.runtime.CalciteContextException;
import org.apache.calcite.schema.impl.AbstractSchema;
import org.apache.calcite.schema.impl.AbstractTable;
import org.apache.calcite.sql.SqlBasicFunction;
import org.apache.calcite.sql.SqlCall;
import org.apache.calcite.sql.SqlDataTypeSpec;
import org.apache.calcite.sql.SqlDynamicParam;
import org.apache.calcite.sql.SqlFunction;
import org.apache.calcite.sql.SqlFunctionCategory;
import org.apache.calcite.sql.SqlIdentifier;
import org.apache.calcite.sql.SqlIntervalQualifier;
import org.apache.calcite.sql.SqlJoin;
import org.apache.calcite.sql.SqlKind;
import org.apache.calcite.sql.SqlNode;
import org.apache.calcite.sql.SqlNodeList;
import org.apache.calcite.sql.SqlOperator;
import org.apache.calcite.sql.SqlOperatorTable;
import org.apache.calcite.sql.SqlSelect;
import org.apache.calcite.sql.SqlSyntax;
import org.apache.calcite.sql.SqlWithItem;
import org.apache.calcite.sql.dialect.PostgresqlSqlDialect;
import org.apache.calcite.sql.fun.SqlLibraryOperators;
import org.apache.calcite.sql.fun.SqlStdOperatorTable;
import org.apache.calcite.sql.parser.SqlParseException;
import org.apache.calcite.sql.parser.SqlParser;
import org.apache.calcite.sql.parser.babel.SqlBabelParserImpl;
import org.apache.calcite.sql.type.ReturnTypes;
import org.apache.calcite.sql.type.SqlTypeFamily;
import org.apache.calcite.sql.type.SqlTypeName;
import org.apache.calcite.sql.util.SqlBasicVisitor;
import org.apache.calcite.sql.util.SqlOperatorTables;
import org.apache.calcite.sql.util.SqlShuttle;
import org.apache.calcite.sql.validate.SqlConformance;
import org.apache.calcite.sql.validate.SqlConformanceEnum;
import org.apache.calcite.sql.validate.SqlDelegatingConformance;
import org.apache.calcite.sql.validate.SqlNameMatcher;
import org.apache.calcite.sql.validate.SqlNameMatchers;
import org.apache.calcite.sql.validate.SqlValidator;
import org.apache.calcite.sql.validate.SqlValidatorScope;
import org.apache.calcite.sql.validate.SqlValidatorUtil;
import org.apache.calcite.sql.validate.implicit.TypeCoercionImpl;

/**
 * Checks SQL with Apache Calcite, in four steps:
 * <ol>
 *   <li>Read the text into a tree. Text that isn't exactly one SELECT stops here.</li>
 *   <li>Match every name against a catalogue holding only what this role may see.</li>
 *   <li>Walk the tree and refuse anything that isn't on the allow list.</li>
 *   <li>Write fresh SQL from the tree, and check that SQL again.</li>
 * </ol>
 */
public final class CalciteSqlChecker implements SqlChecker {

    static final int MAX_LENGTH = 20_000;

    /** DATE_TRUNC('month', some_date), which Calcite doesn't know in PostgreSQL's form. */
    private static final SqlFunction DATE_TRUNC = SqlBasicFunction.create("DATE_TRUNC",
            ReturnTypes.explicit(SqlTypeName.TIMESTAMP),
            family(SqlTypeFamily.CHARACTER, SqlTypeFamily.DATETIME));

    private static final SqlFunction TO_CHAR = SqlBasicFunction.create("TO_CHAR",
            ReturnTypes.VARCHAR_NULLABLE,
            family(SqlTypeFamily.ANY, SqlTypeFamily.CHARACTER));

    private static final SqlOperatorTable OPERATORS = ignoringCase(SqlOperatorTables.chain(
            SqlOperatorTables.of(DATE_TRUNC, TO_CHAR, SqlLibraryOperators.INFIX_CAST,
                    SqlLibraryOperators.ILIKE, SqlLibraryOperators.NOT_ILIKE),
            SqlStdOperatorTable.instance()));

    /** PostgreSQL's rules for GROUP BY and ORDER BY. */
    private static final SqlConformance CONFORMANCE =
            new SqlDelegatingConformance(SqlConformanceEnum.DEFAULT) {
                @Override
                public boolean isGroupByAlias() {
                    return true;
                }

                @Override
                public boolean isGroupByOrdinal() {
                    return true;
                }

                @Override
                public boolean isBangEqualAllowed() {
                    return true;
                }

                @Override
                public boolean isPercentRemainderAllowed() {
                    return true;
                }
            };

    /** PostgreSQL rules: names are lower-cased unless they are in double quotes. */
    private static final SqlParser.Config PARSER = SqlParser.config()
            .withParserFactory(SqlBabelParserImpl.FACTORY)
            .withConformance(CONFORMANCE)
            .withQuoting(Quoting.DOUBLE_QUOTE)
            .withUnquotedCasing(Casing.TO_LOWER)
            .withQuotedCasing(Casing.UNCHANGED)
            .withCaseSensitive(true);

    private static final CalciteConnectionConfigImpl CATALOGUE = new CalciteConnectionConfigImpl(
            new Properties()).set(CalciteConnectionProperty.CASE_SENSITIVE, "true");

    private static final PostgresqlSqlDialect DIALECT =
            new PostgresqlSqlDialect(PostgresqlSqlDialect.DEFAULT_CONTEXT) {
                /** Plain PostgreSQL text, without Calcite's character set prefixes or escapes. */
                @Override
                public void quoteStringLiteral(StringBuilder out, String charset, String value) {
                    out.append('\'').append(value.replace("'", "''")).append('\'');
                }
            };

    @Override
    public CheckedQuery check(String sql, VisibleSchema schema) {
        if (sql.length() > MAX_LENGTH) {
            throw new RefusedException(RefusalReason.UNSUPPORTED_SQL,
                    "The query is longer than " + MAX_LENGTH + " characters.");
        }
        try {
            CheckedQuery rebuilt = checkOnce(sql, schema);
            // What we send must itself pass, and must mean the same thing to us.
            if (!checkOnce(rebuilt.sql(), schema).equals(rebuilt)) {
                throw new RefusedException(RefusalReason.UNSUPPORTED_SQL,
                        "The query can't be rewritten safely. Try writing it more simply.");
            }
            return rebuilt;
        } catch (StackOverflowError tooDeep) {
            throw new RefusedException(RefusalReason.UNSUPPORTED_SQL,
                    "The query is nested too deeply.");
        }
    }

    private static CheckedQuery checkOnce(String sql, VisibleSchema schema) {
        SqlNode query = parse(sql);
        SqlValidator validator = validator(schema);
        SqlNode checked = matchNames(query, validator);
        checked.accept(new AllowListVisitor());
        String rebuilt = checked.toSqlString(c -> c.withDialect(DIALECT)
                .withQuoteAllIdentifiers(true)
                .withAlwaysUseParentheses(false)
                .withClauseStartsLine(false)
                .withLineFolding(org.apache.calcite.sql.SqlWriterConfig.LineFolding.WIDE)
                .withIndentation(0)).getSql().replace("\r\n", "\n");
        return new CheckedQuery(rebuilt, freeTextAt(checked, validator, schema));
    }

    /**
     * Finds the result columns that may hold text people typed. If the query touches such text
     * anywhere, every result column counts, except one that is plainly a different table column.
     */
    private static Set<Integer> freeTextAt(SqlNode checked, SqlValidator validator,
            VisibleSchema schema) {
        Set<List<String>> freeText = new HashSet<>();
        schema.schemas().forEach((name, tables) -> tables.forEach((table, columns) -> columns.stream()
                .filter(VisibleSchema.Column::freeText)
                .forEach(c -> freeText.add(List.of(name, table, c.name())))));
        Set<String> names = freeText.stream().map(List::getLast).collect(Collectors.toSet());
        boolean[] touched = {false};
        checked.accept(new SqlBasicVisitor<Void>() {
            @Override
            public Void visit(SqlIdentifier id) {
                touched[0] |= names.contains(id.names.getLast());
                return null;
            }
        });
        if (!touched[0]) {
            return Set.of();
        }
        List<List<String>> origins = validator.getFieldOrigins(checked);
        int columns = validator.getValidatedNodeType(checked).getFieldCount();
        Set<Integer> found = new TreeSet<>();
        for (int i = 0; i < columns; i++) {
            List<String> origin = i < origins.size() ? origins.get(i) : null;
            if (origin == null || origin.size() < 3
                    || freeText.contains(origin.subList(origin.size() - 3, origin.size()))) {
                found.add(i);
            }
        }
        return found;
    }

    private static SqlNode parse(String sql) {
        SqlNodeList statements;
        try {
            statements = SqlParser.create(sql, PARSER).parseStmtList();
        } catch (SqlParseException e) {
            String hint = sql.toLowerCase(Locale.ROOT).contains("interval")
                    ? " Write intervals as INTERVAL '30' DAY." : "";
            throw notASelect("The gateway can't read this SQL" + at(e) + "." + hint);
        } catch (RuntimeException e) {
            throw notASelect("The gateway can't read this SQL.");
        }
        if (statements.size() != 1) {
            throw notASelect("Send exactly one query at a time.");
        }
        SqlNode query = statements.get(0);
        if (!query.isA(SqlKind.QUERY) || query.getKind() == SqlKind.EXPLICIT_TABLE) {
            throw notASelect("Only SELECT queries are allowed.");
        }
        return query.accept(new DateTruncFixer());
    }

    /**
     * Calcite reads DATE_TRUNC the BigQuery way, (date, unit), so in PostgreSQL's (unit, date) it
     * mistakes a plain column name for a unit. This turns it back into a column.
     */
    private static final class DateTruncFixer extends SqlShuttle {
        @Override
        public SqlNode visit(SqlCall call) {
            SqlNode visited = super.visit(call);
            if (!(visited instanceof SqlCall c) || c.getOperator() != SqlLibraryOperators.DATE_TRUNC) {
                return visited;
            }
            SqlNode value = c.operand(1);
            if (value instanceof SqlIntervalQualifier unit) {
                String column = unit.timeFrameName != null ? unit.timeFrameName
                        : unit.timeUnitRange.name().toLowerCase(Locale.ROOT);
                value = new SqlIdentifier(column, unit.getParserPosition());
            }
            return DATE_TRUNC.createCall(c.getParserPosition(), c.operand(0), value);
        }
    }

    private static SqlOperatorTable ignoringCase(SqlOperatorTable table) {
        return new SqlOperatorTable() {
            @Override
            public void lookupOperatorOverloads(SqlIdentifier name, SqlFunctionCategory category,
                    SqlSyntax syntax, List<SqlOperator> found, SqlNameMatcher matcher) {
                table.lookupOperatorOverloads(name, category, syntax, found,
                        SqlNameMatchers.withCaseSensitive(false));
            }

            @Override
            public List<SqlOperator> getOperatorList() {
                return table.getOperatorList();
            }
        };
    }

    private static String at(SqlParseException e) {
        return e.getPos() == null ? ""
                : " near line " + e.getPos().getLineNum() + ", column " + e.getPos().getColumnNum();
    }

    private static RefusedException notASelect(String message) {
        return new RefusedException(RefusalReason.NOT_A_SINGLE_SELECT, message);
    }

    private static SqlValidator validator(VisibleSchema schema) {
        RelDataTypeFactory types = new JavaTypeFactoryImpl(DIALECT.getTypeSystem()) {
            @Override
            public Charset getDefaultCharset() {
                return StandardCharsets.UTF_8;
            }
        };
        CalciteSchema root = CalciteSchema.createRootSchema(false, false);
        schema.schemas().forEach((name, tables) -> {
            CalciteSchema added = root.add(name, new AbstractSchema());
            tables.forEach((table, columns) -> added.add(table, new VisibleTable(columns)));
        });
        // With one schema, its name may be left out: "orders" means "store.orders".
        List<String> defaultSchema = schema.schemas().size() == 1
                ? List.copyOf(schema.schemas().keySet()) : List.of();
        return SqlValidatorUtil.newValidator(OPERATORS,
                new CalciteCatalogReader(root, defaultSchema, types, CATALOGUE), types,
                SqlValidator.Config.DEFAULT
                        .withConformance(CONFORMANCE)
                        .withCallRewrite(false)
                        .withTypeCoercionFactory(NoAddedCasts::new)
                        .withIdentifierExpansion(true));
    }

    private static SqlNode matchNames(SqlNode query, SqlValidator validator) {
        try {
            return validator.validate(query);
        } catch (CalciteContextException e) {
            String detail = e.getCause() == null ? "" : " " + e.getCause().getMessage() + ".";
            throw new RefusedException(RefusalReason.NOT_ALLOWED_OR_UNKNOWN,
                    "The query uses something that doesn't exist or isn't allowed." + detail);
        } catch (RuntimeException | AssertionError e) {
            throw new RefusedException(RefusalReason.UNSUPPORTED_SQL,
                    "The gateway can't fully understand this query.");
        }
    }

    /**
     * Calcite normally writes its type conversions into the query, and some change the answer:
     * 'orders' became 'orders ' to match the length of 'refunds'. This accepts the same
     * conversions but leaves the query alone, so PostgreSQL applies its own rules.
     */
    private static final class NoAddedCasts extends TypeCoercionImpl {
        NoAddedCasts(RelDataTypeFactory types, SqlValidator validator) {
            super(types, validator);
        }

        @Override
        protected boolean coerceOperandType(SqlValidatorScope scope, SqlCall call, int index,
                RelDataType target) {
            updateInferredType(call.operand(index), target);
            return true;
        }

        @Override
        protected boolean coerceColumnType(SqlValidatorScope scope, SqlNodeList nodes, int index,
                RelDataType target) {
            updateInferredType(nodes.get(index), target);
            return true;
        }
    }

    /** A table the checker knows by its columns only. It can't be read from. */
    private static final class VisibleTable extends AbstractTable {
        private final List<VisibleSchema.Column> columns;

        VisibleTable(List<VisibleSchema.Column> columns) {
            this.columns = columns;
        }

        @Override
        public RelDataType getRowType(RelDataTypeFactory types) {
            RelDataTypeFactory.Builder row = types.builder();
            for (VisibleSchema.Column c : columns) {
                row.add(c.name(), types.createTypeWithNullability(typeOf(c, types), true));
            }
            return row.build();
        }

        private static RelDataType typeOf(VisibleSchema.Column column, RelDataTypeFactory types) {
            SqlTypeName type = SqlTypeName.getNameForJdbcType(column.jdbcType());
            return switch (type) {
                case DECIMAL -> column.precision() > 0
                        ? types.createSqlType(type, column.precision(), column.scale())
                        : types.createSqlType(SqlTypeName.DOUBLE);
                case CHAR, VARCHAR -> types.createSqlType(SqlTypeName.VARCHAR);
                case BOOLEAN, TINYINT, SMALLINT, INTEGER, BIGINT, REAL, FLOAT, DOUBLE, DATE,
                     TIME, TIMESTAMP -> types.createSqlType(type);
                case null, default -> types.createSqlType(SqlTypeName.ANY);
            };
        }
    }

    /** Refuses any part of the query that isn't on the allow list. */
    private static final class AllowListVisitor extends SqlBasicVisitor<Void> {

        @Override
        public Void visit(SqlCall call) {
            SqlKind kind = call.getKind();
            String name = call.getOperator().getName().toUpperCase(Locale.ROOT);
            if (!AllowedSql.SYNTAX.contains(kind) && !AllowedSql.OPERATORS.contains(kind)
                    && !AllowedSql.FUNCTIONS.contains(name)) {
                throw unsupported(name + " isn't supported.");
            }
            switch (call) {
                case SqlSelect select when select.hasHints() ->
                        throw unsupported("Query hints aren't supported.");
                // A natural join silently matches on columns this role can't see.
                case SqlJoin join when join.isNatural() ->
                        throw unsupported("Use JOIN ... ON instead of NATURAL JOIN.");
                case SqlWithItem item when item.recursive.booleanValue() ->
                        throw unsupported("WITH RECURSIVE isn't supported.");
                default -> {
                }
            }
            // "customers AS t(a, b, c)" renames columns by position, and the real table has columns
            // we can't see, so the names would land on the wrong ones.
            if (kind == SqlKind.AS && call.operandCount() > 2
                    && !call.operand(0).isA(SqlKind.QUERY)) {
                throw unsupported("Rename columns with AS in the SELECT list instead.");
            }
            return super.visit(call);
        }

        @Override
        public Void visit(SqlIdentifier id) {
            // Every * was replaced by the visible columns. COUNT(*) is the one that may remain.
            if (id.isStar() && id.names.size() > 1) {
                throw unsupported("List the columns instead of using *.");
            }
            return null;
        }

        @Override
        public Void visit(SqlDynamicParam param) {
            throw unsupported("Parameters aren't supported.");
        }

        @Override
        public Void visit(SqlDataTypeSpec type) {
            SqlTypeName name = type.getTypeName().isSimple()
                    ? SqlTypeName.get(type.getTypeName().getSimple().toUpperCase(Locale.ROOT))
                    : null;
            if (name == null) {
                throw unsupported("Converting to this type isn't supported.");
            }
            return null;
        }

        private static RefusedException unsupported(String message) {
            return new RefusedException(RefusalReason.UNSUPPORTED_SQL, message);
        }
    }
}

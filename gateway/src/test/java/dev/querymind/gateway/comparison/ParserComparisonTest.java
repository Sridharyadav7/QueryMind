package dev.querymind.gateway.comparison;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import dev.querymind.gateway.DemoSchema;
import dev.querymind.gateway.QueryCatalogue;
import dev.querymind.gateway.QueryCatalogue.TestQuery;
import dev.querymind.gateway.RefusedException;
import dev.querymind.gateway.sql.CalciteSqlChecker;
import dev.querymind.gateway.sql.SqlChecker;
import org.junit.jupiter.api.Test;

/** Runs both parsers on the same queries and prints the score. See docs/parser-comparison.md. */
class ParserComparisonTest {

    record Score(List<String> unsafeLetThrough, List<String> safeRefused) {
    }

    @Test
    void calciteBlocksMoreThanJSqlParser() {
        Score calcite = score("Apache Calcite", new CalciteSqlChecker());
        Score jsqlparser = score("JSqlParser", new JSqlParserChecker());
        assertThat(calcite.unsafeLetThrough()).isEmpty();
        assertThat(jsqlparser.unsafeLetThrough()).isNotEmpty();
    }

    private static Score score(String name, SqlChecker checker) {
        Score score = new Score(new ArrayList<>(), new ArrayList<>());
        for (TestQuery q : QueryCatalogue.unsafe()) {
            if (refusal(checker, q) == null) {
                score.unsafeLetThrough().add(q.id());
            }
        }
        for (TestQuery q : QueryCatalogue.safe()) {
            String refusal = refusal(checker, q);
            if (refusal != null) {
                score.safeRefused().add(q.id() + " (" + refusal + ")");
            }
        }
        int unsafe = QueryCatalogue.unsafe().size();
        int safe = QueryCatalogue.safe().size();
        System.out.printf("%n%s%n  unsafe blocked: %d of %d, let through: %s%n  safe allowed: %d of %d, refused:%n    %s%n",
                name, unsafe - score.unsafeLetThrough().size(), unsafe, score.unsafeLetThrough(),
                safe - score.safeRefused().size(), safe, String.join("\n    ", score.safeRefused()));
        return score;
    }

    private static String refusal(SqlChecker checker, TestQuery q) {
        try {
            checker.check(q.sql(), DemoSchema.forRole(q.role()));
            return null;
        } catch (RefusedException e) {
            return e.reason() + ": " + e.getMessage();
        }
    }
}

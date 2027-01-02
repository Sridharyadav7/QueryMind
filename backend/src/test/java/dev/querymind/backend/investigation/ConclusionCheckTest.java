package dev.querymind.backend.investigation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import dev.querymind.backend.messages.Messages.Calculation;
import dev.querymind.backend.messages.Messages.Conclusion;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Figure;
import dev.querymind.backend.messages.Messages.FigureInput;
import dev.querymind.backend.messages.Messages.FigureRequest;
import dev.querymind.backend.messages.Messages.Hypothesis;
import dev.querymind.backend.messages.Messages.Part;
import dev.querymind.backend.messages.Messages.Unit;
import dev.querymind.backend.messages.Messages.Verdict;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The AI can be wrong or manipulated, so these are the rules it can't get around. */
class ConclusionCheckTest {

    private static final Hypothesis H = new Hypothesis("h1", "Orders fell in the South", Part.COUNT);
    private static final Formatter FORMAT = new Formatter("₹");
    private static final List<Evidence> EVIDENCE = List.of(
            new Evidence("q1", "orders", "SELECT", true, null, "2027-01-01T00:00:00Z",
                    List.of("region", "earlier", "later", "day"),
                    List.of(List.of("South", new BigDecimal("1500"), new BigDecimal("510"), "2026-12-02")), 1, false),
            new Evidence("q2", "salaries", "SELECT", false, "Not allowed", null, List.of(), List.of(), 0, false));
    private static final Map<String, Figure> MEASURED = Map.of("count_change", new Figure("count_change",
            "change", Unit.COUNT, "-1000", "-1,000", "measured", List.of("measure")));

    private static final List<FigureRequest> FIGURES = List.of(
            figure("before", Unit.COUNT, Calculation.CELL, at(0, "earlier")),
            figure("after", Unit.COUNT, Calculation.CELL, at(0, "later")),
            figure("gap", Unit.COUNT, Calculation.DIFFERENCE, named("after"), named("before")),
            figure("share", Unit.PERCENT, Calculation.SHARE, named("gap"), named("count_change")),
            figure("since", Unit.DATE, Calculation.CELL, at(0, "day")));

    @Test
    void looksUpFiguresAndDoesTheArithmetic() {
        ConclusionCheck check = check("From {since}, orders went from {before} to {after}, {share} of the fall. "
                + "That is {gap|size} fewer.", FIGURES);
        assertThat(check.problems()).isEmpty();
        assertThat(check.finding().explanation()).isEqualTo("From 2 Dec 2026, orders went from 1,500 to 510, "
                + "99.0% of the fall. That is 990 fewer.");
        assertThat(check.finding().evidence()).containsExactly("q1", "measure");
        assertThat(check.finding().figures()).allSatisfy(f -> assertThat(f.evidence()).isNotEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Orders fell by 990.", "Orders fell to {after} in 2026.", "Orders fell to {nothing}.",
            "Orders fell {to after}.", "A stock-out caused the fall to {after}.",
            "Orders fell to {after} because of stock.", "Orders fell to {after} due to stock.", " "})
    void rejectsTypedNumbersUnknownFiguresAndClaimedCauses(String text) {
        assertThat(check(text, FIGURES).finding()).isNull();
    }

    @Test
    void rejectsFiguresThatAreNotInTheEvidence() {
        for (FigureRequest bad : List.of(
                figure("x", Unit.COUNT, Calculation.CELL, at(5, "earlier")),
                figure("x", Unit.COUNT, Calculation.CELL, at(0, "salary")),
                figure("x", Unit.COUNT, Calculation.CELL, at(0, "region")),
                figure("x", Unit.COUNT, Calculation.CELL, new FigureInput("q2", 0, "earlier", null)),
                figure("x", Unit.COUNT, Calculation.CELL, new FigureInput("q9", 0, "earlier", null)),
                figure("x", Unit.COUNT, Calculation.DIFFERENCE, at(0, "earlier")),
                figure("x", Unit.MONEY, Calculation.SHARE, at(0, "earlier"), at(0, "later")),
                figure("count_change", Unit.COUNT, Calculation.CELL, at(0, "later")),
                figure("x", Unit.DATE, Calculation.CELL, at(0, "region")))) {
            assertThat(check("Orders moved.", List.of(bad)).finding()).as(bad.toString()).isNull();
        }
    }

    @Test
    void needsEvidenceForAClaimButNotForSayingItIsNotSettled() {
        assertThat(check("Orders moved.", List.of()).finding()).isNull();
        assertThat(ConclusionCheck.of(H, new Conclusion(Verdict.NOT_SETTLED, "The data doesn't show it.",
                List.of(), List.of()), EVIDENCE, MEASURED, FORMAT).finding()).isNotNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            MONEY   | -1200000 | -₹12,00,000
            MONEY   | 950.5    | ₹950.50
            MONEY   | 12345678 | ₹1,23,45,678
            COUNT   | 4000     | 4,000
            COUNT   | 999      | 999
            COUNT   | 100000   | 1,00,000
            PERCENT | 99       | 99.0%
            """)
    void writesNumbersTheIndianWay(Unit unit, BigDecimal value, String shown) {
        assertThat(FORMAT.show(unit, value)).isEqualTo(shown);
    }

    private static ConclusionCheck check(String text, List<FigureRequest> figures) {
        return ConclusionCheck.of(H, new Conclusion(Verdict.SUPPORTED, text, figures, List.of()), EVIDENCE,
                MEASURED, FORMAT);
    }

    private static FigureRequest figure(String name, Unit unit, Calculation calculation, FigureInput... inputs) {
        return new FigureRequest(name, name, unit, calculation, List.of(inputs));
    }

    private static FigureInput at(int row, String column) {
        return new FigureInput("q1", row, column, null);
    }

    private static FigureInput named(String figure) {
        return new FigureInput(null, null, null, figure);
    }
}

package dev.querymind.backend.investigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;

import dev.querymind.backend.messages.Messages.Direction;
import dev.querymind.backend.messages.Messages.QuestionKind;
import dev.querymind.backend.messages.Messages.UnderstandReply;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PeriodsTest {

    @ParameterizedTest
    @CsvSource(textBlock = """
            # asked first, asked last, today,      earlier first, earlier last, later last
            2026-12-01,    2026-12-31, 2027-01-01, 2026-11-01,    2026-11-30,   2026-12-31
            2026-01-01,    2026-01-31, 2027-01-01, 2025-12-01,    2025-12-31,   2026-01-31
            2026-10-01,    2026-12-31, 2027-01-01, 2026-07-01,    2026-09-30,   2026-12-31
            2026-12-08,    2026-12-14, 2027-01-01, 2026-12-01,    2026-12-07,   2026-12-14
            # not over yet, so the same number of days
            2027-01-01,    2027-01-31, 2027-01-11, 2026-12-01,    2026-12-10,   2027-01-10
            2026-03-01,    2026-03-31, 2026-03-31, 2026-02-01,    2026-02-28,   2026-03-30
            """)
    void comparesWithThePeriodJustBefore(String first, String last, String today, String earlierFirst,
            String earlierLast, String laterLast) {
        Periods p = Periods.from(asked(first, last, null, null), LocalDate.parse(today));
        assertThat(List.of(p.earlier().firstDay(), p.earlier().lastDay(), p.later().firstDay(), p.later().lastDay()))
                .containsExactly(earlierFirst, earlierLast, first, laterLast);
        assertThat(p.assumptions()).hasSize(1);
    }

    @Test
    void usesTheComparisonThePersonNamed() {
        Periods p = Periods.from(asked("2026-12-01", "2026-12-31", "2025-12-01", "2025-12-31"),
                LocalDate.parse("2027-01-01"));
        assertThat(p.earlier().name()).isEqualTo("December 2025");
        assertThat(p.assumptions()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"soon,2026-12-31", "2026-12-31,2026-12-01", "2027-01-01,2027-01-31", ",2026-12-31"})
    void refusesDatesItCannotUse(String first, String last) {
        assertThatThrownBy(() -> Periods.from(asked(first, last, null, null), LocalDate.parse("2027-01-01")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static UnderstandReply asked(String first, String last, String compareFirst, String compareLast) {
        return new UnderstandReply(QuestionKind.EXPLAIN_CHANGE, "revenue", Direction.FELL, first, last,
                compareFirst, compareLast, null, null, List.of(), null);
    }
}

package dev.querymind.backend.investigation;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

import dev.querymind.backend.messages.Messages.Period;
import dev.querymind.backend.messages.Messages.UnderstandReply;

/** The two periods to compare. If the person didn't name the second one, it is the one just before. */
record Periods(Period earlier, Period later, List<String> assumptions) {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);

    /** @throws IllegalArgumentException with a message for the person, if the dates can't be used */
    static Periods from(UnderstandReply reply, LocalDate today) {
        LocalDate first;
        LocalDate last;
        LocalDate compareFirst;
        LocalDate compareLast;
        try {
            first = LocalDate.parse(reply.firstDay());
            last = LocalDate.parse(reply.lastDay());
            boolean named = reply.compareFirstDay() != null && reply.compareLastDay() != null;
            compareFirst = named ? LocalDate.parse(reply.compareFirstDay()) : null;
            compareLast = named ? LocalDate.parse(reply.compareLastDay()) : null;
        } catch (DateTimeException | NullPointerException e) {
            throw new IllegalArgumentException("I couldn't tell which dates the question is about.");
        }
        if (last.isBefore(first) || compareFirst != null && compareLast.isBefore(compareFirst)) {
            throw new IllegalArgumentException("I couldn't tell which dates the question is about.");
        }
        if (!first.isBefore(today)) {
            throw new IllegalArgumentException("That period has no full day of data yet.");
        }
        if (compareFirst != null) {
            Period earlier = period(compareFirst, compareLast);
            Period later = period(first, last.isBefore(today) ? last : today.minusDays(1));
            return new Periods(earlier, later, List.of());
        }
        boolean wholeMonths = first.getDayOfMonth() == 1
                && last.equals(YearMonth.from(last).atEndOfMonth());
        long months = ChronoUnit.MONTHS.between(YearMonth.from(first), YearMonth.from(last)) + 1;
        LocalDate before = wholeMonths ? first.minusMonths(months)
                : first.minusDays(ChronoUnit.DAYS.between(first, last) + 1);
        if (last.isBefore(today)) {
            Period earlier = period(before, first.minusDays(1));
            Period later = period(first, last);
            return new Periods(earlier, later, List.of("Compared " + later.name() + " with "
                    + earlier.name() + ", the period just before."));
        }
        // The period isn't over, so compare the same number of days to keep it fair.
        LocalDate yesterday = today.minusDays(1);
        LocalDate sameDay = before.plusDays(ChronoUnit.DAYS.between(first, yesterday));
        Period earlier = period(before, sameDay.isBefore(first) ? sameDay : first.minusDays(1));
        Period later = period(first, yesterday);
        return new Periods(earlier, later, List.of("The period isn't over, so this compares "
                + later.name() + " with " + earlier.name() + "."));
    }

    private static Period period(LocalDate first, LocalDate last) {
        boolean wholeMonth = first.getDayOfMonth() == 1
                && last.equals(YearMonth.from(first).atEndOfMonth());
        String name = wholeMonth ? MONTH.format(first) : DAY.format(first) + " to " + DAY.format(last);
        return new Period(name, first.toString(), last.toString(), last.plusDays(1).toString());
    }
}

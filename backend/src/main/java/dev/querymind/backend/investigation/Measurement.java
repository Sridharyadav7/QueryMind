package dev.querymind.backend.investigation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.querymind.backend.messages.Messages.Change;
import dev.querymind.backend.messages.Messages.Direction;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Figure;
import dev.querymind.backend.messages.Messages.Metric;
import dev.querymind.backend.messages.Messages.Period;
import dev.querymind.backend.messages.Messages.Unit;

/**
 * Measures the change from the approved definition, and splits it with one fixed method
 * (requirement F16). No AI takes part in this.
 *
 * <p>Example: 1,000 fewer orders at the old average of 1,000 is 10 lakh. An average that is 50
 * lower, on the 4,000 orders that remain, is 2 lakh. Together they are the whole 12 lakh.
 */
final class Measurement {

    static final String EVIDENCE_ID = "measure";

    private Measurement() {
    }

    /** Everything here comes from our own definitions file and from dates we checked. */
    static String sql(Metric metric, Periods periods) {
        return select("earlier", metric, periods.earlier()) + " UNION ALL "
                + select("later", metric, periods.later()) + " ORDER BY period";
    }

    private static String select(String name, Metric m, Period p) {
        return "SELECT '" + name + "' AS period, COUNT(*) AS item_count, COALESCE(SUM(" + m.total()
                + "), 0) AS total FROM " + m.table() + " WHERE " + m.onlyRowsWhere()
                + " AND " + m.timeColumn() + " >= DATE '" + p.firstDay() + "'"
                + " AND " + m.timeColumn() + " < DATE '" + p.dayAfter() + "'";
    }

    /** @throws IllegalArgumentException with a message for the person, if there is nothing to compare */
    static Change change(Metric metric, Periods periods, Evidence evidence, Map<String, Figure> figures,
            Formatter format) {
        BigDecimal countEarlier = Formatter.number(evidence.rows().get(0).get(1));
        BigDecimal totalEarlier = Formatter.number(evidence.rows().get(0).get(2));
        BigDecimal countLater = Formatter.number(evidence.rows().get(1).get(1));
        BigDecimal totalLater = Formatter.number(evidence.rows().get(1).get(2));
        for (var side : List.of(Map.entry(countEarlier, periods.earlier()),
                Map.entry(countLater, periods.later()))) {
            if (side.getKey().signum() == 0) {
                throw new IllegalArgumentException("There are no " + metric.countName() + " for "
                        + side.getValue().name() + ", so there is nothing to compare.");
            }
        }
        BigDecimal averageEarlier = totalEarlier.divide(countEarlier, MathContext.DECIMAL64);
        BigDecimal averageLater = totalLater.divide(countLater, MathContext.DECIMAL64);
        BigDecimal change = totalLater.subtract(totalEarlier);
        BigDecimal fromCount = money(countLater.subtract(countEarlier).multiply(averageEarlier));
        BigDecimal fromAverage = money(averageLater.subtract(averageEarlier).multiply(countLater));
        BigDecimal unexplained = change.subtract(fromCount).subtract(fromAverage);
        if (unexplained.abs().compareTo(BigDecimal.ONE) >= 0) {
            throw new IllegalStateException("The parts don't add up to the whole change.");
        }

        List<Figure> all = new ArrayList<>();
        Adder add = (name, label, unit, value, how) -> all.add(new Figure(name, label, unit,
                Formatter.plain(value), format.show(unit, value), how, List.of(EVIDENCE_ID)));
        String count = metric.countName();
        String average = metric.averageName();
        add.add("total_earlier", metric.name() + ", " + periods.earlier().name(), Unit.MONEY,
                totalEarlier, "measured");
        add.add("total_later", metric.name() + ", " + periods.later().name(), Unit.MONEY,
                totalLater, "measured");
        add.add("total_change", "change in " + metric.name(), Unit.MONEY, change,
                "total_later minus total_earlier");
        add.add("count_earlier", count + ", " + periods.earlier().name(), Unit.COUNT,
                countEarlier, "measured");
        add.add("count_later", count + ", " + periods.later().name(), Unit.COUNT,
                countLater, "measured");
        add.add("count_change", "change in " + count, Unit.COUNT, countLater.subtract(countEarlier),
                "count_later minus count_earlier");
        add.add("average_earlier", average + ", " + periods.earlier().name(), Unit.MONEY,
                money(averageEarlier), "total_earlier divided by count_earlier");
        add.add("average_later", average + ", " + periods.later().name(), Unit.MONEY,
                money(averageLater), "total_later divided by count_later");
        add.add("average_change", "change in " + average, Unit.MONEY,
                money(averageLater.subtract(averageEarlier)), "average_later minus average_earlier");
        add.add("from_count", "accounted for by the number of " + count, Unit.MONEY, fromCount,
                "count_change times average_earlier");
        add.add("from_average", "accounted for by the " + average, Unit.MONEY, fromAverage,
                "average_change times count_later");
        add.add("unexplained", "left unexplained", Unit.MONEY, unexplained,
                "total_change minus from_count minus from_average");
        for (Period p : List.of(periods.earlier(), periods.later())) {
            all.add(new Figure(p == periods.later() ? "period_later" : "period_earlier", "period",
                    Unit.TEXT, p.name(), p.name(), "from the question", List.of()));
        }
        all.forEach(f -> figures.put(f.name(), f));

        Direction direction = change.signum() < 0 ? Direction.FELL
                : change.signum() > 0 ? Direction.ROSE : Direction.UNKNOWN;
        return new Change(metric.name(), periods.earlier(), periods.later(), direction, all);
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private interface Adder {
        void add(String name, String label, Unit unit, BigDecimal value, String how);
    }
}

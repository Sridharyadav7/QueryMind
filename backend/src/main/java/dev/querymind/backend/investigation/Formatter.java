package dev.querymind.backend.investigation;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import dev.querymind.backend.messages.Messages.Unit;

/** Writes values the way people read them, such as ₹12,00,000 and 2 Dec 2026. */
record Formatter(String currency) {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    String show(Unit unit, BigDecimal value) {
        String sign = value.signum() < 0 ? "-" : "";
        BigDecimal size = value.abs();
        return switch (unit) {
            case MONEY -> sign + currency + grouped(size, size.stripTrailingZeros().scale() > 0 ? 2 : 0);
            case PERCENT -> sign + grouped(size, 1) + "%";
            default -> sign + grouped(size, Math.clamp(size.stripTrailingZeros().scale(), 0, 2));
        };
    }

    /** @param date starts with a date, such as 2026-12-02 or 2026-12-02 10:15:00 */
    static String showDate(String date) {
        return DAY.format(LocalDate.parse(date.substring(0, Math.min(10, date.length()))));
    }

    static BigDecimal number(Object cell) {
        return new BigDecimal(cell.toString());
    }

    static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    /** Indian grouping: the last three digits, then pairs. */
    private static String grouped(BigDecimal size, int decimals) {
        String[] parts = size.setScale(decimals, RoundingMode.HALF_UP).toPlainString().split("\\.");
        String whole = parts[0];
        if (whole.length() > 3) {
            int head = whole.length() - 3;
            whole = whole.substring(0, head).replaceAll("\\B(?=(\\d\\d)+$)", ",")
                    + "," + whole.substring(head);
        }
        return parts.length > 1 ? whole + "." + parts[1] : whole;
    }
}

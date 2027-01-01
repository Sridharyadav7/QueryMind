package dev.querymind.gateway;

import java.sql.Types;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.querymind.gateway.sql.VisibleSchema;
import dev.querymind.gateway.sql.VisibleSchema.Column;

/** What each demo role sees, written by hand so these tests need no database. */
public final class DemoSchema {

    public static VisibleSchema forRole(String role) {
        Map<String, List<Column>> t = new LinkedHashMap<>();
        t.put("products", columns("company_id:s product_id:i product_name:s category:s list_price:n"));
        t.put("orders", columns("company_id:s order_id:i customer_id:i region:s status:s "
                + "ordered_at:t coupon_code:s items_amount:n discount_amount:n shipping_amount:n "
                + "total_amount:n"));
        t.put("order_items", columns("company_id:s order_id:i line_number:i product_id:i "
                + "quantity:i unit_price:n line_amount:n"));
        t.put("refunds", columns("company_id:s refund_id:i order_id:i refunded_at:t amount:n reason:s"));
        t.put("product_reviews", columns("company_id:s review_id:i product_id:i rating:i "
                + "review_text:s reviewed_at:t"));
        if (role.equals("analyst")) {
            t.put("customers", columns("company_id:s customer_id:i region:s signup_date:d"));
            t.put("inventory_daily", columns("company_id:s stock_date:d region:s product_id:i "
                    + "units_on_hand:i"));
            t.put("marketing_spend", columns("company_id:s spend_month:d channel:s amount:n"));
        }
        return new VisibleSchema(Map.of("store", t));
    }

    private static List<Column> columns(String spec) {
        return Arrays.stream(spec.split(" ")).map(c -> c.split(":")).map(c -> switch (c[1]) {
            case "i" -> new Column(c[0], Types.INTEGER, 10, 0, false);
            case "n" -> new Column(c[0], Types.NUMERIC, 12, 2, false);
            case "d" -> new Column(c[0], Types.DATE, 13, 0, false);
            case "t" -> new Column(c[0], Types.TIMESTAMP, 29, 6, false);
            default -> new Column(c[0], Types.VARCHAR, Integer.MAX_VALUE, 0,
                    c[0].equals("review_text"));
        }).toList();
    }

    private DemoSchema() {
    }
}

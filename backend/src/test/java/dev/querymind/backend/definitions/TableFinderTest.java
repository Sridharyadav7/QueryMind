package dev.querymind.backend.definitions;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.querymind.backend.messages.Messages.Table;
import org.junit.jupiter.api.Test;

class TableFinderTest {

    private static final Map<String, List<String>> STORE = Map.of(
            "store.orders", List.of("order_id", "region", "total_amount"),
            "store.refunds", List.of("refund_id", "order_id", "amount"),
            "store.products", List.of("product_id", "product_name"),
            "store.inventory_daily", List.of("stock_date", "units_on_hand"),
            "store.marketing_spend", List.of("channel", "amount"));

    /** Requirement F9: find the right tables even among hundreds. */
    @Test
    void findsTheRightTablesAmongHundreds() {
        Map<String, List<String>> visible = new LinkedHashMap<>();
        for (int i = 0; i < 400; i++) {
            visible.put("archive.sensor_log_" + i, List.of("reading", "logged_at", "region"));
        }
        visible.putAll(STORE);
        List<Table> all = TableFinder.describe("demo-store-sales", visible);

        assertThat(names(all, "Products ran out of stock in one region")).contains("store.inventory_daily")
                .startsWith("store.orders");
        assertThat(names(all, "Marketing spend changed")).contains("store.marketing_spend");
        assertThat(names(all, "Why did revenue fall in December?")).contains("store.refunds")
                .hasSize(TableFinder.MOST_TABLES);
    }

    @Test
    void neverMentionsATableThisRoleCannotSee() {
        List<Table> tables = TableFinder.describe("demo-store-sales",
                Map.of("store.products", List.of("product_id", "product_name")));
        assertThat(tables.toString()).contains("store.products").doesNotContain("inventory_daily", "list_price");
    }

    private static List<String> names(List<Table> tables, String text) {
        return new ArrayList<>(TableFinder.find(tables, text, "store.orders").stream().map(Table::name).toList());
    }
}

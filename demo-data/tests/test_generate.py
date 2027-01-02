"""Checks that the planted story is really in the data. Run: python -m unittest discover tests"""

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parents[1]))

from answers import KEY_FILE, QUESTIONS_FILE, answer_key, test_questions  # noqa: E402
from generate import (BEST_SELLERS, COMPANY_ID, MONTHS, STOCKOUT_REGION, generate,  # noqa: E402
                      in_stockout)


class DemoStoreTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.data = generate()

    def rows(self, table):
        columns, values = self.data.tables[table]
        return [dict(zip(columns, v)) for v in values]

    def test_answer_key_matches_the_data(self):
        self.assertEqual(json.loads(KEY_FILE.read_text(encoding="utf-8")), answer_key(self.data))
        self.assertEqual(json.loads(QUESTIONS_FILE.read_text(encoding="utf-8")),
                         test_questions(self.data))

    def test_headline_figures_match_the_requirements(self):
        key = answer_key(self.data)
        self.assertEqual(key["revenue_change"], -1_200_000)
        self.assertEqual(key["split"], {"fewer_orders": -1_000_000, "lower_order_value": -200_000})
        self.assertEqual(key["december_2026"]["refunds"] - key["november_2026"]["refunds"], 200_000)

    def test_every_month_hits_its_planned_total(self):
        actual = {}
        for o in self.rows("orders"):
            if o["status"] == "completed":
                month = (o["ordered_at"].year, o["ordered_at"].month)
                count, revenue = actual.get(month, (0, 0))
                actual[month] = (count + 1, revenue + o["total_amount"])
        self.assertEqual(actual, MONTHS)

    def test_nothing_out_of_stock_is_sold(self):
        orders = {o["order_id"]: o for o in self.rows("orders")}
        for item in self.rows("order_items"):
            order = orders[item["order_id"]]
            if item["product_id"] in BEST_SELLERS:
                self.assertFalse(in_stockout(order["region"], order["ordered_at"].date()))
        empty = [s for s in self.rows("inventory_daily") if s["units_on_hand"] == 0]
        self.assertEqual(len(empty), 30 * len(BEST_SELLERS))
        self.assertEqual({s["region"] for s in empty}, {STOCKOUT_REGION})

    def test_every_row_has_a_company(self):
        for table, (columns, values) in self.data.tables.items():
            self.assertEqual(columns[0], "company_id", table)
            self.assertEqual({v[0] for v in values}, {COMPANY_ID}, table)


if __name__ == "__main__":
    unittest.main()

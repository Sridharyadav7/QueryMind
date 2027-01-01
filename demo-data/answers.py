"""Works out the answer key from the generated rows, and writes answer-key.json.

Run `python answers.py` after changing generate.py. A test fails if the file is out of date.
"""

from __future__ import annotations

import json
from collections import Counter
from pathlib import Path

from generate import (BEST_SELLERS, COMPANY_ID, FAULTY_PRODUCT, STOCKOUT_END, STOCKOUT_REGION,
                      STOCKOUT_START, Dataset, generate)

KEY_FILE = Path(__file__).with_name("answer-key.json")


def month_facts(data: Dataset, year: int, month: int) -> dict:
    def rows(table: str, time_column: str) -> list[dict]:
        columns, values = data.tables[table]
        at = columns.index(time_column)
        return [dict(zip(columns, v)) for v in values if (v[at].year, v[at].month) == (year, month)]

    done = [o for o in rows("orders", "ordered_at") if o["status"] == "completed"]
    refunds = rows("refunds", "refunded_at")
    revenue = sum(o["total_amount"] for o in done)
    return {
        "completed_orders": len(done),
        "revenue": revenue,
        "average_order_value": revenue / len(done),
        "orders_by_region": dict(sorted(Counter(o["region"] for o in done).items())),
        "average_discount": round(sum(o["discount_amount"] for o in done) / len(done), 2),
        "average_before_discount": round(
            sum(o["total_amount"] + o["discount_amount"] for o in done) / len(done), 2),
        "refunds": sum(r["amount"] for r in refunds),
        "refunds_for_product_defect": sum(
            r["amount"] for r in refunds if r["reason"] == "product defect"),
        "marketing_spend": sum(m["amount"] for m in rows("marketing_spend", "spend_month")),
    }


def answer_key(data: Dataset) -> dict:
    nov, dec = month_facts(data, 2026, 11), month_facts(data, 2026, 12)
    names = {row[1]: row[2] for row in data.tables["products"][1]}
    fewer = (dec["completed_orders"] - nov["completed_orders"]) * nov["average_order_value"]
    lower = (dec["average_order_value"] - nov["average_order_value"]) * dec["completed_orders"]
    return {
        "company_id": COMPANY_ID,
        "question": "Why did revenue fall in December?",
        "november_2026": nov,
        "december_2026": dec,
        "revenue_change": dec["revenue"] - nov["revenue"],
        "split": {"fewer_orders": round(fewer), "lower_order_value": round(lower)},
        "planted_causes": [
            {"effect": "fewer orders",
             "cause": f"best sellers out of stock in the {STOCKOUT_REGION}",
             "from": STOCKOUT_START.isoformat(), "to": STOCKOUT_END.isoformat(),
             "products": [names[p] for p in BEST_SELLERS]},
            {"effect": "lower order value", "cause": "year-end coupon (YEAREND)"},
            {"effect": "higher refunds, which are not part of revenue",
             "cause": f"faulty product: {names[FAULTY_PRODUCT]}"},
        ],
        "false_lead": "marketing spend hardly changed",
        "cannot_be_answered": ["Did a competitor's sale hurt us?"],
    }


if __name__ == "__main__":
    KEY_FILE.write_text(json.dumps(answer_key(generate()), indent=2) + "\n", encoding="utf-8",
                        newline="\n")
    print(KEY_FILE.read_text(encoding="utf-8"))

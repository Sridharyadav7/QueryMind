"""Works out the right answers from the generated rows, and writes two files:

  answer-key.json      everything we planted in December 2026
  test-questions.json  questions with their right answers, to score the AI against

Run `python answers.py` after changing generate.py. A test fails if a file is out of date.
"""

from __future__ import annotations

import json
from collections import Counter
from pathlib import Path

from generate import (BEST_SELLERS, COMPANY_ID, FAULTY_PRODUCT, STOCKOUT_END, STOCKOUT_REGION,
                      STOCKOUT_START, Dataset, generate)

KEY_FILE = Path(__file__).with_name("answer-key.json")
QUESTIONS_FILE = Path(__file__).with_name("test-questions.json")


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


def test_questions(data: Dataset) -> list[dict]:
    """figures must be within 1%. outcomes lists every ending we accept. findings must all be there,
    and each must mention all of its words."""
    def split(year: int, month: int) -> dict:
        before = month_facts(data, *((year, month - 1) if month > 1 else (year - 1, 12)))
        after = month_facts(data, year, month)
        return {"total_earlier": before["revenue"], "total_later": after["revenue"],
                "from_count": round((after["completed_orders"] - before["completed_orders"])
                                    * before["average_order_value"], 2),
                "from_average": round((after["average_order_value"] - before["average_order_value"])
                                      * after["completed_orders"], 2)}

    def totals(year: int, month: int) -> dict:
        return {k: v for k, v in split(year, month).items() if k.startswith("total")}

    key = answer_key(data)
    december = {
        "outcomes": ["COMPLETE"], "figures": split(2026, 12),
        "findings": [
            {"verdict": "SUPPORTED", "mentions": [STOCKOUT_REGION, *key["planted_causes"][0]["products"]]},
            {"verdict": "SUPPORTED", "mentions": ["YEAREND"]},
            {"verdict": "SUPPORTED", "mentions": ["Trail Running Shoes", "4,00,000"]},
            {"verdict": "RULED_OUT", "mentions": ["arketing"]}]}
    questions = [
        {"question": "Why did revenue fall in December 2026?", **december},
        {"question": "Why did sales drop in December 2026?", **december},
        {"question": "How are we doing?", "answer": "Revenue in December 2026", **december},
        # Support staff can't see stock or marketing, so the report must not mention those tables.
        {"question": "Why did revenue fall in December 2026?", "role": "support",
         "outcomes": ["COMPLETE", "PARTIAL"], "figures": split(2026, 12),
         "never_mentions": ["inventory_daily", "marketing_spend"]},
    ]
    # Ordinary months: nothing was planted, so only the arithmetic has a known answer.
    questions += [{"question": f"Why did revenue {verb} in {name}?",
                   "outcomes": ["COMPLETE", "PARTIAL", "CANT_ANSWER"], "figures": split(*month)}
                  for verb, name, month in (
                      ("fall", "February 2025", (2025, 2)), ("fall", "June 2025", (2025, 6)),
                      ("fall", "November 2025", (2025, 11)), ("fall", "December 2025", (2025, 12)),
                      ("fall", "February 2026", (2026, 2)), ("rise", "October 2026", (2026, 10)))]
    # The change didn't happen, so there is nothing to explain.
    questions += [{"question": f"Why did revenue {verb} in {name}?", "outcomes": ["COMPLETE"],
                   "figures": totals(*month), "headline": said}
                  for verb, said, name, month in (
                      ("fall", "rose", "November 2026", (2026, 11)),
                      ("fall", "rose", "March 2026", (2026, 3)),
                      ("rise", "fell", "December 2026", (2026, 12)))]
    questions += [{"question": q, "outcomes": ["CANT_ANSWER"]} for q in (
        "Did a competitor's sale hurt us?", "Why did profit fall in December 2026?",
        "Why did customer satisfaction fall in December 2026?",
        "Why did revenue fall in January 2025?")]  # the data starts that month
    return questions


def as_text(content: dict | list) -> str:
    return json.dumps(content, indent=2) + "\n"


if __name__ == "__main__":
    rows = generate()
    KEY_FILE.write_text(as_text(answer_key(rows)), encoding="utf-8", newline="\n")
    QUESTIONS_FILE.write_text(as_text(test_questions(rows)), encoding="utf-8", newline="\n")
    print(KEY_FILE.read_text(encoding="utf-8"))

"""Pretend AI replies, for building and testing without spending anything.

This is a fixed script, not intelligence. It knows a few kinds of question and the demo store's
tables. It never sees the answer key: it reads real query results and picks its next query from them,
so it exercises every other part of QueryMind the way a real model would.
"""

from __future__ import annotations

import re
from datetime import date, timedelta

from .messages import (Calculation, Change, Conclusion, Direction, Evidence, Figure, FigureInput,
                       FigureRequest, Hypothesis, InvestigateReply, InvestigateRequest, Part, Period,
                       PlanReply, PlanRequest, Query, QuestionKind, ReviewProblem, ReviewReply,
                       ReviewRequest, UnderstandReply, UnderstandRequest, Unit, Verdict, WriteReply,
                       WriteRequest)

MONTHS = ("january february march april may june july august september october november "
          "december").split()
FELL = r"fall|fell|drop|dropped|decline|declined|decrease|decreased|down|lower"
ROSE = r"rise|rose|grow|grew|increase|increased|up|higher"

REGIONS = "One region accounts for most of the change in orders"
DISCOUNTS = "Discounts changed the average order value"
REFUNDS = "Refunds changed"
MARKETING = "Marketing spend changed"


class PretendModel:
    name = "pretend AI (a fixed script for testing, not a real model)"

    def ask(self, task, request, reply_type):
        return getattr(self, "_" + task)(request)

    # --- 1. Understand ---

    def _understand(self, r: UnderstandRequest) -> UnderstandReply:
        text = " ".join([r.question, *(c.answer for c in r.clarifications)]).lower()

        def reply(kind: QuestionKind, **more) -> UnderstandReply:
            return UnderstandReply(**{"kind": kind, "asked_direction": Direction.UNKNOWN,
                                      "assumptions": [], **more})

        if "competitor" in text:
            return reply(QuestionKind.CANNOT_ANSWER, missing_data="The connected data has no "
                         "information about competitors, such as their prices or sales, so it can't "
                         "show whether one affected the store.")
        metric = next((m.name for m in r.metrics
                       if any(re.search(rf"\b{word}\b", text) for word in [m.name, *m.also_called])), None)
        if not metric:
            named = re.search(rf"\bdid (?:our |the )?([a-z ]+?) (?:{FELL}|{ROSE})\b", text)
            metric = named.group(1) if named else None
        month = re.search(rf"\b({'|'.join(MONTHS)})\b(?: (\d{{4}}))?", text)
        if not metric or not month:
            missing = "metric" if not metric else "month"
            return reply(QuestionKind.CLARIFY, ask_person={
                "metric": "Which number and month do you mean? For example: revenue in December.",
                "month": f"Which month do you mean? For example: {metric} in December."}[missing])
        number, today = MONTHS.index(month.group(1)) + 1, date.fromisoformat(r.today)
        year = int(month.group(2) or (today.year if date(today.year, number, 1) < today
                                      else today.year - 1))
        last = date(year + number // 12, number % 12 + 1, 1) - timedelta(days=1)
        return reply(
            QuestionKind.EXPLAIN_CHANGE, metric=metric,
            asked_direction=Direction.FELL if re.search(rf"\b({FELL})\b", text)
            else Direction.ROSE if re.search(rf"\b({ROSE})\b", text) else Direction.UNKNOWN,
            first_day=date(year, number, 1).isoformat(), last_day=last.isoformat(),
            assumptions=[] if month.group(2)
            else [f"\"{month.group(1).capitalize()}\" means {month.group(1).capitalize()} {year}."])

    # --- 2. Plan ---

    def _plan(self, r: PlanRequest) -> PlanReply:
        return PlanReply(hypotheses=[
            Hypothesis(id="", statement=statement, part=part) for statement, part in (
                (REGIONS, Part.COUNT), (DISCOUNTS, Part.AVERAGE), (REFUNDS, Part.SEPARATE),
                (MARKETING, Part.COUNT))])

    # --- 3. Investigate ---

    def _investigate(self, r: InvestigateRequest) -> InvestigateReply:
        needed, step = {
            REGIONS: ("store.orders", self._regions),
            DISCOUNTS: ("store.orders", self._discounts),
            REFUNDS: ("store.refunds", self._refunds),
            MARKETING: ("store.marketing_spend", self._marketing),
        }[r.hypothesis.statement]
        if needed not in {t.name for t in r.tables}:
            return conclude(Verdict.NOT_SETTLED, "The table needed for this isn't available to you.")
        if any(not e.ok for e in r.evidence):
            return conclude(Verdict.NOT_SETTLED, "A query for this didn't run.")
        return step(r, r.evidence)

    def _regions(self, r: InvestigateRequest, e: list[Evidence]) -> InvestigateReply:
        orders = "status = 'completed' AND "
        earlier, later = during("ordered_at", r.change.earlier), during("ordered_at", r.change.later)
        count_change = measured(r.change, "count_change")
        if not e:
            order = "ASC" if count_change < 0 else "DESC"
            return query("Compare completed orders by region",
                         f"SELECT region, COUNT(*) FILTER (WHERE {earlier}) AS earlier, "
                         f"COUNT(*) FILTER (WHERE {later}) AS later, COUNT(*) FILTER (WHERE {later}) "
                         f"- COUNT(*) FILTER (WHERE {earlier}) AS gap FROM store.orders "
                         f"WHERE {orders}(({earlier}) OR ({later})) GROUP BY region "
                         f"ORDER BY gap {order}, region")
        regions = e[0]
        region, gap = cell(regions, 0, "region"), float(cell(regions, 0, "gap"))
        figures = [pick("region", "region", Unit.TEXT, regions, 0, "region"),
                   pick("region_earlier", "completed orders there, before", Unit.COUNT, regions, 0, "earlier"),
                   pick("region_later", "completed orders there, after", Unit.COUNT, regions, 0, "later"),
                   pick("region_change", "change in completed orders there", Unit.COUNT, regions, 0, "gap")]
        if not count_change or gap / count_change < 0.5:
            return conclude(Verdict.RULED_OUT, "No single region stands out. The largest change was in "
                            "{region}, from {region_earlier} to {region_later} completed orders.", figures)
        figures.append(FigureRequest(
            name="region_share", label="share of the whole change in completed orders",
            unit=Unit.PERCENT, calculation=Calculation.SHARE,
            inputs=[named("region_change"), named("count_change")]))
        text = ("{region} accounts for {region_share} of the change in completed orders. It went from "
                "{region_earlier} to {region_later}.")
        if "store.inventory_daily" not in {t.name for t in r.tables}:
            return conclude(Verdict.SUPPORTED, text + " Stock levels aren't available to you, so they "
                            "couldn't be checked.", figures)

        empty = (f"units_on_hand = 0 AND region = '{region}' AND "
                 f"{during('stock_date', r.change.later)}")
        if len(e) == 1:
            return query(f"Check whether products ran out of stock in {region}",
                         "SELECT COUNT(DISTINCT product_id) AS products, MIN(stock_date) AS first_day, "
                         f"MAX(stock_date) AS last_day FROM store.inventory_daily WHERE {empty}")
        stock = e[1]
        if not int(cell(stock, 0, "products")):
            return conclude(Verdict.SUPPORTED, text + " No product ran out of stock there.",
                            figures, [stock.id])
        if len(e) == 2:
            return query(f"Compare units sold in {region} of the products that ran out",
                         f"SELECT p.product_name, COALESCE(SUM(i.quantity) FILTER (WHERE {earlier}), 0) "
                         f"AS earlier, COALESCE(SUM(i.quantity) FILTER (WHERE {later}), 0) AS later "
                         "FROM store.order_items i JOIN store.orders o ON o.order_id = i.order_id "
                         "JOIN store.products p ON p.product_id = i.product_id "
                         f"WHERE o.{orders}o.region = '{region}' AND i.product_id IN "
                         f"(SELECT product_id FROM store.inventory_daily WHERE {empty}) "
                         "GROUP BY p.product_name ORDER BY earlier DESC, p.product_name")
        sold = e[2]
        rows = range(min(len(sold.rows), 6))
        figures += [pick("products", "products out of stock", Unit.COUNT, stock, 0, "products"),
                    pick("first_day", "first day out of stock", Unit.DATE, stock, 0, "first_day"),
                    pick("last_day", "last day out of stock", Unit.DATE, stock, 0, "last_day")]
        figures += [pick(f"product_{n + 1}", "product", Unit.TEXT, sold, n, "product_name") for n in rows]
        for when in ("earlier", "later"):
            figures.append(FigureRequest(
                name=f"units_{when}", label=f"units of these sold there, {when}", unit=Unit.COUNT,
                calculation=Calculation.SUM,
                inputs=[FigureInput(evidence=sold.id, row=n, column=when) for n in range(len(sold.rows))]))
        names = ", ".join(f"{{product_{n + 1}}}" for n in rows)
        return conclude(Verdict.SUPPORTED, text + " {products} products had no stock there between "
                        "{first_day} and {last_day}: " + names + ". Units of these sold there went from "
                        "{units_earlier} to {units_later}.", figures)

    def _discounts(self, r: InvestigateRequest, e: list[Evidence]) -> InvestigateReply:
        if not e:
            return query("Compare the average discount per completed order", " UNION ALL ".join(
                f"SELECT '{name}' AS period, ROUND(AVG(discount_amount), 2) AS discount, "
                "ROUND(AVG(total_amount + discount_amount), 2) AS before_discount FROM store.orders "
                f"WHERE status = 'completed' AND {during('ordered_at', period)}"
                for name, period in (("earlier", r.change.earlier), ("later", r.change.later)))
                + " ORDER BY period")
        averages = e[0]
        figures = [pick(f"{column}_{when}", label + when, Unit.MONEY, averages, row, column)
                   for column, label in (("discount", "average discount, "),
                                         ("before_discount", "average order before discount, "))
                   for row, when in enumerate(("earlier", "later"))]
        discount = float(cell(averages, 1, "discount")) - float(cell(averages, 0, "discount"))
        average = measured(r.change, "average_change")
        if not average or -discount / average < 0.5:
            return conclude(Verdict.RULED_OUT, "Discounts don't account for it. The average discount per "
                            "order went from {discount_earlier} to {discount_later}.", figures[:2])
        if len(e) == 1:
            earlier, later = (during("ordered_at", p) for p in (r.change.earlier, r.change.later))
            order = "DESC" if discount > 0 else "ASC"
            return query("Find the coupon behind the change in discounts",
                         f"SELECT coupon_code, COUNT(*) FILTER (WHERE {earlier}) AS earlier, "
                         f"COUNT(*) FILTER (WHERE {later}) AS later, COUNT(*) FILTER (WHERE {later}) "
                         f"- COUNT(*) FILTER (WHERE {earlier}) AS gap FROM store.orders "
                         f"WHERE status = 'completed' AND coupon_code IS NOT NULL "
                         f"AND (({earlier}) OR ({later})) GROUP BY coupon_code "
                         f"ORDER BY gap {order}, coupon_code")
        coupons = e[1]
        figures += [pick("coupon", "coupon", Unit.TEXT, coupons, 0, "coupon_code"),
                    pick("uses_earlier", "orders with this coupon, before", Unit.COUNT, coupons, 0, "earlier"),
                    pick("uses_later", "orders with this coupon, after", Unit.COUNT, coupons, 0, "later")]
        return conclude(Verdict.SUPPORTED, "The average discount per order went from {discount_earlier} to "
                        "{discount_later}. Orders with the coupon {coupon} went from {uses_earlier} to "
                        "{uses_later}. Before discounts, the average order went from "
                        "{before_discount_earlier} to {before_discount_later}.", figures)

    def _refunds(self, r: InvestigateRequest, e: list[Evidence]) -> InvestigateReply:
        earlier, later = (during("refunded_at", p) for p in (r.change.earlier, r.change.later))
        if not e:
            return query("Compare refunds by reason",
                         f"SELECT reason, COALESCE(SUM(amount) FILTER (WHERE {earlier}), 0) AS earlier, "
                         f"COALESCE(SUM(amount) FILTER (WHERE {later}), 0) AS later, "
                         f"COALESCE(SUM(amount) FILTER (WHERE {later}), 0) "
                         f"- COALESCE(SUM(amount) FILTER (WHERE {earlier}), 0) AS gap FROM store.refunds "
                         f"WHERE ({earlier}) OR ({later}) GROUP BY reason "
                         "ORDER BY gap DESC, reason")
        reasons = e[0]
        if not reasons.rows:
            return conclude(Verdict.NOT_SETTLED, "There were no refunds in either period.")
        totals = {when: sum(float(cell(reasons, n, when)) for n in range(len(reasons.rows)))
                  for when in ("earlier", "later")}
        figures = [FigureRequest(name=f"refunds_{when}", label=f"refunds, {when}", unit=Unit.MONEY,
                                 calculation=Calculation.SUM,
                                 inputs=[FigureInput(evidence=reasons.id, row=n, column=when)
                                         for n in range(len(reasons.rows))]) for when in totals]
        text = "Refunds went from {refunds_earlier} to {refunds_later}. They are not part of {metric}."
        text = text.replace("{metric}", r.metric.name)
        if not totals["earlier"] or totals["later"] / totals["earlier"] < 1.1:
            return conclude(Verdict.RULED_OUT, "Refunds didn't rise much. " + text, figures)
        if len(e) == 1:
            reason = cell(reasons, 0, "reason").replace("'", "''")
            return query("Find the products behind the reason that grew most",
                         "SELECT p.product_name, COUNT(DISTINCT r.refund_id) AS refunds "
                         "FROM store.refunds r JOIN store.order_items i ON i.order_id = r.order_id "
                         "JOIN store.products p ON p.product_id = i.product_id "
                         f"WHERE r.reason = '{reason}' AND {later} GROUP BY p.product_name "
                         "ORDER BY refunds DESC, p.product_name LIMIT 5")
        products = e[1]
        figures += [pick("reason", "reason that grew most", Unit.TEXT, reasons, 0, "reason"),
                    pick("reason_earlier", "refunds for it, before", Unit.MONEY, reasons, 0, "earlier"),
                    pick("reason_later", "refunds for it, after", Unit.MONEY, reasons, 0, "later"),
                    pick("product", "product refunded most for it", Unit.TEXT, products, 0, "product_name"),
                    pick("product_refunds", "refunds for it with this product", Unit.COUNT, products, 0,
                         "refunds")]
        return conclude(Verdict.SUPPORTED, text + " The reason that grew most is \"{reason}\", from "
                        "{reason_earlier} to {reason_later}. {product} was in {product_refunds} of the "
                        "orders refunded for it, more than any other product.", figures)

    def _marketing(self, r: InvestigateRequest, e: list[Evidence]) -> InvestigateReply:
        if not e:
            return query("Compare marketing spend", " UNION ALL ".join(
                f"SELECT '{name}' AS period, COALESCE(SUM(amount), 0) AS spend FROM store.marketing_spend "
                f"WHERE {during('spend_month', period)}"
                for name, period in (("earlier", r.change.earlier), ("later", r.change.later)))
                + " ORDER BY period")
        figures = [pick(f"spend_{when}", f"marketing spend, {when}", Unit.MONEY, e[0], row, "spend")
                   for row, when in enumerate(("earlier", "later"))]
        before, after = (float(cell(e[0], row, "spend")) for row in (0, 1))
        if before and abs(after / before - 1) < 0.05:
            return conclude(Verdict.RULED_OUT, "Marketing spend hardly changed. It went from "
                            "{spend_earlier} to {spend_later}.", figures)
        return conclude(Verdict.NOT_SETTLED, "Marketing spend went from {spend_earlier} to {spend_later}, "
                        "but the data doesn't show whether that changed the number of orders.", figures)

    # --- 4. Review ---

    def _review(self, r: ReviewRequest) -> ReviewReply:
        """A simple stand-in: every query on the orders table must leave out cancelled orders."""
        queries = {e.id: e.sql.replace('"', "") for e in r.evidence if e.ok}
        return ReviewReply(problems=[
            ReviewProblem(hypothesis=f.hypothesis.id,
                          problem="A query behind this counts cancelled orders too.")
            for f in r.findings
            if any("store.orders" in queries.get(id, "") and "status = 'completed'" not in queries[id]
                   for id in f.evidence)])

    # --- 5. Write ---

    def _write(self, r: WriteRequest) -> WriteReply:
        fell = r.change.direction == Direction.FELL
        labels = {f.name: f.label.split(",")[0] for f in r.change.figures}
        return WriteReply(
            headline=f"{r.change.metric.capitalize()} {'fell' if fell else 'rose'} by "
                     "{total_change|size} in {period_later}, from {total_earlier} to {total_later}.",
            summary=f"{labels['count_earlier'].capitalize()} went from {{count_earlier}} to "
                    "{count_later}, which accounts for {from_count} of the change. The "
                    f"{labels['average_earlier']} went from {{average_earlier}} to {{average_later}}, "
                    "which accounts for {from_average}.")


def during(column: str, period: Period) -> str:
    return f"{column} >= DATE '{period.first_day}' AND {column} < DATE '{period.day_after}'"


def measured(change: Change, name: str) -> float:
    figure: Figure = next(f for f in change.figures if f.name == name)
    return float(figure.value)


def cell(evidence: Evidence, row: int, column: str):
    return evidence.rows[row][evidence.columns.index(column)]


def pick(name: str, label: str, unit: Unit, evidence: Evidence, row: int, column: str) -> FigureRequest:
    return FigureRequest(name=name, label=label, unit=unit, calculation=Calculation.CELL,
                         inputs=[FigureInput(evidence=evidence.id, row=row, column=column)])


def named(figure: str) -> FigureInput:
    return FigureInput(figure=figure)


def query(purpose: str, sql: str) -> InvestigateReply:
    return InvestigateReply(query=Query(purpose=purpose, sql=sql))


def conclude(verdict: Verdict, text: str, figures: list[FigureRequest] | None = None,
             evidence: list[str] | None = None) -> InvestigateReply:
    return InvestigateReply(conclusion=Conclusion(verdict=verdict, explanation=text,
                                                  figures=figures or [], evidence=evidence or []))

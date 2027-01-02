"""Written by contracts/generate.py from contracts/messages.yaml. Don't edit it by hand."""

from __future__ import annotations

from enum import StrEnum
from typing import Any

from pydantic import BaseModel, ConfigDict


class Message(BaseModel):
    model_config = ConfigDict(extra="forbid")


class QuestionKind(StrEnum):
    EXPLAIN_CHANGE = "EXPLAIN_CHANGE"
    CLARIFY = "CLARIFY"
    CANNOT_ANSWER = "CANNOT_ANSWER"


class Direction(StrEnum):
    FELL = "FELL"
    ROSE = "ROSE"
    UNKNOWN = "UNKNOWN"


class Part(StrEnum):
    COUNT = "COUNT"
    AVERAGE = "AVERAGE"
    SEPARATE = "SEPARATE"


class Verdict(StrEnum):
    SUPPORTED = "SUPPORTED"
    RULED_OUT = "RULED_OUT"
    NOT_SETTLED = "NOT_SETTLED"


class Unit(StrEnum):
    COUNT = "COUNT"
    MONEY = "MONEY"
    PERCENT = "PERCENT"
    DATE = "DATE"
    TEXT = "TEXT"


class Calculation(StrEnum):
    CELL = "CELL"
    SUM = "SUM"
    DIFFERENCE = "DIFFERENCE"
    SHARE = "SHARE"
    PERCENT_CHANGE = "PERCENT_CHANGE"


class Outcome(StrEnum):
    COMPLETE = "COMPLETE"
    PARTIAL = "PARTIAL"
    CANT_ANSWER = "CANT_ANSWER"
    FAILED = "FAILED"


class Column(Message):
    name: str
    about: str


class Table(Message):
    name: str
    about: str
    columns: list[Column]
    joins: list[str]


class Metric(Message):
    """The approved definition of a business number. The backend owns these; the AI can't change
    them."""

    name: str
    also_called: list[str]
    version: int
    meaning: str
    table: str
    only_rows_where: str
    time_column: str
    total: str
    count_name: str
    average_name: str


class Period(Message):
    """day_after is the first day that is not included, which is easier to use in SQL."""

    name: str
    first_day: str
    last_day: str
    day_after: str


class Figure(Message):
    """A number that code worked out from stored evidence. "shown" is ready for people to read."""

    name: str
    label: str
    unit: Unit
    value: str
    shown: str
    how: str
    evidence: list[str]


class Change(Message):
    """The measured change, and how much of it the count and the average account for."""

    metric: str
    earlier: Period
    later: Period
    direction: Direction
    figures: list[Figure]


class Evidence(Message):
    """One query and the start of its result. The full result stays in the evidence store."""

    id: str
    purpose: str
    sql: str
    ok: bool
    problem: str | None = None
    ran_at: str | None = None
    columns: list[str]
    rows: list[list[Any]]
    row_count: int
    cut_off: bool


class Clarification(Message):
    question: str
    answer: str


class UnderstandRequest(Message):
    question: str
    today: str
    clarifications: list[Clarification]
    metrics: list[Metric]


class UnderstandReply(Message):
    kind: QuestionKind
    metric: str | None = None
    asked_direction: Direction
    first_day: str | None = None
    last_day: str | None = None
    compare_first_day: str | None = None
    compare_last_day: str | None = None
    ask_person: str | None = None
    missing_data: str | None = None
    assumptions: list[str]
    ai: str | None = None


class Hypothesis(Message):
    """part says what it would explain. COUNT is fewer or more of them, AVERAGE is a lower or
    higher average, and SEPARATE is worth knowing but not part of the metric."""

    id: str
    statement: str
    part: Part


class PlanRequest(Message):
    question: str
    metric: Metric
    change: Change
    tables: list[Table]


class PlanReply(Message):
    hypotheses: list[Hypothesis]


class FigureInput(Message):
    """Either one cell of a result (evidence, row and column; the first row is 0) or the name of an
    earlier figure."""

    evidence: str | None = None
    row: int | None = None
    column: str | None = None
    figure: str | None = None


class FigureRequest(Message):
    """A figure the AI wants to mention. It says where the number comes from and never types the
    number. DIFFERENCE is first minus second. SHARE is first as a percent of second.
    PERCENT_CHANGE is from first to second."""

    name: str
    label: str
    unit: Unit
    calculation: Calculation
    inputs: list[FigureInput]


class Query(Message):
    purpose: str
    sql: str


class Conclusion(Message):
    """Figures appear in the explanation by name, such as {south_fall}."""

    verdict: Verdict
    explanation: str
    figures: list[FigureRequest]
    evidence: list[str]


class InvestigateRequest(Message):
    question: str
    metric: Metric
    change: Change
    hypothesis: Hypothesis
    tables: list[Table]
    evidence: list[Evidence]
    queries_left: int
    problems: list[str]


class InvestigateReply(Message):
    """Exactly one of the two is filled in."""

    query: Query | None = None
    conclusion: Conclusion | None = None


class Finding(Message):
    hypothesis: Hypothesis
    verdict: Verdict
    explanation: str
    figures: list[Figure]
    evidence: list[str]
    note: str | None = None


class ReviewRequest(Message):
    question: str
    metric: Metric
    change: Change
    tables: list[Table]
    findings: list[Finding]
    evidence: list[Evidence]


class ReviewProblem(Message):
    hypothesis: str
    problem: str


class ReviewReply(Message):
    problems: list[ReviewProblem]


class WriteRequest(Message):
    question: str
    change: Change
    findings: list[Finding]
    problems: list[str]


class WriteReply(Message):
    """Both texts name figures, such as {total_later}. {total_change|size} leaves out the minus
    sign."""

    headline: str
    summary: str


class EvidenceNote(Message):
    id: str
    purpose: str
    sql: str
    ok: bool
    problem: str | None = None
    ran_at: str | None = None
    row_count: int
    cut_off: bool


class Report(Message):
    question: str
    outcome: Outcome
    headline: str
    summary: str
    assumptions: list[str]
    metric: Metric | None = None
    change: Change | None = None
    findings: list[Finding]
    unfinished: list[str]
    evidence: list[EvidenceNote]
    ai: str

package dev.querymind.backend.messages;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Written by contracts/generate.py from contracts/messages.yaml. Don't edit it by hand. */
public final class Messages {

    private Messages() {
    }

    public enum QuestionKind {
        EXPLAIN_CHANGE, CLARIFY, CANNOT_ANSWER
    }

    public enum Direction {
        FELL, ROSE, UNKNOWN
    }

    public enum Part {
        COUNT, AVERAGE, SEPARATE
    }

    public enum Verdict {
        SUPPORTED, RULED_OUT, NOT_SETTLED
    }

    public enum Unit {
        COUNT, MONEY, PERCENT, DATE, TEXT
    }

    public enum Calculation {
        CELL, SUM, DIFFERENCE, SHARE, PERCENT_CHANGE
    }

    public enum Outcome {
        COMPLETE, PARTIAL, CANT_ANSWER, FAILED
    }

    public record Column(
            @JsonProperty("name") String name,
            @JsonProperty("about") String about) {
    }

    public record Table(
            @JsonProperty("name") String name,
            @JsonProperty("about") String about,
            @JsonProperty("columns") List<Column> columns,
            @JsonProperty("joins") List<String> joins) {
    }

    /**
     * The approved definition of a business number. The backend owns these; the AI can't change
     * them.
     */
    public record Metric(
            @JsonProperty("name") String name,
            @JsonProperty("also_called") List<String> alsoCalled,
            @JsonProperty("version") Integer version,
            @JsonProperty("meaning") String meaning,
            @JsonProperty("table") String table,
            @JsonProperty("only_rows_where") String onlyRowsWhere,
            @JsonProperty("time_column") String timeColumn,
            @JsonProperty("total") String total,
            @JsonProperty("count_name") String countName,
            @JsonProperty("average_name") String averageName) {
    }

    /**
     * day_after is the first day that is not included, which is easier to use in SQL.
     */
    public record Period(
            @JsonProperty("name") String name,
            @JsonProperty("first_day") String firstDay,
            @JsonProperty("last_day") String lastDay,
            @JsonProperty("day_after") String dayAfter) {
    }

    /**
     * A number that code worked out from stored evidence. "shown" is ready for people to read.
     */
    public record Figure(
            @JsonProperty("name") String name,
            @JsonProperty("label") String label,
            @JsonProperty("unit") Unit unit,
            @JsonProperty("value") String value,
            @JsonProperty("shown") String shown,
            @JsonProperty("how") String how,
            @JsonProperty("evidence") List<String> evidence) {
    }

    /**
     * The measured change, and how much of it the count and the average account for.
     */
    public record Change(
            @JsonProperty("metric") String metric,
            @JsonProperty("earlier") Period earlier,
            @JsonProperty("later") Period later,
            @JsonProperty("direction") Direction direction,
            @JsonProperty("figures") List<Figure> figures) {
    }

    /**
     * One query and the start of its result. The full result stays in the evidence store.
     */
    public record Evidence(
            @JsonProperty("id") String id,
            @JsonProperty("purpose") String purpose,
            @JsonProperty("sql") String sql,
            @JsonProperty("ok") Boolean ok,
            @JsonProperty("problem") String problem,
            @JsonProperty("ran_at") String ranAt,
            @JsonProperty("columns") List<String> columns,
            @JsonProperty("rows") List<List<Object>> rows,
            @JsonProperty("row_count") Integer rowCount,
            @JsonProperty("cut_off") Boolean cutOff) {
    }

    public record Clarification(
            @JsonProperty("question") String question,
            @JsonProperty("answer") String answer) {
    }

    public record UnderstandRequest(
            @JsonProperty("question") String question,
            @JsonProperty("today") String today,
            @JsonProperty("clarifications") List<Clarification> clarifications,
            @JsonProperty("metrics") List<Metric> metrics) {
    }

    public record UnderstandReply(
            @JsonProperty("kind") QuestionKind kind,
            @JsonProperty("metric") String metric,
            @JsonProperty("asked_direction") Direction askedDirection,
            @JsonProperty("first_day") String firstDay,
            @JsonProperty("last_day") String lastDay,
            @JsonProperty("compare_first_day") String compareFirstDay,
            @JsonProperty("compare_last_day") String compareLastDay,
            @JsonProperty("ask_person") String askPerson,
            @JsonProperty("missing_data") String missingData,
            @JsonProperty("assumptions") List<String> assumptions,
            @JsonProperty("ai") String ai) {
    }

    /**
     * part says what it would explain. COUNT is fewer or more of them, AVERAGE is a lower or
     * higher average, and SEPARATE is worth knowing but not part of the metric.
     */
    public record Hypothesis(
            @JsonProperty("id") String id,
            @JsonProperty("statement") String statement,
            @JsonProperty("part") Part part) {
    }

    public record PlanRequest(
            @JsonProperty("question") String question,
            @JsonProperty("metric") Metric metric,
            @JsonProperty("change") Change change,
            @JsonProperty("tables") List<Table> tables) {
    }

    public record PlanReply(
            @JsonProperty("hypotheses") List<Hypothesis> hypotheses) {
    }

    /**
     * Either one cell of a result (evidence, row and column; the first row is 0) or the name of an
     * earlier figure.
     */
    public record FigureInput(
            @JsonProperty("evidence") String evidence,
            @JsonProperty("row") Integer row,
            @JsonProperty("column") String column,
            @JsonProperty("figure") String figure) {
    }

    /**
     * A figure the AI wants to mention. It says where the number comes from and never types the
     * number. DIFFERENCE is first minus second. SHARE is first as a percent of second.
     * PERCENT_CHANGE is from first to second.
     */
    public record FigureRequest(
            @JsonProperty("name") String name,
            @JsonProperty("label") String label,
            @JsonProperty("unit") Unit unit,
            @JsonProperty("calculation") Calculation calculation,
            @JsonProperty("inputs") List<FigureInput> inputs) {
    }

    public record Query(
            @JsonProperty("purpose") String purpose,
            @JsonProperty("sql") String sql) {
    }

    /**
     * Figures appear in the explanation by name, such as {south_fall}.
     */
    public record Conclusion(
            @JsonProperty("verdict") Verdict verdict,
            @JsonProperty("explanation") String explanation,
            @JsonProperty("figures") List<FigureRequest> figures,
            @JsonProperty("evidence") List<String> evidence) {
    }

    public record InvestigateRequest(
            @JsonProperty("question") String question,
            @JsonProperty("metric") Metric metric,
            @JsonProperty("change") Change change,
            @JsonProperty("hypothesis") Hypothesis hypothesis,
            @JsonProperty("tables") List<Table> tables,
            @JsonProperty("evidence") List<Evidence> evidence,
            @JsonProperty("queries_left") Integer queriesLeft,
            @JsonProperty("problems") List<String> problems) {
    }

    /**
     * Exactly one of the two is filled in.
     */
    public record InvestigateReply(
            @JsonProperty("query") Query query,
            @JsonProperty("conclusion") Conclusion conclusion) {
    }

    public record Finding(
            @JsonProperty("hypothesis") Hypothesis hypothesis,
            @JsonProperty("verdict") Verdict verdict,
            @JsonProperty("explanation") String explanation,
            @JsonProperty("figures") List<Figure> figures,
            @JsonProperty("evidence") List<String> evidence,
            @JsonProperty("note") String note) {
    }

    public record ReviewRequest(
            @JsonProperty("question") String question,
            @JsonProperty("metric") Metric metric,
            @JsonProperty("change") Change change,
            @JsonProperty("tables") List<Table> tables,
            @JsonProperty("findings") List<Finding> findings,
            @JsonProperty("evidence") List<Evidence> evidence) {
    }

    public record ReviewProblem(
            @JsonProperty("hypothesis") String hypothesis,
            @JsonProperty("problem") String problem) {
    }

    public record ReviewReply(
            @JsonProperty("problems") List<ReviewProblem> problems) {
    }

    public record WriteRequest(
            @JsonProperty("question") String question,
            @JsonProperty("change") Change change,
            @JsonProperty("findings") List<Finding> findings,
            @JsonProperty("problems") List<String> problems) {
    }

    /**
     * Both texts name figures, such as {total_later}. {total_change|size} leaves out the minus
     * sign.
     */
    public record WriteReply(
            @JsonProperty("headline") String headline,
            @JsonProperty("summary") String summary) {
    }

    public record EvidenceNote(
            @JsonProperty("id") String id,
            @JsonProperty("purpose") String purpose,
            @JsonProperty("sql") String sql,
            @JsonProperty("ok") Boolean ok,
            @JsonProperty("problem") String problem,
            @JsonProperty("ran_at") String ranAt,
            @JsonProperty("row_count") Integer rowCount,
            @JsonProperty("cut_off") Boolean cutOff) {
    }

    public record Report(
            @JsonProperty("question") String question,
            @JsonProperty("outcome") Outcome outcome,
            @JsonProperty("headline") String headline,
            @JsonProperty("summary") String summary,
            @JsonProperty("assumptions") List<String> assumptions,
            @JsonProperty("metric") Metric metric,
            @JsonProperty("change") Change change,
            @JsonProperty("findings") List<Finding> findings,
            @JsonProperty("unfinished") List<String> unfinished,
            @JsonProperty("evidence") List<EvidenceNote> evidence,
            @JsonProperty("ai") String ai) {
    }
}

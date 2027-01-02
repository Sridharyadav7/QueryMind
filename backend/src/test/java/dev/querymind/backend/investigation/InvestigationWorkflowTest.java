package dev.querymind.backend.investigation;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import dev.querymind.backend.messages.Messages.Calculation;
import dev.querymind.backend.messages.Messages.Conclusion;
import dev.querymind.backend.messages.Messages.Direction;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Figure;
import dev.querymind.backend.messages.Messages.FigureInput;
import dev.querymind.backend.messages.Messages.FigureRequest;
import dev.querymind.backend.messages.Messages.Hypothesis;
import dev.querymind.backend.messages.Messages.InvestigateReply;
import dev.querymind.backend.messages.Messages.InvestigateRequest;
import dev.querymind.backend.messages.Messages.Metric;
import dev.querymind.backend.messages.Messages.Outcome;
import dev.querymind.backend.messages.Messages.Part;
import dev.querymind.backend.messages.Messages.PlanReply;
import dev.querymind.backend.messages.Messages.PlanRequest;
import dev.querymind.backend.messages.Messages.Query;
import dev.querymind.backend.messages.Messages.QuestionKind;
import dev.querymind.backend.messages.Messages.Report;
import dev.querymind.backend.messages.Messages.ReviewProblem;
import dev.querymind.backend.messages.Messages.ReviewReply;
import dev.querymind.backend.messages.Messages.ReviewRequest;
import dev.querymind.backend.messages.Messages.Table;
import dev.querymind.backend.messages.Messages.UnderstandReply;
import dev.querymind.backend.messages.Messages.UnderstandRequest;
import dev.querymind.backend.messages.Messages.Unit;
import dev.querymind.backend.messages.Messages.Verdict;
import dev.querymind.backend.messages.Messages.WriteReply;
import dev.querymind.backend.messages.Messages.WriteRequest;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowClientOptions;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestEnvironmentOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the real workflow on an in-memory Temporal, with an AI that can be told to misbehave. */
class InvestigationWorkflowTest {

    private static final Start START = new Start("i1", "demo-store", "sridhar", "analyst", "demo-store-sales",
            "Why did revenue fall in December?");
    private static final Metric REVENUE = new Metric("revenue", List.of("sales"), 3, "Value of orders",
            "store.orders", "status = 'completed'", "ordered_at", "total_amount", "completed orders",
            "average order value");

    private final FakeAi ai = new FakeAi();
    private final FakeData data = new FakeData();
    private TestWorkflowEnvironment temporal;

    @BeforeEach
    void start() {
        temporal = TestWorkflowEnvironment.newInstance(TestEnvironmentOptions.newBuilder()
                .setWorkflowClientOptions(WorkflowClientOptions.newBuilder()
                        .setDataConverter(TemporalConnection.dataConverter()).build()).build());
        Worker java = temporal.newWorker(InvestigationWorkflow.TASK_QUEUE);
        java.registerWorkflowImplementationTypes(InvestigationWorkflowImpl.class);
        java.registerActivitiesImplementations(data);
        temporal.newWorker(AiActivities.TASK_QUEUE).registerActivitiesImplementations(ai);
        temporal.start();
    }

    @AfterEach
    void stop() {
        temporal.close();
    }

    @Test
    void splitsTheFallWithTheFixedMethodAndLinksEveryFigure() {
        Report report = workflow().investigate(START);
        assertThat(report.outcome()).as(report.toString()).isEqualTo(Outcome.COMPLETE);
        assertThat(report.headline()).isEqualTo("Revenue fell by ₹12,00,000.");
        assertThat(shown(report, "from_count")).isEqualTo("-₹10,00,000");
        assertThat(shown(report, "from_average")).isEqualTo("-₹2,00,000");
        assertThat(shown(report, "unexplained")).isEqualTo("₹0");
        assertThat(report.metric().version()).isEqualTo(3);
        assertThat(report.findings()).singleElement().satisfies(f -> {
            assertThat(f.verdict()).isEqualTo(Verdict.SUPPORTED);
            assertThat(f.explanation()).isEqualTo("The South lost 990 orders.");
        });
        assertThat(report.evidence()).extracting(e -> e.id()).containsExactly("measure", "q1");
        assertThat(data.saved).isEqualTo(report);
    }

    @Test
    void saysSoWhenRevenueActuallyRose() {
        data.later = List.of("later", 5_500, 5_600_000);
        Report report = workflow().investigate(START);
        assertThat(report.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(report.headline()).contains("rose", "no fall to explain");
        assertThat(report.findings()).isEmpty();
    }

    @Test
    void neverInventsADefinition() {
        ai.metric = "profit";
        Report report = workflow().investigate(START);
        assertThat(report.outcome()).isEqualTo(Outcome.CANT_ANSWER);
        assertThat(report.summary()).contains("no approved definition of \"profit\"");
        assertThat(data.queries).isEmpty();
    }

    @Test
    void asksThePersonBeforeRunningAnyQuery() {
        ai.understand = r -> r.clarifications().isEmpty()
                ? new UnderstandReply(QuestionKind.CLARIFY, null, null, null, null, null, null,
                        "Which period?", null, List.of(), "fake")
                : ai.december();
        InvestigationWorkflow workflow = workflow();
        WorkflowClient.start(workflow::investigate, START);
        while (data.asked == null) {
            Thread.onSpinWait();
        }
        assertThat(data.queries).isEmpty();
        workflow.answer("December");
        Report report = temporal.getWorkflowClient().newUntypedWorkflowStub("i1").getResult(Report.class);
        assertThat(report.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(report.assumptions()).contains("You answered \"December\" to \"Which period?\"");
    }

    @Test
    void stopsWaitingAfterADayWithoutAnAnswer() {
        ai.understand = r -> new UnderstandReply(QuestionKind.CLARIFY, null, null, null, null, null, null,
                "Which period?", null, List.of(), "fake");
        assertThat(workflow().investigate(START).outcome()).isEqualTo(Outcome.CANT_ANSWER);
    }

    @Test
    void letsTheAiFixATypedNumberButNeverShowsIt() {
        ai.conclude = r -> r.problems().isEmpty() ? conclusion("The South lost 12345 orders.")
                : conclusion("The South lost {gap|size} orders.");
        assertThat(workflow().investigate(START).findings().getFirst().verdict()).isEqualTo(Verdict.SUPPORTED);

        ai.conclude = r -> conclusion("The South lost 12345 orders.");
        Report report = workflow("i2").investigate(START);
        assertThat(report.findings().getFirst().verdict()).isEqualTo(Verdict.NOT_SETTLED);
        assertThat(report.outcome()).isEqualTo(Outcome.CANT_ANSWER);
        assertThat(report.toString()).doesNotContain("12345");
    }

    @Test
    void stopsAnAiThatNeverStopsAskingForQueries() {
        ai.conclude = r -> new InvestigateReply(new Query("more", "SELECT 1"), null);
        Report report = workflow().investigate(START);
        assertThat(report.findings().getFirst().verdict()).isEqualTo(Verdict.NOT_SETTLED);
        assertThat(data.queries).hasSizeLessThanOrEqualTo(7);
    }

    @Test
    void theReviewCanOnlyWeakenAFinding() {
        ai.review = new ReviewReply(List.of(new ReviewProblem("h1", "Counts cancelled orders."),
                new ReviewProblem("h9", "Unknown.")));
        Report report = workflow().investigate(START);
        assertThat(report.findings()).singleElement()
                .satisfies(f -> assertThat(f.verdict()).isEqualTo(Verdict.NOT_SETTLED));
        assertThat(report.unfinished().toString()).contains("Counts cancelled orders.");
    }

    @Test
    void usesPlainWordsWhenTheAisReportFailsTheChecks() {
        ai.headline = "Revenue fell by 99 crore.";
        Report report = workflow().investigate(START);
        assertThat(report.headline()).isEqualTo("Revenue went from ₹50,00,000 to ₹38,00,000.");
    }

    @Test
    void endsWithAClearReasonWhenTheAiIsDown() {
        ai.understand = r -> {
            throw new IllegalStateException("down");
        };
        Report report = workflow().investigate(START);
        assertThat(report.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(report.summary()).contains("AI worker");
    }

    private InvestigationWorkflow workflow() {
        return workflow("i1");
    }

    private InvestigationWorkflow workflow(String id) {
        return temporal.getWorkflowClient().newWorkflowStub(InvestigationWorkflow.class,
                WorkflowOptions.newBuilder().setWorkflowId(id)
                        .setTaskQueue(InvestigationWorkflow.TASK_QUEUE).build());
    }

    private static String shown(Report report, String figure) {
        return report.change().figures().stream().filter(f -> f.name().equals(figure))
                .map(Figure::shown).findFirst().orElseThrow();
    }

    private static InvestigateReply conclusion(String text) {
        return new InvestigateReply(null, new Conclusion(Verdict.SUPPORTED, text, List.of(new FigureRequest("gap",
                "fewer orders", Unit.COUNT, Calculation.DIFFERENCE,
                List.of(new FigureInput("q1", 0, "later", null), new FigureInput("q1", 0, "earlier", null)))),
                List.of("q1")));
    }

    public static class FakeAi implements AiActivities {
        String metric = "revenue";
        String headline = "Revenue fell by {total_change|size}.";
        ReviewReply review = new ReviewReply(List.of());
        Function<UnderstandRequest, UnderstandReply> understand = r -> december();
        Function<InvestigateRequest, InvestigateReply> conclude = r -> conclusion("The South lost {gap|size} orders.");

        UnderstandReply december() {
            return new UnderstandReply(QuestionKind.EXPLAIN_CHANGE, metric, Direction.FELL, "2025-12-01",
                    "2025-12-31", null, null, null, null, List.of(), "fake");
        }

        @Override
        public UnderstandReply understand(UnderstandRequest request) {
            return understand.apply(request);
        }

        @Override
        public PlanReply plan(PlanRequest request) {
            return new PlanReply(List.of(new Hypothesis("", "Orders fell in the South", Part.COUNT)));
        }

        @Override
        public InvestigateReply investigate(InvestigateRequest request) {
            return request.evidence().isEmpty()
                    ? new InvestigateReply(new Query("orders by region", "SELECT region"), null)
                    : conclude.apply(request);
        }

        @Override
        public ReviewReply review(ReviewRequest request) {
            return review;
        }

        @Override
        public WriteReply write(WriteRequest request) {
            return new WriteReply(headline, "Fewer orders account for {from_count|size}.");
        }
    }

    public static class FakeData implements DataActivities {
        final List<String> queries = new ArrayList<>();
        List<Object> later = List.of("later", 4_000, new BigDecimal("3800000.00"));
        volatile String asked;
        Report saved;

        @Override
        public Definitions definitions(Start start) {
            return new Definitions("₹", "Asia/Kolkata", List.of(REVENUE));
        }

        @Override
        public List<Table> findTables(Start start, String text, String metricTable) {
            return List.of(new Table("store.orders", "", List.of(), List.of()));
        }

        @Override
        public Evidence query(Start start, String id, String purpose, String sql) {
            queries.add(sql);
            return id.equals("measure")
                    ? new Evidence(id, purpose, sql, true, null, "now", List.of("period", "item_count", "total"),
                            List.of(List.of("earlier", 5_000, new BigDecimal("5000000.00")), later), 2, false)
                    : new Evidence(id, purpose, sql, true, null, "now", List.of("region", "earlier", "later"),
                            List.of(List.of("South", 1_500, 510)), 1, false);
        }

        @Override
        public void step(Start start, String message) {
        }

        @Override
        public void askPerson(Start start, String question) {
            asked = question;
        }

        @Override
        public void finish(Start start, Report report) {
            saved = report;
        }
    }
}

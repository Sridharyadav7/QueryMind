package dev.querymind.backend.investigation;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import dev.querymind.backend.investigation.DataActivities.Definitions;
import dev.querymind.backend.messages.Messages.Change;
import dev.querymind.backend.messages.Messages.Clarification;
import dev.querymind.backend.messages.Messages.Direction;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.EvidenceNote;
import dev.querymind.backend.messages.Messages.Figure;
import dev.querymind.backend.messages.Messages.Finding;
import dev.querymind.backend.messages.Messages.Hypothesis;
import dev.querymind.backend.messages.Messages.InvestigateReply;
import dev.querymind.backend.messages.Messages.InvestigateRequest;
import dev.querymind.backend.messages.Messages.Metric;
import dev.querymind.backend.messages.Messages.Outcome;
import dev.querymind.backend.messages.Messages.PlanRequest;
import dev.querymind.backend.messages.Messages.QuestionKind;
import dev.querymind.backend.messages.Messages.Report;
import dev.querymind.backend.messages.Messages.ReviewProblem;
import dev.querymind.backend.messages.Messages.ReviewRequest;
import dev.querymind.backend.messages.Messages.Table;
import dev.querymind.backend.messages.Messages.UnderstandReply;
import dev.querymind.backend.messages.Messages.UnderstandRequest;
import dev.querymind.backend.messages.Messages.Verdict;
import dev.querymind.backend.messages.Messages.WriteReply;
import dev.querymind.backend.messages.Messages.WriteRequest;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.workflow.Workflow;

/**
 * One investigation, in five fixed stages: understand, plan, investigate, verify, report. Temporal
 * remembers each finished step. The AI chooses what to look at; this code decides everything else.
 *
 * <p>Temporal replays this code after a crash, so it must not read the clock, use random numbers or
 * call anything directly. All of that goes through Workflow and the activities.
 */
public class InvestigationWorkflowImpl implements InvestigationWorkflow {

    static final int MOST_QUERIES = 40;
    static final int MOST_AI_CALLS = 40;
    /** Kept back so that the review and the report can still be written. */
    private static final int AI_CALLS_TO_FINISH = 3;
    private static final int MOST_HYPOTHESES = 6;
    private static final int QUERIES_PER_HYPOTHESIS = 6;
    private static final int MOST_CORRECTIONS = 2;
    private static final int MOST_CLARIFICATIONS = 2;
    private static final Duration WAIT_FOR_PERSON = Duration.ofDays(1);

    private final AiActivities ai = Workflow.newActivityStub(AiActivities.class,
            ActivityOptions.newBuilder().setTaskQueue(AiActivities.TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofMinutes(5))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(12))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(3).build()).build());
    private final DataActivities data = Workflow.newActivityStub(DataActivities.class,
            ActivityOptions.newBuilder().setStartToCloseTimeout(Duration.ofSeconds(60))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(4)
                            .setInitialInterval(Duration.ofSeconds(2)).build()).build());

    private final Deque<String> answers = new ArrayDeque<>();
    private final List<Evidence> evidence = new ArrayList<>();
    private final List<String> assumptions = new ArrayList<>();
    private final List<String> unfinished = new ArrayList<>();
    private final Map<String, Figure> measured = new LinkedHashMap<>();
    private Start start;
    private Formatter format;
    private int aiCalls;
    private String aiName = "unknown";

    /** Ends the investigation early with an honest "can't answer". */
    private static final class CannotAnswer extends RuntimeException {
        CannotAnswer(String message) {
            super(message);
        }
    }

    @Override
    public void answer(String text) {
        answers.add(text);
    }

    @Override
    public Report investigate(Start start) {
        this.start = start;
        Report report;
        try {
            report = run();
        } catch (CannotAnswer e) {
            report = report(Outcome.CANT_ANSWER, "I can't answer this.", e.getMessage(), null, null, List.of());
        } catch (ActivityFailure e) {
            boolean aiFailed = e.getActivityType() != null
                    && List.of("understand", "plan", "investigate", "review", "write")
                            .contains(e.getActivityType());
            report = report(Outcome.FAILED, "The investigation couldn't finish.",
                    aiFailed ? "The AI worker didn't answer, even after trying again."
                            : "A part of QueryMind or the database couldn't be reached, even after trying again.",
                    null, null, List.of());
        } catch (IllegalStateException e) { // one of our own checks failed; Temporal would retry forever
            report = report(Outcome.FAILED, "The investigation couldn't finish.", e.getMessage(), null,
                    null, List.of());
        }
        data.finish(start, report);
        return report;
    }

    private Report run() {
        // 1. Understand
        data.step(start, "Reading the question");
        Definitions definitions = data.definitions(start);
        format = new Formatter(definitions.currency());
        LocalDate today = LocalDate.ofInstant(Instant.ofEpochMilli(Workflow.currentTimeMillis()),
                ZoneId.of(definitions.timeZone()));
        UnderstandReply understood = understand(definitions, today);
        Metric metric = metric(understood.metric(), definitions.metrics());
        Periods periods;
        try {
            periods = Periods.from(understood, today);
        } catch (IllegalArgumentException e) {
            throw new CannotAnswer(e.getMessage());
        }
        assumptions.addAll(periods.assumptions());
        assumptions.add("\"" + capital(metric.name()) + "\" means: " + metric.meaning()
                + " (definition version " + metric.version() + ").");

        // 2. Measure first, then plan
        data.step(start, "Measuring " + metric.name() + " for " + periods.earlier().name() + " and "
                + periods.later().name());
        Change change = measure(metric, periods);
        Optional<Report> nothingToExplain = nothingToExplain(understood.askedDirection(), metric, change);
        if (nothingToExplain.isPresent()) {
            return nothingToExplain.get();
        }
        List<Hypothesis> hypotheses = plan(metric, change);

        // 3. Investigate, one explanation at a time
        List<Finding> findings = new ArrayList<>();
        for (Hypothesis hypothesis : hypotheses) {
            data.step(start, "Checking: " + hypothesis.statement());
            findings.add(investigate(hypothesis, metric, change));
        }

        // 4. Verify
        data.step(start, "Reviewing the findings");
        findings = review(findings, metric, change);

        // 5. Report
        data.step(start, "Writing the report");
        boolean explained = findings.stream().anyMatch(f -> f.verdict() == Verdict.SUPPORTED);
        if (!explained) {
            unfinished.add("None of the explanations we checked is supported by the data.");
        }
        Outcome outcome = !explained ? Outcome.CANT_ANSWER
                : unfinished.isEmpty() ? Outcome.COMPLETE : Outcome.PARTIAL;
        WriteReply words = write(change, findings);
        return report(outcome, words.headline(), words.summary(), metric, change, findings);
    }

    private UnderstandReply understand(Definitions definitions, LocalDate today) {
        List<Clarification> clarifications = new ArrayList<>();
        while (true) {
            aiCalls++;
            UnderstandReply reply = ai.understand(new UnderstandRequest(start.question(), today.toString(),
                    List.copyOf(clarifications), definitions.metrics()));
            if (reply.ai() != null) {
                aiName = reply.ai();
            }
            if (reply.kind() == QuestionKind.CANNOT_ANSWER) {
                throw new CannotAnswer(reply.missingData() == null
                        ? "The connected data can't show this." : reply.missingData());
            }
            if (reply.kind() == QuestionKind.EXPLAIN_CHANGE) {
                if (reply.assumptions() != null) {
                    assumptions.addAll(reply.assumptions());
                }
                clarifications.forEach(c -> assumptions.add("You answered \"" + c.answer() + "\" to \""
                        + c.question() + "\""));
                return reply;
            }
            if (reply.askPerson() == null || clarifications.size() == MOST_CLARIFICATIONS) {
                throw new CannotAnswer("The question can mean several things. Please name a metric, such "
                        + "as revenue, and a period, such as December.");
            }
            answers.clear(); // an answer sent twice must not count for the next question
            data.askPerson(start, reply.askPerson());
            if (!Workflow.await(WAIT_FOR_PERSON, () -> !answers.isEmpty())) {
                throw new CannotAnswer("I needed an answer to this first: " + reply.askPerson());
            }
            clarifications.add(new Clarification(reply.askPerson(), answers.poll()));
            data.step(start, "Thanks, carrying on");
        }
    }

    /** Requirement F8: without an approved definition we say so and never make one up. */
    private static Metric metric(String name, List<Metric> metrics) {
        return metrics.stream()
                .filter(m -> m.name().equalsIgnoreCase(name)
                        || m.alsoCalled().stream().anyMatch(other -> other.equalsIgnoreCase(name)))
                .findFirst()
                .orElseThrow(() -> new CannotAnswer("There is no approved definition of \"" + name
                        + "\". Defined so far: "
                        + metrics.stream().map(Metric::name).collect(Collectors.joining(", ")) + "."));
    }

    private Change measure(Metric metric, Periods periods) {
        Evidence result = data.query(start, Measurement.EVIDENCE_ID, "Measure " + metric.name()
                + " in both periods", Measurement.sql(metric, periods));
        evidence.add(result);
        if (!result.ok()) {
            throw new CannotAnswer("Your role can't see the data behind " + metric.name() + ".");
        }
        try {
            return Measurement.change(metric, periods, result, measured, format);
        } catch (IllegalArgumentException e) {
            throw new CannotAnswer(e.getMessage());
        }
    }

    /** Requirement F10: if the change didn't happen, say so instead of inventing reasons. */
    private Optional<Report> nothingToExplain(Direction asked, Metric metric, Change change) {
        if (change.direction() != Direction.UNKNOWN
                && (asked == null || asked == Direction.UNKNOWN || asked == change.direction())) {
            return Optional.empty();
        }
        String happened = switch (change.direction()) {
            case ROSE -> " rose";
            case FELL -> " fell";
            case UNKNOWN -> " didn't change";
        };
        String headline = capital(metric.name()) + happened + " in " + change.later().name()
                + (asked == Direction.FELL ? ", so there is no fall to explain."
                : asked == Direction.ROSE ? ", so there is no rise to explain." : ".");
        String summary = ReportText.fill("It went from {total_earlier} to {total_later}.", measured).text();
        return Optional.of(report(Outcome.COMPLETE, headline, summary, metric, change, List.of()));
    }

    private List<Hypothesis> plan(Metric metric, Change change) {
        data.step(start, "Listing possible explanations");
        aiCalls++;
        List<Hypothesis> suggested = ai.plan(new PlanRequest(start.question(), metric, change,
                data.findTables(start, start.question() + " " + metric.meaning(), metric.table())))
                .hypotheses();
        List<Hypothesis> plan = new ArrayList<>();
        for (Hypothesis h : suggested.stream().limit(MOST_HYPOTHESES).toList()) {
            plan.add(new Hypothesis("h" + (plan.size() + 1), h.statement(), h.part()));
        }
        return plan;
    }

    private Finding investigate(Hypothesis hypothesis, Metric metric, Change change) {
        List<Table> tables = data.findTables(start,
                hypothesis.statement() + " " + start.question(), metric.table());
        List<Evidence> found = new ArrayList<>();
        List<String> problems = List.of();
        int corrections = 0;
        while (corrections <= MOST_CORRECTIONS) {
            if (aiCalls >= MOST_AI_CALLS - AI_CALLS_TO_FINISH) {
                return notSettled(hypothesis, found, "The limit for AI calls was reached.");
            }
            int queriesLeft = Math.min(QUERIES_PER_HYPOTHESIS - found.size(), MOST_QUERIES - evidence.size());
            aiCalls++;
            InvestigateReply reply = ai.investigate(new InvestigateRequest(start.question(), metric,
                    change, hypothesis, tables, List.copyOf(found), queriesLeft, problems));
            if (reply.conclusion() != null) {
                ConclusionCheck check = ConclusionCheck.of(hypothesis, reply.conclusion(), found,
                        measured, format);
                if (check.finding() != null) {
                    return check.finding();
                }
                problems = check.problems();
                corrections++;
            } else if (reply.query() == null || reply.query().sql() == null) {
                problems = List.of("Send either a query or a conclusion.");
                corrections++;
            } else if (queriesLeft <= 0) {
                problems = List.of("There are no queries left. Conclude from what you have.");
                corrections++;
            } else {
                Evidence result;
                try {
                    result = data.query(start, "q" + evidence.size(), reply.query().purpose(),
                            reply.query().sql());
                } catch (ActivityFailure e) {
                    return notSettled(hypothesis, found, "The database couldn't be reached.");
                }
                evidence.add(result);
                found.add(result);
                problems = List.of();
            }
        }
        return notSettled(hypothesis, found, "The AI's conclusion didn't pass our checks: "
                + String.join(" ", problems));
    }

    private Finding notSettled(Hypothesis hypothesis, List<Evidence> found, String why) {
        unfinished.add(hypothesis.statement() + ": " + why);
        return new Finding(hypothesis, Verdict.NOT_SETTLED, "This couldn't be settled.", List.of(),
                found.stream().map(Evidence::id).toList(), why);
    }

    /** A separate AI review. It can only weaken a finding, never add or strengthen one. */
    private List<Finding> review(List<Finding> findings, Metric metric, Change change) {
        aiCalls++;
        List<ReviewProblem> problems = ai.review(new ReviewRequest(start.question(), metric, change,
                data.findTables(start, start.question(), metric.table()), findings,
                List.copyOf(evidence))).problems();
        List<Finding> checked = new ArrayList<>();
        for (Finding f : findings) {
            String found = problems.stream().filter(p -> f.hypothesis().id().equals(p.hypothesis()))
                    .map(ReviewProblem::problem).collect(Collectors.joining(" "));
            if (found.isEmpty() || f.verdict() == Verdict.NOT_SETTLED) {
                checked.add(f);
            } else {
                unfinished.add(f.hypothesis().statement() + ": the review found a problem. " + found);
                checked.add(new Finding(f.hypothesis(), Verdict.NOT_SETTLED, f.explanation(),
                        f.figures(), f.evidence(), found));
            }
        }
        return checked;
    }

    private WriteReply write(Change change, List<Finding> findings) {
        Map<String, Figure> figures = new LinkedHashMap<>(measured);
        findings.forEach(f -> f.figures().forEach(x -> figures.put(x.name(), x)));
        List<String> problems = List.of();
        for (int attempt = 0; attempt < 2; attempt++) {
            aiCalls++;
            WriteReply reply = ai.write(new WriteRequest(start.question(), change, findings, problems));
            ReportText headline = ReportText.fill(reply.headline(), figures);
            ReportText summary = ReportText.fill(reply.summary(), figures);
            problems = new ArrayList<>(headline.problems());
            problems.addAll(summary.problems());
            if (problems.isEmpty()) {
                return new WriteReply(headline.text(), summary.text());
            }
        }
        // Our own plain wording, if the AI's didn't pass the checks.
        return new WriteReply(
                ReportText.fill(capital(change.metric()) + " went from {total_earlier} to {total_later}.",
                        figures).text(),
                ReportText.fill("The number accounts for {from_count} of the change and the average for "
                        + "{from_average}. The findings are listed below.", figures).text());
    }

    private Report report(Outcome outcome, String headline, String summary, Metric metric, Change change,
            List<Finding> findings) {
        return new Report(start.question(), outcome, headline, summary, List.copyOf(assumptions), metric,
                change, findings, List.copyOf(unfinished),
                evidence.stream().map(e -> new EvidenceNote(e.id(), e.purpose(), e.sql(), e.ok(),
                        e.problem(), e.ranAt(), e.rowCount(), e.cutOff())).toList(), aiName);
    }

    private static String capital(String text) {
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}

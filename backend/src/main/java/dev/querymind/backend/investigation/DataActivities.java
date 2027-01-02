package dev.querymind.backend.investigation;

import java.util.List;

import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Metric;
import dev.querymind.backend.messages.Messages.Report;
import dev.querymind.backend.messages.Messages.Table;
import io.temporal.activity.ActivityInterface;

/** The steps the backend does itself: definitions, queries through the gateway, and saving. */
@ActivityInterface
public interface DataActivities {

    record Definitions(String currency, String timeZone, List<Metric> metrics) {
    }

    Definitions definitions(Start start);

    /** The tables this person may see that fit the text best. */
    List<Table> findTables(Start start, String text, String metricTable);

    /** Runs one query through the gateway, saves the full result and returns the first rows. */
    Evidence query(Start start, String evidenceId, String purpose, String sql);

    void step(Start start, String message);

    void askPerson(Start start, String question);

    void finish(Start start, Report report);
}

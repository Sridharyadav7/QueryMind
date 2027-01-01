package dev.querymind.backend.investigation;

import dev.querymind.backend.messages.Messages.Report;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface InvestigationWorkflow {

    String TASK_QUEUE = "investigations";

    @WorkflowMethod
    Report investigate(Start start);

    /** The person's reply to a clarifying question. */
    @SignalMethod
    void answer(String text);
}

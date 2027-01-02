package dev.querymind.backend.investigation;

import dev.querymind.backend.messages.Messages.InvestigateReply;
import dev.querymind.backend.messages.Messages.InvestigateRequest;
import dev.querymind.backend.messages.Messages.PlanReply;
import dev.querymind.backend.messages.Messages.PlanRequest;
import dev.querymind.backend.messages.Messages.ReviewReply;
import dev.querymind.backend.messages.Messages.ReviewRequest;
import dev.querymind.backend.messages.Messages.UnderstandReply;
import dev.querymind.backend.messages.Messages.UnderstandRequest;
import dev.querymind.backend.messages.Messages.WriteReply;
import dev.querymind.backend.messages.Messages.WriteRequest;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

/** The steps the Python AI worker does. It only suggests; it can't run a query by itself. */
@ActivityInterface
public interface AiActivities {

    String TASK_QUEUE = "ai";

    @ActivityMethod(name = "understand")
    UnderstandReply understand(UnderstandRequest request);

    @ActivityMethod(name = "plan")
    PlanReply plan(PlanRequest request);

    @ActivityMethod(name = "investigate")
    InvestigateReply investigate(InvestigateRequest request);

    @ActivityMethod(name = "review")
    ReviewReply review(ReviewRequest request);

    @ActivityMethod(name = "write")
    WriteReply write(WriteRequest request);
}

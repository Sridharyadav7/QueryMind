"""Waits for work from Temporal and passes each request to the AI model. It holds no passwords."""

from __future__ import annotations

import asyncio
import os
from concurrent.futures import ThreadPoolExecutor

from temporalio import activity
from temporalio.client import Client
from temporalio.contrib.pydantic import pydantic_data_converter
from temporalio.worker import Worker

from .messages import (InvestigateReply, InvestigateRequest, PlanReply, PlanRequest, ReviewReply,
                       ReviewRequest, UnderstandReply, UnderstandRequest, WriteReply, WriteRequest)
from .model import Model, choose

TASK_QUEUE = "ai"


class AiActivities:
    def __init__(self, model: Model) -> None:
        self.model = model

    @activity.defn(name="understand")
    def understand(self, request: UnderstandRequest) -> UnderstandReply:
        reply = self.model.ask("understand", request, UnderstandReply)
        return reply.model_copy(update={"ai": self.model.name})

    @activity.defn(name="plan")
    def plan(self, request: PlanRequest) -> PlanReply:
        return self.model.ask("plan", request, PlanReply)

    @activity.defn(name="investigate")
    def investigate(self, request: InvestigateRequest) -> InvestigateReply:
        return self.model.ask("investigate", request, InvestigateReply)

    @activity.defn(name="review")
    def review(self, request: ReviewRequest) -> ReviewReply:
        return self.model.ask("review", request, ReviewReply)

    @activity.defn(name="write")
    def write(self, request: WriteRequest) -> WriteReply:
        return self.model.ask("write", request, WriteReply)


async def main() -> None:
    model = choose()
    client = await Client.connect(os.environ.get("TEMPORAL_ADDRESS", "127.0.0.1:7233"),
                                  data_converter=pydantic_data_converter)
    work = AiActivities(model)
    with ThreadPoolExecutor(max_workers=4) as threads:
        print(f"AI worker ready, using: {model.name}", flush=True)
        await Worker(client, task_queue=TASK_QUEUE, activity_executor=threads,
                     max_concurrent_activities=4,
                     activities=[work.understand, work.plan, work.investigate, work.review,
                                 work.write]).run()


if __name__ == "__main__":
    asyncio.run(main())

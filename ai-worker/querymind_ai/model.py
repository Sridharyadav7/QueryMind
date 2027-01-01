"""The one place where the AI plugs in. Everything else works the same with any model."""

from __future__ import annotations

import os
from typing import Protocol, TypeVar

from .messages import Message

Reply = TypeVar("Reply", bound=Message)


class Model(Protocol):
    name: str  # shown in the report, so nobody mistakes pretend answers for real ones

    def ask(self, task: str, request: Message, reply_type: type[Reply]) -> Reply:
        """task is understand, plan, investigate, review or write."""


def choose() -> Model:
    """AI_MODEL picks the model. Pretend replies are the default because they cost nothing."""
    wanted = os.environ.get("AI_MODEL", "pretend")
    if wanted == "pretend":
        from .pretend import PretendModel
        return PretendModel()
    if wanted == "claude-code":
        from .claude_code import ClaudeCodeModel
        return ClaudeCodeModel()
    raise SystemExit(f"AI_MODEL must be pretend or claude-code, not {wanted!r}.")

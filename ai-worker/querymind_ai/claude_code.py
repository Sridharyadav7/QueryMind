"""Asks Claude through Claude Code on this computer, signed in as you.

For your own trials only. It uses your Claude plan's normal limits, which your chats share. Other
people's questions must not run through your plan: a product needs an API key, see
https://code.claude.com/docs/en/legal-and-compliance
"""

from __future__ import annotations

import json
import os
import subprocess
import tempfile

from .messages import Message
from .prompts import system_prompt, user_prompt

SECONDS = 240


class ClaudeCodeModel:
    def __init__(self, command: list[str] | None = None) -> None:
        self.command = command or ["claude"]
        self.model = os.environ.get("CLAUDE_MODEL", "sonnet")
        self.name = f"Claude ({self.model}), through Claude Code"

    def ask(self, task: str, request: Message, reply_type: type[Message]) -> Message:
        # With a key set, Claude Code would spend API credit instead of using the plan.
        environment = {k: v for k, v in os.environ.items()
                       if k not in ("ANTHROPIC_API_KEY", "ANTHROPIC_AUTH_TOKEN")}
        with tempfile.TemporaryDirectory() as empty:  # so it can't pick up any project's files
            done = subprocess.run(
                [*self.command, "--print", "--output-format", "json", "--model", self.model,
                 "--system-prompt", system_prompt(task),
                 "--json-schema", json.dumps(reply_type.model_json_schema()),
                 # It gets no tools, settings or saved sessions: text in, text out.
                 "--tools", "", "--restricted", "--strict-mcp-config", "--setting-sources", "",
                 "--disable-slash-commands", "--no-session-persistence"],
                input=user_prompt(request), capture_output=True, text=True, encoding="utf-8",
                timeout=SECONDS, cwd=empty, env=environment)
        if done.returncode != 0:
            raise RuntimeError(f"Claude Code stopped with code {done.returncode}: "
                               f"{(done.stderr or done.stdout)[-500:]}")
        answer = json.loads(done.stdout)
        if answer.get("is_error") or answer.get("structured_output") is None:
            raise RuntimeError(f"Claude Code gave no usable reply: {str(answer.get('result'))[:500]}")
        return reply_type.model_validate(answer["structured_output"])

"""Writes the Java and Python versions of messages.yaml, so the two can't drift apart.

Run `python contracts/generate.py` after changing messages.yaml. With --check it changes nothing
and fails if the written files are out of date. Needs PyYAML.
"""

from __future__ import annotations

import re
import sys
import textwrap
from pathlib import Path

import yaml

HERE = Path(__file__).resolve().parent
JAVA_FILE = HERE.parent / "backend/src/main/java/dev/querymind/backend/messages/Messages.java"
PYTHON_FILE = HERE.parent / "ai-worker/querymind_ai/messages.py"
WARNING = "Written by contracts/generate.py from contracts/messages.yaml. Don't edit it by hand."

JAVA = {"text": "String", "whole": "Integer", "yes_no": "Boolean", "any": "Object"}
PYTHON = {"text": "str", "whole": "int", "yes_no": "bool", "any": "Any"}


def read() -> tuple[dict, dict]:
    spec = yaml.safe_load((HERE / "messages.yaml").read_text(encoding="utf-8"))
    records = {}
    for name, body in spec["records"].items():
        if "fields" not in body:
            body = {"fields": body}
        records[name] = (body.get("about", ""), body["fields"])
    return spec["enums"], records


def split_type(written: str) -> tuple[str, int, bool]:
    """'Query[]?' becomes ('Query', 1, True)."""
    base, lists, optional = re.fullmatch(r"(\w+)((?:\[\])*)(\??)", written).groups()
    return base, len(lists) // 2, bool(optional)


def camel(name: str) -> str:
    first, *rest = name.split("_")
    return first + "".join(word.capitalize() for word in rest)


def java(enums: dict, records: dict) -> str:
    def type_of(written: str) -> str:
        base, lists, _ = split_type(written)
        return "List<" * lists + JAVA.get(base, base) + ">" * lists

    out = ["package dev.querymind.backend.messages;", "", "import java.util.List;", "",
           "import com.fasterxml.jackson.annotation.JsonProperty;", "",
           f"/** {WARNING} */", "public final class Messages {", "",
           "    private Messages() {", "    }"]
    for name, values in enums.items():
        out += ["", f"    public enum {name} {{", f"        {', '.join(values)}", "    }"]
    for name, (about, fields) in records.items():
        out.append("")
        if about:
            lines = textwrap.wrap(about, 92)
            out += ["    /**"] + [f"     * {line}" for line in lines] + ["     */"]
        out.append(f"    public record {name}(")
        parts = [f'            @JsonProperty("{f}") {type_of(t)} {camel(f)}' for f, t in fields.items()]
        out += [",\n".join(parts) + ") {", "    }"]
    return "\n".join(out + ["}", ""])


def python(enums: dict, records: dict) -> str:
    def type_of(written: str) -> str:
        base, lists, optional = split_type(written)
        found = "list[" * lists + PYTHON.get(base, base) + "]" * lists
        return f"{found} | None = None" if optional else found

    out = [f'"""{WARNING}"""', "", "from __future__ import annotations", "",
           "from enum import StrEnum", "from typing import Any", "",
           "from pydantic import BaseModel, ConfigDict", "", "",
           "class Message(BaseModel):", '    model_config = ConfigDict(extra="forbid")']
    for name, values in enums.items():
        out += ["", "", f"class {name}(StrEnum):"] + [f'    {v} = "{v}"' for v in values]
    for name, (about, fields) in records.items():
        out += ["", "", f"class {name}(Message):"]
        if about:
            lines = textwrap.wrap(about, 92)
            out += [f'    """{lines[0]}'] + [f"    {line}" for line in lines[1:]]
            out[-1] += '"""'
            out.append("")
        out += [f"    {f}: {type_of(t)}" for f, t in fields.items()]
    return "\n".join(out + [""])


def main() -> None:
    enums, records = read()
    wanted = {JAVA_FILE: java(enums, records), PYTHON_FILE: python(enums, records)}
    for file, text in wanted.items():
        if "--check" in sys.argv:
            if not file.exists() or file.read_text(encoding="utf-8") != text:
                sys.exit(f"{file.name} is out of date. Run: python contracts/generate.py")
        else:
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()

"""Asks QueryMind every test question and compares the answers with the known right ones.

Run it with score.ps1 whenever a prompt, the model or a definition changes (requirement F35).
"""

from __future__ import annotations

import json
import os
import sys
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

URL = os.environ.get("BACKEND_URL", "http://127.0.0.1:8080") + "/v1/investigations"
COMPANY = "demo-store"
AT_ONCE = 3
MINUTES = 20
CLOSE_ENOUGH = 0.01  # within 1% of the right answer (target Q1)


def call(path: str, body: dict | None = None) -> dict:
    request = urllib.request.Request(
        URL + path, data=json.dumps(body).encode() if body else None,
        headers={"Authorization": "Bearer " + os.environ["BACKEND_API_TOKEN"],
                 "Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return json.loads(response.read() or b"{}")


def investigate(test: dict) -> dict:
    id = call("", {"companyId": COMPANY, "userId": "scoring", "role": test.get("role", "analyst"),
                   "dataSourceId": "demo-store-sales", "question": test["question"]})["id"]
    answered, give_up = False, time.monotonic() + MINUTES * 60
    while time.monotonic() < give_up:
        now = call(f"/{id}?companyId={COMPANY}")
        if now["status"] == "DONE":
            return now["report"]
        if now["status"] == "WAITING_FOR_ANSWER" and not answered:
            call(f"/{id}/answer", {"companyId": COMPANY, "answer": test.get("answer", "I don't know")})
            answered = True
        time.sleep(0.5)
    raise TimeoutError("no report in time")


def mistakes(test: dict, report: dict) -> list[str]:
    """Everything that differs from the right answer. An empty list means it is correct."""
    found = []
    if report["outcome"] not in test["outcomes"]:
        found.append(f"ended as {report['outcome']}, not {' or '.join(test['outcomes'])}")
    figures = {f["name"]: f for f in (report["change"] or {"figures": []})["figures"]}
    for name, right in test.get("figures", {}).items():
        got = float(figures[name]["value"]) if name in figures else None
        if got is None or abs(got - right) > abs(right) * CLOSE_ENOUGH:
            found.append(f"{name} is {got}, not {right}")
    if test.get("headline", "") not in report["headline"]:
        found.append(f"the headline doesn't say \"{test['headline']}\"")
    for wanted in test.get("findings", []):
        if not any(f["verdict"] == wanted["verdict"] and all(w in f["explanation"] for w in wanted["mentions"])
                   for f in report["findings"]):
            found.append(f"no {wanted['verdict']} finding mentions {', '.join(wanted['mentions'])}")
    found += [f"mentions {word}" for word in test.get("never_mentions", []) if word in json.dumps(report)]
    return found + unlinked(report)


def unlinked(report: dict) -> list[str]:
    """Target Q3: every figure must link to a query that ran."""
    ran = {e["id"] for e in report["evidence"] if e["ok"]}
    figures = [*(report["change"] or {"figures": []})["figures"],
               *(f for finding in report["findings"] for f in finding["figures"])]
    return [f"figure {f['name']} has no evidence" for f in figures
            if not f["name"].startswith("period_") and not (f["evidence"] and set(f["evidence"]) <= ran)]


def score(test: dict) -> tuple[list[str], str, float]:
    started = time.monotonic()
    try:
        report = investigate(test)
        return mistakes(test, report), report["ai"], time.monotonic() - started
    except Exception as problem:  # one broken run shouldn't hide the other results
        return [f"{type(problem).__name__}: {problem}"], "", time.monotonic() - started


def main() -> None:
    tests = json.loads(Path(sys.argv[1]).read_text(encoding="utf-8"))
    correct, ai = 0, ""
    with ThreadPoolExecutor(AT_ONCE) as threads:
        for test, (wrong, name, seconds) in zip(tests, threads.map(score, tests)):
            correct += not wrong
            ai = name or ai
            who = f" ({test['role']})" if "role" in test else ""
            print(f"{'ok   ' if not wrong else 'WRONG'} {seconds:5.1f}s  {test['question']}{who}", flush=True)
            for problem in wrong:
                print(f"               - {problem}")
    print(f"\n{correct} of {len(tests)} correct. Answered by: {ai}.")
    if "pretend" in ai:
        print("Pretend replies test the system around the AI. This is not a measure of AI accuracy.")
    sys.exit(0 if correct == len(tests) else 1)


if __name__ == "__main__":
    main()

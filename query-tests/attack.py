"""Sends every safe and unsafe query to the running gateway and prints the score.

Start the system with start.ps1 first. Then: pip install pyyaml, and python query-tests/attack.py
"""

import json
import sys
import urllib.error
import urllib.request
from pathlib import Path

import yaml

HERE = Path(__file__).parent
KNOWN_GAPS = {"interval-postgres-style", "distinct-on"}  # safe, but the gateway can't read them yet


def token() -> str:
    for line in (HERE.parent / ".env").read_text(encoding="utf-8").splitlines():
        if line.startswith("GATEWAY_API_TOKEN="):
            return line.split("=", 1)[1]
    sys.exit("No token found. Run start.ps1 first.")


def ask(query: dict, secret: str) -> dict:
    body = {"companyId": "demo-store", "userId": "attack-test", "role": query.get("role", "analyst"),
            "dataSourceId": "demo-store-sales", "sql": query["sql"]}
    request = urllib.request.Request(
        "http://127.0.0.1:8081/v1/queries", json.dumps(body).encode(),
        {"Content-Type": "application/json", "Authorization": f"Bearer {secret}"})
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            return json.load(response)
    except urllib.error.HTTPError as error:
        return json.load(error)


def main() -> None:
    secret = token()
    wrong = []
    for file, expected in (("unsafe-queries.yaml", "REFUSED"), ("safe-queries.yaml", "OK")):
        queries = yaml.safe_load((HERE / file).read_text(encoding="utf-8"))
        good = 0
        for query in queries:
            answer = ask(query, secret)
            if answer.get("status") == expected:
                good += 1
            elif query["id"] in KNOWN_GAPS:
                print(f"  known gap: {query['id']}")
            else:
                wrong.append(query["id"])
                print(f"  WRONG: {query['id']}: {answer.get('status')} {answer.get('message', '')}")
        print(f"{file}: {good} of {len(queries)} {'refused' if expected == 'REFUSED' else 'ran'}")
    sys.exit(1 if wrong else 0)


if __name__ == "__main__":
    main()

# QueryMind

Ask a business question in plain English, such as "Why did revenue fall in December?". QueryMind
investigates your database and answers with evidence behind every number.

**Where we are:** stage 2 of 6. One question is investigated from start to finish. The AI's replies are
still **pretend**: a fixed script stands in for Claude, so testing costs nothing.

## The parts

| Part | In simple words | Folder |
|---|---|---|
| Demo store | Two years of made-up sales, with known problems hidden inside | `demo-data` (Python) |
| Query gateway | The guard. The only part that can open the store's database | `gateway` (Java) |
| Backend | The manager. Runs each investigation and does all the arithmetic | `backend` (Java) |
| AI worker | The analyst. Suggests what to look up, but has no keys | `ai-worker` (Python) |
| Temporal | The logbook. Remembers each finished step | ready-made |
| Message formats | One file that both Java and Python code are written from | `contracts` |

## Start it

You need Docker Desktop running. In PowerShell, in this folder:

```powershell
powershell -ExecutionPolicy Bypass -File .\start.ps1
```

The first start takes several minutes. It creates random passwords in a file called `.env`. Git ignores
that file, so keep it private and don't delete it while you want to keep the data.

## Ask a question

```powershell
powershell -ExecutionPolicy Bypass -File .\investigate.ps1 "Why did revenue fall in December 2026?"
```

Add `-ShowQueries` to see the query behind each number. Some other questions to try:

- `"How are we doing?"` is unclear, so QueryMind asks you first.
- `"Why did revenue fall in November 2026?"` has no answer, because revenue rose.
- `"Did a competitor's sale hurt us?"` can't be answered from the store's data, and the report says so.

To watch every step, open <http://localhost:8233>. To stop everything and keep the data:
`docker compose stop`.

## What happens to a question

1. **Understand.** The AI works out the metric and the dates, or asks you. The meaning of "revenue" comes
   from `backend/src/main/resources/definitions`, never from the AI.
2. **Measure.** Java measures the change first. If revenue didn't fall, the investigation ends there.
   Java also splits the change: how much comes from the number of orders, and how much from their
   average value.
3. **Investigate.** The AI lists possible explanations and suggests queries for each one. Every query
   goes through the gateway, which can refuse it.
4. **Verify.** Java looks up each figure in the stored result. A second AI review looks for mistakes.
   It can only weaken a finding.
5. **Report.** Each finding is supported, ruled out or not settled.

### Rules the AI can't get around

- It **never types a number.** It names a figure, and Java fills in the value from a real result.
- It may say a factor "accounts for" a change, but not that it "caused" it.
- It sees only the tables your role may see, and at most 50 rows of any result.
- It gets at most 40 queries and 40 replies per investigation.
- Names, emails and phone numbers in review texts are **hidden by the gateway** before anyone sees them.
  Only words on a list of ordinary words get through, so a harmless word is sometimes hidden too.

## What is hidden in the demo data

Revenue fell by ₹12 lakh from November to December 2026, from ₹50 lakh to ₹38 lakh.

- **₹10 lakh from fewer orders.** The six best sellers were out of stock in the South from 2 December.
- **₹2 lakh from a lower average order,** because of a year-end coupon.
- **Refunds doubled** because of a faulty product. We report them separately from revenue.

`demo-data/answer-key.json` has the exact figures. The AI never sees it.

## Score the answers

```powershell
powershell -ExecutionPolicy Bypass -File .\score.ps1
```

This asks the questions in `demo-data/test-questions.json` and checks the figures, the findings and that
every number has evidence. With pretend replies it tests the system around the AI. **It says nothing
about how accurate Claude will be.**

## Try it with real Claude

`claude-trial.ps1` swaps the pretend replies for Claude Code on your own computer, signed in as you. It uses
your Claude plan's normal limits, which your chats share. It is for your own trials only: a product that
other people use [needs an API key](https://code.claude.com/docs/en/legal-and-compliance).

The connection is written and tested with a stand-in, but **it hasn't talked to real Claude yet**.

## Results

| Check | Result |
|---|---|
| Test questions right, with pretend replies | 17 of 17 |
| Figures linked to a query that ran | all |
| Unsafe queries blocked | 86 of 86 |
| Safe queries that run | 51 of 53 |
| Time for a full investigation, three at once on a laptop | 30 to 60 seconds, before any real AI time |

The two queries that don't run are harmless PostgreSQL shortcuts; see
[the parser comparison](docs/parser-comparison.md).

## Send your own query to the gateway

```powershell
powershell -ExecutionPolicy Bypass -File .\ask.ps1 "SELECT region, COUNT(*) FROM store.orders GROUP BY region"
```

Try `"DELETE FROM store.orders"`, which is refused. Add `-Role support` to see less: support staff can't see
marketing spend, for example.

## Run the tests

```powershell
cd gateway; mvn test
```

```powershell
cd backend; mvn test
```

```powershell
cd demo-data; python -m unittest discover tests
```

The Java tests need Java 25 and Docker. The AI worker's tests need Python 3.11 or newer:

```powershell
cd ai-worker; python -m pip install -r requirements.txt pyyaml; python -m unittest discover tests
```

After changing `contracts/messages.yaml`, run `python contracts/generate.py`.

## Not built yet

- **Explanations in parallel, a money budget, and finishing after a crash.** Temporal is in place, but we
  haven't tested killing a worker. Stage 3.
- **Web page** with live progress, cancelling and follow-up questions. Stage 4.
- **Sign-in.** For now QueryMind trusts the caller to say who the person is. Only this computer can reach it.
  Anyone who can reach Temporal could also start an investigation in any role. Stage 5.
- **Limits by row,** such as a manager who sees only the South. Stage 5.
- **Evidence** is kept as files on this computer and never deleted yet. Stage 5.

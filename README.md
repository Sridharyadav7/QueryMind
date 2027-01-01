# QueryMind

Ask a business question in plain English, such as "Why did revenue fall in December?". QueryMind
investigates your databases and answers with evidence behind every number.

**Where we are:** stage 1 of 6. The demo store and the query gateway work. There is no AI yet.

## What stage 1 does

| Part | In simple words | Folder |
|---|---|---|
| Demo store | Two years of made-up sales, with known problems hidden inside | `demo-data` (Python) |
| Query gateway | The guard. The only part that can open the store's database | `gateway` (Java, Spring Boot) |
| Query lists | Safe queries that must run, and unsafe ones that must be refused | `query-tests` |

## Start it

You need Docker Desktop running. In PowerShell, in this folder:

```powershell
powershell -ExecutionPolicy Bypass -File .\start.ps1
```

The first start takes a few minutes. It creates random passwords in a file called `.env`. Git ignores
that file, so keep it private and don't delete it while you want to keep the data.

## Try it

A safe query runs:

```powershell
powershell -ExecutionPolicy Bypass -File .\ask.ps1 "SELECT region, COUNT(*) FROM store.orders GROUP BY region"
```

An unsafe one is refused:

```powershell
powershell -ExecutionPolicy Bypass -File .\ask.ps1 "DELETE FROM store.orders"
```

So is a table the person may not see. Support staff can't see marketing spend:

```powershell
powershell -ExecutionPolicy Bypass -File .\ask.ps1 "SELECT SUM(amount) FROM store.marketing_spend" -Role support
```

To stop everything and keep the data: `docker compose stop`.

## What happens to a query

1. **Who is asking?** The gateway checks the caller's secret token, then finds the company's database
   and what the person's role may see.
2. **Is it safe?** It reads the SQL and accepts only one `SELECT` that uses allowed tables, columns
   and functions. Anything it doesn't fully understand is refused.
3. **Write it down.** It logs the request before running it. Refused requests are logged too, and the
   gateway has no permission to change or delete log entries.
4. **Run it with limits.** At most 30 seconds, 10,000 rows, 20 MB and 3 queries at once per database.
   It runs SQL that it rebuilt itself, never the original text.

There is also a **second lock**. The database user the gateway signs in with can only read, and it
can't see salaries or customers' names, emails and phone numbers. It protects the data even if the
gateway has a bug.

## What is hidden in the demo data

Revenue fell by ₹12 lakh from November to December 2026, from ₹50 lakh to ₹38 lakh.

- **₹10 lakh from fewer orders.** The six best sellers were out of stock in the South from 2 December.
- **₹2 lakh from a lower average order,** because of a year-end coupon.
- **Refunds doubled** because of a faulty product. We report them separately from revenue.

`demo-data/answer-key.json` has the exact figures. We'll use it in stage 2 to score the AI.

## Results

| Check | Result |
|---|---|
| Unsafe queries blocked | 86 of 86 |
| Safe queries that run | 51 of 53 |

The two that don't run are harmless PostgreSQL shortcuts; see
[the parser comparison](docs/parser-comparison.md).

## Run the tests

```powershell
cd gateway; mvn test
```

```powershell
cd demo-data; python -m unittest discover tests
```

The Java tests need Java 25 and Docker.

## Not built yet

- **Sign-in.** For now the gateway trusts the caller to say who the person is. Only this computer can
  reach it. Real sign-in comes in stage 5.
- **Limits by row,** such as a manager who sees only the South. Also stage 5.
- **Hiding private details inside text,** such as a name typed in a review. Stage 2, before the AI
  sees any results.

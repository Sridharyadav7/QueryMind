# Which SQL reader should the gateway use?

**Decision: Apache Calcite.** It blocked every unsafe query in our list. JSqlParser let 8 through.

Both were given the same queries and the same rules, on 1 January 2027. Run it yourself with
`mvn test -Dtest=ParserComparisonTest` in the `gateway` folder.

| | Apache Calcite 1.42.0 | JSqlParser 5.4 |
|---|---|---|
| Unsafe queries blocked | **86 of 86** | 78 of 86 |
| Safe queries allowed | 51 of 53 | **52 of 53** |

## Why Calcite does better

Calcite doesn't only read a query. It also matches every table, column and function to a list.
We give it a list holding only what the person may see, so everything else "doesn't exist".

JSqlParser only reads the query. We have to write the matching ourselves, and each case we forget
is a hole. The 8 it missed: a `DELETE` hidden inside `WITH`, two kinds of row locking, the `TABLE`
command, joining on a private column with `USING`, `NATURAL JOIN`, a cast to a system type, and a
parameter.

Those holes can be fixed, and the JSqlParser version here is a first attempt rather than a finished
one. The real difference is the starting point: Calcite refuses what it doesn't know, and with
JSqlParser we must think of every attack ourselves.

## What Calcite costs us

- **Two safe PostgreSQL forms are refused.** The AI must write `INTERVAL '30' DAY` instead of
  `INTERVAL '30 days'`, and can't use `DISTINCT ON`.
- **It needed corrections.** Two mattered:
  - `customers AS t(a, b, c)` renames columns by position. Calcite can't see the private columns, so
    the third name landed on the customer's real name. We now refuse this form.
  - Calcite added its own type conversions, which turned `'orders'` into `'orders '`. We turned
    that off. A test now compares the answer of every safe query before and after the rewrite.

These numbers cover the queries we thought of. They don't prove that no other attack exists, which is
why the database user is limited too.

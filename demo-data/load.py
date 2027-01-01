"""Creates the demo store's database and fills it. Safe to run again: it skips a loaded store.

Needs these environment variables:
  STORE_ADMIN_URL         connection for the database's owner, used only here
  STORE_READER_PASSWORD   password to give the read-only user that the query gateway uses
"""

from __future__ import annotations

import os
import sys
import time
from pathlib import Path

import psycopg
from psycopg import sql

from generate import generate

HERE = Path(__file__).parent


def load(admin_url: str, reader_password: str) -> None:
    with psycopg.connect(admin_url) as db:  # one transaction: all of it loads, or none of it
        # Keep the reader's password in step with .env, even when the data is already there.
        if not db.execute("SELECT 1 FROM pg_roles WHERE rolname = 'querymind_reader'").fetchone():
            db.execute("CREATE ROLE querymind_reader LOGIN")
        db.execute(sql.SQL("ALTER ROLE querymind_reader PASSWORD {}").format(
            sql.Literal(reader_password)))

        if db.execute("SELECT to_regclass('store.orders')").fetchone()[0]:
            print("The demo store is already loaded. Nothing to do.")
            return

        started = time.monotonic()
        db.execute((HERE / "schema.sql").read_text(encoding="utf-8"))
        for table, (columns, rows) in generate().tables.items():
            copy = sql.SQL("COPY store.{} ({}) FROM STDIN").format(
                sql.Identifier(table), sql.SQL(", ").join(map(sql.Identifier, columns)))
            with db.cursor() as cursor, cursor.copy(copy) as out:
                for row in rows:
                    out.write_row(row)
            print(f"  {table}: {len(rows):,} rows")
        db.execute((HERE / "reader-access.sql").read_text(encoding="utf-8"))
        db.execute("ANALYZE")
    print(f"Demo store loaded in {time.monotonic() - started:.0f} seconds.")


if __name__ == "__main__":
    try:
        load(os.environ["STORE_ADMIN_URL"], os.environ["STORE_READER_PASSWORD"])
    except KeyError as missing:
        sys.exit(f"Missing environment variable: {missing}")

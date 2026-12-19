#!/usr/bin/env python3
"""One-time copy of the old SQLite database into Postgres.

Reads a momentum.db file and prints SQL for psql (standard library only), e.g.:

    python3 scripts/sqlite_to_postgres.py momentum.db \
      | docker compose exec -T postgres psql -U momentum -d momentum -v ON_ERROR_STOP=1

The backend's Flyway migration creates the tables, so start the backend once first, then stop it
(its startup jobs add a Lab and a Workout stream) and import with --replace, which empties both
tables first. Without --replace the import refuses to run on a non-empty database.
SQLite timestamps were stored in UTC without an offset; they are loaded as UTC.
"""

from __future__ import annotations

import json
import sqlite3
import sys

STREAM_COLUMNS = [
    "id", "parent_id", "name", "description", "category", "type", "priority_weight", "active",
    "momentum_score", "momentum_state", "last_activity_date", "created_at", "updated_at",
]
ITEM_COLUMNS = [
    "id", "stream_id", "title", "description", "notes", "url", "item_type", "status", "importance",
    "effort_estimate", "estimated_duration", "queue_position", "created_at", "updated_at", "last_accessed",
    "first_step", "skip_count", "snoozed_until", "workout_plan", "workout_log",
]
TIMESTAMPS = {"created_at", "updated_at", "last_accessed"}
BOOLEANS = {"active"}
JSON_COLUMNS = {"workout_plan", "workout_log"}


def literal(column: str, value: object) -> str:
    if value is None:
        return "NULL"
    if column in BOOLEANS:
        return "TRUE" if value else "FALSE"
    if isinstance(value, (int, float)):
        return repr(value)
    text = str(value).replace("'", "''")
    if column in TIMESTAMPS:
        return f"'{text}+00'::timestamptz"
    if column in JSON_COLUMNS:
        json.loads(value)  # fail loudly on broken JSON rather than load it
        return f"'{text}'::jsonb"
    return f"'{text}'"


def dump(conn: sqlite3.Connection, table: str, columns: list[str], order: str) -> list[str]:
    rows = conn.execute(f"SELECT {', '.join(columns)} FROM {table} ORDER BY {order}").fetchall()
    statements = [
        f"INSERT INTO {table} ({', '.join(columns)}) VALUES "
        f"({', '.join(literal(c, v) for c, v in zip(columns, row))});"
        for row in rows
    ]
    statements.append(
        f"SELECT setval(pg_get_serial_sequence('{table}', 'id'), COALESCE((SELECT MAX(id) FROM {table}), 1));"
    )
    return statements


def main() -> None:
    args = sys.argv[1:]
    replace = "--replace" in args
    paths = [a for a in args if a != "--replace"]
    if len(paths) != 1:
        sys.exit("usage: sqlite_to_postgres.py [--replace] path/to/momentum.db")
    conn = sqlite3.connect(f"file:{paths[0]}?mode=ro", uri=True)
    print("BEGIN;")
    if replace:
        print("TRUNCATE items, streams RESTART IDENTITY;")
    else:
        print("DO $$ BEGIN IF EXISTS (SELECT 1 FROM streams) THEN RAISE EXCEPTION 'streams is not empty'; END IF; END $$;")
    # Parents before sub-streams so the foreign key holds.
    for line in dump(conn, "streams", STREAM_COLUMNS, "parent_id IS NOT NULL, id"):
        print(line)
    for line in dump(conn, "items", ITEM_COLUMNS, "id"):
        print(line)
    print("COMMIT;")


if __name__ == "__main__":
    main()

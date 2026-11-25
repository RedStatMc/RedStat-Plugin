#!/usr/bin/env python3
"""Temporary local Redstat Web API for the plugin/backend compatibility check.

The API is the real Flask app from ``web/api``; this script never edits it. It
uses only the API's public models and helpers (SQLAlchemy models, ``hash_token``,
``utcnow``, ``mint_key``'s prefix constant) and never writes raw SQL.

Subcommands
-----------
``start``  seed a temp SQLite DB, write the plaintext key to a private file,
           serve on a free localhost port until SIGTERM/SIGINT arrives.
``verify`` read the resulting rows back through the API's models and assert the
           plugin's round trip (counts, normalized domain, heartbeats, dedupe).
"""

from __future__ import annotations

import argparse
import json
import os
import signal
import socket
import sys
import threading
from pathlib import Path
from typing import Any

# Backend KEY_PREFIX is "sk_". The plugin does not inspect prefixes, so this
# fixture uses the short deterministic value expected by the compatibility check.
PLAINTEXT_KEY = "sk_test"
EXPECTED_EVENT_IDS = ("compat-join-0001", "compat-quit-0001")
EXPECTED_DOMAIN = "vote-site.example.com"
EXPECTED_ONLINE_COUNTS = (3, 7)


def api_modules(api_dir: Path, db_path: Path) -> dict[str, Any]:
    """Configure the API's own test env and import its public modules."""
    api_dir = api_dir.resolve()
    if not (api_dir / "app" / "factory.py").is_file():
        raise SystemExit(f"Not a Redstat API directory: {api_dir}")
    sys.path.insert(0, str(api_dir))
    os.environ["APP_ENV"] = "test"
    os.environ["TEST_DATABASE_URL"] = f"sqlite:///{db_path.resolve()}"
    os.environ["REDIS_URL"] = ""
    os.environ["EMAIL_PROVIDER"] = "console"
    os.environ["RATE_LIMIT_INGEST"] = "1000"
    os.environ["RATE_LIMIT_WINDOW_SECONDS"] = "60"

    from app.common.security import hash_token  # noqa: PLC0415
    from app.common.timeutil import utcnow  # noqa: PLC0415
    from app.extensions import db  # noqa: PLC0415
    from app.factory import create_app  # noqa: PLC0415
    from app.models import ApiKey, Domain, Heartbeat, RawEvent, Server, User, Workspace  # noqa: PLC0415
    from app.servers.key_auth import KEY_PREFIX  # noqa: PLC0415

    return {
        "hash_token": hash_token,
        "utcnow": utcnow,
        "db": db,
        "create_app": create_app,
        "ApiKey": ApiKey,
        "Domain": Domain,
        "Heartbeat": Heartbeat,
        "RawEvent": RawEvent,
        "Server": Server,
        "User": User,
        "Workspace": Workspace,
        "KEY_PREFIX": KEY_PREFIX,
    }


def free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
        probe.bind(("127.0.0.1", 0))
        return int(probe.getsockname()[1])


def write_private(path: Path, content: str) -> None:
    """Create a 0600 file (the plaintext key must never be world-readable)."""
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as handle:
        handle.write(content)


def do_start(args: argparse.Namespace) -> int:
    work = Path(args.work_dir).resolve()
    work.mkdir(parents=True, exist_ok=True)
    db_path = work / "compat.db"
    if db_path.exists():
        db_path.unlink()

    api = api_modules(Path(args.api_dir), db_path)
    app = api["create_app"]()
    with app.app_context():
        api["db"].create_all()
        user = api["User"](
            email="compat@example.test",
            password_hash=None,
            is_confirmed=True,
            is_active=True,
        )
        workspace = api["Workspace"](
            name="Compat workspace",
            slug="compat-workspace",
            owner=user,
            plan="free",
            status="active",
            features_json={},
        )
        server = api["Server"](
            workspace=workspace,
            name="Compat server",
            platform="minecraft",
            is_disabled=False,
        )
        key = api["ApiKey"](
            server=server,
            name="compat-key",
            key_hash=api["hash_token"](PLAINTEXT_KEY),
            prefix=PLAINTEXT_KEY[:12],
        )
        api["db"].session.add_all([user, workspace, server, key])
        api["db"].session.commit()
        meta = {
            "server_id": server.id,
            "workspace_id": workspace.id,
            "key_prefix": key.prefix,
            "backend_key_prefix": api["KEY_PREFIX"],
        }

    key_file = work / "key.txt"
    write_private(key_file, PLAINTEXT_KEY + "\n")
    write_private(work / "meta.json", json.dumps(meta, indent=2) + "\n")

    from werkzeug.serving import make_server  # noqa: PLC0415

    port = free_port()
    server = make_server("127.0.0.1", port, app, threaded=True)
    thread = threading.Thread(target=server.serve_forever, name="compat-flask", daemon=True)
    thread.start()

    stop = threading.Event()

    def request_stop(_signum: int, _frame: Any) -> None:
        stop.set()

    signal.signal(signal.SIGTERM, request_stop)
    signal.signal(signal.SIGINT, request_stop)

    base_url = f"http://127.0.0.1:{port}"
    env_file = work / "env.sh"
    write_private(
        env_file,
        "\n".join(
            [
                f"REDSTAT_COMPAT_BASE_URL={base_url}",
                f"REDSTAT_COMPAT_DB={db_path}",
                f"REDSTAT_COMPAT_WORK={work}",
                f"REDSTAT_COMPAT_REPORT={work / 'java-report.txt'}",
                f"REDSTAT_COMPAT_META={work / 'meta.json'}",
                "",
            ]
        ),
    )
    # stdout is redirected to a log file by compat_check.sh and contains no key.
    print(f"READY base_url={base_url} key_file={key_file} db={db_path}", flush=True)

    stop.wait()  # blocking, no polling
    server.shutdown()
    server.server_close()
    thread.join(timeout=5)
    print("STOPPED", flush=True)
    return 0


def do_verify(args: argparse.Namespace) -> int:
    work = Path(args.work_dir).resolve()
    db_path = work / "compat.db"
    api = api_modules(Path(args.api_dir), db_path)
    app = api["create_app"]()

    report_file = work / "java-report.txt"
    report = report_file.read_text(encoding="utf-8").splitlines() if report_file.exists() else []
    meta = json.loads((work / "meta.json").read_text(encoding="utf-8"))

    with app.app_context():
        raw_events = list(api["db"].session.query(api["RawEvent"]).all())
        domains = list(api["db"].session.query(api["Domain"]).all())
        heartbeats = list(api["db"].session.query(api["Heartbeat"]).all())
        keys = list(api["db"].session.query(api["ApiKey"]).all())

    raw_rows = [
        {
            "event_id": event.event_id,
            "type": event.type,
            "domain": event.domain,
            "player_uuid": event.player_uuid,
        }
        for event in raw_events
    ]
    evidence: dict[str, Any] = {
        "java_report": report,
        "seeded": {
            "server_id": meta["server_id"],
            "workspace_id": meta["workspace_id"],
            "backend_key_prefix": meta["backend_key_prefix"],
            "stored_key_prefix": meta["key_prefix"],
            "api_key_rows": len(keys),
        },
        "raw_event_count": len(raw_rows),
        "raw_events": sorted(raw_rows, key=lambda row: row["event_id"]),
        "domain_rows": [row.domain for row in domains],
        "heartbeat_count": len(heartbeats),
        "heartbeat_online_counts": sorted(row.online_count for row in heartbeats),
    }
    print(json.dumps(evidence, indent=2))

    errors: list[str] = []
    if meta["backend_key_prefix"] != "sk_":
        errors.append("backend KEY_PREFIX is not sk_")
    if len(keys) != 1:
        errors.append(f"expected 1 API key row, got {len(keys)}")
    if len(raw_rows) != len(EXPECTED_EVENT_IDS):
        errors.append(f"expected {len(EXPECTED_EVENT_IDS)} RawEvent rows, got {len(raw_rows)}")
    ids = [row["event_id"] for row in raw_rows]
    if sorted(ids) != sorted(EXPECTED_EVENT_IDS):
        errors.append(f"unexpected event ids: {ids}")
    if len(set(ids)) != len(ids):
        errors.append("resend created duplicate RawEvent rows")
    joins = [row for row in raw_rows if row["type"] == "join"]
    if len(joins) != 1 or joins[0]["domain"] != EXPECTED_DOMAIN:
        errors.append(f"join domain is not normalized: {[row['domain'] for row in joins]}")
    quits = [row for row in raw_rows if row["type"] == "quit"]
    if len(quits) != 1 or quits[0]["domain"] is not None:
        errors.append("API must scope domain to join events only")
    if sorted(row.domain for row in domains) != [EXPECTED_DOMAIN]:
        errors.append(f"expected one Domain row {EXPECTED_DOMAIN!r}, got {evidence['domain_rows']}")
    counts = sorted(row.online_count for row in heartbeats)
    if counts != list(EXPECTED_ONLINE_COUNTS):
        errors.append(f"unexpected heartbeat counts: {counts}")

    if errors:
        for error in errors:
            print(f"VERIFY FAILED: {error}", file=sys.stderr)
        return 1
    print("VERIFY OK: raw events, domain, heartbeats and dedupe all match")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)

    start = sub.add_parser("start", help="seed and serve the temporary API")
    start.add_argument("--api-dir", required=True, help="path to web/api")
    start.add_argument("--work-dir", required=True, help="temporary scratch directory")
    start.set_defaults(func=do_start)

    verify = sub.add_parser("verify", help="verify rows via the API's models")
    verify.add_argument("--api-dir", required=True, help="path to web/api")
    verify.add_argument("--work-dir", required=True, help="same directory used by start")
    verify.set_defaults(func=do_verify)

    args = parser.parse_args()
    return int(args.func(args))


if __name__ == "__main__":
    raise SystemExit(main())

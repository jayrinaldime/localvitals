"""Health intelligence report helper for the `watch-health` skill.

Supports two modes:
  1. Remote API mode (preferred when `WATCH_API_URL` is configured via `--api-url`,
     environment variable, or `<skill-dir>/.env`):
     Calls `GET <WATCH_API_URL>/api/v1/health-report` using Python stdlib only
     (storage-agnostic, zero `core` or database driver imports).
  2. Local DB fallback mode (when `--local` or `--db-url` is passed, or when no
     `WATCH_API_URL` is configured, or when `--fallback-local` recovers from an
     unreachable remote server):
     Lazily imports `core.queries.report.build_health_report` and reads the local
     SQLAlchemy database in read-only mode.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from watch_api import (  # noqa: E402
    DEFAULT_SKILL_ENV_FILE,
    WatchApiError,
    _parse_env_file,
    api_request,
    load_api_config,
)

RANGE_CHOICES = ("7d", "30d", "90d", "1y")


def _resolve_repo_root() -> Path:
    file_env = _parse_env_file(DEFAULT_SKILL_ENV_FILE)
    configured = os.environ.get("WATCH_REPO_ROOT") or file_env.get("WATCH_REPO_ROOT")
    if configured:
        return Path(configured).expanduser().resolve()
    # When running directly from `<repo>/skills/watch-health/scripts/health_report.py`
    candidate = Path(__file__).resolve().parents[3]
    if (candidate / "pyproject.toml").is_file():
        return candidate
    return Path.cwd()


def build_remote_report(
    api_url: str,
    *,
    api_token: str | None = None,
    range_preset: str = "30d",
    target_date: str | None = None,
    step_goal: int = 8000,
    include_incomplete: bool = False,
    timeout: float = 30.0,
) -> dict[str, Any]:
    params: dict[str, Any] = {
        "range": range_preset,
        "step_goal": step_goal,
        "include_incomplete": "true" if include_incomplete else "false",
    }
    if target_date:
        params["date"] = target_date
    report = api_request(
        api_url,
        "/api/v1/health-report",
        token=api_token,
        params=params,
        timeout=timeout,
    )
    report["source"] = {"mode": "remote_api", "api_url": api_url}
    return report


def build_local_report(
    *,
    range_preset: str = "30d",
    target_date: str | None = None,
    step_goal: int = 8000,
    include_incomplete: bool = False,
    db_url: str | None = None,
) -> dict[str, Any]:
    # Lazy imports so remote API mode requires zero DB/ORM dependencies.
    from core.db.connection import build_readonly_engine, build_readonly_session_factory
    from core.queries.report import build_health_report

    db_path = _resolve_repo_root() / "data" / "watch_health.db"
    engine = build_readonly_engine(db_path=db_path, db_url=db_url)
    session_factory = build_readonly_session_factory(engine)
    try:
        with session_factory() as session:
            report = build_health_report(
                session,
                range_preset=range_preset,  # type: ignore[arg-type]
                target_date=target_date,
                step_goal=step_goal,
                include_incomplete=include_incomplete,
            )
            report["source"] = {"mode": "local_db"}
            return report
    finally:
        engine.dispose()


def build_report(
    range_preset: str = "30d",
    target_date: str | None = None,
    step_goal: int = 8000,
    include_incomplete: bool = False,
    db_url: str | None = None,
    api_url: str | None = None,
    api_token: str | None = None,
    force_local: bool = False,
    fallback_local: bool = False,
) -> dict[str, Any]:
    resolved_url, resolved_token = load_api_config(api_url, api_token)
    use_remote = not force_local and resolved_url is not None and (db_url is None or fallback_local)

    if use_remote and resolved_url is not None:
        try:
            return build_remote_report(
                resolved_url,
                api_token=resolved_token,
                range_preset=range_preset,
                target_date=target_date,
                step_goal=step_goal,
                include_incomplete=include_incomplete,
            )
        except WatchApiError as exc:
            if not fallback_local:
                raise
            report = build_local_report(
                range_preset=range_preset,
                target_date=target_date,
                step_goal=step_goal,
                include_incomplete=include_incomplete,
                db_url=db_url,
            )
            report["source"] = {
                "mode": "local_db_fallback",
                "api_url": resolved_url,
                "remote_error": str(exc),
            }
            return report

    return build_local_report(
        range_preset=range_preset,
        target_date=target_date,
        step_goal=step_goal,
        include_incomplete=include_incomplete,
        db_url=db_url,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Generate a JSON health report via remote Watch Health API or local DB."
    )
    parser.add_argument(
        "--range",
        dest="range_preset",
        choices=list(RANGE_CHOICES),
        default="30d",
        help="Trend window (default: 30d)",
    )
    parser.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD (default: latest)")
    parser.add_argument("--step-goal", type=int, default=8000, help="Daily step goal")
    parser.add_argument(
        "--include-incomplete",
        action="store_true",
        help="Include days with <50%% wear coverage in trend calculations",
    )
    parser.add_argument("--api-url", default=None, help="Remote backend URL (or set WATCH_API_URL)")
    parser.add_argument(
        "--api-token", default=None, help="Optional Bearer token (or set WATCH_API_TOKEN)"
    )
    parser.add_argument(
        "--local",
        action="store_true",
        help="Force local DB mode even if WATCH_API_URL is configured",
    )
    parser.add_argument(
        "--fallback-local",
        action="store_true",
        help="Fall back to local DB if the remote API is unreachable",
    )
    parser.add_argument("--db-url", default=None, help="Optional SQLAlchemy DB URL (forces local)")
    args = parser.parse_args(argv)

    try:
        report = build_report(
            range_preset=args.range_preset,
            target_date=args.date,
            step_goal=args.step_goal,
            include_incomplete=args.include_incomplete,
            db_url=args.db_url,
            api_url=args.api_url,
            api_token=args.api_token,
            force_local=args.local,
            fallback_local=args.fallback_local,
        )
    except WatchApiError as exc:
        err_payload = json.dumps({"error": str(exc), "status_code": exc.status_code}, indent=2)
        print(err_payload, file=sys.stderr)
        return 1

    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

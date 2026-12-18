"""Health intelligence report helper for the `health-coach` skill.

Fetches `GET <WATCH_API_URL>/api/v1/health-report` using Python stdlib only
(storage-agnostic, zero `core` or database driver imports).

Configuration lookup order:
  1. Explicit CLI flags (`--api-url`, `--api-token`, `--user`)
  2. Environment variables (`WATCH_API_URL`, `WATCH_API_TOKEN`, `WATCH_PROFILE_SLUG`)
  3. Optional local skill env file (`<skill-dir>/.env`)
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

SCRIPTS_DIR = Path(__file__).resolve().parent
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from watch_api import (  # noqa: E402
    DEFAULT_SKILL_ENV_FILE,
    WatchApiError,
    api_request,
    load_api_config,
    load_user_config,
)

RANGE_CHOICES = ("7d", "30d", "90d", "1y")


def build_remote_report(
    api_url: str,
    *,
    api_token: str | None = None,
    user: str | None = None,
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
    if user:
        params["user"] = user
    report = api_request(
        api_url,
        "/api/v1/health-report",
        token=api_token,
        params=params,
        timeout=timeout,
    )
    report["source"] = {"mode": "remote_api", "api_url": api_url}
    return report


def build_readiness_report(
    api_url: str,
    *,
    api_token: str | None = None,
    user: str | None = None,
    target_date: str | None = None,
    timeout: float = 30.0,
) -> dict[str, Any]:
    params: dict[str, Any] = {}
    if target_date:
        params["date"] = target_date
    if user:
        params["user"] = user
    report = api_request(
        api_url,
        "/api/v1/analytics/readiness",
        token=api_token,
        params=params,
        timeout=timeout,
    )
    report["source"] = {"mode": "remote_api", "api_url": api_url}
    return report


def build_report(
    range_preset: str = "30d",
    target_date: str | None = None,
    step_goal: int = 8000,
    include_incomplete: bool = False,
    readiness_only: bool = False,
    api_url: str | None = None,
    api_token: str | None = None,
    user: str | None = None,
) -> dict[str, Any]:
    resolved_url, resolved_token = load_api_config(api_url, api_token)
    resolved_user = load_user_config(user)
    if not resolved_url:
        raise WatchApiError(
            "WATCH_API_URL is not configured. Set WATCH_API_URL in your environment, "
            f"pass --api-url, or add WATCH_API_URL=http://<host>:8765 to {DEFAULT_SKILL_ENV_FILE}."
        )
    if readiness_only:
        return build_readiness_report(
            resolved_url,
            api_token=resolved_token,
            user=resolved_user,
            target_date=target_date,
        )
    return build_remote_report(
        resolved_url,
        api_token=resolved_token,
        user=resolved_user,
        range_preset=range_preset,
        target_date=target_date,
        step_goal=step_goal,
        include_incomplete=include_incomplete,
    )


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Generate a JSON health report via the remote LocalVitals Health Coach API."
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
    parser.add_argument(
        "--readiness",
        action="store_true",
        help="Return only per-domain data-readiness gating status",
    )
    parser.add_argument("--api-url", default=None, help="Remote backend URL (or set WATCH_API_URL)")
    parser.add_argument(
        "--api-token", default=None, help="Optional Bearer token (or set WATCH_API_TOKEN)"
    )
    parser.add_argument(
        "--user", default=None, help="Target profile slug or ID (or set WATCH_PROFILE_SLUG)"
    )
    args = parser.parse_args(argv)

    try:
        report = build_report(
            range_preset=args.range_preset,
            target_date=args.date,
            step_goal=args.step_goal,
            include_incomplete=args.include_incomplete,
            readiness_only=args.readiness,
            api_url=args.api_url,
            api_token=args.api_token,
            user=args.user,
        )
    except WatchApiError as exc:
        err_payload = json.dumps({"error": str(exc), "status_code": exc.status_code}, indent=2)
        print(err_payload, file=sys.stderr)
        return 1

    print(json.dumps(report, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

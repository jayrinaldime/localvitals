"""Stdlib-only HTTP client and CLI for the Watch Health backend REST API.

Allows the `watch-health` skill to query health reports, daily notes, and device configs,
and trigger remote watch actions (sync, find device, sensor config updates) over HTTP
without coupling to any local database engine or driver.

Configuration lookup order:
  1. Explicit CLI flags (`--api-url`, `--api-token`, `--user`)
  2. Environment variables (`WATCH_API_URL`, `WATCH_API_TOKEN`, `WATCH_PROFILE_SLUG`)
  3. Optional local skill env file (`<skill-dir>/.env`)
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, cast

SKILL_DIR = Path(__file__).resolve().parent.parent
DEFAULT_SKILL_ENV_FILE = SKILL_DIR / ".env"


class WatchApiError(RuntimeError):
    """Raised when a remote Watch Health API request fails."""

    def __init__(self, message: str, *, status_code: int | None = None) -> None:
        super().__init__(message)
        self.status_code = status_code


def _parse_env_file(env_path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not env_path.is_file():
        return values
    try:
        for raw_line in env_path.read_text(encoding="utf-8").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, _, val = line.partition("=")
            key = key.strip()
            val = val.strip()
            if len(val) >= 2 and val[0] == val[-1] and val[0] in ("'", '"'):
                val = val[1:-1]
            if key:
                values[key] = val
    except OSError:
        return {}
    return values


def load_api_config(
    api_url: str | None = None,
    api_token: str | None = None,
    *,
    env_file: Path | None = DEFAULT_SKILL_ENV_FILE,
) -> tuple[str | None, str | None]:
    """Resolve `(api_url, api_token)` from CLI args -> env vars -> skill `.env` file."""
    file_env = _parse_env_file(env_file) if env_file is not None else {}

    resolved_url = (
        api_url
        if api_url is not None
        else os.environ.get("WATCH_API_URL") or file_env.get("WATCH_API_URL")
    )
    resolved_token = (
        api_token
        if api_token is not None
        else os.environ.get("WATCH_API_TOKEN") or file_env.get("WATCH_API_TOKEN")
    )

    clean_url = resolved_url.strip().rstrip("/") if resolved_url and resolved_url.strip() else None
    clean_token = resolved_token.strip() if resolved_token and resolved_token.strip() else None
    return clean_url, clean_token


def load_user_config(
    user: str | None = None,
    *,
    env_file: Path | None = DEFAULT_SKILL_ENV_FILE,
) -> str | None:
    """Resolve target profile slug/id from CLI `--user` -> `WATCH_PROFILE_SLUG` env -> `.env`."""
    file_env = _parse_env_file(env_file) if env_file is not None else {}
    resolved_user = (
        user
        if user is not None
        else os.environ.get("WATCH_PROFILE_SLUG")
        or os.environ.get("WATCH_USER")
        or file_env.get("WATCH_PROFILE_SLUG")
        or file_env.get("WATCH_USER")
    )
    return resolved_user.strip() if resolved_user and resolved_user.strip() else None


def api_request(
    base_url: str,
    path: str,
    *,
    method: str = "GET",
    token: str | None = None,
    params: dict[str, Any] | None = None,
    body: Any = None,
    timeout: float = 30.0,
) -> dict[str, Any]:
    """Perform a JSON HTTP request against the Watch Health backend API."""
    url = f"{base_url.rstrip('/')}/{path.lstrip('/')}"
    parsed_url = urllib.parse.urlparse(url)
    if parsed_url.scheme not in ("http", "https"):
        raise WatchApiError(f"Unsupported URL scheme: {parsed_url.scheme!r} (expected http/https)")
    if params:
        filtered = {k: str(v) for k, v in params.items() if v is not None}
        if filtered:
            url = f"{url}?{urllib.parse.urlencode(filtered)}"

    headers: dict[str, str] = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"

    data_bytes: bytes | None = None
    if body is not None:
        data_bytes = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"

    req = urllib.request.Request(  # noqa: S310
        url, data=data_bytes, headers=headers, method=method.upper()
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:  # noqa: S310
            raw = resp.read().decode("utf-8")
            if not raw.strip():
                return {}
            parsed = json.loads(raw)
            return parsed if isinstance(parsed, dict) else {"data": parsed}
    except urllib.error.HTTPError as exc:
        detail = ""
        try:
            err_body = exc.read().decode("utf-8", errors="replace")
            parsed_err = json.loads(err_body)
            if isinstance(parsed_err, dict) and "detail" in parsed_err:
                detail = str(parsed_err["detail"])
            else:
                detail = err_body.strip()
        except Exception:
            detail = exc.reason if isinstance(exc.reason, str) else ""
        msg = f"HTTP {exc.code} on {method.upper()} {path}: {detail or exc.reason}"
        raise WatchApiError(msg, status_code=exc.code) from exc
    except urllib.error.URLError as exc:
        raise WatchApiError(
            f"Could not reach Watch Health API at {base_url}: {exc.reason}"
        ) from exc
    except TimeoutError as exc:
        raise WatchApiError(f"Request timed out calling {method.upper()} {url}") from exc


def api_download_bytes(
    base_url: str,
    path: str,
    *,
    token: str | None = None,
    params: dict[str, Any] | None = None,
    timeout: float = 30.0,
) -> bytes:
    """Download raw binary bytes (e.g., JPEG meal photo) from the backend API."""
    url = f"{base_url.rstrip('/')}/{path.lstrip('/')}"
    parsed_url = urllib.parse.urlparse(url)
    if parsed_url.scheme not in ("http", "https"):
        raise WatchApiError(f"Unsupported URL scheme: {parsed_url.scheme!r} (expected http/https)")
    if params:
        filtered = {k: str(v) for k, v in params.items() if v is not None}
        if filtered:
            url = f"{url}?{urllib.parse.urlencode(filtered)}"
    headers: dict[str, str] = {"Accept": "*/*"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers, method="GET")  # noqa: S310
    with urllib.request.urlopen(req, timeout=timeout) as resp:  # noqa: S310
        return bytes(resp.read())


def _require_url(args: argparse.Namespace) -> tuple[str, str | None, str | None]:
    url, token = load_api_config(args.api_url, args.api_token)
    if not url:
        raise WatchApiError(
            "WATCH_API_URL is not configured. Set WATCH_API_URL in your environment, "
            f"pass --api-url, or add WATCH_API_URL=http://<host>:8765 to {DEFAULT_SKILL_ENV_FILE}."
        )
    user = load_user_config(getattr(args, "user", None))
    return url, token, user


def _user_params(user: str | None, extra: dict[str, Any] | None = None) -> dict[str, Any] | None:
    params: dict[str, Any] = dict(extra) if extra else {}
    if user:
        params["user"] = user
    return params or None


def _cmd_profiles(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(url, "/api/v1/users", token=token)


def _cmd_report(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params: dict[str, Any] = {
        "range": args.range_preset,
        "step_goal": args.step_goal,
        "include_incomplete": "true" if args.include_incomplete else "false",
    }
    if args.date:
        params["date"] = args.date
    data = api_request(
        url,
        "/api/v1/health-report",
        token=token,
        params=_user_params(user, params),
        timeout=30.0,
    )
    data["source"] = {"mode": "remote_api", "api_url": url}
    return data


def _cmd_meta(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(url, "/api/v1/meta", token=token, params=_user_params(user))


def _cmd_sync(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    body: dict[str, Any] = {}
    if args.days is not None:
        body["days"] = args.days
    if user:
        body["user"] = user
    status = api_request(
        url,
        "/api/v1/sync/trigger",
        method="POST",
        token=token,
        params=_user_params(user),
        body=body,
    )
    if not args.wait:
        return status

    deadline = time.monotonic() + args.timeout
    while status.get("state") == "running" and time.monotonic() < deadline:
        time.sleep(args.poll_interval)
        status = api_request(url, "/api/v1/sync/status", token=token)
    return status


def _cmd_sync_status(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(url, "/api/v1/sync/status", token=token)


def _cmd_find(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/device/find",
        method="POST",
        token=token,
        params=_user_params(user),
        timeout=60.0,
    )


def _cmd_config_get(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(url, "/api/v1/device/config", token=token, params=_user_params(user))


def _cmd_config_clear(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url, "/api/v1/device/config", method="DELETE", token=token, params=_user_params(user)
    )


def _cmd_config_set(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    current = api_request(url, "/api/v1/device/config", token=token, params=_user_params(user))
    payload: dict[str, Any] = {}

    hr_flags = (args.hr, args.hr_interval, args.hr_low, args.hr_high, args.hr_warn)
    if any(v is not None for v in hr_flags):
        hr_entry = current.get("hr_continuous") or {}
        base_hr = hr_entry.get("desired") or hr_entry.get("actual") or {}
        payload["hr_continuous"] = {
            "enabled": (
                args.hr == "on" if args.hr is not None else bool(base_hr.get("enabled", True))
            ),
            "interval_min": (
                args.hr_interval
                if args.hr_interval is not None
                else int(base_hr.get("interval_min", 10))
            ),
            "low_hr_threshold": (
                args.hr_low if args.hr_low is not None else int(base_hr.get("low_hr_threshold", 0))
            ),
            "high_hr_threshold": (
                args.hr_high
                if args.hr_high is not None
                else int(base_hr.get("high_hr_threshold", 0))
            ),
            "warning_switch": (
                args.hr_warn if args.hr_warn is not None else int(base_hr.get("warning_switch", 0))
            ),
        }

    if args.spo2 is not None:
        payload["spo2_timed"] = {"enabled": args.spo2 == "on"}
    if args.stress is not None:
        payload["stress_continuous"] = {"enabled": args.stress == "on"}
    if args.hrv is not None:
        payload["hrv_continuous"] = {"enabled": args.hrv == "on"}

    if not payload:
        raise WatchApiError(
            "No sensor config flags specified. Use --hr, --hr-interval, --spo2, --stress, or --hrv."
        )

    return api_request(
        url,
        "/api/v1/device/config",
        method="PUT",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_notes_list(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/notes",
        token=token,
        params=_user_params(
            user,
            {
                "start_date": args.start_date,
                "end_date": args.end_date,
                "q": args.query,
                "limit": args.limit,
            },
        ),
    )


def _cmd_notes_get(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(url, f"/api/v1/notes/{args.date}", token=token, params=_user_params(user))


def _cmd_notes_set(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    existing = api_request(
        url, f"/api/v1/notes/{args.date}", token=token, params=_user_params(user)
    )
    body: dict[str, Any] = {
        "actual_sleep_start": (
            args.sleep_start if args.sleep_start is not None else existing.get("actual_sleep_start")
        ),
        "actual_sleep_end": (
            args.sleep_end if args.sleep_end is not None else existing.get("actual_sleep_end")
        ),
        "actual_sleep_quality": (
            args.sleep_quality
            if args.sleep_quality is not None
            else existing.get("actual_sleep_quality")
        ),
        "nap_windows": existing.get("nap_windows", []),
        "tags": (
            [t.strip() for t in args.tags.split(",") if t.strip()]
            if args.tags is not None
            else existing.get("tags", [])
        ),
        "notes": args.notes if args.notes is not None else existing.get("notes", ""),
    }
    return api_request(
        url,
        f"/api/v1/notes/{args.date}",
        method="PUT",
        token=token,
        params=_user_params(user),
        body=body,
    )


def _cmd_notes_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/notes/{args.date}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def _cmd_body_summary(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/body/summary",
        token=token,
        params=_user_params(
            user,
            {
                "range": args.range,
                "from": args.start_date,
                "to": args.end_date,
                "limit": args.limit,
            },
        ),
    )


def _cmd_body_weight_add(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    import datetime as dt

    local_date = args.date or dt.date.today().isoformat()
    payload: dict[str, Any] = {
        "local_date": local_date,
        "weight_kg": args.kg,
        "notes": args.notes or "",
    }
    if getattr(args, "bmi", None) is not None:
        payload["bmi"] = args.bmi
    return api_request(
        url,
        "/api/v1/body/weight",
        method="POST",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_body_measurements_summary(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/body/measurements/summary",
        token=token,
        params=_user_params(user, {"range": args.range, "limit": args.limit}),
    )


def _cmd_body_measurements_list(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/body/measurements",
        token=token,
        params=_user_params(user, {"limit": args.limit}),
    )


def _cmd_body_measurements_add(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    import datetime as dt

    parts: dict[str, float] = {}
    for spec in args.parts:
        if "=" not in spec:
            raise RuntimeError(f"Invalid --part '{spec}'. Use key=value.")
        k, v = spec.split("=", 1)
        val = float(v)
        parts[k.strip()] = round(val * 2.54 if args.unit == "in" else val, 2)
    payload = {
        "local_date": args.date or dt.date.today().isoformat(),
        "parts": parts,
        "notes": args.notes or "",
    }
    return api_request(
        url,
        "/api/v1/body/measurements",
        method="POST",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_body_measurements_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/body/measurements/{args.session_id}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def _parse_preset_parts(raw: str) -> list[str]:
    parts = [tok.strip() for tok in raw.split(",") if tok.strip()]
    if not parts:
        raise RuntimeError("--parts must contain at least one body part key.")
    return parts


def _cmd_body_measurements_presets_list(args: argparse.Namespace) -> Any:
    url, token, user = _require_url(args)
    return api_request(
        url,
        "/api/v1/body/measurements/presets",
        token=token,
        params=_user_params(user),
    )


def _cmd_body_measurements_presets_add(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    payload = {
        "name": args.name.strip(),
        "part_keys": _parse_preset_parts(args.parts),
        "sort_order": args.sort_order,
    }
    return api_request(
        url,
        "/api/v1/body/measurements/presets",
        method="POST",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_body_measurements_presets_update(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    payload = {
        "name": args.name.strip(),
        "part_keys": _parse_preset_parts(args.parts),
        "sort_order": args.sort_order,
    }
    return api_request(
        url,
        f"/api/v1/body/measurements/presets/{args.preset_id}",
        method="PUT",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_body_measurements_presets_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/body/measurements/presets/{args.preset_id}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def _cmd_profile_update(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    users = api_request(url, "/api/v1/users", token=token)
    target = None
    if user:
        for u in users:
            if str(u.get("user_id")) == str(user) or u.get("slug") == user:
                target = u
                break
    else:
        target = next((u for u in users if u.get("is_default")), users[0] if users else None)
    if target is None:
        raise RuntimeError("Target user profile not found.")
    body: dict[str, Any] = {}
    if args.birth_date is not None:
        body["birth_date"] = args.birth_date
    if args.sex is not None:
        body["sex"] = args.sex
    if args.height_cm is not None:
        body["height_cm"] = args.height_cm
    return api_request(
        url,
        f"/api/v1/users/{target['user_id']}",
        method="PUT",
        token=token,
        body=body,
    )


def _cmd_scale_list(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(url, "/api/v1/scales", token=token)


def _cmd_scale_scan(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(
        url, "/api/v1/scales/scan", method="POST", token=token, body={"timeout_sec": args.timeout}
    )


def _cmd_scale_pair(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(
        url,
        "/api/v1/scales/pair",
        method="POST",
        token=token,
        body={"mac": args.mac, "name": args.name},
    )


def _cmd_scale_sync(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(url, f"/api/v1/scales/{args.mac}/sync", method="POST", token=token)


def _cmd_scale_inspect(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    return api_request(url, f"/api/v1/scales/{args.mac}/inspect", token=token)


def _cmd_scale_map_slot(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    uid: int | None = None
    if args.user_slug and not args.unbind:
        users = api_request(url, "/api/v1/users", token=token)
        found = next(
            (
                u
                for u in users
                if u.get("slug") == args.user_slug or str(u.get("user_id")) == args.user_slug
            ),
            None,
        )
        if found is None:
            raise RuntimeError(f"User profile not found: {args.user_slug}")
        uid = int(found["user_id"])
    return api_request(
        url,
        f"/api/v1/scales/{args.mac}/slots",
        method="PUT",
        token=token,
        body={
            "slots": [
                {
                    "slot_index": args.slot,
                    "user_id": uid,
                    "ignore_before_date": args.since,
                }
            ]
        },
    )


def _cmd_scale_settings(args: argparse.Namespace) -> dict[str, Any]:
    url, token, _ = _require_url(args)
    body: dict[str, Any] = {}
    if args.interval is not None:
        body["sync_interval_minutes"] = args.interval
    if args.cooldown is not None:
        body["post_data_cooldown_minutes"] = args.cooldown
    if args.max_attempts is not None:
        body["max_daily_attempts"] = args.max_attempts
    return api_request(
        url, f"/api/v1/scales/{args.mac}/settings", method="PATCH", token=token, body=body
    )


def _cmd_body_weight_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/body/weight/{args.log_id}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def _cmd_body_height_add(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    import datetime as dt

    local_date = args.date or dt.date.today().isoformat()
    payload: dict[str, Any] = {
        "local_date": local_date,
        "height_cm": args.cm,
        "notes": args.notes or "",
    }
    return api_request(
        url,
        "/api/v1/body/height",
        method="POST",
        token=token,
        params=_user_params(user),
        body=payload,
    )


def _cmd_body_height_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/body/height/{args.log_id}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def _diet_params(user: str | None, extra: dict[str, Any] | None = None) -> dict[str, Any] | None:
    merged: dict[str, Any] = {}
    if user is not None:
        merged["user_id"] = user
    if extra:
        merged.update(extra)
    return merged or None


def _cmd_diet_summary(args: argparse.Namespace) -> dict[str, Any]:
    import datetime as dt

    url, token, user = _require_url(args)
    anchor = args.date or dt.date.today().isoformat()
    anchor_dt = dt.date.fromisoformat(anchor)
    from_date = (anchor_dt - dt.timedelta(days=max(1, args.days) - 1)).isoformat()
    day_data = api_request(
        url,
        "/api/v1/diet/day",
        token=token,
        params=_diet_params(user, {"date": anchor}),
    )
    range_data = api_request(
        url,
        "/api/v1/diet/range",
        token=token,
        params=_diet_params(user, {"from": from_date, "to": anchor}),
    )
    return {"day": day_data, "range": range_data}


def _cmd_diet_log(args: argparse.Namespace) -> dict[str, Any]:
    import datetime as dt

    url, token, user = _require_url(args)
    local_date = args.date or dt.date.today().isoformat()
    payload: dict[str, Any] = {
        "local_date": local_date,
        "meal_type": args.meal,
        "name": args.name,
        "kcal": args.kcal,
        "serving_label": args.serving,
        "source": "manual",
        "notes": args.notes or "",
    }
    if args.protein is not None:
        payload["protein_g"] = args.protein
    if args.carbs is not None:
        payload["carbs_g"] = args.carbs
    if args.fat is not None:
        payload["fat_g"] = args.fat
    if args.alcohol_kcal is not None:
        payload["alcohol_kcal"] = args.alcohol_kcal
    return api_request(
        url,
        "/api/v1/diet/entries",
        method="POST",
        token=token,
        params=_diet_params(user),
        body=payload,
    )


def _cmd_diet_goals(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    has_updates = any(
        val is not None
        for val in (
            args.goal_type,
            args.kcal,
            args.protein,
            args.carbs,
            args.fat,
            args.rate,
            args.body_fat,
            args.eatback,
            args.water_goal,
        )
    )
    if not has_updates:
        return api_request(
            url,
            "/api/v1/diet/goals",
            token=token,
            params=_diet_params(user),
        )
    current = api_request(url, "/api/v1/diet/goals", token=token, params=_diet_params(user))
    payload: dict[str, Any] = {
        "goal_type": (
            args.goal_type
            if args.goal_type is not None
            else current.get("goal_type", "maintenance")
        ),
        "target_kcal": args.kcal if args.kcal is not None else current.get("target_kcal"),
        "target_protein_g": (
            args.protein if args.protein is not None else current.get("target_protein_g")
        ),
        "target_carbs_g": args.carbs if args.carbs is not None else current.get("target_carbs_g"),
        "target_fat_g": args.fat if args.fat is not None else current.get("target_fat_g"),
        "target_rate_kg_per_week": (
            args.rate if args.rate is not None else current.get("target_rate_kg_per_week")
        ),
        "target_body_fat_pct": (
            args.body_fat if args.body_fat is not None else current.get("target_body_fat_pct")
        ),
        "workout_eatback_pct": (
            args.eatback if args.eatback is not None else current.get("workout_eatback_pct", 0)
        ),
        "water_goal_ml": (
            args.water_goal if args.water_goal is not None else current.get("water_goal_ml", 2000)
        ),
    }
    return api_request(
        url,
        "/api/v1/diet/goals",
        method="PUT",
        token=token,
        params=_diet_params(user),
        body=payload,
    )


def _cmd_diet_pending_list(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params: dict[str, Any] = dict(_diet_params(user) or {})
    params["status"] = args.status
    res = api_request(url, "/api/v1/diet/pending-photos", token=token, params=params)
    photos = res.get("data", []) if isinstance(res, dict) else res
    groups: dict[str, dict[str, Any]] = {}
    for p in photos if isinstance(photos, list) else []:
        gid = p.get("meal_group_uuid") or p.get("client_uuid")
        grp = groups.setdefault(
            gid,
            {
                "meal_group_uuid": gid,
                "local_date": p.get("local_date"),
                "captured_ts_utc": p.get("captured_ts_utc"),
                "meal_type": p.get("meal_type"),
                "maps_url": p.get("maps_url"),
                "latitude": p.get("latitude"),
                "longitude": p.get("longitude"),
                "status": p.get("status"),
                "photos": [],
            },
        )
        if not grp.get("maps_url") and p.get("maps_url"):
            grp["maps_url"] = p.get("maps_url")
            grp["latitude"] = p.get("latitude")
            grp["longitude"] = p.get("longitude")
        grp["photos"].append(
            {
                "client_uuid": p.get("client_uuid"),
                "captured_ts_utc": p.get("captured_ts_utc"),
                "has_image": p.get("has_image"),
                "notes": p.get("notes", ""),
            }
        )
    return {"groups": list(groups.values())}


def _cmd_diet_pending_get_image(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    raw = api_download_bytes(
        url,
        f"/api/v1/diet/pending-photos/{args.client_uuid}/image",
        token=token,
        params=_diet_params(user),
    )
    out_path = (
        Path(args.out)
        if args.out
        else Path("/tmp") / f"meal_photo_{args.client_uuid}.jpg"  # noqa: S108
    )
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(raw)
    return {"client_uuid": args.client_uuid, "path": str(out_path), "bytes": len(raw)}


def _cmd_diet_pending_resolve(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    primary_uuid = args.client_uuids[0]
    extra_uuids = args.client_uuids[1:]
    payload: dict[str, Any] = {
        "meal_type": args.meal,
        "name": args.name,
        "serving_label": args.serving,
        "kcal": args.kcal,
        "protein_g": args.protein,
        "carbs_g": args.carbs,
        "fat_g": args.fat,
        "notes": args.notes,
        "extra_client_uuids": extra_uuids,
        "resolve_group": True,
    }
    if args.date:
        payload["local_date"] = args.date
    return api_request(
        url,
        f"/api/v1/diet/pending-photos/{primary_uuid}/resolve",
        method="POST",
        token=token,
        params=_diet_params(user),
        body=payload,
    )


def _cmd_diet_pending_dismiss(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/diet/pending-photos/{args.client_uuid}/dismiss",
        method="POST",
        token=token,
        params=_diet_params(user),
    )


def _cmd_diet_pending_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/diet/pending-photos/{args.client_uuid}",
        method="DELETE",
        token=token,
        params=_diet_params(user),
    )


def _workout_params(user: str | None) -> dict[str, Any]:
    return {"user": user} if user else {}


def _load_json_arg(path_or_dash: str) -> Any:
    if path_or_dash == "-":
        return json.loads(sys.stdin.read())
    with open(path_or_dash, encoding="utf-8") as fh:
        return json.load(fh)


def _cmd_workouts_summary(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params = _workout_params(user)
    params["limit"] = args.limit
    if args.start:
        params["start"] = args.start
    if args.end:
        params["end"] = args.end
    sessions = api_request(url, "/api/v1/workouts/sessions", token=token, params=params)
    return {"sessions": sessions}


def _cmd_workouts_volume(args: argparse.Namespace) -> Any:
    url, token, user = _require_url(args)
    params = _workout_params(user)
    if args.start and args.end:
        params["start"] = args.start
        params["end"] = args.end
    else:
        params["weeks"] = args.weeks
    return api_request(url, "/api/v1/workouts/volume/weekly", token=token, params=params)


def _cmd_workouts_plans(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    plans = api_request(url, "/api/v1/workouts/plans", token=token, params=_workout_params(user))
    return {"plans": plans}


def _unwrap_list(resp: Any) -> list[dict[str, Any]]:
    """Unwrap list responses that `api_request` wraps in `{"data": [...]}`."""
    if isinstance(resp, list):
        return cast(list[dict[str, Any]], resp)
    if isinstance(resp, dict) and isinstance(resp.get("data"), list):
        return cast(list[dict[str, Any]], resp["data"])
    return []


def _cmd_workouts_exercises(args: argparse.Namespace) -> Any:
    url, token, user = _require_url(args)
    params = _workout_params(user)
    if args.seed:
        return api_request(
            url,
            "/api/v1/workouts/exercises/seed-starter",
            method="POST",
            token=token,
            params=params,
        )
    if args.update is not None:
        existing = _unwrap_list(
            api_request(url, "/api/v1/workouts/exercises", token=token, params=params)
        )
        match = next((e for e in existing if e.get("exercise_id") == args.update), None)
        if match is None:
            raise WatchApiError(f"Exercise {args.update} not found", status_code=404)
        payload = {
            "name": args.name or match["name"],
            "muscle_group": args.muscle_group or match["muscle_group"],
            "target_muscle": (
                args.target_muscle if args.target_muscle is not None else match.get("target_muscle")
            ),
            "equipment_type": args.equipment or match["equipment_type"],
            "weight_basis": args.weight_basis or match["weight_basis"],
            "machine_notes": (
                args.machine_notes
                if args.machine_notes is not None
                else match.get("machine_notes", "")
            ),
            "form_cues": (
                args.form_cues if args.form_cues is not None else match.get("form_cues", "")
            ),
            "demo_video_url": (
                args.demo_url if args.demo_url is not None else match.get("demo_video_url")
            ),
        }
        return api_request(
            url,
            f"/api/v1/workouts/exercises/{args.update}",
            method="PUT",
            token=token,
            params=params,
            body=payload,
        )
    if args.add:
        if not args.name or not args.muscle_group:
            raise WatchApiError("--name and --muscle-group are required with --add")
        payload = {
            "name": args.name,
            "muscle_group": args.muscle_group,
            "target_muscle": args.target_muscle,
            "equipment_type": args.equipment or "machine",
            "weight_basis": args.weight_basis or "total",
            "machine_notes": args.machine_notes or "",
            "form_cues": args.form_cues or "",
            "demo_video_url": args.demo_url,
        }
        return api_request(
            url,
            "/api/v1/workouts/exercises",
            method="POST",
            token=token,
            params=params,
            body=payload,
        )
    return {
        "exercises": _unwrap_list(
            api_request(url, "/api/v1/workouts/exercises", token=token, params=params)
        )
    }


def _cmd_workouts_save_plan(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params = _workout_params(user)
    spec = _load_json_arg(args.json_input)
    if not isinstance(spec, dict):
        raise WatchApiError("save-plan JSON must be an object")

    existing_ex = _unwrap_list(
        api_request(url, "/api/v1/workouts/exercises", token=token, params=params)
    )
    ex_by_name: dict[str, dict[str, Any]] = {str(e["name"]).strip().lower(): e for e in existing_ex}

    for ex_spec in spec.get("exercises", []):
        ex_name = str(ex_spec["name"]).strip()
        key = ex_name.lower()
        found = ex_by_name.get(key)
        if found is None:
            created = api_request(
                url,
                "/api/v1/workouts/exercises",
                method="POST",
                token=token,
                params=params,
                body=ex_spec,
            )
            ex_by_name[key] = created
        elif (
            ex_spec.get("form_cues")
            or ex_spec.get("demo_video_url")
            or ex_spec.get("machine_notes")
        ):
            merged = {
                "name": found["name"],
                "muscle_group": ex_spec.get("muscle_group", found["muscle_group"]),
                "target_muscle": ex_spec.get("target_muscle", found.get("target_muscle")),
                "equipment_type": ex_spec.get("equipment_type", found["equipment_type"]),
                "weight_basis": ex_spec.get("weight_basis", found["weight_basis"]),
                "machine_notes": ex_spec.get("machine_notes", found.get("machine_notes", "")),
                "form_cues": ex_spec.get("form_cues", found.get("form_cues", "")),
                "demo_video_url": ex_spec.get("demo_video_url", found.get("demo_video_url")),
            }
            updated = api_request(
                url,
                f"/api/v1/workouts/exercises/{found['exercise_id']}",
                method="PUT",
                token=token,
                params=params,
                body=merged,
            )
            ex_by_name[key] = updated

    plan_spec = dict(spec.get("plan", spec))
    plan_spec.setdefault("source", "ai_generated")
    resolved_items: list[dict[str, Any]] = []
    for idx, raw_item in enumerate(plan_spec.get("items", [])):
        item = dict(raw_item)
        ex_id = item.get("exercise_id")
        if ex_id is None:
            ex_name = str(item.pop("exercise_name", "")).strip().lower()
            if ex_name not in ex_by_name:
                raise WatchApiError(f"Unknown exercise_name in plan item: {ex_name}")
            ex_id = ex_by_name[ex_name]["exercise_id"]
        else:
            item.pop("exercise_name", None)
        item["exercise_id"] = ex_id
        item.setdefault("exercise_order", idx)
        resolved_items.append(item)
    plan_spec["items"] = resolved_items

    plan_id = plan_spec.pop("plan_id", None)
    if plan_id is not None:
        saved_plan = api_request(
            url,
            f"/api/v1/workouts/plans/{plan_id}",
            method="PUT",
            token=token,
            params=params,
            body=plan_spec,
        )
    else:
        saved_plan = api_request(
            url,
            "/api/v1/workouts/plans",
            method="POST",
            token=token,
            params=params,
            body=plan_spec,
        )

    saved_schedule = None
    if isinstance(spec.get("schedule"), list):
        sched_entries = []
        for entry in spec["schedule"]:
            row = dict(entry)
            if row.get("plan_id") == "$PLAN_ID" or (
                row.get("plan_id") is None and row.get("use_saved_plan")
            ):
                row["plan_id"] = saved_plan["plan_id"]
            row.pop("use_saved_plan", None)
            sched_entries.append(row)
        saved_schedule = api_request(
            url,
            "/api/v1/workouts/schedule",
            method="PUT",
            token=token,
            params=params,
            body=sched_entries,
        )

    result: dict[str, Any] = {"plan": saved_plan}
    if saved_schedule is not None:
        result["schedule"] = saved_schedule
    return result


def _cmd_workouts_schedule(args: argparse.Namespace) -> Any:
    url, token, user = _require_url(args)
    params = _workout_params(user)
    if args.set_json:
        entries = _load_json_arg(args.set_json)
        return api_request(
            url,
            "/api/v1/workouts/schedule",
            method="PUT",
            token=token,
            params=params,
            body=entries,
        )
    if args.day is not None or args.date is not None:
        current = _unwrap_list(
            api_request(url, "/api/v1/workouts/schedule", token=token, params=params)
        )
        cleaned = [
            {
                "client_uuid": e.get("client_uuid"),
                "schedule_type": e["schedule_type"],
                "day_of_week": e.get("day_of_week"),
                "local_date": e.get("local_date"),
                "plan_id": e.get("plan_id"),
                "slot_order": e.get("slot_order", 0),
                "is_active": e.get("is_active", True),
                "notes": e.get("notes", ""),
            }
            for e in current
            if not (
                (
                    args.day is not None
                    and e.get("schedule_type") == "weekly"
                    and e.get("day_of_week") == args.day
                )
                or (
                    args.date is not None
                    and e.get("schedule_type") == "date_override"
                    and e.get("local_date") == args.date
                )
            )
        ]
        cleaned.append(
            {
                "schedule_type": "date_override" if args.date is not None else "weekly",
                "day_of_week": args.day,
                "local_date": args.date,
                "plan_id": args.plan_id,
                "slot_order": 0,
                "is_active": True,
                "notes": args.notes or "",
            }
        )
        return api_request(
            url,
            "/api/v1/workouts/schedule",
            method="PUT",
            token=token,
            params=params,
            body=cleaned,
        )
    return {
        "schedule": _unwrap_list(
            api_request(url, "/api/v1/workouts/schedule", token=token, params=params)
        )
    }


def _cmd_analytics_readiness(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params = _user_params(user)
    if args.date:
        params["date"] = args.date
    return api_request(url, "/api/v1/analytics/readiness", token=token, params=params)


def _cmd_analytics_coach(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params: dict[str, Any] = {**_user_params(user), "modules": args.modules, "days": args.days}
    if args.date:
        params["date"] = args.date
    return api_request(url, "/api/v1/analytics/coach", token=token, params=params)


def _cmd_interventions_list(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    params: dict[str, Any] = {**_user_params(user), "limit": args.limit}
    if args.status:
        params["status"] = args.status
    if args.domain:
        params["domain"] = args.domain
    return api_request(url, "/api/v1/interventions", token=token, params=params)


def _cmd_interventions_add(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    body: dict[str, Any] = {
        "domain": args.domain,
        "title": args.title,
        "change_summary": args.change or "",
        "hypothesis": args.hypothesis or "",
        "evaluation_days": args.eval_days,
    }
    if args.target_metric:
        body["target_metric"] = args.target_metric
    if args.baseline is not None:
        body["baseline_value"] = args.baseline
    if args.date:
        body["created_date"] = args.date
    return api_request(
        url,
        "/api/v1/interventions",
        method="POST",
        token=token,
        params=_user_params(user),
        body=body,
    )


def _cmd_interventions_evaluate(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    body: dict[str, Any] = {"status": args.status}
    if args.notes is not None:
        body["outcome_notes"] = args.notes
    if args.outcome_value is not None:
        body["outcome_value"] = args.outcome_value
    return api_request(
        url,
        f"/api/v1/interventions/{args.intervention_id}",
        method="PUT",
        token=token,
        params=_user_params(user),
        body=body,
    )


def _cmd_interventions_delete(args: argparse.Namespace) -> dict[str, Any]:
    url, token, user = _require_url(args)
    return api_request(
        url,
        f"/api/v1/interventions/{args.intervention_id}",
        method="DELETE",
        token=token,
        params=_user_params(user),
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Remote HTTP API client for the Watch Health backend."
    )
    parser.add_argument("--api-url", default=None, help="Backend base URL (or set WATCH_API_URL)")
    parser.add_argument(
        "--api-token", default=None, help="Optional Bearer token (or set WATCH_API_TOKEN)"
    )
    parser.add_argument(
        "--user", default=None, help="Target profile slug or ID (or set WATCH_PROFILE_SLUG)"
    )

    sub = parser.add_subparsers(dest="command", required=True)

    p_profiles = sub.add_parser("profiles", help="List available user profiles")
    p_profiles.set_defaults(handler=_cmd_profiles)

    p_rep = sub.add_parser("report", help="Fetch compact health intelligence report")
    p_rep.add_argument(
        "--range", dest="range_preset", choices=["7d", "30d", "90d", "1y"], default="30d"
    )
    p_rep.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD")
    p_rep.add_argument("--step-goal", type=int, default=8000)
    p_rep.add_argument("--include-incomplete", action="store_true")
    p_rep.set_defaults(handler=_cmd_report)

    p_meta = sub.add_parser("meta", help="Fetch device metadata and sync freshness")
    p_meta.set_defaults(handler=_cmd_meta)

    p_sync = sub.add_parser("sync", help="Trigger remote watch sync on the backend server")
    p_sync.add_argument("--days", type=int, default=None, help="Lookback days (1-30)")
    p_sync.add_argument("--wait", action="store_true", help="Poll until sync finishes")
    p_sync.add_argument("--poll-interval", type=float, default=2.0)
    p_sync.add_argument("--timeout", type=float, default=120.0)
    p_sync.set_defaults(handler=_cmd_sync)

    p_sync_st = sub.add_parser("sync-status", help="Check current remote sync job status")
    p_sync_st.set_defaults(handler=_cmd_sync_status)

    p_find = sub.add_parser("find", help="Trigger Find Device vibration via the backend server")
    p_find.set_defaults(handler=_cmd_find)

    p_cfg = sub.add_parser("config", help="View or update desired watch sensor settings")
    cfg_sub = p_cfg.add_subparsers(dest="config_action", required=True)
    p_cfg_get = cfg_sub.add_parser("get", help="Read desired vs. actual sensor settings")
    p_cfg_get.set_defaults(handler=_cmd_config_get)

    p_cfg_set = cfg_sub.add_parser("set", help="Queue desired sensor settings for next sync")
    p_cfg_set.add_argument("--hr", choices=["on", "off"], default=None)
    p_cfg_set.add_argument("--hr-interval", type=int, choices=[5, 10, 15, 20, 30, 60], default=None)
    p_cfg_set.add_argument("--hr-low", type=int, default=None)
    p_cfg_set.add_argument("--hr-high", type=int, default=None)
    p_cfg_set.add_argument("--hr-warn", type=int, choices=[0, 1, 2], default=None)
    p_cfg_set.add_argument("--spo2", choices=["on", "off"], default=None)
    p_cfg_set.add_argument("--stress", choices=["on", "off"], default=None)
    p_cfg_set.add_argument("--hrv", choices=["on", "off"], default=None)
    p_cfg_set.set_defaults(handler=_cmd_config_set)

    p_cfg_clear = cfg_sub.add_parser("clear", help="Clear desired sensor config overrides")
    p_cfg_clear.set_defaults(handler=_cmd_config_clear)

    p_notes = sub.add_parser("notes", help="Read or write daily notes & ground-truth sleep logs")
    notes_sub = p_notes.add_subparsers(dest="notes_action", required=True)

    p_nl = notes_sub.add_parser("list", help="List recent daily notes")
    p_nl.add_argument("--from", dest="start_date", default=None)
    p_nl.add_argument("--to", dest="end_date", default=None)
    p_nl.add_argument("--q", dest="query", default=None)
    p_nl.add_argument("--limit", type=int, default=30)
    p_nl.set_defaults(handler=_cmd_notes_list)

    p_ng = notes_sub.add_parser("get", help="Get note for a date (YYYY-MM-DD)")
    p_ng.add_argument("date")
    p_ng.set_defaults(handler=_cmd_notes_get)

    p_ns = notes_sub.add_parser("set", help="Create or update note for a date (YYYY-MM-DD)")
    p_ns.add_argument("date")
    p_ns.add_argument("--sleep-start", default=None, help="HH:MM")
    p_ns.add_argument("--sleep-end", default=None, help="HH:MM")
    p_ns.add_argument("--sleep-quality", type=int, choices=[1, 2, 3, 4, 5], default=None)
    p_ns.add_argument("--tags", default=None, help="Comma-separated tags")
    p_ns.add_argument("--notes", default=None, help="Free-form daily note text")
    p_ns.set_defaults(handler=_cmd_notes_set)

    p_nd = notes_sub.add_parser("delete", help="Delete note for a date (YYYY-MM-DD)")
    p_nd.add_argument("date")
    p_nd.set_defaults(handler=_cmd_notes_delete)

    p_body = sub.add_parser("body", help="Read or log dated body weight & height entries")
    body_sub = p_body.add_subparsers(dest="body_action", required=True)

    p_bs = body_sub.add_parser("summary", help="Fetch body weight, height, BMI, and history")
    p_bs.add_argument("--range", default="30d", choices=["1d", "30d", "90d", "1y", "all"])
    p_bs.add_argument("--from", dest="start_date", default=None)
    p_bs.add_argument("--to", dest="end_date", default=None)
    p_bs.add_argument("--limit", type=int, default=90)
    p_bs.set_defaults(handler=_cmd_body_summary)

    p_bw = body_sub.add_parser("weight", help="Add or delete body weight logs")
    bw_sub = p_bw.add_subparsers(dest="weight_action", required=True)
    p_bwa = bw_sub.add_parser("add", help="Log body weight in kg")
    p_bwa.add_argument("kg", type=float)
    p_bwa.add_argument("--date", default=None, help="YYYY-MM-DD (default: today)")
    p_bwa.add_argument("--bmi", type=float, default=None, help="Optional BMI")
    p_bwa.add_argument("--notes", default="", help="Optional note")
    p_bwa.set_defaults(handler=_cmd_body_weight_add)
    p_bwd = bw_sub.add_parser("delete", help="Delete a weight log by ID")
    p_bwd.add_argument("log_id", type=int)
    p_bwd.set_defaults(handler=_cmd_body_weight_delete)

    p_bh = body_sub.add_parser("height", help="Add or delete body height logs")
    bh_sub = p_bh.add_subparsers(dest="height_action", required=True)
    p_bha = bh_sub.add_parser("add", help="Log body height in cm")
    p_bha.add_argument("cm", type=float)
    p_bha.add_argument("--date", default=None, help="YYYY-MM-DD (default: today)")
    p_bha.add_argument("--notes", default="", help="Optional note")
    p_bha.set_defaults(handler=_cmd_body_height_add)
    p_bhd = bh_sub.add_parser("delete", help="Delete a height log by ID")
    p_bhd.add_argument("log_id", type=int)
    p_bhd.set_defaults(handler=_cmd_body_height_delete)

    p_bm = body_sub.add_parser("measurements", help="Read, log, or delete body tape measurements")
    bm_sub = p_bm.add_subparsers(dest="measurements_action", required=True)
    p_bms = bm_sub.add_parser(
        "summary", help="Fetch tape circumference summary, ratios, and Biggest Impact"
    )
    p_bms.add_argument("--range", choices=["1d", "30d", "90d", "1y", "all"], default="30d")
    p_bms.add_argument("--limit", type=int, default=100)
    p_bms.set_defaults(handler=_cmd_body_measurements_summary)
    p_bml = bm_sub.add_parser("list", help="List tape measurement sessions")
    p_bml.add_argument("--limit", type=int, default=30)
    p_bml.set_defaults(handler=_cmd_body_measurements_list)
    p_bma = bm_sub.add_parser("add", help="Log a tape measurement session")
    p_bma.add_argument("--part", dest="parts", action="append", required=True, help="key=value")
    p_bma.add_argument("--unit", choices=["cm", "in"], default="cm")
    p_bma.add_argument("--date", default=None, help="YYYY-MM-DD (default: today)")
    p_bma.add_argument("--notes", default="")
    p_bma.set_defaults(handler=_cmd_body_measurements_add)
    p_bmd = bm_sub.add_parser("delete", help="Delete a tape session by ID")
    p_bmd.add_argument("session_id", type=int)
    p_bmd.set_defaults(handler=_cmd_body_measurements_delete)

    p_bmp = bm_sub.add_parser("presets", help="List, add, update, or delete tape capture presets")
    bmp_sub = p_bmp.add_subparsers(dest="presets_action", required=True)
    p_bmpl = bmp_sub.add_parser("list", help="List saved tape presets")
    p_bmpl.set_defaults(handler=_cmd_body_measurements_presets_list)
    p_bmpa = bmp_sub.add_parser("add", help="Create a tape capture preset")
    p_bmpa.add_argument("--name", required=True)
    p_bmpa.add_argument("--parts", required=True, help="Ordered comma-separated part keys")
    p_bmpa.add_argument("--sort-order", type=int, default=0)
    p_bmpa.set_defaults(handler=_cmd_body_measurements_presets_add)
    p_bmpu = bmp_sub.add_parser("update", help="Update an existing tape capture preset")
    p_bmpu.add_argument("preset_id", type=int)
    p_bmpu.add_argument("--name", required=True)
    p_bmpu.add_argument("--parts", required=True, help="Ordered comma-separated part keys")
    p_bmpu.add_argument("--sort-order", type=int, default=0)
    p_bmpu.set_defaults(handler=_cmd_body_measurements_presets_update)
    p_bmpd = bmp_sub.add_parser("delete", help="Delete a tape capture preset by ID")
    p_bmpd.add_argument("preset_id", type=int)
    p_bmpd.set_defaults(handler=_cmd_body_measurements_presets_delete)

    p_diet = sub.add_parser("diet", help="Read or log diet summaries, meals, and nutrition goals")
    diet_sub = p_diet.add_subparsers(dest="diet_action", required=True)

    p_ds = diet_sub.add_parser("summary", help="Fetch daily & multi-day nutrition summary")
    p_ds.add_argument("--days", type=int, default=7, help="Lookback days (default: 7)")
    p_ds.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD (default: today)")
    p_ds.set_defaults(handler=_cmd_diet_summary)

    p_dl = diet_sub.add_parser("log", help="Log a meal entry")
    p_dl.add_argument(
        "--meal",
        choices=["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"],
        default="snack",
    )
    p_dl.add_argument("--name", required=True)
    p_dl.add_argument("--kcal", type=float, required=True)
    p_dl.add_argument("--protein", type=float, default=None)
    p_dl.add_argument("--carbs", type=float, default=None)
    p_dl.add_argument("--fat", type=float, default=None)
    p_dl.add_argument("--alcohol-kcal", type=float, default=None)
    p_dl.add_argument("--serving", default="1 serving")
    p_dl.add_argument("--date", default=None, help="YYYY-MM-DD (default: today)")
    p_dl.add_argument("--notes", default="")
    p_dl.set_defaults(handler=_cmd_diet_log)

    p_dg = diet_sub.add_parser("goals", help="View or update nutrition goals")
    p_dg.add_argument(
        "--goal-type",
        choices=["fat_loss", "lean_bulk", "recomp", "maintenance", "performance"],
        default=None,
    )
    p_dg.add_argument("--kcal", type=float, default=None)
    p_dg.add_argument("--protein", type=float, default=None)
    p_dg.add_argument("--carbs", type=float, default=None)
    p_dg.add_argument("--fat", type=float, default=None)
    p_dg.add_argument("--rate", type=float, default=None, help="Target kg/week")
    p_dg.add_argument("--body-fat", type=float, default=None, help="Target body fat pct")
    p_dg.add_argument("--eatback", type=int, choices=[0, 50], default=None)
    p_dg.add_argument("--water-goal", type=int, default=None, help="Daily water goal in ml")
    p_dg.set_defaults(handler=_cmd_diet_goals)

    p_dp = diet_sub.add_parser(
        "pending", help="List, inspect, resolve, dismiss, or delete pending meal photos"
    )
    dp_sub = p_dp.add_subparsers(dest="pending_action", required=True)

    p_dpl = dp_sub.add_parser("list", help="List pending meal photos grouped by meal_group_uuid")
    p_dpl.add_argument(
        "--status", choices=["pending", "logged", "dismissed", "all"], default="pending"
    )
    p_dpl.set_defaults(handler=_cmd_diet_pending_list)

    p_dpg = dp_sub.add_parser("get-image", help="Download a pending meal photo JPEG locally")
    p_dpg.add_argument("client_uuid")
    p_dpg.add_argument(
        "--out", default=None, help="Output file path (default: /tmp/meal_photo_<uuid>.jpg)"
    )
    p_dpg.set_defaults(handler=_cmd_diet_pending_get_image)

    p_dpr = dp_sub.add_parser("resolve", help="Resolve 1 or more angle photos into 1 MealEntry")
    p_dpr.add_argument("client_uuids", nargs="+", help="One or more photo client_uuids")
    p_dpr.add_argument(
        "--meal",
        choices=["breakfast", "lunch", "dinner", "snack", "pre_workout", "post_workout"],
        default=None,
    )
    p_dpr.add_argument("--name", required=True)
    p_dpr.add_argument("--kcal", type=float, required=True)
    p_dpr.add_argument("--protein", type=float, default=None)
    p_dpr.add_argument("--carbs", type=float, default=None)
    p_dpr.add_argument("--fat", type=float, default=None)
    p_dpr.add_argument("--serving", default="1 serving")
    p_dpr.add_argument("--date", default=None, help="YYYY-MM-DD override")
    p_dpr.add_argument("--notes", default="")
    p_dpr.set_defaults(handler=_cmd_diet_pending_resolve)

    p_dpd = dp_sub.add_parser("dismiss", help="Dismiss a pending meal photo")
    p_dpd.add_argument("client_uuid")
    p_dpd.set_defaults(handler=_cmd_diet_pending_dismiss)

    p_dpdel = dp_sub.add_parser("delete", help="Soft-delete a meal photo and remove its JPEG")
    p_dpdel.add_argument("client_uuid")
    p_dpdel.set_defaults(handler=_cmd_diet_pending_delete)

    p_wo = sub.add_parser("workouts", help="Inspect workouts, PRs, volume, plans, and schedules")
    wo_sub = p_wo.add_subparsers(dest="workouts_action", required=True)

    p_ws = wo_sub.add_parser("summary", help="List recent workout sessions")
    p_ws.add_argument("--limit", type=int, default=14)
    p_ws.add_argument("--start", default=None, help="YYYY-MM-DD")
    p_ws.add_argument("--end", default=None, help="YYYY-MM-DD")
    p_ws.set_defaults(handler=_cmd_workouts_summary)

    p_wv = wo_sub.add_parser("volume", help="Weekly working sets & tonnage by muscle group")
    p_wv.add_argument("--weeks", type=int, default=8)
    p_wv.add_argument("--start", default=None, help="YYYY-MM-DD")
    p_wv.add_argument("--end", default=None, help="YYYY-MM-DD")
    p_wv.set_defaults(handler=_cmd_workouts_volume)

    p_wp = wo_sub.add_parser("plans", help="List saved workout plans")
    p_wp.set_defaults(handler=_cmd_workouts_plans)

    p_we = wo_sub.add_parser("exercises", help="List, seed, add, or update exercises")
    p_we.add_argument("--seed", action="store_true", help="Seed starter ~27 beginner exercises")
    p_we.add_argument("--add", action="store_true", help="Create a new exercise")
    p_we.add_argument("--update", type=int, default=None, help="Exercise ID to update")
    p_we.add_argument("--name", default=None)
    p_we.add_argument("--muscle-group", default=None)
    p_we.add_argument("--target-muscle", default=None)
    p_we.add_argument("--equipment", default=None)
    p_we.add_argument("--weight-basis", choices=["total", "per_hand", "bodyweight"], default=None)
    p_we.add_argument("--machine-notes", default=None)
    p_we.add_argument("--form-cues", default=None)
    p_we.add_argument("--demo-url", default=None, help="https:// YouTube form demo URL")
    p_we.set_defaults(handler=_cmd_workouts_exercises)

    p_wsp = wo_sub.add_parser("save-plan", help="Create/update an AI-generated workout plan")
    p_wsp.add_argument(
        "--json",
        dest="json_input",
        required=True,
        help="Path to JSON file or '-' for stdin",
    )
    p_wsp.set_defaults(handler=_cmd_workouts_save_plan)

    p_wsc = wo_sub.add_parser("schedule", help="View or update weekly split / date overrides")
    p_wsc.add_argument("--set-json", default=None, help="JSON file or '-' of schedule entries")
    p_wsc.add_argument("--day", type=int, choices=range(7), default=None, help="0=Mon..6=Sun")
    p_wsc.add_argument("--date", default=None, help="YYYY-MM-DD date override")
    p_wsc.add_argument("--plan-id", type=int, default=None, help="Plan ID (omit for Rest Day)")
    p_wsc.add_argument("--notes", default="")
    p_wsc.set_defaults(handler=_cmd_workouts_schedule)

    p_prof_upd = sub.add_parser("profile-update", help="Update profile birth_date, sex, height_cm")
    p_prof_upd.add_argument("--birth-date", default=None, help="YYYY-MM-DD")
    p_prof_upd.add_argument("--sex", choices=["male", "female", "other"], default=None)
    p_prof_upd.add_argument("--height-cm", type=float, default=None)
    p_prof_upd.set_defaults(handler=_cmd_profile_update)

    p_scale = sub.add_parser("scale", help="Manage BLE smart scales, slots, and sync")
    sc_sub = p_scale.add_subparsers(dest="scale_action", required=True)
    sc_list = sc_sub.add_parser("list", help="List registered smart scales")
    sc_list.set_defaults(handler=_cmd_scale_list)

    sc_scan = sc_sub.add_parser("scan", help="Scan for BLE smart scales")
    sc_scan.add_argument("--timeout", type=float, default=10.0)
    sc_scan.set_defaults(handler=_cmd_scale_scan)

    sc_pair = sc_sub.add_parser("pair", help="Pair/re-pair a BLE smart scale")
    sc_pair.add_argument("mac")
    sc_pair.add_argument("--name", default=None)
    sc_pair.set_defaults(handler=_cmd_scale_pair)

    sc_sync = sc_sub.add_parser("sync", help="Trigger immediate scale sync")
    sc_sync.add_argument("mac")
    sc_sync.set_defaults(handler=_cmd_scale_sync)

    sc_insp = sc_sub.add_parser("inspect", help="Run scale GATT/battery/EEPROM diagnostics")
    sc_insp.add_argument("mac")
    sc_insp.set_defaults(handler=_cmd_scale_inspect)

    sc_map = sc_sub.add_parser("map-slot", help="Map scale slot 1..4 to a user profile")
    sc_map.add_argument("mac")
    sc_map.add_argument("slot", type=int, choices=[1, 2, 3, 4])
    sc_map.add_argument("--user-slug", default=None)
    sc_map.add_argument("--unbind", action="store_true")
    sc_map.add_argument("--since", default=None, help="YYYY-MM-DD watermark")
    sc_map.set_defaults(handler=_cmd_scale_map_slot)

    sc_set = sc_sub.add_parser("settings", help="Update scale rate-limit settings")
    sc_set.add_argument("mac")
    sc_set.add_argument("--interval", type=int, default=None)
    sc_set.add_argument("--cooldown", type=int, default=None)
    sc_set.add_argument("--max-attempts", type=int, default=None)
    sc_set.set_defaults(handler=_cmd_scale_settings)

    p_an = sub.add_parser("analytics", help="Data readiness and cross-domain coach analytics")
    an_sub = p_an.add_subparsers(dest="analytics_cmd", required=True)
    an_r = an_sub.add_parser("readiness", help="Check per-domain data-readiness gating")
    an_r.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD")
    an_r.set_defaults(handler=_cmd_analytics_readiness)

    an_c = an_sub.add_parser("coach", help="Run deterministic cross-domain analytics")
    an_c.add_argument(
        "--modules",
        default="all",
        help="Comma-separated modules or 'all'",
    )
    an_c.add_argument("--days", type=int, default=60)
    an_c.add_argument("--date", default=None, help="Anchor date YYYY-MM-DD")
    an_c.set_defaults(handler=_cmd_analytics_coach)

    p_iv = sub.add_parser("interventions", help="Manage closed-loop coaching interventions")
    iv_sub = p_iv.add_subparsers(dest="interventions_cmd", required=True)
    iv_l = iv_sub.add_parser("list", help="List coaching interventions")
    iv_l.add_argument("--status", default=None)
    iv_l.add_argument("--domain", default=None)
    iv_l.add_argument("--limit", type=int, default=50)
    iv_l.set_defaults(handler=_cmd_interventions_list)

    iv_a = iv_sub.add_parser("add", help="Record an approved coaching intervention")
    iv_a.add_argument(
        "--domain",
        choices=["diet", "workout", "sleep", "lifestyle", "other"],
        default="lifestyle",
    )
    iv_a.add_argument("--title", required=True)
    iv_a.add_argument("--change", default="")
    iv_a.add_argument("--hypothesis", default="")
    iv_a.add_argument("--target-metric", default=None)
    iv_a.add_argument("--baseline", type=float, default=None)
    iv_a.add_argument("--eval-days", type=int, default=14)
    iv_a.add_argument("--date", default=None, help="YYYY-MM-DD")
    iv_a.set_defaults(handler=_cmd_interventions_add)

    iv_e = iv_sub.add_parser("evaluate", help="Evaluate an existing coaching intervention")
    iv_e.add_argument("intervention_id", type=int)
    iv_e.add_argument(
        "--status",
        choices=[
            "active",
            "evaluated_worked",
            "evaluated_neutral",
            "evaluated_reverted",
            "cancelled",
        ],
        required=True,
    )
    iv_e.add_argument("--outcome-value", type=float, default=None)
    iv_e.add_argument("--notes", default=None)
    iv_e.set_defaults(handler=_cmd_interventions_evaluate)

    iv_d = iv_sub.add_parser("delete", help="Delete a coaching intervention")
    iv_d.add_argument("intervention_id", type=int)
    iv_d.set_defaults(handler=_cmd_interventions_delete)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        result = args.handler(args)
        print(json.dumps(result, indent=2))
        return 0
    except WatchApiError as exc:
        err_payload = json.dumps({"error": str(exc), "status_code": exc.status_code}, indent=2)
        print(err_payload, file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())

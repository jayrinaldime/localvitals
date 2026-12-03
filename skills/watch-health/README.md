# `watch-health` Antigravity Skill

An AI agent skill for grounded personal health insights, sleep/trend analysis, daily note journaling, and watch control for the **VWAR Air Ultra Smart Band (`HK13_XXXX`)** platform.

## How It Works

- Talks to your always-on `web_dashboard` backend (`/api/v1/*`) using Python's standard library only — **zero database coupling and zero third-party packages required**.
- Supports health intelligence reports (`GET /api/v1/health-report`, including profile age/sex and `body_metrics` weight/height/BMI trends), dated body weight & height logging (`/api/v1/body/*`), daily notes & ground-truth sleep logging (`/api/v1/notes`), desired sensor config updates (`/api/v1/device/config`), remote sync triggers (`/api/v1/sync/trigger`), and Find Device (`/api/v1/device/find`).

## Installation

Symlink (recommended so `git pull` keeps the skill updated) or copy this directory into your Antigravity global skills folder:

```bash
ln -s "$(pwd)/skills/watch-health" ~/.gemini/config/skills/watch-health
```

## Configuration (Remote API Mode)

Copy `.env.template` to `.env` (gitignored) inside the skill directory and set your server URL:

```bash
cp skills/watch-health/.env.template skills/watch-health/.env
```

```env
WATCH_API_URL=http://<your-server-host>:8765
# Optional — only if WATCH_API_TOKEN is also set on the web_dashboard server
# WATCH_API_TOKEN=your-secret-token
```

Configuration lookup priority: CLI flags (`--api-url`, `--api-token`) → environment variables (`WATCH_API_URL`, `WATCH_API_TOKEN`) → `skills/watch-health/.env`.

## Quick Verification

```bash
# Fetch a 30-day health report from the remote Watch Health API
python3 skills/watch-health/scripts/health_report.py --range 30d

# Trigger a remote sync and wait for completion
python3 skills/watch-health/scripts/watch_api.py sync --wait

# View or update desired watch sensor settings (e.g., HR interval -> 30 min)
python3 skills/watch-health/scripts/watch_api.py config get
python3 skills/watch-health/scripts/watch_api.py config set --hr-interval 30

# Read or log daily notes & ground-truth sleep times
python3 skills/watch-health/scripts/watch_api.py notes list --limit 14
python3 skills/watch-health/scripts/watch_api.py notes set 2026-12-03 \
  --sleep-start 23:30 --sleep-end 07:15 --sleep-quality 4 --tags gym --notes "Good recovery"

# Read or log body weight & height entries (per profile)
python3 skills/watch-health/scripts/watch_api.py body summary
python3 skills/watch-health/scripts/watch_api.py body weight add 70.5 --body-fat 17.5 --notes "Morning fasted"
python3 skills/watch-health/scripts/watch_api.py body height add 175.0 --notes "Checkup"

# Ring/vibrate the watch via the home server
python3 skills/watch-health/scripts/watch_api.py find
```

## Files

- [`SKILL.md`](./SKILL.md) — Agent skill instructions and analysis workflow.
- [`scripts/health_report.py`](./scripts/health_report.py) — Stdlib-only remote HTTP API health report fetcher.
- [`scripts/watch_api.py`](./scripts/watch_api.py) — Stdlib-only REST API client CLI for reports, sync, find, config, daily notes, and body weight/height logs.
- [`references/watch_reference.md`](./references/watch_reference.md) — Hardware capabilities, metric thresholds, and API endpoints.
- [`.env.template`](./.env.template) — Template for remote API skill configuration.

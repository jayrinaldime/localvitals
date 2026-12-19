# `health-coach` Antigravity Skill

An AI agent skill for grounded personal health coaching, cross-domain cause-and-effect analytics, biweekly diet & gym plan loops, daily note journaling, and LocalVitals device control (`HK13_XXXX` smartwatch, Omron `KRD-703T` smart scale, Renpho `R-Y002` body tape).

## How It Works

- Talks to your always-on `web_dashboard` backend (`/api/v1/*`) using Python's standard library only — **zero database coupling and zero third-party packages required**.
- Supports health intelligence reports (`GET /api/v1/health-report`), data-readiness gating & cross-domain analytics (`/api/v1/analytics/*`), closed-loop intervention memory (`/api/v1/interventions`), body weight/height/scale/tape logs (`/api/v1/body/*`), diet & pending meal photos (`/api/v1/diet/*`), workouts & AI plans (`/api/v1/workouts/*`), daily notes & ground-truth sleep logging (`/api/v1/notes`), watch sensor configs (`/api/v1/device/config`), remote sync triggers (`/api/v1/sync/trigger`), and Find Device (`/api/v1/device/find`).

## Installation

Symlink (recommended so `git pull` keeps the skill updated) or copy this directory into your Antigravity global skills folder:

```bash
ln -s "$(pwd)/skills/health-coach" ~/.gemini/config/skills/health-coach
```

## Configuration (Remote API Mode)

Copy `.env.template` to `.env` (gitignored) inside the skill directory and set your server URL:

```bash
cp skills/health-coach/.env.template skills/health-coach/.env
```

```env
WATCH_API_URL=http://<your-server-host>:8765
# Optional — only if WATCH_API_TOKEN is also set on the web_dashboard server
# WATCH_API_TOKEN=your-secret-token
```

Configuration lookup priority: CLI flags (`--api-url`, `--api-token`) → environment variables (`WATCH_API_URL`, `WATCH_API_TOKEN`) → `skills/health-coach/.env`.

## Quick Verification

```bash
# Fetch a 30-day health report (including data readiness)
python3 skills/health-coach/scripts/health_report.py --range 30d

# Check per-domain data readiness only
python3 skills/health-coach/scripts/health_report.py --readiness

# Run cross-domain analytics
python3 skills/health-coach/scripts/watch_api.py analytics coach --modules all --days 60

# Trigger a remote watch sync and wait for completion
python3 skills/health-coach/scripts/watch_api.py sync --wait

# Log daily notes & ground-truth sleep times
python3 skills/health-coach/scripts/watch_api.py notes set 2026-12-03 \
  --sleep-start 23:30 --sleep-end 07:15 --sleep-quality 4 --tags gym --notes "Good recovery"
```

## Files

- [`SKILL.md`](./SKILL.md) — Agent skill instructions and coaching workflows.
- [`scripts/health_report.py`](./scripts/health_report.py) — Stdlib-only remote HTTP API health report & readiness fetcher.
- [`scripts/watch_api.py`](./scripts/watch_api.py) — Stdlib-only REST API client CLI for analytics, interventions, reports, sync, find, config, notes, body, scale, diet, and workouts.
- [`references/health_reference.md`](./references/health_reference.md) — Hardware capabilities, metric thresholds, and data-readiness durations.
- [`.env.template`](./.env.template) — Template for remote API skill configuration.
- [`assets/workspace-template/`](./assets/workspace-template/README.md) — Starter template for initializing a private `health-coach` memory workspace.

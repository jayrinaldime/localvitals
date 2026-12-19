# Health Coach Wiki Rules (`AGENTS.md`)

1. **Source of Truth:** Always query the LocalVitals backend API via `health-coach` (`health_report.py` / `watch_api.py`) for raw biometrics, diet, body metrics, and workouts.
2. **Data-Readiness Gating:** Never record a cause-and-effect trigger as established fact until the backend `readiness` check reports `status: "ready"`.
3. **Update Memory on Every Review:**
   - Append a dated entry to `log.md` after every biweekly review, approved plan change, or intervention evaluation.
   - Keep `index.md` updated with active goals, experiments, and confirmed triggers.
   - Record learned food/timing responses under `triggers/`, training/deload notes under `training/`, and N-of-1 trials under `experiments/`.
4. **Privacy:** Keep this repository **private**. Never push personal health metrics, logs, or tokens to public repositories.

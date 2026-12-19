# Workspace Rules (`AGENTS.md`)

Always follow these rules in this repository:

1. **Read Project Context First:**
   - Before starting work or making design choices, read [`docs/notes.md`](./docs/notes.md) and [`docs/decisions.md`](./docs/decisions.md) (and [`docs/prd.md`](./docs/prd.md) / the active story file as needed).
   - When working on `android_app/` or Android epics/stories in `epics/`, also read [`android_app/AGENTS.md`](./android_app/AGENTS.md), [`android_app/docs/notes.md`](./android_app/docs/notes.md), and [`android_app/docs/decisions.md`](./android_app/docs/decisions.md) first.

2. **Always Preserve Verifiable Evidence:**
   - For every story you execute, save raw/verifiable evidence files (command outputs, inventories, USB dumps, disassembly notes, logs, benchmarks, screenshots) in `epics/<epic>/artifacts/` (or `epics/done/<epic>/artifacts/` for archived epics) using the naming convention `story-X.Y-<description>.<ext>`.
   - Link every evidence file in that story's `## Evidence & Artifacts` section so findings can be double-checked later.
   - Never commit proprietary extracted NaturalPoint binaries or firmware to git; store only clean-room notes, hashes, and analysis artifacts.

3. **Keep `decisions.md` Up to Date:**
   - Whenever a meaningful technical, architectural, or scope decision is made, append a numbered entry (`D-XXX`) to [`docs/decisions.md`](./docs/decisions.md) explaining what was decided and why.

4. **Keep Epic & Story Statuses Synchronized:**
   - Use exact status values: `Todo` (`[ ]`), `Ongoing` (`[~]`), `Completed` (`[x]`).
   - Whenever starting, updating, or finishing a story, update the status in **all three places**:
     1. The story file (`epics/<epic>/story-X.Y-*.md`)
     2. The epic index (`epics/<epic>/README.md`) — including the epic's own `**Status:**`
     3. The master index ([`epics/README.md`](./epics/README.md))

5. **Keep Host macOS Clean (Docker for Extra Tooling):**
   - Never install new host packages/tools (e.g., no `brew install`). Use already-installed host tools or disposable Docker images/containers for extra RE/build tooling (see `D-008`).

6. **Communication Style:**
   - Keep replies concise. When asking the user multiple review/design questions, ask **1 by 1**.

7. **Public Repository — Never Store Private Data:**
   - This is a **public Git repository**. Never commit or write real personal/environment details into tracked files (code, tests, docs, `notes.md`, `decisions.md`, workflows, or `.env.template`), including:
     - Bluetooth **MAC addresses** (watch or host BLE adapters) — use dummy placeholders like `AA:BB:CC:DD:EE:FF` or `11:22:33:44:55:66`.
     - Real **device/watch names** — use placeholders like `HK13_XXXX`.
     - **UUIDs / UDIDs** (e.g., macOS CoreBluetooth peripheral UUIDs) — use `00000000-0000-0000-0000-000000000000`.
     - **Server hostnames/names**, **server IP addresses** (LAN or VPN/Tailscale), and **server filesystem paths** — use generic terms (e.g., `Linux host`, `self-hosted server`, `<deploy-dir>`).
     - Credentials, tokens, or personal health databases.
   - Keep all real device/server values strictly in gitignored `.env` files or GitHub Secrets.

8. **Archive Completed Roadmap Features (`roadmap/done/`):**
   - Whenever a feature documented in `roadmap/` is implemented, move its spec file into `roadmap/done/`, update [`roadmap/README.md`](./roadmap/README.md) (moving it from **Planned Features** to **Completed (`done/`)** and updating **Current State**), and update any relative links pointing to the moved file.

9. **Epic Verification & Completion Gate:**
   - Before completing any story or moving on from an epic:
     1. Update [`docs/notes.md`](./docs/notes.md) and [`docs/decisions.md`](./docs/decisions.md) (plus [`android_app/docs/notes.md`](./android_app/docs/notes.md) and [`android_app/docs/decisions.md`](./android_app/docs/decisions.md) for Android work).
     2. Verify all **Automated Unit Test & Lint Criteria** pass for every touched component (`uv run pytest`, `ruff`, `black`, `mypy`; `bun run build` / `tsc` / Biome; `./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug` for Android).
     3. Preserve verifiable evidence in `epics/<epic>/artifacts/` (Rule 2) and synchronize statuses across all 3 places (Rule 4).
     4. Present the epic's **User Acceptance Criteria** checklist (including on-device APK testing for Android epics) so the user can test and give feedback before starting the next epic.

# Workspace Rules (`AGENTS.md`)

Always follow these rules in this repository:

1. **Read Project Context First:**
   - Before starting work or making design choices, read [`notes.md`](./notes.md) and [`decisions.md`](./decisions.md) (and [`prd.md`](./prd.md) / the active story file as needed).

2. **Always Preserve Verifiable Evidence:**
   - For every story you execute, save raw/verifiable evidence files (command outputs, inventories, USB dumps, disassembly notes, logs, benchmarks, screenshots) in `epics/<epic>/artifacts/` using the naming convention `story-X.Y-<description>.<ext>`.
   - Link every evidence file in that story's `## Evidence & Artifacts` section so findings can be double-checked later.
   - Never commit proprietary extracted NaturalPoint binaries or firmware to git; store only clean-room notes, hashes, and analysis artifacts.

3. **Keep `decisions.md` Up to Date:**
   - Whenever a meaningful technical, architectural, or scope decision is made, append a numbered entry (`D-XXX`) to [`decisions.md`](./decisions.md) explaining what was decided and why.

4. **Keep Epic & Story Statuses Synchronized:**
   - Use exact status values: `Todo` (`[ ]`), `Ongoing` (`[~]`), `Completed` (`[x]`).
   - Whenever starting, updating, or finishing a story, update the status in **all three places**:
     1. The story file (`epics/<epic>/story-X.Y-*.md`)
     2. The epic index (`epics/<epic>/README.md`) — including the epic's own `**Status:**`
     3. The master index (`epics/README.md`)

5. **Keep Host macOS Clean (Docker for Extra Tooling):**
   - Never install new host packages/tools (e.g., no `brew install`). Use already-installed host tools or disposable Docker images/containers for extra RE/build tooling (see `D-008`).

6. **Communication Style:**
   - Keep replies concise. When asking the user multiple review/design questions, ask **1 by 1**.

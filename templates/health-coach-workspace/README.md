# Personal Health Coach Workspace (Private)

A private, version-controlled Markdown memory workspace for the LocalVitals **`health-coach`** skill (inspired by the LLM Wiki pattern).

## Setup

1. Clone or use this directory as a **private** Git repository.
2. Copy `.env.template` to `.env` and configure your LocalVitals backend URL:
   ```bash
   cp .env.template .env
   ```
3. Fill in `goals.md` and `profile.md` with your current targets, training preferences, and constraints.
4. Ask your AI assistant (with the `health-coach` skill active) to run a **Daily Readiness Check-In** or **Biweekly Review** and maintain the wiki files here.

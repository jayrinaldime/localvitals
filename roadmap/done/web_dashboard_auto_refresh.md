# Feature: Web Dashboard Auto-Refresh (Active-Tab Freshness)

> **Status:** Completed (`D-016`)  
> **Target Components:** `web_dashboard/` (React/TanStack Query frontend + lightweight backend version metadata)  
> **Related Docs:** [`web_dashboard/architectural_design.md`](../../web_dashboard/architectural_design.md) · [`web_dashboard/prd.md`](../../web_dashboard/prd.md)

---

## Goal

Keep an open `web_dashboard` browser tab automatically synchronized with fresh database data (new `sync_server` / `watchctl` syncs or `daily_notes` updates) whenever the tab is active and **15–20 minutes** (default **20 minutes**) have elapsed since the last refresh—without requiring manual page reloads or wasting requests while the tab is hidden.

---

## Planned Capabilities

1. **Active-Tab Periodic Refresh (Default: 20 Minutes):**
   - While the browser tab is open and visible (`document.visibilityState === "visible"`), track the timestamp of the last successful data refresh and automatically trigger a freshness check once the refresh interval (default **20 minutes**, tuned to align well with `sync_server`'s periodic sync cadence) has passed.
   - Pause background polling while the tab is hidden (`refetchIntervalInBackground: false`) to avoid unnecessary network/server load.
2. **Catch-Up Refresh on Tab Return:**
   - When a previously backgrounded tab becomes active/visible again (`visibilitychange` / window `focus`), check whether at least the configured interval (e.g., 15–20 minutes) has passed since the last refresh (or last active time) and immediately check the server for newer data.
3. **Change-Aware Refresh ("Only Refetch If New Data Is Available"):**
   - Check a lightweight server version indicator (e.g., exposing `sync_version` from `get_sync_version_token` on `/api/v1/meta` or a tiny `/api/v1/version` endpoint covering watch telemetry + `daily_notes` + device configs).
   - Only invalidate and refetch active dashboard queries (`today`, `range`, `trends`, `correlations`, `notes`, `device`) when the server's data version has actually changed—keeping idle refreshes virtually free.
4. **Non-Disruptive UX & Midnight Rollover:**
   - Perform refreshes silently in the background via TanStack Query (`keepPreviousData`) without losing scroll position, active route, or unsaved form drafts on `/notes` or `/device`.
   - If the user is viewing "Today" (`1D` with no pinned historical date) and the local date rolls past midnight with new data available, cleanly advance to the latest date.
   - Optionally display a subtle "Last checked / updated" indicator alongside a manual refresh trigger.

---

## Open Design Questions

- **Interval Default & Configurability:** Start with a fixed **20-minute** interval (or 15 minutes), or expose a selector in frontend `PreferencesContext` (e.g., `Off` / `15m` / `20m` / `30m`)?
- **Version Endpoint Shape:** Reuse `/api/v1/meta` by adding `sync_version` to `MetaResponse`, or add a minimal `GET /api/v1/version` endpoint with zero extra DB queries beyond `get_sync_version_token`?
- **Draft Protection:** Ensure `/notes` and `/device` never overwrite in-progress unsaved form fields if a background refresh fires while the user is actively editing.

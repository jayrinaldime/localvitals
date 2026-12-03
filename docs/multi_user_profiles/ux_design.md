# Multi-User Profiles: `web_dashboard` Visual & UX Flow Design

This document outlines the visual changes and user workflows in `web_dashboard` ([`AppShell.tsx`](../../web_dashboard/frontend/src/components/layout/AppShell.tsx) and [`DevicePage.tsx`](../../web_dashboard/frontend/src/pages/DevicePage.tsx)).

---

## 1. Top Navigation Bar & Profile Switcher (`AppShell`)

The existing header keeps its clean dark layout (`watch-viz` · `Overview` · `Trends` · `Notes` · `Devices`), with a new **Profile Switcher pill** on the right side next to the Settings gear:

```text
┌───────────────────────────────────────────────────────────────────────────────────────┐
│ ● watch-viz   [Overview] [Trends] [Notes] [Devices]     🔋 84%  ↻  ⚙   [ (👤) Alex ▾ ]│
└──────────────────────────────────────────────────────────────────────────┬────────────┘
                                                                           ▼
                                                          ┌─────────────────────────────┐
                                                          │ SWITCH PROFILE              │
                                                          │ ● (🖼️) Alex       1 watch ✓ │
                                                          │   (SK) Sam        1 watch   │
                                                          ├─────────────────────────────┤
                                                          │ ✎  Edit Profile & Photo     │
                                                          │ ＋  Add New Profile          │
                                                          └─────────────────────────────┘
```

- **Avatar display:** Shows the uploaded circular profile photo (`/api/v1/users/{id}/avatar?v=<ts>`), or a colored circle with initials (e.g. `AK`) when no photo is uploaded.
- **Instant 1-click switching:** Clicking another profile immediately switches the active `user_id` (saved in `localStorage`) and reloads `Overview`, `Trends`, `Notes`, and `Devices` for that user. No passwords or privacy locks in v1.
- **Battery pill & Sync button:** Reflect the active profile's primary/active watch(es). If the active profile has 0 watches, the battery pill hides cleanly and shows a subtle `No watch` badge linking to `/device`.

---

## 2. Adding, Editing & Deleting Profiles

### Adding a Profile (`+ Add New Profile` Modal)
- **Fields:**
  - **Profile Picture** *(optional)* — circular dropzone / file picker with live preview (auto-resized, EXIF/GPS stripped, stored locally in `data/avatars/`).
  - **Display Name** *(required)* — e.g. `"Alex"`.
  - **Profile Slug** *(auto-filled from name, editable)* — e.g. `"alex"` (used by `watchctl --user` and `WATCH_USER`).
  - **Timezone** *(defaults to server `TZ`)* and **Units** (`Metric` / `Imperial`).
  - **Multi-Watch Merge Rule** *(defaults to `Highest Value (Max)`, optional `Priority` / `Average`)*.
- Submitting creates the profile and immediately switches into it (with an option to jump straight to `+ Add Watch`).

### Editing & Permanently Deleting a Profile (`Edit Profile & Photo` Modal)
- Edit any field above, upload/replace/remove the profile picture, or toggle **"Default Profile"** (used when `watchctl` or `watch-health` has no `--user` / `WATCH_USER` set).
- **Danger Zone — Delete Profile:**
  - Clicking **Delete Profile** opens a confirmation modal:
    > **Delete `<Display Name>` permanently?**
    > This action is **permanent (forever)**. All health history, sleep logs, daily notes, and the profile picture for `<Display Name>` will be permanently erased. Any assigned watches will be unlinked.
    > `[ Cancel ]`   `[ Delete Forever ]`
  - If the user deletes the currently active profile, the app switches to the next remaining profile (or to the First-Time Onboarding Wizard if it was the last profile).

---

## 3. Adding, Managing & Deleting Watches (`/device` → `Devices`)

Because a profile can own **0, 1, or multiple watches** simultaneously, `/device` gains a **My Watches** strip at the top above the existing Sensor Settings, Battery History, and Sync Audit sections:

```text
┌────────────────────────────────────────────────────────────────────────────┐
│ Devices & Sync Audit                                    [ ＋ Add Watch ]   │
├────────────────────────────────────────────────────────────────────────────┤
│  ┌───────────────────────────┐  ┌───────────────────────────┐              │
│  │ ● HK13_XXXX    🔋 84%     │  │ ○ HK13_YYYY    🔋 62%     │              │
│  │   Primary · Synced 8m ago │  │   Secondary · Synced 12m  │              │
│  │   [Sync Now]  [Remove ✕]  │  │   [Sync Now]  [Remove ✕]  │              │
│  └───────────────────────────┘  └───────────────────────────┘              │
│                                                                            │
│  ▼ Selected Watch: HK13_XXXX                                               │
│  [ Watch Sensor Settings (existing) ]  [ Battery History ]  [ Sync Audit ] │
└────────────────────────────────────────────────────────────────────────────┘
```

### Add / Pair Watch Flow (`+ Add Watch` Modal)
```mermaid
flowchart TD
    A["Click '+ Add Watch'"] --> B["BLE Scan via web_dashboard\n(or manual MAC entry)"]
    B --> C{"Select Watch"}
    C -->|"Already owned by\nanother profile"| D["Blocked: Show owner name\n(must unlink there first)"]
    C -->|"Available"| E["Probe Watch History\n(ble_probe_history)"]
    E -->|"<= 1 day of data\n(or unreachable)"| F["Assign to Profile\n& Queue Initial Sync"]
    E -->|"> 1 day of data found"| G["Alert: Watch has prior data!\nChoose action:"]
    G -->|"Reset Watch (0xFF)\n& Start Fresh"| H["Run BLE 0xFF Reset\nthen Assign"]
    G -->|"Keep & Import\nExisting Data"| F
    H --> F
```

### Remove / Delete Watch Flow (`Remove ✕` Modal)
```mermaid
flowchart TD
    A["Click 'Remove' on Watch"] --> B["Confirm Modal:\n'Attempts Factory Reset (0xFF) on watch.\nAll server health history is KEPT.'"]
    B -->|"Confirm"| C["Attempt BLE Factory Reset (0xFF)"]
    C -->|"Success"| D["Watch Wiped & Unlinked\nClear desired_device_configs\nServer history preserved"]
    C -->|"Unreachable over BLE"| E["Prompt: Watch out of range / off.\nRemove from server without wiping watch?"]
    E -->|"Cancel"| F["Keep watch assigned"]
    E -->|"Remove Anyway"| D
```

---

## 4. Brand-New Installation Flow (Empty Database — 0 Users)

```mermaid
flowchart LR
    Boot["Open web_dashboard"] --> Check{"Any users\nin DB?"}
    Check -->|"Yes (existing or\nmigrated DB)"| Dash["Normal Dashboard\n(active profile loaded)"]
    Check -->|"No (brand-new\nempty DB)"| S1["Step 1: Create Your Profile\n(Name, Photo, TZ, Units)"]
    S1 --> S2["Step 2: Pair Your First Watch\n(BLE Scan or 'Skip for now')"]
    S2 -->|"Watch paired"| DashSync["Dashboard\n('Syncing first data…')"]
    S2 -->|"Skipped"| DashEmpty["Dashboard with\n'Pair a Watch' banner\n(Notes & Profile ready)"]
```

- **Brand-new install (0 users):** Opens a clean **2-step Welcome Wizard**:
  1. **Step 1 — Create Your Profile:** Name, optional profile photo, timezone, units (automatically saved as `is_default = 1`).
  2. **Step 2 — Pair Your First Watch:** Runs the exact same BLE Scan / Add Watch flow, with a **"Skip for now"** button so you can still enter the app immediately if your watch isn't nearby.
- **Migrated existing database:** Since `watchctl db migrate` creates the default profile (`user_id = 1`) and links the existing watch, migrated deployments bypass the onboarding wizard and land straight on the dashboard with the profile pill in the top-right corner.

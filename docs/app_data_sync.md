# QWatch Pro — App Background & Data Sync Architecture

Analysis of `com.qcwireless.qcwatch` (`1.0.3.61`, `versionCode 237`) based on the decompiled source under [`src_apk/decompiled/`](../src_apk/decompiled/).

## Executive Summary

QWatch Pro uses a **hybrid sync model**:

1. **Watch-side recording (always on):** The watch continuously records health metrics (5-minute heart rate, 15-minute steps/calories/distance, 30-minute HRV & stress, hourly SpO2, sleep segments, workouts) into its own onboard flash memory, even when disconnected from the phone.
2. **Phone background behavior (lightweight keep-alive):** While the Android process remains alive, the app maintains the BLE GATT connection for real-time features (notifications, calls, Find Phone, remote camera shutter), auto-reconnects when disconnected, and occasionally pulls **only today's step summary (`0x48`)** to update the persistent status-bar notification.
3. **Full health data sync (foreground only):** Pulling complete health history (sleep, HR, HRV, stress, SpO2, 15-minute step details, workouts) and recalculating derived metrics (such as Energy Score / Body Battery) **only runs when the app is opened** (on connect/init or pull-to-refresh on the Home screen).

---

## Sync Matrix

| Activity | Watch (Onboard) | App in Background | App in Foreground (Open) |
| --- | --- | --- | --- |
| Sensor recording (HR, Sleep, Steps, HRV, Stress, SpO2) | Always (buffered on watch) | N/A | N/A |
| BLE GATT connection & auto-reconnect | Advertising / connected | Yes (while process is alive) | Yes |
| Phone → Watch push (calls, SMS, app notifications) | Receives live | Yes (via `MyNotificationService` & receivers) | Yes |
| Watch → Phone triggers (Find Phone `0x22`, Camera) | Sends live | Yes (while process is alive) | Yes |
| Today's summary steps/calories/distance (`0x48`) | Stored on watch | Event-driven only (3-min cooldown) | Every 10 seconds on Home screen |
| Watch battery check (`0x03`) | Stored on watch | On connect/push | Immediately on background → foreground resume |
| **Full health history sync** (Sleep, HR, HRV, Stress, SpO2, Workouts, Energy Score) | Stored on watch | **No** | **Yes (on Home screen connect/init or pull-to-refresh)** |

---

## 1. Background Execution & Keep-Alive Mechanisms

### No Scheduled Periodic Health-Sync Jobs
* Inspecting [`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml) shows **no custom `WorkManager` workers, `JobService`s, or `AlarmManager` jobs** for periodic health data syncing (only standard AndroidX WorkManager library scaffolding).
* The app's only foreground service is [`TrackingService.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/gps/service/TrackingService.java) (`foregroundServiceType="location"`), which is only started by [`GpsRunActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/home/gps/GpsRunActivity.java) during an active phone-tracked GPS workout.

### How the App Stays Alive in the Background
1. **Notification Listener Service:** [`MyNotificationService.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/push/service/MyNotificationService.java) extends `NotificationListenerService`. When notification access is granted, Android keeps this service bound (and restarts the app process if killed) to forward notifications and media metadata to the watch.
2. **Persistent Notification:** [`l8/c.java`](../src_apk/decompiled/sources/l8/c.java) posts an ongoing status-bar notification (ID `95279568`) displaying today's cached step count (`com.qc.today_steps`).
3. **Dynamic System Broadcast Receiver:** In [`QCApplication.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/QCApplication.java) (`e()`), the app dynamically registers [`X7/b.java`](../src_apk/decompiled/sources/X7/b.java) for Bluetooth state/ACL/bond events, screen on/off, `USER_PRESENT` (unlock), `CONNECTIVITY_CHANGE`, `BATTERY_OKAY`, `DATE_CHANGED`, `TIME_SET`, etc.
4. **Battery Optimization Prompts:** Because there is no dedicated BLE foreground service, Android OEM battery optimizers can still kill the process; the app includes `BackgroundRunningGuideOneActivity` and `BackgroundRunningGuideTwoActivity` instructing users to whitelist it.

---

## 2. Background BLE Auto-Reconnect

When the watch disconnects while the app process is alive:
* **Dedicated Reconnect Thread:** [`k8/C1317e.java`](../src_apk/decompiled/sources/k8/C1317e.java) (`"ble-background-thread-1"`, managed by [`k8/C1315c.java`](../src_apk/decompiled/sources/k8/C1315c.java)) loops when disconnected:
  * Retries every **30s to 60s** (incrementing by 1s each attempt).
  * After 60 attempts, backs off to retrying every **5 minutes** (`300000 ms`).
* **Event-Driven Reconnects:** [`X7/b.java`](../src_apk/decompiled/sources/X7/b.java) also schedules reconnect attempts (`f8464i` / `C1315c.c().i()`) on:
  * `ACTION_USER_PRESENT` (phone unlocked — 2s delay)
  * `ACTION_ACL_DISCONNECTED` (22s delay)
  * `ACTION_STATE_CHANGED` (Bluetooth turned on — 2s delay)
  * `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF` (toggles BLE scan/connection state)

---

## 3. What Data Actually Syncs in the Background

In [`X7/b.java`](../src_apk/decompiled/sources/X7/b.java), when system broadcasts such as `CONNECTIVITY_CHANGE`, `BATTERY_OKAY`, `DATE_CHANGED`, `INPUT_METHOD_CHANGED`, or `CLOSE_SYSTEM_DIALOGS` fire, it posts runnable `this.h` → [`D8/b.java`](../src_apk/decompiled/sources/D8/b.java) (`case 2`):

1. **If disconnected:** Updates the notification bar (`l8/c.a()`) and wakes `ble-background-thread-1` (`C1315c.c().i()`).
2. **If connected and in the foreground** (`!AbstractC0606b.G && !AbstractC0606b.F`): Posts EventBus event `p7.r` to [`da/H.java`](../src_apk/decompiled/sources/da/H.java) (Home fragment).
3. **If connected and in the background** (`AbstractC0606b.G || AbstractC0606b.F`, defined in [`b3/AbstractC0606b.java`](../src_apk/decompiled/sources/b3/AbstractC0606b.java)):
   * Checks a **3-minute cooldown** (`Action_lastSyncTodaySteps` / `c1960a.f95698M`).
   * Calls `Z1.f()` ([`e8/Z1.java`](../src_apk/decompiled/sources/e8/Z1.java)), which sends **only command `0x48` (72)** — today's summary steps/calories/distance — to update the notification bar step counter.
   * **Does not** trigger full health history sync.

### Watch-Initiated Background Events
While connected in the background, the app also reacts immediately to watch-initiated BLE events:
* **Find Phone (`0x22` / 34):** Handled in [`QCApplication.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/QCApplication.java) (`f15464i` → [`Ea/h.java`](../src_apk/decompiled/sources/Ea/h.java) `case 8`), playing `R.raw.find` for up to 10s.
* **Remote Camera Shutter:** Handled in [`X7/d.java`](../src_apk/decompiled/sources/X7/d.java) → [`K9/Y0.java`](../src_apk/decompiled/sources/K9/Y0.java) (`k()`), posting a notification if in the background or opening `CameraActivity` if in the foreground.

---

## 4. Foreground / App-Open Data Sync

All full health data synchronization is orchestrated by the Home screen UI and its ViewModel:

* **Full Sync Orchestrator:** [`ha/r0.java`](../src_apk/decompiled/sources/ha/r0.java) (`z()`), triggered from [`da/H.java`](../src_apk/decompiled/sources/da/H.java) (`E0()`).
  * Runs when the Home screen is active and the watch finishes connecting/initializing (`C1638e` → `E0()`), or when the user **pulls to refresh** (`SmartRefreshLayout`).
  * Pulls historical sleep, heart rate, HRV, stress, SpO2, 15-minute step details, and workout sessions, then recomputes Energy Score / Body Battery.
* **Foreground Resume Hook:** [`r7/b.java`](../src_apk/decompiled/sources/r7/b.java) (`ActivityLifecycleCallbacks`) tracks background ↔ foreground transitions:
  * **Background → Foreground (`onActivityResumed`):** Immediately queries battery (`0x03`) if connected, or triggers a reconnect (`C1315c.c().j()`) if disconnected.
  * **Foreground → Background (`onActivityPaused`):** Resets the reconnect backoff counter to 30s.
* **10-Second Foreground Polling:** While the Home screen is visible and connected, [`da/m.java`](../src_apk/decompiled/sources/da/m.java) (`"---10秒同步--"`) polls today's step summary (`0x48` via `C1133y.f90543l` → `Z1.f()`) every **10 seconds**.

# QWatch Pro Security, Privacy & Telemetry Analysis

> **APK:** [`src_apk/QWatch+Pro_1.0.3.61_APKPure.apk`](../src_apk/QWatch+Pro_1.0.3.61_APKPure.apk) (`com.qcwireless.qcwatch`, v1.0.3.61, `versionCode 237`, `minSdk 26`, `targetSdk 36`)
> **Decompiled Source:** [`src_apk/decompiled/`](../src_apk/decompiled/)
> **Target Watch:** `HK13_XXXX` (`AA:BB:CC:DD:EE:FF`, FW `HK13_1.00.10_260902`, HW `HK13_V1.0`)
> **Date:** 2026-11-28

---

## Executive Summary

- **No covert spyware found:** Static audit of the decompiled source found **no silent/background microphone recording**, **no silent camera capture**, and **no network exfiltration of SMS, call logs, contacts, clipboard, or notifications**.
- **Significant privacy & hygiene issues found:**
  1. **Unconditional Baidu Location SDK** (`com.baidu.location`, `liblocSDK8b.so`, `libindoor.so`) force-consented on every app startup (`setAgreePrivacy(true)`), running a `:remote` process that scans Wi-Fi BSSIDs and cell towers and triggers high-accuracy GPS every 15 minutes on `MainActivity.onPause()` for weather sync.
  2. **6-hour device/watch telemetry** (`collection/system/info`) reporting static watch MAC, phone brand/model, OS version, country, and user email/UID to `api1.qcwxkjvip.com` / `china.qcwxwire.com`.
  3. **420 junk/decoy Activities (`com.smartapp.*`)** injected into the APK/manifest (classic white-label "vest app" / 马甲包 bloat to evade Play Store duplicate detection).
  4. **Weak network & logging security:** Global cleartext HTTP (`usesCleartextTraffic="true"`), hardcoded API/HMAC keys, and plaintext logging of incoming SMS bodies and phone numbers to Android logcat.
  5. **Unauthenticated BLE GATT access** on `HK13_XXXX` (when disconnected) with static MAC broadcast in plain manufacturer data (`0x1234:fee7aabbccddeeff`).

---

## 1. Suspicious / Anti-Review Junk Code (`com.smartapp.*`)

- **Finding:** [`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml#L1013-L1432) declares **420 randomly named `Activity` classes** under `com.smartapp.a.*` and `com.smartapp.b.*` (e.g., `com.smartapp.a.zgznywagub.BjhwjaubygaActivity`, `com.smartapp.b.fxqukyurem.VgrlrldjfnnActivity`).
- **Behavior:** These classes contain auto-generated dummy UI widget fields and are never launched by the app (only matched by package prefix in [`h7/q.java`](../src_apk/decompiled/sources/h7/q.java#L27)).
- **Assessment:** Typical Chinese white-label "vest app" (马甲包) junk-code injection used to vary DEX/manifest hashes across multiple Play Store listings. Not malicious payload execution, but a strong indicator of low software-trust practices.

---

## 2. Location Tracking & Third-Party SDKs

### 2.1 Baidu Location SDK (`com.baidu.location`)
- **Forced Privacy Consent:** [`QCApplication.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/QCApplication.java#L546) unconditionally executes `LocationClient.setAgreePrivacy(true)` on every app launch before any user consent prompt.
- **Background Remote Process & Radio Scanning:** Declares `com.baidu.location.f` with `android:process=":remote"` ([`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml#L595-L598)) backed by native libraries `liblocSDK8b.so` and `libindoor.so`. Collects nearby Wi-Fi APs (`wifiManager.getScanResults()` in [`com/baidu/location/f/a/d.java`](../src_apk/decompiled/sources/com/baidu/location/f/a/d.java#L173)) and cell towers (`telephonyManager.getAllCellInfo()` in [`com/baidu/location/f/a/a.java`](../src_apk/decompiled/sources/com/baidu/location/f/a/a.java#L1664)).
- **Baidu Endpoints:** Communicates with `loc.map.baidu.com/sdk.php`, `aispace.baidu.com/aispacelbs/receiver/recordlog`, `daup.map.baidu.com/cltr/rcvr`, `itsdata.map.baidu.com/long-conn-gps/sdk.php`, and **cleartext** `http://ofloc.map.baidu.com/offline_loc`.
- **Non-Workout Triggers:**
  - **Weather Sync (`onPause`):** [`MainActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/activity/MainActivity.java#L1073-L1086) invokes `QCApplication.b()` every 15 minutes (`+900s`) when leaving the app, starting Baidu `LocationMode.Hight_Accuracy` ([`h7/m.java`](../src_apk/decompiled/sources/h7/m.java#L69-L100)) and uploading exact coordinates and city to `weather-com/five-days-forecastAndroid` ([`h7/g.java`](../src_apk/decompiled/sources/h7/g.java#L28-L80)).
  - **Home Screen (Muslim Prayer Times):** [`da/H.java`](../src_apk/decompiled/sources/da/H.java#L2865-L2895) starts Baidu `LocationClient` if the watch capability bitmask enables prayer-time support ([`da/s.java`](../src_apk/decompiled/sources/da/s.java#L531-L534)).

---

## 3. Cloud Telemetry & Backend APIs

All QCWireless APIs are defined in [`D7/k.java`](../src_apk/decompiled/sources/D7/k.java) and routed to `https://api1.qcwxkjvip.com/qcwx/`, `https://api2.qcwxkjvip.com/qcwx/`, or `https://china.qcwxwire.com/qcwx/` ([`D7/j.java`](../src_apk/decompiled/sources/D7/j.java#L34-L37)).

### 3.1 Periodic System Telemetry (`collection/system/info`)
- **Trigger:** [`j8/C1262b.java`](../src_apk/decompiled/sources/j8/C1262b.java#L160-L164) → [`j8/o.java`](../src_apk/decompiled/sources/j8/o.java#L34-L89), rate-limited to every **6 hours** (`+21600s`).
- **Payload ([`J7/a.java`](../src_apk/decompiled/sources/J7/a.java#L9-L42)):**
  - `deviceName` (e.g., `HK13_XXXX`) & `deviceAddress` (**static Bluetooth MAC**)
  - `hdVersion` & `fwVersion`
  - `phoneBrand`, `phoneModel`, `osVersion`, `appVersion`, `country`
  - `userEmail` & `uid`

### 3.2 Cloud Health & AI Uploads
- **Health Data Sync:** Uploads steps (`step/commit`, [`e8/X1.java`](../src_apk/decompiled/sources/e8/X1.java#L89-L118)), sleep (`sleep/commit`, `sleep/commit/v1`), heart rate (`heart-rate-interval/commit`), SpO2 (`spo2/commit-list`), blood pressure (`blood-pressure/commit-list`), temperature (`temperature/commit`), and workouts (`sport/commit`).
- **AI / Cloud Features:** `ai/chat/analyze/v2`, `ai/healthy/plan`, `ai/image/edit`, `ai/text/edit`, `ai/constellation/analyze/v1`, plus Strava OAuth and Google Fit sync.
- **Firebase Cloud Messaging:** [`MyFirebaseMessagingService.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/push/service/MyFirebaseMessagingService.java) uploads FCM token (`family/push/cid`) for friend/couple social notifications only; no remote-command execution found.

---

## 4. Voice Recording & Microphone Access

- **Declared Permissions & Native SDKs:** `RECORD_AUDIO`, `READ_MEDIA_AUDIO`, **Microsoft Azure Cognitive Services Speech SDK** (`libMicrosoft.CognitiveServices.Speech.*.so`, including keyword-spotting `.so` libraries), plus JieLi/Opus/Speex codecs.
- **Microphone Callers:** `AudioRecord` (16 kHz mono PCM) is encapsulated in [`Bb/k.java`](../src_apk/decompiled/sources/Bb/k.java#L148-L181) and `SpeechRecognizer` in [`j7/j.java`](../src_apk/decompiled/sources/j7/j.java#L283-L322).
- **Audit Result:** **No covert or background audio recording exists.** All callers of `Bb/k` are strictly within [`MeetingRecordingActivity.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/mt/activity/MeetingRecordingActivity.java) and its UI helpers (`xb/N`, `xb/O`, `xb/a0`) for watches that support the meeting-transcription feature (`HK13_XXXX` does **not** support it).
- **Startup Quirk:** `QCApplication.onCreate()` calls `m1/z.z()` → `encryption/getKeys` ([`v7/o.java`](../src_apk/decompiled/sources/v7/o.java#L97-L131)), which fetches encrypted Azure keys and **pre-initializes an Azure `SpeechSynthesizer` (TTS) connection** to Microsoft's cloud on startup even if voice features are unused (output-only TTS stream; does not open the microphone).

---

## 5. Android Hardware & Sensitive Permissions Audit

Declared in [`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml#L13-L70):

| Permission / Capability | Actual Usage in Code | Exfiltrated to Internet? | Risk / Notes |
| --- | --- | --- | --- |
| `RECEIVE_SMS`, `READ_SMS` | [`SmsReceiver.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/push/message/SmsReceiver.java) forwards incoming SMS over BLE to watch. | **No** | **Logs full SMS body to Android logcat** (line 145). |
| `READ_PHONE_STATE`, `READ_CALL_LOG`, `READ_PHONE_NUMBERS`, `CALL_PHONE`, `ANSWER_PHONE_CALLS` | [`XPhoneStateReceiver.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/push/call/XPhoneStateReceiver.java) forwards caller ID over BLE; [`A9/e.java`](../src_apk/decompiled/sources/A9/e.java#L623-L639) calls `TelecomManager.endCall()` to reject calls from watch. | **No** | **Logs incoming/outgoing phone numbers to logcat** (line 39). |
| `READ_CONTACTS`, `WRITE_CONTACTS` | `READ_CONTACTS` resolves caller/SMS names and syncs favorite contacts (`0x29`/`0x2D`) to calling watches. `WRITE_CONTACTS` is unused. | **No** | Over-privileged (`WRITE_CONTACTS` unnecessary). |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | [`MyNotificationService.java`](../src_apk/decompiled/sources/com/qcwireless/qcwatch/ui/device/push/service/MyNotificationService.java) forwards app notifications & media metadata over BLE (`0x72`). | **No** | Keeps app process alive in background. |
| `CAMERA`, `FLASHLIGHT` | Foreground `CameraActivity` (remote watch shutter) and `QRCodeScanActivity`. | **No** | No background/silent capture found. |
| `CHANGE_WIFI_STATE`, `ACCESS_WIFI_STATE`, `NEARBY_WIFI_DEVICES` | SoftAP Wi-Fi file transfer for audio-recording watches (BigData `0x91`, [`O6/k.java`](../src_apk/decompiled/sources/O6/k.java)) + Baidu Wi-Fi scanning. | **Yes (Baidu BSSID scan)** | Unneeded for `HK13_XXXX`. |
| `ClipboardManager` | Only writes meeting transcript to clipboard ([`xb/E.java`](../src_apk/decompiled/sources/xb/E.java#L153)). | **No** | Never reads clipboard. |
| `WRITE_SETTINGS`, `KILL_BACKGROUND_PROCESSES`, `INTERACT_ACROSS_USERS`, `DEVICE_POWER`, `DOWNLOAD_WITHOUT_NOTIFICATION` | Legacy/over-broad manifest declarations (mostly unused or permission-helper boilerplate). | **No** | Excessive for a health companion app. |

---

## 6. Network, Crypto & Hardware Security Weaknesses

1. **Global Cleartext HTTP Permitted:** [`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml#L87) sets `android:usesCleartextTraffic="true"` and [`network_security_config.xml`](../src_apk/decompiled/resources/res/xml/network_security_config.xml) sets `<base-config cleartextTrafficPermitted="true"/>`.
2. **Backup Enabled:** `android:allowBackup="true"` exposes local SQLite health databases and SharedPreferences to ADB/cloud backups.
3. **Hardcoded Secrets:**
   - HMAC-SHA256 signing secret `"Glasses_51888"` in [`D7/m.java`](../src_apk/decompiled/sources/D7/m.java#L125).
   - Hardcoded Google Maps API key and Baidu LBS API key in [`AndroidManifest.xml`](../src_apk/decompiled/resources/AndroidManifest.xml#L560-L564).
4. **BLE Security (`HK13_XXXX`):** Accepts unauthenticated GATT connections with no pairing/bonding PIN when disconnected from the phone, and broadcasts its static MAC address in plain manufacturer data (see [`broadcast_interval.md`](./broadcast_interval.md)).

---

## 7. Practical Hardening Recommendations (for `HK13_XXXX`)

- **If keeping QWatch Pro installed:**
  - Deny **Location**, **Microphone**, **Camera**, **SMS**, **Phone**, **Call Logs**, **Contacts**, and **Notification Access** in Android App Settings (none are required to sync HR, Sleep, Steps, HRV, Stress, or SpO2 from `HK13_XXXX`).
  - Use guest mode (do not sign in) and/or block `*.baidu.com` and `*.qcwxkjvip.com` / `*.qcwxwire.com` via a local VPN firewall (e.g., NetGuard / AdGuard / NextDNS).
- **For zero telemetry:** Use a custom local BLE client/script based on [`bluetooth_spec.md`](./bluetooth_spec.md) to read all health data directly from `HK13_XXXX` offline.

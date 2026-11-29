# `sync_server` — Docker Home Sync Server & Home Assistant MQTT Bridge

Always-on, zero-telemetry Docker daemon for the **HK13_XXXX** smartwatch (`AA:BB:CC:DD:EE:FF`) running on a Linux home server with BlueZ, MQTT, and Home Assistant.

## Features
- **Every 10 min:** Passive BLE presence scan (`home` / `away` + RSSI, zero GATT connections via `core.ble.discovery.scan_presence`).
- **Every 30 min (when home):** Full incremental `core.sync.engine.SyncEngine` sync (clock `0x01`, battery/charging `0x03`, 5m HR `0x15`, 15m steps `0x43`/`0x48`, Sleep/Naps `0x27`/`0x3E`, Hourly/Manual SpO2 `0x2A`/`0x49`, 30m Stress `0x37`, 30m HRV `0x39`, Energy Score).
- **Home Assistant MQTT Auto-Discovery** under a single `HK13_XXXX Smartwatch` device:
  - **Binary Sensors:** Watch Detected, Watch Worn, Watch Charging, Watch Low Battery (`<= 10%`), Watch Full Charge (`100%`), Sleep Detected, Activity Detected.
  - **Sensors:** Battery %, Latest Heart Rate (bpm), Latest Stress, Latest Blood Oxygen (SpO2 %), Signal Strength (dBm), Last Sync timestamp.
  - **Command Buttons (HA → Watch):** `Find Watch` (`0x50`) and `Vibrate Watch` (`0x72` with `0x50` fallback) + JSON ack on `watch/hk13_xxxx/event/command_ack`.

## Quick Start (Linux Home Server)

This Compose stack runs **both**:
1. **`sync-server`** — BLE presence/sync daemon + Home Assistant MQTT bridge
2. **`web-dashboard`** — Offline React + ECharts health dashboard on `http://<home-server-ip>:8765` (sharing `../data/watch_health.db` in SQLite WAL mode)

```bash
# From the repository root:
cp .env.template .env
# Edit .env with your MQTT_HOST / MQTT_USERNAME / MQTT_PASSWORD / TZ

docker compose up -d --build
docker compose logs -f
```

> **Host Requirement:** Ensure `bluetooth` (`bluez`) is running on the Linux host (`systemctl status bluetooth`) and the watch is disconnected from QWatch Pro on your phone so it advertises over BLE.

## Home Assistant Automation Example: Vibrate Watch → Delayed TTS

```yaml
alias: "Notify User: Vibrate Watch then TTS"
mode: single
triggers:
  - trigger: state
    entity_id: binary_sensor.hk13_xxxx_low_battery
    to: "on"
actions:
  - action: mqtt.publish
    data:
      topic: watch/hk13_xxxx/cmd/vibrate
      payload: '{"message": "Low battery", "mode": "notify"}'
  - wait_for_trigger:
      - trigger: mqtt
        topic: watch/hk13_xxxx/event/command_ack
    timeout: "00:00:30"
    continue_on_timeout: true
  - delay: "00:00:03"
  - action: tts.speak
    target:
      entity_id: tts.piper
    data:
      media_player_entity_id: media_player.living_room_speaker
      message: "Your watch battery is below 10 percent. Please put it on the charger."
```

"""MQTT client & Home Assistant MQTT Discovery bridge for HK13_XXXX."""

from __future__ import annotations

import asyncio
import datetime
import json
import logging
import ssl
from collections.abc import Callable, Coroutine
from typing import Any, Literal, Protocol

import paho.mqtt.client as mqtt

from core.analytics.state_evaluator import WatchStateSnapshot
from sync_server import __version__
from sync_server.ble_ops import CommandAck, PresenceResult
from sync_server.config import SyncServerSettings

LOGGER = logging.getLogger(__name__)

CommandCallback = Callable[[str, dict[str, Any]], Coroutine[Any, Any, None]]


def _utc_iso(ts_utc: int | None) -> str | None:
    if ts_utc is None:
        return None
    return datetime.datetime.fromtimestamp(ts_utc, tz=datetime.UTC).isoformat()


def _bool_payload(val: bool | None) -> str | None:
    if val is None:
        return None
    return "ON" if val else "OFF"


class MQTTBridgeProtocol(Protocol):
    """Protocol for MQTT bridge so daemon tests can use an in-memory fake."""

    def start(self, loop: asyncio.AbstractEventLoop, on_command: CommandCallback) -> None: ...

    def stop(self) -> None: ...

    def publish_presence(
        self, presence: PresenceResult, *, profile_slug: str | None = None
    ) -> None: ...

    def publish_snapshot(
        self, snapshot: WatchStateSnapshot, *, profile_slug: str | None = None
    ) -> None: ...

    def publish_command_ack(self, ack: CommandAck, *, profile_slug: str | None = None) -> None: ...


def build_discovery_payloads(
    settings: SyncServerSettings,
    *,
    profile_slug: str | None = None,
    device_mac: str | None = None,
    device_name: str | None = None,
) -> list[tuple[str, dict[str, Any]]]:
    """Generate all Home Assistant MQTT Discovery `(topic, config_dict)` pairs."""
    base = (
        f"{settings.mqtt_base_topic}/{profile_slug}" if profile_slug else settings.mqtt_base_topic
    )
    prefix = settings.ha_discovery_prefix
    slug = f"{settings.device_slug}_{profile_slug}" if profile_slug else settings.device_slug
    mac_val = (device_mac or settings.watch_mac).lower()
    dev_name_val = device_name or settings.watch_name
    avail_topic = f"{settings.mqtt_base_topic}/availability"

    device_block: dict[str, Any] = {
        "identifiers": [f"watch_{slug}", mac_val],
        "name": (
            f"{dev_name_val} ({profile_slug})" if profile_slug else f"{dev_name_val} Smartwatch"
        ),
        "manufacturer": "QCWireless / Oudmon",
        "model": "HK13_XXXX",
        "sw_version": f"sync-server-{__version__}",
    }

    def disc_topic(component: str, key: str) -> str:
        return f"{prefix}/{component}/{slug}_{key}/config"

    def common(key: str, name: str, icon: str | None = None) -> dict[str, Any]:
        cfg: dict[str, Any] = {
            "name": name,
            "unique_id": f"{slug}_{key}",
            "availability_topic": avail_topic,
            "payload_available": "online",
            "payload_not_available": "offline",
            "device": device_block,
        }
        if icon:
            cfg["icon"] = icon
        return cfg

    entries: list[tuple[str, dict[str, Any]]] = []

    # --- Binary Sensors ---
    binary_defs: list[tuple[str, str, str | None, str | None, bool]] = [
        ("presence", "Watch Detected", "presence", "mdi:watch", True),
        ("worn", "Watch Worn", None, "mdi:watch-variant", True),
        ("charging", "Watch Charging", "battery_charging", None, False),
        ("low_battery", "Watch Low Battery", "battery", "mdi:battery-alert", False),
        ("full_charge", "Watch Full Charge", None, "mdi:battery-check", False),
        ("sleep_detected", "Sleep Detected", None, "mdi:sleep", True),
        ("activity_detected", "Activity Detected", "motion", "mdi:walk", True),
    ]
    for key, name, dev_class, icon, has_attrs in binary_defs:
        cfg = common(key, name, icon)
        cfg["state_topic"] = f"{base}/{key}/state"
        cfg["payload_on"] = "ON"
        cfg["payload_off"] = "OFF"
        if dev_class:
            cfg["device_class"] = dev_class
        if has_attrs:
            cfg["json_attributes_topic"] = f"{base}/{key}/attributes"
        entries.append((disc_topic("binary_sensor", key), cfg))

    # --- Numeric / Value Sensors ---
    sensor_defs: list[tuple[str, str, str | None, str | None, str | None, str | None, bool]] = [
        ("battery", "Watch Battery", "battery", "%", "measurement", None, True),
        ("heart_rate", "Latest Heart Rate", None, "bpm", "measurement", "mdi:heart-pulse", True),
        ("stress", "Latest Stress", None, "pts", "measurement", "mdi:head-cog-outline", True),
        ("spo2", "Latest Blood Oxygen", None, "%", "measurement", "mdi:water-percent", True),
        ("rssi", "Watch Signal Strength", "signal_strength", "dBm", "measurement", None, False),
        ("last_sync", "Watch Last Sync", "timestamp", None, None, "mdi:sync", True),
    ]
    for key, name, dev_class, unit, state_class, icon, has_attrs in sensor_defs:
        cfg = common(key, name, icon)
        cfg["state_topic"] = f"{base}/{key}/state"
        if dev_class:
            cfg["device_class"] = dev_class
        if unit:
            cfg["unit_of_measurement"] = unit
        if state_class:
            cfg["state_class"] = state_class
        if has_attrs:
            cfg["json_attributes_topic"] = f"{base}/{key}/attributes"
        entries.append((disc_topic("sensor", key), cfg))

    # --- Home Assistant Command Buttons ---
    find_cfg = common("find_device", "Find Watch", "mdi:vibrate")
    find_cfg["command_topic"] = f"{base}/cmd/find_device"
    find_cfg["payload_press"] = "PRESS"
    entries.append((disc_topic("button", "find_device"), find_cfg))

    vib_cfg = common("vibrate", "Vibrate Watch", "mdi:bell-ring-outline")
    vib_cfg["command_topic"] = f"{base}/cmd/vibrate"
    vib_cfg["payload_press"] = "PRESS"
    entries.append((disc_topic("button", "vibrate"), vib_cfg))

    return entries


def build_scale_discovery_payloads(
    settings: SyncServerSettings,
    *,
    device_mac: str,
    device_name: str = "Omron Smart Scale",
    profile_slugs: list[str] | None = None,
) -> list[tuple[str, dict[str, Any]]]:
    """Generate Home Assistant MQTT Discovery payloads for a BLE smart scale."""
    mac_slug = device_mac.replace(":", "").replace("-", "").lower()
    prefix = settings.ha_discovery_prefix
    avail_topic = f"{settings.mqtt_base_topic}/availability"
    scale_base = f"{settings.mqtt_base_topic}/scale_{mac_slug}"

    device_block: dict[str, Any] = {
        "identifiers": [f"scale_{mac_slug}", device_mac.lower()],
        "name": f"{device_name} ({mac_slug[-4:]})",
        "manufacturer": "Omron",
        "model": "KRD-703T / HBF-702T",
        "sw_version": f"sync-server-{__version__}",
    }

    entries: list[tuple[str, dict[str, Any]]] = []
    bat_cfg: dict[str, Any] = {
        "name": "Scale Battery",
        "unique_id": f"scale_{mac_slug}_battery",
        "availability_topic": avail_topic,
        "payload_available": "online",
        "payload_not_available": "offline",
        "device": device_block,
        "state_topic": f"{scale_base}/battery/state",
        "device_class": "battery",
        "unit_of_measurement": "%",
        "state_class": "measurement",
    }
    entries.append((f"{prefix}/sensor/scale_{mac_slug}_battery/config", bat_cfg))

    profile_sensors: list[tuple[str, str, str | None, str | None, str | None, str | None]] = [
        ("weight", "Weight", "weight", "kg", "measurement", "mdi:scale-bathroom"),
        ("body_fat_pct", "Body Fat", None, "%", "measurement", "mdi:percent"),
        ("skeletal_muscle_pct", "Skeletal Muscle", None, "%", "measurement", "mdi:arm-flex"),
        ("visceral_fat_level", "Visceral Fat", None, None, "measurement", "mdi:stomach"),
        ("bmr_kcal", "Basal Metabolic Rate", None, "kcal", "measurement", "mdi:fire"),
        ("last_weigh_in", "Last Weigh-In", "timestamp", None, None, "mdi:clock-outline"),
    ]
    for slug in profile_slugs or []:
        prof_base = f"{scale_base}/{slug}"
        for key, label, dev_class, unit, state_class, icon in profile_sensors:
            cfg: dict[str, Any] = {
                "name": f"{label} ({slug})",
                "unique_id": f"scale_{mac_slug}_{slug}_{key}",
                "availability_topic": avail_topic,
                "payload_available": "online",
                "payload_not_available": "offline",
                "device": device_block,
                "state_topic": f"{prof_base}/{key}/state",
            }
            if dev_class:
                cfg["device_class"] = dev_class
            if unit:
                cfg["unit_of_measurement"] = unit
            if state_class:
                cfg["state_class"] = state_class
            if icon:
                cfg["icon"] = icon
            entries.append((f"{prefix}/sensor/scale_{mac_slug}_{slug}_{key}/config", cfg))

    return entries


def parse_command_payload(raw_payload: bytes) -> dict[str, Any]:
    """Parse an incoming MQTT command payload (plain 'PRESS' or JSON object)."""
    text = raw_payload.decode("utf-8", errors="replace").strip()
    if not text or text.upper() == "PRESS":
        return {}
    try:
        parsed = json.loads(text)
        if isinstance(parsed, dict):
            return parsed
        return {"message": str(parsed)}
    except json.JSONDecodeError:
        return {"message": text}


class MQTTBridge:
    """Thread-safe paho-mqtt wrapper bridged cleanly into the daemon asyncio loop."""

    def __init__(self, settings: SyncServerSettings) -> None:
        self._settings = settings
        self._loop: asyncio.AbstractEventLoop | None = None
        self._on_command: CommandCallback | None = None
        self._published_profiles: set[str] = set()
        self._client = mqtt.Client(
            callback_api_version=mqtt.CallbackAPIVersion.VERSION2,
            client_id=settings.mqtt_client_id,
            clean_session=True,
        )
        if settings.mqtt_username:
            self._client.username_pw_set(settings.mqtt_username, settings.mqtt_password)
        if settings.mqtt_use_tls:
            self._client.tls_set(cert_reqs=ssl.CERT_REQUIRED)

        self._client.will_set(
            f"{settings.mqtt_base_topic}/availability",
            payload="offline",
            qos=1,
            retain=True,
        )
        self._client.reconnect_delay_set(min_delay=2, max_delay=60)
        self._client.on_connect = self._handle_connect
        self._client.on_disconnect = self._handle_disconnect
        self._client.on_message = self._handle_message

    @property
    def base_topic(self) -> str:
        return self._settings.mqtt_base_topic

    def _publish(self, topic: str, payload: str | int | float, retain: bool = True) -> None:
        self._client.publish(topic, str(payload), qos=1, retain=retain)

    def _publish_json(self, topic: str, data: dict[str, Any], retain: bool = True) -> None:
        self._client.publish(topic, json.dumps(data, separators=(",", ":")), qos=1, retain=retain)

    def _handle_connect(
        self,
        _client: mqtt.Client,
        _userdata: Any,
        _flags: Any,
        reason_code: Any,
        _properties: Any = None,
    ) -> None:
        if getattr(reason_code, "is_failure", False):
            LOGGER.error("MQTT connection failed: %s", reason_code)
            return
        LOGGER.info(
            "Connected to MQTT broker %s:%s", self._settings.mqtt_host, self._settings.mqtt_port
        )
        self._publish(f"{self.base_topic}/availability", "online", retain=True)

        # Subscribe to HA -> Watch command topics (both default & per-profile namespaced)
        self._client.subscribe(f"{self.base_topic}/cmd/find_device", qos=1)
        self._client.subscribe(f"{self.base_topic}/cmd/vibrate", qos=1)
        self._client.subscribe(f"{self.base_topic}/+/cmd/find_device", qos=1)
        self._client.subscribe(f"{self.base_topic}/+/cmd/vibrate", qos=1)
        self._published_profiles.clear()

        # Re-publish HA discovery configs on every reconnect
        if self._settings.ha_discovery_enabled:
            for topic, cfg in build_discovery_payloads(self._settings):
                self._publish_json(topic, cfg, retain=True)

    def _handle_disconnect(
        self,
        _client: mqtt.Client,
        _userdata: Any,
        _disconnect_flags: Any,
        reason_code: Any,
        _properties: Any = None,
    ) -> None:
        LOGGER.warning("Disconnected from MQTT broker: %s", reason_code)

    def _handle_message(self, _client: mqtt.Client, _userdata: Any, msg: mqtt.MQTTMessage) -> None:
        if self._loop is None or self._on_command is None:
            return
        topic = msg.topic
        cmd: Literal["find_device", "vibrate"] | None = None
        if topic.endswith("/cmd/find_device"):
            cmd = "find_device"
        elif topic.endswith("/cmd/vibrate"):
            cmd = "vibrate"
        if cmd is None:
            return

        payload = parse_command_payload(msg.payload)
        # Extract optional profile slug if topic is <base>/<profile_slug>/cmd/<cmd>
        prefix = f"{self.base_topic}/"
        if topic.startswith(prefix):
            rel = topic[len(prefix) :]
            parts = rel.split("/")
            if len(parts) == 3 and parts[1] == "cmd":
                payload["_profile_slug"] = parts[0]
        LOGGER.info("Received MQTT command '%s' payload=%s", cmd, payload)
        asyncio.run_coroutine_threadsafe(self._on_command(cmd, payload), self._loop)

    def start(self, loop: asyncio.AbstractEventLoop, on_command: CommandCallback) -> None:
        self._loop = loop
        self._on_command = on_command
        self._client.connect_async(self._settings.mqtt_host, self._settings.mqtt_port, keepalive=60)
        self._client.loop_start()

    def stop(self) -> None:
        try:
            self._publish(f"{self.base_topic}/availability", "offline", retain=True)
            self._client.disconnect()
        except Exception:
            LOGGER.debug("Ignoring error during MQTT disconnect", exc_info=True)
        self._client.loop_stop()

    def _topic_base(self, profile_slug: str | None) -> str:
        return f"{self.base_topic}/{profile_slug}" if profile_slug else self.base_topic

    def ensure_profile_discovery(
        self, profile_slug: str, device_mac: str, device_name: str | None = None
    ) -> None:
        if not self._settings.ha_discovery_enabled or profile_slug in self._published_profiles:
            return
        for topic, cfg in build_discovery_payloads(
            self._settings,
            profile_slug=profile_slug,
            device_mac=device_mac,
            device_name=device_name,
        ):
            self._publish_json(topic, cfg, retain=True)
        self._published_profiles.add(profile_slug)

    def publish_presence(
        self, presence: PresenceResult, *, profile_slug: str | None = None
    ) -> None:
        tb = self._topic_base(profile_slug)
        state = "ON" if presence.detected else "OFF"
        self._publish(f"{tb}/presence/state", state, retain=True)
        self._publish_json(
            f"{tb}/presence/attributes",
            {
                "detected": presence.detected,
                "rssi": presence.rssi,
                "address": presence.address,
                "checked_at": _utc_iso(presence.checked_at_utc),
            },
            retain=True,
        )
        if presence.detected and presence.rssi is not None:
            self._publish(f"{tb}/rssi/state", presence.rssi, retain=True)
        else:
            self._publish(f"{tb}/rssi/state", "None", retain=True)

    def publish_snapshot(
        self, snapshot: WatchStateSnapshot, *, profile_slug: str | None = None
    ) -> None:
        tb = self._topic_base(profile_slug)
        # Battery, charging, alerts
        if snapshot.battery_pct is not None:
            self._publish(f"{tb}/battery/state", snapshot.battery_pct, retain=True)
            self._publish_json(
                f"{tb}/battery/attributes",
                {
                    "is_charging": snapshot.is_charging,
                    "recorded_at": _utc_iso(snapshot.battery_ts_utc),
                },
                retain=True,
            )
        if snapshot.is_charging is not None:
            self._publish(
                f"{tb}/charging/state",
                _bool_payload(snapshot.is_charging) or "OFF",
                retain=True,
            )
        self._publish(
            f"{tb}/low_battery/state",
            "ON" if snapshot.low_battery else "OFF",
            retain=True,
        )
        self._publish(
            f"{tb}/full_charge/state",
            "ON" if snapshot.full_charge else "OFF",
            retain=True,
        )

        # Worn state
        if snapshot.worn is not None:
            self._publish(
                f"{tb}/worn/state",
                "ON" if snapshot.worn else "OFF",
                retain=True,
            )
            self._publish_json(
                f"{tb}/worn/attributes",
                snapshot.worn_attributes,
                retain=True,
            )

        # Latest HR
        if snapshot.latest_hr_bpm is not None:
            self._publish(f"{tb}/heart_rate/state", snapshot.latest_hr_bpm, retain=True)
            self._publish_json(
                f"{tb}/heart_rate/attributes",
                {
                    "measured_at": _utc_iso(snapshot.latest_hr_ts_utc),
                    "source": snapshot.latest_hr_source,
                },
                retain=True,
            )

        # Latest Stress
        if snapshot.latest_stress is not None:
            self._publish(f"{tb}/stress/state", snapshot.latest_stress, retain=True)
            self._publish_json(
                f"{tb}/stress/attributes",
                {
                    "zone": snapshot.latest_stress_zone,
                    "measured_at": _utc_iso(snapshot.latest_stress_ts_utc),
                },
                retain=True,
            )

        # Latest SpO2
        if snapshot.latest_spo2 is not None:
            self._publish(f"{tb}/spo2/state", snapshot.latest_spo2, retain=True)
            self._publish_json(
                f"{tb}/spo2/attributes",
                {
                    "min_spo2": snapshot.latest_spo2_min,
                    "max_spo2": snapshot.latest_spo2_max,
                    "measured_at": _utc_iso(snapshot.latest_spo2_ts_utc),
                    "source": snapshot.latest_spo2_source,
                },
                retain=True,
            )

        # Sleep & Activity detection
        self._publish(
            f"{tb}/sleep_detected/state",
            "ON" if snapshot.sleep_detected else "OFF",
            retain=True,
        )
        self._publish_json(
            f"{tb}/sleep_detected/attributes",
            snapshot.sleep_attributes,
            retain=True,
        )
        self._publish(
            f"{tb}/activity_detected/state",
            "ON" if snapshot.activity_detected else "OFF",
            retain=True,
        )
        self._publish_json(
            f"{tb}/activity_detected/attributes",
            snapshot.activity_attributes,
            retain=True,
        )

        # Last sync status
        if snapshot.last_sync_ts_utc is not None:
            iso = _utc_iso(snapshot.last_sync_ts_utc)
            if iso is not None:
                self._publish(f"{tb}/last_sync/state", iso, retain=True)
            self._publish_json(
                f"{tb}/last_sync/attributes",
                {
                    "status": snapshot.last_sync_status,
                    "run_id": snapshot.last_sync_run_id,
                    "error": snapshot.last_sync_error,
                },
                retain=True,
            )

    def publish_command_ack(self, ack: CommandAck, *, profile_slug: str | None = None) -> None:
        tb = self._topic_base(profile_slug)
        self._publish_json(
            f"{tb}/event/command_ack",
            ack.model_dump(),
            retain=False,
        )

    def publish_scale_sync(
        self,
        device_mac: str,
        battery_pct: int | None,
        profile_snapshots: dict[str, dict[str, Any]],
    ) -> None:
        mac_slug = device_mac.replace(":", "").replace("-", "").lower()
        scale_base = f"{self._settings.mqtt_base_topic}/scale_{mac_slug}"
        for topic, payload in build_scale_discovery_payloads(
            self._settings,
            device_mac=device_mac,
            profile_slugs=list(profile_snapshots.keys()),
        ):
            self._publish_json(topic, payload, retain=True)
        if battery_pct is not None:
            self._publish(f"{scale_base}/battery/state", battery_pct, retain=True)
        for slug, metrics in profile_snapshots.items():
            prof_base = f"{scale_base}/{slug}"
            for key, value in metrics.items():
                if value is not None:
                    self._publish(f"{prof_base}/{key}/state", value, retain=True)

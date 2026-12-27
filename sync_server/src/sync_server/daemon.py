"""Main asyncio scheduler daemon with dynamic multi-user discovery & single-flight BLE lock."""

from __future__ import annotations

import asyncio
import contextlib
import datetime
import logging
import sqlite3
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Literal

from sqlalchemy.engine import make_url

from core.analytics.state_evaluator import WatchStateSnapshot, evaluate_watch_snapshot
from core.db.connection import build_engine, resolve_db_url
from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from sync_server.ble_ops import BLEOperationsProtocol, LiveBLEOperations, PresenceResult
from sync_server.config import SyncServerSettings
from sync_server.discovery import LanDiscoveryProtocol, LanDiscoveryService
from sync_server.mqtt_bridge import MQTTBridge, MQTTBridgeProtocol
from sync_server.scale_syncer import ScaleSyncOutcome, ScaleSyncScheduler

LOGGER = logging.getLogger(__name__)


@dataclass(slots=True)
class ActiveWatchTarget:
    device_mac: str
    device_name: str
    os_address: str | None
    user_id: int | None
    user_slug: str | None
    assignment_id: int | None
    mqtt_profile_slug: str | None
    driver_id: str | None = None
    sync_interval_minutes: int | None = None


def backup_sqlite_db(db_url: str, backup_dir: Path, keep_count: int = 7) -> Path | None:
    """Create a consistent SQLite online backup snapshot and prune older backups."""
    url = make_url(db_url)
    if url.get_backend_name() != "sqlite" or not url.database or url.database == ":memory:":
        return None

    src_path = Path(url.database)
    if not src_path.exists():
        return None

    backup_dir.mkdir(parents=True, exist_ok=True)
    stamp = datetime.datetime.now(datetime.UTC).strftime("%Y%m%d_%H%M%S")
    dst_path = backup_dir / f"watch_health_{stamp}.db"

    with sqlite3.connect(src_path) as src_conn, sqlite3.connect(dst_path) as dst_conn:
        src_conn.backup(dst_conn)

    backups = sorted(backup_dir.glob("watch_health_*.db"), reverse=True)
    for old_file in backups[keep_count:]:
        with contextlib.suppress(OSError):
            old_file.unlink()
    return dst_path


class WatchSyncDaemon:
    """Coordinates passive BLE scans, dynamic multi-user syncs, MQTT commands, and maintenance."""

    def __init__(
        self,
        settings: SyncServerSettings,
        repo: WatchRepository | None = None,
        ble_ops: BLEOperationsProtocol | None = None,
        mqtt_bridge: MQTTBridgeProtocol | None = None,
        discovery: LanDiscoveryProtocol | None = None,
    ) -> None:
        self._settings = settings
        self._db_url = resolve_db_url(db_path=settings.db_path, db_url=settings.db_url)
        if repo is None:
            engine = build_engine(db_url=self._db_url)
            self._repo = WatchRepository(engine)
        else:
            self._repo = repo
        self._ble = ble_ops if ble_ops is not None else LiveBLEOperations(settings)
        self._mqtt = mqtt_bridge if mqtt_bridge is not None else MQTTBridge(settings)
        self._discovery = discovery if discovery is not None else LanDiscoveryService(settings)

        self._ble_lock = asyncio.Lock()
        self._stop_event = asyncio.Event()
        self._first_presence_done = asyncio.Event()
        self._sync_wakeup = asyncio.Event()
        self._sync_missed: dict[str, bool] = {}
        self._last_sync_attempt_utc: dict[str, float] = {}
        self._last_presence_by_mac: dict[str, PresenceResult] = {}
        self._scale_syncer = ScaleSyncScheduler(
            repo=self._repo,
            ble_lock=self._ble_lock,
            adapter=settings.ble_adapter,
            mqtt_publisher=getattr(self._mqtt, "publish_scale_sync", None),
        )

    @property
    def scale_syncer(self) -> ScaleSyncScheduler:
        return self._scale_syncer

    async def trigger_scale_sync(self, device_mac: str, *, force: bool = True) -> ScaleSyncOutcome:
        return await self._scale_syncer.trigger_scale_sync(device_mac, force=force)

    @property
    def last_presence(self) -> PresenceResult | None:
        if self._settings.watch_mac in self._last_presence_by_mac:
            return self._last_presence_by_mac[self._settings.watch_mac]
        if self._last_presence_by_mac:
            return next(iter(self._last_presence_by_mac.values()))
        return None

    def _load_active_targets(self) -> list[ActiveWatchTarget]:
        """Dynamically load all actively assigned watches from DB (fallback to env WATCH_MAC)."""
        assignments = self._repo.list_all_active_assignments()
        if not assignments:
            return [
                ActiveWatchTarget(
                    device_mac=self._settings.watch_mac,
                    device_name=self._settings.watch_name,
                    os_address=self._settings.watch_os_address,
                    user_id=None,
                    user_slug=None,
                    assignment_id=None,
                    mqtt_profile_slug=None,
                )
            ]

        users_by_id = {u.user_id: u for u in self._repo.list_users()}
        multi_user = len(users_by_id) > 1
        targets: list[ActiveWatchTarget] = []
        for a in assignments:
            dev = self._repo.get_device(a.device_mac)
            owner = users_by_id.get(a.user_id)
            slug = owner.slug if owner else None
            # Namespace MQTT topics per profile when >1 users exist or for non-default profiles
            mqtt_slug = (
                slug if (slug and (multi_user or not (owner and owner.is_default))) else None
            )
            targets.append(
                ActiveWatchTarget(
                    device_mac=a.device_mac,
                    device_name=(dev.name if dev and dev.name else self._settings.watch_name),
                    os_address=(dev.os_ble_address if dev else None),
                    user_id=a.user_id,
                    user_slug=slug,
                    assignment_id=a.assignment_id,
                    mqtt_profile_slug=mqtt_slug,
                    driver_id=(dev.driver_id if dev else None),
                    sync_interval_minutes=(dev.sync_interval_minutes if dev else None),
                )
            )
        return targets

    def _effective_sync_interval_sec(self, target: ActiveWatchTarget) -> float:
        if target.sync_interval_minutes is not None and target.sync_interval_minutes > 0:
            return float(target.sync_interval_minutes * 60)
        return float(self._settings.sync_interval_sec)

    def _is_target_due(self, target: ActiveWatchTarget, now_utc: float) -> bool:
        if self._sync_missed.get(target.device_mac):
            return True
        last = self._last_sync_attempt_utc.get(target.device_mac)
        if last is None:
            return True
        return (now_utc - last) >= self._effective_sync_interval_sec(target)

    def _next_sync_wait_sec(self, now_utc: float) -> float:
        targets = self._load_active_targets()
        if not targets:
            return float(self._settings.sync_interval_sec)
        waits: list[float] = []
        for t in targets:
            interval = self._effective_sync_interval_sec(t)
            last = self._last_sync_attempt_utc.get(t.device_mac)
            if last is None:
                waits.append(1.0)
            else:
                remaining = interval - (now_utc - last)
                waits.append(max(1.0, remaining))
        return min(waits)

    def touch_heartbeat(self) -> None:
        try:
            self._settings.heartbeat_path.parent.mkdir(parents=True, exist_ok=True)
            self._settings.heartbeat_path.write_text(str(int(time.time())), encoding="utf-8")
        except OSError:
            pass

    def _publish_presence_safe(self, presence: PresenceResult, profile_slug: str | None) -> None:
        try:
            self._mqtt.publish_presence(presence, profile_slug=profile_slug)
        except TypeError:
            self._mqtt.publish_presence(presence)

    def _publish_snapshot_safe(self, snap: WatchStateSnapshot, profile_slug: str | None) -> None:
        try:
            self._mqtt.publish_snapshot(snap, profile_slug=profile_slug)
        except TypeError:
            self._mqtt.publish_snapshot(snap)

    def _publish_ack_safe(self, ack: Any, profile_slug: str | None) -> None:
        try:
            self._mqtt.publish_command_ack(ack, profile_slug=profile_slug)
        except TypeError:
            self._mqtt.publish_command_ack(ack)

    def evaluate_and_publish_snapshot(
        self, target: ActiveWatchTarget | None = None
    ) -> WatchStateSnapshot:
        targets = [target] if target is not None else self._load_active_targets()
        now_utc = int(time.time())
        last_snap = WatchStateSnapshot(evaluated_at_utc=now_utc)
        for t in targets:
            if t.mqtt_profile_slug and hasattr(self._mqtt, "ensure_profile_discovery"):
                self._mqtt.ensure_profile_discovery(  # type: ignore[attr-defined]
                    t.mqtt_profile_slug, t.device_mac, t.device_name
                )
            with self._repo.session() as session:
                snap = evaluate_watch_snapshot(
                    session=session,
                    device_mac=t.device_mac,
                    now_utc=now_utc,
                    settings=self._settings,
                    user_id=t.user_id,
                )
            self._publish_snapshot_safe(snap, t.mqtt_profile_slug)
            last_snap = snap
        return last_snap

    async def run_presence_check(self) -> PresenceResult:
        """Passively scan every actively assigned watch under the single-flight BLE lock."""
        targets = self._load_active_targets()
        last_result = PresenceResult(detected=False, checked_at_utc=int(time.time()))
        for t in targets:
            if t.mqtt_profile_slug and hasattr(self._mqtt, "ensure_profile_discovery"):
                self._mqtt.ensure_profile_discovery(  # type: ignore[attr-defined]
                    t.mqtt_profile_slug, t.device_mac, t.device_name
                )
            async with self._ble_lock:
                LOGGER.info(
                    "Scanning BLE for %s (%s, profile=%s) up to %.0fs...",
                    t.device_name,
                    t.device_mac,
                    t.user_slug or "default",
                    self._settings.scan_timeout_sec,
                )
                try:
                    try:
                        presence = await self._ble.scan_presence(
                            device_mac=t.device_mac,
                            device_name=t.device_name,
                            driver_id=t.driver_id,
                        )
                    except TypeError:
                        try:
                            presence = await self._ble.scan_presence(
                                device_mac=t.device_mac, device_name=t.device_name
                            )
                        except TypeError:
                            presence = await self._ble.scan_presence()
                except Exception as exc:
                    LOGGER.warning(
                        "Presence scan failed for %s (%s): %s",
                        t.device_mac,
                        type(exc).__name__,
                        exc or repr(exc),
                    )
                    presence = PresenceResult(detected=False, checked_at_utc=int(time.time()))
            self._last_presence_by_mac[t.device_mac] = presence
            last_result = presence
            if presence.detected and self._sync_missed.get(t.device_mac):
                LOGGER.info(
                    "Watch %s detected after missed sync; triggering immediate sync retry.",
                    t.device_mac,
                )
                self._sync_wakeup.set()
            self._publish_presence_safe(presence, t.mqtt_profile_slug)
            LOGGER.info(
                "Presence check complete for %s: detected=%s rssi=%s",
                t.device_mac,
                presence.detected,
                presence.rssi,
            )

        self._first_presence_done.set()
        self.touch_heartbeat()
        return last_result

    async def run_sync_cycle(self, force: bool = False, *, now_utc: float | None = None) -> bool:
        """Sync health data for each due & detected active watch under its owning user_id."""
        targets = self._load_active_targets()
        any_synced = False
        now = time.time() if now_utc is None else now_utc

        for t in targets:
            if not force and not self._is_target_due(t, now):
                LOGGER.debug(
                    "Skipping sync for %s (%s): interval %.0fs not elapsed",
                    t.device_mac,
                    t.driver_id or "qcwireless_hk13",
                    self._effective_sync_interval_sec(t),
                )
                continue

            prev_p = self._last_presence_by_mac.get(t.device_mac)
            if not force and prev_p is not None and not prev_p.detected:
                LOGGER.info("Skipping sync for %s: currently undetected (away)", t.device_mac)
                self._sync_missed[t.device_mac] = True
                self.evaluate_and_publish_snapshot(t)
                continue

            async with self._ble_lock:
                prev_p = self._last_presence_by_mac.get(t.device_mac)
                if not force and prev_p is not None and not prev_p.detected:
                    LOGGER.info("Skipping sync for %s: undetected after latest scan", t.device_mac)
                    self._sync_missed[t.device_mac] = True
                    self.evaluate_and_publish_snapshot(t)
                    continue

                LOGGER.info(
                    "Starting scheduled watch sync for %s (driver=%s, profile=%s)...",
                    t.device_mac,
                    t.driver_id or "qcwireless_hk13",
                    t.user_slug or "default",
                )
                self._last_sync_attempt_utc[t.device_mac] = now
                try:
                    try:
                        result = await self._ble.sync_watch(
                            self._repo,
                            device_mac=t.device_mac,
                            device_name=t.device_name,
                            os_address=t.os_address,
                            user_id=t.user_id,
                            assignment_id=t.assignment_id,
                            driver_id=t.driver_id,
                        )
                    except TypeError:
                        try:
                            result = await self._ble.sync_watch(
                                self._repo,
                                device_mac=t.device_mac,
                                device_name=t.device_name,
                                os_address=t.os_address,
                                user_id=t.user_id,
                                assignment_id=t.assignment_id,
                            )
                        except TypeError:
                            result = await self._ble.sync_watch(self._repo)
                    LOGGER.info(
                        "Sync run #%s (%s) finished with status=%s (errors=%s)",
                        result.run_id,
                        t.device_mac,
                        result.status,
                        result.errors,
                    )
                    self._sync_missed[t.device_mac] = False
                    any_synced = True
                except Exception as exc:
                    LOGGER.warning(
                        "Scheduled sync failed for %s (%s): %s",
                        t.device_mac,
                        type(exc).__name__,
                        exc or repr(exc),
                    )
                    self._sync_missed[t.device_mac] = True

            self.evaluate_and_publish_snapshot(t)

        self.touch_heartbeat()
        if not force:
            await self._scale_syncer.sync_due_scales()
        return any_synced

    async def handle_mqtt_command(self, command: str, payload: dict[str, Any]) -> None:
        """Handle on-demand Home Assistant commands ('find_device', 'vibrate')."""
        if not self._settings.ble_enabled:
            LOGGER.info("Ignoring MQTT command %s because BLE_ENABLED=false", command)
            return
        profile_slug = payload.get("_profile_slug")
        targets = self._load_active_targets()
        target = next(
            (t for t in targets if profile_slug and t.user_slug == profile_slug),
            targets[0] if targets else None,
        )
        mac = target.device_mac if target else self._settings.watch_mac
        name = target.device_name if target else self._settings.watch_name
        os_addr = target.os_address if target else self._settings.watch_os_address
        driver_id = target.driver_id if target else None
        ack_slug = target.mqtt_profile_slug if target else None

        async with self._ble_lock:
            if command == "find_device":
                try:
                    ack = await self._ble.find_device(
                        device_mac=mac,
                        device_name=name,
                        os_address=os_addr,
                        driver_id=driver_id,
                    )
                except TypeError:
                    try:
                        ack = await self._ble.find_device(
                            device_mac=mac, device_name=name, os_address=os_addr
                        )
                    except TypeError:
                        ack = await self._ble.find_device()
            elif command == "vibrate":
                raw_mode = str(payload.get("mode", "")).strip().lower()
                mode: Literal["notify", "find"] | None = None
                if raw_mode == "find":
                    mode = "find"
                elif raw_mode == "notify":
                    mode = "notify"
                message = payload.get("message")
                try:
                    ack = await self._ble.vibrate(
                        message=str(message) if message is not None else None,
                        mode=mode,
                        device_mac=mac,
                        device_name=name,
                        os_address=os_addr,
                        driver_id=driver_id,
                    )
                except TypeError:
                    try:
                        ack = await self._ble.vibrate(
                            message=str(message) if message is not None else None,
                            mode=mode,
                            device_mac=mac,
                            device_name=name,
                            os_address=os_addr,
                        )
                    except TypeError:
                        ack = await self._ble.vibrate(
                            message=str(message) if message is not None else None,
                            mode=mode,
                        )
            else:
                LOGGER.warning("Ignoring unknown MQTT command: %s", command)
                return

        self._publish_ack_safe(ack, ack_slug)
        LOGGER.info("Command '%s' completed: status=%s detail=%s", command, ack.status, ack.detail)

    def run_maintenance(self) -> bool:
        """Run database integrity verification and optional SQLite backup."""
        report = verify_database(self._repo)
        if report.passed:
            LOGGER.info("Daily DB verification passed (dialect=%s)", report.dialect)
        else:
            LOGGER.error(
                "Daily DB verification FAILED: integrity=%s fk=%s dups=%s",
                report.integrity_ok,
                report.foreign_key_violations,
                report.duplicate_violations,
            )

        if self._settings.backup_dir is not None:
            saved = backup_sqlite_db(
                self._db_url,
                self._settings.backup_dir,
                keep_count=self._settings.backup_keep_count,
            )
            if saved is not None:
                LOGGER.info("Saved SQLite backup to %s", saved)
        return report.passed

    async def _sleep_or_stop(self, seconds: float) -> bool:
        try:
            await asyncio.wait_for(self._stop_event.wait(), timeout=seconds)
            return True
        except TimeoutError:
            return False

    async def _presence_loop(self) -> None:
        while not self._stop_event.is_set():
            try:
                await self.run_presence_check()
            except Exception:
                LOGGER.exception("Unhandled error in presence loop")
            if await self._sleep_or_stop(self._settings.scan_interval_sec):
                break

    async def _wait_for_next_sync(self, seconds: float) -> bool:
        stop_task = asyncio.create_task(self._stop_event.wait())
        wake_task = asyncio.create_task(self._sync_wakeup.wait())
        try:
            done, pending = await asyncio.wait(
                {stop_task, wake_task},
                timeout=seconds,
                return_when=asyncio.FIRST_COMPLETED,
            )
            for task in pending:
                task.cancel()
            if pending:
                await asyncio.gather(*pending, return_exceptions=True)
            return self._stop_event.is_set()
        finally:
            self._sync_wakeup.clear()

    async def _sync_loop(self) -> None:
        await self._first_presence_done.wait()
        if self._stop_event.is_set():
            return
        while not self._stop_event.is_set():
            self._sync_wakeup.clear()
            try:
                await self.run_sync_cycle(force=False)
            except Exception:
                LOGGER.exception("Unhandled error in sync loop")
            wait_sec = self._next_sync_wait_sec(time.time())
            if await self._wait_for_next_sync(wait_sec):
                break

    async def _maintenance_loop(self) -> None:
        if self._settings.verify_interval_sec <= 0:
            return
        while not self._stop_event.is_set():
            if await self._sleep_or_stop(self._settings.verify_interval_sec):
                break
            try:
                await asyncio.to_thread(self.run_maintenance)
            except Exception:
                LOGGER.exception("Unhandled error in maintenance loop")

    def request_stop(self) -> None:
        self._stop_event.set()
        self._first_presence_done.set()
        self._sync_wakeup.set()

    async def run(self) -> None:
        """Start MQTT bridge and run scheduler loops until stopped."""
        loop = asyncio.get_running_loop()
        self._mqtt.start(loop, self.handle_mqtt_command)
        await self._discovery.start()
        self.touch_heartbeat()

        try:
            self.evaluate_and_publish_snapshot()
        except Exception:
            LOGGER.exception("Initial snapshot publish failed")

        tasks = [
            asyncio.create_task(self._maintenance_loop(), name="maintenance-loop"),
        ]
        if self._settings.ble_enabled:
            tasks.extend(
                [
                    asyncio.create_task(self._presence_loop(), name="presence-loop"),
                    asyncio.create_task(self._sync_loop(), name="sync-loop"),
                ]
            )
        else:
            LOGGER.info("BLE_ENABLED=false: running in discovery/maintenance-only mode (no BLE).")
        try:
            await self._stop_event.wait()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            await self._discovery.stop()
            self._mqtt.stop()
            LOGGER.info("WatchSyncDaemon stopped cleanly.")

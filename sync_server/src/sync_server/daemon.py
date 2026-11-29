"""Main asyncio scheduler daemon with single-flight BLE lock and maintenance jobs."""

from __future__ import annotations

import asyncio
import contextlib
import datetime
import logging
import sqlite3
import time
from pathlib import Path
from typing import Any, Literal

from sqlalchemy.engine import make_url

from core.analytics.state_evaluator import WatchStateSnapshot, evaluate_watch_snapshot
from core.db.connection import build_engine, resolve_db_url
from core.db.repository import WatchRepository
from core.db.verifier import verify_database
from sync_server.ble_ops import BLEOperationsProtocol, LiveBLEOperations, PresenceResult
from sync_server.config import SyncServerSettings
from sync_server.mqtt_bridge import MQTTBridge, MQTTBridgeProtocol

LOGGER = logging.getLogger(__name__)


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

    # Prune old backups
    backups = sorted(backup_dir.glob("watch_health_*.db"), reverse=True)
    for old_file in backups[keep_count:]:
        with contextlib.suppress(OSError):
            old_file.unlink()
    return dst_path


class WatchSyncDaemon:
    """Coordinates 10-min passive scans, 30-min syncs, MQTT commands, and DB maintenance."""

    def __init__(
        self,
        settings: SyncServerSettings,
        repo: WatchRepository | None = None,
        ble_ops: BLEOperationsProtocol | None = None,
        mqtt_bridge: MQTTBridgeProtocol | None = None,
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

        self._ble_lock = asyncio.Lock()
        self._stop_event = asyncio.Event()
        self._first_presence_done = asyncio.Event()
        self._sync_wakeup = asyncio.Event()
        self._sync_missed = False
        self._last_presence: PresenceResult | None = None

    @property
    def last_presence(self) -> PresenceResult | None:
        return self._last_presence

    def touch_heartbeat(self) -> None:
        try:
            self._settings.heartbeat_path.parent.mkdir(parents=True, exist_ok=True)
            self._settings.heartbeat_path.write_text(str(int(time.time())), encoding="utf-8")
        except OSError:
            pass

    def evaluate_and_publish_snapshot(self) -> WatchStateSnapshot:
        now_utc = int(time.time())
        with self._repo.session() as session:
            snap = evaluate_watch_snapshot(
                session=session,
                device_mac=self._settings.watch_mac,
                now_utc=now_utc,
                settings=self._settings,
            )
        self._mqtt.publish_snapshot(snap)
        return snap

    async def run_presence_check(self) -> PresenceResult:
        """Run a single passive BLE scan under the single-flight lock and publish to MQTT."""
        async with self._ble_lock:
            LOGGER.info(
                "Scanning BLE for %s (%s) up to %.0fs...",
                self._settings.watch_name,
                self._settings.watch_mac,
                self._settings.scan_timeout_sec,
            )
            presence = await self._ble.scan_presence()
        self._last_presence = presence
        self._first_presence_done.set()
        if presence.detected and self._sync_missed:
            LOGGER.info("Watch detected after missed sync; triggering immediate sync retry.")
            self._sync_wakeup.set()
        self._mqtt.publish_presence(presence)
        self.touch_heartbeat()
        LOGGER.info(
            "Presence check complete: detected=%s rssi=%s",
            presence.detected,
            presence.rssi,
        )
        return presence

    async def run_sync_cycle(self, force: bool = False) -> bool:
        """Sync health data if the watch is detected (or force=True), then publish snapshot."""
        if not force and self._last_presence is not None and not self._last_presence.detected:
            LOGGER.info("Skipping sync cycle: watch currently undetected (away)")
            self._sync_missed = True
            self.evaluate_and_publish_snapshot()
            self.touch_heartbeat()
            return False

        async with self._ble_lock:
            # Re-check presence inside the lock in case a presence scan just finished with False
            if not force and self._last_presence is not None and not self._last_presence.detected:
                LOGGER.info("Skipping sync cycle: watch undetected after latest presence scan")
                self._sync_missed = True
                self.evaluate_and_publish_snapshot()
                self.touch_heartbeat()
                return False

            LOGGER.info("Starting scheduled watch sync...")
            try:
                result = await self._ble.sync_watch(self._repo)
                LOGGER.info(
                    "Sync run #%s finished with status=%s (errors=%s)",
                    result.run_id,
                    result.status,
                    result.errors,
                )
            except Exception as exc:
                LOGGER.warning(
                    "Scheduled sync failed (%s): %s", type(exc).__name__, exc or repr(exc)
                )
                self._sync_missed = True
                self.evaluate_and_publish_snapshot()
                self.touch_heartbeat()
                return False

        self._sync_missed = False
        self.evaluate_and_publish_snapshot()
        self.touch_heartbeat()
        return True

    async def handle_mqtt_command(self, command: str, payload: dict[str, Any]) -> None:
        """Handle on-demand Home Assistant commands ('find_device', 'vibrate')."""
        async with self._ble_lock:
            if command == "find_device":
                ack = await self._ble.find_device()
            elif command == "vibrate":
                raw_mode = str(payload.get("mode", "")).strip().lower()
                mode: Literal["notify", "find"] | None = None
                if raw_mode == "find":
                    mode = "find"
                elif raw_mode == "notify":
                    mode = "notify"
                message = payload.get("message")
                ack = await self._ble.vibrate(
                    message=str(message) if message is not None else None,
                    mode=mode,
                )
            else:
                LOGGER.warning("Ignoring unknown MQTT command: %s", command)
                return

        self._mqtt.publish_command_ack(ack)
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
        """Sleep for `seconds`; return True if stop_event was triggered."""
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
        """Wait up to `seconds`, waking early on `_stop_event` or `_sync_wakeup`.

        Returns True if the daemon should stop, False to run the next sync cycle.
        """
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
        # Wait for the initial presence scan to complete before attempting the first sync
        await self._first_presence_done.wait()
        if self._stop_event.is_set():
            return
        while not self._stop_event.is_set():
            self._sync_wakeup.clear()
            try:
                await self.run_sync_cycle(force=False)
            except Exception:
                LOGGER.exception("Unhandled error in sync loop")
            if await self._wait_for_next_sync(self._settings.sync_interval_sec):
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
        self.touch_heartbeat()

        # Publish existing DB state immediately on boot so HA has values right away
        try:
            self.evaluate_and_publish_snapshot()
        except Exception:
            LOGGER.exception("Initial snapshot publish failed")

        tasks = [
            asyncio.create_task(self._presence_loop(), name="presence-loop"),
            asyncio.create_task(self._sync_loop(), name="sync-loop"),
            asyncio.create_task(self._maintenance_loop(), name="maintenance-loop"),
        ]
        try:
            await self._stop_event.wait()
        finally:
            for task in tasks:
                task.cancel()
            await asyncio.gather(*tasks, return_exceptions=True)
            self._mqtt.stop()
            LOGGER.info("WatchSyncDaemon stopped cleanly.")

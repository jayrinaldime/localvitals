"""Single-flight background runner for `watchctl sync` and interactive BLE operations."""

from __future__ import annotations

import asyncio
import subprocess
import sys
import threading
import time
from collections import deque
from collections.abc import Callable

from core.ble.discovery import DiscoveredWatch, scan_nearby_watches
from core.ble.operations import (
    HistoryProbeResult,
    factory_reset_watch,
    probe_watch_history_days,
)
from core.ble.secret_store import KEY_SIZE_BYTES, DeviceSecretStore
from core.ble.transport import WatchBLEClient
from core.ble.wearables import WearableDriverRegistry
from core.ble.zepp.channel_v2 import ChannelV2Client
from core.ble.zepp.constants import DRIVER_ID_ZEPP_HELIO_STRAP, ZEPP_SECRET_PREFIX
from core.ble.zepp.driver import BleakZeppTransport
from core.config import DEFAULT_BLE_ADAPTER
from core.queries.schemas import SyncJobStatus

CommandBuilder = Callable[..., list[str]]


def parse_auth_key_hex(raw: str) -> bytes:
    """Parse a 16-byte hex authKey (accepts optional 0x prefix, spaces, dashes, or colons)."""
    cleaned = raw.strip().replace(" ", "").replace("-", "").replace(":", "")
    if cleaned.lower().startswith("0x"):
        cleaned = cleaned[2:]
    if not cleaned:
        raise ValueError("authKey must be 32 hexadecimal characters (16 bytes).")
    try:
        key_bytes = bytes.fromhex(cleaned)
    except ValueError as exc:
        raise ValueError("authKey must contain valid hexadecimal characters.") from exc
    if len(key_bytes) != KEY_SIZE_BYTES:
        raise ValueError(
            f"authKey must be {KEY_SIZE_BYTES} bytes (32 hex chars), got {len(key_bytes)} bytes."
        )
    return key_bytes


def default_sync_command(
    days: int | None,
    db_url: str | None,
    device_mac: str | None = None,
    user_ref: str | None = None,
    secrets_dir: str | None = None,
) -> list[str]:
    cli_args: list[str] = []
    if db_url:
        cli_args.extend(["--db-url", db_url])
    if secrets_dir:
        cli_args.extend(["--secrets-dir", secrets_dir])
    if device_mac:
        cli_args.extend(["--mac", device_mac])
    if user_ref:
        cli_args.extend(["--user", user_ref])
    cli_args.append("sync")
    if days is not None:
        cli_args.extend(["--days", str(days)])
    return [
        sys.executable,
        "-u",
        "-c",
        "from cli.main import main; main()",
        *cli_args,
    ]


class BleOperationService:
    """Single-flight async BLE service routed through WearableDriverRegistry."""

    def __init__(
        self,
        adapter: str | None = DEFAULT_BLE_ADAPTER,
        *,
        secret_store: DeviceSecretStore | None = None,
        registry: WearableDriverRegistry | None = None,
    ) -> None:
        self._adapter = adapter
        self._secret_store = secret_store
        self._registry = registry if registry is not None else WearableDriverRegistry()
        self._lock = asyncio.Lock()

    async def scan(self, timeout: float = 8.0) -> list[DiscoveredWatch]:
        async with self._lock:
            return await scan_nearby_watches(scan_timeout=timeout, adapter=self._adapter)

    async def probe_history(
        self,
        device_mac: str,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> HistoryProbeResult:
        resolved = self._registry.resolve_driver_id(driver_id)
        if resolved == DRIVER_ID_ZEPP_HELIO_STRAP:
            return HistoryProbeResult(
                device_mac=device_mac,
                reachable=True,
                has_prior_data=False,
                days_detected=0,
            )
        async with self._lock:
            try:
                client = WatchBLEClient(
                    device_name=device_name or "",
                    device_mac=device_mac,
                    os_address=os_address,
                    adapter=self._adapter,
                    scan_timeout=15.0,
                )
                async with client:
                    return await probe_watch_history_days(client, device_mac)
            except Exception as exc:
                return HistoryProbeResult(
                    device_mac=device_mac,
                    reachable=False,
                    has_prior_data=False,
                    days_detected=0,
                    error=str(exc),
                )

    async def find_device(
        self,
        device_mac: str,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
        driver_id: str | None = None,
    ) -> tuple[bool, str]:
        resolved = self._registry.resolve_driver_id(driver_id)
        if (
            resolved == DRIVER_ID_ZEPP_HELIO_STRAP
            and self._secret_store is not None
            and not self._secret_store.has_key(device_mac, prefix=ZEPP_SECRET_PREFIX)
        ):
            return (
                False,
                f"Missing Amazfit Helio Strap authKey for {device_mac}. "
                "Set the 16-byte authKey before using Find Watch.",
            )
        async with self._lock:
            try:
                driver = self._registry.get(resolved)
                detail = await driver.find_device(
                    device_mac=device_mac,
                    device_name=device_name or "",
                    os_address=os_address,
                    adapter=self._adapter,
                    connect_timeout=15.0,
                    secret_store=self._secret_store,
                )
                return True, detail
            except Exception as exc:
                return False, str(exc)

    async def verify_helio_auth_key(
        self,
        device_mac: str,
        auth_key: bytes,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> tuple[bool, str | None]:
        """Run a live Phase 2 B-163 ECDH + authKey verification against a Helio Strap."""
        async with self._lock:
            try:
                async with BleakZeppTransport(
                    device_mac=device_mac,
                    device_name=device_name,
                    os_address=os_address,
                    adapter=self._adapter,
                    scan_timeout=15.0,
                ) as transport:
                    chv2 = ChannelV2Client(transport)
                    await chv2.start()
                    try:
                        await chv2.authenticate(auth_key)
                    finally:
                        await chv2.stop()
                return True, None
            except Exception as exc:
                return False, str(exc)

    async def factory_reset(
        self,
        device_mac: str,
        *,
        device_name: str | None = None,
        os_address: str | None = None,
    ) -> tuple[bool, str | None]:
        async with self._lock:
            try:
                client = WatchBLEClient(
                    device_name=device_name or "",
                    device_mac=device_mac,
                    os_address=os_address,
                    adapter=self._adapter,
                    scan_timeout=15.0,
                )
                async with client:
                    await factory_reset_watch(client)
                return True, None
            except Exception as exc:
                return False, str(exc)


class SyncJobManager:
    """Runs at most one `watchctl sync` subprocess at a time and streams its log tail."""

    def __init__(
        self,
        db_url: str | None = None,
        command_builder: (
            CommandBuilder | Callable[[int | None, str | None], list[str]]
        ) = default_sync_command,
        max_log_lines: int = 120,
        *,
        secret_store: DeviceSecretStore | None = None,
        registry: WearableDriverRegistry | None = None,
    ) -> None:
        self._db_url = db_url
        self._command_builder = command_builder
        self._max_log_lines = max_log_lines
        self._secret_store = secret_store
        self._registry = registry if registry is not None else WearableDriverRegistry()
        self._lock = threading.Lock()
        self._job_counter = 0
        self._state: str = "idle"
        self._started_utc: int | None = None
        self._finished_utc: int | None = None
        self._exit_code: int | None = None
        self._error: str | None = None
        self._logs: deque[str] = deque(maxlen=max_log_lines)

    def status(self, *, already_running: bool = False) -> SyncJobStatus:
        with self._lock:
            return SyncJobStatus(
                job_id=self._job_counter,
                state=self._state,  # type: ignore[arg-type]
                already_running=already_running,
                started_utc=self._started_utc,
                finished_utc=self._finished_utc,
                exit_code=self._exit_code,
                output_lines=list(self._logs),
                error=self._error,
            )

    def trigger(
        self,
        days: int | None = None,
        *,
        device_mac: str | None = None,
        user_ref: str | None = None,
        driver_id: str | None = None,
    ) -> SyncJobStatus:
        resolved_driver = self._registry.resolve_driver_id(driver_id)
        with self._lock:
            if self._state == "running":
                return SyncJobStatus(
                    job_id=self._job_counter,
                    state="running",
                    already_running=True,
                    started_utc=self._started_utc,
                    finished_utc=None,
                    exit_code=None,
                    output_lines=list(self._logs),
                    error=None,
                )

            self._job_counter += 1
            job_id = self._job_counter
            self._started_utc = int(time.time())
            self._logs.clear()

            if (
                resolved_driver == DRIVER_ID_ZEPP_HELIO_STRAP
                and device_mac
                and self._secret_store is not None
                and not self._secret_store.has_key(device_mac, prefix=ZEPP_SECRET_PREFIX)
            ):
                err = (
                    f"Missing Amazfit Helio Strap authKey for {device_mac}. "
                    "Click 'Set Key' on the watch card before syncing."
                )
                self._state = "failed"
                self._finished_utc = self._started_utc
                self._exit_code = 1
                self._error = err
                self._logs.append(err)
                return SyncJobStatus(
                    job_id=job_id,
                    state="failed",
                    already_running=False,
                    started_utc=self._started_utc,
                    finished_utc=self._finished_utc,
                    exit_code=1,
                    output_lines=list(self._logs),
                    error=err,
                )

            self._state = "running"
            self._finished_utc = None
            self._exit_code = None
            self._error = None
            self._logs.append(f"Starting watch sync ({resolved_driver})…")

        secrets_dir = str(self._secret_store.secrets_dir) if self._secret_store else None
        if self._command_builder is default_sync_command:
            cmd = default_sync_command(
                days,
                self._db_url,
                device_mac,
                user_ref,
                secrets_dir=secrets_dir,
            )
        else:
            try:
                cmd = self._command_builder(days, self._db_url, device_mac, user_ref)  # type: ignore[call-arg]
            except TypeError:
                cmd = self._command_builder(days, self._db_url)  # type: ignore[call-arg]
        thread = threading.Thread(
            target=self._run_process,
            args=(job_id, cmd),
            daemon=True,
            name=f"watch-viz-sync-{job_id}",
        )
        thread.start()
        return self.status(already_running=False)

    def _run_process(self, job_id: int, cmd: list[str]) -> None:
        try:
            proc = subprocess.Popen(  # noqa: S603
                cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                bufsize=1,
            )
            assert proc.stdout is not None
            for raw_line in proc.stdout:
                line = raw_line.rstrip("\r\n")
                if line:
                    with self._lock:
                        if self._job_counter == job_id:
                            self._logs.append(line)
            exit_code = proc.wait()
            with self._lock:
                if self._job_counter != job_id:
                    return
                self._exit_code = exit_code
                self._finished_utc = int(time.time())
                if exit_code == 0:
                    self._state = "succeeded"
                    self._error = None
                else:
                    self._state = "failed"
                    self._error = (
                        self._logs[-1] if self._logs else f"Sync exited with code {exit_code}"
                    )
        except Exception as exc:
            with self._lock:
                if self._job_counter != job_id:
                    return
                self._exit_code = -1
                self._finished_utc = int(time.time())
                self._state = "failed"
                self._error = str(exc)
                self._logs.append(f"Error: {exc}")

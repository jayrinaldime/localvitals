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
from core.ble.transport import WatchBLEClient
from core.config import DEFAULT_BLE_ADAPTER
from core.queries.schemas import SyncJobStatus

CommandBuilder = Callable[[int | None, str | None, str | None, str | None], list[str]]


def default_sync_command(
    days: int | None,
    db_url: str | None,
    device_mac: str | None = None,
    user_ref: str | None = None,
) -> list[str]:
    cli_args: list[str] = []
    if db_url:
        cli_args.extend(["--db-url", db_url])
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
    """Single-flight async BLE service for interactive scan, history probe, and 0xFF reset."""

    def __init__(self, adapter: str | None = DEFAULT_BLE_ADAPTER) -> None:
        self._adapter = adapter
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
    ) -> HistoryProbeResult:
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
    ) -> None:
        self._db_url = db_url
        self._command_builder = command_builder
        self._max_log_lines = max_log_lines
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
    ) -> SyncJobStatus:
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
            self._state = "running"
            self._started_utc = int(time.time())
            self._finished_utc = None
            self._exit_code = None
            self._error = None
            self._logs.clear()
            self._logs.append("Starting watch sync…")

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

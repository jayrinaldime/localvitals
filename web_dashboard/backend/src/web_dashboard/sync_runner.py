"""Single-flight background runner that invokes `watchctl sync` from the web app."""

from __future__ import annotations

import subprocess
import sys
import threading
import time
from collections import deque
from collections.abc import Callable

from core.queries.schemas import SyncJobStatus

CommandBuilder = Callable[[int | None, str | None], list[str]]


def default_sync_command(days: int | None, db_url: str | None) -> list[str]:
    cli_args: list[str] = []
    if db_url:
        cli_args.extend(["--db-url", db_url])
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


class SyncJobManager:
    """Runs at most one `watchctl sync` subprocess at a time and streams its log tail."""

    def __init__(
        self,
        db_url: str | None = None,
        command_builder: CommandBuilder = default_sync_command,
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

    def trigger(self, days: int | None = None) -> SyncJobStatus:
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

        cmd = self._command_builder(days, self._db_url)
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

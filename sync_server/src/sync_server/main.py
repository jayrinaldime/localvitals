"""CLI entrypoint for watch_sync_server."""

from __future__ import annotations

import asyncio
import contextlib
import logging
import signal

from sync_server.config import SyncServerSettings
from sync_server.daemon import WatchSyncDaemon


def _configure_logging(level_name: str) -> None:
    level = getattr(logging, level_name.upper(), logging.INFO)
    logging.basicConfig(
        level=level,
        format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
        datefmt="%Y-%m-%dT%H:%M:%S%z",
    )


async def _run_forever() -> None:
    settings = SyncServerSettings.from_env()
    _configure_logging(settings.log_level)
    daemon = WatchSyncDaemon(settings=settings)

    loop = asyncio.get_running_loop()
    for sig in (signal.SIGINT, signal.SIGTERM):
        with contextlib.suppress(NotImplementedError):
            loop.add_signal_handler(sig, daemon.request_stop)

    await daemon.run()


def main() -> None:
    asyncio.run(_run_forever())


if __name__ == "__main__":
    main()

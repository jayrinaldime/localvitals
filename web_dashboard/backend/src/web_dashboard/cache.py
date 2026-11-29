"""Sync-aware in-memory LRU cache that auto-invalidates when watchctl sync completes."""

from __future__ import annotations

from collections import OrderedDict
from collections.abc import Callable
from threading import Lock
from typing import TypeVar

T = TypeVar("T")


class SyncAwareCache:
    """Thread-safe LRU cache keyed by (sync_version_token, cache_key)."""

    def __init__(self, max_entries: int = 256) -> None:
        self._max_entries = max_entries
        self._lock = Lock()
        self._store: OrderedDict[tuple[str, str], object] = OrderedDict()
        self._last_version: str | None = None

    def get_or_compute(
        self,
        version_token: str,
        key: str,
        compute: Callable[[], T],
    ) -> T:
        composite = (version_token, key)
        with self._lock:
            if self._last_version is not None and self._last_version != version_token:
                self._store.clear()
            self._last_version = version_token

            if composite in self._store:
                self._store.move_to_end(composite)
                return self._store[composite]  # type: ignore[return-value]

        value = compute()

        with self._lock:
            if self._last_version == version_token:
                self._store[composite] = value
                self._store.move_to_end(composite)
                while len(self._store) > self._max_entries:
                    self._store.popitem(last=False)
        return value

    def clear(self) -> None:
        with self._lock:
            self._store.clear()
            self._last_version = None

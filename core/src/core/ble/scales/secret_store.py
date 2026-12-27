"""Filesystem secret store for BLE scale pairing keys (backwards-compatible wrapper)."""

from __future__ import annotations

from pathlib import Path

from core.ble.secret_store import (
    KEY_SIZE_BYTES,
    DeviceSecretStore,
    sanitize_mac_for_filename,
)

__all__ = [
    "KEY_SIZE_BYTES",
    "ScaleSecretStore",
    "sanitize_mac_for_filename",
]


class ScaleSecretStore(DeviceSecretStore):
    """Stores 16-byte BLE scale pairing keys at `<secrets_dir>/scale_<mac>.key`."""

    def __init__(self, secrets_dir: Path | str) -> None:
        super().__init__(secrets_dir, default_prefix="scale")

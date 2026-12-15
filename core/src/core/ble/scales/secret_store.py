"""Filesystem secret store for BLE scale pairing keys (chmod 600, outside DB/git)."""

from __future__ import annotations

import contextlib
import re
from pathlib import Path

KEY_SIZE_BYTES = 16
_MAC_SANITIZE_RE = re.compile(r"[^0-9a-fA-F]")


def sanitize_mac_for_filename(device_mac: str) -> str:
    """Normalize a MAC or UUID string into a safe lowercase filename stem."""
    cleaned = _MAC_SANITIZE_RE.sub("", device_mac).lower()
    if not cleaned:
        raise ValueError(f"Invalid device identifier for secret store: {device_mac!r}")
    return cleaned


class ScaleSecretStore:
    """Stores 16-byte BLE scale pairing keys at <secrets_dir>/scale_<mac>.key."""

    def __init__(self, secrets_dir: Path | str) -> None:
        self._secrets_dir = Path(secrets_dir)

    @property
    def secrets_dir(self) -> Path:
        return self._secrets_dir

    def key_path(self, device_mac: str) -> Path:
        stem = sanitize_mac_for_filename(device_mac)
        return self._secrets_dir / f"scale_{stem}.key"

    def has_key(self, device_mac: str) -> bool:
        return self.key_path(device_mac).is_file()

    def load_key(self, device_mac: str) -> bytes | None:
        path = self.key_path(device_mac)
        if not path.is_file():
            return None
        raw_hex = path.read_text(encoding="utf-8").strip().replace(" ", "")
        key = bytes.fromhex(raw_hex)
        if len(key) != KEY_SIZE_BYTES:
            raise ValueError(
                f"Invalid key length in {path}: expected {KEY_SIZE_BYTES} bytes, got {len(key)}"
            )
        return key

    def save_key(self, device_mac: str, key: bytes) -> Path:
        if len(key) != KEY_SIZE_BYTES:
            raise ValueError(f"Pairing key must be {KEY_SIZE_BYTES} bytes, got {len(key)}")
        self._secrets_dir.mkdir(parents=True, exist_ok=True)
        with contextlib.suppress(OSError):
            self._secrets_dir.chmod(0o700)
        path = self.key_path(device_mac)
        path.write_text(key.hex() + "\n", encoding="utf-8")
        path.chmod(0o600)
        return path

    def delete_key(self, device_mac: str) -> bool:
        path = self.key_path(device_mac)
        if path.is_file():
            path.unlink()
            return True
        return False

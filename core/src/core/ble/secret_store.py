"""Generalized filesystem secret store for BLE device pairing/auth keys (chmod 600)."""

from __future__ import annotations

import contextlib
import re
from pathlib import Path

KEY_SIZE_BYTES = 16
_MAC_SANITIZE_RE = re.compile(r"[^0-9a-fA-F]")
_PREFIX_VALID_RE = re.compile(r"^[a-z0-9_]+$")


def sanitize_mac_for_filename(device_mac: str) -> str:
    """Normalize a MAC or UUID string into a safe lowercase filename stem."""
    cleaned = _MAC_SANITIZE_RE.sub("", device_mac).lower()
    if not cleaned:
        raise ValueError(f"Invalid device identifier for secret store: {device_mac!r}")
    return cleaned


def _validate_prefix(prefix: str) -> str:
    cleaned = prefix.strip().lower()
    if not cleaned or not _PREFIX_VALID_RE.match(cleaned):
        raise ValueError(f"Invalid secret store prefix: {prefix!r}")
    return cleaned


class DeviceSecretStore:
    """Stores 16-byte BLE device keys at `<secrets_dir>/<prefix>_<mac>.key` (chmod 600)."""

    def __init__(self, secrets_dir: Path | str, *, default_prefix: str = "device") -> None:
        self._secrets_dir = Path(secrets_dir)
        self._default_prefix = _validate_prefix(default_prefix)

    @property
    def secrets_dir(self) -> Path:
        return self._secrets_dir

    @property
    def default_prefix(self) -> str:
        return self._default_prefix

    def key_path(self, device_mac: str, *, prefix: str | None = None) -> Path:
        resolved_prefix = _validate_prefix(prefix) if prefix is not None else self._default_prefix
        stem = sanitize_mac_for_filename(device_mac)
        return self._secrets_dir / f"{resolved_prefix}_{stem}.key"

    def has_key(self, device_mac: str, *, prefix: str | None = None) -> bool:
        return self.key_path(device_mac, prefix=prefix).is_file()

    def load_key(self, device_mac: str, *, prefix: str | None = None) -> bytes | None:
        path = self.key_path(device_mac, prefix=prefix)
        if not path.is_file():
            return None
        raw_hex = path.read_text(encoding="utf-8").strip().replace(" ", "")
        key = bytes.fromhex(raw_hex)
        if len(key) != KEY_SIZE_BYTES:
            raise ValueError(
                f"Invalid key length in {path}: expected {KEY_SIZE_BYTES} bytes, got {len(key)}"
            )
        return key

    def save_key(self, device_mac: str, key: bytes, *, prefix: str | None = None) -> Path:
        if len(key) != KEY_SIZE_BYTES:
            raise ValueError(f"Device key must be {KEY_SIZE_BYTES} bytes, got {len(key)}")
        self._secrets_dir.mkdir(parents=True, exist_ok=True)
        with contextlib.suppress(OSError):
            self._secrets_dir.chmod(0o700)
        path = self.key_path(device_mac, prefix=prefix)
        path.write_text(key.hex() + "\n", encoding="utf-8")
        path.chmod(0o600)
        return path

    def delete_key(self, device_mac: str, *, prefix: str | None = None) -> bool:
        path = self.key_path(device_mac, prefix=prefix)
        if path.is_file():
            path.unlink()
            return True
        return False

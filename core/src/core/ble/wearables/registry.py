"""Registry mapping wearable `driver_id` values to WearableDriverPort instances."""

from __future__ import annotations

from collections.abc import Callable

from core.ble.wearables.base import WearableDriverPort
from core.ble.wearables.hk13 import DRIVER_ID_QCWIRELESS_HK13, QcWirelessHk13Driver

DEFAULT_WEARABLE_DRIVER_ID = DRIVER_ID_QCWIRELESS_HK13


class UnknownWearableDriverError(ValueError):
    """Raised when a requested wearable `driver_id` is not registered."""


class WearableDriverRegistry:
    """Resolves `driver_id` (defaulting None/empty to `qcwireless_hk13`) to a driver instance."""

    def __init__(self, *, register_builtins: bool = True) -> None:
        self._factories: dict[str, Callable[[], WearableDriverPort]] = {}
        self._instances: dict[str, WearableDriverPort] = {}
        if register_builtins:
            self.register(DRIVER_ID_QCWIRELESS_HK13, QcWirelessHk13Driver)
            self._register_optional_zepp_driver()

    def _register_optional_zepp_driver(self) -> None:
        try:
            from core.ble.zepp.driver import DRIVER_ID_ZEPP_HELIO_STRAP, ZeppHelioStrapDriver
        except ImportError:
            return
        self.register(DRIVER_ID_ZEPP_HELIO_STRAP, ZeppHelioStrapDriver)

    def register(
        self,
        driver_id: str,
        factory: Callable[[], WearableDriverPort],
    ) -> None:
        normalized = driver_id.strip().lower()
        if not normalized:
            raise ValueError("driver_id must be a non-empty string")
        self._factories[normalized] = factory
        self._instances.pop(normalized, None)

    def resolve_driver_id(self, driver_id: str | None) -> str:
        if driver_id is None or not driver_id.strip():
            return DEFAULT_WEARABLE_DRIVER_ID
        return driver_id.strip().lower()

    def get(self, driver_id: str | None = None) -> WearableDriverPort:
        resolved = self.resolve_driver_id(driver_id)
        if resolved not in self._factories:
            supported = ", ".join(sorted(self._factories)) or "(none)"
            raise UnknownWearableDriverError(
                f"Unknown wearable driver_id {driver_id!r}. Supported drivers: {supported}"
            )
        if resolved not in self._instances:
            self._instances[resolved] = self._factories[resolved]()
        return self._instances[resolved]

    def supported_drivers(self) -> tuple[str, ...]:
        return tuple(sorted(self._factories))

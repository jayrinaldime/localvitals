"""Base protocols, DTOs, and driver registry for BLE smart scales."""

from __future__ import annotations

from collections.abc import Callable
from typing import Protocol, runtime_checkable

from pydantic import BaseModel, Field


class ScaleRecord(BaseModel):
    """Canonical decoded measurement from a BLE smart scale."""

    slot_index: int = Field(ge=1, le=4)
    measured_ts_utc: int
    measured_at_iso: str
    weight_kg: float
    bmi: float | None = None
    body_fat_pct: float | None = None
    skeletal_muscle_pct: float | None = None
    visceral_fat_level: float | None = None
    bmr_kcal: int | None = None
    body_age_years: int | None = None
    subcutaneous_fat_pct: float | None = None
    skeletal_muscle_arms_pct: float | None = None
    skeletal_muscle_trunk_pct: float | None = None
    skeletal_muscle_legs_pct: float | None = None
    subcutaneous_fat_arms_pct: float | None = None
    subcutaneous_fat_trunk_pct: float | None = None
    subcutaneous_fat_legs_pct: float | None = None
    bmi_rating: str | None = None
    body_fat_rating: str | None = None
    visceral_fat_rating: str | None = None
    skeletal_muscle_rating: str | None = None
    skeletal_muscle_arms_rating: str | None = None
    skeletal_muscle_trunk_rating: str | None = None
    skeletal_muscle_legs_rating: str | None = None
    subcutaneous_fat_rating: str | None = None
    subcutaneous_fat_arms_rating: str | None = None
    subcutaneous_fat_trunk_rating: str | None = None
    subcutaneous_fat_legs_rating: str | None = None
    raw_payload_hex: str


class ScaleSlotProfile(BaseModel):
    """Per-slot user profile stored on the scale EEPROM."""

    slot_index: int = Field(ge=1, le=4)
    birth_date: str | None = None
    sex: str | None = None
    height_cm: float | None = None


class ScaleDeviceInfo(BaseModel):
    """Standard BLE Device Information Service (0x180A) metadata."""

    manufacturer: str | None = None
    model_number: str | None = None
    firmware_revision: str | None = None
    hardware_revision: str | None = None
    software_revision: str | None = None


class ScaleIndexBlock(BaseModel):
    """EEPROM ring-buffer index block (write pointers and unread counts per slot)."""

    write_pointers: list[int]
    unread_counts: list[int]
    raw_hex: str


class ScaleSyncResult(BaseModel):
    """Result of a single BLE smart scale sync session."""

    device_mac: str
    driver_id: str
    records: list[ScaleRecord] = Field(default_factory=list)
    slot_profiles: list[ScaleSlotProfile] = Field(default_factory=list)
    battery_pct: int | None = None
    device_info: ScaleDeviceInfo = Field(default_factory=ScaleDeviceInfo)
    index_block: ScaleIndexBlock | None = None


class ScaleInspectResult(BaseModel):
    """Diagnostic inspection output for troubleshooting a BLE smart scale."""

    device_mac: str
    driver_id: str
    services: list[str] = Field(default_factory=list)
    battery_pct: int | None = None
    device_info: ScaleDeviceInfo = Field(default_factory=ScaleDeviceInfo)
    unlock_ok: bool = False
    index_block: ScaleIndexBlock | None = None
    slot_profiles: list[ScaleSlotProfile] = Field(default_factory=list)
    records_by_slot: dict[int, list[ScaleRecord]] = Field(default_factory=dict)


@runtime_checkable
class ScaleTransportProtocol(Protocol):
    """Abstract BLE GATT transport so scale drivers can run against Bleak or mocks."""

    @property
    def address(self) -> str: ...

    @property
    def is_connected(self) -> bool: ...

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None: ...

    async def stop_notify(self, char_uuid: str) -> None: ...

    async def write_gatt_char(self, char_uuid: str, data: bytes, response: bool = True) -> None: ...

    async def read_gatt_char(self, char_uuid: str) -> bytes: ...

    async def pair(self) -> None: ...

    def get_service_uuids(self) -> list[str]: ...


class ScaleSecretStoreProtocol(Protocol):
    """Abstract interface for per-device scale pairing key storage."""

    def load_key(self, device_mac: str) -> bytes | None: ...

    def save_key(self, device_mac: str, key: bytes) -> object: ...


@runtime_checkable
class BleScaleDriver(Protocol):
    """Hexagonal driver port for BLE smart scales."""

    driver_id: str
    display_name: str

    def matches_advertisement(
        self,
        name: str | None,
        manufacturer_data: dict[int, bytes],
        service_uuids: list[str],
    ) -> bool: ...

    async def pair(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
    ) -> bytes: ...

    async def sync(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
        slots: list[int] | None = None,
        timezone_name: str = "UTC",
    ) -> ScaleSyncResult: ...

    async def inspect(
        self,
        transport: ScaleTransportProtocol,
        secret_store: ScaleSecretStoreProtocol,
        device_mac: str,
        include_records: bool = False,
        timezone_name: str = "UTC",
    ) -> ScaleInspectResult: ...

    async def push_profile(
        self,
        transport: ScaleTransportProtocol,
        slot_index: int,
        *,
        birth_date: str | None = None,
        sex: str | None = None,
        height_cm: float | None = None,
        consent_code: int = 0,
    ) -> None: ...


_DRIVER_REGISTRY: dict[str, BleScaleDriver] = {}


def register_scale_driver(driver: BleScaleDriver) -> BleScaleDriver:
    """Register a BleScaleDriver instance by its unique driver_id."""
    _DRIVER_REGISTRY[driver.driver_id] = driver
    return driver


def get_scale_driver(driver_id: str) -> BleScaleDriver | None:
    """Look up a registered scale driver by driver_id."""
    return _DRIVER_REGISTRY.get(driver_id)


def list_scale_drivers() -> list[BleScaleDriver]:
    """Return all registered scale drivers."""
    return list(_DRIVER_REGISTRY.values())


def match_scale_driver(
    name: str | None,
    manufacturer_data: dict[int, bytes] | None = None,
    service_uuids: list[str] | None = None,
) -> BleScaleDriver | None:
    """Return the first registered driver matching the BLE advertisement."""
    mfg = manufacturer_data or {}
    uuids = service_uuids or []
    for driver in _DRIVER_REGISTRY.values():
        if driver.matches_advertisement(name, mfg, uuids):
            return driver
    return None

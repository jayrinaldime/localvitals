"""Database-portable SQLAlchemy repository with multi-user ownership and strict deduplication."""

from __future__ import annotations

import datetime
import hashlib
import json
import re
import time
import uuid
from collections.abc import Iterable
from pathlib import Path
from typing import TYPE_CHECKING, Any
from zoneinfo import ZoneInfo

import pandas as pd
from sqlalchemy import Engine, delete, func, select, update
from sqlalchemy.orm import Session

from core.ble.discovery import normalize_mac
from core.db.connection import build_engine, build_session_factory
from core.db.models import (
    EXPORTABLE_TABLES,
    Activity1m,
    Activity15m,
    BatteryReading,
    BodyCompositionDetail,
    BodyHeightLog,
    BodyMeasurement,
    BodyMeasurementSession,
    BodyTapeCustomPart,
    BodyTapePreset,
    BodyWeightLog,
    DailyActivitySummary,
    DailyReadinessMetric,
    DesiredDeviceConfig,
    Device,
    DeviceAlarm,
    DeviceAlert,
    DeviceAssignment,
    DeviceConfig,
    EnergyScore5m,
    HeartRate1m,
    HeartRate1sBlock,
    HeartRate5m,
    HRV30m,
    PointMeasurement,
    RawSyncPayload,
    ScaleSlotMapping,
    ScaleSyncSetting,
    SkinTemperature1m,
    SleepRespiratoryRate,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    SpO2Reading,
    Stress1m,
    Stress30m,
    SyncDomainLog,
    SyncRun,
    User,
    WorkoutHrSample,
    WorkoutSession,
)

if TYPE_CHECKING:
    from core.ble.scales.base import ScaleSyncResult
from core.schemas import (
    Activity1mDTO,
    Activity15mDTO,
    BatteryReadingDTO,
    DailyActivitySummaryDTO,
    DailyReadinessMetricDTO,
    DeviceAlarmDTO,
    DeviceAlertDTO,
    DeviceInfoDTO,
    EnergyScore5mDTO,
    HeartRate1mDTO,
    HeartRate1sBlockDTO,
    HeartRate5mDTO,
    HRV30mDTO,
    PointMeasurementDTO,
    SkinTemperature1mDTO,
    SleepRespiratoryRateDTO,
    SleepSessionDTO,
    SpO2HourlyDTO,
    SpO2ReadingDTO,
    Stress1mDTO,
    Stress30mDTO,
    WriteStats,
)

_SLUG_RE = re.compile(r"[^a-z0-9_-]+")
_UNSET = object()


def compute_profile_sync_hash(
    birth_date: str | None,
    sex: str | None,
    height_cm: float | None,
) -> str:
    """Deterministic SHA-256 hash of user profile fields pushed to a scale slot."""
    height_str = f"{round(float(height_cm), 1):.1f}" if height_cm is not None else ""
    payload = f"{birth_date or ''}|{sex or ''}|{height_str}"
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()


def _parse_birth_year_from_date(birth_date: str | None) -> int | None:
    if not birth_date or len(birth_date) < 4:
        return None
    try:
        return int(birth_date[:4])
    except ValueError:
        return None


def slugify_profile_name(name: str) -> str:
    """Convert a display name to a URL/CLI-safe lowercase slug."""
    cleaned = _SLUG_RE.sub("-", name.strip().lower()).strip("-_")
    return cleaned[:64] or "user"


_SCALE_RATING_FIELDS: tuple[str, ...] = (
    "bmi_rating",
    "body_fat_rating",
    "visceral_fat_rating",
    "skeletal_muscle_rating",
    "skeletal_muscle_arms_rating",
    "skeletal_muscle_trunk_rating",
    "skeletal_muscle_legs_rating",
    "subcutaneous_fat_rating",
    "subcutaneous_fat_arms_rating",
    "subcutaneous_fat_trunk_rating",
    "subcutaneous_fat_legs_rating",
)


def _build_scale_ratings_json(rec: object) -> str | None:
    """Serialize non-null Omron 4-bit rating strings from a ScaleRecord into JSON."""
    payload = {
        field: getattr(rec, field)
        for field in _SCALE_RATING_FIELDS
        if getattr(rec, field, None) is not None
    }
    return json.dumps(payload, sort_keys=True) if payload else None


class WatchRepository:
    """Transactional ORM repository guaranteeing zero duplicates across all backends."""

    def __init__(self, engine: Engine) -> None:
        self.engine = engine
        self._session_factory = build_session_factory(engine)

    @classmethod
    def from_config(
        cls,
        db_path: Path | str | None = None,
        db_url: str | None = None,
    ) -> WatchRepository:
        return cls(build_engine(db_path=db_path, db_url=db_url))

    def session(self) -> Session:
        return self._session_factory()

    # ------------------------------------------------------------------
    # User Profiles
    # ------------------------------------------------------------------

    def create_user(
        self,
        display_name: str,
        slug: str | None = None,
        *,
        timezone: str = "UTC",
        unit_system: str = "metric",
        weight_unit: str | None = None,
        height_unit: str | None = None,
        tape_unit: str | None = None,
        merge_strategy: str = "max",
        birth_year: int | None = None,
        birth_date: str | None = None,
        sex: str | None = None,
        height_cm: float | None = None,
        is_default: bool | None = None,
        now_utc: int | None = None,
    ) -> User:
        ts = now_utc if now_utc is not None else int(time.time())
        final_slug = slugify_profile_name(slug or display_name)
        resolved_birth_year = (
            _parse_birth_year_from_date(birth_date) if birth_date is not None else birth_year
        )
        with self.session() as sess, sess.begin():
            existing_count = int(sess.scalar(select(func.count()).select_from(User)) or 0)
            make_default = True if existing_count == 0 else bool(is_default)
            if make_default:
                sess.execute(update(User).where(User.is_default == 1).values(is_default=0))
            user = User(
                slug=final_slug,
                display_name=display_name.strip(),
                timezone=timezone.strip() or "UTC",
                unit_system=unit_system,
                weight_unit=weight_unit,
                height_unit=height_unit,
                tape_unit=tape_unit,
                merge_strategy=merge_strategy,
                birth_year=resolved_birth_year,
                birth_date=birth_date,
                sex=sex,
                height_cm=height_cm,
                is_default=1 if make_default else 0,
                created_utc=ts,
                updated_utc=ts,
            )
            sess.add(user)
            sess.flush()
            return user

    def get_user(self, user_id: int) -> User | None:
        with self.session() as sess:
            return sess.get(User, user_id)

    def get_user_by_slug(self, slug: str) -> User | None:
        with self.session() as sess:
            return sess.scalar(select(User).where(User.slug == slug.strip().lower()))

    def get_default_user(self) -> User | None:
        with self.session() as sess:
            user = sess.scalar(select(User).where(User.is_default == 1).limit(1))
            if user is not None:
                return user
            return sess.scalar(select(User).order_by(User.user_id.asc()).limit(1))

    def resolve_user(self, user_ref: int | str | None = None) -> User | None:
        if user_ref is None:
            return self.get_default_user()
        if isinstance(user_ref, int):
            return self.get_user(user_ref)
        ref = str(user_ref).strip()
        if not ref:
            return self.get_default_user()
        if ref.isdigit():
            by_id = self.get_user(int(ref))
            if by_id is not None:
                return by_id
        return self.get_user_by_slug(ref)

    def list_users(self) -> list[User]:
        with self.session() as sess:
            return list(
                sess.scalars(
                    select(User).order_by(User.is_default.desc(), User.user_id.asc())
                ).all()
            )

    def update_user(
        self,
        user_id: int,
        *,
        display_name: str | object = _UNSET,
        slug: str | object = _UNSET,
        timezone: str | object = _UNSET,
        unit_system: str | object = _UNSET,
        weight_unit: str | None | object = _UNSET,
        height_unit: str | None | object = _UNSET,
        tape_unit: str | None | object = _UNSET,
        merge_strategy: str | object = _UNSET,
        birth_year: int | None | object = _UNSET,
        birth_date: str | None | object = _UNSET,
        sex: str | None | object = _UNSET,
        height_cm: float | None | object = _UNSET,
        avatar_path: str | None | object = _UNSET,
        avatar_updated_utc: int | None | object = _UNSET,
        is_default: bool | object = _UNSET,
        now_utc: int | None = None,
    ) -> User | None:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            user = sess.get(User, user_id)
            if user is None:
                return None
            if display_name is not _UNSET and isinstance(display_name, str):
                user.display_name = display_name.strip()
            if slug is not _UNSET and isinstance(slug, str):
                user.slug = slugify_profile_name(slug)
            if timezone is not _UNSET and isinstance(timezone, str):
                user.timezone = timezone.strip() or "UTC"
            if unit_system is not _UNSET and isinstance(unit_system, str):
                user.unit_system = unit_system
            if weight_unit is not _UNSET:
                user.weight_unit = weight_unit  # type: ignore[assignment]
            if height_unit is not _UNSET:
                user.height_unit = height_unit  # type: ignore[assignment]
            if tape_unit is not _UNSET:
                user.tape_unit = tape_unit  # type: ignore[assignment]
            if merge_strategy is not _UNSET and isinstance(merge_strategy, str):
                user.merge_strategy = merge_strategy
            if birth_date is not _UNSET:
                user.birth_date = birth_date  # type: ignore[assignment]
                parsed_year = _parse_birth_year_from_date(
                    birth_date if isinstance(birth_date, str) else None
                )
                if parsed_year is not None:
                    user.birth_year = parsed_year
                elif birth_date is None and birth_year is _UNSET:
                    user.birth_year = None
            if birth_year is not _UNSET and birth_date is _UNSET:
                user.birth_year = birth_year  # type: ignore[assignment]
            if sex is not _UNSET:
                user.sex = sex  # type: ignore[assignment]
            if height_cm is not _UNSET:
                user.height_cm = height_cm  # type: ignore[assignment]
            if avatar_path is not _UNSET:
                user.avatar_path = avatar_path  # type: ignore[assignment]
            if avatar_updated_utc is not _UNSET:
                user.avatar_updated_utc = avatar_updated_utc  # type: ignore[assignment]
            if is_default is True and user.is_default != 1:
                sess.execute(
                    update(User)
                    .where(User.is_default == 1, User.user_id != user_id)
                    .values(is_default=0)
                )
                user.is_default = 1
            user.updated_utc = ts
            sess.flush()
            return user

    def delete_user(self, user_id: int) -> tuple[bool, str | None]:
        """Permanently delete a user and CASCADE all owned health data, notes, and assignments.

        If the deleted user had is_default=1 and other users remain, automatically promotes
        the lowest user_id remaining profile to is_default=1.
        Returns (deleted, avatar_path_to_cleanup).
        """
        with self.session() as sess, sess.begin():
            user = sess.get(User, user_id)
            if user is None:
                return False, None
            was_default = user.is_default == 1
            avatar_path = user.avatar_path
            sess.delete(user)
            sess.flush()
            if was_default:
                replacement = sess.scalar(select(User).order_by(User.user_id.asc()).limit(1))
                if replacement is not None:
                    replacement.is_default = 1
                    replacement.updated_utc = int(time.time())
            return True, avatar_path

    # ------------------------------------------------------------------
    # Device Assignments (Multi-Watch Ownership)
    # ------------------------------------------------------------------

    def get_active_assignment(self, device_mac: str) -> DeviceAssignment | None:
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            return sess.scalar(
                select(DeviceAssignment).where(
                    DeviceAssignment.device_mac == mac,
                    DeviceAssignment.is_active == 1,
                )
            )

    def list_user_assignments(
        self, user_id: int, *, active_only: bool = True
    ) -> list[DeviceAssignment]:
        with self.session() as sess:
            stmt = select(DeviceAssignment).where(DeviceAssignment.user_id == user_id)
            if active_only:
                stmt = stmt.where(DeviceAssignment.is_active == 1)
            stmt = stmt.order_by(
                DeviceAssignment.priority.asc(), DeviceAssignment.assigned_at_utc.asc()
            )
            return list(sess.scalars(stmt).all())

    def list_all_active_assignments(self) -> list[DeviceAssignment]:
        with self.session() as sess:
            return list(
                sess.scalars(
                    select(DeviceAssignment)
                    .where(DeviceAssignment.is_active == 1)
                    .order_by(
                        DeviceAssignment.user_id.asc(),
                        DeviceAssignment.priority.asc(),
                        DeviceAssignment.assigned_at_utc.asc(),
                    )
                ).all()
            )

    def assign_device(
        self,
        device_mac: str,
        user_id: int,
        *,
        label: str | None = None,
        priority: int = 100,
        preferred_roles: list[str] | None = None,
        device_name: str | None = None,
        os_ble_address: str | None = None,
        driver_id: str | None = None,
        sync_interval_minutes: int | None = None,
        now_utc: int | None = None,
    ) -> DeviceAssignment:
        """Assign a physical watch to a user profile (rejects if actively owned by another user)."""
        mac = normalize_mac(device_mac)
        ts = now_utc if now_utc is not None else int(time.time())
        roles_json = json.dumps(preferred_roles) if preferred_roles else None

        with self.session() as sess, sess.begin():
            user = sess.get(User, user_id)
            if user is None:
                raise ValueError(f"User {user_id} not found")

            active = sess.scalar(
                select(DeviceAssignment).where(
                    DeviceAssignment.device_mac == mac,
                    DeviceAssignment.is_active == 1,
                )
            )
            if active is not None:
                if active.user_id == user_id:
                    if label is not None:
                        active.label = label
                    active.priority = priority
                    if roles_json is not None:
                        active.preferred_roles_json = roles_json
                    dev_existing = sess.get(Device, mac)
                    if dev_existing is not None:
                        if driver_id is not None:
                            dev_existing.driver_id = driver_id
                        if sync_interval_minutes is not None:
                            dev_existing.sync_interval_minutes = sync_interval_minutes
                    return active
                owner = sess.get(User, active.user_id)
                owner_label = owner.display_name if owner else f"user #{active.user_id}"
                raise ValueError(
                    f"Watch {mac} is currently assigned to '{owner_label}'. "
                    "Remove/unlink it from that profile first."
                )

            dev = sess.get(Device, mac)
            if dev is None:
                dev = Device(
                    device_mac=mac,
                    name=device_name,
                    os_ble_address=os_ble_address,
                    driver_id=driver_id,
                    sync_interval_minutes=sync_interval_minutes,
                    is_archived=0,
                    first_seen_utc=ts,
                    last_seen_utc=ts,
                )
                sess.add(dev)
            else:
                dev.is_archived = 0
                if device_name:
                    dev.name = device_name
                if os_ble_address:
                    dev.os_ble_address = os_ble_address
                if driver_id is not None:
                    dev.driver_id = driver_id
                if sync_interval_minutes is not None:
                    dev.sync_interval_minutes = sync_interval_minutes
                dev.last_seen_utc = ts

            assignment = DeviceAssignment(
                device_mac=mac,
                user_id=user_id,
                label=label,
                priority=priority,
                preferred_roles_json=roles_json,
                assigned_at_utc=ts,
                unassigned_at_utc=None,
                is_active=1,
            )
            sess.add(assignment)
            sess.flush()
            return assignment

    def unassign_device(
        self,
        device_mac: str,
        user_id: int | None = None,
        *,
        archive_device: bool = False,
        now_utc: int | None = None,
    ) -> bool:
        """Close active assignment and clear desired_device_configs; preserves all health history."""
        mac = normalize_mac(device_mac)
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            stmt = select(DeviceAssignment).where(
                DeviceAssignment.device_mac == mac,
                DeviceAssignment.is_active == 1,
            )
            if user_id is not None:
                stmt = stmt.where(DeviceAssignment.user_id == user_id)
            active = sess.scalar(stmt)
            if active is None:
                return False

            active.is_active = 0
            active.unassigned_at_utc = ts

            # Clear stale desired_device_configs so old overrides are never pushed after handoff
            sess.execute(delete(DesiredDeviceConfig).where(DesiredDeviceConfig.device_mac == mac))
            if archive_device:
                dev = sess.get(Device, mac)
                if dev is not None:
                    dev.is_archived = 1
            return True

    def update_assignment(
        self,
        assignment_id: int,
        *,
        label: str | None | object = _UNSET,
        priority: int | object = _UNSET,
        preferred_roles: list[str] | None | object = _UNSET,
    ) -> DeviceAssignment | None:
        with self.session() as sess, sess.begin():
            row = sess.get(DeviceAssignment, assignment_id)
            if row is None:
                return None
            if label is not _UNSET:
                row.label = label  # type: ignore[assignment]
            if priority is not _UNSET and isinstance(priority, int):
                row.priority = priority
            if preferred_roles is not _UNSET:
                row.preferred_roles_json = json.dumps(preferred_roles) if preferred_roles else None
            return row

    @staticmethod
    def _resolve_user_id_in_session(sess: Session, device_mac: str, user_id: int | None) -> int:
        if user_id is not None:
            return user_id
        mac = normalize_mac(device_mac)
        active = sess.scalar(
            select(DeviceAssignment.user_id).where(
                DeviceAssignment.device_mac == mac,
                DeviceAssignment.is_active == 1,
            )
        )
        if active is not None:
            return int(active)
        default_uid = sess.scalar(select(User.user_id).where(User.is_default == 1).limit(1))
        if default_uid is not None:
            return int(default_uid)
        first_uid = sess.scalar(select(User.user_id).order_by(User.user_id.asc()).limit(1))
        if first_uid is not None:
            return int(first_uid)
        raise ValueError(
            f"Cannot resolve owning user_id for device {device_mac}: "
            "no active device assignment or default user exists."
        )

    # ------------------------------------------------------------------
    # Device & Configs
    # ------------------------------------------------------------------

    def upsert_device(self, info: DeviceInfoDTO, now_utc: int | None = None) -> Device:
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(info.device_mac)
        caps_blob: dict[str, object] = {}
        if info.primary_caps is not None:
            caps_blob["primary"] = info.primary_caps.model_dump()
        if info.extended_caps is not None:
            caps_blob["extended"] = info.extended_caps.model_dump()
        caps_json = json.dumps(caps_blob, sort_keys=True) if caps_blob else None

        with self.session() as sess, sess.begin():
            dev = sess.get(Device, mac)
            if dev is None:
                dev = Device(
                    device_mac=mac,
                    name=info.name,
                    os_ble_address=info.os_ble_address,
                    firmware_rev=info.firmware_rev,
                    hardware_rev=info.hardware_rev,
                    cap_primary_hex=info.cap_primary_hex,
                    cap_extended_hex=info.cap_extended_hex,
                    capabilities_json=caps_json,
                    is_archived=0,
                    first_seen_utc=ts,
                    last_seen_utc=ts,
                )
                sess.add(dev)
            else:
                if info.name:
                    dev.name = info.name
                if info.os_ble_address:
                    dev.os_ble_address = info.os_ble_address
                if info.firmware_rev:
                    dev.firmware_rev = info.firmware_rev
                if info.hardware_rev:
                    dev.hardware_rev = info.hardware_rev
                if info.cap_primary_hex:
                    dev.cap_primary_hex = info.cap_primary_hex
                if info.cap_extended_hex:
                    dev.cap_extended_hex = info.cap_extended_hex
                if caps_json:
                    dev.capabilities_json = caps_json
                dev.last_seen_utc = ts
            return dev

    def get_device(self, device_mac: str) -> Device | None:
        with self.session() as sess:
            return sess.get(Device, normalize_mac(device_mac))

    def set_device_driver_and_interval(
        self,
        device_mac: str,
        *,
        driver_id: str | None = None,
        sync_interval_minutes: int | None = None,
        config_schema_json: str | None = None,
        name: str | None = None,
        now_utc: int | None = None,
    ) -> Device:
        """Create or update a wearable Device's driver_id, sync_interval_minutes, and schema."""
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        with self.session() as sess, sess.begin():
            dev = sess.get(Device, mac)
            if dev is None:
                dev = Device(
                    device_mac=mac,
                    name=name,
                    device_type="watch",
                    driver_id=driver_id,
                    sync_interval_minutes=sync_interval_minutes,
                    config_schema_json=config_schema_json,
                    is_archived=0,
                    first_seen_utc=ts,
                    last_seen_utc=ts,
                )
                sess.add(dev)
            else:
                if name is not None:
                    dev.name = name
                if driver_id is not None:
                    dev.driver_id = driver_id
                if sync_interval_minutes is not None:
                    dev.sync_interval_minutes = sync_interval_minutes
                if config_schema_json is not None:
                    dev.config_schema_json = config_schema_json
                dev.last_seen_utc = ts
            return dev

    def get_device_gdsp_cursors(self, device_mac: str) -> dict[str, int]:
        """Load persisted per-stream GDSP incremental timestamps (`{stream_hex: ts_utc}`)."""
        dev = self.get_device(device_mac)
        if dev is None or not dev.last_gdsp_cursors_json:
            return {}
        try:
            raw = json.loads(dev.last_gdsp_cursors_json)
            if isinstance(raw, dict):
                return {str(k): int(v) for k, v in raw.items() if isinstance(v, (int, float))}
        except (ValueError, TypeError):
            pass
        return {}

    def save_device_gdsp_cursors(self, device_mac: str, cursors: dict[str, int]) -> None:
        """Persist per-stream GDSP incremental timestamps onto `devices.last_gdsp_cursors_json`."""
        mac = normalize_mac(device_mac)
        payload = json.dumps(dict(sorted(cursors.items())), sort_keys=True)
        with self.session() as sess, sess.begin():
            dev = sess.get(Device, mac)
            if dev is not None:
                dev.last_gdsp_cursors_json = payload

    def get_latest_local_date(
        self, domain: str, device_mac: str, user_id: int | None = None
    ) -> datetime.date | None:
        """Return the most recent local_date stored for a time-series domain, or None if empty."""
        domain_models = {
            "activity_15m": Activity15m,
            "hr_5m": HeartRate5m,
            "stress_30m": Stress30m,
            "hrv_30m": HRV30m,
            "spo2_hourly": SpO2Hourly,
            "sleep": SleepSession,
            "daily_summary": DailyActivitySummary,
        }
        model = domain_models.get(domain)
        if model is None:
            return None
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            stmt = select(func.max(model.local_date)).where(model.source_device_mac == mac)
            if user_id is not None:
                stmt = stmt.where(model.user_id == user_id)
            max_date = sess.scalar(stmt)
            return datetime.date.fromisoformat(max_date) if max_date else None

    def get_incomplete_energy_dates(self, user_id: int, before_date: str) -> list[str]:
        """Return past local_dates (< before_date) with telemetry but fewer than 288 energy slots."""
        telemetry_models = (
            HeartRate5m,
            Activity15m,
            SleepSession,
            Stress30m,
            HRV30m,
            SpO2Hourly,
        )
        candidate_dates: set[str] = set()
        with self.session() as sess:
            for model in telemetry_models:
                rows = sess.scalars(
                    select(model.local_date)
                    .where(model.user_id == user_id, model.local_date < before_date)
                    .distinct()
                ).all()
                candidate_dates.update(rows)

            if not candidate_dates:
                return []

            counts = dict(
                sess.execute(
                    select(EnergyScore5m.local_date, func.count(EnergyScore5m.slot_index))
                    .where(
                        EnergyScore5m.user_id == user_id,
                        EnergyScore5m.local_date < before_date,
                    )
                    .group_by(EnergyScore5m.local_date)
                ).all()
            )

        return sorted(d for d in candidate_dates if int(counts.get(d, 0)) < 288)

    def upsert_device_config(
        self,
        device_mac: str,
        config_key: str,
        config_dict: dict[str, object],
        raw_hex: str = "",
        now_utc: int | None = None,
    ) -> None:
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        payload_json = json.dumps(config_dict, sort_keys=True)
        with self.session() as sess, sess.begin():
            row = sess.get(DeviceConfig, (mac, config_key))
            if row is None:
                sess.add(
                    DeviceConfig(
                        device_mac=mac,
                        config_key=config_key,
                        config_json=payload_json,
                        raw_hex=raw_hex,
                        updated_utc=ts,
                    )
                )
            else:
                row.config_json = payload_json
                row.raw_hex = raw_hex
                row.updated_utc = ts

    def get_device_configs(self, device_mac: str) -> dict[str, DeviceConfig]:
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            rows = (
                sess.execute(select(DeviceConfig).where(DeviceConfig.device_mac == mac))
                .scalars()
                .all()
            )
            return {r.config_key: r for r in rows}

    def get_desired_device_configs(self, device_mac: str) -> dict[str, DesiredDeviceConfig]:
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            rows = (
                sess.execute(
                    select(DesiredDeviceConfig).where(
                        DesiredDeviceConfig.device_mac == mac,
                        DesiredDeviceConfig.deleted_utc.is_(None),
                    )
                )
                .scalars()
                .all()
            )
            return {r.config_key: r for r in rows}

    def upsert_desired_device_config(
        self,
        device_mac: str,
        config_key: str,
        config_dict: dict[str, object],
        now_utc: int | None = None,
    ) -> DesiredDeviceConfig:
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        payload_json = json.dumps(config_dict, sort_keys=True)
        with self.session() as sess, sess.begin():
            row = sess.get(DesiredDeviceConfig, (mac, config_key))
            if row is None:
                row = DesiredDeviceConfig(
                    device_mac=mac,
                    config_key=config_key,
                    config_json=payload_json,
                    updated_utc=ts,
                    applied_utc=None,
                    deleted_utc=None,
                )
                sess.add(row)
            else:
                row.config_json = payload_json
                row.updated_utc = ts
                row.deleted_utc = None
            return row

    def mark_desired_config_applied(
        self,
        device_mac: str,
        config_key: str,
        applied_utc: int | None = None,
    ) -> None:
        ts = applied_utc if applied_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        with self.session() as sess, sess.begin():
            row = sess.get(DesiredDeviceConfig, (mac, config_key))
            if row is not None:
                row.applied_utc = ts

    # ------------------------------------------------------------------
    # Sync Audit Runs & Raw Payloads
    # ------------------------------------------------------------------

    def start_sync_run(
        self,
        device_mac: str,
        tz_offset_min: int,
        lookback_days: int,
        started_utc: int | None = None,
        user_id: int | None = None,
        assignment_id: int | None = None,
    ) -> int:
        ts = started_utc if started_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        with self.session() as sess, sess.begin():
            run = SyncRun(
                device_mac=mac,
                user_id=user_id,
                assignment_id=assignment_id,
                started_utc=ts,
                status="running",
                tz_offset_min=tz_offset_min,
                lookback_days=lookback_days,
            )
            sess.add(run)
            sess.flush()
            return run.run_id

    def finish_sync_run(
        self,
        run_id: int,
        status: str,
        error_message: str | None = None,
        finished_utc: int | None = None,
    ) -> None:
        ts = finished_utc if finished_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            run = sess.get(SyncRun, run_id)
            if run is not None:
                run.status = status
                run.finished_utc = ts
                run.error_message = error_message

    def record_domain_log(
        self,
        run_id: int,
        stats: WriteStats,
        status: str = "completed",
        error_message: str | None = None,
    ) -> None:
        with self.session() as sess, sess.begin():
            self._write_domain_log_in_session(sess, run_id, stats, status, error_message)

    @staticmethod
    def _write_domain_log_in_session(
        sess: Session,
        run_id: int,
        stats: WriteStats,
        status: str = "completed",
        error_message: str | None = None,
    ) -> None:
        existing = sess.get(SyncDomainLog, (run_id, stats.domain))
        if existing is None:
            sess.add(
                SyncDomainLog(
                    run_id=run_id,
                    domain=stats.domain,
                    fetched_raw=stats.fetched_raw,
                    valid_records=stats.valid_records,
                    skipped_invalid=stats.skipped_invalid,
                    inserted=stats.inserted,
                    updated=stats.updated,
                    unchanged=stats.unchanged,
                    payload_sha256=stats.payload_sha256,
                    status=status,
                    error_message=error_message,
                )
            )
        else:
            existing.fetched_raw = stats.fetched_raw
            existing.valid_records = stats.valid_records
            existing.skipped_invalid = stats.skipped_invalid
            existing.inserted = stats.inserted
            existing.updated = stats.updated
            existing.unchanged = stats.unchanged
            existing.payload_sha256 = stats.payload_sha256
            existing.status = status
            existing.error_message = error_message

    def save_raw_payload(
        self,
        run_id: int,
        domain: str,
        cmd_hex: str,
        raw_hex: str,
        sha256: str,
        day_offset: int | None = None,
    ) -> None:
        with self.session() as sess, sess.begin():
            sess.add(
                RawSyncPayload(
                    run_id=run_id,
                    domain=domain,
                    day_offset=day_offset,
                    cmd_hex=cmd_hex,
                    raw_hex=raw_hex,
                    sha256=sha256,
                )
            )

    # ------------------------------------------------------------------
    # Idempotent Domain Upserts (Atomic + Deduplicated)
    # ------------------------------------------------------------------

    def upsert_battery_readings(
        self,
        records: Iterable[BatteryReadingDTO],
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        deduped = {(normalize_mac(r.device_mac), r.recorded_ts_utc): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            for (mac, ts), r in deduped.items():
                row = sess.get(BatteryReading, (mac, ts))
                if row is None:
                    sess.add(
                        BatteryReading(
                            device_mac=mac,
                            recorded_ts_utc=ts,
                            level_pct=r.level_pct,
                            is_charging=1 if r.is_charging else 0,
                            source=r.source,
                        )
                    )
                    inserted += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="battery",
                fetched_raw=len(deduped),
                valid_records=len(deduped),
                skipped_invalid=0,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_alert(self, alert: DeviceAlertDTO) -> bool:
        mac = normalize_mac(alert.device_mac)
        with self.session() as sess, sess.begin():
            key = (mac, alert.alert_type, alert.triggered_ts_utc)
            if sess.get(DeviceAlert, key) is not None:
                return False
            sess.add(
                DeviceAlert(
                    device_mac=mac,
                    alert_type=alert.alert_type,
                    triggered_ts_utc=alert.triggered_ts_utc,
                    value=alert.value,
                    message=alert.message,
                )
            )
            return True

    def upsert_heart_rate_5m(
        self,
        records: Iterable[HeartRate5mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], HeartRate5mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.slot_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, slot = key
                row = sess.get(HeartRate5m, key)
                if row is None:
                    sess.add(
                        HeartRate5m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            slot_index=slot,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            bpm=r.bpm,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.bpm != r.bpm:
                    row.bpm = r.bpm
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="hr_5m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_activity_15m(
        self,
        records: Iterable[Activity15mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], Activity15mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.slot_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, slot = key
                row = sess.get(Activity15m, key)
                if row is None:
                    sess.add(
                        Activity15m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            slot_index=slot,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            steps=r.steps,
                            calories=r.calories,
                            distance_m=r.distance_m,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif (
                    row.steps != r.steps
                    or row.calories != r.calories
                    or row.distance_m != r.distance_m
                ):
                    row.steps = r.steps
                    row.calories = r.calories
                    row.distance_m = r.distance_m
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="activity_15m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_daily_summary(
        self,
        record: DailyActivitySummaryDTO,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        mac = normalize_mac(record.device_mac)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid = self._resolve_user_id_in_session(sess, mac, user_id)
            row = sess.get(DailyActivitySummary, (uid, mac, record.local_date))
            if row is None:
                sess.add(
                    DailyActivitySummary(
                        user_id=uid,
                        source_device_mac=mac,
                        local_date=record.local_date,
                        total_steps=record.total_steps,
                        running_steps=record.running_steps,
                        calories=record.calories,
                        distance_m=record.distance_m,
                        active_seconds=record.active_seconds,
                        updated_utc=record.updated_utc,
                        last_sync_run_id=run_id,
                    )
                )
                inserted = 1
            elif (
                row.total_steps != record.total_steps
                or row.running_steps != record.running_steps
                or row.calories != record.calories
                or row.distance_m != record.distance_m
                or row.active_seconds != record.active_seconds
            ):
                row.total_steps = record.total_steps
                row.running_steps = record.running_steps
                row.calories = record.calories
                row.distance_m = record.distance_m
                row.active_seconds = record.active_seconds
                row.updated_utc = record.updated_utc
                row.last_sync_run_id = run_id
                updated = 1
            else:
                unchanged = 1
            stats = WriteStats(
                domain="daily_summary",
                fetched_raw=1,
                valid_records=1,
                skipped_invalid=0,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_spo2_hourly(
        self,
        records: Iterable[SpO2HourlyDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], SpO2HourlyDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.hour_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, hour_idx = key
                row = sess.get(SpO2Hourly, key)
                if row is None:
                    sess.add(
                        SpO2Hourly(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            hour_index=hour_idx,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            min_spo2=r.min_spo2,
                            max_spo2=r.max_spo2,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.min_spo2 != r.min_spo2 or row.max_spo2 != r.max_spo2:
                    row.min_spo2 = r.min_spo2
                    row.max_spo2 = r.max_spo2
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="spo2_hourly",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_stress_30m(
        self,
        records: Iterable[Stress30mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], Stress30mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.slot_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, slot = key
                row = sess.get(Stress30m, key)
                if row is None:
                    sess.add(
                        Stress30m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            slot_index=slot,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            stress_value=r.stress_value,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.stress_value != r.stress_value:
                    row.stress_value = r.stress_value
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="stress_30m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_hrv_30m(
        self,
        records: Iterable[HRV30mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], HRV30mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.slot_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, slot = key
                row = sess.get(HRV30m, key)
                if row is None:
                    sess.add(
                        HRV30m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            slot_index=slot,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            hrv_ms=r.hrv_ms,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.hrv_ms != r.hrv_ms:
                    row.hrv_ms = r.hrv_ms
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="hrv_30m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_sleep_sessions(
        self,
        sessions_in: Iterable[SleepSessionDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        domain: str = "sleep",
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        sess_list = list(sessions_in)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, int, int], SleepSessionDTO] = {}
            for s in sess_list:
                mac = normalize_mac(s.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, 1 if s.is_nap else 0, s.start_ts_utc)] = s

            for (uid, mac, is_nap_int, start_ts), s in deduped.items():
                existing = sess.scalar(
                    select(SleepSession).where(
                        SleepSession.user_id == uid,
                        SleepSession.source_device_mac == mac,
                        SleepSession.is_nap == is_nap_int,
                        SleepSession.start_ts_utc == start_ts,
                    )
                )
                if existing is None:
                    new_sess = SleepSession(
                        user_id=uid,
                        source_device_mac=mac,
                        local_date=s.local_date,
                        is_nap=is_nap_int,
                        start_ts_utc=s.start_ts_utc,
                        end_ts_utc=s.end_ts_utc,
                        tz_offset_min=s.tz_offset_min,
                        total_min=s.total_min,
                        deep_min=s.deep_min,
                        light_min=s.light_min,
                        rem_min=s.rem_min,
                        awake_min=s.awake_min,
                        protocol_version=s.protocol_version,
                        segments_sha256=s.segments_sha256,
                        first_sync_run_id=run_id,
                        last_sync_run_id=run_id,
                    )
                    new_sess.segments = [
                        SleepSegment(
                            seq_index=seg.seq_index,
                            stage=seg.stage,
                            raw_stage_code=seg.raw_stage_code,
                            start_ts_utc=seg.start_ts_utc,
                            duration_min=seg.duration_min,
                        )
                        for seg in s.segments
                    ]
                    sess.add(new_sess)
                    inserted += 1
                elif (
                    existing.segments_sha256 != s.segments_sha256
                    or existing.end_ts_utc != s.end_ts_utc
                ):
                    existing.local_date = s.local_date
                    existing.end_ts_utc = s.end_ts_utc
                    existing.tz_offset_min = s.tz_offset_min
                    existing.total_min = s.total_min
                    existing.deep_min = s.deep_min
                    existing.light_min = s.light_min
                    existing.rem_min = s.rem_min
                    existing.awake_min = s.awake_min
                    existing.protocol_version = s.protocol_version
                    existing.segments_sha256 = s.segments_sha256
                    existing.last_sync_run_id = run_id
                    existing.segments.clear()
                    sess.flush()
                    existing.segments.extend(
                        SleepSegment(
                            seq_index=seg.seq_index,
                            stage=seg.stage,
                            raw_stage_code=seg.raw_stage_code,
                            start_ts_utc=seg.start_ts_utc,
                            duration_min=seg.duration_min,
                        )
                        for seg in s.segments
                    )
                    updated += 1
                else:
                    unchanged += 1

            stats = WriteStats(
                domain=domain,
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_point_measurements(
        self,
        records: Iterable[PointMeasurementDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        domain: str = "point_measurements",
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int, str], PointMeasurementDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.metric_type, r.measured_ts_utc, r.source)] = r

            for key, r in deduped.items():
                uid, mac, metric, ts, src = key
                if sess.get(PointMeasurement, key) is None:
                    sess.add(
                        PointMeasurement(
                            user_id=uid,
                            source_device_mac=mac,
                            metric_type=metric,
                            measured_ts_utc=ts,
                            source=src,
                            tz_offset_min=r.tz_offset_min,
                            value=r.value,
                            sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain=domain,
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=0,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_energy_scores(self, records: Iterable[EnergyScore5mDTO]) -> WriteStats:
        deduped = {(r.user_id, r.local_date, r.slot_index): r for r in records}
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            for key, r in deduped.items():
                row = sess.get(EnergyScore5m, key)
                if row is None:
                    sess.add(
                        EnergyScore5m(
                            user_id=r.user_id,
                            local_date=r.local_date,
                            slot_index=r.slot_index,
                            score=r.score,
                            delta=r.delta,
                            driver=r.driver,
                            computed_utc=r.computed_utc,
                        )
                    )
                    inserted += 1
                elif (
                    row.score != r.score
                    or abs(row.delta - r.delta) > 1e-6
                    or row.driver != r.driver
                ):
                    row.score = r.score
                    row.delta = r.delta
                    row.driver = r.driver
                    row.computed_utc = r.computed_utc
                    updated += 1
                else:
                    unchanged += 1
        return WriteStats(
            domain="energy_scores_5m",
            fetched_raw=len(deduped),
            valid_records=len(deduped),
            skipped_invalid=0,
            inserted=inserted,
            updated=updated,
            unchanged=unchanged,
        )

    def prune_energy_scores_after(self, user_id: int, local_date: str, max_slot: int) -> int:
        """Delete stale projected energy_scores_5m rows beyond max_slot for a given day."""
        with self.session() as sess, sess.begin():
            result = sess.execute(
                delete(EnergyScore5m).where(
                    EnergyScore5m.user_id == user_id,
                    EnergyScore5m.local_date == local_date,
                    EnergyScore5m.slot_index > max_slot,
                )
            )
            return int(result.rowcount or 0)

    # ------------------------------------------------------------------
    # Body Weight & Height Logs (per-profile dated time series)
    # ------------------------------------------------------------------

    @staticmethod
    def _default_measured_ts(local_date: str, now_utc: int) -> int:
        """Compute a sensible UTC timestamp for a dated body measurement."""
        today_iso = datetime.date.fromtimestamp(now_utc).isoformat()
        if local_date == today_iso:
            return now_utc
        d = datetime.date.fromisoformat(local_date)
        return int(
            datetime.datetime(d.year, d.month, d.day, 12, 0, tzinfo=datetime.UTC).timestamp()
        )

    def _sync_user_latest_height(self, sess: Session, user_id: int, now_utc: int) -> None:
        """Keep `users.height_cm` synced with the latest `body_height_logs` entry for the user."""
        user = sess.get(User, user_id)
        if user is None:
            return
        latest = sess.execute(
            select(BodyHeightLog)
            .where(BodyHeightLog.user_id == user_id, BodyHeightLog.deleted_utc.is_(None))
            .order_by(
                BodyHeightLog.local_date.desc(),
                BodyHeightLog.measured_ts_utc.desc(),
                BodyHeightLog.log_id.desc(),
            )
            .limit(1)
        ).scalar_one_or_none()
        new_height = latest.height_cm if latest is not None else None
        if user.height_cm != new_height:
            user.height_cm = new_height
            user.updated_utc = now_utc

    def create_body_weight_log(
        self,
        *,
        user_id: int,
        local_date: str,
        weight_kg: float,
        measured_ts_utc: int | None = None,
        bmi: float | None = None,
        body_fat_pct: float | None = None,
        source: str = "manual",
        notes: str = "",
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyWeightLog:
        ts = now_utc if now_utc is not None else int(time.time())
        measured = (
            measured_ts_utc
            if measured_ts_utc is not None
            else self._default_measured_ts(local_date, ts)
        )
        effective_fat = None if source == "manual" else body_fat_pct
        row = BodyWeightLog(
            user_id=user_id,
            client_uuid=client_uuid or str(uuid.uuid4()),
            local_date=local_date,
            measured_ts_utc=measured,
            weight_kg=round(float(weight_kg), 3),
            bmi=round(float(bmi), 1) if bmi is not None else None,
            body_fat_pct=round(float(effective_fat), 2) if effective_fat is not None else None,
            source=source,
            notes=notes.strip(),
            created_utc=ts,
            updated_utc=ts,
            deleted_utc=None,
        )
        with self.session() as sess, sess.begin():
            sess.add(row)
            sess.flush()
            sess.refresh(row)
            return row

    def update_body_weight_log(
        self,
        log_id: int,
        *,
        user_id: int | None = None,
        local_date: str | object = _UNSET,
        measured_ts_utc: int | object = _UNSET,
        weight_kg: float | object = _UNSET,
        bmi: float | None | object = _UNSET,
        body_fat_pct: float | None | object = _UNSET,
        notes: str | object = _UNSET,
        now_utc: int | None = None,
    ) -> BodyWeightLog | None:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyWeightLog, log_id)
            if row is None or row.deleted_utc is not None:
                return None
            if user_id is not None and row.user_id != user_id:
                return None
            if local_date is not _UNSET and isinstance(local_date, str):
                row.local_date = local_date
                if measured_ts_utc is _UNSET:
                    row.measured_ts_utc = self._default_measured_ts(local_date, ts)
            if measured_ts_utc is not _UNSET and isinstance(measured_ts_utc, int):
                row.measured_ts_utc = measured_ts_utc
            if weight_kg is not _UNSET and isinstance(weight_kg, (int, float)):
                row.weight_kg = round(float(weight_kg), 3)
            if bmi is not _UNSET:
                row.bmi = round(float(bmi), 1) if isinstance(bmi, (int, float)) else None
            if body_fat_pct is not _UNSET and row.source != "manual":
                row.body_fat_pct = (
                    round(float(body_fat_pct), 2)
                    if isinstance(body_fat_pct, (int, float))
                    else None
                )
            if notes is not _UNSET and isinstance(notes, str):
                row.notes = notes.strip()
            row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def delete_body_weight_log(self, log_id: int, *, user_id: int | None = None) -> bool:
        ts = int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyWeightLog, log_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            return True

    def list_body_weight_logs(
        self,
        user_id: int,
        *,
        from_date: str | None = None,
        to_date: str | None = None,
        limit: int = 365,
    ) -> list[BodyWeightLog]:
        stmt = select(BodyWeightLog).where(
            BodyWeightLog.user_id == user_id, BodyWeightLog.deleted_utc.is_(None)
        )
        if from_date:
            stmt = stmt.where(BodyWeightLog.local_date >= from_date)
        if to_date:
            stmt = stmt.where(BodyWeightLog.local_date <= to_date)
        stmt = stmt.order_by(
            BodyWeightLog.local_date.desc(),
            BodyWeightLog.measured_ts_utc.desc(),
            BodyWeightLog.log_id.desc(),
        ).limit(limit)
        with self.session() as sess:
            return list(sess.execute(stmt).scalars().all())

    # ------------------------------------------------------------------
    # Body Tape Measurements, Custom Parts & Presets
    # ------------------------------------------------------------------

    def create_body_measurement_session(
        self,
        *,
        user_id: int,
        local_date: str,
        parts: dict[str, float],
        measured_ts_utc: int | None = None,
        source: str = "manual",
        source_device_mac: str | None = None,
        notes: str = "",
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> tuple[BodyMeasurementSession, list[BodyMeasurement]]:
        ts = now_utc if now_utc is not None else int(time.time())
        measured = (
            measured_ts_utc
            if measured_ts_utc is not None
            else self._default_measured_ts(local_date, ts)
        )
        sess_uuid = client_uuid or str(uuid.uuid4())
        session_row = BodyMeasurementSession(
            client_uuid=sess_uuid,
            user_id=user_id,
            measured_ts_utc=measured,
            local_date=local_date,
            source=source,
            source_device_mac=source_device_mac,
            notes=notes.strip(),
            created_utc=ts,
            updated_utc=ts,
            deleted_utc=None,
        )
        meas_rows = [
            BodyMeasurement(
                client_uuid=str(uuid.uuid4()),
                session_client_uuid=sess_uuid,
                user_id=user_id,
                part_key=part_key,
                value_cm=round(float(val_cm), 2),
                source=source,
                created_utc=ts,
                updated_utc=ts,
                deleted_utc=None,
            )
            for part_key, val_cm in parts.items()
        ]
        with self.session() as sess, sess.begin():
            sess.add(session_row)
            for m in meas_rows:
                sess.add(m)
            sess.flush()
            sess.refresh(session_row)
            for m in meas_rows:
                sess.refresh(m)
            return session_row, meas_rows

    def update_body_measurement_session(
        self,
        session_id: int,
        *,
        user_id: int | None = None,
        local_date: str | object = _UNSET,
        measured_ts_utc: int | object = _UNSET,
        notes: str | object = _UNSET,
        parts: dict[str, float | None] | None = None,
        now_utc: int | None = None,
    ) -> tuple[BodyMeasurementSession, list[BodyMeasurement]] | None:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyMeasurementSession, session_id)
            if row is None or row.deleted_utc is not None:
                return None
            if user_id is not None and row.user_id != user_id:
                return None
            if local_date is not _UNSET and isinstance(local_date, str):
                row.local_date = local_date
                if measured_ts_utc is _UNSET:
                    row.measured_ts_utc = self._default_measured_ts(local_date, ts)
            if measured_ts_utc is not _UNSET and isinstance(measured_ts_utc, int):
                row.measured_ts_utc = measured_ts_utc
            if notes is not _UNSET and isinstance(notes, str):
                row.notes = notes.strip()
            row.updated_utc = ts

            existing_meas = list(
                sess.execute(
                    select(BodyMeasurement).where(
                        BodyMeasurement.user_id == row.user_id,
                        BodyMeasurement.session_client_uuid == row.client_uuid,
                    )
                )
                .scalars()
                .all()
            )
            by_part = {m.part_key: m for m in existing_meas}
            if parts is not None:
                for part_key, val_cm in parts.items():
                    cur = by_part.get(part_key)
                    if val_cm is None:
                        if cur is not None and cur.deleted_utc is None:
                            cur.deleted_utc = ts
                            cur.updated_utc = ts
                    else:
                        rounded = round(float(val_cm), 2)
                        if cur is not None:
                            cur.value_cm = rounded
                            cur.deleted_utc = None
                            cur.updated_utc = ts
                        else:
                            new_m = BodyMeasurement(
                                client_uuid=str(uuid.uuid4()),
                                session_client_uuid=row.client_uuid,
                                user_id=row.user_id,
                                part_key=part_key,
                                value_cm=rounded,
                                source=row.source,
                                created_utc=ts,
                                updated_utc=ts,
                                deleted_utc=None,
                            )
                            sess.add(new_m)
                            existing_meas.append(new_m)
            sess.flush()
            sess.refresh(row)
            active_meas = [m for m in existing_meas if m.deleted_utc is None]
            for m in active_meas:
                sess.refresh(m)
            return row, active_meas

    def delete_body_measurement_session(
        self, session_id: int, *, user_id: int | None = None
    ) -> bool:
        ts = int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyMeasurementSession, session_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            sess.execute(
                update(BodyMeasurement)
                .where(
                    BodyMeasurement.user_id == row.user_id,
                    BodyMeasurement.session_client_uuid == row.client_uuid,
                    BodyMeasurement.deleted_utc.is_(None),
                )
                .values(deleted_utc=ts, updated_utc=ts)
            )
            return True

    def upsert_custom_tape_part(
        self,
        *,
        user_id: int,
        slot_key: str,
        label: str,
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyTapeCustomPart:
        ts = now_utc if now_utc is not None else int(time.time())
        clean_label = label.strip()
        with self.session() as sess, sess.begin():
            row = sess.execute(
                select(BodyTapeCustomPart).where(
                    BodyTapeCustomPart.user_id == user_id,
                    BodyTapeCustomPart.slot_key == slot_key,
                )
            ).scalar_one_or_none()
            if row is None:
                row = BodyTapeCustomPart(
                    client_uuid=client_uuid or str(uuid.uuid4()),
                    user_id=user_id,
                    slot_key=slot_key,
                    label=clean_label,
                    created_utc=ts,
                    updated_utc=ts,
                    deleted_utc=None,
                )
                sess.add(row)
            else:
                row.label = clean_label
                row.deleted_utc = None
                row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def delete_custom_tape_part(
        self, *, user_id: int, slot_key: str, now_utc: int | None = None
    ) -> bool:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.execute(
                select(BodyTapeCustomPart).where(
                    BodyTapeCustomPart.user_id == user_id,
                    BodyTapeCustomPart.slot_key == slot_key,
                    BodyTapeCustomPart.deleted_utc.is_(None),
                )
            ).scalar_one_or_none()
            if row is None:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            return True

    def upsert_tape_preset(
        self,
        *,
        user_id: int,
        name: str,
        part_keys: list[str],
        sort_order: int = 0,
        preset_id: int | None = None,
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyTapePreset:
        ts = now_utc if now_utc is not None else int(time.time())
        encoded = json.dumps(part_keys)
        with self.session() as sess, sess.begin():
            row: BodyTapePreset | None = None
            if preset_id is not None:
                row = sess.get(BodyTapePreset, preset_id)
                if row is not None and row.user_id != user_id:
                    row = None
            elif client_uuid is not None:
                row = sess.execute(
                    select(BodyTapePreset).where(
                        BodyTapePreset.user_id == user_id,
                        BodyTapePreset.client_uuid == client_uuid,
                    )
                ).scalar_one_or_none()
            if row is None:
                row = BodyTapePreset(
                    client_uuid=client_uuid or str(uuid.uuid4()),
                    user_id=user_id,
                    name=name.strip(),
                    part_keys_json=encoded,
                    sort_order=sort_order,
                    created_utc=ts,
                    updated_utc=ts,
                    deleted_utc=None,
                )
                sess.add(row)
            else:
                row.name = name.strip()
                row.part_keys_json = encoded
                row.sort_order = sort_order
                row.deleted_utc = None
                row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def delete_tape_preset(
        self, preset_id: int, *, user_id: int | None = None, now_utc: int | None = None
    ) -> bool:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyTapePreset, preset_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            return True

    def create_body_height_log(
        self,
        *,
        user_id: int,
        local_date: str,
        height_cm: float,
        measured_ts_utc: int | None = None,
        source: str = "manual",
        notes: str = "",
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyHeightLog:
        ts = now_utc if now_utc is not None else int(time.time())
        measured = (
            measured_ts_utc
            if measured_ts_utc is not None
            else self._default_measured_ts(local_date, ts)
        )
        row = BodyHeightLog(
            user_id=user_id,
            client_uuid=client_uuid or str(uuid.uuid4()),
            local_date=local_date,
            measured_ts_utc=measured,
            height_cm=round(float(height_cm), 2),
            source=source,
            notes=notes.strip(),
            created_utc=ts,
            updated_utc=ts,
            deleted_utc=None,
        )
        with self.session() as sess, sess.begin():
            sess.add(row)
            sess.flush()
            self._sync_user_latest_height(sess, user_id, ts)
            sess.refresh(row)
            return row

    def update_body_height_log(
        self,
        log_id: int,
        *,
        user_id: int | None = None,
        local_date: str | object = _UNSET,
        measured_ts_utc: int | object = _UNSET,
        height_cm: float | object = _UNSET,
        notes: str | object = _UNSET,
        now_utc: int | None = None,
    ) -> BodyHeightLog | None:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyHeightLog, log_id)
            if row is None or row.deleted_utc is not None:
                return None
            if user_id is not None and row.user_id != user_id:
                return None
            if local_date is not _UNSET and isinstance(local_date, str):
                row.local_date = local_date
                if measured_ts_utc is _UNSET:
                    row.measured_ts_utc = self._default_measured_ts(local_date, ts)
            if measured_ts_utc is not _UNSET and isinstance(measured_ts_utc, int):
                row.measured_ts_utc = measured_ts_utc
            if height_cm is not _UNSET and isinstance(height_cm, (int, float)):
                row.height_cm = round(float(height_cm), 2)
            if notes is not _UNSET and isinstance(notes, str):
                row.notes = notes.strip()
            row.updated_utc = ts
            sess.flush()
            self._sync_user_latest_height(sess, row.user_id, ts)
            sess.refresh(row)
            return row

    def delete_body_height_log(self, log_id: int, *, user_id: int | None = None) -> bool:
        ts = int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyHeightLog, log_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            uid = row.user_id
            row.deleted_utc = ts
            row.updated_utc = ts
            sess.flush()
            self._sync_user_latest_height(sess, uid, ts)
            return True

    def list_body_height_logs(
        self,
        user_id: int,
        *,
        from_date: str | None = None,
        to_date: str | None = None,
        limit: int = 365,
    ) -> list[BodyHeightLog]:
        stmt = select(BodyHeightLog).where(
            BodyHeightLog.user_id == user_id, BodyHeightLog.deleted_utc.is_(None)
        )
        if from_date:
            stmt = stmt.where(BodyHeightLog.local_date >= from_date)
        if to_date:
            stmt = stmt.where(BodyHeightLog.local_date <= to_date)
        stmt = stmt.order_by(
            BodyHeightLog.local_date.desc(),
            BodyHeightLog.measured_ts_utc.desc(),
            BodyHeightLog.log_id.desc(),
        ).limit(limit)
        with self.session() as sess:
            return list(sess.execute(stmt).scalars().all())

    # ------------------------------------------------------------------
    # Body Tape Measurements, Custom Parts & Presets
    # ------------------------------------------------------------------

    def create_body_measurement_session(
        self,
        *,
        user_id: int,
        local_date: str,
        parts: dict[str, float],
        measured_ts_utc: int | None = None,
        source: str = "manual",
        source_device_mac: str | None = None,
        notes: str = "",
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> tuple[BodyMeasurementSession, list[BodyMeasurement]]:
        ts = now_utc if now_utc is not None else int(time.time())
        measured = (
            measured_ts_utc
            if measured_ts_utc is not None
            else self._default_measured_ts(local_date, ts)
        )
        sess_uuid = client_uuid or str(uuid.uuid4())
        session_row = BodyMeasurementSession(
            client_uuid=sess_uuid,
            user_id=user_id,
            measured_ts_utc=measured,
            local_date=local_date,
            source=source,
            source_device_mac=source_device_mac,
            notes=notes.strip(),
            created_utc=ts,
            updated_utc=ts,
            deleted_utc=None,
        )
        meas_rows = [
            BodyMeasurement(
                client_uuid=str(uuid.uuid4()),
                session_client_uuid=sess_uuid,
                user_id=user_id,
                part_key=part_key,
                value_cm=round(float(val_cm), 2),
                source=source,
                created_utc=ts,
                updated_utc=ts,
                deleted_utc=None,
            )
            for part_key, val_cm in parts.items()
        ]
        with self.session() as sess, sess.begin():
            sess.add(session_row)
            for m in meas_rows:
                sess.add(m)
            sess.flush()
            sess.refresh(session_row)
            for m in meas_rows:
                sess.refresh(m)
            return session_row, meas_rows

    def update_body_measurement_session(
        self,
        session_id: int,
        *,
        user_id: int | None = None,
        local_date: str | object = _UNSET,
        measured_ts_utc: int | object = _UNSET,
        notes: str | object = _UNSET,
        parts: dict[str, float | None] | None = None,
        now_utc: int | None = None,
    ) -> tuple[BodyMeasurementSession, list[BodyMeasurement]] | None:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyMeasurementSession, session_id)
            if row is None or row.deleted_utc is not None:
                return None
            if user_id is not None and row.user_id != user_id:
                return None
            if local_date is not _UNSET and isinstance(local_date, str):
                row.local_date = local_date
                if measured_ts_utc is _UNSET:
                    row.measured_ts_utc = self._default_measured_ts(local_date, ts)
            if measured_ts_utc is not _UNSET and isinstance(measured_ts_utc, int):
                row.measured_ts_utc = measured_ts_utc
            if notes is not _UNSET and isinstance(notes, str):
                row.notes = notes.strip()
            row.updated_utc = ts

            existing_meas = list(
                sess.execute(
                    select(BodyMeasurement).where(
                        BodyMeasurement.user_id == row.user_id,
                        BodyMeasurement.session_client_uuid == row.client_uuid,
                    )
                )
                .scalars()
                .all()
            )
            by_part = {m.part_key: m for m in existing_meas}
            if parts is not None:
                for part_key, val_cm in parts.items():
                    cur = by_part.get(part_key)
                    if val_cm is None:
                        if cur is not None and cur.deleted_utc is None:
                            cur.deleted_utc = ts
                            cur.updated_utc = ts
                    else:
                        rounded = round(float(val_cm), 2)
                        if cur is not None:
                            cur.value_cm = rounded
                            cur.deleted_utc = None
                            cur.updated_utc = ts
                        else:
                            new_m = BodyMeasurement(
                                client_uuid=str(uuid.uuid4()),
                                session_client_uuid=row.client_uuid,
                                user_id=row.user_id,
                                part_key=part_key,
                                value_cm=rounded,
                                source=row.source,
                                created_utc=ts,
                                updated_utc=ts,
                                deleted_utc=None,
                            )
                            sess.add(new_m)
                            existing_meas.append(new_m)
            sess.flush()
            sess.refresh(row)
            active_meas = [m for m in existing_meas if m.deleted_utc is None]
            for m in active_meas:
                sess.refresh(m)
            return row, active_meas

    def delete_body_measurement_session(
        self, session_id: int, *, user_id: int | None = None
    ) -> bool:
        ts = int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyMeasurementSession, session_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            sess.execute(
                update(BodyMeasurement)
                .where(
                    BodyMeasurement.user_id == row.user_id,
                    BodyMeasurement.session_client_uuid == row.client_uuid,
                    BodyMeasurement.deleted_utc.is_(None),
                )
                .values(deleted_utc=ts, updated_utc=ts)
            )
            return True

    def upsert_custom_tape_part(
        self,
        *,
        user_id: int,
        slot_key: str,
        label: str,
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyTapeCustomPart:
        ts = now_utc if now_utc is not None else int(time.time())
        clean_label = label.strip()
        with self.session() as sess, sess.begin():
            row = sess.execute(
                select(BodyTapeCustomPart).where(
                    BodyTapeCustomPart.user_id == user_id,
                    BodyTapeCustomPart.slot_key == slot_key,
                )
            ).scalar_one_or_none()
            if row is None:
                row = BodyTapeCustomPart(
                    client_uuid=client_uuid or str(uuid.uuid4()),
                    user_id=user_id,
                    slot_key=slot_key,
                    label=clean_label,
                    created_utc=ts,
                    updated_utc=ts,
                    deleted_utc=None,
                )
                sess.add(row)
            else:
                row.label = clean_label
                row.deleted_utc = None
                row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def delete_custom_tape_part(
        self, *, user_id: int, slot_key: str, now_utc: int | None = None
    ) -> bool:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.execute(
                select(BodyTapeCustomPart).where(
                    BodyTapeCustomPart.user_id == user_id,
                    BodyTapeCustomPart.slot_key == slot_key,
                    BodyTapeCustomPart.deleted_utc.is_(None),
                )
            ).scalar_one_or_none()
            if row is None:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            return True

    def upsert_tape_preset(
        self,
        *,
        user_id: int,
        name: str,
        part_keys: list[str],
        sort_order: int = 0,
        preset_id: int | None = None,
        client_uuid: str | None = None,
        now_utc: int | None = None,
    ) -> BodyTapePreset:
        ts = now_utc if now_utc is not None else int(time.time())
        encoded = json.dumps(part_keys)
        with self.session() as sess, sess.begin():
            row: BodyTapePreset | None = None
            if preset_id is not None:
                row = sess.get(BodyTapePreset, preset_id)
                if row is not None and row.user_id != user_id:
                    row = None
            elif client_uuid is not None:
                row = sess.execute(
                    select(BodyTapePreset).where(
                        BodyTapePreset.user_id == user_id,
                        BodyTapePreset.client_uuid == client_uuid,
                    )
                ).scalar_one_or_none()
            if row is None:
                row = BodyTapePreset(
                    client_uuid=client_uuid or str(uuid.uuid4()),
                    user_id=user_id,
                    name=name.strip(),
                    part_keys_json=encoded,
                    sort_order=sort_order,
                    created_utc=ts,
                    updated_utc=ts,
                    deleted_utc=None,
                )
                sess.add(row)
            else:
                row.name = name.strip()
                row.part_keys_json = encoded
                row.sort_order = sort_order
                row.deleted_utc = None
                row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def delete_tape_preset(
        self, preset_id: int, *, user_id: int | None = None, now_utc: int | None = None
    ) -> bool:
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(BodyTapePreset, preset_id)
            if row is None or row.deleted_utc is not None:
                return False
            if user_id is not None and row.user_id != user_id:
                return False
            row.deleted_utc = ts
            row.updated_utc = ts
            return True

    # ------------------------------------------------------------------
    # Pandas Query & Export Helpers
    # ------------------------------------------------------------------

    def read_table_df(
        self,
        table_name: str,
        user_id: int | None = None,
        device_mac: str | None = None,
        date_from: str | None = None,
        date_to: str | None = None,
    ) -> pd.DataFrame:
        if table_name not in EXPORTABLE_TABLES:
            raise ValueError(f"Unknown table '{table_name}'. Valid: {sorted(EXPORTABLE_TABLES)}")
        model = EXPORTABLE_TABLES[table_name]
        stmt = select(model)
        if user_id is not None and hasattr(model, "user_id"):
            stmt = stmt.where(model.user_id == user_id)
        if device_mac:
            mac = normalize_mac(device_mac)
            if hasattr(model, "source_device_mac"):
                stmt = stmt.where(model.source_device_mac == mac)
            elif hasattr(model, "device_mac"):
                stmt = stmt.where(model.device_mac == mac)
        if date_from and hasattr(model, "local_date"):
            stmt = stmt.where(model.local_date >= date_from)
        if date_to and hasattr(model, "local_date"):
            stmt = stmt.where(model.local_date <= date_to)
        with self.engine.connect() as conn:
            return pd.read_sql_query(stmt, conn)

    # ------------------------------------------------------------------
    # BLE Smart Scales
    # ------------------------------------------------------------------

    def register_scale_device(
        self,
        device_mac: str,
        *,
        name: str | None = None,
        driver_id: str = "omron_krd703t_wlp",
        os_ble_address: str | None = None,
        firmware_rev: str | None = None,
        hardware_rev: str | None = None,
        now_utc: int | None = None,
    ) -> Device:
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(device_mac)
        with self.session() as sess, sess.begin():
            dev = sess.get(Device, mac)
            if dev is None:
                dev = Device(
                    device_mac=mac,
                    name=name,
                    device_type="ble_scale",
                    driver_id=driver_id,
                    os_ble_address=os_ble_address,
                    firmware_rev=firmware_rev,
                    hardware_rev=hardware_rev,
                    is_archived=0,
                    first_seen_utc=ts,
                    last_seen_utc=ts,
                )
                sess.add(dev)
            else:
                dev.device_type = "ble_scale"
                dev.driver_id = driver_id
                if name is not None:
                    dev.name = name
                if os_ble_address is not None:
                    dev.os_ble_address = os_ble_address
                if firmware_rev is not None:
                    dev.firmware_rev = firmware_rev
                if hardware_rev is not None:
                    dev.hardware_rev = hardware_rev
                dev.is_archived = 0
                dev.last_seen_utc = ts
            if sess.get(ScaleSyncSetting, mac) is None:
                sess.add(ScaleSyncSetting(device_mac=mac, updated_utc=ts))
            sess.flush()
            sess.refresh(dev)
            return dev

    def list_scale_devices(self, *, include_archived: bool = False) -> list[Device]:
        with self.session() as sess:
            stmt = select(Device).where(Device.device_type == "ble_scale")
            if not include_archived:
                stmt = stmt.where(Device.is_archived == 0)
            return list(sess.scalars(stmt.order_by(Device.first_seen_utc.asc())).all())

    def get_scale_slot_mappings(self, device_mac: str) -> list[ScaleSlotMapping]:
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            stmt = (
                select(ScaleSlotMapping)
                .where(ScaleSlotMapping.device_mac == mac)
                .order_by(ScaleSlotMapping.slot_index.asc())
            )
            return list(sess.scalars(stmt).all())

    def upsert_scale_slot_mapping(
        self,
        device_mac: str,
        slot_index: int,
        *,
        user_id: int | None,
        ignore_before_utc: int | None | object = _UNSET,
        now_utc: int | None = None,
    ) -> ScaleSlotMapping:
        if not (1 <= slot_index <= 4):
            raise ValueError(f"slot_index must be 1..4, got {slot_index}")
        mac = normalize_mac(device_mac)
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(ScaleSlotMapping, (mac, slot_index))
            if row is None:
                row = ScaleSlotMapping(
                    device_mac=mac,
                    slot_index=slot_index,
                    user_id=user_id,
                    ignore_before_utc=(
                        ignore_before_utc if isinstance(ignore_before_utc, int) else None
                    ),
                    updated_utc=ts,
                )
                sess.add(row)
            else:
                if row.user_id != user_id:
                    row.profile_synced_hash = None
                    row.profile_synced_utc = None
                row.user_id = user_id
                if ignore_before_utc is not _UNSET:
                    row.ignore_before_utc = (
                        ignore_before_utc if isinstance(ignore_before_utc, int) else None
                    )
                row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def mark_scale_slot_profile_synced(
        self,
        device_mac: str,
        slot_index: int,
        profile_hash: str,
        *,
        synced_utc: int | None = None,
    ) -> ScaleSlotMapping | None:
        mac = normalize_mac(device_mac)
        ts = synced_utc if synced_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(ScaleSlotMapping, (mac, slot_index))
            if row is None:
                return None
            row.profile_synced_hash = profile_hash
            row.profile_synced_utc = ts
            row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def get_scale_sync_settings(self, device_mac: str) -> ScaleSyncSetting:
        mac = normalize_mac(device_mac)
        ts = int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(ScaleSyncSetting, mac)
            if row is None:
                row = ScaleSyncSetting(device_mac=mac, updated_utc=ts)
                sess.add(row)
                sess.flush()
                sess.refresh(row)
            return row

    def update_scale_sync_settings(
        self,
        device_mac: str,
        *,
        sync_interval_minutes: int | object = _UNSET,
        post_data_cooldown_minutes: int | object = _UNSET,
        max_daily_attempts: int | object = _UNSET,
        attempts_today_date: str | None | object = _UNSET,
        attempts_today_count: int | object = _UNSET,
        last_attempt_utc: int | None | object = _UNSET,
        last_new_data_utc: int | None | object = _UNSET,
        cooldown_until_utc: int | None | object = _UNSET,
        now_utc: int | None = None,
    ) -> ScaleSyncSetting:
        mac = normalize_mac(device_mac)
        ts = now_utc if now_utc is not None else int(time.time())
        with self.session() as sess, sess.begin():
            row = sess.get(ScaleSyncSetting, mac)
            if row is None:
                row = ScaleSyncSetting(device_mac=mac, updated_utc=ts)
                sess.add(row)
            if sync_interval_minutes is not _UNSET and isinstance(sync_interval_minutes, int):
                row.sync_interval_minutes = sync_interval_minutes
            if post_data_cooldown_minutes is not _UNSET and isinstance(
                post_data_cooldown_minutes, int
            ):
                row.post_data_cooldown_minutes = post_data_cooldown_minutes
            if max_daily_attempts is not _UNSET and isinstance(max_daily_attempts, int):
                row.max_daily_attempts = max_daily_attempts
            if attempts_today_date is not _UNSET:
                row.attempts_today_date = attempts_today_date  # type: ignore[assignment]
            if attempts_today_count is not _UNSET and isinstance(attempts_today_count, int):
                row.attempts_today_count = attempts_today_count
            if last_attempt_utc is not _UNSET:
                row.last_attempt_utc = last_attempt_utc  # type: ignore[assignment]
            if last_new_data_utc is not _UNSET:
                row.last_new_data_utc = last_new_data_utc  # type: ignore[assignment]
            if cooldown_until_utc is not _UNSET:
                row.cooldown_until_utc = cooldown_until_utc  # type: ignore[assignment]
            row.updated_utc = ts
            sess.flush()
            sess.refresh(row)
            return row

    def ingest_scale_sync_result(
        self,
        result: ScaleSyncResult,
        *,
        now_utc: int | None = None,
    ) -> dict[str, int]:
        ts = now_utc if now_utc is not None else int(time.time())
        mac = normalize_mac(result.device_mac)
        stats = {
            "inserted": 0,
            "skipped_unmapped": 0,
            "skipped_watermark": 0,
            "skipped_duplicate": 0,
        }
        with self.session() as sess, sess.begin():
            dev = sess.get(Device, mac)
            if dev is None:
                dev = Device(
                    device_mac=mac,
                    name=result.device_info.model_number or "Omron Smart Scale",
                    device_type="ble_scale",
                    driver_id=result.driver_id,
                    firmware_rev=result.device_info.firmware_revision,
                    hardware_rev=result.device_info.hardware_revision,
                    is_archived=0,
                    first_seen_utc=ts,
                    last_seen_utc=ts,
                )
                sess.add(dev)
            else:
                dev.device_type = "ble_scale"
                dev.driver_id = result.driver_id
                dev.last_seen_utc = ts
                if result.device_info.firmware_revision:
                    dev.firmware_rev = result.device_info.firmware_revision
                if result.device_info.hardware_revision:
                    dev.hardware_rev = result.device_info.hardware_revision

            if result.battery_pct is not None:
                existing_bat = sess.get(BatteryReading, (mac, ts))
                if existing_bat is None:
                    sess.add(
                        BatteryReading(
                            device_mac=mac,
                            recorded_ts_utc=ts,
                            level_pct=result.battery_pct,
                            is_charging=0,
                            source="ble_scale",
                        )
                    )

            mappings = {
                m.slot_index: m
                for m in sess.scalars(
                    select(ScaleSlotMapping).where(ScaleSlotMapping.device_mac == mac)
                ).all()
            }
            user_cache: dict[int, User] = {}

            for rec in result.records:
                mapping = mappings.get(rec.slot_index)
                if mapping is None or mapping.user_id is None:
                    stats["skipped_unmapped"] += 1
                    continue
                if (
                    mapping.ignore_before_utc is not None
                    and rec.measured_ts_utc < mapping.ignore_before_utc
                ):
                    stats["skipped_watermark"] += 1
                    continue

                uid = mapping.user_id
                existing = sess.scalar(
                    select(BodyWeightLog).where(
                        BodyWeightLog.user_id == uid,
                        BodyWeightLog.source_device_mac == mac,
                        BodyWeightLog.measured_ts_utc == rec.measured_ts_utc,
                        BodyWeightLog.deleted_utc.is_(None),
                    )
                )
                if existing is not None:
                    detail = sess.get(BodyCompositionDetail, existing.log_id)
                    if detail is not None:
                        changed = False
                        for field_name in (
                            "subcutaneous_fat_pct",
                            "skeletal_muscle_arms_pct",
                            "skeletal_muscle_trunk_pct",
                            "skeletal_muscle_legs_pct",
                            "subcutaneous_fat_arms_pct",
                            "subcutaneous_fat_trunk_pct",
                            "subcutaneous_fat_legs_pct",
                        ):
                            new_val = getattr(rec, field_name)
                            if getattr(detail, field_name) is None and new_val is not None:
                                setattr(detail, field_name, new_val)
                                changed = True
                        if detail.ratings_json is None:
                            new_ratings = _build_scale_ratings_json(rec)
                            if new_ratings is not None:
                                detail.ratings_json = new_ratings
                                changed = True
                        if changed:
                            existing.updated_utc = ts
                    stats["skipped_duplicate"] += 1
                    continue

                user = user_cache.get(uid)
                if user is None:
                    loaded = sess.get(User, uid)
                    if loaded is None:
                        stats["skipped_unmapped"] += 1
                        continue
                    user = loaded
                    user_cache[uid] = user

                try:
                    tz = ZoneInfo(user.timezone or "UTC")
                except Exception:
                    tz = ZoneInfo("UTC")
                local_date = (
                    datetime.datetime.fromtimestamp(rec.measured_ts_utc, tz=datetime.UTC)
                    .astimezone(tz)
                    .date()
                    .isoformat()
                )

                log = BodyWeightLog(
                    user_id=uid,
                    client_uuid=str(uuid.uuid4()),
                    local_date=local_date,
                    measured_ts_utc=rec.measured_ts_utc,
                    weight_kg=round(float(rec.weight_kg), 3),
                    bmi=round(float(rec.bmi), 1) if rec.bmi is not None else None,
                    body_fat_pct=(
                        round(float(rec.body_fat_pct), 2) if rec.body_fat_pct is not None else None
                    ),
                    source="ble_scale",
                    source_device_mac=mac,
                    scale_slot_index=rec.slot_index,
                    notes="",
                    created_utc=ts,
                    updated_utc=ts,
                    deleted_utc=None,
                )
                sess.add(log)
                sess.flush()
                sess.add(
                    BodyCompositionDetail(
                        log_id=log.log_id,
                        skeletal_muscle_pct=rec.skeletal_muscle_pct,
                        visceral_fat_level=rec.visceral_fat_level,
                        bmr_kcal=rec.bmr_kcal,
                        body_age_years=rec.body_age_years,
                        subcutaneous_fat_pct=rec.subcutaneous_fat_pct,
                        skeletal_muscle_arms_pct=rec.skeletal_muscle_arms_pct,
                        skeletal_muscle_trunk_pct=rec.skeletal_muscle_trunk_pct,
                        skeletal_muscle_legs_pct=rec.skeletal_muscle_legs_pct,
                        subcutaneous_fat_arms_pct=rec.subcutaneous_fat_arms_pct,
                        subcutaneous_fat_trunk_pct=rec.subcutaneous_fat_trunk_pct,
                        subcutaneous_fat_legs_pct=rec.subcutaneous_fat_legs_pct,
                        ratings_json=_build_scale_ratings_json(rec),
                        raw_payload_hex=rec.raw_payload_hex,
                    )
                )
                stats["inserted"] += 1
        return stats

    def backfill_omron_segmental_details(self, now_utc: int | None = None) -> int:
        """Backfill subcutaneous fat and segmental metrics from saved 48-byte Omron payloads.

        Returns the number of ``BodyCompositionDetail`` rows updated.
        """
        from core.ble.scales.omron_wlp import WLP_RECORD_SIZE_703T, decode_record_703t

        ts = int(now_utc if now_utc is not None else time.time())
        updated = 0
        segmental_fields = (
            "subcutaneous_fat_pct",
            "skeletal_muscle_arms_pct",
            "skeletal_muscle_trunk_pct",
            "skeletal_muscle_legs_pct",
            "subcutaneous_fat_arms_pct",
            "subcutaneous_fat_trunk_pct",
            "subcutaneous_fat_legs_pct",
        )
        with self.session() as sess, sess.begin():
            rows = sess.scalars(
                select(BodyCompositionDetail).where(
                    BodyCompositionDetail.raw_payload_hex.is_not(None)
                )
            ).all()
            for detail in rows:
                hex_str = (detail.raw_payload_hex or "").strip()
                if len(hex_str) < WLP_RECORD_SIZE_703T * 2:
                    continue
                if (
                    all(getattr(detail, f) is not None for f in segmental_fields)
                    and detail.ratings_json is not None
                ):
                    continue
                try:
                    raw = bytes.fromhex(hex_str)
                except ValueError:
                    continue
                decoded = decode_record_703t(raw, slot_index=1)
                if decoded is None:
                    continue
                changed = False
                for field_name in segmental_fields:
                    new_val = getattr(decoded, field_name)
                    if getattr(detail, field_name) is None and new_val is not None:
                        setattr(detail, field_name, new_val)
                        changed = True
                if detail.ratings_json is None:
                    new_ratings = _build_scale_ratings_json(decoded)
                    if new_ratings is not None:
                        detail.ratings_json = new_ratings
                        changed = True
                if changed:
                    log = sess.get(BodyWeightLog, detail.log_id)
                    if log is not None:
                        log.updated_utc = ts
                    updated += 1
        return updated

    # ------------------------------------------------------------------
    # High-Resolution & New-Biometric Wearable Tables (Epic 25)
    # ------------------------------------------------------------------

    def upsert_heart_rate_1m(
        self,
        records: Iterable[HeartRate1mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], HeartRate1mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.minute_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, minute_idx = key
                row = sess.get(HeartRate1m, key)
                if row is None:
                    sess.add(
                        HeartRate1m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            minute_index=minute_idx,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            avg_bpm=r.avg_bpm,
                            min_bpm=r.min_bpm,
                            max_bpm=r.max_bpm,
                            sample_count=r.sample_count,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif (
                    row.avg_bpm != r.avg_bpm
                    or row.min_bpm != r.min_bpm
                    or row.max_bpm != r.max_bpm
                    or row.sample_count != r.sample_count
                ):
                    row.avg_bpm = r.avg_bpm
                    row.min_bpm = r.min_bpm
                    row.max_bpm = r.max_bpm
                    row.sample_count = r.sample_count
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="hr_1m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_heart_rate_1s_blocks(
        self,
        records: Iterable[HeartRate1sBlockDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], HeartRate1sBlockDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.slot_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, slot = key
                row = sess.get(HeartRate1sBlock, key)
                if row is None:
                    sess.add(
                        HeartRate1sBlock(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            slot_index=slot,
                            start_ts_utc=r.start_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            sample_count=r.sample_count,
                            bpm_blob=r.bpm_blob,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif (
                    row.bpm_blob != r.bpm_blob
                    or row.sample_count != r.sample_count
                    or row.start_ts_utc != r.start_ts_utc
                ):
                    row.start_ts_utc = r.start_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.sample_count = r.sample_count
                    row.bpm_blob = r.bpm_blob
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="hr_1s_blocks",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_activity_1m(
        self,
        records: Iterable[Activity1mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], Activity1mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.minute_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, minute_idx = key
                row = sess.get(Activity1m, key)
                if row is None:
                    sess.add(
                        Activity1m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            minute_index=minute_idx,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            steps=r.steps,
                            intensity=r.intensity,
                            category_raw=r.category_raw,
                            wear_state=r.wear_state,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif (
                    row.steps != r.steps
                    or row.intensity != r.intensity
                    or row.category_raw != r.category_raw
                    or row.wear_state != r.wear_state
                ):
                    row.steps = r.steps
                    row.intensity = r.intensity
                    row.category_raw = r.category_raw
                    row.wear_state = r.wear_state
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="activity_1m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_spo2_readings(
        self,
        records: Iterable[SpO2ReadingDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, int], SpO2ReadingDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.measured_ts_utc)] = r

            for key, r in deduped.items():
                uid, mac, ts_utc = key
                row = sess.get(SpO2Reading, key)
                if row is None:
                    sess.add(
                        SpO2Reading(
                            user_id=uid,
                            source_device_mac=mac,
                            measured_ts_utc=ts_utc,
                            local_date=r.local_date,
                            tz_offset_min=r.tz_offset_min,
                            spo2_pct=r.spo2_pct,
                            source=r.source,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.spo2_pct != r.spo2_pct or row.source != r.source:
                    row.spo2_pct = r.spo2_pct
                    row.source = r.source
                    row.local_date = r.local_date
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="spo2_readings",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_stress_1m(
        self,
        records: Iterable[Stress1mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], Stress1mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.minute_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, minute_idx = key
                row = sess.get(Stress1m, key)
                if row is None:
                    sess.add(
                        Stress1m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            minute_index=minute_idx,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            stress_value=r.stress_value,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif row.stress_value != r.stress_value:
                    row.stress_value = r.stress_value
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="stress_1m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_skin_temperature_1m(
        self,
        records: Iterable[SkinTemperature1mDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, str, int], SkinTemperature1mDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.local_date, r.minute_index)] = r

            for key, r in deduped.items():
                uid, mac, ldate, minute_idx = key
                row = sess.get(SkinTemperature1m, key)
                if row is None:
                    sess.add(
                        SkinTemperature1m(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            minute_index=minute_idx,
                            bucket_ts_utc=r.bucket_ts_utc,
                            tz_offset_min=r.tz_offset_min,
                            temp_c=r.temp_c,
                            flags=r.flags,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif abs(row.temp_c - r.temp_c) > 1e-4 or row.flags != r.flags:
                    row.temp_c = r.temp_c
                    row.flags = r.flags
                    row.bucket_ts_utc = r.bucket_ts_utc
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="skin_temperature_1m",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_sleep_respiratory_rate(
        self,
        records: Iterable[SleepRespiratoryRateDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            deduped: dict[tuple[int, str, int], SleepRespiratoryRateDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                deduped[(uid_cache[mac], mac, r.measured_ts_utc)] = r

            for key, r in deduped.items():
                uid, mac, ts_utc = key
                is_ev = 1 if r.is_event else 0
                row = sess.get(SleepRespiratoryRate, key)
                if row is None:
                    sess.add(
                        SleepRespiratoryRate(
                            user_id=uid,
                            source_device_mac=mac,
                            measured_ts_utc=ts_utc,
                            local_date=r.local_date,
                            tz_offset_min=r.tz_offset_min,
                            breaths_per_min=r.breaths_per_min,
                            is_event=is_ev,
                            snr=r.snr,
                            first_sync_run_id=run_id,
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                elif (
                    abs(row.breaths_per_min - r.breaths_per_min) > 1e-4
                    or row.is_event != is_ev
                    or row.snr != r.snr
                ):
                    row.breaths_per_min = r.breaths_per_min
                    row.is_event = is_ev
                    row.snr = r.snr
                    row.local_date = r.local_date
                    row.tz_offset_min = r.tz_offset_min
                    row.last_sync_run_id = run_id
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="sleep_respiratory_rate",
                fetched_raw=fetched_raw,
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_daily_readiness_metrics(
        self,
        records: Iterable[DailyReadinessMetricDTO],
        fetched_raw: int,
        skipped_invalid: int,
        user_id: int | None = None,
        run_id: int | None = None,
        payload_sha256: str | None = None,
    ) -> WriteStats:
        """Merge non-null daily readiness metrics by (user_id, source_device_mac, local_date)."""
        rec_list = list(records)
        inserted = updated = unchanged = 0
        merge_fields = (
            "resting_hr_bpm",
            "max_exercise_hr_bpm",
            "pai_score",
            "biocharge_score",
            "overnight_hrv_rmssd",
            "overnight_hrv_sdnn",
            "osa_odi",
            "osa_score",
            "afib_event_count",
            "avg_skin_temp_c",
            "skin_temp_delta_c",
        )
        with self.session() as sess, sess.begin():
            uid_cache: dict[str, int] = {}
            merged: dict[tuple[int, str, str], dict[str, Any]] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                if mac not in uid_cache:
                    uid_cache[mac] = self._resolve_user_id_in_session(sess, mac, user_id)
                key = (uid_cache[mac], mac, r.local_date)
                entry = merged.setdefault(key, {"updated_utc": r.updated_utc})
                entry["updated_utc"] = max(int(entry["updated_utc"]), r.updated_utc)
                for field in merge_fields:
                    val = getattr(r, field)
                    if val is not None:
                        entry[field] = val

            for key, fields in merged.items():
                uid, mac, ldate = key
                row = sess.get(DailyReadinessMetric, key)
                if row is None:
                    sess.add(
                        DailyReadinessMetric(
                            user_id=uid,
                            source_device_mac=mac,
                            local_date=ldate,
                            resting_hr_bpm=fields.get("resting_hr_bpm"),
                            max_exercise_hr_bpm=fields.get("max_exercise_hr_bpm"),
                            pai_score=fields.get("pai_score"),
                            biocharge_score=fields.get("biocharge_score"),
                            overnight_hrv_rmssd=fields.get("overnight_hrv_rmssd"),
                            overnight_hrv_sdnn=fields.get("overnight_hrv_sdnn"),
                            osa_odi=fields.get("osa_odi"),
                            osa_score=fields.get("osa_score"),
                            afib_event_count=int(fields.get("afib_event_count", 0)),
                            avg_skin_temp_c=fields.get("avg_skin_temp_c"),
                            skin_temp_delta_c=fields.get("skin_temp_delta_c"),
                            updated_utc=int(fields["updated_utc"]),
                            last_sync_run_id=run_id,
                        )
                    )
                    inserted += 1
                else:
                    changed = False
                    for field in merge_fields:
                        if field not in fields:
                            continue
                        new_val = fields[field]
                        old_val = getattr(row, field)
                        if isinstance(new_val, float) and isinstance(old_val, float):
                            if abs(new_val - old_val) > 1e-4:
                                setattr(row, field, new_val)
                                changed = True
                        elif old_val != new_val:
                            setattr(row, field, new_val)
                            changed = True
                    if changed:
                        row.updated_utc = max(row.updated_utc, int(fields["updated_utc"]))
                        row.last_sync_run_id = run_id
                        updated += 1
                    else:
                        unchanged += 1
            stats = WriteStats(
                domain="daily_readiness",
                fetched_raw=fetched_raw,
                valid_records=len(merged),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
                payload_sha256=payload_sha256,
            )
            if run_id is not None:
                self._write_domain_log_in_session(sess, run_id, stats)
        return stats

    def upsert_device_alarms(
        self,
        records: Iterable[DeviceAlarmDTO],
        fetched_raw: int | None = None,
        skipped_invalid: int = 0,
    ) -> WriteStats:
        rec_list = list(records)
        inserted = updated = unchanged = 0
        with self.session() as sess, sess.begin():
            deduped: dict[tuple[str, int], DeviceAlarmDTO] = {}
            for r in rec_list:
                mac = normalize_mac(r.device_mac)
                deduped[(mac, r.alarm_slot)] = r

            for key, r in deduped.items():
                mac, slot = key
                en = 1 if r.enabled else 0
                sn = 1 if r.snooze else 0
                row = sess.get(DeviceAlarm, key)
                if row is None:
                    sess.add(
                        DeviceAlarm(
                            device_mac=mac,
                            alarm_slot=slot,
                            hour=r.hour,
                            minute=r.minute,
                            repeat_mask=r.repeat_mask,
                            enabled=en,
                            snooze=sn,
                            title=r.title,
                            desired_state_json=r.desired_state_json,
                            applied_utc=r.applied_utc,
                            updated_utc=r.updated_utc,
                            deleted_utc=r.deleted_utc,
                        )
                    )
                    inserted += 1
                elif (
                    row.hour != r.hour
                    or row.minute != r.minute
                    or row.repeat_mask != r.repeat_mask
                    or row.enabled != en
                    or row.snooze != sn
                    or row.title != r.title
                    or row.desired_state_json != r.desired_state_json
                    or row.applied_utc != r.applied_utc
                    or row.deleted_utc != r.deleted_utc
                ):
                    row.hour = r.hour
                    row.minute = r.minute
                    row.repeat_mask = r.repeat_mask
                    row.enabled = en
                    row.snooze = sn
                    row.title = r.title
                    row.desired_state_json = r.desired_state_json
                    row.applied_utc = r.applied_utc
                    row.updated_utc = r.updated_utc
                    row.deleted_utc = r.deleted_utc
                    updated += 1
                else:
                    unchanged += 1
            stats = WriteStats(
                domain="device_alarms",
                fetched_raw=fetched_raw if fetched_raw is not None else len(rec_list),
                valid_records=len(deduped),
                skipped_invalid=skipped_invalid,
                inserted=inserted,
                updated=updated,
                unchanged=unchanged,
            )
        return stats

    def get_device_alarms(
        self,
        device_mac: str,
        *,
        include_deleted: bool = False,
    ) -> list[DeviceAlarm]:
        mac = normalize_mac(device_mac)
        with self.session() as sess:
            stmt = select(DeviceAlarm).where(DeviceAlarm.device_mac == mac)
            if not include_deleted:
                stmt = stmt.where(DeviceAlarm.deleted_utc.is_(None))
            return list(sess.scalars(stmt.order_by(DeviceAlarm.alarm_slot.asc())).all())

    def upsert_auto_workout_session(
        self,
        *,
        user_id: int,
        device_mac: str,
        local_date: str,
        tz_offset_min: int,
        workout_type: str,
        workout_subtype: str,
        title: str,
        start_ts_utc: int,
        end_ts_utc: int,
        active_duration_sec: int,
        calories_burned: float | None = None,
        distance_m: int | None = None,
        avg_speed_kmh: float | None = None,
        avg_hr_bpm: int | None = None,
        max_hr_bpm: int | None = None,
        min_hr_bpm: int | None = None,
        notes: str = "",
        hr_samples: list[tuple[int, int]] | None = None,
        now_utc: int | None = None,
    ) -> tuple[int | None, str]:
        """Insert a wearable auto-detected workout session if no overlapping session exists.

        Returns ``(session_id, status)`` where status is ``"inserted"``, ``"unchanged"``,
        or ``"skipped_overlap"``.
        """
        mac = normalize_mac(device_mac)
        ts = int(now_utc if now_utc is not None else time.time())
        end_ts = max(end_ts_utc, start_ts_utc + max(active_duration_sec, 0))
        with self.session() as sess, sess.begin():
            # Check for existing overlapping non-deleted sessions for this user
            existing_rows = list(
                sess.scalars(
                    select(WorkoutSession).where(
                        WorkoutSession.user_id == user_id,
                        WorkoutSession.deleted_utc.is_(None),
                        WorkoutSession.start_ts_utc <= end_ts,
                    )
                ).all()
            )
            for row in existing_rows:
                row_end = (
                    row.end_ts_utc
                    if row.end_ts_utc is not None
                    else row.start_ts_utc + max(row.active_duration_sec, 60)
                )
                # Exact duplicate from same wearable
                if row.source_device_mac == mac and abs(row.start_ts_utc - start_ts_utc) <= 60:
                    if hr_samples:
                        for sample_ts, bpm in hr_samples:
                            if 30 <= bpm <= 240:
                                if sess.get(WorkoutHrSample, (row.session_id, sample_ts)) is None:
                                    sess.add(
                                        WorkoutHrSample(
                                            session_id=row.session_id,
                                            measured_ts_utc=sample_ts,
                                            bpm=bpm,
                                        )
                                    )
                    return row.session_id, "unchanged"
                # Overlap check (> 0 seconds overlap with any existing phone/watch workout)
                overlap_start = max(start_ts_utc, row.start_ts_utc)
                overlap_end = min(end_ts, row_end)
                if overlap_end > overlap_start:
                    return row.session_id, "skipped_overlap"

            session_row = WorkoutSession(
                user_id=user_id,
                client_uuid=str(uuid.uuid4()),
                source_device_mac=mac,
                local_date=local_date,
                tz_offset_min=tz_offset_min,
                workout_type=workout_type,
                workout_subtype=workout_subtype,
                title=title,
                start_ts_utc=start_ts_utc,
                end_ts_utc=end_ts,
                active_duration_sec=max(active_duration_sec, 0),
                calories_burned=calories_burned,
                calories_source="watch",
                distance_m=distance_m,
                avg_speed_kmh=avg_speed_kmh,
                avg_hr_bpm=avg_hr_bpm,
                max_hr_bpm=max_hr_bpm,
                min_hr_bpm=min_hr_bpm,
                notes=notes,
                created_utc=ts,
                updated_utc=ts,
            )
            sess.add(session_row)
            sess.flush()
            if hr_samples:
                seen_ts: set[int] = set()
                for sample_ts, bpm in hr_samples:
                    if 30 <= bpm <= 240 and sample_ts not in seen_ts:
                        seen_ts.add(sample_ts)
                        sess.add(
                            WorkoutHrSample(
                                session_id=session_row.session_id,
                                measured_ts_utc=sample_ts,
                                bpm=bpm,
                            )
                        )
            return session_row.session_id, "inserted"

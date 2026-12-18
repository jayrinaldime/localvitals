"""Mock-transport tests for ScaleSyncScheduler, _ble_lock exclusion, rate limits, and MQTT."""

from __future__ import annotations

import asyncio
import datetime as dt
from pathlib import Path
from typing import Any

from core.ble.scales.base import (
    ScaleDeviceInfo,
    ScaleRecord,
    ScaleSecretStoreProtocol,
    ScaleSlotProfile,
    ScaleSyncResult,
)
from core.ble.scales.secret_store import ScaleSecretStore
from core.db.connection import build_app_write_engine
from core.db.repository import WatchRepository, compute_profile_sync_hash
from sync_server.config import SyncServerSettings
from sync_server.mqtt_bridge import build_scale_discovery_payloads
from sync_server.scale_syncer import ScaleSyncScheduler

DUMMY_SCALE_MAC = "AA:BB:CC:DD:EE:FF"


def _make_record(ts_utc: int, weight_kg: float = 72.4) -> ScaleRecord:
    return ScaleRecord(
        slot_index=1,
        measured_ts_utc=ts_utc,
        measured_at_iso=dt.datetime.fromtimestamp(ts_utc, tz=dt.UTC)
        .replace(tzinfo=None)
        .isoformat(sep=" "),
        weight_kg=weight_kg,
        bmi=23.2,
        body_fat_pct=18.5,
        skeletal_muscle_pct=38.0,
        visceral_fat_level=6.5,
        bmr_kcal=1640,
        body_age_years=31,
        raw_payload_hex="00" * 48,
    )


def _setup_repo(tmp_path: Path) -> tuple[WatchRepository, int, ScaleSecretStore]:
    db_path = tmp_path / "sync_scale.db"
    repo = WatchRepository(build_app_write_engine(f"sqlite:///{db_path}"))
    user = repo.create_user("Alice", "alice", timezone="UTC")
    repo.register_scale_device(DUMMY_SCALE_MAC, name="BLESmart_0001")
    repo.upsert_scale_slot_mapping(DUMMY_SCALE_MAC, 1, user_id=user.user_id)
    store = ScaleSecretStore(tmp_path / "secrets")
    store.save_key(DUMMY_SCALE_MAC, b"\x11" * 16)
    return repo, user.user_id, store


def test_scale_sync_sequential_ble_lock_and_rate_limits(tmp_path: Path) -> None:
    async def _run() -> None:
        repo, _uid, store = _setup_repo(tmp_path)
        ble_lock = asyncio.Lock()
        active_ble = 0
        max_concurrent_ble = 0
        mqtt_events: list[tuple[str, int | None, dict[str, dict[str, Any]]]] = []

        t0 = 1_765_000_000
        records_queue: list[list[ScaleRecord]] = [
            [_make_record(t0 - 120, 72.4)],
            [],
            [_make_record(t0 + 15000, 72.1)],
        ]

        async def mock_connect_and_sync(
            driver: Any,
            secret_store: ScaleSecretStoreProtocol,
            device_mac: str,
            slots: list[int] | None,
            timezone_name: str,
        ) -> ScaleSyncResult:
            nonlocal active_ble, max_concurrent_ble
            active_ble += 1
            max_concurrent_ble = max(max_concurrent_ble, active_ble)
            await asyncio.sleep(0.03)
            active_ble -= 1
            recs = records_queue.pop(0) if records_queue else []
            return ScaleSyncResult(
                device_mac=device_mac,
                driver_id=driver.driver_id,
                records=recs,
                battery_pct=91,
                device_info=ScaleDeviceInfo(model_number="KRD-703T"),
            )

        scheduler = ScaleSyncScheduler(
            repo=repo,
            ble_lock=ble_lock,
            secret_store=store,
            connect_and_sync_fn=mock_connect_and_sync,
            mqtt_publisher=lambda mac, bat, profs: mqtt_events.append((mac, bat, profs)),
        )

        # Simulate watch sync holding _ble_lock concurrently with force scale sync
        async def fake_watch_sync() -> None:
            nonlocal active_ble, max_concurrent_ble
            async with ble_lock:
                active_ble += 1
                max_concurrent_ble = max(max_concurrent_ble, active_ble)
                await asyncio.sleep(0.05)
                active_ble -= 1

        _, outcome1 = await asyncio.gather(
            fake_watch_sync(),
            scheduler.trigger_scale_sync(DUMMY_SCALE_MAC, force=False, now_utc=t0),
        )
        assert max_concurrent_ble == 1
        assert outcome1.attempted is True
        assert outcome1.new_records == 1
        assert outcome1.battery_pct == 91
        assert len(mqtt_events) == 1
        assert mqtt_events[0][1] == 91
        assert "alice" in mqtt_events[0][2]
        assert mqtt_events[0][2]["alice"]["weight"] == 72.4

        # 10 min later -> blocked by post-data 4h cooldown
        outcome_cool = await scheduler.trigger_scale_sync(
            DUMMY_SCALE_MAC, force=False, now_utc=t0 + 600
        )
        assert outcome_cool.attempted is False
        assert outcome_cool.skipped_reason == "post_data_cooldown"

        # Force override bypasses cooldown
        outcome_force = await scheduler.trigger_scale_sync(
            DUMMY_SCALE_MAC, force=True, now_utc=t0 + 600
        )
        assert outcome_force.attempted is True
        assert outcome_force.new_records == 0

        # Clear cooldown, test 30m interval gating
        repo.update_scale_sync_settings(DUMMY_SCALE_MAC, cooldown_until_utc=None)
        outcome_int = await scheduler.trigger_scale_sync(
            DUMMY_SCALE_MAC, force=False, now_utc=t0 + 600 + 300
        )
        assert outcome_int.attempted is False
        assert outcome_int.skipped_reason == "interval_not_elapsed"

        # Test daily attempt cap
        repo.update_scale_sync_settings(
            DUMMY_SCALE_MAC,
            attempts_today_date=dt.datetime.fromtimestamp(t0, tz=dt.UTC).date().isoformat(),
            attempts_today_count=8,
            max_daily_attempts=8,
            last_attempt_utc=t0,
        )
        outcome_cap = await scheduler.trigger_scale_sync(
            DUMMY_SCALE_MAC, force=False, now_utc=t0 + 3600
        )
        assert outcome_cap.attempted is False
        assert outcome_cap.skipped_reason == "max_daily_attempts"

        # Next UTC day resets attempt counter and ingests new record
        next_day = t0 + 86400
        outcome_next = await scheduler.trigger_scale_sync(
            DUMMY_SCALE_MAC, force=False, now_utc=next_day
        )
        assert outcome_next.attempted is True
        assert outcome_next.new_records == 1

    asyncio.run(_run())


def test_scale_mqtt_discovery_payloads() -> None:
    settings = SyncServerSettings()
    payloads = build_scale_discovery_payloads(
        settings, device_mac=DUMMY_SCALE_MAC, profile_slugs=["alice"]
    )
    topics = [t for t, _ in payloads]
    assert any(t.endswith("scale_aabbccddeeff_battery/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_weight/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_body_fat_pct/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_skeletal_muscle_pct/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_visceral_fat_level/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_bmr_kcal/config") for t in topics)
    assert any(t.endswith("scale_aabbccddeeff_alice_last_weigh_in/config") for t in topics)


def test_scale_sync_auto_pushes_dirty_profile_and_handles_failure(tmp_path: Path) -> None:
    async def _run() -> None:
        db_path = tmp_path / "sync_profile.db"
        repo = WatchRepository(build_app_write_engine(f"sqlite:///{db_path}"))
        user = repo.create_user(
            "Bob",
            "bob",
            timezone="UTC",
            birth_date="1990-04-10",
            sex="M",
            height_cm=178.0,
        )
        repo.register_scale_device(DUMMY_SCALE_MAC, name="BLESmart_0001")
        repo.upsert_scale_slot_mapping(DUMMY_SCALE_MAC, 1, user_id=user.user_id)
        store = ScaleSecretStore(tmp_path / "secrets")
        store.save_key(DUMMY_SCALE_MAC, b"\x11" * 16)

        t0 = 1_765_100_000
        pushed_profiles: list[ScaleSlotProfile] = []
        should_fail = True

        async def mock_sync(
            driver: Any,
            secret_store: ScaleSecretStoreProtocol,
            device_mac: str,
            slots: list[int] | None,
            timezone_name: str,
        ) -> ScaleSyncResult:
            return ScaleSyncResult(
                device_mac=device_mac,
                driver_id=driver.driver_id,
                records=[_make_record(t0 - 60, 74.0)],
                battery_pct=90,
                device_info=ScaleDeviceInfo(model_number="KRD-703T"),
            )

        async def mock_push(
            driver: Any,
            device_mac: str,
            profile: ScaleSlotProfile,
        ) -> None:
            if should_fail:
                raise RuntimeError("UCP timeout")
            pushed_profiles.append(profile)

        scheduler = ScaleSyncScheduler(
            repo=repo,
            ble_lock=asyncio.Lock(),
            secret_store=store,
            connect_and_sync_fn=mock_sync,
            push_profile_fn=mock_push,
        )

        # First attempt: push fails, but record ingestion still succeeds and slot stays dirty
        out1 = await scheduler.trigger_scale_sync(DUMMY_SCALE_MAC, force=True, now_utc=t0)
        assert out1.attempted is True
        assert out1.new_records == 1
        assert out1.profiles_pushed == 0
        m1 = repo.get_scale_slot_mappings(DUMMY_SCALE_MAC)[0]
        assert m1.profile_synced_hash is None

        # Second attempt: push succeeds and marks slot synced
        should_fail = False
        out2 = await scheduler.trigger_scale_sync(DUMMY_SCALE_MAC, force=True, now_utc=t0 + 60)
        assert out2.attempted is True
        assert out2.profiles_pushed == 1
        assert len(pushed_profiles) == 1
        assert pushed_profiles[0].birth_date == "1990-04-10"
        assert pushed_profiles[0].sex == "M"
        assert pushed_profiles[0].height_cm == 178.0
        m2 = repo.get_scale_slot_mappings(DUMMY_SCALE_MAC)[0]
        assert m2.profile_synced_hash == compute_profile_sync_hash("1990-04-10", "M", 178.0)
        assert m2.profile_synced_utc == t0 + 60

        # Third attempt: hash matches, so no redundant push occurs
        out3 = await scheduler.trigger_scale_sync(DUMMY_SCALE_MAC, force=True, now_utc=t0 + 120)
        assert out3.profiles_pushed == 0
        assert len(pushed_profiles) == 1

    asyncio.run(_run())

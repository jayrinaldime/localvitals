"""Unit & Virtual Digital Twin tests for Story 24.2 (ZeppHelioStrapDriver)."""

from __future__ import annotations

import asyncio
import datetime
import json
from pathlib import Path

import pytest
from sqlalchemy import select
from twins.helio_strap_twin import FIXTURES_DIR, HelioStrapVirtualTwin

from core.ble.wearables import WearableDriverRegistry
from core.ble.zepp import (
    DRIVER_ID_ZEPP_HELIO_STRAP,
    ChannelV2Client,
    ZeppCryptoError,
    ZeppHelioStrapDriver,
    build_ack_frame,
    build_auth_challenge_payload,
    build_channel_v2_packets,
    compute_b163_shared_secret,
    convert_sleep_0x48_to_sessions,
    derive_session_crypto,
    generate_b163_keypair,
    o4g_decrypt,
    o4g_encrypt,
    rollup_activity_0x01_to_activity_15m,
    rollup_activity_0x01_to_hr_5m,
    rollup_hrv_0x49_to_30m,
    rollup_spo2_0x25_to_hourly,
    rollup_stress_0x13_to_30m,
)
from core.ble.zepp.constants import (
    HEALTH_FID_ALLDAY_SPO2,
    HEALTH_FID_HR_FREQ,
    SETTINGS_FTYPE_BOOL,
    SETTINGS_FTYPE_ENUM,
)
from core.ble.zepp.controls import (
    build_settings_query_schema,
    build_settings_query_values,
    build_settings_write,
    build_vibrate_payload,
)
from core.ble.zepp.decoders import (
    decode_activity_0x01,
    decode_current_time_0x2a2b,
    decode_hrv_0x49,
    decode_hrv_sdnn_0x4e,
    decode_huami_battery_00000006,
    decode_realtime_activity_mod22,
    decode_sleep_0x48,
    decode_spo2_0x25,
    decode_std_battery_0x2a19,
    decode_stress_0x13,
    encode_current_time_0x2a2b,
)
from core.db.connection import build_engine
from core.db.models import (
    Activity15m,
    BatteryReading,
    DailyActivitySummary,
    Device,
    EnergyScore5m,
    HeartRate5m,
    HRV30m,
    SleepSegment,
    SleepSession,
    SpO2Hourly,
    Stress30m,
)
from core.db.repository import WatchRepository
from core.queries.merge import merge_hr_5m
from core.schemas import DeviceInfoDTO, HeartRate5mDTO

HELIO_MAC = "AA:BB:CC:DD:EE:01"
HK13_MAC = "AA:BB:CC:DD:EE:02"


def test_b163_ecdh_and_o4g_match_golden_vectors() -> None:
    fx = json.loads((FIXTURES_DIR / "channel_v2_and_crypto.json").read_text())

    auth_key = bytes.fromhex(fx["auth_key_hex"])
    client_priv = bytes.fromhex(fx["client_priv_hex"])
    strap_priv = bytes.fromhex(fx["strap_priv_hex"])

    _, client_pub = generate_b163_keypair(client_priv)
    _, strap_pub = generate_b163_keypair(strap_priv)
    assert client_pub.hex() == fx["client_pub_hex"]
    assert strap_pub.hex() == fx["strap_pub_hex"]

    shared_client = compute_b163_shared_secret(client_priv, strap_pub)
    shared_strap = compute_b163_shared_secret(strap_priv, client_pub)
    assert shared_client == shared_strap
    assert shared_client.hex() == fx["shared_secret_hex"]

    crypto = derive_session_crypto(shared_client, auth_key)
    assert crypto.r0 == fx["r0"]
    assert crypto.r1 == fx["r1"]
    assert crypto.session_key.hex() == fx["session_key_hex"]

    challenge = build_auth_challenge_payload(
        auth_key, crypto.session_key, bytes.fromhex(fx["random_16_hex"])
    )
    assert challenge.hex() == fx["challenge_cmd_hex"]

    o4g_fx = fx["o4g"]
    sess_id = o4g_fx["sess_id"]
    plaintext = bytes.fromhex(o4g_fx["plaintext_hex"])
    assert crypto.packet_key(sess_id).hex() == o4g_fx["packet_key_hex"]

    ct = o4g_encrypt(crypto, sess_id, plaintext)
    assert ct.hex() == o4g_fx["ciphertext_hex"]
    assert o4g_decrypt(crypto, sess_id, len(plaintext), ct) == plaintext

    # Tampered ciphertext must fail CRC32 check
    tampered = bytes([ct[0] ^ 0xFF]) + ct[1:]
    with pytest.raises(ZeppCryptoError, match="CRC32 mismatch"):
        o4g_decrypt(crypto, sess_id, len(plaintext), tampered)

    # Channel V2 single-frame wire format + ACK match golden fixture
    frames = build_channel_v2_packets(
        module_id=o4g_fx["module_id"],
        sess_id=sess_id,
        wire_payload=ct,
        orig_len=len(plaintext),
        encrypted=True,
        req_ack=True,
        mtu=244,
    )
    assert len(frames) == 1
    assert frames[0].hex() == o4g_fx["channel_v2_frame_hex"]
    assert build_ack_frame(sess_id, 0).hex() == o4g_fx["ack_frame_hex"]


def test_channel_v2_small_mtu_fragmentation() -> None:
    payload = bytes(range(60))
    pkts = build_channel_v2_packets(
        module_id=75,
        sess_id=7,
        wire_payload=payload,
        orig_len=len(payload),
        encrypted=False,
        req_ack=True,
        mtu=20,
    )
    assert len(pkts) > 1
    assert pkts[0][1] & 0x01  # FIRST
    assert not (pkts[0][1] & 0x02)  # not LAST
    assert pkts[-1][1] & 0x02  # LAST
    assert not (pkts[-1][1] & 0x01)  # not FIRST


def test_all_milestone1_decoders_and_control_builders_match_fixtures() -> None:
    gdsp_fx = json.loads((FIXTURES_DIR / "gdsp_streams.json").read_text())["streams"]
    ctrl_fx = json.loads((FIXTURES_DIR / "control_modules.json").read_text())

    # 0x01 activity
    act = decode_activity_0x01(
        bytes.fromhex(gdsp_fx["0x01"]["raw_hex"]), gdsp_fx["0x01"]["start_ts"]
    )
    assert len(act) == gdsp_fx["0x01"]["expected_count"]
    assert sum(r.steps for r in act) == gdsp_fx["0x01"]["expected_steps_sum"]
    assert [r.hr_bpm for r in act if r.hr_bpm is not None] == gdsp_fx["0x01"]["expected_valid_hr"]
    assert act[2].is_off_wrist is True

    # 0x13 stress
    stress = decode_stress_0x13(
        bytes.fromhex(gdsp_fx["0x13"]["raw_hex"]), gdsp_fx["0x13"]["start_ts"]
    )
    assert [r.stress_value for r in stress] == [28, 34]

    # 0x25 spo2
    spo2 = decode_spo2_0x25(bytes.fromhex(gdsp_fx["0x25"]["raw_hex"]))
    assert [(r.ts_utc, r.spo2_pct, r.is_auto) for r in spo2] == [
        (1768438800, 98, True),
        (1768439100, 97, True),
    ]

    # 0x48 sleep
    sleeps = decode_sleep_0x48(bytes.fromhex(gdsp_fx["0x48"]["raw_hex"]))
    assert len(sleeps) == 1
    s0 = sleeps[0]
    exp_s = gdsp_fx["0x48"]["expected"]
    assert s0.belong_time_utc == exp_s["belong_time"]
    assert s0.has_main_sleep == exp_s["has_main_sleep"]
    assert s0.sleep_score == exp_s["sleep_score"]
    assert len(s0.main_stages) == exp_s["main_stage_count"]
    assert len(s0.short_sleeps) == exp_s["short_sleep_count"]
    assert (s0.rem_min, s0.light_min, s0.deep_min, s0.wake_min) == (120, 210, 120, 0)

    # 0x49 HRV RMSSD & 0x4E HRV SDNN
    hrv = decode_hrv_0x49(bytes.fromhex(gdsp_fx["0x49"]["raw_hex"]))
    assert [(r.ts_utc, r.rmssd_ms) for r in hrv] == [(1768442400, 48), (1768446000, 52)]
    sdnn = decode_hrv_sdnn_0x4e(bytes.fromhex(gdsp_fx["0x4e"]["raw_hex"]))
    assert len(sdnn) == 1
    assert (sdnn[0].ts_utc, sdnn[0].tz_quarter_hours, sdnn[0].sdnn_ms) == (1768442400, 0, 64)

    # Mod 22 realtime activity
    rt = decode_realtime_activity_mod22(
        bytes.fromhex(ctrl_fx["mod_22_realtime_activity"]["resp_hex"])
    )
    assert rt is not None
    assert (rt.steps, rt.distance_m, rt.calories_kcal) == (4200, 3100, 210)

    # Battery decoders
    b_std = decode_std_battery_0x2a19(bytes([77]))
    assert b_std is not None and b_std.level_pct == 77 and b_std.is_charging is False
    huami_raw = bytearray(20)
    huami_raw[1] = 88
    huami_raw[2] = 1
    b_huami = decode_huami_battery_00000006(bytes(huami_raw))
    assert b_huami is not None and b_huami.level_pct == 88 and b_huami.is_charging is True

    # Control payload builders match golden control_modules.json
    assert build_vibrate_payload().hex() == ctrl_fx["mod_24_vibrate"]["find_device_hex"]
    assert build_settings_query_values().hex() == ctrl_fx["mod_10_settings_health"]["query_all_hex"]
    assert (
        build_settings_query_schema().hex() == ctrl_fx["mod_10_settings_health"]["query_schema_hex"]
    )
    assert (
        build_settings_write(
            [
                (HEALTH_FID_HR_FREQ, SETTINGS_FTYPE_ENUM, 0xFE),
                (HEALTH_FID_ALLDAY_SPO2, SETTINGS_FTYPE_BOOL, True),
            ]
        ).hex()
        == ctrl_fx["mod_10_settings_health"]["write_hr_1s_and_spo2_on_hex"]
    )

    # Current Time 0x2A2B round-trip
    dt_in = datetime.datetime(2026, 1, 15, 8, 30, 0, tzinfo=datetime.UTC)
    ct_raw = encode_current_time_0x2a2b(dt_in)
    assert len(ct_raw) == 11
    dt_out, tz_q = decode_current_time_0x2a2b(ct_raw)
    assert dt_out == dt_in and tz_q == 0


def test_canonical_rollup_math() -> None:
    gdsp_fx = json.loads((FIXTURES_DIR / "gdsp_streams.json").read_text())["streams"]
    act = decode_activity_0x01(
        bytes.fromhex(gdsp_fx["0x01"]["raw_hex"]), gdsp_fx["0x01"]["start_ts"]
    )
    hr_dtos = rollup_activity_0x01_to_hr_5m(act, HELIO_MAC, 0)
    assert len(hr_dtos) == 1
    assert hr_dtos[0].bpm == 88  # mean(68, 108)

    act_dtos = rollup_activity_0x01_to_activity_15m(act, HELIO_MAC, 0)
    assert len(act_dtos) == 1
    assert act_dtos[0].steps == 92

    spo2_dtos = rollup_spo2_0x25_to_hourly(
        decode_spo2_0x25(bytes.fromhex(gdsp_fx["0x25"]["raw_hex"])), HELIO_MAC, 0
    )
    assert len(spo2_dtos) == 1
    assert (spo2_dtos[0].min_spo2, spo2_dtos[0].max_spo2) == (97, 98)

    stress_dtos = rollup_stress_0x13_to_30m(
        decode_stress_0x13(bytes.fromhex(gdsp_fx["0x13"]["raw_hex"]), gdsp_fx["0x13"]["start_ts"]),
        HELIO_MAC,
        0,
    )
    assert len(stress_dtos) == 1
    assert stress_dtos[0].stress_value == 31  # mean(28, 34)

    hrv_dtos = rollup_hrv_0x49_to_30m(
        decode_hrv_0x49(bytes.fromhex(gdsp_fx["0x49"]["raw_hex"])), HELIO_MAC, 0
    )
    assert len(hrv_dtos) == 2
    assert [d.hrv_ms for d in hrv_dtos] == [48, 52]

    sleep_dtos = convert_sleep_0x48_to_sessions(
        decode_sleep_0x48(bytes.fromhex(gdsp_fx["0x48"]["raw_hex"])), HELIO_MAC, 0
    )
    assert len(sleep_dtos) == 2  # 1 main sleep + 1 nap
    assert sleep_dtos[0].protocol_version == "zepp_gdsp_0x48"
    assert sleep_dtos[0].is_nap is False
    assert sleep_dtos[1].is_nap is True


def test_registry_resolves_zepp_helio_strap_driver() -> None:
    registry = WearableDriverRegistry()
    assert DRIVER_ID_ZEPP_HELIO_STRAP in registry.supported_drivers()
    drv = registry.get(DRIVER_ID_ZEPP_HELIO_STRAP)
    assert isinstance(drv, ZeppHelioStrapDriver)


def test_helio_strap_virtual_twin_e2e_idempotent_sync_and_multi_watch_merge(
    tmp_path: Path,
) -> None:
    engine = build_engine(db_path=tmp_path / "helio_e2e.db")
    repo = WatchRepository(engine)
    user = repo.create_user(display_name="Test User", slug="tester", is_default=True)

    # Register both Helio Strap and HK13 on the same user profile
    repo.set_device_driver_and_interval(
        HELIO_MAC, driver_id=DRIVER_ID_ZEPP_HELIO_STRAP, sync_interval_minutes=15, name="Helio"
    )
    repo.assign_device(HELIO_MAC, user.user_id)
    repo.upsert_desired_device_config(
        HELIO_MAC,
        "spo2_auto",
        {"value": True},
    )

    twin = HelioStrapVirtualTwin(mtu=48, inject_unsolicited_push=True)
    driver = ZeppHelioStrapDriver()
    now_local = datetime.datetime(2026, 1, 15, 12, 0, 0, tzinfo=datetime.UTC)

    # Sync #1
    res1 = asyncio.run(
        driver.sync_with_transport(
            repo,
            twin,
            device_mac=HELIO_MAC,
            auth_key=twin.auth_key,
            user_id=user.user_id,
            now_local=now_local,
        )
    )
    assert res1.status == "completed"
    assert not res1.errors
    assert twin.authenticated is True
    assert twin.written_current_time is not None
    # Every GDSP segment must be closed non-destructively with [0x03, 0x00]
    assert len(twin.gdsp_close_payloads) >= 5
    assert all(p == b"\x03\x00" for p in twin.gdsp_close_payloads)
    # Desired config spo2_auto=True should have been written to strap Mod 10
    assert twin.health_settings[HEALTH_FID_ALLDAY_SPO2][1] == 1

    with repo.session() as sess:
        dev = sess.get(Device, HELIO_MAC)
        assert dev is not None
        assert dev.driver_id == DRIVER_ID_ZEPP_HELIO_STRAP
        assert dev.config_schema_json is not None
        assert dev.last_gdsp_cursors_json is not None
        assert len(sess.scalars(select(BatteryReading)).all()) == 1
        assert len(sess.scalars(select(DailyActivitySummary)).all()) == 1
        assert len(sess.scalars(select(HeartRate5m)).all()) == 1
        assert len(sess.scalars(select(Activity15m)).all()) == 1
        assert len(sess.scalars(select(SleepSession)).all()) == 2
        assert len(sess.scalars(select(SleepSegment)).all()) == 5
        assert len(sess.scalars(select(SpO2Hourly)).all()) == 1
        assert len(sess.scalars(select(Stress30m)).all()) == 1
        assert len(sess.scalars(select(HRV30m)).all()) == 2
        assert len(sess.scalars(select(EnergyScore5m)).all()) > 0

    # Sync #2 (idempotent re-sync: 0 duplicates!)
    res2 = asyncio.run(
        driver.sync_with_transport(
            repo,
            twin,
            device_mac=HELIO_MAC,
            auth_key=twin.auth_key,
            user_id=user.user_id,
            now_local=now_local,
        )
    )
    assert res2.status == "completed"
    with repo.session() as sess:
        assert len(sess.scalars(select(HeartRate5m)).all()) == 1
        assert len(sess.scalars(select(Activity15m)).all()) == 1
        assert len(sess.scalars(select(SleepSession)).all()) == 2
        assert len(sess.scalars(select(SpO2Hourly)).all()) == 1
        assert len(sess.scalars(select(Stress30m)).all()) == 1
        assert len(sess.scalars(select(HRV30m)).all()) == 2

    # Multi-watch coexistence: add an HK13 HR sample on the same day and verify merge
    repo.upsert_device(DeviceInfoDTO(device_mac=HK13_MAC, name="HK13_XXXX"))
    repo.assign_device(HK13_MAC, user.user_id)
    hk_run = repo.start_sync_run(HK13_MAC, 0, 1, user_id=user.user_id)
    repo.upsert_heart_rate_5m(
        [
            HeartRate5mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-15",
                slot_index=0,
                bucket_ts_utc=1768435200,
                tz_offset_min=0,
                bpm=94,
            ),
            HeartRate5mDTO(
                device_mac=HK13_MAC,
                local_date="2026-01-15",
                slot_index=1,
                bucket_ts_utc=1768435500,
                tz_offset_min=0,
                bpm=72,
            ),
        ],
        fetched_raw=2,
        skipped_invalid=0,
        user_id=user.user_id,
        run_id=hk_run,
    )
    with repo.session() as sess:
        all_hr = sess.scalars(select(HeartRate5m)).all()
        merged = merge_hr_5m(all_hr, strategy="max", priorities={})
        assert len(merged) == 2
        by_slot = {m.slot_index: m.bpm for m in merged}
        assert by_slot[0] == 94  # max(88 Helio, 94 HK13)
        assert by_slot[1] == 72

    # Find Device encrypted Mod 24 vibrate
    detail = asyncio.run(driver.find_device_with_transport(twin, auth_key=twin.auth_key))
    assert "Mod 24" in detail
    assert len(twin.vibrate_commands) == 1
    assert isinstance(ChannelV2Client(twin), ChannelV2Client)

    engine.dispose()


def test_sleep_0x48_prev_day_offset_inclusive_bounds_and_total_min() -> None:
    """Regression: real Helio Strap 0x48 encodes offsets >=1440 relative to belong_time-86400
    and uses inclusive [start, stop] minute bounds (including 1-minute segments where st == sp)."""
    import struct

    belong_time = 1798383600  # 2026-12-28 00:00:00+09:00
    ts_utc = 1798414508       # 2026-12-28 08:35:08+09:00
    buf = bytearray(594)
    # main_start=1515 (01:15 on Dec 28), main_end=1525 (01:25 on Dec 28)
    struct.pack_into('<IIBBhhhhBBBBBB', buf, 0, ts_utc, belong_time, 1, 1, 1515, 1525, 1514, 1526, 1, 1, 0, 63, 72, 0)
    struct.pack_into('<BB', buf, 84, 3, 0)
    # 3 inclusive segments: 1515..1519 (5m light), 1520..1520 (1m awake), 1521..1524 (4m deep)
    struct.pack_into('<hhB', buf, 86, 1515, 1519, 4)
    struct.pack_into('<hhB', buf, 91, 1520, 1520, 7)
    struct.pack_into('<hhB', buf, 96, 1521, 1524, 5)
    # rem=0, light=5, deep=4, wake=1
    struct.pack_into('<hhhh', buf, 586, 0, 5, 4, 1)

    recs = decode_sleep_0x48(bytes(buf))
    assert len(recs) == 1
    assert len(recs[0].main_stages) == 3  # 1-minute segment (1520..1520) preserved

    dtos = convert_sleep_0x48_to_sessions(recs, HELIO_MAC, 540)
    assert len(dtos) == 1
    s = dtos[0]
    assert s.local_date == '2026-12-28'
    assert s.start_ts_utc == belong_time - 86400 + 1515 * 60
    assert s.end_ts_utc == belong_time - 86400 + 1525 * 60
    assert s.total_min == 10  # deep(4) + light(5) + rem(0) + awake(1)
    assert [(seg.stage, seg.duration_min) for seg in s.segments] == [
        ('light', 5),
        ('awake', 1),
        ('deep', 4),
    ]


def test_bleak_zepp_transport_resolves_adapter_mac(monkeypatch) -> None:
    from unittest.mock import AsyncMock

    from core.ble.zepp import driver as zepp_driver

    seen_kwargs: dict[str, object] = {}

    class FakeBleakClient:
        def __init__(self, target, **kwargs) -> None:
            seen_kwargs["target"] = target
            seen_kwargs.update(kwargs)

        async def connect(self) -> None:
            return None

        async def disconnect(self) -> None:
            return None

    resolver = AsyncMock(return_value="hci1")
    monkeypatch.setattr(zepp_driver, "resolve_ble_adapter", resolver)
    monkeypatch.setattr(zepp_driver, "BleakClient", FakeBleakClient)

    transport = zepp_driver.BleakZeppTransport(
        device_mac=HELIO_MAC,
        os_address=HELIO_MAC,
        adapter="AA:BB:CC:DD:EE:00",
    )
    asyncio.run(transport.connect())
    resolver.assert_awaited_once_with("AA:BB:CC:DD:EE:00")
    assert seen_kwargs["adapter"] == "hci1"
    asyncio.run(transport.disconnect())

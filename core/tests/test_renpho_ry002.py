"""Unit tests for Renpho R-Y002 BLE codec, debouncer, and offline assembler."""

from __future__ import annotations

from core.ble.tape import (
    RENPHO_TAPE_COMPANY_ID,
    SVC_TAPE_UUID,
    TapeLiveDebouncer,
    TapeLiveFrame,
    TapeOfflinePage,
    TapeOfflineSessionAssembler,
    TapeOfflineStatus,
    TapeSwitchPart,
    build_frame,
    build_led_jump_command,
    build_mode_command,
    build_offline_ack_command,
    build_online_init_command,
    build_pull_offline_session_command,
    build_unit_command,
    decode_frame,
    format_notification,
    parse_advertisement,
    parse_mfg_mac,
    verify_frame,
)


def test_frame_build_and_verify() -> None:
    pkt = build_unit_command("cm")
    assert pkt[:5] == bytes([0x55, 0xAA, 0x91, 0x00, 0x01])
    ok, cmd, payload = verify_frame(pkt)
    assert ok is True
    assert cmd == 0x91
    assert payload == b"\x01"

    bad = pkt[:-1] + bytes([pkt[-1] ^ 0xFF])
    ok_bad, cmd_bad, _ = verify_frame(bad)
    assert ok_bad is False
    assert cmd_bad == 0x91
    assert decode_frame(bad) is None


def test_command_builders() -> None:
    assert build_unit_command("in") == build_frame(0x91, b"\x02")
    assert build_mode_command("linear") == build_frame(0x92, b"\x00")
    assert build_mode_command("circ") == build_frame(0x92, b"\x01")
    assert build_online_init_command() == build_frame(0x9A, b"\x01")
    assert build_offline_ack_command() == build_frame(0x95, b"\x00")
    assert build_pull_offline_session_command(None) == build_frame(0x96, b"\xaa")
    assert build_pull_offline_session_command(1) == build_frame(0x96, b"\x00")
    assert build_pull_offline_session_command(3) == build_frame(0x96, b"\x02")


def test_led_jump_command_single_bit_and_custom_null() -> None:
    neck_pkt = build_led_jump_command("neck")
    assert neck_pkt == build_frame(0x93, bytes([0x01, 0x00, 0x00, 0x01]))

    waist_pkt = build_led_jump_command("waist")
    # waist is code 6 -> bit 5 -> 0x20
    assert waist_pkt == build_frame(0x93, bytes([0x01, 0x00, 0x00, 0x20]))

    left_calf_pkt = build_led_jump_command("left_calf")
    # left_calf is code 12 -> bit 11 -> 0x0800
    assert left_calf_pkt == build_frame(0x93, bytes([0x01, 0x00, 0x08, 0x00]))

    assert build_led_jump_command("custom_1") is None
    assert build_led_jump_command("unknown_part") is None


def test_parse_advertisement_and_mfg_mac() -> None:
    mfg_raw = bytes([0, 0, 0, 0, 0xAA, 0xBB, 0xCC, 0xDD, 0xEE, 0xFF, 0x02, 0x50])
    mfg = {RENPHO_TAPE_COMPANY_ID: mfg_raw}
    assert parse_mfg_mac(mfg) == "AA:BB:CC:DD:EE:FF"

    parsed = parse_advertisement("R-Y002", mfg, [SVC_TAPE_UUID])
    assert parsed is not None
    assert parsed.device_name == "R-Y002"
    assert parsed.mac_address == "AA:BB:CC:DD:EE:FF"
    assert parsed.hardware_version == 2
    assert parsed.firmware_version == 0x50

    assert parse_advertisement("OtherWatch", {}, []) is None


def test_decode_live_switch_and_offline_status() -> None:
    # 82.50 cm -> 8250 = 0x203A, part=6 (waist), action=1 (save), unit=1 (cm), mode=1 (circ)
    live_payload = bytes([0x20, 0x3A, 0x00, 6, 1, 1, 1, 0x00, 0x0F, 0xFF, 80, 0])
    live_frame = build_frame(0x14, live_payload)
    decoded = decode_frame(live_frame)
    assert isinstance(decoded, TapeLiveFrame)
    assert decoded.value_cm == 82.5
    assert decoded.part_key == "waist"
    assert decoded.action == 1
    assert decoded.unit_flag == 1
    assert decoded.mode == 1
    assert decoded.collect_bits == 0x000FFF
    assert decoded.battery_flag == 80
    assert decoded.is_sleeping is False
    assert "LIVE[0x14 OK]" in format_notification(live_frame)

    sw_frame = build_frame(0x10, bytes([8]))
    sw = decode_frame(sw_frame)
    assert isinstance(sw, TapeSwitchPart)
    assert sw.part_key == "hip"

    st_frame = build_frame(0x17, bytes([1, 3]))
    st = decode_frame(st_frame)
    assert isinstance(st, TapeOfflineStatus)
    assert st.has_pending is True
    assert st.count == 3


def test_live_debouncer_ignores_bursts_and_save_all_value() -> None:
    debouncer = TapeLiveDebouncer()

    def mk(action: int, part_key: str, val: float) -> TapeLiveFrame:
        return TapeLiveFrame(
            value_cm=val,
            raw_value=int(val * 100),
            part_code=6,
            part_key=part_key,
            action=action,
            unit_flag=1,
            mode=1,
            collect_bits=0,
            battery_flag=80,
            is_sleeping=False,
        )

    assert debouncer.on_live_frame(mk(0, "waist", 80.0)) is None
    assert debouncer.on_live_frame(mk(1, "waist", 81.25)) == ("save_part", "waist", 81.25)
    # Subsequent frames in the same burst must be debounced.
    assert debouncer.on_live_frame(mk(1, "waist", 81.25)) is None
    assert debouncer.on_live_frame(mk(1, "waist", 81.25)) is None
    # Returning to live re-arms the debouncer.
    assert debouncer.on_live_frame(mk(0, "hip", 95.0)) is None
    # Save All ignores raw_value completely.
    assert debouncer.on_live_frame(mk(2, "hip", 99.99)) == ("save_all",)
    assert debouncer.on_live_frame(mk(2, "hip", 99.99)) is None


def test_offline_session_assembler() -> None:
    assembler = TapeOfflineSessionAssembler()
    p3 = decode_frame(
        build_frame(
            0x96,
            bytes([3, 1, 0, 0, 0, 120])
            + (3800).to_bytes(2, "big")
            + (11200).to_bytes(2, "big")
            + (3450).to_bytes(2, "big")
            + (3400).to_bytes(2, "big"),
        )
    )
    p2 = decode_frame(
        build_frame(
            0x96,
            bytes([2, 1])
            + (9800).to_bytes(2, "big")
            + (8200).to_bytes(2, "big")
            + (0).to_bytes(2, "big")
            + (9600).to_bytes(2, "big")
            + (5700).to_bytes(2, "big")
            + (5650).to_bytes(2, "big"),
        )
    )
    p1 = decode_frame(
        build_frame(
            0x96,
            bytes([1, 1]) + (3700).to_bytes(2, "big") + (3680).to_bytes(2, "big") + bytes(8),
        )
    )
    p0 = decode_frame(build_frame(0x96, bytes([0, 1, 0, 0, 0, 0])))

    assert isinstance(p3, TapeOfflinePage)
    assert isinstance(p2, TapeOfflinePage)
    assert isinstance(p1, TapeOfflinePage)
    assert isinstance(p0, TapeOfflinePage)

    assert assembler.add_page(p3) is None
    assert assembler.add_page(p2) is None
    assert assembler.add_page(p1) is None
    sess = assembler.add_page(p0)
    assert sess is not None
    assert sess.rec_index == 1
    assert sess.elapsed_seconds_ago == 120
    assert sess.parts_cm["neck"] == 38.0
    assert sess.parts_cm["waist"] == 82.0
    assert "abdomen" not in sess.parts_cm
    assert sess.parts_cm["left_calf"] == 36.8

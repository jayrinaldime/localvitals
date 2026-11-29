"""Unit tests for 16-byte checksum framing and 0xBC BigData CRC-16/MODBUS reassembly."""

from __future__ import annotations

import pytest

from core.ble.framer import (
    BigDataReassembler,
    ProtocolFrameError,
    build_16b_cmd,
    build_bigdata_cmd,
    chunk_bytes,
    crc16_modbus,
    verify_16b_packet,
)
from core.protocol.constants import (
    BD_HOURLY_SPO2,
    BD_MANUAL_SPO2,
    BD_SLEEP,
    CMD_BATTERY,
    CMD_FIND_DEVICE,
    FIND_DEVICE_PAYLOAD,
)


def test_16b_known_hex_vectors() -> None:
    assert build_16b_cmd(CMD_BATTERY) == bytes.fromhex(
        "03 00 00 00 00 00 00 00 00 00 00 00 00 00 00 03"
    )
    assert build_16b_cmd(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD) == bytes.fromhex(
        "50 55 AA 00 00 00 00 00 00 00 00 00 00 00 00 4F"
    )
    assert verify_16b_packet(build_16b_cmd(CMD_FIND_DEVICE, FIND_DEVICE_PAYLOAD))


def test_16b_corrupt_checksum_rejected() -> None:
    pkt = bytearray(build_16b_cmd(CMD_BATTERY))
    pkt[15] ^= 0x01
    assert not verify_16b_packet(bytes(pkt))


def test_bigdata_known_hex_vectors() -> None:
    # Verified vectors from docs/bluetooth_spec.md Section 7
    assert build_bigdata_cmd(BD_SLEEP, bytes([0xFF, 0x01])) == bytes.fromhex(
        "BC 27 02 00 81 80 FF 01"
    )
    assert build_bigdata_cmd(BD_HOURLY_SPO2, bytes([0x00])) == bytes.fromhex("BC 2A 01 00 BF 40 00")
    assert build_bigdata_cmd(BD_MANUAL_SPO2, bytes([0xFF])) == bytes.fromhex("BC 49 01 00 FF 00 FF")
    assert crc16_modbus(b"") == 0xFFFF


def test_bigdata_chunked_reassembly_and_crc_validation() -> None:
    payload = bytes(range(64))
    frame = build_bigdata_cmd(BD_HOURLY_SPO2, payload)
    chunks = chunk_bytes(frame, mtu_size=23)
    assert len(chunks) > 1

    reassembler = BigDataReassembler(expected_cmd=BD_HOURLY_SPO2)
    result = None
    for ch in chunks:
        result = reassembler.feed(ch)
    assert result is not None
    assert result.cmd_id == BD_HOURLY_SPO2
    assert result.payload == payload


def test_bigdata_corrupt_crc_raises() -> None:
    frame = bytearray(build_bigdata_cmd(BD_SLEEP, bytes([0xFF, 0x01])))
    frame[-1] ^= 0xFF
    reassembler = BigDataReassembler(expected_cmd=BD_SLEEP)
    with pytest.raises(ProtocolFrameError):
        reassembler.feed(bytes(frame))

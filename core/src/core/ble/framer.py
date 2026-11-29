"""Packet framing, additive checksum, and BigData 0xBC CRC-16/MODBUS reassembly."""

from __future__ import annotations

from dataclasses import dataclass


class ProtocolFrameError(ValueError):
    """Raised when an incoming BLE packet fails framing or checksum validation."""


def build_16b_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    if len(payload) > 14:
        raise ValueError(f"16-byte command payload cannot exceed 14 bytes (got {len(payload)})")
    buf = bytearray(16)
    buf[0] = cmd_id & 0xFF
    buf[1 : 1 + len(payload)] = payload
    buf[15] = sum(buf[:15]) & 0xFF
    return bytes(buf)


def verify_16b_packet(data: bytes) -> bool:
    return len(data) == 16 and (sum(data[:15]) & 0xFF) == data[15]


def crc16_modbus(data: bytes) -> int:
    if not data:
        return 0xFFFF
    crc = 0xFFFF
    for b in data:
        crc ^= b
        for _ in range(8):
            crc = (crc >> 1) ^ 0xA001 if (crc & 1) else (crc >> 1)
    return crc & 0xFFFF


def build_bigdata_cmd(cmd_id: int, payload: bytes = b"") -> bytes:
    length = len(payload)
    crc = crc16_modbus(payload)
    return (
        bytes([0xBC, cmd_id & 0xFF])
        + length.to_bytes(2, "little")
        + crc.to_bytes(2, "little")
        + payload
    )


def chunk_bytes(data: bytes, mtu_size: int | None = 23) -> list[bytes]:
    chunk_len = max(20, (mtu_size or 23) - 3)
    return [data[i : i + chunk_len] for i in range(0, len(data), chunk_len)]


@dataclass(slots=True)
class BigDataFrame:
    cmd_id: int
    payload: bytes
    raw_frame: bytes


class BigDataReassembler:
    """Reassembles chunked 0xBC BigData notifications and validates CRC-16/MODBUS."""

    def __init__(self, expected_cmd: int | None = None) -> None:
        self.expected_cmd = expected_cmd
        self._buf = bytearray()
        self._expected_total: int | None = None

    def reset(self) -> None:
        self._buf.clear()
        self._expected_total = None

    def feed(self, chunk: bytes) -> BigDataFrame | None:
        if not chunk:
            return None
        if not self._buf:
            if chunk[0] != 0xBC:
                return None
            self._buf.extend(chunk)
        else:
            self._buf.extend(chunk)

        if self._expected_total is None and len(self._buf) >= 6:
            rx_cmd = self._buf[1]
            if self.expected_cmd is not None and rx_cmd != (self.expected_cmd & 0xFF):
                self.reset()
                return None
            payload_len = int.from_bytes(self._buf[2:4], "little")
            self._expected_total = 6 + payload_len

        if self._expected_total is not None and len(self._buf) >= self._expected_total:
            raw = bytes(self._buf[: self._expected_total])
            rx_cmd = raw[1]
            rx_crc = int.from_bytes(raw[4:6], "little")
            payload = raw[6:]
            calc_crc = crc16_modbus(payload)
            self.reset()
            if rx_crc != calc_crc:
                raise ProtocolFrameError(
                    f"BigData 0x{rx_cmd:02X} CRC-16 mismatch: got 0x{rx_crc:04X}, expected 0x{calc_crc:04X}"
                )
            return BigDataFrame(cmd_id=rx_cmd, payload=payload, raw_frame=raw)

        return None

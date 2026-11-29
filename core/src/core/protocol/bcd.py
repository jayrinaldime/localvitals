"""BCD encoding and decoding helpers for QCWireless/Oudmon packets."""

from __future__ import annotations


def to_bcd(value: int) -> int:
    if not (0 <= value <= 99):
        raise ValueError(f"BCD value out of range (0..99): {value}")
    return ((value // 10) << 4) | (value % 10)


def from_bcd(byte_val: int) -> int:
    return ((byte_val >> 4) * 10) + (byte_val & 0x0F)

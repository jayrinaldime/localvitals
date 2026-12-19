"""Clean-room BLE protocol codec and discovery for Renpho R-Y002 (V2 / FW 5.0) smart tape."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Literal

from bleak import BleakScanner
from bleak.backends.device import BLEDevice
from bleak.backends.scanner import AdvertisementData

from core.ble.discovery import resolve_ble_adapter

RENPHO_TAPE_COMPANY_ID = 0x1A10
RENPHO_TAPE_NAME_HINTS: tuple[str, ...] = ("r-y002", "es-tape", "r-y001", "renpho")

SVC_TAPE_UUID = "00001a10-0000-1000-8000-00805f9b34fb"
CHR_TAPE_WRITE_UUID = "00001a11-0000-1000-8000-00805f9b34fb"
CHR_TAPE_NOTIFY_UUID = "00001a12-0000-1000-8000-00805f9b34fb"

CMD_SWITCH_PART = 0x10
CMD_LIVE_MEASUREMENT = 0x14
CMD_OFFLINE_STATUS = 0x17
CMD_SET_UNIT = 0x91
CMD_SET_MODE = 0x92
CMD_SET_MODE_PARTS = 0x93
CMD_OFFLINE_ACK = 0x95
CMD_OFFLINE_RECORD = 0x96
CMD_ONLINE_SYNC = 0x9A

ACTION_LIVE = 0
ACTION_SAVE = 1
ACTION_SAVE_ALL = 2

# Hardware measurePart codes from Renpho BodyParts enum.
BODY_PART_MAP: dict[int, str] = {
    0: "none/whr",
    1: "neck",
    2: "shoulder",
    3: "right_arm",
    4: "left_arm",
    5: "chest",
    6: "waist",
    7: "abdomen",
    8: "hip",
    9: "right_thigh",
    10: "left_thigh",
    11: "right_calf",
    12: "left_calf",
    13: "custom_1",
    14: "custom_2",
    15: "custom_3",
    16: "custom_4",
    17: "custom_5",
    18: "custom_6",
}

BODY_PART_NAME_TO_CODE: dict[str, int] = {
    name: code for code, name in BODY_PART_MAP.items() if code >= 1
}

STANDARD_PART_KEYS: tuple[str, ...] = tuple(BODY_PART_MAP[i] for i in range(1, 13))


@dataclass(frozen=True)
class TapeAdvertisement:
    """Parsed Renpho R-Y002 BLE advertisement metadata."""

    device_name: str
    mac_address: str | None
    hardware_version: int | None
    firmware_version: int | None


@dataclass(frozen=True)
class TapeScanHit:
    """Discovered BLE device annotated with Renpho tape matching metadata."""

    device: BLEDevice
    adv: AdvertisementData
    is_renpho_tape: bool
    mfg_mac: str | None
    parsed: TapeAdvertisement | None


@dataclass(frozen=True)
class TapeLiveFrame:
    """Decoded 0x14 live measurement notification payload."""

    value_cm: float
    raw_value: int
    part_code: int
    part_key: str | None
    action: int
    unit_flag: int
    mode: int
    collect_bits: int
    battery_flag: int
    is_sleeping: bool


@dataclass(frozen=True)
class TapeSwitchPart:
    """Decoded 0x10 part-switch notification payload."""

    part_code: int
    part_key: str | None


@dataclass(frozen=True)
class TapeOfflineStatus:
    """Decoded 0x17 offline status notification payload."""

    has_pending: bool
    count: int


@dataclass(frozen=True)
class TapeOfflinePage:
    """Decoded 0x96 offline record page (page 3, 2, 1, or 0)."""

    page: int
    rec_index: int
    elapsed_seconds_ago: int | None
    parts_cm: dict[str, float]


@dataclass(frozen=True)
class TapeOfflineSession:
    """Reassembled offline measurement session from 0x96 pages 3..0."""

    rec_index: int
    elapsed_seconds_ago: int
    parts_cm: dict[str, float]


TapeDecodedFrame = TapeLiveFrame | TapeSwitchPart | TapeOfflineStatus | TapeOfflinePage


def build_frame(cmd: int, payload: bytes = b"") -> bytes:
    """Build a 55 AA framed command with trailing 8-bit sum checksum."""
    length = len(payload)
    body = bytes([0x55, 0xAA, cmd & 0xFF, (length >> 8) & 0xFF, length & 0xFF]) + payload
    checksum = sum(body) & 0xFF
    return body + bytes([checksum])


def verify_frame(data: bytes) -> tuple[bool, int, bytes]:
    """Validate 55 AA header, length, and 8-bit sum checksum.

    Returns ``(checksum_and_len_ok, cmd, payload)``.
    """
    if len(data) < 6 or data[0] != 0x55 or data[1] != 0xAA:
        return False, -1, b""
    cmd = data[2]
    declared_len = (data[3] << 8) | data[4]
    payload = data[5:-1]
    expected_sum = sum(data[:-1]) & 0xFF
    actual_sum = data[-1]
    ok = (expected_sum == actual_sum) and (len(payload) == declared_len)
    return ok, cmd, payload


def build_unit_command(unit: Literal["cm", "in"]) -> bytes:
    """Build 0x91 command to switch the tape display unit."""
    val = 1 if unit == "cm" else 2
    return build_frame(CMD_SET_UNIT, bytes([val]))


def build_mode_command(mode: Literal["linear", "circ"]) -> bytes:
    """Build 0x92 command to switch linear vs circumference measurement mode."""
    val = 0 if mode == "linear" else 1
    return build_frame(CMD_SET_MODE, bytes([val]))


def build_online_init_command() -> bytes:
    """Build 0x9A online sync init packet."""
    return build_frame(CMD_ONLINE_SYNC, b"\x01")


def build_offline_ack_command() -> bytes:
    """Build 0x95 offline data sync/ack packet."""
    return build_frame(CMD_OFFLINE_ACK, b"\x00")


def build_pull_offline_session_command(record_index: int | None = None) -> bytes:
    """Build 0x96 command to pull one offline session (1-based) or all (``None``)."""
    arg = 0xAA if record_index is None else ((record_index - 1) & 0xFF)
    return build_frame(CMD_OFFLINE_RECORD, bytes([arg]))


def build_parts_mask_command(collect_mode: int, mask: int) -> bytes:
    """Build 0x93 mode/body-part bitmask command."""
    payload = bytes([collect_mode & 0xFF]) + (mask & 0xFFFFFF).to_bytes(3, "big")
    return build_frame(CMD_SET_MODE_PARTS, payload)


def build_led_jump_command(part_key: str) -> bytes | None:
    """Build a single-bit 0x93 LED jump command for standard parts ``1..12``.

    Returns ``None`` for app-side custom slots (``custom_1..custom_6``) because
    the R-Y002 LED matrix only has icons for standard parts ``1..12``.
    """
    code = BODY_PART_NAME_TO_CODE.get(part_key)
    if code is None or not (1 <= code <= 12):
        return None
    mask = 1 << (code - 1)
    return build_parts_mask_command(collect_mode=1, mask=mask)


def parse_mfg_mac(mfg_data: dict[int, bytes]) -> str | None:
    """Extract 6-byte MAC from 0x1A10 manufacturer data if present."""
    raw = mfg_data.get(RENPHO_TAPE_COMPANY_ID)
    if raw and len(raw) >= 10:
        return ":".join(f"{b:02X}" for b in raw[4:10])
    return None


def is_renpho_tape_adv(
    name: str | None,
    manufacturer_data: dict[int, bytes],
    service_uuids: list[str],
) -> bool:
    """Return True if BLE advertisement looks like a Renpho smart tape measure."""
    lower_name = (name or "").lower()
    lower_uuids = [u.lower() for u in service_uuids]
    return (
        RENPHO_TAPE_COMPANY_ID in manufacturer_data
        or SVC_TAPE_UUID in lower_uuids
        or any(hint in lower_name for hint in RENPHO_TAPE_NAME_HINTS)
    )


def parse_advertisement(
    local_name: str | None,
    manufacturer_data: dict[int, bytes],
    service_uuids: list[str] | None = None,
) -> TapeAdvertisement | None:
    """Parse advertisement fields into a ``TapeAdvertisement`` if matching."""
    uuids = service_uuids or []
    raw_mfg = manufacturer_data.get(RENPHO_TAPE_COMPANY_ID)
    if not is_renpho_tape_adv(local_name, manufacturer_data, uuids):
        return None
    fallback_name = (local_name or "").strip() or "R-Y002"
    if raw_mfg and len(raw_mfg) >= 10:
        mac = ":".join(f"{b:02X}" for b in raw_mfg[4:10])
        hw_rev = raw_mfg[10] if len(raw_mfg) >= 11 else None
        fw_rev = raw_mfg[11] if len(raw_mfg) >= 12 else None
        return TapeAdvertisement(
            device_name=fallback_name,
            mac_address=mac,
            hardware_version=hw_rev,
            firmware_version=fw_rev,
        )
    return TapeAdvertisement(
        device_name=fallback_name,
        mac_address=None,
        hardware_version=None,
        firmware_version=None,
    )


def decode_live_measurement(payload: bytes) -> TapeLiveFrame | None:
    """Decode a 12-byte 0x14 live measurement payload."""
    if len(payload) < 12:
        return None
    raw_val = (payload[0] << 8) | payload[1]
    part_code = payload[3]
    part_key = BODY_PART_MAP.get(part_code) if part_code >= 1 else None
    collect_bits = int.from_bytes(payload[7:10], "big")
    return TapeLiveFrame(
        value_cm=raw_val / 100.0,
        raw_value=raw_val,
        part_code=part_code,
        part_key=part_key,
        action=payload[4],
        unit_flag=payload[5],
        mode=payload[6],
        collect_bits=collect_bits,
        battery_flag=payload[10],
        is_sleeping=(payload[11] == 1),
    )


def decode_switch_part(payload: bytes) -> TapeSwitchPart | None:
    """Decode a 0x10 part-switch payload."""
    if not payload:
        return None
    part_code = payload[0]
    return TapeSwitchPart(
        part_code=part_code,
        part_key=BODY_PART_MAP.get(part_code) if part_code >= 1 else None,
    )


def decode_offline_status(payload: bytes) -> TapeOfflineStatus | None:
    """Decode a 2-byte 0x17 offline status payload."""
    if len(payload) < 2:
        return None
    return TapeOfflineStatus(has_pending=(payload[0] == 1), count=payload[1])


def _read_u16_be(buf: bytes, offset: int) -> int:
    return (buf[offset] << 8) | buf[offset + 1]


def _put_if_pos(target: dict[str, float], key: str, raw: int) -> None:
    if raw > 0:
        target[key] = raw / 100.0


def decode_offline_record_page(payload: bytes) -> TapeOfflinePage | None:
    """Decode a 0x96 offline session page (pages 3, 2, 1, or 0)."""
    if len(payload) < 6:
        return None
    page = payload[0]
    rec_index = payload[1]
    parts: dict[str, float] = {}
    if page == 3 and len(payload) >= 14:
        elapsed_s = int.from_bytes(payload[2:6], "big")
        _put_if_pos(parts, "neck", _read_u16_be(payload, 6))
        _put_if_pos(parts, "shoulder", _read_u16_be(payload, 8))
        _put_if_pos(parts, "right_arm", _read_u16_be(payload, 10))
        _put_if_pos(parts, "left_arm", _read_u16_be(payload, 12))
        return TapeOfflinePage(
            page=3,
            rec_index=rec_index,
            elapsed_seconds_ago=elapsed_s,
            parts_cm=parts,
        )
    if page == 2 and len(payload) >= 14:
        _put_if_pos(parts, "chest", _read_u16_be(payload, 2))
        _put_if_pos(parts, "waist", _read_u16_be(payload, 4))
        _put_if_pos(parts, "abdomen", _read_u16_be(payload, 6))
        _put_if_pos(parts, "hip", _read_u16_be(payload, 8))
        _put_if_pos(parts, "right_thigh", _read_u16_be(payload, 10))
        _put_if_pos(parts, "left_thigh", _read_u16_be(payload, 12))
        return TapeOfflinePage(
            page=2,
            rec_index=rec_index,
            elapsed_seconds_ago=None,
            parts_cm=parts,
        )
    if page == 1 and len(payload) >= 14:
        _put_if_pos(parts, "right_calf", _read_u16_be(payload, 2))
        _put_if_pos(parts, "left_calf", _read_u16_be(payload, 4))
        _put_if_pos(parts, "custom_1", _read_u16_be(payload, 6))
        _put_if_pos(parts, "custom_2", _read_u16_be(payload, 8))
        _put_if_pos(parts, "custom_3", _read_u16_be(payload, 10))
        _put_if_pos(parts, "custom_4", _read_u16_be(payload, 12))
        return TapeOfflinePage(
            page=1,
            rec_index=rec_index,
            elapsed_seconds_ago=None,
            parts_cm=parts,
        )
    if page == 0 and len(payload) >= 6:
        _put_if_pos(parts, "custom_5", _read_u16_be(payload, 2))
        _put_if_pos(parts, "custom_6", _read_u16_be(payload, 4))
        return TapeOfflinePage(
            page=0,
            rec_index=rec_index,
            elapsed_seconds_ago=None,
            parts_cm=parts,
        )
    return None


def decode_frame(data: bytes) -> TapeDecodedFrame | None:
    """Verify and decode a 55 AA notification frame into a typed dataclass.

    Returns ``None`` for invalid frames, checksum mismatches, or unhandled opcodes.
    """
    ok, cmd, payload = verify_frame(data)
    if not ok:
        return None
    if cmd == CMD_LIVE_MEASUREMENT:
        return decode_live_measurement(payload)
    if cmd == CMD_SWITCH_PART:
        return decode_switch_part(payload)
    if cmd == CMD_OFFLINE_STATUS:
        return decode_offline_status(payload)
    if cmd == CMD_OFFLINE_RECORD:
        return decode_offline_record_page(payload)
    return None


class TapeLiveDebouncer:
    """Edge-trigger debouncer for R-Y002 ~5-frame Save (1) and Save All (2) bursts.

    Strictly ignores ``value_cm`` on ``action=2`` (Save All).
    """

    def __init__(self) -> None:
        self._last_action: int = ACTION_LIVE

    def on_live_frame(
        self, frame: TapeLiveFrame
    ) -> tuple[Literal["save_part"], str | None, float] | tuple[Literal["save_all"]] | None:
        prev = self._last_action
        self._last_action = frame.action
        if prev == ACTION_LIVE and frame.action == ACTION_SAVE:
            return ("save_part", frame.part_key, frame.value_cm)
        if prev == ACTION_LIVE and frame.action == ACTION_SAVE_ALL:
            return ("save_all",)
        return None

    def reset(self) -> None:
        self._last_action = ACTION_LIVE


class TapeOfflineSessionAssembler:
    """Reassembles 4 sequential 0x96 pages (3, 2, 1, 0) into a complete offline session."""

    def __init__(self) -> None:
        self._pages_by_rec: dict[int, dict[int, TapeOfflinePage]] = {}

    def add_page(self, page: TapeOfflinePage) -> TapeOfflineSession | None:
        bucket = self._pages_by_rec.setdefault(page.rec_index, {})
        bucket[page.page] = page
        if all(p in bucket for p in (3, 2, 1, 0)):
            p3 = bucket[3]
            merged: dict[str, float] = {}
            for p_idx in (3, 2, 1, 0):
                merged.update(bucket[p_idx].parts_cm)
            del self._pages_by_rec[page.rec_index]
            return TapeOfflineSession(
                rec_index=page.rec_index,
                elapsed_seconds_ago=p3.elapsed_seconds_ago or 0,
                parts_cm=merged,
            )
        return None

    def clear(self) -> None:
        self._pages_by_rec.clear()


def format_notification(data: bytes) -> str:
    """Decode a 55 AA notification frame from R-Y002 into a human-readable string."""
    ok, cmd, payload = verify_frame(data)
    if cmd == -1:
        return f"RAW(non-55AA) hex={data.hex()}"

    status = "OK" if ok else "BAD_CSUM"

    if cmd == CMD_LIVE_MEASUREMENT and len(payload) == 12:
        raw_val = (payload[0] << 8) | payload[1]
        val_scaled = raw_val / 100.0
        byte2 = payload[2]
        part_code = payload[3]
        action = payload[4]
        unit = payload[5]
        mode = payload[6]
        collect_bits = int.from_bytes(payload[7:10], "big")
        battery = payload[10]
        switch = payload[11]
        part_name = BODY_PART_MAP.get(part_code, f"unknown({part_code})")
        return (
            f"LIVE[0x14 {status}] val={val_scaled:.2f} (raw={raw_val}) "
            f"b2=0x{byte2:02x} part={part_code}({part_name}) action={action} "
            f"unit={unit} mode={mode} bat={battery}(0x{battery:02x}) "
            f"sw={switch} bits=0x{collect_bits:06x} | hex={data.hex()}"
        )

    if cmd == CMD_OFFLINE_STATUS and len(payload) == 2:
        return (
            f"OFFLINE_STATUS[0x17 {status}] status={payload[0]} "
            f"count={payload[1]} | hex={data.hex()}"
        )

    if cmd == CMD_SWITCH_PART and len(payload) >= 1:
        part_code = payload[0]
        part_name = BODY_PART_MAP.get(part_code, f"unknown({part_code})")
        return f"SWITCH_PART[0x10 {status}] part={part_code}({part_name}) | hex={data.hex()}"

    if cmd == CMD_OFFLINE_RECORD and len(payload) >= 2:
        page = payload[0]
        rec_idx = payload[1]
        if page == 3 and len(payload) == 14:
            elapsed_s = int.from_bytes(payload[2:6], "big")
            parts = {
                "neck": _read_u16_be(payload, 6) / 100.0,
                "shoulder": _read_u16_be(payload, 8) / 100.0,
                "right_arm": _read_u16_be(payload, 10) / 100.0,
                "left_arm": _read_u16_be(payload, 12) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=3 rec={rec_idx} "
                f"elapsed_s={elapsed_s} parts={parts} | hex={data.hex()}"
            )
        if page == 2 and len(payload) == 14:
            parts = {
                "chest": _read_u16_be(payload, 2) / 100.0,
                "waist": _read_u16_be(payload, 4) / 100.0,
                "abdomen": _read_u16_be(payload, 6) / 100.0,
                "hip": _read_u16_be(payload, 8) / 100.0,
                "right_thigh": _read_u16_be(payload, 10) / 100.0,
                "left_thigh": _read_u16_be(payload, 12) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=2 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        if page == 1 and len(payload) == 14:
            parts = {
                "right_calf": _read_u16_be(payload, 2) / 100.0,
                "left_calf": _read_u16_be(payload, 4) / 100.0,
                "custom_1": _read_u16_be(payload, 6) / 100.0,
                "custom_2": _read_u16_be(payload, 8) / 100.0,
                "custom_3": _read_u16_be(payload, 10) / 100.0,
                "custom_4": _read_u16_be(payload, 12) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=1 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        if page == 0 and len(payload) == 6:
            parts = {
                "custom_5": _read_u16_be(payload, 2) / 100.0,
                "custom_6": _read_u16_be(payload, 4) / 100.0,
            }
            return (
                f"OFFLINE_DATA[0x96 {status}] page=0 rec={rec_idx} "
                f"parts={parts} | hex={data.hex()}"
            )
        vals = [_read_u16_be(payload, i) / 100.0 for i in range(2, len(payload) - 1, 2)]
        return (
            f"OFFLINE_DATA[0x96 {status}] page={page} rec={rec_idx} "
            f"vals={vals} | hex={data.hex()}"
        )

    if cmd == CMD_ONLINE_SYNC and len(payload) == 14:
        page = payload[0]
        data_status = payload[1]
        vals = [_read_u16_be(payload, i) / 100.0 for i in range(2, 14, 2)]
        return (
            f"ONLINE_SYNC[0x9A {status}] page={page} status={data_status} "
            f"vals={vals} | hex={data.hex()}"
        )

    return (
        f"CMD[0x{cmd:02x} {status}] len={len(payload)} "
        f"payload={payload.hex()} | hex={data.hex()}"
    )


async def scan_renpho_tapes(
    *,
    timeout: float = 8.0,
    show_all: bool = False,
    adapter: str | None = None,
) -> list[TapeScanHit]:
    """Scan nearby BLE devices and return Renpho tape candidates sorted by RSSI."""
    resolved_adapter = await resolve_ble_adapter(adapter)
    kwargs: dict[str, Any] = {"timeout": timeout, "return_adv": True}
    if resolved_adapter is not None:
        kwargs["adapter"] = resolved_adapter
    discovered = await BleakScanner.discover(**kwargs)
    hits: list[TapeScanHit] = []
    for dev, adv in discovered.values():  # type: ignore[union-attr]
        name = dev.name or adv.local_name
        mfg = dict(adv.manufacturer_data or {})
        uuids = list(adv.service_uuids or [])
        parsed = parse_advertisement(name, mfg, uuids)
        is_tape = parsed is not None
        if show_all or is_tape:
            hits.append(
                TapeScanHit(
                    device=dev,
                    adv=adv,
                    is_renpho_tape=is_tape,
                    mfg_mac=parsed.mac_address if parsed else parse_mfg_mac(mfg),
                    parsed=parsed,
                )
            )
    hits.sort(key=lambda h: (not h.is_renpho_tape, -(h.adv.rssi or -999)))
    return hits


async def resolve_renpho_tape(
    *,
    address: str | None = None,
    name: str | None = None,
    timeout: float = 8.0,
    adapter: str | None = None,
) -> tuple[BLEDevice, str | None]:
    """Find a matching Renpho tape BLEDevice by address/UUID, 0x1A10 MAC, or name.

    Returns ``(device, mfg_mac)``.
    """
    target_addr = (address or "").strip().lower()
    target_name = (name or "").strip().lower()
    hits = await scan_renpho_tapes(
        timeout=timeout,
        show_all=bool(target_addr or target_name),
        adapter=adapter,
    )
    for hit in hits:
        if target_addr:
            mfg_mac = (hit.mfg_mac or "").lower()
            if hit.device.address.lower() == target_addr or mfg_mac == target_addr:
                return hit.device, hit.mfg_mac
        elif target_name:
            dev_name = (hit.device.name or hit.adv.local_name or "").lower()
            if target_name in dev_name:
                return hit.device, hit.mfg_mac
        elif hit.is_renpho_tape:
            return hit.device, hit.mfg_mac

    if target_addr:
        raise RuntimeError(f"Tape with address/MAC {target_addr!r} not found within {timeout}s.")
    if target_name:
        raise RuntimeError(
            f"Tape with name containing {target_name!r} not found within {timeout}s."
        )
    raise RuntimeError(f"No Renpho smart tape (R-Y002 / ES-Tape) found within {timeout}s.")

"""Non-destructive GDSP Module 75 (0x004B) historical stream client with pagination."""

from __future__ import annotations

import asyncio
import datetime
import logging
import struct
import zlib
from collections.abc import Callable
from dataclasses import dataclass

from core.ble.zepp.channel_v2 import ChannelV2Client, ZeppProtocolError
from core.ble.zepp.constants import (
    CHAR_GDSP_DATA,
    GDSP_CMD_CLOSE,
    GDSP_CMD_HEADER,
    GDSP_CMD_START_STREAM,
    GDSP_CMD_VERSION,
    GDSP_STATUS_INVALID_STATE,
    GDSP_STATUS_SUCCESS,
    GDSP_STREAM_ACTIVITY,
    MOD_GDSP,
)

LOGGER = logging.getLogger(__name__)

MAX_ACTIVITY_SAMPLES_PER_SEGMENT = 129_600


@dataclass(frozen=True, slots=True)
class GdspHeader:
    dtype: int
    status: int
    total_count: int
    start_ts_utc: int
    tz_quarter_hours: int
    extra: bytes = b""


@dataclass(frozen=True, slots=True)
class GdspSegment:
    header: GdspHeader
    raw_bytes: bytes
    crc32: int


def encode_gdsp_header_request(dtype: int, start_utc: int, tz_quarter_hours: int = 0) -> bytes:
    """Encode GDSP 0x01 header request: <BBHBBBBBbB>."""
    tz = datetime.timezone(datetime.timedelta(minutes=tz_quarter_hours * 15))
    dt = datetime.datetime.fromtimestamp(start_utc, tz=tz)
    return struct.pack(
        "<BBHBBBBBbB",
        GDSP_CMD_HEADER,
        dtype & 0xFF,
        dt.year,
        dt.month,
        dt.day,
        dt.hour,
        dt.minute,
        dt.second,
        tz_quarter_hours,
        0x00,
    )


def parse_gdsp_header_response(dtype: int, resp: bytes) -> GdspHeader:
    """Parse GDSP [0x10, 0x01, status, total_count(u32), yr(u16), mo, dy, hr, mn, sc, tz_q(i8)]."""
    if len(resp) < 3 or resp[0] != 0x10 or resp[1] != GDSP_CMD_HEADER:
        raise ZeppProtocolError(f"Unexpected GDSP 0x01 response: {resp[:16].hex()}")
    status = resp[2]
    if status != GDSP_STATUS_SUCCESS or len(resp) < 15:
        return GdspHeader(
            dtype=dtype,
            status=status,
            total_count=0,
            start_ts_utc=0,
            tz_quarter_hours=0,
        )
    total_count, yr, mo, dy, hr, mn, sc, tz_q = struct.unpack_from("<IHBBBBBb", resp, 3)
    try:
        tz = datetime.timezone(datetime.timedelta(minutes=tz_q * 15))
        start_ts = int(datetime.datetime(yr, mo, dy, hr, mn, sc, tzinfo=tz).timestamp())
    except ValueError:
        start_ts = 0
    return GdspHeader(
        dtype=dtype,
        status=status,
        total_count=total_count,
        start_ts_utc=start_ts,
        tz_quarter_hours=tz_q,
        extra=resp[15:],
    )


class GdspClient:
    """Pulls historical streams via Mod 75 + 00000005 with non-destructive 0x03 0x00 close."""

    def __init__(self, chv2: ChannelV2Client) -> None:
        self._chv2 = chv2
        self._stream_buf = bytearray()
        self._notify_active = False

    def _on_gdsp_data(self, pkt: bytes) -> None:
        """Strip 1-byte sequence number from each 00000005 notification and append payload."""
        if len(pkt) > 1:
            self._stream_buf.extend(pkt[1:])

    async def start(self) -> None:
        if self._notify_active:
            return
        await self._chv2.transport.start_notify(CHAR_GDSP_DATA, self._on_gdsp_data)
        self._notify_active = True

    async def stop(self) -> None:
        if not self._notify_active:
            return
        await self._chv2.transport.stop_notify(CHAR_GDSP_DATA)
        self._notify_active = False

    async def query_supported_streams(self, *, timeout: float = 10.0) -> dict[int, int]:
        """Send GDSP 0x00 to query supported stream IDs -> version mapping."""
        resp = await self._chv2.request(
            MOD_GDSP,
            bytes([GDSP_CMD_VERSION]),
            expected_prefix=bytes([0x10, GDSP_CMD_VERSION]),
            encrypted=False,
            timeout=timeout,
        )
        if len(resp) < 7 or resp[2] != GDSP_STATUS_SUCCESS:
            return {}
        _ver, count = struct.unpack_from("<HH", resp, 3)
        streams: dict[int, int] = {}
        for i in range(count):
            off = 7 + i * 2
            if off + 2 <= len(resp):
                streams[resp[off]] = resp[off + 1]
        return streams

    async def close_session(self, *, timeout: float = 5.0) -> None:
        """Send non-destructive GDSP close [0x03, 0x00] to reset state machine to IDLE."""
        try:
            await self._chv2.request(
                MOD_GDSP,
                bytes([GDSP_CMD_CLOSE, 0x00]),
                expected_prefix=bytes([0x10, GDSP_CMD_CLOSE]),
                encrypted=False,
                timeout=timeout,
            )
        except Exception as exc:
            LOGGER.debug("GDSP non-destructive close (0x03 0x00) warning: %s", exc)

    async def fetch_segment(
        self,
        dtype: int,
        start_utc: int,
        *,
        tz_quarter_hours: int = 0,
        timeout: float = 15.0,
    ) -> GdspSegment | None:
        """Execute one 0x01 -> 0x02 -> 0x03 0x00 GDSP segment fetch."""
        req = encode_gdsp_header_request(dtype, start_utc, tz_quarter_hours=tz_quarter_hours)
        resp_01 = await self._chv2.request(
            MOD_GDSP,
            req,
            expected_prefix=bytes([0x10, GDSP_CMD_HEADER]),
            encrypted=False,
            timeout=timeout,
        )
        header = parse_gdsp_header_response(dtype, resp_01)
        if header.status == GDSP_STATUS_INVALID_STATE:
            await self.close_session()
            resp_01 = await self._chv2.request(
                MOD_GDSP,
                req,
                expected_prefix=bytes([0x10, GDSP_CMD_HEADER]),
                encrypted=False,
                timeout=timeout,
            )
            header = parse_gdsp_header_response(dtype, resp_01)
        if header.status != GDSP_STATUS_SUCCESS or header.total_count <= 0:
            if header.status == GDSP_STATUS_SUCCESS:
                await self.close_session()
            return None
        if dtype == GDSP_STREAM_ACTIVITY and header.total_count > MAX_ACTIVITY_SAMPLES_PER_SEGMENT:
            LOGGER.warning(
                "Aborting GDSP 0x01 segment with anomalous total_count=%d", header.total_count
            )
            await self.close_session()
            return None

        self._stream_buf.clear()
        try:
            resp_02 = await self._chv2.request(
                MOD_GDSP,
                bytes([GDSP_CMD_START_STREAM]),
                expected_prefix=bytes([0x10, GDSP_CMD_START_STREAM]),
                encrypted=False,
                timeout=timeout,
            )
            # Let any queued 00000005 callbacks flush on the event loop
            await asyncio.sleep(0)
            if len(resp_02) < 3 or resp_02[2] != GDSP_STATUS_SUCCESS:
                raise ZeppProtocolError(
                    f"GDSP 0x02 stream failed for dtype 0x{dtype:02x}: status=0x{resp_02[2]:02x}"
                )
            raw = bytes(self._stream_buf)
            rx_crc = struct.unpack_from("<I", resp_02, 3)[0] if len(resp_02) >= 7 else 0
            if rx_crc != 0:
                calc_crc = zlib.crc32(raw) & 0xFFFFFFFF
                if calc_crc != rx_crc:
                    raise ZeppProtocolError(
                        f"GDSP 0x{dtype:02x} CRC32 mismatch: got 0x{calc_crc:08x}, "
                        f"expected 0x{rx_crc:08x}"
                    )
            return GdspSegment(header=header, raw_bytes=raw, crc32=rx_crc)
        finally:
            await self.close_session()

    async def fetch_paginated(
        self,
        dtype: int,
        start_utc: int,
        *,
        advance_cursor: Callable[[GdspSegment], int | None],
        tz_quarter_hours: int = 0,
        max_segments: int = 32,
        timeout: float = 15.0,
    ) -> tuple[list[GdspSegment], int]:
        """Fetch multiple GDSP segments until empty or cursor stops advancing."""
        segments: list[GdspSegment] = []
        cursor = start_utc
        for _ in range(max_segments):
            seg = await self.fetch_segment(
                dtype, cursor, tz_quarter_hours=tz_quarter_hours, timeout=timeout
            )
            if seg is None or not seg.raw_bytes:
                break
            segments.append(seg)
            next_cursor = advance_cursor(seg)
            if next_cursor is None or next_cursor <= cursor:
                break
            cursor = next_cursor
        return segments, cursor

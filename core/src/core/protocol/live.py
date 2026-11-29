"""Real-time measurement (0x69 start / 0x6A stop) packet helpers."""

from __future__ import annotations

from dataclasses import dataclass

from core.protocol.constants import CMD_LIVE_START, CMD_LIVE_STOP, LIVE_METRICS


@dataclass(slots=True)
class LiveReadingFrame:
    is_stop: bool
    metric_type_code: int
    error_code: int
    value: int
    sbp: int
    dbp: int

    @property
    def error_label(self) -> str:
        return classify_live_error(self.error_code)


def classify_live_error(error_code: int) -> str:
    """Decode 0x69 error_code per HeartActivity.java:2123-2125."""
    if error_code == 0:
        return "ok"
    if error_code == 1:
        return "device_error"
    return "not_worn"


def build_live_start_payload(metric: str) -> bytes:
    m_type, m_param, _, _ = LIVE_METRICS[metric]
    return bytes([m_type, m_param])


def build_live_stop_payload(metric: str) -> bytes:
    m_type, _, _, _ = LIVE_METRICS[metric]
    return bytes([m_type, 0x00, 0x00])


def parse_live_packet(packet_16b: bytes) -> LiveReadingFrame | None:
    cmd_id = packet_16b[0] & 0x7F
    if cmd_id not in (CMD_LIVE_START, CMD_LIVE_STOP):
        return None
    b = packet_16b[1:15]
    return LiveReadingFrame(
        is_stop=cmd_id == CMD_LIVE_STOP,
        metric_type_code=b[0],
        error_code=b[1],
        value=b[2],
        sbp=b[3],
        dbp=b[4],
    )

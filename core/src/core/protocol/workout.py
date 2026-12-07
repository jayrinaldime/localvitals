"""App-controlled workout (0x77) and live workout telemetry (0x78) codecs."""

from __future__ import annotations

from dataclasses import dataclass

from core.protocol.constants import CMD_WORKOUT_TELEMETRY

WORKOUT_ACTION_START = 1
WORKOUT_ACTION_PAUSE = 2
WORKOUT_ACTION_RESUME = 3
WORKOUT_ACTION_STOP = 4

WORKOUT_SPORT_RUNNING = 7
WORKOUT_SPORT_WORKOUT = 10
WORKOUT_SPORT_INDOOR_CYCLING = 24
WORKOUT_SPORT_ELLIPTICAL = 26
WORKOUT_SPORT_ROWING = 27

WORKOUT_STATUS_RUNNING = 1
WORKOUT_STATUS_PAUSED = 2
WORKOUT_STATUS_ENDED = 3
WORKOUT_STATUS_STOP_REQ = 4
WORKOUT_STATUS_RESUMED = 5

WORKOUT_STATUS_LABELS: dict[int, str] = {
    WORKOUT_STATUS_RUNNING: "running",
    WORKOUT_STATUS_PAUSED: "paused",
    WORKOUT_STATUS_ENDED: "ended",
    WORKOUT_STATUS_STOP_REQ: "stop_requested",
    WORKOUT_STATUS_RESUMED: "resumed",
}


@dataclass(slots=True)
class LiveWorkoutTelemetry:
    """Decoded 0x78 live workout telemetry push from watch."""

    sport_type: int
    status: int
    duration_sec: int
    heart_rate_bpm: int
    steps: int
    distance_m: int
    calories_cal: int

    @property
    def calories_kcal(self) -> int:
        return self.calories_cal // 1000

    @property
    def status_label(self) -> str:
        return WORKOUT_STATUS_LABELS.get(self.status, f"unknown_{self.status}")


def build_workout_control(action: int, sport_type: int) -> bytes:
    """Build 0x77 app-controlled workout payload `[action, sport_type]`."""
    if action not in (
        WORKOUT_ACTION_START,
        WORKOUT_ACTION_PAUSE,
        WORKOUT_ACTION_RESUME,
        WORKOUT_ACTION_STOP,
    ):
        raise ValueError(f"Invalid workout control action: {action} (expected 1..4)")
    if not 0 <= sport_type <= 0xFF:
        raise ValueError(f"Invalid sport_type: {sport_type} (expected 0..255)")
    return bytes([action & 0xFF, sport_type & 0xFF])


def parse_live_workout_telemetry(payload: bytes) -> LiveWorkoutTelemetry:
    """Decode 0x78 big-endian live workout telemetry from a 14-byte payload or 16-byte frame."""
    if len(payload) == 16:
        cmd_id = payload[0] & 0x7F
        if cmd_id != CMD_WORKOUT_TELEMETRY:
            raise ValueError(f"Expected 0x78 frame, got 0x{cmd_id:02X}")
        b = payload[1:15]
    elif len(payload) >= 14:
        b = payload[:14]
    else:
        raise ValueError(f"Expected >= 14-byte 0x78 payload, got {len(payload)} bytes")

    return LiveWorkoutTelemetry(
        sport_type=b[0],
        status=b[1],
        duration_sec=(b[2] << 8) | b[3],
        heart_rate_bpm=b[4],
        steps=(b[5] << 16) | (b[6] << 8) | b[7],
        distance_m=(b[8] << 16) | (b[9] << 8) | b[10],
        calories_cal=(b[11] << 16) | (b[12] << 8) | b[13],
    )

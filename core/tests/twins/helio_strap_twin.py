"""In-memory HelioStrapVirtualTwin implementing ZeppGattTransportProtocol for golden replay."""

from __future__ import annotations

import datetime
import json
import struct
import zlib
from collections.abc import Callable
from pathlib import Path
from typing import Any

from core.ble.zepp.channel_v2 import build_ack_frame, build_channel_v2_packets
from core.ble.zepp.constants import (
    CHAR_CHV2_NOTIFY,
    CHAR_CHV2_WRITE,
    CHAR_DIS_FIRMWARE,
    CHAR_DIS_HARDWARE,
    CHAR_GDSP_DATA,
    CHAR_HUAMI_BATTERY,
    CHAR_STD_BATTERY,
    CHAR_STD_CURRENT_TIME,
    CHV2_FLAG_ENCRYPTED,
    CHV2_FLAG_FIRST,
    CHV2_FLAG_LAST,
    CHV2_FLAG_REQ_ACK,
    CHV2_FRAME_ACK,
    CHV2_FRAME_DATA,
    DEFAULT_ENCRYPTED_MODULES,
    GDSP_CMD_CLOSE,
    GDSP_CMD_HEADER,
    GDSP_CMD_START_STREAM,
    GDSP_CMD_VERSION,
    GDSP_STATUS_INVALID_STATE,
    GDSP_STATUS_SUCCESS,
    GDSP_STREAM_ACTIVITY,
    GDSP_STREAM_AF_RESULT,
    GDSP_STREAM_ALLDAY_STRESS,
    GDSP_STREAM_DAILY_MAX_HR,
    GDSP_STREAM_GPS_DETAIL,
    GDSP_STREAM_HRV,
    GDSP_STREAM_HRV_SDNN,
    GDSP_STREAM_IWDC_SPORT_HR,
    GDSP_STREAM_PAI,
    GDSP_STREAM_RECOVERY_HR,
    GDSP_STREAM_RESP_RATE,
    GDSP_STREAM_RHR,
    GDSP_STREAM_SECHRV2,
    GDSP_STREAM_SLEEP_RESULT,
    GDSP_STREAM_SPO2,
    GDSP_STREAM_WRIST_TEMP,
    HEALTH_FID_ALLDAY_SPO2,
    HEALTH_FID_ALLDAY_STRESS,
    HEALTH_FID_HR_FREQ,
    MOD_ALARM,
    MOD_AUTH2,
    MOD_ECHO,
    MOD_GDSP,
    MOD_MOTOR_VIBRATE,
    MOD_READINESS,
    MOD_REALTIME_ACTIVITY,
    MOD_SETTINGS,
    MOD_USER_INFO,
    SETTINGS_CAT_HEALTH,
    SETTINGS_FTYPE_BOOL,
    SETTINGS_FTYPE_ENUM,
)
from core.ble.zepp.controls import (
    ZeppAlarmRecord,
    build_alarm_add_payload,
    parse_alarm_list_response,
)
from core.ble.zepp.crypto_b163 import (
    ZeppSessionCrypto,
    build_auth_challenge_payload,
    compute_b163_shared_secret,
    derive_session_crypto,
    generate_b163_keypair,
    o4g_decrypt,
    o4g_encrypt,
)

FIXTURES_DIR = Path(__file__).resolve().parent.parent / "fixtures" / "zepp"


class HelioStrapVirtualTwin:
    """Simulated Amazfit Helio Strap (stuttgartw) peripheral replaying golden fixtures."""

    def __init__(
        self,
        *,
        auth_key: bytes | None = None,
        mtu: int = 244,
        inject_unsolicited_push: bool = True,
    ) -> None:
        crypto_fx = json.loads((FIXTURES_DIR / "channel_v2_and_crypto.json").read_text())
        gdsp_fx = json.loads((FIXTURES_DIR / "gdsp_streams.json").read_text())
        ctrl_fx = json.loads((FIXTURES_DIR / "control_modules.json").read_text())

        self.auth_key = auth_key or bytes.fromhex(crypto_fx["auth_key_hex"])
        self._strap_priv = bytes.fromhex(crypto_fx["strap_priv_hex"])
        _, self._strap_pub = generate_b163_keypair(self._strap_priv)
        self._random_16 = bytes.fromhex(crypto_fx["random_16_hex"])
        self._mtu = mtu
        self._inject_unsolicited_push = inject_unsolicited_push
        self._pushed_once = False

        self._callbacks: dict[str, Callable[[bytes], None]] = {}
        self._rx_bufs: dict[int, dict[str, Any]] = {}
        self._tx_sess = 0
        self._crypto: ZeppSessionCrypto | None = None
        self.authenticated = False

        # Recorded audit state for assertions
        self.gdsp_close_payloads: list[bytes] = []
        self.vibrate_commands: list[bytes] = []
        self.user_info_writes: list[bytes] = []
        self.written_current_time: bytes | None = None
        self.acks_received_from_host: list[bytes] = []
        self.alarms: dict[int, ZeppAlarmRecord] = {}

        # Simulated strap state
        self.firmware_rev = "3.27.0.1"
        self.hardware_rev = "stuttgartw"
        self.battery_pct = 86
        self.is_charging = False
        self.realtime_resp = bytes.fromhex(ctrl_fx["mod_22_realtime_activity"]["resp_hex"])
        self.health_settings: dict[int, tuple[int, int]] = {
            HEALTH_FID_HR_FREQ: (SETTINGS_FTYPE_ENUM, 1),
            HEALTH_FID_ALLDAY_SPO2: (SETTINGS_FTYPE_BOOL, 0),
            HEALTH_FID_ALLDAY_STRESS: (SETTINGS_FTYPE_BOOL, 1),
        }

        # GDSP streams from golden fixture: dtype -> (start_ts, raw_bytes)
        streams = gdsp_fx["streams"]
        base_ts = int(gdsp_fx["base_ts_utc"])
        self._gdsp_streams: dict[int, tuple[int, bytes]] = {
            GDSP_STREAM_ACTIVITY: (
                int(streams["0x01"]["start_ts"]),
                bytes.fromhex(streams["0x01"]["raw_hex"]),
            ),
            GDSP_STREAM_ALLDAY_STRESS: (
                int(streams["0x13"]["start_ts"]),
                bytes.fromhex(streams["0x13"]["raw_hex"]),
            ),
            GDSP_STREAM_SPO2: (
                base_ts,
                bytes.fromhex(streams["0x25"]["raw_hex"]),
            ),
            GDSP_STREAM_WRIST_TEMP: (
                int(streams["0x2e"]["start_ts"]),
                bytes.fromhex(streams["0x2e"]["raw_hex"]),
            ),
            GDSP_STREAM_RESP_RATE: (
                base_ts,
                bytes.fromhex(streams["0x38"]["raw_hex"]),
            ),
            GDSP_STREAM_RHR: (
                base_ts,
                bytes.fromhex(streams["0x3a"]["raw_hex"]),
            ),
            GDSP_STREAM_DAILY_MAX_HR: (
                base_ts,
                bytes.fromhex(streams["0x3d"]["raw_hex"]),
            ),
            GDSP_STREAM_SLEEP_RESULT: (
                base_ts,
                bytes.fromhex(streams["0x48"]["raw_hex"]),
            ),
            GDSP_STREAM_HRV: (
                base_ts,
                bytes.fromhex(streams["0x49"]["raw_hex"]),
            ),
            GDSP_STREAM_HRV_SDNN: (
                base_ts,
                bytes.fromhex(streams["0x4e"]["raw_hex"]),
            ),
            GDSP_STREAM_IWDC_SPORT_HR: (
                base_ts,
                bytes.fromhex(streams["0x55"]["raw_hex"]),
            ),
            GDSP_STREAM_SECHRV2: (
                base_ts,
                bytes.fromhex(streams["0x57"]["raw_hex"]),
            ),
            GDSP_STREAM_PAI: (
                base_ts,
                bytes.fromhex(streams["0x0d"]["raw_hex"]),
            ),
            GDSP_STREAM_AF_RESULT: (
                base_ts,
                bytes.fromhex(streams["0x11"]["raw_hex"]),
            ),
            GDSP_STREAM_RECOVERY_HR: (
                base_ts,
                bytes.fromhex(streams["0x46"]["raw_hex"]),
            ),
            GDSP_STREAM_GPS_DETAIL: (
                base_ts,
                bytes.fromhex(streams["0x06"]["raw_hex"]),
            ),
        }
        # Synthetic 41-byte ReadinessScore record for Mod 73
        rec73 = bytearray(41)
        struct.pack_into("<IIbBBB", rec73, 0, base_ts + 25200, base_ts + 25200, 0, 1, 52, 54)
        struct.pack_into("<BBB", rec73, 16, 84, 86, 80)
        self.readiness_resp = b"\x09\x01" + bytes(rec73)
        self._active_gdsp_dtype: int | None = None

    @property
    def address(self) -> str:
        return "00000000-0000-0000-0000-000000000001"

    @property
    def device_name(self) -> str:
        return "Amazfit Helio Strap"

    @property
    def mtu(self) -> int:
        return self._mtu

    async def start_notify(self, char_uuid: str, callback: Callable[[bytes], None]) -> None:
        self._callbacks[char_uuid.lower()] = callback

    async def stop_notify(self, char_uuid: str) -> None:
        self._callbacks.pop(char_uuid.lower(), None)

    async def read_gatt_char(self, char_uuid: str) -> bytes:
        u = char_uuid.lower()
        if u == CHAR_DIS_FIRMWARE:
            return self.firmware_rev.encode("utf-8")
        if u == CHAR_DIS_HARDWARE:
            return self.hardware_rev.encode("utf-8")
        if u == CHAR_STD_BATTERY:
            return bytes([self.battery_pct])
        if u == CHAR_HUAMI_BATTERY:
            # 20-byte Huami battery characteristic
            buf = bytearray(20)
            buf[0] = 0x0F
            buf[1] = self.battery_pct
            buf[2] = 1 if self.is_charging else 0
            return bytes(buf)
        raise KeyError(f"Unsupported read char: {char_uuid}")

    async def write_gatt_char(self, char_uuid: str, data: bytes, *, response: bool = False) -> None:
        _ = response
        u = char_uuid.lower()
        if u == CHAR_STD_CURRENT_TIME:
            self.written_current_time = bytes(data)
            return
        if u == CHAR_CHV2_NOTIFY and len(data) >= 5 and data[0] == CHV2_FRAME_ACK:
            self.acks_received_from_host.append(bytes(data))
            return
        if u == CHAR_CHV2_WRITE:
            self._handle_chv2_write(bytes(data))
            return
        raise KeyError(f"Unsupported write char: {char_uuid}")

    def _emit(self, char_uuid: str, payload: bytes) -> None:
        cb = self._callbacks.get(char_uuid.lower())
        if cb is not None:
            cb(payload)

    def _send_chv2_response(
        self, module_id: int, payload: bytes, *, encrypted: bool = False
    ) -> None:
        self._tx_sess = (self._tx_sess % 255) + 1
        sess_id = self._tx_sess
        if encrypted:
            assert self._crypto is not None
            wire = o4g_encrypt(self._crypto, sess_id, payload)
        else:
            wire = payload
        pkts = build_channel_v2_packets(
            module_id=module_id,
            sess_id=sess_id,
            wire_payload=wire,
            orig_len=len(payload),
            encrypted=encrypted,
            req_ack=True,
            mtu=self._mtu,
        )
        for pkt in pkts:
            self._emit(CHAR_CHV2_NOTIFY, pkt)

    def _handle_chv2_write(self, data: bytes) -> None:
        if len(data) < 5 or data[0] != CHV2_FRAME_DATA:
            return
        flags = data[1]
        sess_id = data[3]
        pkt_idx = data[4]

        if flags & CHV2_FLAG_REQ_ACK:
            self._emit(CHAR_CHV2_WRITE, build_ack_frame(sess_id, pkt_idx))

        if flags & CHV2_FLAG_FIRST:
            orig_len, module_id = struct.unpack("<IH", data[5:11])
            self._rx_bufs[sess_id] = {
                "module_id": module_id,
                "orig_len": orig_len,
                "encrypted": bool(flags & CHV2_FLAG_ENCRYPTED),
                "buf": bytearray(data[11:]),
            }
        else:
            asm = self._rx_bufs.get(sess_id)
            if asm is None:
                return
            asm["buf"].extend(data[5:])

        if flags & CHV2_FLAG_LAST:
            asm = self._rx_bufs.pop(sess_id)
            raw = bytes(asm["buf"])
            if asm["encrypted"]:
                assert self._crypto is not None
                payload = o4g_decrypt(self._crypto, sess_id, asm["orig_len"], raw)
            else:
                payload = raw[: asm["orig_len"]]
            self._dispatch_module(asm["module_id"], payload, encrypted=asm["encrypted"])

    def _dispatch_module(self, module_id: int, payload: bytes, *, encrypted: bool) -> None:
        if module_id == MOD_AUTH2:
            self._handle_auth2(payload)
        elif module_id == MOD_ECHO:
            mods = sorted(DEFAULT_ENCRYPTED_MODULES)
            resp = bytearray([0x04, 0x01, len(mods)])
            for m in mods:
                resp.extend(struct.pack("<H", m))
            self._send_chv2_response(MOD_ECHO, bytes(resp), encrypted=False)
        elif module_id == MOD_REALTIME_ACTIVITY and payload == b"\x03":
            self._send_chv2_response(MOD_REALTIME_ACTIVITY, self.realtime_resp, encrypted=False)
        elif module_id == MOD_MOTOR_VIBRATE:
            assert encrypted, "Mod 24 must be o4g encrypted"
            self.vibrate_commands.append(payload)
            self._send_chv2_response(MOD_MOTOR_VIBRATE, b"\x04\x01", encrypted=True)
        elif module_id == MOD_SETTINGS:
            assert encrypted, "Mod 10 must be o4g encrypted"
            self._handle_settings(payload)
        elif module_id == MOD_ALARM:
            self._handle_alarms(payload)
        elif module_id == MOD_USER_INFO:
            assert encrypted, "Mod 23 must be o4g encrypted"
            self.user_info_writes.append(payload)
            self._send_chv2_response(MOD_USER_INFO, b"\x02\x01", encrypted=True)
        elif module_id == MOD_READINESS:
            if payload.startswith(b"\x08"):
                self._send_chv2_response(MOD_READINESS, self.readiness_resp, encrypted=False)
            else:
                self._send_chv2_response(MOD_READINESS, b"\x01\x00\x03", encrypted=False)
        elif module_id == MOD_GDSP:
            self._handle_gdsp(payload)

    def _handle_alarms(self, payload: bytes) -> None:
        if payload == b"\x09":
            items = [self.alarms[k] for k in sorted(self.alarms)]
            body = build_alarm_add_payload(items)
            resp = b"\x0a" + body[1:]
            self._send_chv2_response(MOD_ALARM, resp, encrypted=False)
        elif payload.startswith(b"\x03") or payload.startswith(b"\x07"):
            parsed = parse_alarm_list_response(b"\x0a" + payload[1:])
            for a in parsed:
                self.alarms[a.alarm_id] = a
            ack_cmd = 0x04 if payload[0] == 0x03 else 0x08
            self._send_chv2_response(MOD_ALARM, bytes([ack_cmd, 0x01]), encrypted=False)
        elif payload.startswith(b"\x05") and len(payload) >= 2:
            for aid in payload[2 : 2 + payload[1]]:
                self.alarms.pop(aid, None)
            self._send_chv2_response(MOD_ALARM, b"\x06\x01", encrypted=False)
        elif payload == b"\x0b":
            self.alarms.clear()
            self._send_chv2_response(MOD_ALARM, b"\x0c\x01", encrypted=False)

    def _handle_auth2(self, payload: bytes) -> None:
        if payload == b"\x00":
            self._send_chv2_response(MOD_AUTH2, b"\x10\x00\x01\x02", encrypted=False)
        elif payload.startswith(b"\x04") and len(payload) >= 52:
            client_pub = payload[4:52]
            shared = compute_b163_shared_secret(self._strap_priv, client_pub)
            self._crypto = derive_session_crypto(shared, self.auth_key)
            self._send_chv2_response(
                MOD_AUTH2,
                b"\x10\x04\x01" + self._random_16 + self._strap_pub,
                encrypted=False,
            )
        elif payload.startswith(b"\x05") and self._crypto is not None:
            expected = build_auth_challenge_payload(
                self.auth_key, self._crypto.session_key, self._random_16
            )
            if payload == expected:
                self.authenticated = True
                self._send_chv2_response(MOD_AUTH2, b"\x10\x05\x01", encrypted=False)
            else:
                self._send_chv2_response(MOD_AUTH2, b"\x10\x05\x04", encrypted=False)

    def _handle_settings(self, payload: bytes) -> None:
        if payload.startswith(b"\x03\x00"):
            resp = bytearray(
                [0x04, 0x01, SETTINGS_CAT_HEALTH, 0x03, 0x00, len(self.health_settings)]
            )
            for fid, (ftype, val) in sorted(self.health_settings.items()):
                resp.extend(bytes([fid, ftype, val & 0xFF, 0x00, 0x00]))
            self._send_chv2_response(MOD_SETTINGS, bytes(resp), encrypted=True)
        elif payload.startswith(b"\x05") and len(payload) >= 5:
            count = payload[4]
            pos = 5
            for _ in range(count):
                if pos + 3 <= len(payload):
                    fid, ftype, val = payload[pos], payload[pos + 1], payload[pos + 2]
                    self.health_settings[fid] = (ftype, val)
                    pos += 3
            self._send_chv2_response(MOD_SETTINGS, b"\x06\x01", encrypted=True)

    def _handle_gdsp(self, payload: bytes) -> None:
        cmd = payload[0]
        if cmd == GDSP_CMD_VERSION:
            resp = bytearray([0x10, 0x00, 0x01, 0x01, 0x00])
            resp.extend(struct.pack("<H", len(self._gdsp_streams)))
            for dtype in sorted(self._gdsp_streams):
                resp.extend(bytes([dtype, 0x01]))
            self._send_chv2_response(MOD_GDSP, bytes(resp), encrypted=False)
            return

        if cmd == GDSP_CMD_HEADER:
            if self._active_gdsp_dtype is not None:
                self._send_chv2_response(
                    MOD_GDSP, bytes([0x10, 0x01, GDSP_STATUS_INVALID_STATE]), encrypted=False
                )
                return
            dtype = payload[1]
            yr, mo, dy, hr, mn, sc, tz_q = struct.unpack_from("<HBBBBBb", payload, 2)
            tz = datetime.timezone(datetime.timedelta(minutes=tz_q * 15))
            req_ts = int(datetime.datetime(yr, mo, dy, hr, mn, sc, tzinfo=tz).timestamp())

            if self._inject_unsolicited_push and not self._pushed_once:
                self._pushed_once = True
                # Interleave an unsolicited 0x11 "new data ready" push before the real response
                self._send_chv2_response(MOD_GDSP, bytes([0x11, dtype]), encrypted=False)

            entry = self._gdsp_streams.get(dtype)
            if entry is None:
                self._send_chv2_response(MOD_GDSP, bytes([0x10, 0x01, 0x04]), encrypted=False)
                return
            start_ts, raw = entry
            # Determine end timestamp of this fixture stream so incremental cursor stops cleanly
            end_ts = start_ts + max(60, len(raw) * 60)
            if req_ts > start_ts and req_ts >= end_ts - 60:
                self._send_chv2_response(
                    MOD_GDSP,
                    struct.pack(
                        "<BBBIHBBBBBb",
                        0x10,
                        0x01,
                        GDSP_STATUS_SUCCESS,
                        0,
                        yr,
                        mo,
                        dy,
                        hr,
                        mn,
                        sc,
                        tz_q,
                    ),
                    encrypted=False,
                )
                return
            # Also for timestamped streams, if req_ts is already past fixture data, return 0
            if (
                dtype
                in {
                    GDSP_STREAM_SPO2,
                    GDSP_STREAM_SLEEP_RESULT,
                    GDSP_STREAM_HRV,
                    GDSP_STREAM_HRV_SDNN,
                    GDSP_STREAM_SECHRV2,
                    GDSP_STREAM_IWDC_SPORT_HR,
                    GDSP_STREAM_RESP_RATE,
                    GDSP_STREAM_RHR,
                    GDSP_STREAM_DAILY_MAX_HR,
                    GDSP_STREAM_AF_RESULT,
                    GDSP_STREAM_RECOVERY_HR,
                }
                and req_ts > start_ts
            ):
                self._send_chv2_response(
                    MOD_GDSP,
                    struct.pack(
                        "<BBBIHBBBBBb",
                        0x10,
                        0x01,
                        GDSP_STATUS_SUCCESS,
                        0,
                        yr,
                        mo,
                        dy,
                        hr,
                        mn,
                        sc,
                        tz_q,
                    ),
                    encrypted=False,
                )
                return

            self._active_gdsp_dtype = dtype
            dt = datetime.datetime.fromtimestamp(start_ts, tz=datetime.UTC)
            hdr_resp = struct.pack(
                "<BBBIHBBBBBb",
                0x10,
                0x01,
                GDSP_STATUS_SUCCESS,
                len(raw),
                dt.year,
                dt.month,
                dt.day,
                dt.hour,
                dt.minute,
                dt.second,
                0,
            )
            self._send_chv2_response(MOD_GDSP, hdr_resp, encrypted=False)
            return

        if cmd == GDSP_CMD_START_STREAM:
            assert self._active_gdsp_dtype is not None
            _, raw = self._gdsp_streams[self._active_gdsp_dtype]
            chunk_size = max(1, self._mtu - 1)
            for seq, off in enumerate(range(0, len(raw), chunk_size)):
                self._emit(CHAR_GDSP_DATA, bytes([seq & 0xFF]) + raw[off : off + chunk_size])
            crc = zlib.crc32(raw) & 0xFFFFFFFF
            self._send_chv2_response(
                MOD_GDSP,
                struct.pack("<BBBI", 0x10, 0x02, GDSP_STATUS_SUCCESS, crc),
                encrypted=False,
            )
            return

        if cmd == GDSP_CMD_CLOSE:
            self.gdsp_close_payloads.append(payload)
            self._active_gdsp_dtype = None
            self._send_chv2_response(
                MOD_GDSP, bytes([0x10, 0x03, GDSP_STATUS_SUCCESS]), encrypted=False
            )
